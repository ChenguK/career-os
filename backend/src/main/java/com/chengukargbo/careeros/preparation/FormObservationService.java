package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.applications.*;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.common.url.ApplicationUrlService;
import com.chengukargbo.careeros.preparation.ObservationDtos.*;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;

@Service
@Transactional
public class FormObservationService {
    private final ApplicationRepository applications;
    private final ApplicationFormTargetRepository targets;

    @org.springframework.beans.factory.annotation.Autowired
    private org.springframework.context.ApplicationEventPublisher readinessEvents;

    private final FormObservationSnapshotRepository snapshots;
    private final ObservedQuestionRepository questions;
    private final ObservedMaterialRequirementRepository materialRequirements;
    private final ApplicationUrlService urls;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.chengukargbo.careeros.questions.QuestionQueueService questionQueue;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.chengukargbo.careeros.generation.ApplicationGenerationContextService jobContexts;

    public FormObservationService(
            ApplicationRepository applications,
            ApplicationFormTargetRepository targets,
            FormObservationSnapshotRepository snapshots,
            ObservedQuestionRepository questions,
            ObservedMaterialRequirementRepository materialRequirements,
            ApplicationUrlService urls) {
        this.applications = applications;
        this.targets = targets;
        this.snapshots = snapshots;
        this.questions = questions;
        this.materialRequirements = materialRequirements;
        this.urls = urls;
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private ApplicantFactResolutionService applicantFacts;

    @org.springframework.beans.factory.annotation.Autowired
    private ApplicationPreparationSessionRepository preparationSessions;

    @org.springframework.beans.factory.annotation.Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbc;

    public record ReinspectionContext(
            Long sessionId, Long snapshotId, String fingerprint, String url) {}

    @Transactional(readOnly = true)
    public ReinspectionContext reinspectionContext(Long app) {
        var application = application(app);
        var snapshot =
                snapshots
                        .findFirstByFormTargetApplicationIdOrderBySequenceNumberDesc(app)
                        .orElseThrow(
                                () ->
                                        new BusinessValidationException(
                                                "Inspect this application before refreshing its questions."));
        var session =
                preparationSessions
                        .findFirstByApplicationIdOrderByCreatedAtDescIdDesc(app)
                        .orElseThrow();
        if (!Set.of("SAVED", "PREPARING").contains(application.getStatus().name())
                || application.getApplicationDate() != null
                || session.getState() != PreparationEnums.SessionState.WAITING_FOR_USER
                || snapshot.getPreparationSession() == null
                || !session.getId().equals(snapshot.getPreparationSession().getId())) {
            throw new BusinessValidationException(
                    "Refresh is available only for the current paused preparation. Saved application history is unchanged.");
        }
        if (Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "select exists(select 1 from application_locks where application_id=? and lock_state in ('ARCHIVED','SUBMITTED'))",
                        Boolean.class,
                        app))) {
            throw new BusinessValidationException(
                    "This application is archived or submitted. Its saved history remains available.");
        }
        String url = application.getJobOpportunity().getApplicationUrl();
        if (!Objects.equals(url, snapshot.getFormTarget().getNormalizedFormUrl())) {
            throw new BusinessValidationException(
                    "The application link changed. Review preparation before refreshing.");
        }
        if (Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "select exists(select 1 from supervised_browser_sessions where application_id=? and ended_at is null) or exists(select 1 from application_execution_operations where application_id=? and state in ('AUTHORIZED','DISPATCHED','RUNNING','PREPARING','FILLING','UPLOADING','VERIFYING','SUBMITTING')) or exists(select 1 from application_batch_items where application_id=? and state in ('CLAIMED','RUNNING','PREPARING'))",
                        Boolean.class,
                        app,
                        app,
                        app))) {
            throw new BusinessValidationException(
                    "Wait for the active application session before refreshing its questions.");
        }
        return new ReinspectionContext(
                session.getId(), snapshot.getId(), snapshot.getSnapshotFingerprint(), url);
    }

    public SnapshotResponse saveReinspection(
            Long app, ReinspectionContext expected, SnapshotInput input) {
        return saveReinspection(app, expected, input, false);
    }

    public SnapshotResponse saveReinspection(
            Long app, ReinspectionContext expected, SnapshotInput input, boolean reuseUnchanged) {
        applications.lockForMaterialSelectionById(app).orElseThrow();
        if (!expected.equals(reinspectionContext(app))) {
            throw new BusinessValidationException(
                    "The saved form changed during refresh. Reload its current questions.");
        }
        if (input == null
                || input.identity() == null
                || !expected.url().equals(input.identity().normalizedFormUrl())) {
            throw new BusinessValidationException(
                    "The refreshed employer identity did not match this application.");
        }
        var session = preparationSessions.findById(expected.sessionId()).orElseThrow();
        var result = reconcile(app, session, input, reuseUnchanged);
        session.refreshObservation(result.fingerprint());
        // Existing queue rows retain IDs and authored history. A semantic contract change revokes
        // only that question's answer authority.
        if (questionQueue != null) {
            for (var q :
                    questions.findBySnapshotIdOrderByDisplayOrderAscExternalQuestionIdAsc(
                            result.id())) {
                var prior =
                        questionQueue.all(app).stream()
                                .filter(
                                        a ->
                                                Objects.equals(
                                                        a.externalQuestionKey(),
                                                        q.getExternalQuestionId()))
                                .findFirst()
                                .orElse(null);
                if (prior != null && q.isActive()) {
                    questionQueue.reconcileObserved(
                            app, q, prior.canonicalQuestionKey(), prior.classification(), false);
                }
            }
        }
        if (applicantFacts != null) {
            applicantFacts.reconcile(app);
        }
        return result;
    }

    // Internal adapter contract. No HTTP write endpoint is exposed.
    public SnapshotResponse reconcile(Long applicationId, SnapshotInput input) {
        return reconcile(applicationId, null, input);
    }

    public SnapshotResponse reconcile(
            Long applicationId,
            ApplicationPreparationSession preparationSession,
            SnapshotInput input) {
        return reconcile(applicationId, preparationSession, input, false);
    }

    private SnapshotResponse reconcile(
            Long applicationId,
            ApplicationPreparationSession preparationSession,
            SnapshotInput input,
            boolean reuseUnchanged) {
        application(applicationId);
        ApplicationFormTarget target =
                targets.findByApplicationId(applicationId)
                        .orElseThrow(
                                () ->
                                        new BusinessValidationException(
                                                "Initialize preparation before recording form observations"));
        confirmIdentity(target, input == null ? null : input.identity());
        if (input.jobContext() != null && jobContexts != null) {
            var app = application(applicationId);
            var source = input.jobContext();
            // Missing context only: never replace an existing applicant-edited description.
            if (jobContexts.currentJobFingerprint(applicationId) == null) {
                com.chengukargbo.careeros.generation.JobContextAcquisitionService
                        .validateBrowserPosting(
                                target.getNormalizedFormUrl(),
                                app.getJobOpportunity().getPositionTitle(),
                                source);
                jobContexts.recordOfficial(applicationId, source);
            }
        }
        List<QuestionSpec> incoming = normalize(input);
        Map<String, ApplicantFieldEvidence> evidence = new TreeMap<>();
        for (var question : input.questions()) {
            if (question.fieldEvidence() != null) {
                try {
                    question.fieldEvidence().validate();
                } catch (IllegalArgumentException invalid) {
                    throw new BusinessValidationException(invalid.getMessage());
                }
                evidence.put(question.externalQuestionId().trim(), question.fieldEvidence());
            }
        }
        List<MaterialRequirementSpec> incomingMaterials = normalizeMaterials(input);
        String customContract = CustomObservationContracts.validateAndSerialize(input);
        FormObservationSnapshot previous =
                snapshots
                        .findFirstByFormTargetApplicationIdOrderBySequenceNumberDesc(applicationId)
                        .orElse(null);
        Map<String, ObservedQuestion> previousById =
                previous == null ? Map.of() : index(previous.getQuestions());

        List<QuestionSpec> complete = new ArrayList<>(incoming);
        Set<String> incomingIds = new HashSet<>();
        incoming.forEach(question -> incomingIds.add(question.externalId()));
        previousById.values().stream()
                .filter(ObservedQuestion::isActive)
                .filter(question -> !incomingIds.contains(question.getExternalQuestionId()))
                .map(this::inactive)
                .forEach(complete::add);
        complete.sort(
                Comparator.comparingInt(QuestionSpec::displayOrder)
                        .thenComparing(QuestionSpec::externalId));

        int sequence = previous == null ? 1 : previous.getSequenceNumber() + 1;
        String snapshotHash =
                hash(
                        target.getNormalizedFormUrl(),
                        Objects.toString(target.getExternalRequisitionId(), ""),
                        Objects.toString(target.getExternalFormKey(), ""),
                        fingerprint(complete),
                        incomingMaterials.toString());
        if (!evidence.isEmpty()) {
            snapshotHash =
                    hash(
                            snapshotHash,
                            new tools.jackson.databind.ObjectMapper().writeValueAsString(evidence));
        }
        if (customContract != null) {
            snapshotHash = hash(snapshotHash, customContract);
        }
        if (reuseUnchanged
                && previous != null
                && snapshotHash.equals(previous.getSnapshotFingerprint())) {
            return SnapshotResponse.from(previous);
        }
        FormObservationSnapshot snapshot =
                new FormObservationSnapshot(target, preparationSession, sequence, snapshotHash);
        snapshot.customContract(customContract);
        for (QuestionSpec spec : complete) {
            ObservedQuestion prior = previousById.get(spec.externalId());
            List<OptionSpec> reconciledOptions = reconcileOptions(spec, prior);
            ObservedQuestion question =
                    new ObservedQuestion(
                            snapshot,
                            spec.externalId(),
                            spec.text(),
                            spec.answerType(),
                            spec.required(),
                            spec.pageKey(),
                            spec.active(),
                            spec.displayOrder(),
                            unchangedAnswerContract(
                                            prior,
                                            spec,
                                            reconciledOptions,
                                            evidence.get(spec.externalId()))
                                    ? prior.getQuestionFingerprint()
                                    : evidence.containsKey(spec.externalId())
                                            ? hash(
                                                    questionFingerprint(spec, reconciledOptions),
                                                    new tools.jackson.databind.ObjectMapper()
                                                            .writeValueAsString(
                                                                    evidence.get(
                                                                            spec.externalId())))
                                            : questionFingerprint(spec, reconciledOptions));
            question.context(spec.context());
            question.fieldEvidence(evidence.get(spec.externalId()));
            reconciledOptions.forEach(
                    option ->
                            question.add(
                                    new ObservedOption(
                                            question,
                                            option.externalId(),
                                            option.value(),
                                            option.label(),
                                            option.displayOrder(),
                                            option.active())));
            snapshot.add(question);
        }
        incomingMaterials.forEach(
                requirement ->
                        snapshot.add(
                                new ObservedMaterialRequirement(
                                        snapshot,
                                        requirement.externalId(),
                                        requirement.materialType(),
                                        requirement.label(),
                                        requirement.required(),
                                        requirement.acceptTypes(),
                                        requirement.displayOrder(),
                                        requirement.pageKey())));
        try {
            var saved = snapshots.saveAndFlush(snapshot);
            if (questionQueue != null) {
                for (var question : saved.getQuestions()) {
                    if (question.getContext() != null && question.getContext().survey()) {
                        if (question.isActive()) {
                            questionQueue.reconcileObserved(
                                    applicationId,
                                    question,
                                    null,
                                    com.chengukargbo.careeros.questions.QuestionEnums.Classification
                                            .SENSITIVE,
                                    false);
                        } else {
                            questionQueue.retireObserved(applicationId, question);
                        }
                    }
                }
            }
            if (applicantFacts != null) {
                applicantFacts.reconcile(applicationId);
            }
            if (readinessEvents != null) {
                readinessEvents.publishEvent(
                        com.chengukargbo.careeros.automation.PreparationReadinessChanged
                                .application(applicationId));
            }
            return SnapshotResponse.from(saved);
        } catch (RuntimeException primary) {
            throw SnapshotPersistenceFailure.flush(
                    primary,
                    snapshot.getId() != null,
                    snapshot.getId() != null
                            && (!complete.isEmpty() || !incomingMaterials.isEmpty()));
        }
    }

    @Transactional(readOnly = true)
    public List<SnapshotResponse> snapshots(Long applicationId) {
        application(applicationId);
        return snapshots
                .findByFormTargetApplicationIdOrderBySequenceNumberDesc(applicationId)
                .stream()
                .map(SnapshotResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public String customContract(Long applicationId, Long snapshotId) {
        return snapshots
                .findByIdAndFormTargetApplicationId(snapshotId, applicationId)
                .orElseThrow(
                        () ->
                                new BusinessValidationException(
                                        "Form observation snapshot not found"))
                .getCustomContractJson();
    }

    @Transactional(readOnly = true)
    public List<QuestionResponse> latestQuestions(Long applicationId) {
        application(applicationId);
        return snapshots
                .findFirstByFormTargetApplicationIdOrderBySequenceNumberDesc(applicationId)
                .map(snapshot -> questionResponses(snapshot.getId()))
                .orElseGet(List::of);
    }

    @Transactional(readOnly = true)
    public List<QuestionResponse> snapshotQuestions(Long applicationId, Long snapshotId) {
        application(applicationId);
        FormObservationSnapshot snapshot =
                snapshots
                        .findByIdAndFormTargetApplicationId(snapshotId, applicationId)
                        .orElseThrow(
                                () ->
                                        new BusinessValidationException(
                                                "Form observation snapshot not found"));
        return questionResponses(snapshot.getId());
    }

    @Transactional(readOnly = true)
    public List<MaterialRequirementResponse> latestMaterialRequirements(Long applicationId) {
        application(applicationId);
        return snapshots
                .findFirstByFormTargetApplicationIdOrderBySequenceNumberDesc(applicationId)
                .map(snapshot -> materialRequirementResponses(snapshot.getId()))
                .orElseGet(List::of);
    }

    @Transactional(readOnly = true)
    public List<MaterialRequirementResponse> snapshotMaterialRequirements(
            Long applicationId, Long snapshotId) {
        application(applicationId);
        FormObservationSnapshot snapshot =
                snapshots
                        .findByIdAndFormTargetApplicationId(snapshotId, applicationId)
                        .orElseThrow(
                                () ->
                                        new BusinessValidationException(
                                                "Form observation snapshot not found"));
        return materialRequirementResponses(snapshot.getId());
    }

    private List<MaterialRequirementResponse> materialRequirementResponses(Long snapshotId) {
        return materialRequirements
                .findBySnapshotIdOrderByDisplayOrderAscExternalFieldIdAsc(snapshotId)
                .stream()
                .map(MaterialRequirementResponse::from)
                .toList();
    }

    private List<QuestionResponse> questionResponses(Long snapshotId) {
        return questions
                .findBySnapshotIdOrderByDisplayOrderAscExternalQuestionIdAsc(snapshotId)
                .stream()
                .map(QuestionResponse::from)
                .toList();
    }

    private List<QuestionSpec> normalize(SnapshotInput input) {
        if (input == null || input.questions() == null) {
            throw new BusinessValidationException("Observed questions are required");
        }
        Set<String> ids = new HashSet<>();
        List<QuestionSpec> result = new ArrayList<>();
        for (QuestionInput question : input.questions()) {
            if (question.context() != null) {
                try {
                    question.context().validate();
                    if (!question.context()
                            .canonicalIdentity()
                            .equals(question.externalQuestionId())) {
                        throw new IllegalArgumentException(
                                "Question identity does not match source context");
                    }
                } catch (IllegalArgumentException e) {
                    throw new BusinessValidationException(e.getMessage());
                }
            }
            if (question.externalQuestionId() != null
                    && question.externalQuestionId().startsWith("survey:")
                    && question.context() == null) {
                throw new BusinessValidationException("Survey provenance is required");
            }
            String id =
                    required(
                            question.externalQuestionId(), "External question ID is required", 200);
            if (!ids.add(id)) {
                throw new BusinessValidationException("Duplicate external question ID: " + id);
            }
            if (question.answerType() == null) {
                throw new BusinessValidationException("Question answer type is required");
            }
            result.add(
                    new QuestionSpec(
                            id,
                            required(question.questionText(), "Question text is required", 1000),
                            question.answerType(),
                            question.required(),
                            required(question.pageKey(), "Question page key is required", 200),
                            question.displayOrder(),
                            normalizeOptions(question.options()),
                            question.availability() == null
                                    || question.availability()
                                            == ObservationDtos.Availability.AVAILABLE,
                            question.context()));
        }
        result.sort(
                Comparator.comparingInt(QuestionSpec::displayOrder)
                        .thenComparing(QuestionSpec::externalId));
        return result;
    }

    private void confirmIdentity(ApplicationFormTarget target, FormIdentityInput input) {
        if (input == null) {
            return;
        }
        String normalizedUrl = urls.normalize(input.normalizedFormUrl());
        if (normalizedUrl == null) {
            throw new BusinessValidationException(
                    "Observed form identity requires a valid form URL");
        }
        target.observeIdentity(
                normalizedUrl,
                optional(input.externalRequisitionId(), 200),
                optional(input.externalFormKey(), 200));
        targets.save(target);
    }

    private List<OptionSpec> normalizeOptions(List<OptionInput> input) {
        if (input == null) {
            return List.of();
        }
        Set<String> externalIds = new HashSet<>();
        List<OptionSpec> result = new ArrayList<>();
        for (OptionInput option : input) {
            String value = required(option.value(), "Option value is required", 1000);
            String externalId =
                    required(option.externalOptionId(), "External option ID is required", 200);
            if (!externalIds.add(externalId)) {
                throw new BusinessValidationException(
                        "Duplicate external option ID: " + externalId);
            }
            result.add(
                    new OptionSpec(
                            externalId,
                            value,
                            required(option.label(), "Option label is required", 1000),
                            option.displayOrder(),
                            true));
        }
        result.sort(
                Comparator.comparingInt(OptionSpec::displayOrder)
                        .thenComparing(OptionSpec::externalId));
        return result;
    }

    private List<MaterialRequirementSpec> normalizeMaterials(SnapshotInput input) {
        if (input == null || input.materialRequirements() == null) {
            return List.of();
        }
        Set<String> ids = new HashSet<>();
        List<MaterialRequirementSpec> result = new ArrayList<>();
        for (MaterialRequirementInput requirement : input.materialRequirements()) {
            String id =
                    required(
                            requirement.externalFieldId(),
                            "External material field ID is required",
                            200);
            if (!ids.add(id)) {
                throw new BusinessValidationException(
                        "Duplicate external material field ID: " + id);
            }
            if (requirement.materialType() == null) {
                throw new BusinessValidationException("Material type is required");
            }
            result.add(
                    new MaterialRequirementSpec(
                            id,
                            requirement.materialType(),
                            required(requirement.label(), "Material field label is required", 1000),
                            requirement.required(),
                            optional(requirement.acceptTypes(), 1000),
                            requirement.displayOrder(),
                            required(requirement.pageKey(), "Material page key is required", 200)));
        }
        result.sort(
                Comparator.comparingInt(MaterialRequirementSpec::displayOrder)
                        .thenComparing(MaterialRequirementSpec::externalId));
        return result;
    }

    private List<OptionSpec> reconcileOptions(QuestionSpec current, ObservedQuestion prior) {
        List<OptionSpec> result = new ArrayList<>(current.options());
        if (prior != null && current.active()) {
            Set<String> currentExternalIds = new HashSet<>();
            current.options().forEach(option -> currentExternalIds.add(option.externalId()));
            prior.getOptions().stream()
                    .filter(ObservedOption::isActive)
                    .filter(option -> !currentExternalIds.contains(option.getExternalOptionId()))
                    .map(
                            option ->
                                    new OptionSpec(
                                            option.getExternalOptionId(),
                                            option.getOptionValue(),
                                            option.getOptionLabel(),
                                            option.getDisplayOrder(),
                                            false))
                    .forEach(result::add);
        }
        result.sort(
                Comparator.comparingInt(OptionSpec::displayOrder)
                        .thenComparing(OptionSpec::externalId));
        return result;
    }

    private QuestionSpec inactive(ObservedQuestion question) {
        return new QuestionSpec(
                question.getExternalQuestionId(),
                question.getQuestionText(),
                question.getAnswerType(),
                question.isRequired(),
                question.getPageKey(),
                question.getDisplayOrder(),
                question.getOptions().stream()
                        .map(
                                option ->
                                        new OptionSpec(
                                                option.getExternalOptionId(),
                                                option.getOptionValue(),
                                                option.getOptionLabel(),
                                                option.getDisplayOrder(),
                                                false))
                        .toList(),
                false,
                question.getContext());
    }

    private Map<String, ObservedQuestion> index(List<ObservedQuestion> values) {
        Map<String, ObservedQuestion> result = new HashMap<>();
        values.forEach(value -> result.put(value.getExternalQuestionId(), value));
        return result;
    }

    private boolean unchangedAnswerContract(
            ObservedQuestion prior,
            QuestionSpec current,
            List<OptionSpec> options,
            ApplicantFieldEvidence evidence) {
        if (prior == null
                || prior.isActive() != current.active()
                || prior.getAnswerType() != current.answerType()
                || prior.isRequired() != current.required()
                || !Objects.equals(prior.getContext(), current.context())) {
            return false;
        }
        String before = ApplicantFactSemanticResolver.normalize(prior.getQuestionText()),
                after = ApplicantFactSemanticResolver.normalize(current.text());
        if (!before.equals(after)) {
            return false;
        }
        var old = prior.getFieldEvidence();
        if (!Objects.equals(
                        old == null ? null : old.instructions(),
                        evidence == null ? null : evidence.instructions())
                || !Objects.equals(
                        old == null ? null : old.placeholder(),
                        evidence == null ? null : evidence.placeholder())) {
            return false;
        }
        if (evidence != null
                && (ApplicantFactSemanticResolver.otherPersonOrAddressScope(evidence.scopeLabel())
                        || ApplicantFactSemanticResolver.otherPersonOrAddressScope(
                                evidence.inputName())
                        || ApplicantFactSemanticResolver.otherPersonOrAddressScope(
                                evidence.inputId()))) {
            return false;
        }
        if (!Objects.equals(
                old == null ? null : old.conditionalControlId(),
                evidence == null ? null : evidence.conditionalControlId())) {
            return false;
        }
        if (old != null
                && evidence != null
                && (!Objects.equals(old.inputType(), evidence.inputType())
                        || !Objects.equals(old.autocomplete(), evidence.autocomplete())
                        || !Objects.equals(old.scopeLabel(), evidence.scopeLabel()))) {
            return false;
        }
        if (!Objects.equals(
                old == null ? null : old.maxLength(),
                evidence == null ? null : evidence.maxLength())) {
            return false;
        }
        // Learning that no extra native restriction exists does not invalidate an unchanged
        // approved value.
        // Pattern/range changes are material; transient validation messages are diagnostics.
        if (!answerConstraints(old).equals(answerConstraints(evidence))) {
            return false;
        }
        if ((old != null && old.requiresStructuredSelection())
                != (evidence != null && evidence.requiresStructuredSelection())) {
            return false;
        }
        var priorOptions =
                prior.getOptions().stream()
                        .filter(ObservedOption::isActive)
                        .map(
                                o ->
                                        List.of(
                                                o.getExternalOptionId(),
                                                o.getOptionValue(),
                                                o.getOptionLabel()))
                        .sorted(Comparator.comparing(Object::toString))
                        .toList();
        var currentOptions =
                options.stream()
                        .filter(OptionSpec::active)
                        .map(o -> List.of(o.externalId(), o.value(), o.label()))
                        .sorted(Comparator.comparing(Object::toString))
                        .toList();
        return priorOptions.equals(currentOptions);
    }

    private List<String> answerConstraints(ApplicantFieldEvidence field) {
        var value = field == null ? null : field.constraints();
        return value == null
                ? List.of("", "", "")
                : List.of(
                        Objects.toString(value.pattern(), ""),
                        Objects.toString(value.min(), ""),
                        Objects.toString(value.max(), ""));
    }

    private String questionFingerprint(QuestionSpec question, List<OptionSpec> options) {
        return hash(
                question.externalId(),
                question.text(),
                question.answerType().name(),
                Boolean.toString(question.required()),
                question.pageKey(),
                Boolean.toString(question.active()),
                (question.context() != null && question.context().survey()
                        ? hash(
                                        options.stream()
                                                .map(
                                                        o ->
                                                                hash(
                                                                        o.externalId(),
                                                                        o.value(),
                                                                        o.label(),
                                                                        Boolean.toString(
                                                                                o.active())))
                                                .sorted()
                                                .toArray(String[]::new))
                                + new com.chengukargbo.careeros.questions.QuestionContextConverter()
                                        .convertToDatabaseColumn(question.context())
                        : options.toString()));
    }

    private String fingerprint(List<QuestionSpec> questions) {
        return hash(questions.toString());
    }

    private String hash(String... values) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (String value : values) {
                byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
                digest.update(Integer.toString(bytes.length).getBytes(StandardCharsets.UTF_8));
                digest.update((byte) ':');
                digest.update(bytes);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private String required(String value, String message, int max) {
        String result = optional(value, max);
        if (result == null) {
            throw new BusinessValidationException(message);
        }
        return result;
    }

    private String optional(String value, int max) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String result = value.trim();
        if (result.length() > max) {
            throw new BusinessValidationException(
                    "Observed form value must not exceed " + max + " characters");
        }
        return result;
    }

    private Application application(Long id) {
        return applications.findById(id).orElseThrow(() -> new ApplicationNotFoundException(id));
    }

    private record QuestionSpec(
            String externalId,
            String text,
            com.chengukargbo.careeros.questions.QuestionEnums.AnswerType answerType,
            boolean required,
            String pageKey,
            int displayOrder,
            List<OptionSpec> options,
            boolean active,
            com.chengukargbo.careeros.questions.QuestionContext context) {}

    private record OptionSpec(
            String externalId, String value, String label, int displayOrder, boolean active) {}

    private record MaterialRequirementSpec(
            String externalId,
            com.chengukargbo.careeros.preparation.PreparationEnums.MaterialType materialType,
            String label,
            boolean required,
            String acceptTypes,
            int displayOrder,
            String pageKey) {}
}

package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.questions.QuestionContext;
import com.chengukargbo.careeros.questions.QuestionEnums.*;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/** Shared identity and current authority contract. Resolution grants no employer mutation authority. */
@Service
@Transactional(readOnly = true)
public class ApplicantFactResolutionService {
    public record Resolution(
            String externalId,
            String employerLabel,
            String canonicalIdentity,
            String canonicalKey,
            double confidence,
            String mappingEvidence,
            String authoritySource,
            String verifiedValue,
            boolean requiresHumanConfirmation,
            List<PreparationAuthorityService.FactComponent> components) {}

    private final ApplicantFactSemanticResolver semantics;
    private final PreparationAuthorityService authority;
    private final FormObservationSnapshotRepository snapshots;
    private final ObservedQuestionRepository questions;
    private ObservedQuestionMappingService mappings;
    private ObservedQuestionMappingRepository mappingRecords;
    private com.chengukargbo.careeros.questions.QuestionQueueService queue;
    private com.chengukargbo.careeros.applications.ApplicationRepository applications;
    private com.chengukargbo.careeros.generation.ApplicantResumeContextResolver resumeContexts;
    private com.chengukargbo.careeros.resume.ResumeExtractionService resumes;

    public ApplicantFactResolutionService(
            ApplicantFactSemanticResolver semantics,
            PreparationAuthorityService authority,
            FormObservationSnapshotRepository snapshots,
            ObservedQuestionRepository questions) {
        this.semantics = semantics;
        this.authority = authority;
        this.snapshots = snapshots;
        this.questions = questions;
    }

    @org.springframework.beans.factory.annotation.Autowired
    void lifecycle(
            ObservedQuestionMappingService m,
            ObservedQuestionMappingRepository records,
            com.chengukargbo.careeros.questions.QuestionQueueService q,
            com.chengukargbo.careeros.applications.ApplicationRepository a) {
        mappings = m;
        mappingRecords = records;
        queue = q;
        applications = a;
    }

    @org.springframework.beans.factory.annotation.Autowired
    void professional(
            com.chengukargbo.careeros.generation.ApplicantResumeContextResolver c,
            com.chengukargbo.careeros.resume.ResumeExtractionService r) {
        resumeContexts = c;
        resumes = r;
    }

    public ApplicantFactSemanticResolver.Mapping identify(ObservedQuestion q) {
        if (!ordinary(q)
                || q.getContext() != null
                        && ApplicantFactSemanticResolver.otherPersonOrAddressScope(
                                q.getContext().sectionLabel())) {
            return new ApplicantFactSemanticResolver.Mapping(
                    null,
                    null,
                    0,
                    "Survey or unknown question scope requires explicit review",
                    true);
        }
        var mapping =
                semantics.resolve(
                        q.getQuestionText(),
                        q.getAnswerType(),
                        q.getExternalQuestionId(),
                        q.getFieldEvidence());
        if (!mapping.requiresHumanConfirmation()) {
            return mapping;
        }
        var evidence = q.getFieldEvidence();
        if (evidence != null
                && (ApplicantFactSemanticResolver.otherPersonOrAddressScope(evidence.scopeLabel())
                        || ApplicantFactSemanticResolver.otherPersonOrAddressScope(
                                evidence.inputName())
                        || ApplicantFactSemanticResolver.otherPersonOrAddressScope(
                                evidence.inputId()))) {
            return mapping;
        }
        if (evidence != null
                && evidence.inputType() != null
                && !Set.of("text", "number", "textarea", "select", "checkbox", "radio")
                        .contains(evidence.inputType())) {
            return mapping;
        }
        // Opaque legacy IDs cannot supply the meaning of experience or eligibility questions.
        if (q.getQuestionText().matches("(?:id|name):.*")
                || q.getQuestionText().startsWith("survey:")) {
            return mapping;
        }
        return authority
                .conditionalKey(q.getQuestionText(), q.getAnswerType())
                .map(
                        key ->
                                new ApplicantFactSemanticResolver.Mapping(
                                        ApplicantFactSemanticResolver.Identity
                                                .CONDITIONAL_APPROVED_FACT,
                                        key,
                                        1.0,
                                        "Exact reusable conditional question wording and compatible answer type",
                                        false))
                .orElse(mapping);
    }

    public PreparationAuthorityService.Authority resolve(ObservedQuestion q, String key) {
        if (!ordinary(q)) {
            return authority.resolve((String) null);
        }
        if (key != null
                && Set.of(
                                "first_name",
                                "last_name",
                                "full_name",
                                "preferred_name",
                                "email",
                                "phone",
                                "city_state",
                                "city_state_abbreviation",
                                "city_state_country",
                                "city",
                                "state_region",
                                "country",
                                "postal_code",
                                "portfolio_url",
                                "github_url",
                                "linkedin_url",
                                "education_credential",
                                "current_employer",
                                "current_job_title")
                        .contains(key)
                && !Objects.equals(key, identify(q).canonicalKey())) {
            return authority.resolve((String) null);
        }
        var value = authority.resolve(key, q.getQuestionText());
        if (Set.of("work_authorization", "sponsorship_required").contains(Objects.toString(key, ""))
                && Objects.equals(key, identify(q).canonicalKey())
                && value.source()
                        != PreparationAuthorityService.Source.CONFLICTING_VERIFIED_VALUES) {
            var saved = authority.savedEligibility(key, q.getQuestionText());
            if (saved != null
                    && saved.source()
                            == PreparationAuthorityService.Source.CONFLICTING_VERIFIED_VALUES) {
                return saved;
            }
            if (saved != null && saved.available()) {
                String previous =
                        value.safeValue() == null
                                ? null
                                : value.safeValue()
                                        .toLowerCase(Locale.ROOT)
                                        .replace("yes", "true")
                                        .replace("no", "false");
                if (value.available() && !Objects.equals(previous, saved.safeValue())) {
                    return new PreparationAuthorityService.Authority(
                            PreparationAuthorityService.Source.CONFLICTING_VERIFIED_VALUES,
                            false,
                            null);
                }
                value =
                        new PreparationAuthorityService.Authority(
                                saved.source(),
                                true,
                                q.getAnswerType() == AnswerType.SINGLE_SELECT
                                        ? ("true".equals(saved.safeValue()) ? "Yes" : "No")
                                        : saved.safeValue(),
                                saved.components());
            }
        }
        if ("writing_qualification".equals(key)
                && Objects.equals(key, identify(q).canonicalKey())
                && !value.available()
                && value.source() != PreparationAuthorityService.Source.CONFLICTING_VERIFIED_VALUES
                && resumeContexts != null) {
            try {
                var app =
                        applications
                                .findById(q.getSnapshot().getFormTarget().getApplication().getId())
                                .orElseThrow();
                var trusted = resumeContexts.resolve(app);
                var material = app.getResumeMaterial() == null ? trusted : app.getResumeMaterial();
                var structure = resumes.requireStructure(material.getId());
                var supporting =
                        ResumeWritingQualification.supporting(
                                q.getQuestionText(),
                                structure,
                                java.time.LocalDate.now(java.time.Clock.systemUTC()));
                if (!supporting.isEmpty()) {
                    var evidence =
                            supporting.stream()
                                    .map(
                                            r ->
                                                    new PreparationAuthorityService.FactComponent(
                                                            key,
                                                            r.startDate()
                                                                    + " — "
                                                                    + r.endDate()
                                                                    + ": "
                                                                    + String.join(
                                                                            "; ",
                                                                            r.responsibilities()),
                                                            "VERIFIED_RESUME:"
                                                                    + material.getId()
                                                                    + ":lines:"
                                                                    + r.provenance().startLine()
                                                                    + "-"
                                                                    + r.provenance().endLine(),
                                                            material.getContentSha256()))
                                    .toList();
                    return new PreparationAuthorityService.Authority(
                            PreparationAuthorityService.Source.VERIFIED_RESUME,
                            true,
                            q.getAnswerType() == AnswerType.BOOLEAN ? "true" : "Yes",
                            evidence);
                }
            } catch (
                    com.chengukargbo.careeros.common.exception.BusinessValidationException
                            unavailable) {
                /* Ask only when trusted evidence cannot establish the qualification. */
            }
        }
        if ("experience_duration".equals(key)
                && value.available()
                && q.getAnswerType() == AnswerType.SINGLE_SELECT
                && !options.resolve(q, value.safeValue()).available()) {
            var parsed = ExperienceQuestion.parse(q.getQuestionText(), q.getAnswerType());
            if (parsed.isPresent()) {
                String candidate =
                        value.safeValue() + " " + parsed.get().unit().toLowerCase(Locale.ROOT);
                if (options.resolve(q, candidate).available()) {
                    value =
                            new PreparationAuthorityService.Authority(
                                    value.source(), true, candidate, value.components());
                }
            }
        }
        if (value.available() && !valid(key, value.safeValue())) {
            return authority.resolve((String) null);
        }
        if (!Set.of("education_credential", "current_employer", "current_job_title")
                        .contains(Objects.toString(key, ""))
                || value.available()
                || value.source() == PreparationAuthorityService.Source.CONFLICTING_VERIFIED_VALUES
                || resumeContexts == null) {
            return value;
        }
        // Only an exact, singular, current, digest-bound credential. Never rank, rewrite or infer a
        // degree.
        try {
            var app =
                    applications
                            .findById(q.getSnapshot().getFormTarget().getApplication().getId())
                            .orElseThrow();
            var material = resumeContexts.resolve(app);
            var structure = resumes.requireStructure(material.getId());
            if (Set.of("current_employer", "current_job_title").contains(key)) {
                var roles =
                        structure.employment().stream()
                                .filter(
                                        com.chengukargbo.careeros.resume.StructuredResume.Employment
                                                ::current)
                                .toList();
                if (roles.size() != 1 || roles.getFirst().provenance() == null) {
                    return value;
                }
                String exact =
                        "current_employer".equals(key)
                                ? roles.getFirst().employer()
                                : roles.getFirst().title();
                return exact == null || exact.isBlank()
                        ? value
                        : new PreparationAuthorityService.Authority(
                                PreparationAuthorityService.Source.VERIFIED_RESUME, true, exact);
            }
            var records = structure.education();
            if (records.size() != 1 || records.getFirst().provenance() == null) {
                return value;
            }
            String credential = records.getFirst().credential();
            if (credential != null && !credential.isBlank()) {
                return new PreparationAuthorityService.Authority(
                        PreparationAuthorityService.Source.VERIFIED_RESUME, true, credential);
            }
        } catch (
                com.chengukargbo.careeros.common.exception.BusinessValidationException
                        unavailable) {
            return value;
        }
        return value;
    }

    private boolean valid(String key, String value) {
        if (value == null || value.isBlank() || value.length() > 10000) {
            return false;
        }
        if ("email".equals(key)) {
            return value.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+");
        }
        if ("phone".equals(key)) {
            String digits = value.replaceAll("[^0-9]", "");
            return digits.length() >= 7 && digits.length() <= 15 && !value.matches(".*[A-Za-z].*");
        }
        if (key != null && key.endsWith("_url")) {
            try {
                var uri = java.net.URI.create(value);
                return Set.of("https", "http").contains(Objects.toString(uri.getScheme(), ""))
                        && uri.getHost() != null
                        && uri.getUserInfo() == null;
            } catch (IllegalArgumentException invalid) {
                return false;
            }
        }
        return true;
    }

    private ProviderOptionSelectionResolver options =
            new ProviderOptionSelectionResolver(new tools.jackson.databind.ObjectMapper());

    @org.springframework.beans.factory.annotation.Autowired
    void options(ProviderOptionSelectionResolver value) {
        options = value;
    }

    private boolean controlReady(
            ObservedQuestion question, PreparationAuthorityService.Authority value) {
        return !(question.getFieldEvidence() != null
                        && question.getFieldEvidence().requiresStructuredSelection())
                && value.available()
                && (question.getAnswerType() != AnswerType.SINGLE_SELECT
                        || options.resolve(question, value.safeValue()).available());
    }

    /** Applicant reference only: a known value does not prove a custom control can be executed. */
    public String referenceValue(ObservedQuestion question) {
        return referenceAuthority(question).safeValue();
    }

    private PreparationAuthorityService.Authority referenceAuthority(ObservedQuestion question) {
        var meaning = identify(question);
        if (meaning.requiresHumanConfirmation()) {
            return authority.resolve((String) null);
        }
        var value = resolve(question, meaning.canonicalKey());
        return value.available() && valid(meaning.canonicalKey(), value.safeValue())
                ? value
                : authority.resolve((String) null);
    }

    /** Answer collection and browser execution are separate: never request a known fact
     * merely because its employer control cannot yet be safely selected. */
    public boolean knownAnswerAwaitingControl(Long app, String externalId) {
        return currentQuestion(app, externalId)
                .map(
                        q -> {
                            if (!ordinary(q)) {
                                return false;
                            }
                            var meaning = identify(q);
                            var value = referenceAuthority(q);
                            if (meaning.requiresHumanConfirmation()
                                    || !value.available()
                                    || controlReady(q, value)) {
                                return false;
                            }
                            if (mappingRecords != null) {
                                var mapping =
                                        mappingRecords
                                                .findByFormTargetApplicationIdAndExternalQuestionId(
                                                        app, externalId)
                                                .orElse(null);
                                if (mapping != null
                                        && (mapping.getMappingState()
                                                        != QuestionMappingEnums.MappingState
                                                                .CONFIRMED
                                                || !Objects.equals(
                                                        mapping.getCanonicalQuestionKey(),
                                                        meaning.canonicalKey()))) {
                                    return false;
                                }
                            }
                            if (queue == null) {
                                return false;
                            }
                            var saved =
                                    queue.all(app).stream()
                                            .filter(
                                                    a ->
                                                            Objects.equals(
                                                                    a.externalQuestionKey(),
                                                                    externalId))
                                            .findFirst()
                                            .orElse(null);
                            // Do not replace an applicant's draft, explicit answer, block or
                            // changed question.
                            return saved == null
                                    || Objects.equals(
                                                    saved.observedFingerprint(),
                                                    q.getQuestionFingerprint())
                                            && saved.status() != Status.BLOCKED
                                            && saved.classification() != Classification.SENSITIVE
                                            && saved.approvedAnswer() == null
                                            && saved.proposedAnswer() == null;
                        })
                .orElse(false);
    }

    public boolean staleExperienceAnswer(Long app, ObservedQuestion question, String answer) {
        if (answer == null || answer.isBlank()) {
            return false;
        }
        if (ApplicantFactSemanticResolver.ageThreshold(question.getQuestionText()).isPresent()) {
            var current = resolve(question, identify(question).canonicalKey());
            if (current.source()
                    == PreparationAuthorityService.Source.CONFLICTING_VERIFIED_VALUES) {
                return true;
            }
            if (current.available()) {
                if (Objects.equals(current.safeValue(), answer)) {
                    return false;
                }
                var before = options.resolve(question, answer);
                var now = options.resolve(question, current.safeValue());
                return !(before.available()
                        && now.available()
                        && Objects.equals(before.executableValue(), now.executableValue()));
            }
        }
        return authority.staleExperienceAnswer(
                app, question.getExternalQuestionId(), question.getQuestionText(), answer);
    }

    public String profileVersion() {
        return authority.profileVersion();
    }

    public PreparationAuthorityService.Authority resolveCurrent(
            Long app, String externalId, String key, String fingerprint) {
        return current(app).stream()
                .filter(
                        q ->
                                Objects.equals(q.getExternalQuestionId(), externalId)
                                        && Objects.equals(q.getQuestionFingerprint(), fingerprint))
                .findFirst()
                .map(
                        q -> {
                            var value = resolve(q, key);
                            return controlReady(q, value)
                                    ? value
                                    : authority.resolve((String) null);
                        })
                .orElseGet(() -> authority.resolve((String) null));
    }

    private boolean ordinary(ObservedQuestion q) {
        return q.getContext() == null
                || q.getContext().classification()
                        == QuestionContext.FormClassification.APPLICATION;
    }

    public List<Resolution> get(Long app) {
        return current(app).stream()
                .map(
                        q -> {
                            var mapping = identify(q);
                            if (mapping.identity() == null) {
                                return null;
                            }
                            var value =
                                    q.getFieldEvidence() != null
                                                    && q.getFieldEvidence()
                                                            .requiresStructuredSelection()
                                            ? referenceAuthority(q)
                                            : resolve(q, mapping.canonicalKey());
                            return new Resolution(
                                    q.getExternalQuestionId(),
                                    q.getQuestionText(),
                                    mapping.identity().name(),
                                    mapping.canonicalKey(),
                                    mapping.confidence(),
                                    mapping.evidence(),
                                    value.source().name(),
                                    value.safeValue(),
                                    !controlReady(q, value),
                                    value.components());
                        })
                .filter(Objects::nonNull)
                .toList();
    }

    /** Existing mapping/queue lifecycle, machine provenance, no manual approval, no execution or authority creation. */
    @Transactional
    public int reconcile(Long app) {
        if (mappings == null) {
            return 0;
        }
        var application = applications.lockForMaterialSelectionById(app).orElseThrow();
        if (!Set.of("SAVED", "PREPARING").contains(application.getStatus().name())) {
            return 0;
        }
        int count = 0;
        for (var q : current(app)) {
            var meaning = identify(q);
            if (meaning.requiresHumanConfirmation()
                    || !controlReady(q, resolve(q, meaning.canonicalKey()))) {
                continue;
            }
            var previous =
                    mappingRecords
                            .findByFormTargetApplicationIdAndExternalQuestionId(
                                    app, q.getExternalQuestionId())
                            .orElse(null);
            if (previous != null
                    && (previous.getMappingState() != QuestionMappingEnums.MappingState.CONFIRMED
                            || !Objects.equals(
                                    previous.getCanonicalQuestionKey(), meaning.canonicalKey()))) {
                continue;
            }
            var owned =
                    queue.all(app).stream()
                            .filter(
                                    a ->
                                            Objects.equals(
                                                    q.getExternalQuestionId(),
                                                    a.externalQuestionKey()))
                            .findFirst()
                            .orElse(null);
            if (owned != null
                    && (owned.status() == Status.BLOCKED
                            || owned.classification() == Classification.SENSITIVE
                            || owned.approvedAnswer() != null
                            || owned.proposedAnswer() != null)) {
                continue;
            }
            if (previous != null && owned != null) {
                if (!Objects.equals(owned.observedFingerprint(), q.getQuestionFingerprint())
                        && Objects.equals(owned.canonicalQuestionKey(), meaning.canonicalKey())) {
                    queue.reconcileObserved(
                            app, q, meaning.canonicalKey(), Classification.VERIFIED_REUSABLE, true);
                    count++;
                }
                continue;
            }
            mappings.mapFromAdapter(
                    app,
                    q.getExternalQuestionId(),
                    meaning.canonicalKey(),
                    java.math.BigDecimal.ONE);
            count++;
        }
        return count;
    }

    public Optional<ObservedQuestion> currentQuestion(Long app, String externalId) {
        return current(app).stream()
                .filter(q -> Objects.equals(q.getExternalQuestionId(), externalId))
                .findFirst();
    }

    private List<ObservedQuestion> current(Long app) {
        var snapshot =
                snapshots
                        .findFirstByFormTargetApplicationIdOrderBySequenceNumberDesc(app)
                        .orElse(null);
        return snapshot == null
                ? List.of()
                : questions
                        .findBySnapshotIdOrderByDisplayOrderAscExternalQuestionIdAsc(
                                snapshot.getId())
                        .stream()
                        .filter(ObservedQuestion::isActive)
                        .toList();
    }
}

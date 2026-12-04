package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.applications.*;
import com.chengukargbo.careeros.applications.lock.*;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.generation.*;
import com.chengukargbo.careeros.humanreview.QuestionAssistanceService;
import com.chengukargbo.careeros.materials.*;
import com.chengukargbo.careeros.narratives.*;
import com.chengukargbo.careeros.profile.*;
import com.chengukargbo.careeros.questions.QuestionEnums.AnswerType;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

/** Local planning only. Deliberately has no worker, browser or authority dependencies. */
@Service
@Transactional
public class LocalPreparationPlanningService {
    public record Request(
            Long snapshotId,
            String fingerprint,
            String ephemeralJobDescription,
            String jobSourceIdentity,
            String companySourceIdentity,
            String coverLetterInstruction) {}

    public record Item(
            String externalId,
            boolean providerRequired,
            String category,
            String canonicalKey,
            String value,
            String externalOptionId,
            String source,
            String assistance,
            String explanation) {}

    public record Result(Long id, String fingerprint, String state, String json) {}

    private final ApplicationRepository applications;
    private final FormObservationSnapshotRepository snapshots;
    private final PreparationAuthorityService authority;
    private final ObservedQuestionMappingService mappings;
    private final ExactObservedOptionResolver options;
    private final ApplicationGenerationContextService contexts;
    private final GeneratedCoverLetterService coverLetters;
    private final LocalPreparationPlanRepository plans;
    private final ApplicationLockGuard locks;
    private final ObjectMapper json;
    private final ApplicantProfileRepository profiles;
    private final ApplicationNarrativeService narratives;
    private final ApplicantProfileService profileVersions;

    public LocalPreparationPlanningService(
            ApplicationRepository a,
            FormObservationSnapshotRepository s,
            PreparationAuthorityService auth,
            ObservedQuestionMappingService m,
            ExactObservedOptionResolver o,
            ApplicationGenerationContextService c,
            GeneratedCoverLetterService letters,
            LocalPreparationPlanRepository p,
            ApplicationLockGuard locks,
            ObjectMapper j,
            ApplicantProfileRepository profiles,
            ApplicationNarrativeService narratives,
            ApplicantProfileService profileVersions) {
        applications = a;
        snapshots = s;
        authority = auth;
        mappings = m;
        options = o;
        contexts = c;
        coverLetters = letters;
        plans = p;
        this.locks = locks;
        json = j;
        this.profiles = profiles;
        this.narratives = narratives;
        this.profileVersions = profileVersions;
    }

    @Transactional(isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public Result build(Long applicationId, Request request) {
        var app =
                applications
                        .findById(applicationId)
                        .orElseThrow(() -> new ApplicationNotFoundException(applicationId));
        if (app.getStatus() != ApplicationStatus.SAVED
                || app.getApplicationDate() != null
                || locks.state(applicationId) != ApplicationLockState.NOT_SUBMITTED) {
            throw invalid("Local planning requires Saved, undated, Not Submitted state");
        }
        var snapshot =
                snapshots
                        .findFirstByFormTargetApplicationIdOrderBySequenceNumberDesc(applicationId)
                        .orElseThrow(() -> invalid("An authoritative snapshot is required"));
        if (!Objects.equals(snapshot.getId(), request.snapshotId())
                || !Objects.equals(snapshot.getSnapshotFingerprint(), request.fingerprint())) {
            throw invalid("Snapshot lineage changed");
        }
        ObservationDtos.CustomObservationContract contract;
        try {
            contract =
                    json.readValue(
                            snapshot.getCustomContractJson(),
                            ObservationDtos.CustomObservationContract.class);
        } catch (Exception e) {
            throw invalid("Authoritative custom contract is unavailable");
        }
        if (!CorporateToolsSchemaMappings.CONTRACT_VERSION.equals(contract.contractVersion())
                || !Objects.equals(
                        contract.formExternalId(), snapshot.getFormTarget().getExternalFormKey())) {
            throw invalid("No exact schema mapping capability exists for this contract");
        }
        validateSource(request.jobSourceIdentity(), snapshot.getFormTarget());
        if (request.coverLetterInstruction() == null
                || request.coverLetterInstruction().isBlank()
                || request.coverLetterInstruction().length() > 500) {
            throw invalid("Current bounded cover-letter authorship guidance is required");
        }
        validateCompanySource(request.companySourceIdentity(), snapshot.getFormTarget());
        var context =
                contexts.build(applicationId, request.ephemeralJobDescription(), "Cover Letter");
        var extraction =
                contexts.currentExtraction(context.resumeMaterialId())
                        .filter(
                                e ->
                                        Objects.equals(e.materialDigest(), context.resumeDigest())
                                                && "1.1".equals(e.schemaVersion()))
                        .orElseThrow(
                                () -> invalid("Current schema-1.1 extraction lineage is required"));
        var profileVersion = profileVersions.captureVerifiedVersion();
        List<Item> items = new ArrayList<>();
        for (var question : snapshot.getQuestions()) {
            if (question.isActive()) {
                String id = question.getExternalQuestionId(),
                        key = CorporateToolsSchemaMappings.PROFILE.get(id),
                        source = null,
                        value = null,
                        optionId = null;
                String assistance =
                        QuestionAssistanceService.classify(question.getQuestionText()).name();
                if (key != null) {
                    var resolved = authority.resolve(key);
                    if (resolved.available()) {
                        value = resolved.safeValue();
                        source = resolved.source().name();
                        if (question.getAnswerType() == AnswerType.SINGLE_SELECT) {
                            optionId = options.resolve(question, value).getExternalOptionId();
                        } else if (question.getAnswerType() != AnswerType.TEXT) {
                            throw invalid("Schema binding answer type changed");
                        }
                        mappings.mapFromAdapter(applicationId, id, key, java.math.BigDecimal.ONE);
                        items.add(
                                new Item(
                                        id,
                                        question.isRequired(),
                                        "READY_AUTOMATICALLY",
                                        key,
                                        value,
                                        optionId,
                                        source,
                                        assistance,
                                        "Exact versioned schema binding and trusted applicant authority"));
                        continue;
                    }
                } else if (id.equals("id:jobs-app-field-publishing_id")) {
                    if (question.getAnswerType() != AnswerType.SINGLE_SELECT) {
                        throw invalid("Requisition option control changed");
                    }
                    value = snapshot.getFormTarget().getExternalRequisitionId();
                    optionId = options.resolve(question, value).getExternalOptionId();
                    items.add(
                            new Item(
                                    id,
                                    question.isRequired(),
                                    "READY_AUTOMATICALLY",
                                    "approved_requisition",
                                    value,
                                    optionId,
                                    "APPROVED_FORM_REQUISITION",
                                    assistance,
                                    "Exact approved requisition to stable provider option identity"));
                    continue;
                } else if (CorporateToolsSchemaMappings.ELIGIBILITY.containsKey(id)) {
                    key = CorporateToolsSchemaMappings.ELIGIBILITY.get(id);
                    var resolved = authority.resolve(key);
                    if (resolved.available()) {
                        optionId =
                                options.resolve(question, resolved.safeValue())
                                        .getExternalOptionId();
                        items.add(
                                new Item(
                                        id,
                                        question.isRequired(),
                                        "READY_AUTOMATICALLY",
                                        key,
                                        resolved.safeValue(),
                                        optionId,
                                        resolved.source().name(),
                                        assistance,
                                        "Exact eligible applicant answer only"));
                        continue;
                    }
                }
                var writingIntent =
                        narratives
                                .classify(
                                        new NarrativeDtos.ClassificationRequest(
                                                null,
                                                question.getQuestionText(),
                                                question.isRequired()))
                                .questionIntent();
                if (EnumSet.of(
                                        ApplicationWritingSemantics.QuestionIntent
                                                .EMPLOYER_INTEREST,
                                        ApplicationWritingSemantics.QuestionIntent.ROLE_INTEREST,
                                        ApplicationWritingSemantics.QuestionIntent.QUALIFICATION,
                                        ApplicationWritingSemantics.QuestionIntent
                                                .EXPERIENCE_EXAMPLE,
                                        ApplicationWritingSemantics.QuestionIntent
                                                .TECHNICAL_EXPLANATION,
                                        ApplicationWritingSemantics.QuestionIntent.VALUES_ALIGNMENT,
                                        ApplicationWritingSemantics.QuestionIntent
                                                .CAREER_MOTIVATION,
                                        ApplicationWritingSemantics.QuestionIntent.OTHER_NARRATIVE)
                                .contains(writingIntent)
                        && profiles.findByProfileKey(ApplicantProfile.PRIMARY_PROFILE_KEY)
                                        .map(ApplicantProfile::getNarrativePolicy)
                                        .orElse(ApplicantProfile.NarrativePolicy.ASK_ME)
                                == ApplicantProfile.NarrativePolicy.ALWAYS_WHEN_AVAILABLE) {
                    items.add(
                            new Item(
                                    id,
                                    question.isRequired(),
                                    "HUMAN_REVIEW_LATER",
                                    null,
                                    null,
                                    null,
                                    "APPLICATION_SCOPED_NARRATIVE",
                                    assistance,
                                    "Application writing intent "
                                            + writingIntent
                                            + " requires a policy-authorized response and explicit approval; never reusable Q&A"));
                    continue;
                }
                String category =
                        question.isRequired() ? "NEEDS_USER_ANSWER" : "OPTIONAL_UNRESOLVED";
                String explanation =
                        question.isRequired()
                                ? "No authoritative applicant answer; project QUESTION, do not infer from job or resume"
                                : "May remain blank without blocking provider-required preparation";
                if (id.equals("id:jobs-app-field-mshz1tzvq2kcd9")) {
                    category = "NEEDS_USER_ANSWER";
                    explanation =
                            "Company-specific principles and personal resonance are not established by applicant facts; do not invent beliefs. Application-scoped QUESTION only.";
                }
                items.add(
                        new Item(
                                id,
                                question.isRequired(),
                                category,
                                key,
                                null,
                                null,
                                "NO_TRUSTED_ANSWER",
                                assistance,
                                explanation));
            }
        }
        Map<String, Object> artifactLineage = null;
        var letterMode = QuestionAssistanceService.classify(request.coverLetterInstruction());
        if (request.coverLetterInstruction() != null
                && !request.coverLetterInstruction().isBlank()) {
            if (request.coverLetterInstruction().length() > 500) {
                throw invalid("Company instruction must be bounded");
            }
            validateCompanySource(request.companySourceIdentity(), snapshot.getFormTarget());
        }
        for (var material : snapshot.getMaterialRequirements()) {
            if (material.getMaterialType() != PreparationEnums.MaterialType.COVER_LETTER) {
                throw invalid("Unsupported material capability in this local plan");
            }
            if (material.getAcceptTypes() == null
                    || Arrays.stream(material.getAcceptTypes().split(","))
                            .map(String::trim)
                            .noneMatch(t -> t.equals("application/pdf") || t.equals(".pdf"))) {
                throw invalid("This local renderer path requires the authoritative PDF contract");
            }
            var controls =
                    contract.controls().stream()
                            .filter(c -> c.externalId().equals(material.getExternalFieldId()))
                            .toList();
            if (controls.size() != 1
                    || controls.getFirst().maxFileSize() == null
                    || !Boolean.FALSE.equals(controls.getFirst().multiple())) {
                throw invalid("Exact single-file size contract is required");
            }
            if (letterMode != QuestionAssistanceService.Mode.FULL_AI_ASSISTANCE) {
                items.add(
                        new Item(
                                material.getExternalFieldId(),
                                material.isRequired(),
                                "NEEDS_USER_AUTHORED_MATERIAL",
                                null,
                                null,
                                null,
                                "OFFICIAL_COVER_LETTER_AUTHORSHIP_POLICY",
                                letterMode.name(),
                                "Human-authored PDF required; no AI letter is generated. Renderer capability remains available for eligible human content."));
                continue;
            }
            var generated =
                    coverLetters.ensureCurrentPdf(
                            applicationId,
                            material.getFieldLabel(),
                            controls.getFirst().maxFileSize());
            try {
                artifactLineage = json.readValue(generated.getGenerationLineageJson(), Map.class);
            } catch (Exception e) {
                throw invalid("Generated material lineage is unavailable");
            }
            items.add(
                    new Item(
                            material.getExternalFieldId(),
                            material.isRequired(),
                            "READY_AUTOMATICALLY",
                            null,
                            String.valueOf(generated.getId()),
                            null,
                            "APPLICATION_GENERATED_PDF",
                            "FULL_AI_ASSISTANCE",
                            "Local exact bytes validated; no upload authority or upload"));
        }
        List<String> later = new ArrayList<>();
        if (contract.challengePresent()) {
            later.add("CAPTCHA");
        }
        if (items.stream().anyMatch(i -> i.category().equals("NEEDS_USER_ANSWER"))) {
            later.add("QUESTION");
        }
        if (items.stream().anyMatch(i -> i.category().equals("NEEDS_USER_AUTHORED_MATERIAL"))) {
            later.add("MANUAL");
        }
        if (items.stream().anyMatch(i -> i.category().equals("HUMAN_REVIEW_LATER"))) {
            later.add("REVIEW");
        }
        List<String> nonBlocking =
                contract.groups().stream()
                        .filter(g -> g.repeatable() && g.childExternalIds().isEmpty())
                        .map(
                                g ->
                                        "Optional empty repeatable group "
                                                + g.externalGroupId()
                                                + ": positional execution unsupported, non-blocking")
                        .toList();
        String state =
                items.stream()
                                .anyMatch(
                                        i ->
                                                i.providerRequired()
                                                        && !i.category()
                                                                .equals("READY_AUTOMATICALLY"))
                        ? "AWAITING_REQUIRED_USER_ANSWERS"
                        : "LOCAL_PLAN_COMPLETE";
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("applicationId", applicationId);
        payload.put("snapshotId", snapshot.getId());
        payload.put("snapshotFingerprint", snapshot.getSnapshotFingerprint());
        payload.put("state", state);
        payload.put("jobSourceIdentity", request.jobSourceIdentity());
        payload.put("companySourceIdentity", request.companySourceIdentity());
        payload.put("boundedCoverLetterInstruction", request.coverLetterInstruction());
        payload.put("coverLetterAssistance", letterMode.name());
        payload.put("jobContextFingerprint", context.jobContextFingerprint());
        payload.put("requisition", snapshot.getFormTarget().getExternalRequisitionId());
        payload.put("providerResumeRequired", false);
        payload.put("resumeContextMaterialId", context.resumeMaterialId());
        payload.put("resumeContextDigest", context.resumeDigest());
        payload.put("resumeContextVersion", contexts.contextResumeVersion(applicationId));
        payload.put("resumeExtraction", extraction);
        payload.put("profileVersion", profileVersion);
        payload.put(
                "instructionsVersion",
                hash(Objects.toString(context.coverLetterInstructions(), "")));
        payload.put("items", items);
        payload.put("generatedMaterialLineage", artifactLineage);
        payload.put("projectedHumanReview", later);
        payload.put("unsupportedNonBlocking", nonBlocking);
        payload.put("finalizationIdentity", contract.finalizationIdentity());
        payload.put("preparationApproval", "NOT_CREATED");
        payload.put("providerExecution", "NOT_AUTHORIZED");
        String body;
        try {
            body = json.writeValueAsString(payload);
        } catch (Exception e) {
            throw invalid("Local plan serialization failed");
        }
        String fingerprint = hash(body);
        var existing =
                plans.findByApplicationIdAndSnapshotIdAndFingerprint(
                        applicationId, snapshot.getId(), fingerprint);
        LocalPreparationPlan saved =
                existing.orElseGet(
                        () ->
                                plans.saveAndFlush(
                                        new LocalPreparationPlan(
                                                applicationId,
                                                snapshot.getId(),
                                                fingerprint,
                                                body)));
        return new Result(saved.getId(), saved.getFingerprint(), state, saved.getJson());
    }

    private void validateCompanySource(String identity, ApplicationFormTarget target) {
        try {
            URI source = URI.create(identity), approved = URI.create(target.getNormalizedFormUrl());
            if (!"https".equals(source.getScheme())
                    || !Objects.equals(source.getHost(), approved.getHost())
                    || !"/jobs/why-work-here/".equals(source.getPath())
                    || source.getRawQuery() != null) {
                throw invalid("Official company instruction source identity is required");
            }
        } catch (IllegalArgumentException | NullPointerException e) {
            throw invalid("Official company instruction source identity is required");
        }
    }

    private void validateSource(String identity, ApplicationFormTarget target) {
        try {
            URI source = URI.create(identity), approved = URI.create(target.getNormalizedFormUrl());
            if (!source.getScheme().equals("https")
                    || !Objects.equals(source.getHost(), approved.getHost())
                    || !source.getPath().startsWith("/job-postings/")
                    || source.getRawQuery() != null) {
                throw invalid("Source is not the approved read-only job context identity");
            }
        } catch (IllegalArgumentException | NullPointerException e) {
            throw invalid("Read-only job source identity is required");
        }
    }

    private BusinessValidationException invalid(String reason) {
        return new BusinessValidationException(reason);
    }

    private String hash(String value) {
        try {
            return HexFormat.of()
                    .formatHex(
                            MessageDigest.getInstance("SHA-256")
                                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}

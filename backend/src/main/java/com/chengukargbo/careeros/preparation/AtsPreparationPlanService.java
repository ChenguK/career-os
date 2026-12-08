package com.chengukargbo.careeros.preparation;

import static com.chengukargbo.careeros.preparation.AtsPreparationPlanDtos.*;
import static com.chengukargbo.careeros.preparation.QuestionMappingEnums.*;

import com.chengukargbo.careeros.applications.*;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.narratives.ApplicationResponsePreparationResolver;
import com.chengukargbo.careeros.questions.*;
import com.chengukargbo.careeros.questions.QuestionEnums.*;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@Service
@Transactional
public class AtsPreparationPlanService {
    private ApplicantFactResolutionService facts;

    @org.springframework.beans.factory.annotation.Autowired
    void applicantFacts(ApplicantFactResolutionService value) {
        facts = value;
    }

    private final ApplicantFactSemanticResolver semanticFacts = new ApplicantFactSemanticResolver();
    private final ApplicationRepository applications;
    private final FormObservationSnapshotRepository snapshots;
    private final ObservedQuestionRepository observed;
    private final ObservedMaterialRequirementRepository materials;
    private final ObservedQuestionMappingRepository mappings;
    private final ApplicationQuestionPlanSource applicationQuestions;
    private final PreparationAuthorityService authority;
    private final ObservedMaterialReadinessService materialAuthority;
    private final QuestionReadinessService readiness;
    private final ApplicationResponsePreparationResolver applicationResponses;
    private final ProviderOptionSelectionResolver optionSelections;
    private GuardedSelectionPlanningService selections =
            new GuardedSelectionPlanningService(List.of());

    @org.springframework.beans.factory.annotation.Autowired
    void selections(GuardedSelectionPlanningService value) {
        selections = value;
    }

    public AtsPreparationPlanService(
            ApplicationRepository a,
            FormObservationSnapshotRepository s,
            ObservedQuestionRepository o,
            ObservedMaterialRequirementRepository m,
            ObservedQuestionMappingRepository map,
            ApplicationQuestionPlanSource q,
            PreparationAuthorityService auth,
            ObservedMaterialReadinessService ma,
            QuestionReadinessService r,
            ApplicationResponsePreparationResolver ar,
            ProviderOptionSelectionResolver os) {
        applications = a;
        snapshots = s;
        observed = o;
        materials = m;
        mappings = map;
        applicationQuestions = q;
        authority = auth;
        materialAuthority = ma;
        readiness = r;
        applicationResponses = ar;
        optionSelections = os;
    }

    public Response get(Long applicationId) {
        applications
                .findById(applicationId)
                .orElseThrow(() -> new ApplicationNotFoundException(applicationId));
        FormObservationSnapshot snapshot =
                snapshots
                        .findFirstByFormTargetApplicationIdOrderBySequenceNumberDesc(applicationId)
                        .orElseThrow(
                                () ->
                                        new BusinessValidationException(
                                                "No observed application snapshot is available"));
        Map<String, ObservedQuestionMapping> mappingById = new HashMap<>();
        mappings.findByFormTargetApplicationIdOrderByExternalQuestionIdAsc(applicationId)
                .forEach(m -> mappingById.put(m.getExternalQuestionId(), m));
        Map<String, ApplicationQuestionPlanSource.Item> owned = new HashMap<>();
        applicationQuestions.forApplication(applicationId).stream()
                .filter(q -> q.externalId() != null)
                .forEach(q -> owned.put(q.externalId(), q));
        List<Item> items = new ArrayList<>();
        for (ObservedQuestion q :
                observed.findBySnapshotIdOrderByDisplayOrderAscExternalQuestionIdAsc(
                        snapshot.getId())) {
            if (q.isActive()) {
                items.add(
                        question(
                                q,
                                mappingById.get(q.getExternalQuestionId()),
                                owned.get(q.getExternalQuestionId())));
            }
        }
        for (ObservedMaterialRequirement m :
                materials.findBySnapshotIdOrderByDisplayOrderAscExternalFieldIdAsc(
                        snapshot.getId())) {
            items.add(material(applicationId, m));
        }
        items.sort(
                Comparator.comparingInt(Item::displayOrder)
                        .thenComparing(i -> i.kind().name())
                        .thenComparing(Item::externalId));
        int required = (int) items.stream().filter(Item::required).count();
        int readyRequired =
                (int)
                        items.stream()
                                .filter(Item::required)
                                .filter(i -> i.status() == ItemStatus.READY)
                                .count();
        int blockedRequired = required - readyRequired;
        int optionalUnresolved =
                (int)
                        items.stream()
                                .filter(i -> !i.required() && i.status() != ItemStatus.READY)
                                .count();
        int intentionally =
                (int)
                        items.stream()
                                .filter(i -> i.status() == ItemStatus.INTENTIONALLY_UNMAPPED)
                                .count();
        List<String> blockers =
                items.stream()
                        .filter(Item::blocker)
                        .map(i -> i.label() + ": " + i.explanation())
                        .limit(50)
                        .toList();
        if (required != readyRequired + blockedRequired) {
            throw new IllegalStateException("Required ATS preparation plan invariant failed");
        }
        return new Response(
                applicationId,
                snapshot.getId(),
                snapshot.getSnapshotFingerprint(),
                List.copyOf(items),
                new Summary(
                        items.size(),
                        required,
                        items.size() - required,
                        readyRequired,
                        blockedRequired,
                        optionalUnresolved,
                        intentionally,
                        blockedRequired == 0,
                        blockers));
    }

    private Item question(
            ObservedQuestion observed,
            ObservedQuestionMapping mapping,
            ApplicationQuestionPlanSource.Item owned) {
        if (observed.getContext() != null && observed.getContext().survey()) {
            return selections.question(observed, owned);
        }
        String exact = exactCanonical(observed);
        String key =
                owned != null && owned.canonicalKey() != null
                        ? owned.canonicalKey()
                        : mapping == null ? exact : mapping.getCanonicalQuestionKey();
        MappingState mappingState =
                mapping == null
                        ? (exact == null ? MappingState.UNCONFIRMED : MappingState.CONFIRMED)
                        : mapping.getMappingState();
        if (owned != null && owned.approvedAnswer() != null && owned.canonicalKey() == null) {
            key = null;
            mappingState = MappingState.UNCONFIRMED;
        }
        var applicationResponse =
                applicationResponses.resolve(
                        observed.getSnapshot().getFormTarget().getApplication().getId(), observed);
        PreparationAuthorityService.Authority auth =
                applicationResponse.available()
                        ? authority.applicationApproved(applicationResponse.value())
                        : owned != null && owned.approvedAnswer() != null
                                ? authority.applicationApproved(owned.approvedAnswer())
                                : facts == null
                                        ? authority.resolve(key)
                                        : facts.resolve(observed, key);
        ItemStatus status;
        String explanation;
        if (owned != null && owned.status() == Status.BLOCKED) {
            status = ItemStatus.NEEDS_ANSWER;
            explanation = "Application-specific answer is explicitly blocked.";
        } else if (observed.getContext() != null
                && observed.getContext().classification()
                        == QuestionContext.FormClassification.UNKNOWN) {
            status = ItemStatus.NEEDS_ANSWER;
            explanation = "The question scope needs review.";
        } else if (applicationResponse.available()) {
            status = ItemStatus.READY;
            explanation =
                    "An approved application-specific response is available for this exact provider control.";
        } else if (owned != null && owned.approvedAnswer() != null) {
            status = ItemStatus.READY;
            explanation = "An approved Application Answer is available for this exact control.";
        } else if (owned != null
                && (owned.classification() == Classification.SENSITIVE
                        || owned.status() == Status.ANSWERED)) {
            status = ItemStatus.NEEDS_ANSWER;
            explanation = "Your application-specific choice or saved draft still needs review.";
        } else if (mappingState == MappingState.INTENTIONALLY_UNMAPPED) {
            status = ItemStatus.INTENTIONALLY_UNMAPPED;
            explanation =
                    observed.isRequired()
                            ? "Required ATS input was intentionally left unmapped and still needs a supported answer path."
                            : "Optional ATS input was intentionally left unmapped.";
        } else if (key == null
                || mappingState == MappingState.UNCONFIRMED
                || mappingState == MappingState.REVOKED) {
            if (contextual(observed.getQuestionText())) {
                status = ItemStatus.UNSUPPORTED;
                explanation = "This contextual provider question requires manual review.";
            } else if (observed.isRequired()) {
                status = ItemStatus.NEEDS_ANSWER;
                explanation = "This required application question needs an answer.";
            } else {
                status = ItemStatus.OPTIONAL_UNRESOLVED;
                explanation =
                        "This optional application question may be answered in the application.";
            }
        } else if (auth.available()) {
            status = ItemStatus.READY;
            explanation =
                    exact != null
                            ? "Exact provider field identity and verified Profile information are available."
                            : "Confirmed mapping and trusted answer authority are available.";
        } else if (exact != null && mapping == null) {
            status = ItemStatus.NEEDS_PROFILE_INFORMATION;
            explanation =
                    "The semantic applicant fact is identified, but a single verified value is missing or conflicting.";
        } else if (owned != null) {
            status = ItemStatus.NEEDS_ANSWER;
            explanation = "This application-specific question needs an answer.";
        } else {
            status = ItemStatus.BLOCKED_AUTHORITY;
            explanation = "Mapping is confirmed, but no trusted answer authority is available.";
        }
        String executableValue = auth.safeValue();
        if (owned != null
                && facts != null
                && facts.staleExperienceAnswer(
                        observed.getSnapshot().getFormTarget().getApplication().getId(),
                        observed,
                        owned.approvedAnswer())) {
            status = ItemStatus.NEEDS_ANSWER;
            executableValue = null;
            explanation =
                    ApplicantFactSemanticResolver.ageThreshold(observed.getQuestionText())
                                    .isPresent()
                            ? "The verified age facts or decision date supporting this answer changed. Review the answer; historical evidence is preserved."
                            : "The experience facts supporting this answer were corrected. Review the answer before continuing.";
        }
        if (status == ItemStatus.READY && observed.getAnswerType() == AnswerType.BOOLEAN) {
            executableValue = QuestionReviewValues.valid(observed, executableValue, true);
        }
        if (status == ItemStatus.READY
                && owned != null
                && owned.approvedAnswer() != null
                && (owned.answerType() != observed.getAnswerType()
                        || !semanticText(owned.wording())
                                .equals(semanticText(observed.getQuestionText())))) {
            status = ItemStatus.NEEDS_ANSWER;
            executableValue = null;
            explanation =
                    "The question meaning or control changed. Your previous answer is preserved; review this question again.";
        }
        if (status == ItemStatus.READY
                && observed.getAnswerType() == AnswerType.BOOLEAN
                && !Set.of("true", "false").contains(Objects.toString(executableValue, ""))) {
            status = ItemStatus.NEEDS_ANSWER;
            executableValue = null;
            explanation =
                    "The preserved answer is not an explicit Boolean value. Choose a truthful answer; CareerOS cannot infer a decision from prose.";
        }
        if (status == ItemStatus.READY && observed.getAnswerType() == AnswerType.NUMBER) {
            try {
                new java.math.BigDecimal(Objects.toString(executableValue, ""));
            } catch (NumberFormatException invalid) {
                status = ItemStatus.NEEDS_ANSWER;
                executableValue = null;
                explanation =
                        "The preserved answer is not a numeric value. Provide a truthful number; CareerOS cannot infer a duration from prose.";
            }
        }
        if (status == ItemStatus.READY
                && !ExperienceAnswerFormat.durationAnswerExecutable(observed, executableValue)) {
            status = ItemStatus.UNSUPPORTED;
            executableValue = null;
            explanation =
                    "Your approved answer is saved. Refresh Employer Form to verify its current text requirements before automated entry; approval alone does not establish compatibility.";
        }
        if (status == ItemStatus.READY && observed.getAnswerType() == AnswerType.SINGLE_SELECT) {
            var selection = optionSelections.resolve(observed, auth.safeValue());
            if (selection.available()) {
                executableValue = selection.executableValue();
            } else {
                status =
                        observed.isRequired()
                                ? ItemStatus.NEEDS_ANSWER
                                : ItemStatus.OPTIONAL_UNRESOLVED;
                executableValue = null;
                explanation =
                        "The approved answer does not resolve to exactly one provider option.";
            }
        } else if (status == ItemStatus.READY
                && observed.getAnswerType() == AnswerType.MULTI_SELECT) {
            status =
                    observed.isRequired() ? ItemStatus.UNSUPPORTED : ItemStatus.OPTIONAL_UNRESOLVED;
            executableValue = null;
            explanation = "Deterministic multi-select execution authority is not supported.";
        }
        if (observed.getFieldEvidence() != null
                && observed.getFieldEvidence().requiresStructuredSelection()
                && auth.available()) {
            status = ItemStatus.UNSUPPORTED;
            executableValue = null;
            explanation =
                    "This control requires selecting and verifying an employer option. The factual answer is available; current option discovery or verified interaction evidence is still required.";
        }
        if (!observed.isRequired()
                && status != ItemStatus.READY
                && status != ItemStatus.INTENTIONALLY_UNMAPPED
                && status != ItemStatus.UNSUPPORTED) {
            status = ItemStatus.OPTIONAL_UNRESOLVED;
        }
        return new Item(
                ItemKind.QUESTION,
                observed.getExternalQuestionId(),
                observed.getQuestionText(),
                observed.isRequired(),
                observed.getAnswerType().name(),
                key,
                mappingState,
                auth.source().name(),
                status,
                observed.isRequired() && status != ItemStatus.READY,
                executableValue,
                null,
                null,
                explanation,
                observed.getDisplayOrder());
    }

    private Item material(Long applicationId, ObservedMaterialRequirement m) {
        boolean required = m.isRequired() || materialAuthority.effectiveRequired(m);
        var auth = materialAuthority.authority(applicationId, m);
        ItemStatus status =
                auth.available()
                        ? ItemStatus.READY
                        : m.getMaterialType() == PreparationEnums.MaterialType.RESUME || required
                                ? ItemStatus.BLOCKED_AUTHORITY
                                : ItemStatus.UNSUPPORTED;
        if (!required && !auth.available()) {
            status = ItemStatus.OPTIONAL_UNRESOLVED;
        }
        String explanation =
                auth.available()
                        ? (m.getMaterialType() == PreparationEnums.MaterialType.COVER_LETTER
                                ? "Selected cover-letter document is ready; no provider upload has occurred."
                                : "Approved internal artifact reference is available; no upload has occurred.")
                        : required
                                ? "Required upload has no approved internal artifact."
                                : "Optional upload has no approved internal artifact.";
        if (!auth.available()) {
            explanation =
                    auth.materialId() != null
                            ? "The selected document is saved, but its current approval, integrity or employer-format requirements need review."
                            : "NO_APPLICATION_SELECTION".equals(auth.source())
                                    ? "Choose a résumé from your saved CareerOS library. A stored file does not need to be uploaded to CareerOS again."
                                    : "BLOCKED_MATERIAL_CAPABILITY".equals(auth.source())
                                            ? "This employer's file restrictions require a compatible document. Review application materials."
                                            : m.getMaterialType()
                                                            == PreparationEnums.MaterialType
                                                                    .COVER_LETTER
                                                    ? "No approved cover-letter document is selected for this application. Review or prepare it in the existing writing workspace."
                                                    : "No approved document is assigned to this requirement. Review the available saved materials.";
        }
        return new Item(
                ItemKind.UPLOAD,
                m.getExternalFieldId(),
                m.getFieldLabel(),
                required,
                "UPLOAD_" + m.getMaterialType().name(),
                null,
                null,
                auth.source(),
                status,
                required && !auth.available(),
                null,
                auth.materialId(),
                auth.displayName(),
                explanation,
                m.getDisplayOrder());
    }

    private String semanticText(String value) {
        return java.text.Normalizer.normalize(
                        Objects.toString(value, ""), java.text.Normalizer.Form.NFKC)
                .replaceAll("\\s*\\*+\\s*$", "")
                .replaceAll("\\s+", " ")
                .trim()
                .replaceAll(":$", "")
                .toLowerCase(Locale.ROOT);
    }

    private boolean contextual(String text) {
        String value = text == null ? "" : text.toLowerCase(Locale.ROOT);
        return value.contains("work authorization")
                || value.contains("authorized to work")
                || value.contains("sponsor")
                || value.contains("relocat")
                || value.contains("onsite")
                || value.contains("office");
    }

    private String exactCanonical(ObservedQuestion question) {
        var mapping =
                facts == null
                        ? semanticFacts.resolve(
                                question.getQuestionText(),
                                question.getAnswerType(),
                                question.getExternalQuestionId(),
                                question.getFieldEvidence())
                        : facts.identify(question);
        return mapping.requiresHumanConfirmation() ? null : mapping.canonicalKey();
    }
}

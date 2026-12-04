package com.chengukargbo.careeros.preparation;

import static com.chengukargbo.careeros.preparation.HumanApplicationAnswerDtos.*;

import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.humanreview.*;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.*;

import java.util.*;

@Service
@Transactional
public class HumanApplicationAnswerCaptureService {
    private static final Set<String> TYPES =
            Set.of("TEXT", "NUMBER", "BOOLEAN", "SINGLE_SELECT", "MULTI_SELECT");
    private static final Set<String> PROVENANCE =
            Set.of(
                    "CAREEROS_UNCHANGED",
                    "USER_ENTERED",
                    "USER_EDITED",
                    "USER_SELECTED",
                    "EXISTING_PROVIDER_VALUE",
                    "UNKNOWN");
    private final HumanApplicationAnswerCaptureRepository captures;
    private final FormObservationSnapshotRepository snapshots;
    private final PreparationApprovalRepository approvals;
    private final ObservedQuestionRepository questions;
    private final SupervisedBrowserSessionRepository browsers;
    private final HumanReviewTaskRepository tasks;
    private final ObjectMapper json;

    public HumanApplicationAnswerCaptureService(
            HumanApplicationAnswerCaptureRepository captures,
            FormObservationSnapshotRepository snapshots,
            PreparationApprovalRepository approvals,
            ObservedQuestionRepository questions,
            SupervisedBrowserSessionRepository browsers,
            HumanReviewTaskRepository tasks,
            ObjectMapper json) {
        this.captures = captures;
        this.snapshots = snapshots;
        this.approvals = approvals;
        this.questions = questions;
        this.browsers = browsers;
        this.tasks = tasks;
        this.json = json;
    }

    public CaptureResponse capture(Long applicationId, CaptureRequest request) {
        var browser =
                browsers.findByOpaqueId(request.supervisedBrowserSessionId())
                        .orElseThrow(() -> error("Supervised browser session not found"));
        if (!browser.getApplicationId().equals(applicationId)
                || !browser.getPreparationSessionId().equals(request.preparationSessionId())
                || browser.getState() != SupervisedBrowserSession.State.REVALIDATING) {
            throw error("Capture does not match the revalidating supervised browser");
        }
        var existing = captures.findBySupervisedBrowserSessionId(browser.getId());
        if (existing.isPresent()) {
            return response(existing.get(), request.supervisedBrowserSessionId());
        }
        var matchingTasks =
                tasks
                        .findByApplicationIdAndStateNotOrderByCreatedAtAsc(
                                applicationId, HumanReviewTask.State.RESOLVED)
                        .stream()
                        .filter(
                                candidate ->
                                        candidate.getState() == HumanReviewTask.State.IN_PROGRESS)
                        .filter(
                                candidate ->
                                        candidate.getPreparationSessionId() == null
                                                || candidate
                                                        .getPreparationSessionId()
                                                        .equals(request.preparationSessionId()))
                        .toList();
        if (matchingTasks.size() != 1) {
            throw error("Capture requires one exact active Human Review task");
        }
        var task = matchingTasks.getFirst();
        var snapshot =
                snapshots
                        .findByIdAndFormTargetApplicationId(request.snapshotId(), applicationId)
                        .orElseThrow(() -> error("Observation snapshot not found"));
        if (snapshot.getPreparationSession() == null
                || !snapshot.getPreparationSession().getId().equals(request.preparationSessionId())
                || !Objects.equals(
                        snapshot.getFormTarget().getExternalFormKey(), request.formExternalKey())) {
            throw error("Capture form lineage does not match");
        }
        var approval =
                approvals
                        .findById(request.preparationApprovalId())
                        .orElseThrow(() -> error("Preparation approval not found"));
        if (!approval.getApplication().getId().equals(applicationId)
                || !approval.getSnapshot().getId().equals(snapshot.getId())) {
            throw error("Capture approval lineage does not match");
        }
        String provider = request.provider().trim().toUpperCase(Locale.ROOT);
        if (provider.isBlank()) {
            throw error("Provider is required");
        }
        Map<String, ObservedQuestion> observed = new HashMap<>();
        questions
                .findBySnapshotIdOrderByDisplayOrderAscExternalQuestionIdAsc(snapshot.getId())
                .stream()
                .filter(ObservedQuestion::isActive)
                .forEach(q -> observed.put(q.getExternalQuestionId(), q));
        if (request.values().size() != observed.size()) {
            throw error("Capture must contain every active provider answer control");
        }
        Set<String> ids = new HashSet<>();
        var valueById = new LinkedHashMap<ObservedQuestion, ValueInput>();
        for (var input : request.values()) {
            var question = observed.get(input.externalFieldId());
            if (question == null
                    || !ids.add(input.externalFieldId())
                    || !question.getQuestionFingerprint().equals(input.questionFingerprint())
                    || !question.getAnswerType().name().equals(input.controlType())
                    || !TYPES.contains(input.controlType())
                    || !PROVENANCE.contains(input.provenance())) {
                throw error("Captured answer identity is invalid");
            }
            validateValue(question, input.valueJson());
            valueById.put(question, input);
        }
        var capture =
                new HumanApplicationAnswerCapture(
                        applicationId,
                        snapshot,
                        approval,
                        task.getId(),
                        browser.getId(),
                        provider,
                        request.formExternalKey(),
                        request.capturedAt());
        valueById.forEach(
                (question, input) ->
                        capture.add(
                                question,
                                clean(input.canonicalKey()),
                                input.valueJson(),
                                input.provenance(),
                                true));
        return response(captures.saveAndFlush(capture), request.supervisedBrowserSessionId());
    }

    @Transactional(readOnly = true)
    public CaptureResponse latest(Long applicationId) {
        return captures.findFirstByApplicationIdOrderByIdDesc(applicationId)
                .map(value -> response(value, null))
                .orElse(null);
    }

    private void validateValue(ObservedQuestion question, String raw) {
        try {
            JsonNode value = json.readTree(raw);
            if (value == null) {
                throw error("Captured value is invalid");
            }
            switch (question.getAnswerType()) {
                case TEXT, NUMBER -> {
                    if (!value.isTextual()) {
                        throw error("Captured scalar value is invalid");
                    }
                    if (question.isRequired() && value.asText().isBlank()) {
                        throw error("Required captured value is empty");
                    }
                }
                case BOOLEAN -> {
                    if (!value.isBoolean()) {
                        throw error("Captured Boolean value is invalid");
                    }
                }
                case SINGLE_SELECT -> {
                    if (value.isNull()) {
                        if (question.isRequired()) {
                            throw error("Required captured selection is empty");
                        }
                    } else {
                        validateOption(question, value);
                    }
                }
                case MULTI_SELECT -> {
                    if (!value.isArray()) {
                        throw error("Captured multi-select value is invalid");
                    }
                    Set<String> ids = new HashSet<>();
                    for (JsonNode selected : value) {
                        String id = validateOption(question, selected);
                        if (!ids.add(id)) {
                            throw error("Captured option identity is duplicated");
                        }
                    }
                }
            }
        } catch (tools.jackson.core.JacksonException failure) {
            throw error("Captured value is not valid JSON");
        }
    }

    private String validateOption(ObservedQuestion question, JsonNode selected) {
        String id = selected.path("externalOptionId").asText("").trim();
        String providerValue = selected.path("value").asText("");
        if (!selected.isObject() || id.isBlank()) {
            throw error("Captured option identity is missing");
        }
        if (!question.getOptions().isEmpty()
                && question.getOptions().stream()
                        .noneMatch(
                                o ->
                                        o.isActive()
                                                && o.getExternalOptionId().equals(id)
                                                && o.getOptionValue().equals(providerValue))) {
            throw error("Captured option does not match observation");
        }
        return id;
    }

    private CaptureResponse response(HumanApplicationAnswerCapture c, String opaque) {
        return new CaptureResponse(
                c.getId(),
                c.getApplicationId(),
                c.getSnapshotId(),
                c.getApprovalId(),
                c.getHumanReviewTaskId(),
                opaque,
                c.getCapturedAt(),
                c.getValues().size(),
                c.getValues().stream()
                        .map(
                                v ->
                                        new Value(
                                                v.getExternalFieldId(),
                                                v.getQuestionFingerprint(),
                                                v.getCanonicalKey(),
                                                v.getControlType(),
                                                v.getValueJson(),
                                                v.getProvenance(),
                                                v.isRequired(),
                                                v.isApplicationScoped()))
                        .toList());
    }

    private static String clean(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static BusinessValidationException error(String message) {
        return new BusinessValidationException(message);
    }
}

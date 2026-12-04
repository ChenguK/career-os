package com.chengukargbo.careeros.preparation;

import static com.chengukargbo.careeros.preparation.AtsPreparationPlanDtos.*;

import com.chengukargbo.careeros.questions.*;

import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

/** Provider contracts opt into exact canonical selections; unsupported controls remain blocked. */
@Service
public class GuardedSelectionPlanningService {
    private final List<GuardedSelectionProviderContract> providers;

    @org.springframework.beans.factory.annotation.Autowired
    private ApplicationQuestionPlanSource source;

    public GuardedSelectionPlanningService(List<GuardedSelectionProviderContract> providers) {
        this.providers = providers;
    }

    Item question(ObservedQuestion q, ApplicationQuestionPlanSource.Item owned) {
        SelectionExecutionBinding binding = null;
        String value = null;
        String reason =
                "Survey selection execution requires verified provider mapping and complete submission participation. Local approval does not authorize employer execution.";
        try {
            var context = q.getContext();
            context.validate();
            var matches =
                    providers.stream()
                            .filter(
                                    p ->
                                            p.matches(context)
                                                    && p.liveVerified()
                                                    && p.supports(q.getAnswerType().name()))
                            .toList();
            if (matches.size() != 1
                    || owned == null
                    || !Objects.equals(q.getExternalQuestionId(), owned.externalId())
                    || !q.isActive()
                    || !q.getQuestionFingerprint().equals(owned.observedFingerprint())
                    || !Objects.equals(context, owned.context())
                    || owned.answerVersion() == null) {
                throw new IllegalArgumentException();
            }
            var provider = matches.getFirst();
            boolean skip =
                    !q.isRequired()
                            && q.getQuestionFingerprint().equals(owned.skippedFingerprint());
            if (skip && !provider.explicitOptionalSkipSupported()
                    || !skip
                            && (owned.status()
                                            != com.chengukargbo.careeros.questions.QuestionEnums
                                                    .Status.APPROVED
                                    || owned.approvedAnswer() == null)) {
                throw new IllegalArgumentException();
            }
            if (q.getOptions().stream().anyMatch(o -> !o.isActive())
                    || q.getOptions().isEmpty()
                    || q.getOptions().stream()
                                    .map(ObservedOption::getExternalOptionId)
                                    .distinct()
                                    .count()
                            != q.getOptions().size()
                    || q.getOptions().stream()
                                    .map(ObservedOption::getOptionValue)
                                    .distinct()
                                    .count()
                            != q.getOptions().size()) {
                throw new IllegalArgumentException();
            }
            String id = null, selected = null;
            if (!skip) {
                // Canonical applicant review stores an exact option value, not an execution
                // payload.
                var direct =
                        q.getOptions().stream()
                                .filter(
                                        o ->
                                                Objects.equals(
                                                        o.getOptionValue(), owned.approvedAnswer()))
                                .toList();
                if (direct.size() == 1) {
                    id = direct.getFirst().getExternalOptionId();
                    selected = direct.getFirst().getOptionValue();
                } else {
                    var node =
                            new tools.jackson.databind.ObjectMapper()
                                    .readTree(owned.approvedAnswer());
                    if (!node.isObject()
                            || node.size() != 2
                            || !node.path("externalOptionId").isString()
                            || !node.path("value").isString()) {
                        throw new IllegalArgumentException();
                    }
                    id = node.path("externalOptionId").asString();
                    selected = node.path("value").asString();
                    String selectedId = id, selectedValue = selected;
                    if (q.getOptions().stream()
                                    .filter(
                                            o ->
                                                    Objects.equals(
                                                                    o.getExternalOptionId(),
                                                                    selectedId)
                                                            && Objects.equals(
                                                                    o.getOptionValue(),
                                                                    selectedValue))
                                    .count()
                            != 1) {
                        throw new IllegalArgumentException();
                    }
                }
            }
            var tuples =
                    q.getOptions().stream()
                            .sorted(Comparator.comparing(ObservedOption::getExternalOptionId))
                            .map(
                                    o ->
                                            List.of(
                                                    o.getExternalOptionId(),
                                                    o.getOptionValue(),
                                                    o.getOptionLabel()))
                            .toList();
            String currentOptions =
                    hash(new tools.jackson.databind.ObjectMapper().writeValueAsString(tuples));
            if (owned.reviewedOptionSetHash() != null
                    && !currentOptions.equals(owned.reviewedOptionSetHash())) {
                throw new IllegalArgumentException();
            }
            binding =
                    new SelectionExecutionBinding(
                            "GUARDED_SELECTION_V1",
                            q.getExternalQuestionId(),
                            context,
                            q.getQuestionFingerprint(),
                            q.getSnapshot().getSnapshotFingerprint(),
                            owned.answerVersion(),
                            provider.version(),
                            skip ? "SKIP" : "ANSWER",
                            q.isRequired(),
                            q.getAnswerType().name(),
                            hash(
                                    new tools.jackson.databind.ObjectMapper()
                                            .writeValueAsString(tuples)),
                            id,
                            selected);
            binding.validate();
            value =
                    skip
                            ? "null"
                            : new tools.jackson.databind.ObjectMapper()
                                    .writeValueAsString(executionValue(id, selected));
            reason =
                    "Exact locally approved selection is bound to this form, answer version and verified provider contract. Fresh execution authorization is still required.";
        } catch (Exception unavailable) {
            /* Unsupported remains visible, and approval fails closed. No applicant content is logged. */
        }
        return new Item(
                ItemKind.QUESTION,
                q.getExternalQuestionId(),
                q.getQuestionText(),
                q.isRequired(),
                q.getAnswerType().name(),
                binding == null ? null : "selection:" + hash(q.getExternalQuestionId()),
                QuestionMappingEnums.MappingState.UNCONFIRMED,
                binding == null ? "NO_TRUSTED_ANSWER" : "APPLICATION_APPROVED_SELECTION",
                binding == null
                        ? owned != null && owned.approvedAnswer() != null
                                ? ItemStatus.UNSUPPORTED
                                : q.isRequired()
                                        ? ItemStatus.NEEDS_ANSWER
                                        : ItemStatus.OPTIONAL_UNRESOLVED
                        : ItemStatus.READY,
                q.isRequired() && binding == null,
                value,
                null,
                null,
                reason,
                q.getDisplayOrder(),
                binding);
    }

    void requireCurrent(PreparationApproval approval) {
        var bound =
                approval.getItems().stream().filter(i -> i.getSelectionBinding() != null).toList();
        if (bound.isEmpty()) {
            return;
        }
        if (source == null) {
            throw new com.chengukargbo.careeros.common.exception.BusinessValidationException(
                    "Selection verification is unavailable");
        }
        var owned = new HashMap<String, ApplicationQuestionPlanSource.Item>();
        source.forApplication(approval.getApplication().getId())
                .forEach(i -> owned.put(i.externalId(), i));
        for (var item : bound) {
            var observed =
                    approval.getSnapshot().getQuestions().stream()
                            .filter(
                                    q ->
                                            q.isActive()
                                                    && q.getExternalQuestionId()
                                                            .equals(item.getExternalId()))
                            .toList();
            if (observed.size() != 1) {
                throw new com.chengukargbo.careeros.common.exception.BusinessValidationException(
                        "Selection form identity changed");
            }
            var current = question(observed.getFirst(), owned.get(item.getExternalId()));
            if (current.selectionBinding() == null
                    || !Objects.equals(
                            SelectionExecutionBinding.json(current.selectionBinding()),
                            SelectionExecutionBinding.json(item.getSelectionBinding()))
                    || !Objects.equals(current.safeValue(), item.getApprovedValue())) {
                throw new com.chengukargbo.careeros.common.exception.BusinessValidationException(
                        "Selection answer version, form fingerprint or provider capability changed");
            }
        }
    }

    static Map<String, String> executionValue(String id, String value) {
        var result = new LinkedHashMap<String, String>();
        result.put("externalOptionId", id);
        result.put("value", value);
        return result;
    }

    static String hash(String value) {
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

package com.chengukargbo.careeros.preparation;

import static com.chengukargbo.careeros.preparation.FieldPreparationDtos.*;

import com.chengukargbo.careeros.answers.*;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.preparation.ApprovedFieldPlan.ValueSource;
import com.chengukargbo.careeros.preparation.FieldPreparationResult.Outcome;
import com.chengukargbo.careeros.preparation.PreparationApprovalService.ExecutionGateException;
import com.chengukargbo.careeros.preparation.PreparationEnums.*;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.*;

@Service
@Transactional
public class ApprovedFieldPlanService {
    private final ApplicationPreparationSessionRepository sessions;
    private final ApprovedFieldPlanRepository plans;
    private final ApprovedFieldPlanItemRepository items;
    private final FieldPreparationResultRepository results;
    private final PreparationSessionEventRepository events;

    public ApprovedFieldPlanService(
            ApplicationPreparationSessionRepository sessions,
            ApprovedFieldPlanRepository plans,
            ApprovedFieldPlanItemRepository items,
            FieldPreparationResultRepository results,
            PreparationSessionEventRepository events) {
        this.sessions = sessions;
        this.plans = plans;
        this.items = items;
        this.results = results;
        this.events = events;
    }

    public PlanResponse create(Long applicationId, Long sessionId) {
        throw new BusinessValidationException("Field plans require an approved execution contract");
    }

    PlanResponse createFromApproval(
            Long applicationId, Long sessionId, PreparationApproval approval) {
        ApplicationPreparationSession session = session(applicationId, sessionId);
        ApprovedFieldPlan existing = plans.findBySessionId(sessionId).orElse(null);
        if (existing != null) {
            return response(existing);
        }
        if (session.getState() != SessionState.PREPARING_FIELDS) {
            throw new BusinessValidationException(
                    "Preparation session must be executing approved fields");
        }
        ApprovedFieldPlan plan = new ApprovedFieldPlan(session);
        List<PreparationApprovalItem> approvedReady =
                approval.getItems().stream()
                        .filter(PreparationExecutableItemPolicy::isApprovedReadyQuestion)
                        .toList();
        if (approvedReady.stream()
                .anyMatch(i -> i.getExternalId() == null || i.getExternalId().isBlank())) {
            throw new ExecutionGateException(
                    "APPROVED_FIELD_EXTERNAL_ID_MISSING",
                    "Approved executable field is missing its frozen ATS identity");
        }
        List<PreparationApprovalItem> executable =
                approvedReady.stream()
                        .filter(PreparationExecutableItemPolicy::isExecutableQuestion)
                        .toList();
        Set<String> externalIds = new HashSet<>();
        if (executable.stream()
                .map(PreparationApprovalItem::getExternalId)
                .anyMatch(id -> !externalIds.add(id))) {
            throw new ExecutionGateException(
                    "DUPLICATE_APPROVED_FIELD_EXTERNAL_ID",
                    "Approved executable fields contain a duplicate ATS identity");
        }
        executable.stream()
                .sorted(Comparator.comparing(PreparationApprovalItem::getExternalId))
                .forEach(i -> addFrozen(plan, i, approval));
        ApprovedFieldPlan saved = plans.saveAndFlush(plan);
        events.save(
                new PreparationSessionEvent(
                        session,
                        EventType.FIELD_PLAN_CREATED,
                        false,
                        "Field plan created from approved execution contract",
                        null,
                        null));
        return response(saved);
    }

    private void addFrozen(
            ApprovedFieldPlan plan, PreparationApprovalItem item, PreparationApproval approval) {
        AnswerType type;
        try {
            type = AnswerType.valueOf(item.getInputType());
        } catch (IllegalArgumentException exception) {
            type = AnswerType.TEXT;
        }
        String text = null;
        Boolean bool = null;
        BigDecimal number = null;
        if (type == AnswerType.BOOLEAN) {
            bool = Boolean.valueOf(item.getApprovedValue());
        } else if (type == AnswerType.NUMBER) {
            try {
                number = new BigDecimal(item.getApprovedValue());
            } catch (NumberFormatException exception) {
                throw new BusinessValidationException("Approved numeric field is invalid");
            }
        } else if (type == AnswerType.TEXT || type == AnswerType.SINGLE_SELECT) {
            text = item.getApprovedValue();
        } else {
            throw new BusinessValidationException("Approved field type is not executable");
        }
        plan.add(
                item.getExternalId(),
                item.getCanonicalKey(),
                type,
                text,
                bool,
                number,
                ValueSource.PREPARATION_APPROVAL,
                approval.getId(),
                approval.getApprovedAt());
        if (item.selectionEntity() != null) {
            plan.getItems().getLast().bindSelection(item.selectionEntity());
        }
    }

    @Transactional(readOnly = true)
    public PlanResponse get(Long applicationId, Long sessionId) {
        session(applicationId, sessionId);
        return response(
                plans.findBySessionId(sessionId)
                        .orElseThrow(
                                () ->
                                        new BusinessValidationException(
                                                "Field plan not found for preparation session")));
    }

    public ResultsResponse record(Long applicationId, Long sessionId, ResultsRequest request) {
        ApplicationPreparationSession session = session(applicationId, sessionId);
        if (session.getState() != SessionState.PREPARING_FIELDS) {
            throw new BusinessValidationException("Preparation session must be preparing fields");
        }
        ApprovedFieldPlan plan =
                plans.findBySessionId(sessionId)
                        .orElseThrow(
                                () ->
                                        new BusinessValidationException(
                                                "Field plan not found for preparation session"));
        List<ApprovedFieldPlanItem> expected =
                items.findByPlanIdOrderByDisplayOrderAscIdAsc(plan.getId());
        Map<Long, ResultInput> supplied = new HashMap<>();
        for (ResultInput input : request.results()) {
            if (supplied.put(input.planItemId(), input) != null) {
                throw new BusinessValidationException("Duplicate field preparation result");
            }
        }
        if (expected.size() != supplied.size()
                || expected.stream().anyMatch(i -> !supplied.containsKey(i.getId()))) {
            throw new BusinessValidationException(
                    "Report exactly one result for every planned field");
        }
        if (expected.stream().anyMatch(i -> results.existsByPlanItemId(i.getId()))) {
            throw new BusinessValidationException(
                    "Field preparation results were already recorded");
        }
        long prepared = 0, skipped = 0, failed = 0;
        for (ApprovedFieldPlanItem item : expected) {
            ResultInput input = supplied.get(item.getId());
            if (input.outcome() == Outcome.PREPARED && input.preparedAt() == null) {
                throw new BusinessValidationException("Prepared fields require a timestamp");
            }
            results.save(
                    new FieldPreparationResult(
                            item,
                            input.outcome(),
                            normalize(input.safeMessage()),
                            input.preparedAt()));
            switch (input.outcome()) {
                case PREPARED -> prepared++;
                case SKIPPED -> skipped++;
                case FAILED -> failed++;
            }
        }
        EventType eventType;
        if (failed > 0) {
            session.fail();
            eventType = EventType.FIELD_PREPARATION_FAILED;
        } else {
            eventType = EventType.FIELD_PREPARATION_COMPLETED;
        }
        sessions.saveAndFlush(session);
        events.save(
                new PreparationSessionEvent(
                        session,
                        eventType,
                        false,
                        failed > 0 ? "Field preparation failed" : "Field preparation completed",
                        null,
                        null));
        return new ResultsResponse(plan.getId(), prepared, skipped, failed, OffsetDateTime.now());
    }

    private ApplicationPreparationSession session(Long app, Long id) {
        return sessions.findByIdAndApplicationId(id, app)
                .orElseThrow(
                        () ->
                                new BusinessValidationException(
                                        "Preparation session not found for application"));
    }

    private PlanResponse response(ApprovedFieldPlan p) {
        return new PlanResponse(
                p.getId(),
                p.getSession().getId(),
                p.getGeneratedAt(),
                p.getItems().stream()
                        .map(
                                i ->
                                        new PlanItemResponse(
                                                i.getId(),
                                                i.getExternalId(),
                                                i.getCanonicalKey(),
                                                i.getAnswerType(),
                                                i.getTextValue(),
                                                i.getBooleanValue(),
                                                i.getNumberValue(),
                                                i.getValueSource(),
                                                i.getSourceRecordId(),
                                                i.getSourceVerifiedAt(),
                                                i.getSelectionBinding()))
                        .toList());
    }

    private String normalize(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}

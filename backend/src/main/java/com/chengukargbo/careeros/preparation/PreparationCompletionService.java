package com.chengukargbo.careeros.preparation;

import static com.chengukargbo.careeros.preparation.PreparationCompletionDtos.*;

import com.chengukargbo.careeros.applications.ApplicationStatus;
import com.chengukargbo.careeros.applications.lock.*;
import com.chengukargbo.careeros.automation.*;
import com.chengukargbo.careeros.automation.AutomationEnums.*;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.preparation.FieldPreparationResult.Outcome;
import com.chengukargbo.careeros.preparation.PreparationEnums.*;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@Service
@Transactional
public class PreparationCompletionService {
    private final ApplicationPreparationSessionRepository sessions;
    private final ApprovedFieldPlanRepository plans;
    private final ApprovedFieldPlanItemRepository items;
    private final FieldPreparationResultRepository results;
    private final PreparationApprovalRepository approvals;
    private final PreparationExecutionAuthorizationRepository authorizations;
    private final PreparationSessionEventRepository events;
    private final ApplicationLockGuard locks;
    private final ApplicationAutomationService automation;

    public PreparationCompletionService(
            ApplicationPreparationSessionRepository sessions,
            ApprovedFieldPlanRepository plans,
            ApprovedFieldPlanItemRepository items,
            FieldPreparationResultRepository results,
            PreparationApprovalRepository approvals,
            PreparationExecutionAuthorizationRepository authorizations,
            PreparationSessionEventRepository events,
            ApplicationLockGuard locks,
            ApplicationAutomationService automation) {
        this.sessions = sessions;
        this.plans = plans;
        this.items = items;
        this.results = results;
        this.approvals = approvals;
        this.authorizations = authorizations;
        this.events = events;
        this.locks = locks;
        this.automation = automation;
    }

    public Response complete(
            Long applicationId, Long sessionId, Long planId, CompleteRequest request) {
        if (!Objects.equals(sessionId, request.sessionId())
                || !Objects.equals(planId, request.approvedFieldPlanId())) {
            fail("Completion identity does not match the requested session and field plan");
        }
        ApplicationPreparationSession session = lockedSession(applicationId, sessionId);
        Validated validated = validate(applicationId, session, planId, request);
        if (session.getState() == SessionState.READY_FOR_REVIEW) {
            return response(validated, session);
        }
        if (session.getState() != SessionState.PREPARING_FIELDS) {
            fail("Preparation session must be preparing fields");
        }
        session.readyForReview();
        sessions.saveAndFlush(session);
        events.save(
                new PreparationSessionEvent(
                        session,
                        EventType.FIELD_PREPARATION_READY_FOR_REVIEW,
                        false,
                        "Approved field plan "
                                + planId
                                + " completed under execution authorization "
                                + request.executionAuthorizationId(),
                        "plan:" + planId,
                        "authorization:" + request.executionAuthorizationId()));
        return response(validated, session);
    }

    @Transactional(readOnly = true)
    public Eligibility eligibility(Long applicationId, Long sessionId) {
        ApplicationPreparationSession session = readSession(applicationId, sessionId);
        ApprovedFieldPlan plan = plans.findBySessionId(sessionId).orElse(null);
        PreparationExecutionAuthorization authorization =
                authorizations
                        .findFirstBySessionIdAndResultOrderByOccurredAtDescIdDesc(
                                sessionId, PreparationExecutionAuthorization.Result.AUTHORIZED)
                        .orElse(null);
        PreparationApproval approval =
                authorization == null
                        ? null
                        : approvals.findById(authorization.getAuthorizedApprovalId()).orElse(null);
        if (plan == null || authorization == null || approval == null) {
            String reason =
                    plan == null
                            ? "Approved field plan not found"
                            : authorization == null
                                    ? "Authorized execution not found"
                                    : "Preparation approval not found";
            return eligibility(
                    false,
                    session,
                    approval,
                    authorization,
                    plan,
                    counts(plan, approval),
                    "COMPLETION_IDENTITY_MISSING",
                    reason);
        }
        CompleteRequest identity =
                new CompleteRequest(
                        sessionId,
                        approval.getId(),
                        authorization.getId(),
                        plan.getId(),
                        authorization.getRequestedPlanHash(),
                        executable(approval).size(),
                        false,
                        "PREPARE_ONLY");
        try {
            Validated validated = validate(applicationId, session, plan.getId(), identity);
            return eligibility(
                    true, session, approval, authorization, plan, counts(validated), null, null);
        } catch (BusinessValidationException exception) {
            return eligibility(
                    false,
                    session,
                    approval,
                    authorization,
                    plan,
                    counts(plan, approval),
                    "COMPLETION_INVARIANT_FAILED",
                    exception.getMessage());
        }
    }

    @Transactional(readOnly = true)
    public Response getForSession(Long applicationId, Long sessionId) {
        ApprovedFieldPlan plan =
                plans.findBySessionId(sessionId)
                        .orElseThrow(() -> error("Approved field plan not found"));
        return get(applicationId, sessionId, plan.getId());
    }

    @Transactional(readOnly = true)
    public Response get(Long applicationId, Long sessionId, Long planId) {
        ApplicationPreparationSession session = readSession(applicationId, sessionId);
        if (session.getState() != SessionState.READY_FOR_REVIEW) {
            fail("Preparation is not ready for manual review");
        }
        ApprovedFieldPlan plan =
                plans.findById(planId).orElseThrow(() -> error("Approved field plan not found"));
        if (!plan.getSession().getId().equals(sessionId)) {
            fail("Approved field plan does not belong to the preparation session");
        }
        PreparationExecutionAuthorization authorization =
                authorizations
                        .findFirstBySessionIdAndResultOrderByOccurredAtDescIdDesc(
                                sessionId, PreparationExecutionAuthorization.Result.AUTHORIZED)
                        .orElseThrow(() -> error("Authorized execution not found"));
        PreparationApproval approval =
                approvals
                        .findById(authorization.getAuthorizedApprovalId())
                        .orElseThrow(() -> error("Preparation approval not found"));
        CompleteRequest identity =
                new CompleteRequest(
                        sessionId,
                        approval.getId(),
                        authorization.getId(),
                        planId,
                        authorization.getRequestedPlanHash(),
                        executable(approval).size(),
                        false,
                        "PREPARE_ONLY");
        return response(validate(applicationId, session, planId, identity), session);
    }

    private Validated validate(
            Long applicationId,
            ApplicationPreparationSession session,
            Long planId,
            CompleteRequest request) {
        if (session.getState() != SessionState.PREPARING_FIELDS
                && session.getState() != SessionState.READY_FOR_REVIEW) {
            fail("Preparation session is not completing approved fields");
        }
        if (session.getApplication().getStatus() != ApplicationStatus.SAVED
                && session.getApplication().getStatus() != ApplicationStatus.PREPARING) {
            fail("Submitted or closed applications cannot enter preparation review");
        }
        if (locks.state(applicationId) != ApplicationLockState.NOT_SUBMITTED) {
            fail("Application lock must be NOT_SUBMITTED for preparation review");
        }
        AutomationDtos.Response permission = automation.get(applicationId);
        if (permission.submissionMode() != SubmissionMode.PREPARE_ONLY
                || !"PREPARE_ONLY".equals(request.submissionMode())) {
            fail("Preparation completion requires PREPARE_ONLY submission mode");
        }
        if (permission.state() != State.APPROVED_FOR_PREP
                && permission.state() != State.NEEDS_ANSWERS
                && permission.state() != State.READY_FOR_REVIEW) {
            fail("Application automation permission does not allow preparation review");
        }
        if (request.uploadAuthorized()) {
            fail("Preparation completion cannot authorize upload");
        }
        PreparationExecutionAuthorization authorization =
                authorizations
                        .findById(request.executionAuthorizationId())
                        .orElseThrow(() -> error("Execution authorization not found"));
        PreparationExecutionAuthorization authorizedForSession =
                authorizations
                        .findFirstBySessionIdAndResultOrderByOccurredAtDescIdDesc(
                                session.getId(),
                                PreparationExecutionAuthorization.Result.AUTHORIZED)
                        .orElseThrow(
                                () ->
                                        error(
                                                "Authorized execution not found for preparation session"));
        if (!Objects.equals(authorizedForSession.getId(), authorization.getId())) {
            fail("Execution authorization is not the successful authorization for this session");
        }
        if (authorization.getResult() != PreparationExecutionAuthorization.Result.AUTHORIZED
                || !Objects.equals(authorization.getApplicationId(), applicationId)
                || !Objects.equals(authorization.getSessionId(), session.getId())
                || !Objects.equals(
                        authorization.getRequestedApprovalId(), request.preparationApprovalId())
                || !Objects.equals(
                        authorization.getAuthorizedApprovalId(), request.preparationApprovalId())
                || !Objects.equals(authorization.getRequestedPlanHash(), request.planHash())) {
            fail("Execution authorization identity does not match completion request");
        }
        if (authorization.getBegunAt() == null && !authorization.isLegacyAuthorization()) {
            fail("Execution authorization has not begun");
        }
        PreparationApproval approval =
                approvals
                        .findById(request.preparationApprovalId())
                        .orElseThrow(() -> error("Preparation approval not found"));
        if (!approval.getApplication().getId().equals(applicationId)
                || !approval.getSession().getId().equals(session.getId())
                || !approval.getPlanHash().equals(request.planHash())
                || !approval.getSnapshotFingerprint()
                        .equals(approval.getSnapshot().getSnapshotFingerprint())) {
            fail("Preparation approval identity does not match authorized execution");
        }
        ApprovedFieldPlan plan =
                plans.findById(planId).orElseThrow(() -> error("Approved field plan not found"));
        if (!plan.getSession().getId().equals(session.getId())) {
            fail("Approved field plan does not belong to authorized session");
        }
        List<PreparationApprovalItem> executable = executable(approval);
        List<ApprovedFieldPlanItem> planned = items.findByPlanIdOrderByDisplayOrderAscIdAsc(planId);
        if (request.expectedExecutableFieldCount() != executable.size()
                || planned.size() != executable.size()) {
            fail("Executable field count does not match frozen approval");
        }
        Map<String, PreparationApprovalItem> frozen = new HashMap<>();
        for (var item : executable) {
            frozen.put(item.getExternalId(), item);
        }
        Set<Long> plannedIds = new HashSet<>();
        for (var item : planned) {
            var source = frozen.get(item.getExternalId());
            if (!plannedIds.add(item.getId())
                    || item.getValueSource() != ApprovedFieldPlan.ValueSource.PREPARATION_APPROVAL
                    || !Objects.equals(item.getSourceRecordId(), approval.getId())
                    || source == null
                    || !Objects.equals(source.getCanonicalKey(), item.getCanonicalKey())
                    || !Objects.equals(source.getInputType(), item.getAnswerType().name())) {
                fail("Approved field plan contains an unauthorized item");
            }
        }
        List<FieldPreparationResult> recorded =
                results.findByPlanItemPlanIdOrderByPlanItemDisplayOrderAscIdAsc(planId);
        Map<Long, FieldPreparationResult> byItem = new HashMap<>();
        for (var result : recorded) {
            Long itemId = result.getPlanItem().getId();
            if (!plannedIds.contains(itemId) || byItem.put(itemId, result) != null) {
                fail("Preparation results contain an unexpected or duplicate item");
            }
        }
        if (byItem.size() != planned.size()) {
            fail("Every approved field requires exactly one terminal result");
        }
        if (byItem.values().stream().anyMatch(result -> result.getOutcome() != Outcome.PREPARED)) {
            fail("All approved fields must be PREPARED before manual review");
        }
        return new Validated(approval, authorization, plan, planned, recorded);
    }

    private List<PreparationApprovalItem> executable(PreparationApproval approval) {
        return approval.getItems().stream()
                .filter(PreparationExecutableItemPolicy::isExecutableQuestion)
                .toList();
    }

    private Response response(Validated value, ApplicationPreparationSession session) {
        Map<Long, FieldPreparationResult> recorded = new HashMap<>();
        value.results().forEach(r -> recorded.put(r.getPlanItem().getId(), r));
        List<Field> fields =
                value.items().stream()
                        .map(
                                i -> {
                                    var r = recorded.get(i.getId());
                                    return new Field(
                                            i.getExternalId(),
                                            i.getCanonicalKey(),
                                            i.getAnswerType().name(),
                                            r.getOutcome().name(),
                                            r.getSafeMessage(),
                                            r.getPreparedAt());
                                })
                        .toList();
        int intentional =
                (int)
                        value.approval().getItems().stream()
                                .filter(
                                        i ->
                                                !i.isRequired()
                                                        && "INTENTIONALLY_UNMAPPED"
                                                                .equals(i.getMappingState()))
                                .count();
        List<Material> materials =
                value.approval().getItems().stream()
                        .filter(i -> "UPLOAD".equals(i.getItemKind()))
                        .map(
                                i ->
                                        new Material(
                                                i.getExternalId(),
                                                i.isRequired(),
                                                i.getMaterialId(),
                                                i.getMaterialType(),
                                                i.getReadinessState()))
                        .toList();
        return new Response(
                session.getApplication().getId(),
                session.getId(),
                value.approval().getId(),
                value.approval().getVersionNumber(),
                value.authorization().getId(),
                value.plan().getId(),
                value.approval().getPlanHash(),
                value.approval().getSnapshot().getId(),
                value.approval().getSnapshotFingerprint(),
                session.getCompletedAt(),
                fields.size(),
                fields.size(),
                0,
                0,
                fields,
                intentional,
                materials,
                false,
                "PREPARE_ONLY",
                session.getState().name());
    }

    private Counts counts(ApprovedFieldPlan plan, PreparationApproval approval) {
        List<ApprovedFieldPlanItem> planned =
                plan == null
                        ? List.of()
                        : items.findByPlanIdOrderByDisplayOrderAscIdAsc(plan.getId());
        List<FieldPreparationResult> recorded =
                plan == null
                        ? List.of()
                        : results.findByPlanItemPlanIdOrderByPlanItemDisplayOrderAscIdAsc(
                                plan.getId());
        int prepared =
                (int) recorded.stream().filter(r -> r.getOutcome() == Outcome.PREPARED).count();
        int failed = (int) recorded.stream().filter(r -> r.getOutcome() == Outcome.FAILED).count();
        int skipped =
                (int) recorded.stream().filter(r -> r.getOutcome() == Outcome.SKIPPED).count();
        int intentional =
                approval == null
                        ? 0
                        : (int)
                                approval.getItems().stream()
                                        .filter(
                                                i ->
                                                        !i.isRequired()
                                                                && "INTENTIONALLY_UNMAPPED"
                                                                        .equals(
                                                                                i
                                                                                        .getMappingState()))
                                        .count();
        int materials =
                approval == null
                        ? 0
                        : (int)
                                approval.getItems().stream()
                                        .filter(i -> "UPLOAD".equals(i.getItemKind()))
                                        .count();
        return new Counts(planned.size(), prepared, failed, skipped, intentional, materials);
    }

    private Counts counts(Validated value) {
        int prepared =
                (int)
                        value.results().stream()
                                .filter(r -> r.getOutcome() == Outcome.PREPARED)
                                .count();
        int failed =
                (int)
                        value.results().stream()
                                .filter(r -> r.getOutcome() == Outcome.FAILED)
                                .count();
        int skipped =
                (int)
                        value.results().stream()
                                .filter(r -> r.getOutcome() == Outcome.SKIPPED)
                                .count();
        int intentional =
                (int)
                        value.approval().getItems().stream()
                                .filter(
                                        i ->
                                                !i.isRequired()
                                                        && "INTENTIONALLY_UNMAPPED"
                                                                .equals(i.getMappingState()))
                                .count();
        int materials =
                (int)
                        value.approval().getItems().stream()
                                .filter(i -> "UPLOAD".equals(i.getItemKind()))
                                .count();
        return new Counts(value.items().size(), prepared, failed, skipped, intentional, materials);
    }

    private Eligibility eligibility(
            boolean eligible,
            ApplicationPreparationSession session,
            PreparationApproval approval,
            PreparationExecutionAuthorization authorization,
            ApprovedFieldPlan plan,
            Counts counts,
            String code,
            String reason) {
        return new Eligibility(
                eligible,
                session.getState() == SessionState.READY_FOR_REVIEW,
                code,
                reason,
                session.getApplication().getId(),
                session.getId(),
                approval == null ? null : approval.getId(),
                authorization == null ? null : authorization.getId(),
                plan == null ? null : plan.getId(),
                counts.planned(),
                counts.prepared(),
                counts.failed(),
                counts.skipped(),
                counts.intentional(),
                counts.materials(),
                false,
                "PREPARE_ONLY",
                session.getState().name());
    }

    private ApplicationPreparationSession lockedSession(Long app, Long id) {
        return sessions.findForExecution(id, app)
                .orElseThrow(() -> error("Preparation session not found for application"));
    }

    private ApplicationPreparationSession readSession(Long app, Long id) {
        return sessions.findByIdAndApplicationId(id, app)
                .orElseThrow(() -> error("Preparation session not found for application"));
    }

    private static BusinessValidationException error(String message) {
        return new BusinessValidationException(message);
    }

    private static void fail(String message) {
        throw error(message);
    }

    private record Validated(
            PreparationApproval approval,
            PreparationExecutionAuthorization authorization,
            ApprovedFieldPlan plan,
            List<ApprovedFieldPlanItem> items,
            List<FieldPreparationResult> results) {}

    private record Counts(
            int planned, int prepared, int failed, int skipped, int intentional, int materials) {}
}

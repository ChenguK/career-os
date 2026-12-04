package com.chengukargbo.careeros.humanreview;

import com.chengukargbo.careeros.common.exception.BusinessValidationException;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.*;
import java.util.*;

@Service
@Transactional
public class HumanInterventionRecoveryDispatchService {
    static final String WORKER_PROTOCOL_VERSION = "schema78-recovery-v2";

    public enum Decision {
        SAFE_TO_DISPATCH,
        RESUME_EXISTING_OWNER,
        FRESH_DISPATCH_ALLOWED,
        HUMAN_RECOVERY_REQUIRED,
        INELIGIBLE
    }

    public record View(
            Long attemptId,
            UUID dispatchId,
            Long operationId,
            int ordinal,
            String state,
            String decision,
            Long lifecycleId,
            OffsetDateTime leaseExpiresAt,
            boolean providerInteractionMayHaveBegun,
            String safeReason) {}

    private static final Duration LEASE = Duration.ofMinutes(2);
    private final HumanInterventionRecoveryOperationRepository operations;
    private final HumanInterventionRecoveryDispatchAttemptRepository attempts;
    private final HumanInterventionRecoveryDispatchReconciliationRepository reconciliations;
    private final HumanInterventionRecoveryLineageResolver lineage;
    private final SupervisedBrowserSessionRepository lifecycles;
    private final HumanReviewTaskRepository tasks;
    private final HumanInterventionService interventions;
    private final OwnedSupervisedWorkerRegistry workers;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    @org.springframework.beans.factory.annotation.Autowired
    public HumanInterventionRecoveryDispatchService(
            HumanInterventionRecoveryOperationRepository operations,
            HumanInterventionRecoveryDispatchAttemptRepository attempts,
            HumanInterventionRecoveryDispatchReconciliationRepository reconciliations,
            HumanInterventionRecoveryLineageResolver lineage,
            SupervisedBrowserSessionRepository lifecycles,
            HumanReviewTaskRepository tasks,
            HumanInterventionService interventions,
            OwnedSupervisedWorkerRegistry workers,
            JdbcTemplate jdbc) {
        this(
                operations,
                attempts,
                reconciliations,
                lineage,
                lifecycles,
                tasks,
                interventions,
                workers,
                jdbc,
                Clock.systemUTC());
    }

    HumanInterventionRecoveryDispatchService(
            HumanInterventionRecoveryOperationRepository operations,
            HumanInterventionRecoveryDispatchAttemptRepository attempts,
            HumanInterventionRecoveryDispatchReconciliationRepository reconciliations,
            HumanInterventionRecoveryLineageResolver lineage,
            SupervisedBrowserSessionRepository lifecycles,
            HumanReviewTaskRepository tasks,
            HumanInterventionService interventions,
            OwnedSupervisedWorkerRegistry workers,
            JdbcTemplate jdbc,
            Clock clock) {
        this.operations = operations;
        this.attempts = attempts;
        this.reconciliations = reconciliations;
        this.lineage = lineage;
        this.lifecycles = lifecycles;
        this.tasks = tasks;
        this.interventions = interventions;
        this.workers = workers;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public View decide(Long operationId) {
        var op =
                operations
                        .findById(operationId)
                        .orElseThrow(() -> error("Recovery operation not found"));
        return decide(op, attempts.findByRecoveryOperationIdOrderByAttemptOrdinalAsc(operationId));
    }

    public View claim(Long operationId, String claimant) {
        var op =
                operations
                        .findForUpdate(operationId)
                        .orElseThrow(() -> error("Recovery operation not found"));
        var history = attempts.findByRecoveryOperationIdOrderByAttemptOrdinalAsc(operationId);
        var decision = decide(op, history);
        if (decision.decision().equals(Decision.RESUME_EXISTING_OWNER.name())) {
            return decision;
        }
        if (!Set.of(Decision.SAFE_TO_DISPATCH.name(), Decision.FRESH_DISPATCH_ALLOWED.name())
                .contains(decision.decision())) {
            throw error("Recovery dispatch is not safely claimable: " + decision.safeReason());
        }
        var now = OffsetDateTime.now(clock);
        var stale = history.stream().filter(a -> !a.terminal()).findFirst().orElse(null);
        if (stale != null) {
            if (stale.crossedProviderBoundary()
                    || stale.getLeaseExpiresAt() == null
                    || stale.getLeaseExpiresAt().isAfter(now)
                    || workers.hasLiveWorker(op.getApplicationId())) {
                throw error("Existing recovery dispatch cannot be replaced safely");
            }
            if (stale.getSupervisedBrowserSessionId() != null) {
                lifecycles
                        .findById(stale.getSupervisedBrowserSessionId())
                        .filter(l -> l.getEndedAt() == null)
                        .ifPresent(l -> l.state(SupervisedBrowserSession.State.FAILED));
            }
            stale.abandonBeforeInteraction("LEASE_EXPIRED_BEFORE_PROVIDER_INTERACTION", now);
            attempts.saveAndFlush(stale);
        }
        var attempt =
                new HumanInterventionRecoveryDispatchAttempt(operationId, history.size() + 1, now);
        attempt.claim(claimant, now, now.plus(LEASE));
        return view(attempts.saveAndFlush(attempt), Decision.RESUME_EXISTING_OWNER, null);
    }

    public View acknowledge(UUID dispatchId, String worker, String protocol) {
        if (!WORKER_PROTOCOL_VERSION.equals(protocol)) {
            throw error("Recovery worker protocol does not match the backend");
        }
        var a =
                attempts.findForUpdate(dispatchId)
                        .orElseThrow(() -> error("Recovery dispatch not found"));
        var op =
                operations
                        .findForUpdate(a.getRecoveryOperationId())
                        .orElseThrow(() -> error("Recovery operation not found"));
        var current = lineage.resolve(op.getApplicationId(), op.getSourceHumanReviewTaskId());
        if (!scopeMatches(op, current) || !executionStateValid(op, current)) {
            throw error("Recovery authority no longer matches current authoritative state");
        }
        if (a.getSupervisedBrowserSessionId() == null) {
            throw error("Recovery lifecycle ownership is unavailable");
        }
        var lifecycle =
                lifecycles
                        .findById(a.getSupervisedBrowserSessionId())
                        .orElseThrow(() -> error("Recovery lifecycle not found"));
        if (!Objects.equals(lifecycle.getHumanInterventionRecoveryOperationId(), op.getId())
                || !Objects.equals(
                        lifecycle.getHumanInterventionRecoveryDispatchAttemptId(), a.getId())
                || lifecycle.getEndedAt() != null) {
            throw error("Recovery lifecycle ownership does not match dispatch");
        }
        a.acknowledge(worker, OffsetDateTime.now(clock));
        return view(a, Decision.RESUME_EXISTING_OWNER, null);
    }

    public View heartbeat(UUID dispatchId, String worker) {
        var a =
                attempts.findForUpdate(dispatchId)
                        .orElseThrow(() -> error("Recovery dispatch not found"));
        var now = OffsetDateTime.now(clock);
        a.heartbeat(worker, now, now.plus(LEASE));
        return view(a, Decision.RESUME_EXISTING_OWNER, null);
    }

    public View bindLifecycle(UUID dispatchId, Long lifecycleId) {
        var a =
                attempts.findForUpdate(dispatchId)
                        .orElseThrow(() -> error("Recovery dispatch not found"));
        var lifecycle =
                lifecycles
                        .findById(lifecycleId)
                        .orElseThrow(() -> error("Recovery lifecycle not found"));
        var op = operations.findById(a.getRecoveryOperationId()).orElseThrow();
        if (!Objects.equals(lifecycle.getApplicationId(), op.getApplicationId())
                || !Objects.equals(
                        lifecycle.getPreparationSessionId(), op.getPreparationSessionId())) {
            throw error("Recovery lifecycle lineage does not match");
        }
        lifecycle.bindRecoveryDispatch(op.getId(), a.getId());
        a.bindLifecycle(lifecycleId);
        return view(a, Decision.RESUME_EXISTING_OWNER, null);
    }

    public View providerInteractionStarted(UUID dispatchId, String worker) {
        var a =
                attempts.findForUpdate(dispatchId)
                        .orElseThrow(() -> error("Recovery dispatch not found"));
        if (!Objects.equals(a.getWorkerId(), worker)) {
            throw error("Recovery worker does not own dispatch");
        }
        a.providerInteractionStarted(OffsetDateTime.now(clock));
        return view(a, Decision.RESUME_EXISTING_OWNER, null);
    }

    public View waitingForHuman(UUID dispatchId, String worker) {
        var a =
                attempts.findForUpdate(dispatchId)
                        .orElseThrow(() -> error("Recovery dispatch not found"));
        if (!Objects.equals(a.getWorkerId(), worker)) {
            throw error("Recovery worker does not own dispatch");
        }
        a.waitingForHuman(OffsetDateTime.now(clock));
        return view(a, Decision.RESUME_EXISTING_OWNER, null);
    }

    public View completeSuccessful(UUID dispatchId, String worker) {
        var a =
                attempts.findForUpdate(dispatchId)
                        .orElseThrow(() -> error("Recovery dispatch not found"));
        if (a.getState() == HumanInterventionRecoveryDispatchAttempt.State.COMPLETED) {
            return view(a, Decision.INELIGIBLE, "Recovery dispatch completed");
        }
        if (!Objects.equals(a.getWorkerId(), worker)
                || a.getState()
                        != HumanInterventionRecoveryDispatchAttempt.State.WAITING_FOR_HUMAN) {
            throw error("Recovery worker does not own a waiting dispatch");
        }
        var op =
                operations
                        .findForUpdate(a.getRecoveryOperationId())
                        .orElseThrow(() -> error("Recovery operation not found"));
        var lifecycle = requireCompletionOwnership(op, a, op.getResultingHumanReviewTaskId());
        requireSuccessfulEvidence(op, a, lifecycle.getId());
        lifecycle.finalizationState("READY");
        lifecycle.terminal(
                SupervisedBrowserSession.State.ENDED,
                "COMPLETED",
                "Supervised lifecycle completed after verified human hand back");
        a.complete(OffsetDateTime.now(clock));
        op.completeAfterHumanWait();
        interventions.completeVerifiedHandBack(
                op.getApplicationId(), op.getResultingHumanReviewTaskId(), worker);
        return view(a, Decision.INELIGIBLE, "Recovery dispatch completed");
    }

    public View phase(UUID dispatchId, String worker, String phase) {
        var a =
                attempts.findForUpdate(dispatchId)
                        .orElseThrow(() -> error("Recovery dispatch not found"));
        if (!Objects.equals(a.getWorkerId(), worker)) {
            throw error("Recovery worker does not own dispatch");
        }
        if ("TEXT_RESTORATION_COMPLETED".equals(phase)
                && a.getState()
                        == HumanInterventionRecoveryDispatchAttempt.State
                                .PROVIDER_INTERACTION_STARTED) {
            a.phase(phase);
        } else {
            throw error("Recovery phase transition is invalid");
        }
        return view(a, Decision.RESUME_EXISTING_OWNER, null);
    }

    public void bindReplacementHumanTask(UUID dispatchId, Long taskId) {
        var a =
                attempts.findForUpdate(dispatchId)
                        .orElseThrow(() -> error("Recovery dispatch not found"));
        if (a.getState() != HumanInterventionRecoveryDispatchAttempt.State.WAITING_FOR_HUMAN
                || a.getSupervisedBrowserSessionId() == null) {
            throw error("Recovery dispatch is not waiting for human action");
        }
        var task =
                tasks.findById(taskId).orElseThrow(() -> error("Replacement human task not found"));
        if (task.getSupervisedBrowserSession() == null
                || !Objects.equals(
                        task.getSupervisedBrowserSession().getId(),
                        a.getSupervisedBrowserSessionId())) {
            throw error("Replacement human task does not belong to the recovery lifecycle");
        }
        task.bindRecoveryOperation(a.getRecoveryOperationId());
        task.bindRecoveryDispatch(a.getId());
        a.phase("HUMAN_BOUNDARY_REACHED");
        var op = operations.findForUpdate(a.getRecoveryOperationId()).orElseThrow();
        op.waitingForHuman(a.getSupervisedBrowserSessionId(), taskId);
    }

    public void bindPhaseEvidence(
            UUID dispatchId, Long resultId, Long verificationId, Long taskId) {
        var a =
                attempts.findForUpdate(dispatchId)
                        .orElseThrow(() -> error("Recovery dispatch not found"));
        var op = operations.findForUpdate(a.getRecoveryOperationId()).orElseThrow();
        if (a.getSupervisedBrowserSessionId() == null) {
            throw error("Recovery lifecycle is unavailable");
        }
        if (resultId != null) {
            int n =
                    jdbc.update(
                            "update material_upload_results r set human_intervention_recovery_dispatch_attempt_id=? from material_upload_authorizations ma where r.id=? and r.authorization_id=ma.id and r.supervised_browser_session_id=? and ma.human_intervention_recovery_dispatch_attempt_id=? and r.human_intervention_recovery_dispatch_attempt_id is null",
                            a.getId(),
                            resultId,
                            a.getSupervisedBrowserSessionId(),
                            a.getId());
            if (n != 1 && !ownedDispatchOnly("material_upload_results", resultId, a.getId())) {
                throw error("Upload result dispatch ownership does not match");
            }
        }
        if (verificationId != null) {
            int n =
                    jdbc.update(
                            "update material_upload_provider_verifications v set human_intervention_recovery_dispatch_attempt_id=? from material_upload_results r where v.id=? and v.upload_result_id=r.id and r.human_intervention_recovery_dispatch_attempt_id=? and v.human_intervention_recovery_operation_id=? and v.human_intervention_recovery_dispatch_attempt_id is null",
                            a.getId(),
                            verificationId,
                            a.getId(),
                            op.getId());
            if (n != 1
                    && !ownedDispatch(
                            "material_upload_provider_verifications",
                            verificationId,
                            op.getId(),
                            a.getId())) {
                throw error("Provider verification dispatch ownership does not match");
            }
        }
        if (taskId != null) {
            int n =
                    jdbc.update(
                            "update application_human_review_tasks set human_intervention_recovery_operation_id=?,human_intervention_recovery_dispatch_attempt_id=? where id=? and supervised_browser_session_id=? and human_intervention_recovery_operation_id is null and human_intervention_recovery_dispatch_attempt_id is null",
                            op.getId(),
                            a.getId(),
                            taskId,
                            a.getSupervisedBrowserSessionId());
            if (n != 1
                    && !ownedDispatch(
                            "application_human_review_tasks", taskId, op.getId(), a.getId())) {
                throw error("Human task dispatch ownership does not match");
            }
            if (op.getState() == HumanInterventionRecoveryOperation.State.IN_PROGRESS) {
                a.phase("HUMAN_BOUNDARY_REACHED");
                op.waitingForHuman(a.getSupervisedBrowserSessionId(), taskId);
            }
        }
    }

    public void bindDownstreamAuthority(
            UUID dispatchId, Long restorationAuthorizationId, Long materialAuthorizationId) {
        var a =
                attempts.findForUpdate(dispatchId)
                        .orElseThrow(() -> error("Recovery dispatch not found"));
        var op = operations.findById(a.getRecoveryOperationId()).orElseThrow();
        if (restorationAuthorizationId != null) {
            int n =
                    jdbc.update(
                            "update text_restoration_authorizations set human_intervention_recovery_operation_id=?,human_intervention_recovery_dispatch_attempt_id=? where id=? and application_id=? and session_id=? and human_intervention_recovery_operation_id is null",
                            op.getId(),
                            a.getId(),
                            restorationAuthorizationId,
                            op.getApplicationId(),
                            op.getPreparationSessionId());
            if (n != 1
                    && !ownedDispatch(
                            "text_restoration_authorizations",
                            restorationAuthorizationId,
                            op.getId(),
                            a.getId())) {
                throw error("Restoration authority recovery ownership does not match");
            }
        }
        if (materialAuthorizationId != null) {
            int n =
                    jdbc.update(
                            "update material_upload_authorizations set human_intervention_recovery_operation_id=?,human_intervention_recovery_dispatch_attempt_id=? where id=? and application_id=? and session_id=? and human_intervention_recovery_operation_id is null",
                            op.getId(),
                            a.getId(),
                            materialAuthorizationId,
                            op.getApplicationId(),
                            op.getPreparationSessionId());
            if (n != 1
                    && !ownedDispatch(
                            "material_upload_authorizations",
                            materialAuthorizationId,
                            op.getId(),
                            a.getId())) {
                throw error("Material authority recovery ownership does not match");
            }
            jdbc.update(
                    "update material_upload_byte_capabilities set human_intervention_recovery_operation_id=?,human_intervention_recovery_dispatch_attempt_id=? where authorization_id=? and human_intervention_recovery_operation_id is null",
                    op.getId(),
                    a.getId(),
                    materialAuthorizationId);
        }
    }

    private boolean owned(String table, Long id, Long operation) {
        return Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "select human_intervention_recovery_operation_id=? from "
                                + table
                                + " where id=?",
                        Boolean.class,
                        operation,
                        id));
    }

    private boolean ownedDispatch(String table, Long id, Long operation, Long dispatch) {
        return Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "select human_intervention_recovery_operation_id=? and human_intervention_recovery_dispatch_attempt_id=? from "
                                + table
                                + " where id=?",
                        Boolean.class,
                        operation,
                        dispatch,
                        id));
    }

    private boolean ownedDispatchOnly(String table, Long id, Long dispatch) {
        return Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "select human_intervention_recovery_dispatch_attempt_id=? from "
                                + table
                                + " where id=?",
                        Boolean.class,
                        dispatch,
                        id));
    }

    public View abandonExpiredBeforeInteraction(UUID dispatchId, String classification) {
        var a =
                attempts.findForUpdate(dispatchId)
                        .orElseThrow(() -> error("Recovery dispatch not found"));
        var now = OffsetDateTime.now(clock);
        if (a.getLeaseExpiresAt() == null
                || a.getLeaseExpiresAt().isAfter(now)
                || a.crossedProviderBoundary()) {
            throw error("Recovery dispatch cannot be safely abandoned");
        }
        var op = operations.findForUpdate(a.getRecoveryOperationId()).orElseThrow();
        if (workers.hasLiveWorker(op.getApplicationId())) {
            throw error("Recovery dispatch ownership remains live or ambiguous");
        }
        if (a.getSupervisedBrowserSessionId() != null) {
            var lifecycle = lifecycles.findById(a.getSupervisedBrowserSessionId()).orElseThrow();
            if (lifecycle.getEndedAt() == null) {
                lifecycle.terminal(
                        SupervisedBrowserSession.State.FAILED,
                        classification,
                        "Recovery dispatch ended before provider interaction");
            }
        }
        a.abandonBeforeInteraction(classification, now);
        if (op.getState() == HumanInterventionRecoveryOperation.State.IN_PROGRESS
                && op.getResultingSupervisedBrowserSessionId() == null
                && op.getResultingHumanReviewTaskId() == null) {
            op.returnToStartingAfterAbandonedDispatch();
        }
        return view(a, Decision.FRESH_DISPATCH_ALLOWED, null);
    }

    public void workerLaunchFailed(UUID dispatchId) {
        workerExited(dispatchId, -1);
    }

    public void workerExited(UUID dispatchId, int exitCode) {
        var a = attempts.findForUpdate(dispatchId).orElse(null);
        if (a == null || a.terminal()) {
            return;
        }
        var now = OffsetDateTime.now(clock);
        var op = operations.findForUpdate(a.getRecoveryOperationId()).orElseThrow();
        if (a.getSupervisedBrowserSessionId() != null) {
            lifecycles
                    .findById(a.getSupervisedBrowserSessionId())
                    .filter(l -> l.getEndedAt() == null)
                    .ifPresent(
                            l ->
                                    l.terminal(
                                            SupervisedBrowserSession.State.FAILED,
                                            "WORKER_PROCESS_EXITED",
                                            "Owned recovery worker exited with code " + exitCode));
        }
        if (a.crossedProviderBoundary()) {
            a.fail("WORKER_PROCESS_EXITED_AFTER_PROVIDER_BOUNDARY", now);
        } else {
            a.abandonBeforeInteraction("WORKER_PROCESS_EXITED_BEFORE_PROVIDER_BOUNDARY", now);
            if (op.getState() == HumanInterventionRecoveryOperation.State.IN_PROGRESS
                    && op.getResultingSupervisedBrowserSessionId() == null
                    && op.getResultingHumanReviewTaskId() == null) {
                op.returnToStartingAfterAbandonedDispatch();
            }
        }
    }

    public void reconcilePreSchema75NoDispatch(Long operationId, String actor, String evidence) {
        var op =
                operations
                        .findForUpdate(operationId)
                        .orElseThrow(() -> error("Recovery operation not found"));
        if (op.getState() != HumanInterventionRecoveryOperation.State.STARTING
                || op.getResultingSupervisedBrowserSessionId() != null
                || op.getResultingHumanReviewTaskId() != null
                || !attempts.findByRecoveryOperationIdOrderByAttemptOrdinalAsc(operationId)
                        .isEmpty()) {
            throw error("Operation is not eligible for pre-dispatch reconciliation");
        }
        if (!noDownstreamEvidence(op)) {
            throw error("Downstream recovery execution evidence exists");
        }
        if (reconciliations.findByRecoveryOperationId(operationId).isEmpty()) {
            reconciliations.saveAndFlush(
                    new HumanInterventionRecoveryDispatchReconciliation(
                            operationId, actor, evidence, OffsetDateTime.now(clock)));
        }
    }

    public View reconcileSuccessfulCompletion(
            Long operationId, Long attemptId, Long lifecycleId, Long taskId, String reviewedBy) {
        var op =
                operations
                        .findForUpdate(operationId)
                        .orElseThrow(() -> error("Recovery operation not found"));
        var a =
                attempts.findById(attemptId)
                        .orElseThrow(() -> error("Recovery dispatch not found"));
        if (!Objects.equals(a.getRecoveryOperationId(), operationId)
                || !Objects.equals(a.getSupervisedBrowserSessionId(), lifecycleId)) {
            throw error("Recovery completion ownership does not match");
        }
        var lifecycle = requireCompletionOwnership(op, a, taskId);
        if (lifecycle.getEndedAt() == null
                || lifecycle.getState() != SupervisedBrowserSession.State.ENDED
                || !"COMPLETED".equals(lifecycle.getTerminalClassification())) {
            throw error("Recovery lifecycle does not contain successful terminal evidence");
        }
        requireSuccessfulEvidence(op, a, lifecycleId);
        a.reconcileSuccessfulCompletion(OffsetDateTime.now(clock));
        op.completeAfterHumanWait();
        interventions.completeVerifiedHandBack(op.getApplicationId(), taskId, reviewedBy);
        return view(a, Decision.INELIGIBLE, "Reviewed successful recovery completion");
    }

    private SupervisedBrowserSession requireCompletionOwnership(
            HumanInterventionRecoveryOperation op,
            HumanInterventionRecoveryDispatchAttempt a,
            Long taskId) {
        if (taskId == null
                || !Objects.equals(
                        op.getResultingSupervisedBrowserSessionId(),
                        a.getSupervisedBrowserSessionId())
                || !Objects.equals(op.getResultingHumanReviewTaskId(), taskId)) {
            throw error("Recovery completion ownership is incomplete");
        }
        var lifecycle =
                lifecycles
                        .findById(a.getSupervisedBrowserSessionId())
                        .orElseThrow(() -> error("Recovery lifecycle not found"));
        var task = tasks.findById(taskId).orElseThrow(() -> error("Recovery human task not found"));
        if (!Objects.equals(lifecycle.getHumanInterventionRecoveryOperationId(), op.getId())
                || !Objects.equals(
                        lifecycle.getHumanInterventionRecoveryDispatchAttemptId(), a.getId())
                || task.getSupervisedBrowserSession() == null
                || !Objects.equals(task.getSupervisedBrowserSession().getId(), lifecycle.getId())
                || !Objects.equals(task.getHumanInterventionRecoveryOperationId(), op.getId())
                || !Objects.equals(task.getHumanInterventionRecoveryDispatchAttemptId(), a.getId())
                || task.getInterventionState()
                        != HumanReviewTask.InterventionState.HAND_BACK_REQUESTED) {
            throw error("Recovery completion ownership does not match");
        }
        return lifecycle;
    }

    private void requireSuccessfulEvidence(
            HumanInterventionRecoveryOperation op,
            HumanInterventionRecoveryDispatchAttempt a,
            Long lifecycleId) {
        Boolean valid =
                jdbc.queryForObject(
                        """
   select (select count(*)=1 from material_upload_results r join material_upload_provider_verifications v on v.upload_result_id=r.id
    where r.application_id=? and r.session_id=? and r.supervised_browser_session_id=? and r.human_intervention_recovery_dispatch_attempt_id=?
      and v.human_intervention_recovery_operation_id=? and v.human_intervention_recovery_dispatch_attempt_id=? and v.outcome='PROVIDER_ACCEPTED')
    and not exists(select 1 from submission_authorizations where application_id=? and submission_authorized=true)
    and not exists(select 1 from submission_attempt_results where application_id=?)
    and exists(select 1 from applications where id=? and status='SAVED' and application_date is null)
    and exists(select 1 from application_locks where application_id=? and lock_state='NOT_SUBMITTED')
    and not exists(select 1 from application_status_history where application_id=? and new_status in ('APPLIED','SUBMITTED'))
   """,
                        Boolean.class,
                        op.getApplicationId(),
                        op.getPreparationSessionId(),
                        lifecycleId,
                        a.getId(),
                        op.getId(),
                        a.getId(),
                        op.getApplicationId(),
                        op.getApplicationId(),
                        op.getApplicationId(),
                        op.getApplicationId(),
                        op.getApplicationId());
        if (!Boolean.TRUE.equals(valid)) {
            throw error("Successful recovery evidence is incomplete or submission evidence exists");
        }
    }

    private View decide(
            HumanInterventionRecoveryOperation op,
            List<HumanInterventionRecoveryDispatchAttempt> history) {
        if (op.getState() != HumanInterventionRecoveryOperation.State.STARTING
                && op.getState() != HumanInterventionRecoveryOperation.State.IN_PROGRESS
                && op.getState() != HumanInterventionRecoveryOperation.State.WAITING_FOR_HUMAN) {
            return none(
                    op, Decision.INELIGIBLE, "Operation is terminal or has not validly started");
        }
        var current = lineage.resolve(op.getApplicationId(), op.getSourceHumanReviewTaskId());
        if (!scopeMatches(op, current) || !executionStateValid(op, current)) {
            return none(
                    op,
                    Decision.INELIGIBLE,
                    "Current lineage or submission state does not permit recovery");
        }
        var active = history.stream().filter(a -> !a.terminal()).findFirst().orElse(null);
        if (active != null) {
            if (active.crossedProviderBoundary() && !workers.hasLiveWorker(op.getApplicationId())) {
                return view(
                        active,
                        Decision.HUMAN_RECOVERY_REQUIRED,
                        "Provider interaction may have begun; blind redispatch is forbidden");
            }
            if (active.getLeaseExpiresAt() != null
                    && !active.getLeaseExpiresAt().isAfter(OffsetDateTime.now(clock))
                    && !workers.hasLiveWorker(op.getApplicationId())) {
                return view(
                        active,
                        Decision.FRESH_DISPATCH_ALLOWED,
                        "Prior owner lease expired before provider interaction");
            }
            return view(active, Decision.RESUME_EXISTING_OWNER, null);
        }
        var last = history.isEmpty() ? null : history.getLast();
        if (last != null
                && last.crossedProviderBoundary()
                && !"TEXT_RESTORATION_COMPLETED".equals(last.getReconstructionPhase())) {
            return view(
                    last,
                    Decision.HUMAN_RECOVERY_REQUIRED,
                    "A prior dispatch crossed the provider-interaction boundary");
        }
        if (last != null) {
            return view(last, Decision.FRESH_DISPATCH_ALLOWED, null);
        }
        if (op.getRecoveryClassification() != null
                || reconciliations.findByRecoveryOperationId(op.getId()).isPresent()) {
            return none(op, Decision.SAFE_TO_DISPATCH, null);
        }
        return none(
                op,
                Decision.INELIGIBLE,
                "Pre-Schema-75 dispatch history requires reviewed reconciliation");
    }

    private boolean scopeMatches(
            HumanInterventionRecoveryOperation op,
            HumanInterventionRecoveryOperation.Lineage current) {
        if (HumanInterventionRecoveryOperation.COMPLETED_REVIEW_RECONSTRUCTION.equals(
                op.getRecoveryClassification())) {
            return HumanInterventionRecoveryService.completedReviewScope(current)
                    .equals(op.getRecoveryScopeHash());
        }
        if (op.getRecoveryClassification() == null) {
            return HumanInterventionRecoveryService.scope(current)
                    .equals(op.getRecoveryScopeHash());
        }
        try {
            return HumanInterventionRecoveryService.scope(
                            current,
                            lineage.acceptedAttachmentEvidenceForDispatch(current, op.getId()))
                    .equals(op.getRecoveryScopeHash());
        } catch (BusinessValidationException invalid) {
            return false;
        }
    }

    private boolean executionStateValid(
            HumanInterventionRecoveryOperation op,
            HumanInterventionRecoveryOperation.Lineage current) {
        return HumanInterventionRecoveryOperation.COMPLETED_REVIEW_RECONSTRUCTION.equals(
                        op.getRecoveryClassification())
                ? lineage.completedReviewStateValid(current, op.getId())
                : lineage.executionStateValidForDispatch(current, op.getId());
    }

    private boolean noDownstreamEvidence(HumanInterventionRecoveryOperation op) {
        Integer n =
                jdbc.queryForObject(
                        """
  select (select count(*) from supervised_browser_sessions where human_intervention_recovery_operation_id=?)+
         (select count(*) from text_restoration_authorizations where human_intervention_recovery_operation_id=?)+
         (select count(*) from material_upload_authorizations where human_intervention_recovery_operation_id=?)+
         (select count(*) from material_upload_byte_capabilities where human_intervention_recovery_operation_id=?)+
         (select count(*) from application_human_review_tasks where human_intervention_recovery_operation_id=?)
  """,
                        Integer.class,
                        op.getId(),
                        op.getId(),
                        op.getId(),
                        op.getId(),
                        op.getId());
        return n != null && n == 0;
    }

    private View none(HumanInterventionRecoveryOperation op, Decision d, String reason) {
        return new View(null, null, op.getId(), 0, null, d.name(), null, null, false, reason);
    }

    private View view(HumanInterventionRecoveryDispatchAttempt a, Decision d, String reason) {
        return new View(
                a.getId(),
                a.getDispatchId(),
                a.getRecoveryOperationId(),
                a.getAttemptOrdinal(),
                a.getState().name(),
                d.name(),
                a.getSupervisedBrowserSessionId(),
                a.getLeaseExpiresAt(),
                a.crossedProviderBoundary(),
                reason);
    }

    private static BusinessValidationException error(String m) {
        return new BusinessValidationException(m);
    }
}

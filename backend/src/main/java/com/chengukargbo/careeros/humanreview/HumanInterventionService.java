package com.chengukargbo.careeros.humanreview;

import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.handoff.HumanActionRequest.Category;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.stream.Stream;

@Service
@Transactional
public class HumanInterventionService {
    public static final String LOST_BEFORE_VERIFICATION =
            "OWNING_LIFECYCLE_ENDED_BEFORE_POST_HUMAN_VERIFICATION";

    public record Decision(
            Long taskId,
            String interventionState,
            Long supervisedBrowserSessionId,
            String lifecycleOpaqueId,
            String lifecycleState,
            boolean lifecycleActive,
            boolean browserOwnershipAvailable,
            boolean sameBrowserResumeAvailable,
            boolean recoveryRequired,
            String recoveryReason,
            String challengeCompletionVerified,
            boolean durableProviderEvidenceValid,
            boolean ephemeralProviderStateMustBeReconstructed,
            boolean freshProviderMutationAuthorityRequired,
            boolean submissionAuthorityPresent,
            boolean startAllowed,
            boolean continueAllowed,
            boolean recoverEligible,
            boolean recoveryPreparing) {}

    public record ReconciliationRequest(
            Long taskId,
            Long lifecycleId,
            Long applicationId,
            Long preparationSessionId,
            Long uploadResultId,
            Long providerVerificationId) {}

    public record ReconciliationResult(Decision decision, boolean changed) {}

    private final HumanReviewTaskRepository tasks;
    private final SupervisedBrowserSessionRepository lifecycles;
    private final HumanInterventionEventRepository events;
    private final OwnedSupervisedWorkerRegistry workers;
    private final JdbcTemplate jdbc;
    private final HumanInterventionRacePersistence racePersistence;

    @org.springframework.beans.factory.annotation.Autowired
    public HumanInterventionService(
            HumanReviewTaskRepository tasks,
            SupervisedBrowserSessionRepository lifecycles,
            HumanInterventionEventRepository events,
            OwnedSupervisedWorkerRegistry workers,
            JdbcTemplate jdbc,
            HumanInterventionRacePersistence racePersistence) {
        this.tasks = tasks;
        this.lifecycles = lifecycles;
        this.events = events;
        this.workers = workers;
        this.jdbc = jdbc;
        this.racePersistence = racePersistence;
    }

    HumanInterventionService(
            HumanReviewTaskRepository tasks,
            SupervisedBrowserSessionRepository lifecycles,
            HumanInterventionEventRepository events,
            OwnedSupervisedWorkerRegistry workers,
            JdbcTemplate jdbc) {
        this(tasks, lifecycles, events, workers, jdbc, null);
    }

    public HumanReviewTask request(
            Long applicationId,
            Long preparationSessionId,
            Long lifecycleId,
            Category category,
            String explanation,
            String externalControlId,
            String boundaryKey) {
        var lifecycle = ownedLifecycle(applicationId, preparationSessionId, lifecycleId);
        String key = boundary(boundaryKey);
        var existing =
                tasks.findBySupervisedBrowserSessionIdAndBoundaryKeyAndStateNot(
                        lifecycleId, key, HumanReviewTask.State.RESOLVED);
        if (existing.isPresent()) {
            return existing.get();
        }
        var task =
                new HumanReviewTask(
                        applicationId,
                        null,
                        category,
                        explanation,
                        externalControlId,
                        preparationSessionId);
        task.establishIntervention(lifecycle, key);
        try {
            task =
                    racePersistence == null
                            ? tasks.saveAndFlush(task)
                            : racePersistence.insert(task);
        } catch (DataIntegrityViolationException race) {
            return tasks.findBySupervisedBrowserSessionIdAndBoundaryKeyAndStateNot(
                            lifecycleId, key, HumanReviewTask.State.RESOLVED)
                    .orElseThrow(() -> race);
        }
        event(
                task,
                "INTERVENTION_REQUESTED",
                null,
                HumanReviewTask.InterventionState.PENDING_USER,
                null,
                null);
        return task;
    }

    public HumanReviewTask request(
            Long applicationId,
            Long preparationSessionId,
            String lifecycleOpaqueId,
            Category category,
            String explanation,
            String externalControlId,
            String boundaryKey) {
        var lifecycle =
                lifecycles
                        .findByOpaqueId(lifecycleOpaqueId)
                        .orElseThrow(
                                () ->
                                        new BusinessValidationException(
                                                "Supervised browser lifecycle not found"));
        return request(
                applicationId,
                preparationSessionId,
                lifecycle.getId(),
                category,
                explanation,
                externalControlId,
                boundaryKey);
    }

    public record BrowserResult(
            String sessionId,
            Long executionAuthorizationId,
            @jakarta.validation.Valid @jakarta.validation.constraints.NotNull
                    com.chengukargbo.careeros.preparation.ObservationDiagnosticDtos.BrowserEvidence
                            observation) {}

    @org.springframework.beans.factory.annotation.Autowired
    @org.springframework.context.annotation.Lazy
    private com.chengukargbo.careeros.preparation.PreparationApprovalService browserApprovals;

    /** Worker-observed assistance result; this settles a task, never an upload or submission operation. */
    public Decision observedBrowser(Long applicationId, Long taskId, BrowserResult result) {
        var task = ownedTask(applicationId, taskId);
        var lifecycle = requireLifecycle(task);
        if (result == null
                || result.observation() == null
                || result.observation().condition() == null
                || !lifecycle.getOpaqueId().equals(result.sessionId())
                || lifecycle.getEndedAt() != null
                || task.getBoundaryKey() == null
                || !task.getBoundaryKey().startsWith("HUMAN_CHALLENGE:")
                || lifecycle
                        .getLastSeenAt()
                        .isBefore(java.time.OffsetDateTime.now().minusSeconds(10))) {
            throw invalid();
        }
        if (!java.util.Set.of(
                        HumanReviewTask.InterventionState.HAND_BACK_REQUESTED,
                        HumanReviewTask.InterventionState.RESUMING)
                .contains(task.getInterventionState())) {
            throw invalid();
        }
        var condition = result.observation().condition();
        event(
                task,
                "BROWSER_OBSERVED",
                task.getInterventionState(),
                task.getInterventionState(),
                condition.name(),
                new tools.jackson.databind.ObjectMapper().writeValueAsString(result.observation()));
        if (java.util.Set.of("VERIFICATION", "POSSIBLE_VERIFICATION", "AUTHENTICATION")
                .contains(condition.name())) {
            if (task.getInterventionState()
                    == HumanReviewTask.InterventionState.HAND_BACK_REQUESTED) {
                beginResume(applicationId, taskId);
            }
            return challengeRemains(applicationId, taskId);
        }
        if (condition
                        != com.chengukargbo.careeros.preparation.ObservationDiagnosticDtos
                                .BrowserCondition.AVAILABLE
                || lifecycle.getState() != SupervisedBrowserSession.State.REVALIDATING) {
            throw invalid();
        }
        var approval = browserApprovals.status(applicationId);
        boolean currentAuthority =
                Boolean.TRUE.equals(
                        jdbc.queryForObject(
                                """
            select exists(select 1 from preparation_execution_authorizations a
              where a.id=? and a.application_id=? and a.session_id=? and a.authorized_approval_id=?
                and a.expires_at>now() and a.result='AUTHORIZED')
            """,
                                Boolean.class,
                                result.executionAuthorizationId(),
                                applicationId,
                                lifecycle.getPreparationSessionId(),
                                approval.approvalId()));
        if (!currentAuthority
                || approval.integrity()
                        != com.chengukargbo.careeros.preparation.PreparationApprovalDtos.Integrity
                                .MATCHING
                || !java.util.Set.of("CURRENT", "EXECUTED").contains(approval.status().name())) {
            throw new BusinessValidationException(
                    "Preparation authorization expired or changed. Review the current application before continuing.");
        }
        beginResume(applicationId, taskId);
        return complete(applicationId, taskId);
    }

    public Decision start(Long applicationId, Long taskId) {
        var current = decision(applicationId, taskId);
        if (!current.startAllowed()) {
            throw new BusinessValidationException(
                    "Human intervention cannot be started in its current state");
        }
        return presented(applicationId, taskId);
    }

    public Decision returnChannelReady(Long applicationId, Long taskId) {
        var task = ownedTask(applicationId, taskId);
        var lifecycle = requireLifecycle(task);
        if (task.getState() == HumanReviewTask.State.RESOLVED
                || !java.util.Set.of(
                                HumanReviewTask.InterventionState.PENDING_USER,
                                HumanReviewTask.InterventionState.USER_IN_CONTROL)
                        .contains(task.getInterventionState())
                || lifecycle.getEndedAt() != null
                || lifecycle.getState() != SupervisedBrowserSession.State.WAITING_FOR_HUMAN) {
            throw new BusinessValidationException("Human return channel is not ready");
        }
        boolean live =
                Boolean.TRUE.equals(
                        jdbc.queryForObject(
                                "select last_seen_at>now()-interval '10 seconds' and (human_intervention_recovery_dispatch_attempt_id is null or exists(select 1 from human_intervention_recovery_dispatch_attempts d where d.id=human_intervention_recovery_dispatch_attempt_id and d.state='WAITING_FOR_HUMAN')) from supervised_browser_sessions where id=?",
                                Boolean.class,
                                lifecycle.getId()));
        if (!live) {
            throw new BusinessValidationException("Human return channel is not ready");
        }
        jdbc.update(
                "update application_human_review_tasks set return_channel_ready_at=now(),worker_waiting_at=now(),controller_resolvable_at=now(),updated_at=now() where id=? and application_id=? and state<>'RESOLVED'",
                taskId,
                applicationId);
        return decision(task);
    }

    @Transactional(readOnly = true)
    public Decision continueControl(Long applicationId, Long taskId) {
        var current = decision(applicationId, taskId);
        if (!current.continueAllowed()) {
            throw new BusinessValidationException("Same-browser continuation is unavailable");
        }
        return current;
    }

    @Transactional(readOnly = true)
    public Decision recover(Long applicationId, Long taskId) {
        var current = decision(applicationId, taskId);
        if (!current.recoverEligible()) {
            throw new BusinessValidationException("Human intervention recovery is unavailable");
        }
        return current;
    }

    public Decision presented(Long applicationId, Long taskId) {
        return transition(
                applicationId,
                taskId,
                HumanReviewTask.InterventionState.USER_IN_CONTROL,
                "TASK_PRESENTED",
                null);
    }

    public Decision handBack(Long applicationId, Long taskId) {
        var task = ownedTask(applicationId, taskId);
        ensureResumable(task);
        return transition(
                task,
                HumanReviewTask.InterventionState.HAND_BACK_REQUESTED,
                "HAND_BACK_REQUESTED",
                null);
    }

    public Decision beginResume(Long applicationId, Long taskId) {
        var task = ownedTask(applicationId, taskId);
        ensureResumable(task);
        return transition(
                task, HumanReviewTask.InterventionState.RESUMING, "AUTOMATION_RESUMING", null);
    }

    public Decision challengeRemains(Long applicationId, Long taskId) {
        return transition(
                applicationId,
                taskId,
                HumanReviewTask.InterventionState.USER_IN_CONTROL,
                "CHALLENGE_STILL_PRESENT",
                null);
    }

    public Decision complete(Long applicationId, Long taskId) {
        var task = ownedTask(applicationId, taskId);
        if (task.getInterventionState() != HumanReviewTask.InterventionState.RESUMING) {
            throw invalid();
        }
        task.interventionState(HumanReviewTask.InterventionState.COMPLETED, null);
        task.resolve();
        event(
                task,
                "INTERVENTION_COMPLETED",
                HumanReviewTask.InterventionState.RESUMING,
                HumanReviewTask.InterventionState.COMPLETED,
                "POST_HUMAN_VERIFICATION_SUCCEEDED",
                null);
        return decision(task);
    }

    public Decision completeAfterProviderVerification(Long applicationId, Long taskId) {
        var task = ownedTask(applicationId, taskId);
        if (task.getInterventionState() == HumanReviewTask.InterventionState.COMPLETED
                && task.getState() == HumanReviewTask.State.RESOLVED) {
            return decision(task);
        }
        if (task.getInterventionState() == HumanReviewTask.InterventionState.HAND_BACK_REQUESTED) {
            return completeVerifiedHandBack(
                    applicationId, taskId, "provider-boundary-verification");
        }
        if (task.getInterventionState() == HumanReviewTask.InterventionState.RESUMING) {
            return complete(applicationId, taskId);
        }
        throw invalid();
    }

    Decision completeVerifiedHandBack(Long applicationId, Long taskId, String reviewedBy) {
        var task = ownedTask(applicationId, taskId);
        if (task.getInterventionState() == HumanReviewTask.InterventionState.COMPLETED
                && task.getState() == HumanReviewTask.State.RESOLVED) {
            return decision(task);
        }
        if (task.getInterventionState() != HumanReviewTask.InterventionState.HAND_BACK_REQUESTED) {
            throw invalid();
        }
        task.interventionState(HumanReviewTask.InterventionState.RESUMING, null);
        event(
                task,
                "AUTOMATION_RESUMING",
                HumanReviewTask.InterventionState.HAND_BACK_REQUESTED,
                HumanReviewTask.InterventionState.RESUMING,
                "POST_HUMAN_VERIFICATION_SUCCEEDED",
                "{\"reviewedBy\":\"" + safeMetadata(reviewedBy) + "\"}");
        task.interventionState(HumanReviewTask.InterventionState.COMPLETED, null);
        task.resolve();
        event(
                task,
                "INTERVENTION_COMPLETED",
                HumanReviewTask.InterventionState.RESUMING,
                HumanReviewTask.InterventionState.COMPLETED,
                "POST_HUMAN_VERIFICATION_SUCCEEDED",
                "{\"reviewedBy\":\"" + safeMetadata(reviewedBy) + "\"}");
        return decision(task);
    }

    public Decision lifecycleLost(Long applicationId, Long taskId, String classification) {
        var task = ownedTask(applicationId, taskId);
        if (task.getState() == HumanReviewTask.State.RESOLVED) {
            throw invalid();
        }
        var lifecycle = requireLifecycle(task);
        if (lifecycle.getEndedAt() == null && workers.hasLiveWorker(applicationId)) {
            throw new BusinessValidationException("Owning lifecycle is still resumable");
        }
        var previous = task.getInterventionState();
        task.interventionState(
                HumanReviewTask.InterventionState.RECOVERY_REQUIRED, LOST_BEFORE_VERIFICATION);
        task.terminalFailureClassification(
                classification == null ? "HISTORICAL_FAILURE_DETAIL_UNAVAILABLE" : classification);
        jdbc.update(
                "update human_provider_input_boundaries set state='RECOVERY_REQUIRED',updated_at=now() where human_review_task_id=? and state<>'COMPLETED'",
                taskId);
        event(
                task,
                "RECOVERY_REQUIRED",
                previous,
                HumanReviewTask.InterventionState.RECOVERY_REQUIRED,
                LOST_BEFORE_VERIFICATION,
                null);
        return decision(task);
    }

    @Transactional(readOnly = true)
    public Decision decision(Long applicationId, Long taskId) {
        return decision(ownedTask(applicationId, taskId));
    }

    public ReconciliationResult reconcile(ReconciliationRequest r) {
        if (r == null
                || Stream.of(
                                r.taskId(),
                                r.lifecycleId(),
                                r.applicationId(),
                                r.preparationSessionId(),
                                r.uploadResultId(),
                                r.providerVerificationId())
                        .anyMatch(Objects::isNull)) {
            throw new BusinessValidationException(
                    "Complete historical reconciliation identity is required");
        }
        var task = ownedTask(r.applicationId(), r.taskId());
        var lifecycle =
                ownedLifecycle(r.applicationId(), r.preparationSessionId(), r.lifecycleId());
        if (task.getPreparationSessionId() == null
                || !task.getPreparationSessionId().equals(r.preparationSessionId())
                || task.getCategory() != Category.COMPLETE_HUMAN_CHALLENGE) {
            throw new BusinessValidationException("Historical human task lineage does not match");
        }
        if (lifecycle.getEndedAt() == null
                || lifecycle.getState() != SupervisedBrowserSession.State.FAILED) {
            throw new BusinessValidationException(
                    "Historical owning lifecycle is not failed and ended");
        }
        Integer valid =
                jdbc.queryForObject(
                        "select count(*) from material_upload_results r join material_upload_provider_verifications v on v.upload_result_id=r.id where r.id=? and v.id=? and r.application_id=? and r.session_id=? and r.supervised_browser_session_id=? and v.outcome='PROVIDER_ACCEPTED'",
                        Integer.class,
                        r.uploadResultId(),
                        r.providerVerificationId(),
                        r.applicationId(),
                        r.preparationSessionId(),
                        r.lifecycleId());
        if (valid == null || valid != 1) {
            throw new BusinessValidationException(
                    "Historical material verification lineage does not match");
        }
        if (task.getSupervisedBrowserSession() != null) {
            if (!task.getSupervisedBrowserSession().getId().equals(r.lifecycleId())) {
                throw new BusinessValidationException(
                        "Human task already belongs to another lifecycle");
            }
            return new ReconciliationResult(decision(task), false);
        }
        task.establishIntervention(lifecycle, "HUMAN_CHALLENGE:CAPTCHA");
        task.terminalFailureClassification("HISTORICAL_FAILURE_DETAIL_UNAVAILABLE");
        event(
                task,
                "HISTORICAL_OWNERSHIP_RECONCILED",
                null,
                HumanReviewTask.InterventionState.PENDING_USER,
                "REVIEWED_LINEAGE",
                null);
        var before = task.getInterventionState();
        task.interventionState(
                HumanReviewTask.InterventionState.RECOVERY_REQUIRED, LOST_BEFORE_VERIFICATION);
        event(
                task,
                "RECOVERY_REQUIRED",
                before,
                HumanReviewTask.InterventionState.RECOVERY_REQUIRED,
                LOST_BEFORE_VERIFICATION,
                "{\"postHumanVerification\":\"UNAVAILABLE\"}");
        return new ReconciliationResult(decision(task), true);
    }

    private Decision transition(
            Long app, Long id, HumanReviewTask.InterventionState to, String event, String reason) {
        return transition(ownedTask(app, id), to, event, reason);
    }

    private Decision transition(
            HumanReviewTask task,
            HumanReviewTask.InterventionState to,
            String type,
            String reason) {
        var from = task.getInterventionState();
        if (!allowed(from, to)) {
            throw invalid();
        }
        task.interventionState(to, reason);
        event(task, type, from, to, reason, null);
        return decision(task);
    }

    private boolean allowed(
            HumanReviewTask.InterventionState from, HumanReviewTask.InterventionState to) {
        return from == HumanReviewTask.InterventionState.PENDING_USER
                        && to == HumanReviewTask.InterventionState.USER_IN_CONTROL
                || from == HumanReviewTask.InterventionState.USER_IN_CONTROL
                        && to == HumanReviewTask.InterventionState.HAND_BACK_REQUESTED
                || from == HumanReviewTask.InterventionState.HAND_BACK_REQUESTED
                        && to == HumanReviewTask.InterventionState.RESUMING
                || from == HumanReviewTask.InterventionState.RESUMING
                        && (to == HumanReviewTask.InterventionState.USER_IN_CONTROL
                                || to == HumanReviewTask.InterventionState.COMPLETED);
    }

    private void ensureResumable(HumanReviewTask task) {
        var d = decision(task);
        if (!d.sameBrowserResumeAvailable()) {
            throw new BusinessValidationException(
                    "Same-browser continuation is unavailable; explicit recovery is required");
        }
    }

    private Decision decision(HumanReviewTask task) {
        var lifecycle = task.getSupervisedBrowserSession();
        boolean active = lifecycle != null && lifecycle.getEndedAt() == null;
        boolean worker =
                active
                        && (workers.hasLiveWorker(task.getApplicationId())
                                || durablyLiveRecoveryWorker(lifecycle));
        boolean resume =
                worker
                        && Set.of(
                                        SupervisedBrowserSession.State.ACTIVE,
                                        SupervisedBrowserSession.State.WAITING_FOR_HUMAN,
                                        SupervisedBrowserSession.State.REVALIDATING)
                                .contains(lifecycle.getState());
        boolean recovery =
                task.getInterventionState() == HumanReviewTask.InterventionState.RECOVERY_REQUIRED
                        || lifecycle != null && !active;
        boolean accepted =
                lifecycle != null
                        && Boolean.TRUE.equals(
                                jdbc.queryForObject(
                                        "select exists(select 1 from material_upload_results r join material_upload_provider_verifications v on v.upload_result_id=r.id where r.supervised_browser_session_id=? and v.outcome='PROVIDER_ACCEPTED')",
                                        Boolean.class,
                                        lifecycle.getId()));
        boolean submission =
                Boolean.TRUE.equals(
                        jdbc.queryForObject(
                                "select exists(select 1 from submission_authorizations where application_id=? and submission_authorized=true and consumed_at is null and revoked_at is null and expires_at>now())",
                                Boolean.class,
                                task.getApplicationId()));
        boolean untouched =
                task.getInterventionState() == HumanReviewTask.InterventionState.PENDING_USER
                        && lifecycle != null
                        && resume;
        boolean preparing =
                Boolean.TRUE.equals(
                        jdbc.queryForObject(
                                "select exists(select 1 from human_intervention_recovery_operations o join human_intervention_recovery_dispatch_attempts d on d.recovery_operation_id=o.id where o.source_human_review_task_id=? and o.state in ('STARTING','IN_PROGRESS') and d.state in ('CREATED','CLAIMED','WORKER_ACKNOWLEDGED','PROVIDER_INTERACTION_STARTED'))",
                                Boolean.class,
                                task.getId()));
        return new Decision(
                task.getId(),
                task.getInterventionState() == null ? null : task.getInterventionState().name(),
                lifecycle == null ? null : lifecycle.getId(),
                lifecycle == null ? null : lifecycle.getOpaqueId(),
                lifecycle == null ? null : lifecycle.getState().name(),
                active,
                worker,
                resume,
                recovery,
                task.getRecoveryReasonCode(),
                task.getInterventionState() == HumanReviewTask.InterventionState.COMPLETED
                        ? "YES"
                        : "UNKNOWN",
                accepted,
                recovery && accepted,
                recovery && accepted,
                submission,
                untouched,
                resume,
                recovery,
                preparing);
    }

    private boolean durablyLiveRecoveryWorker(SupervisedBrowserSession lifecycle) {
        return lifecycle.getHumanInterventionRecoveryDispatchAttemptId() != null
                && Boolean.TRUE.equals(
                        jdbc.queryForObject(
                                "select exists(select 1 from human_intervention_recovery_dispatch_attempts d where d.id=? and d.supervised_browser_session_id=? and d.state='WAITING_FOR_HUMAN' and d.worker_acknowledged_at is not null) and exists(select 1 from supervised_browser_sessions b where b.id=? and b.ended_at is null and b.last_seen_at>now()-interval '10 seconds')",
                                Boolean.class,
                                lifecycle.getHumanInterventionRecoveryDispatchAttemptId(),
                                lifecycle.getId(),
                                lifecycle.getId()));
    }

    private HumanReviewTask ownedTask(Long app, Long id) {
        var task =
                tasks.findById(id)
                        .orElseThrow(
                                () ->
                                        new BusinessValidationException(
                                                "Human review task not found"));
        if (!task.getApplicationId().equals(app)) {
            throw new BusinessValidationException(
                    "Human review task belongs to another application");
        }
        return task;
    }

    private SupervisedBrowserSession ownedLifecycle(Long app, Long prep, Long id) {
        var lifecycle =
                lifecycles
                        .findById(id)
                        .orElseThrow(
                                () ->
                                        new BusinessValidationException(
                                                "Supervised browser lifecycle not found"));
        if (!lifecycle.getApplicationId().equals(app)
                || !lifecycle.getPreparationSessionId().equals(prep)) {
            throw new BusinessValidationException(
                    "Supervised browser lifecycle lineage does not match");
        }
        return lifecycle;
    }

    private SupervisedBrowserSession requireLifecycle(HumanReviewTask task) {
        if (task.getSupervisedBrowserSession() == null) {
            throw new BusinessValidationException("Human intervention has no owning lifecycle");
        }
        return task.getSupervisedBrowserSession();
    }

    private void event(
            HumanReviewTask task,
            String type,
            HumanReviewTask.InterventionState from,
            HumanReviewTask.InterventionState to,
            String reason,
            String metadata) {
        events.save(
                new HumanInterventionEvent(
                        task.getId(),
                        task.getSupervisedBrowserSession() == null
                                ? null
                                : task.getSupervisedBrowserSession().getId(),
                        type,
                        from,
                        to,
                        reason,
                        metadata));
    }

    private static String boundary(String value) {
        if (value == null || value.isBlank() || value.length() > 96) {
            throw new BusinessValidationException("Human boundary identity is required");
        }
        return value;
    }

    private static String safeMetadata(String value) {
        return value == null ? "unknown" : value.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static BusinessValidationException invalid() {
        return new BusinessValidationException("Invalid human-intervention transition");
    }
}

package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.applications.*;
import com.chengukargbo.careeros.applications.lock.*;
import com.chengukargbo.careeros.automation.*;
import com.chengukargbo.careeros.automation.AutomationEnums.*;
import com.chengukargbo.careeros.humanreview.*;
import com.chengukargbo.careeros.preparation.PreparationApprovalDtos.*;
import com.chengukargbo.careeros.preparation.PreparationWorkflowDtos.*;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/** Read-only decision separating immutable preparation evidence from authority for later continuation work. */
@Service
@Transactional(readOnly = true)
public class HistoricalPreparationContinuationService {
    public enum Operation {
        MATERIAL
    }

    public enum AnchorMode {
        ACTIVE_EXECUTION,
        HISTORICAL_PREPARATION
    }

    public record Response(
            boolean eligible,
            String reasonCode,
            String reason,
            AnchorMode anchorMode,
            Long attemptId,
            Long applicationId,
            Long sessionId,
            Long snapshotId,
            Long preparationApprovalId,
            Long approvedFieldPlanId,
            String planHash) {}

    private final ApplicationRepository applications;
    private final ApplicationPreparationSessionRepository sessions;
    private final FormObservationSnapshotRepository snapshots;
    private final PreparationApprovalService approvalState;
    private final PreparationExecutionAuthorizationRepository authorizations;
    private final PreparationExecutionAttemptRepository attempts;
    private final PreparationExecutionAttemptEventRepository events;
    private final ApprovedFieldPlanRepository plans;
    private final ApprovedFieldPlanItemRepository items;
    private final FieldPreparationResultRepository results;
    private final ApplicationPreparationWorkflowService workflow;
    private final ApplicationLockGuard locks;
    private final ApplicationAutomationService automation;
    private final SubmissionAttemptResultRepository submissions;
    private final MaterialVerificationRecoveryAssessmentRepository recoveryAssessments;
    private final MaterialUploadResultRepository uploadResults;
    private final MaterialUploadProviderVerificationRepository uploadVerifications;
    private final SupervisedBrowserSessionRepository browserSessions;

    HistoricalPreparationContinuationService(
            ApplicationRepository applications,
            ApplicationPreparationSessionRepository sessions,
            FormObservationSnapshotRepository snapshots,
            PreparationApprovalService approvalState,
            PreparationExecutionAuthorizationRepository authorizations,
            PreparationExecutionAttemptRepository attempts,
            PreparationExecutionAttemptEventRepository events,
            ApprovedFieldPlanRepository plans,
            ApprovedFieldPlanItemRepository items,
            FieldPreparationResultRepository results,
            ApplicationPreparationWorkflowService workflow,
            ApplicationLockGuard locks,
            ApplicationAutomationService automation,
            SubmissionAttemptResultRepository submissions,
            MaterialVerificationRecoveryAssessmentRepository recoveryAssessments,
            MaterialUploadResultRepository uploadResults,
            MaterialUploadProviderVerificationRepository uploadVerifications,
            SupervisedBrowserSessionRepository browserSessions) {
        this.applications = applications;
        this.sessions = sessions;
        this.snapshots = snapshots;
        this.approvalState = approvalState;
        this.authorizations = authorizations;
        this.attempts = attempts;
        this.events = events;
        this.plans = plans;
        this.items = items;
        this.results = results;
        this.workflow = workflow;
        this.locks = locks;
        this.automation = automation;
        this.submissions = submissions;
        this.recoveryAssessments = recoveryAssessments;
        this.uploadResults = uploadResults;
        this.uploadVerifications = uploadVerifications;
        this.browserSessions = browserSessions;
    }

    public Response evaluate(Long applicationId, Long authorizationId, Operation operation) {
        var authorization = authorizations.findById(authorizationId).orElse(null);
        if (authorization == null) {
            return no("AUTHORIZATION_MISSING", "Historical execution authorization is unavailable");
        }
        var attempt = attempts.findByExecutionAuthorizationId(authorizationId).orElse(null);
        if (attempt == null) {
            return no("ATTEMPT_MISSING", "Historical preparation attempt is unavailable");
        }
        var application = applications.findById(applicationId).orElse(null);
        if (application == null
                || !attempt.getApplicationId().equals(applicationId)
                || !authorization.getApplicationId().equals(applicationId)) {
            return no("APPLICATION_MISMATCH", "Application identity does not match");
        }
        if (application.getStatus() != ApplicationStatus.SAVED
                || application.getApplicationDate() != null
                || locks.state(applicationId) != ApplicationLockState.NOT_SUBMITTED
                || automation.get(applicationId).state() != State.APPROVED_FOR_PREP
                || automation.get(applicationId).submissionMode() != SubmissionMode.PREPARE_ONLY
                || submissions.existsByApplicationIdAndStatus(
                        applicationId, SubmissionAttemptResult.Status.SUBMISSION_VERIFIED)) {
            return no(
                    "APPLICATION_NOT_CONTINUABLE",
                    "Application lifecycle does not permit continuation");
        }
        var session =
                sessions.findFirstByApplicationIdOrderByCreatedAtDescIdDesc(applicationId)
                        .orElse(null);
        if (session == null
                || !session.getId().equals(attempt.getSessionId())
                || session.getState() != PreparationEnums.SessionState.READY_FOR_REVIEW) {
            return no(
                    "SESSION_MISMATCH", "Current preparation session does not permit continuation");
        }
        var approval = approvalState.status(applicationId);
        if (approval.status() != Status.EXECUTED
                || approval.integrity() != Integrity.MATCHING
                || approval.executable()
                || !Objects.equals(approval.approvalId(), attempt.getPreparationApprovalId())
                || !Objects.equals(approval.sessionId(), attempt.getSessionId())
                || !Objects.equals(approval.snapshotId(), attempt.getSnapshotId())
                || !Objects.equals(approval.approvedPlanHash(), attempt.getPlanHash())) {
            return no(
                    "APPROVAL_MISMATCH",
                    "Current approval lineage does not match historical preparation");
        }
        var snapshot =
                snapshots
                        .findFirstByFormTargetApplicationIdOrderBySequenceNumberDesc(applicationId)
                        .orElse(null);
        if (snapshot == null
                || !snapshot.getId().equals(attempt.getSnapshotId())
                || !Objects.equals(
                        snapshot.getSnapshotFingerprint(), approval.snapshotFingerprint())) {
            return no(
                    "SNAPSHOT_MISMATCH",
                    "Current snapshot lineage does not match historical preparation");
        }
        var plan = plans.findBySessionId(session.getId()).orElse(null);
        if (plan == null || !plan.getId().equals(attempt.getFieldPlanId())) {
            return no("PLAN_MISMATCH", "Approved field plan does not match historical preparation");
        }
        var latestAuthorization =
                authorizations
                        .findFirstBySessionIdAndResultOrderByOccurredAtDescIdDesc(
                                session.getId(),
                                PreparationExecutionAuthorization.Result.AUTHORIZED)
                        .orElse(null);
        var orderedAttempts = attempts.findBySessionIdOrderByStartedAtDescIdDesc(session.getId());
        if (latestAuthorization == null
                || !latestAuthorization.getId().equals(authorizationId)
                || orderedAttempts.isEmpty()
                || !orderedAttempts.getFirst().getId().equals(attempt.getId())) {
            return no("EVIDENCE_SUPERSEDED", "Newer preparation evidence supersedes this attempt");
        }
        var fieldItems = items.findByPlanIdOrderByDisplayOrderAscIdAsc(plan.getId());
        var fieldResults =
                results.findByPlanItemPlanIdOrderByPlanItemDisplayOrderAscIdAsc(plan.getId());
        if (fieldItems.isEmpty()
                || fieldResults.size() != fieldItems.size()
                || fieldResults.stream()
                        .anyMatch(r -> r.getOutcome() != FieldPreparationResult.Outcome.PREPARED)) {
            return no("FIELDS_INCOMPLETE", "Every approved field must have PREPARED evidence");
        }
        var run = workflow.get(applicationId);
        if (operation != Operation.MATERIAL
                || !permitsMaterialContinuation(
                        run, applicationId, session.getId(), snapshot.getId())) {
            return no(
                    "WORKFLOW_MISMATCH", "Current workflow does not permit material continuation");
        }
        var history = events.findByAttemptIdOrderByOccurredAtAscIdAsc(attempt.getId());
        var terminal =
                history.stream()
                        .filter(
                                e ->
                                        Set.of(
                                                        PreparationExecutionAttemptEvent.Type
                                                                .COMPLETED,
                                                        PreparationExecutionAttemptEvent.Type
                                                                .FAILED_LOCAL,
                                                        PreparationExecutionAttemptEvent.Type
                                                                .FAILED_AFTER_CONTACT,
                                                        PreparationExecutionAttemptEvent.Type
                                                                .FAILED_AFTER_MUTATION,
                                                        PreparationExecutionAttemptEvent.Type
                                                                .FAILED_BEFORE_PROVIDER,
                                                        PreparationExecutionAttemptEvent.Type
                                                                .FAILED_AFTER_PROVIDER)
                                                .contains(e.getEventType()))
                        .findFirst()
                        .orElse(null);
        if (terminal == null) {
            return yes(AnchorMode.ACTIVE_EXECUTION, attempt, applicationId);
        }
        boolean usable =
                terminal.getEventType()
                                == PreparationExecutionAttemptEvent.Type.FAILED_AFTER_MUTATION
                        && "SUPERVISED_CONTINUATION_FAILED"
                                .equals(terminal.getSafeFailureClassification())
                        && has(
                                history,
                                PreparationExecutionAttemptEvent.Type.PROVIDER_CONTACT_STARTED)
                        && has(
                                history,
                                PreparationExecutionAttemptEvent.Type.PROVIDER_MUTATION_STARTED)
                        && has(
                                history,
                                PreparationExecutionAttemptEvent.Type.FIELD_PREPARATION_COMPLETED)
                        && !has(
                                history,
                                PreparationExecutionAttemptEvent.Type.MATERIAL_INTERACTION_STARTED);
        return usable
                ? yes(AnchorMode.HISTORICAL_PREPARATION, attempt, applicationId)
                : no(
                        "HISTORICAL_EVIDENCE_INELIGIBLE",
                        "Terminal attempt does not contain eligible completed preparation evidence");
    }

    boolean permitsFreshRestorationSuccessor(
            Long applicationId, Long sessionId, Long snapshotId, Long approvalId, Long planId) {
        var authorization =
                authorizations
                        .findFirstBySessionIdAndResultOrderByOccurredAtDescIdDesc(
                                sessionId, PreparationExecutionAuthorization.Result.AUTHORIZED)
                        .orElse(null);
        if (authorization == null) {
            return false;
        }
        var decision = evaluate(applicationId, authorization.getId(), Operation.MATERIAL);
        return decision.eligible()
                && decision.anchorMode() == AnchorMode.HISTORICAL_PREPARATION
                && Objects.equals(decision.sessionId(), sessionId)
                && Objects.equals(decision.snapshotId(), snapshotId)
                && Objects.equals(decision.preparationApprovalId(), approvalId)
                && Objects.equals(decision.approvedFieldPlanId(), planId)
                && permitsRecoveryMaterialContinuation(
                        workflow.get(applicationId), applicationId, sessionId, snapshotId);
    }

    private static boolean has(
            List<PreparationExecutionAttemptEvent> values,
            PreparationExecutionAttemptEvent.Type type) {
        return values.stream().anyMatch(e -> e.getEventType() == type);
    }

    private boolean permitsMaterialContinuation(
            RunView run, Long applicationId, Long sessionId, Long snapshotId) {
        if (run.nextAction() != NextAction.MATERIAL_UPLOAD_AUTHORIZATION_REQUIRED) {
            return false;
        }
        if (run.state() == WorkflowState.WAITING_FOR_MATERIAL) {
            return true;
        }
        return permitsRecoveryMaterialContinuation(run, applicationId, sessionId, snapshotId);
    }

    private boolean permitsRecoveryMaterialContinuation(
            RunView run, Long applicationId, Long sessionId, Long snapshotId) {
        if (run.state() != WorkflowState.WAITING_FOR_PROVIDER_VERIFICATION
                || run.advanced() == null
                || run.advanced().recovery() == null) {
            return false;
        }
        var recoveryView = run.advanced().recovery();
        if (!MaterialVerificationRecoveryAssessment.Durability.EPHEMERAL_BROWSER
                        .name()
                        .equals(recoveryView.evidenceDurability())
                || !MaterialVerificationRecoveryAssessment.Disposition.FRESH_AUTHORITY_REQUIRED
                        .name()
                        .equals(recoveryView.recoveryDisposition())) {
            return false;
        }
        var assessment = recoveryAssessments.findById(recoveryView.assessmentId()).orElse(null);
        if (assessment == null
                || assessment.getDurability()
                        != MaterialVerificationRecoveryAssessment.Durability.EPHEMERAL_BROWSER
                || assessment.getDisposition()
                        != MaterialVerificationRecoveryAssessment.Disposition
                                .FRESH_AUTHORITY_REQUIRED
                || !Objects.equals(assessment.getApplicationId(), applicationId)
                || !Objects.equals(assessment.getSessionId(), sessionId)) {
            return false;
        }
        var result = uploadResults.findById(assessment.getResultId()).orElse(null);
        var verification =
                uploadVerifications.findById(assessment.getVerificationId()).orElse(null);
        var browser = browserSessions.findById(assessment.getBrowserSessionId()).orElse(null);
        if (result == null
                || verification == null
                || browser == null
                || !Objects.equals(result.getApplicationId(), applicationId)
                || !Objects.equals(result.getSessionId(), sessionId)
                || !Objects.equals(result.getSnapshotId(), snapshotId)
                || !Objects.equals(verification.getApplicationId(), applicationId)
                || !Objects.equals(verification.getSessionId(), sessionId)
                || !Objects.equals(verification.getSnapshotId(), snapshotId)
                || !Objects.equals(verification.getResultId(), result.getId())
                || verification.getOutcome()
                        != MaterialUploadProviderVerification.Outcome.PROVIDER_STATE_INDETERMINATE
                || !Objects.equals(browser.getApplicationId(), applicationId)
                || !Objects.equals(browser.getPreparationSessionId(), sessionId)
                || browser.getEndedAt() == null) {
            return false;
        }
        var prior = result.getAuthorization();
        if (prior == null
                || prior.getConsumedAt() == null
                || !Objects.equals(prior.getApplicationId(), applicationId)
                || !Objects.equals(prior.getSessionId(), sessionId)
                || !Objects.equals(prior.getSnapshotId(), snapshotId)) {
            return false;
        }
        return uploadResults.findByApplicationIdOrderByOccurredAtDescIdDesc(applicationId).stream()
                .filter(
                        value ->
                                Objects.equals(value.getSessionId(), sessionId)
                                        && Objects.equals(value.getSnapshotId(), snapshotId)
                                        && Objects.equals(
                                                value.getMaterialId(), result.getMaterialId())
                                        && Objects.equals(
                                                value.getExternalId(), result.getExternalId()))
                .findFirst()
                .map(value -> Objects.equals(value.getId(), result.getId()))
                .orElse(false);
    }

    private Response yes(AnchorMode mode, PreparationExecutionAttempt a, Long app) {
        return new Response(
                true,
                null,
                null,
                mode,
                a.getId(),
                app,
                a.getSessionId(),
                a.getSnapshotId(),
                a.getPreparationApprovalId(),
                a.getFieldPlanId(),
                a.getPlanHash());
    }

    private Response no(String code, String reason) {
        return new Response(false, code, reason, null, null, null, null, null, null, null, null);
    }
}

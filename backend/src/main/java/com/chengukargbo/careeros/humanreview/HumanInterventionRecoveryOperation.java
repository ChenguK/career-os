package com.chengukargbo.careeros.humanreview;

import jakarta.persistence.*;

import java.time.OffsetDateTime;

@Entity
@Table(name = "human_intervention_recovery_operations")
public class HumanInterventionRecoveryOperation {
    public static final String ACCEPTED_ATTACHMENT_BROWSER_LOSS =
            "ATTACHMENT_VERIFIED_BROWSER_LOST_BEFORE_HUMAN_COMPLETION";
    public static final String COMPLETED_REVIEW_RECONSTRUCTION = "COMPLETED_REVIEW_RECONSTRUCTION";

    public enum State {
        AUTHORIZATION_REQUIRED,
        AUTHORIZED,
        STARTING,
        IN_PROGRESS,
        WAITING_FOR_HUMAN,
        COMPLETED,
        FAILED,
        CANCELLED
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "application_id", nullable = false)
    private Long applicationId;

    @Column(name = "preparation_session_id", nullable = false)
    private Long preparationSessionId;

    @Column(name = "source_human_review_task_id", nullable = false)
    private Long sourceHumanReviewTaskId;

    @Column(name = "historical_supervised_browser_session_id", nullable = false)
    private Long historicalSupervisedBrowserSessionId;

    @Column(name = "recovery_assessment_id")
    private Long recoveryAssessmentId;

    @Column(name = "snapshot_id", nullable = false)
    private Long snapshotId;

    @Column(name = "snapshot_fingerprint", nullable = false, length = 64)
    private String snapshotFingerprint;

    @Column(name = "preparation_approval_id", nullable = false)
    private Long preparationApprovalId;

    @Column(name = "approval_version", nullable = false)
    private int approvalVersion;

    @Column(name = "approved_field_plan_id", nullable = false)
    private Long approvedFieldPlanId;

    @Column(name = "approved_plan_hash", nullable = false, length = 64)
    private String approvedPlanHash;

    @Column(name = "idempotency_key", nullable = false, length = 64, unique = true)
    private String idempotencyKey;

    @Column(name = "recovery_scope_hash", nullable = false, length = 64)
    private String recoveryScopeHash;

    @Column(name = "recovery_classification", length = 96)
    private String recoveryClassification;

    @Column(name = "predecessor_recovery_operation_id")
    private Long predecessorRecoveryOperationId;

    @Column(name = "predecessor_dispatch_attempt_id")
    private Long predecessorDispatchAttemptId;

    @Column(name = "accepted_material_id")
    private Long acceptedMaterialId;

    @Column(name = "accepted_material_authorization_id")
    private Long acceptedMaterialAuthorizationId;

    @Column(name = "accepted_upload_result_id")
    private Long acceptedUploadResultId;

    @Column(name = "accepted_provider_verification_id")
    private Long acceptedProviderVerificationId;

    @Column(name = "restore_approved_text", nullable = false)
    private boolean restoreApprovedText;

    @Column(name = "reconstruct_approved_material", nullable = false)
    private boolean reconstructApprovedMaterial;

    @Column(name = "create_supervised_lifecycle", nullable = false)
    private boolean createSupervisedLifecycle;

    @Column(name = "return_to_human_boundary", nullable = false)
    private boolean returnToHumanBoundary;

    @Column(name = "submission_authorized", nullable = false)
    private boolean submissionAuthorized;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private State state;

    @Column(name = "requested_at", nullable = false)
    private OffsetDateTime requestedAt;

    @Column(name = "authorized_at")
    private OffsetDateTime authorizedAt;

    @Column(name = "authorized_by", length = 200)
    private String authorizedBy;

    @Column(name = "authorization_expires_at")
    private OffsetDateTime authorizationExpiresAt;

    @Column(name = "started_at")
    private OffsetDateTime startedAt;

    @Column(name = "completed_at")
    private OffsetDateTime completedAt;

    @Column(name = "failed_at")
    private OffsetDateTime failedAt;

    @Column(name = "failure_classification", length = 100)
    private String failureClassification;

    @Column(name = "resulting_supervised_browser_session_id")
    private Long resultingSupervisedBrowserSessionId;

    @Column(name = "resulting_human_review_task_id")
    private Long resultingHumanReviewTaskId;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    protected HumanInterventionRecoveryOperation() {}

    HumanInterventionRecoveryOperation(
            Lineage l, String idempotencyKey, String scopeHash, OffsetDateTime now) {
        applicationId = l.applicationId();
        preparationSessionId = l.sessionId();
        sourceHumanReviewTaskId = l.taskId();
        historicalSupervisedBrowserSessionId = l.lifecycleId();
        recoveryAssessmentId = l.recoveryAssessmentId();
        snapshotId = l.snapshotId();
        snapshotFingerprint = l.snapshotFingerprint();
        preparationApprovalId = l.approvalId();
        approvalVersion = l.approvalVersion();
        approvedFieldPlanId = l.planId();
        approvedPlanHash = l.planHash();
        this.idempotencyKey = idempotencyKey;
        recoveryScopeHash = scopeHash;
        restoreApprovedText =
                reconstructApprovedMaterial =
                        createSupervisedLifecycle = returnToHumanBoundary = true;
        submissionAuthorized = false;
        state = State.AUTHORIZATION_REQUIRED;
        requestedAt = createdAt = updatedAt = now;
    }

    HumanInterventionRecoveryOperation(
            Lineage l,
            AcceptedAttachmentEvidence e,
            String idempotencyKey,
            String scopeHash,
            OffsetDateTime now) {
        this(l, idempotencyKey, scopeHash, now);
        recoveryClassification = ACCEPTED_ATTACHMENT_BROWSER_LOSS;
        predecessorRecoveryOperationId = e.predecessorOperationId();
        predecessorDispatchAttemptId = e.predecessorDispatchId();
        acceptedMaterialId = e.materialId();
        acceptedMaterialAuthorizationId = e.materialAuthorizationId();
        acceptedUploadResultId = e.uploadResultId();
        acceptedProviderVerificationId = e.providerVerificationId();
    }

    HumanInterventionRecoveryOperation(
            Lineage l,
            String classification,
            String idempotencyKey,
            String scopeHash,
            OffsetDateTime now) {
        this(l, idempotencyKey, scopeHash, now);
        recoveryClassification = classification;
    }

    public record Lineage(
            Long applicationId,
            Long sessionId,
            Long taskId,
            Long lifecycleId,
            Long recoveryAssessmentId,
            Long snapshotId,
            String snapshotFingerprint,
            Long approvalId,
            int approvalVersion,
            Long planId,
            String planHash) {}

    public record AcceptedAttachmentEvidence(
            Long predecessorOperationId,
            Long predecessorDispatchId,
            Long materialId,
            Long materialAuthorizationId,
            Long uploadResultId,
            Long providerVerificationId) {}

    void authorize(String actor, OffsetDateTime now, OffsetDateTime expires) {
        if (state != State.AUTHORIZATION_REQUIRED && state != State.AUTHORIZED) {
            throw invalid();
        }
        if (actor == null || actor.isBlank()) {
            throw new IllegalArgumentException("Authorizing identity is required");
        }
        state = State.AUTHORIZED;
        authorizedAt = updatedAt = now;
        authorizedBy = actor;
        authorizationExpiresAt = expires;
    }

    void begin(OffsetDateTime now) {
        if (state != State.AUTHORIZED
                || authorizationExpiresAt == null
                || !authorizationExpiresAt.isAfter(now)) {
            throw new IllegalStateException("Recovery authorization is unavailable or expired");
        }
        state = State.STARTING;
        startedAt = updatedAt = now;
    }

    void inProgress() {
        if (state == State.IN_PROGRESS) {
            return;
        }
        transition(State.STARTING, State.IN_PROGRESS);
    }

    void returnToStartingAfterAbandonedDispatch() {
        if (state != State.IN_PROGRESS
                || resultingSupervisedBrowserSessionId != null
                || resultingHumanReviewTaskId != null) {
            throw invalid();
        }
        state = State.STARTING;
        updatedAt = OffsetDateTime.now();
    }

    void waitingForHuman(Long lifecycleId, Long taskId) {
        if (state != State.IN_PROGRESS) {
            throw invalid();
        }
        bindLifecycle(lifecycleId);
        bindReplacementTask(taskId);
        state = State.WAITING_FOR_HUMAN;
        updatedAt = OffsetDateTime.now();
    }

    void resume() {
        transition(State.WAITING_FOR_HUMAN, State.IN_PROGRESS);
    }

    void complete() {
        if (state != State.IN_PROGRESS) {
            throw invalid();
        }
        state = State.COMPLETED;
        completedAt = updatedAt = OffsetDateTime.now();
    }

    void completeAfterHumanWait() {
        if (state == State.COMPLETED) {
            return;
        }
        if (state != State.WAITING_FOR_HUMAN) {
            throw invalid();
        }
        state = State.COMPLETED;
        completedAt = updatedAt = OffsetDateTime.now();
    }

    void fail(String classification) {
        if (terminal()) {
            throw invalid();
        }
        state = State.FAILED;
        failureClassification = classification;
        failedAt = updatedAt = OffsetDateTime.now();
    }

    void cancel(String classification) {
        if (terminal()) {
            throw invalid();
        }
        state = State.CANCELLED;
        failureClassification = classification;
        completedAt = updatedAt = OffsetDateTime.now();
    }

    void expireUnusedBeforeDispatch() {
        if (state != State.STARTING
                || resultingSupervisedBrowserSessionId != null
                || resultingHumanReviewTaskId != null) {
            throw invalid();
        }
        state = State.CANCELLED;
        failureClassification = "AUTHORIZATION_EXPIRED_UNUSED_BEFORE_DISPATCH";
        completedAt = updatedAt = OffsetDateTime.now();
    }

    void bindLifecycle(Long value) {
        if (resultingSupervisedBrowserSessionId != null
                && !resultingSupervisedBrowserSessionId.equals(value)) {
            throw new IllegalStateException("Recovery lifecycle ownership is immutable");
        }
        resultingSupervisedBrowserSessionId = value;
    }

    void bindReplacementTask(Long value) {
        if (resultingHumanReviewTaskId != null && !resultingHumanReviewTaskId.equals(value)) {
            throw new IllegalStateException("Recovery intervention ownership is immutable");
        }
        resultingHumanReviewTaskId = value;
    }

    private void transition(State from, State to) {
        if (state != from) {
            throw invalid();
        }
        state = to;
        updatedAt = OffsetDateTime.now();
    }

    private boolean terminal() {
        return state == State.COMPLETED || state == State.FAILED || state == State.CANCELLED;
    }

    private static IllegalStateException invalid() {
        return new IllegalStateException("Invalid human-intervention recovery transition");
    }

    public Long getId() {
        return id;
    }

    public Long getApplicationId() {
        return applicationId;
    }

    public Long getPreparationSessionId() {
        return preparationSessionId;
    }

    public Long getSourceHumanReviewTaskId() {
        return sourceHumanReviewTaskId;
    }

    public Long getHistoricalSupervisedBrowserSessionId() {
        return historicalSupervisedBrowserSessionId;
    }

    public Long getRecoveryAssessmentId() {
        return recoveryAssessmentId;
    }

    public Long getSnapshotId() {
        return snapshotId;
    }

    public String getSnapshotFingerprint() {
        return snapshotFingerprint;
    }

    public Long getPreparationApprovalId() {
        return preparationApprovalId;
    }

    public int getApprovalVersion() {
        return approvalVersion;
    }

    public Long getApprovedFieldPlanId() {
        return approvedFieldPlanId;
    }

    public String getApprovedPlanHash() {
        return approvedPlanHash;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public String getRecoveryScopeHash() {
        return recoveryScopeHash;
    }

    public String getRecoveryClassification() {
        return recoveryClassification;
    }

    public Long getPredecessorRecoveryOperationId() {
        return predecessorRecoveryOperationId;
    }

    public Long getPredecessorDispatchAttemptId() {
        return predecessorDispatchAttemptId;
    }

    public Long getAcceptedMaterialId() {
        return acceptedMaterialId;
    }

    public Long getAcceptedMaterialAuthorizationId() {
        return acceptedMaterialAuthorizationId;
    }

    public Long getAcceptedUploadResultId() {
        return acceptedUploadResultId;
    }

    public Long getAcceptedProviderVerificationId() {
        return acceptedProviderVerificationId;
    }

    public boolean isRestoreApprovedText() {
        return restoreApprovedText;
    }

    public boolean isReconstructApprovedMaterial() {
        return reconstructApprovedMaterial;
    }

    public boolean isCreateSupervisedLifecycle() {
        return createSupervisedLifecycle;
    }

    public boolean isReturnToHumanBoundary() {
        return returnToHumanBoundary;
    }

    public boolean isSubmissionAuthorized() {
        return submissionAuthorized;
    }

    public State getState() {
        return state;
    }

    public OffsetDateTime getRequestedAt() {
        return requestedAt;
    }

    public OffsetDateTime getAuthorizedAt() {
        return authorizedAt;
    }

    public String getAuthorizedBy() {
        return authorizedBy;
    }

    public OffsetDateTime getAuthorizationExpiresAt() {
        return authorizationExpiresAt;
    }

    public OffsetDateTime getStartedAt() {
        return startedAt;
    }

    public OffsetDateTime getCompletedAt() {
        return completedAt;
    }

    public OffsetDateTime getFailedAt() {
        return failedAt;
    }

    public String getFailureClassification() {
        return failureClassification;
    }

    public Long getResultingSupervisedBrowserSessionId() {
        return resultingSupervisedBrowserSessionId;
    }

    public Long getResultingHumanReviewTaskId() {
        return resultingHumanReviewTaskId;
    }
}

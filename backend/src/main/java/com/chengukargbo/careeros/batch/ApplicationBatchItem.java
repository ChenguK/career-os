package com.chengukargbo.careeros.batch;

import jakarta.persistence.*;

import java.time.OffsetDateTime;

@Entity
@Table(name = "application_batch_items")
public class ApplicationBatchItem {
    public enum State {
        QUEUED,
        RUNNING,
        WAITING_FOR_HUMAN,
        READY_FOR_SUBMISSION,
        SUBMITTED,
        SKIPPED,
        BLOCKED,
        FAILED,
        COMPLETED
    }

    public enum CompactReason {
        QUESTION,
        CAPTCHA,
        REVIEW,
        MANUAL
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "batch_id", nullable = false)
    private Long batchId;

    @Column(name = "application_id", nullable = false)
    private Long applicationId;

    @Column(name = "queue_order", nullable = false)
    private int queueOrder;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private State state = State.QUEUED;

    @Enumerated(EnumType.STRING)
    @Column(name = "compact_reason")
    private CompactReason compactReason;

    @Column(name = "result_code")
    private String resultCode;

    @Column(name = "safe_reason", columnDefinition = "text")
    private String safeReason;

    @Column(name = "claim_token")
    private String claimToken;

    @Column(name = "claimed_at")
    private OffsetDateTime claimedAt;

    @Column(name = "claim_expires_at")
    private OffsetDateTime claimExpiresAt;

    @Column(name = "started_at")
    private OffsetDateTime startedAt;

    @Column(name = "completed_at")
    private OffsetDateTime completedAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt = OffsetDateTime.now();

    protected ApplicationBatchItem() {}

    public ApplicationBatchItem(Long batchId, Long applicationId, int order) {
        this.batchId = batchId;
        this.applicationId = applicationId;
        queueOrder = order;
    }

    public void claim(String token, OffsetDateTime expires) {
        state = State.RUNNING;
        claimToken = token;
        claimedAt = startedAt = OffsetDateTime.now();
        claimExpiresAt = expires;
        updatedAt = OffsetDateTime.now();
    }

    public void finish(State next, CompactReason compact, String code, String reason) {
        state = next;
        compactReason = compact;
        resultCode = code;
        safeReason = reason;
        claimToken = null;
        claimExpiresAt = null;
        updatedAt = OffsetDateTime.now();
        completedAt =
                switch (next) {
                    case COMPLETED, SUBMITTED, SKIPPED, BLOCKED, FAILED -> updatedAt;
                    default -> null;
                };
    }

    public void requeue(String reason) {
        state = State.QUEUED;
        compactReason = null;
        resultCode = "HUMAN_REVIEW_RESOLVED";
        safeReason = reason;
        claimToken = null;
        claimExpiresAt = null;
        completedAt = null;
        updatedAt = OffsetDateTime.now();
    }

    public void reconcilePendingCompletion() {
        if ((state == State.WAITING_FOR_HUMAN || state == State.READY_FOR_SUBMISSION)
                && completedAt != null) {
            completedAt = null;
            updatedAt = OffsetDateTime.now();
        }
    }

    public Long getId() {
        return id;
    }

    public Long getBatchId() {
        return batchId;
    }

    public Long getApplicationId() {
        return applicationId;
    }

    public int getQueueOrder() {
        return queueOrder;
    }

    public State getState() {
        return state;
    }

    public CompactReason getCompactReason() {
        return compactReason;
    }

    public String getResultCode() {
        return resultCode;
    }

    public String getSafeReason() {
        return safeReason;
    }

    public String getClaimToken() {
        return claimToken;
    }

    public OffsetDateTime getClaimExpiresAt() {
        return claimExpiresAt;
    }

    public OffsetDateTime getStartedAt() {
        return startedAt;
    }

    public OffsetDateTime getCompletedAt() {
        return completedAt;
    }
}

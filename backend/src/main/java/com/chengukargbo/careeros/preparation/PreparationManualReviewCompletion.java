package com.chengukargbo.careeros.preparation;

import jakarta.persistence.*;

import java.time.OffsetDateTime;

@Entity
@Table(name = "preparation_manual_review_completions")
class PreparationManualReviewCompletion {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "application_id", nullable = false)
    private Long applicationId;

    @Column(name = "session_id", nullable = false, unique = true)
    private Long sessionId;

    @Column(name = "snapshot_id", nullable = false)
    private Long snapshotId;

    @Column(name = "snapshot_fingerprint", nullable = false, length = 64)
    private String snapshotFingerprint;

    @Column(name = "preparation_approval_id", nullable = false)
    private Long preparationApprovalId;

    @Column(name = "preparation_review_id", nullable = false)
    private Long preparationReviewId;

    @Column(name = "user_confirmed", nullable = false)
    private boolean userConfirmed;

    @Column(name = "completed_at", nullable = false)
    private OffsetDateTime completedAt;

    protected PreparationManualReviewCompletion() {}

    PreparationManualReviewCompletion(
            Long applicationId,
            Long sessionId,
            Long snapshotId,
            String fingerprint,
            Long approvalId,
            Long reviewId) {
        this.applicationId = applicationId;
        this.sessionId = sessionId;
        this.snapshotId = snapshotId;
        snapshotFingerprint = fingerprint;
        preparationApprovalId = approvalId;
        preparationReviewId = reviewId;
        userConfirmed = true;
        completedAt = OffsetDateTime.now();
    }

    Long getId() {
        return id;
    }

    Long getApplicationId() {
        return applicationId;
    }

    Long getSessionId() {
        return sessionId;
    }

    Long getSnapshotId() {
        return snapshotId;
    }

    String getSnapshotFingerprint() {
        return snapshotFingerprint;
    }

    Long getPreparationApprovalId() {
        return preparationApprovalId;
    }

    Long getPreparationReviewId() {
        return preparationReviewId;
    }

    boolean isUserConfirmed() {
        return userConfirmed;
    }

    OffsetDateTime getCompletedAt() {
        return completedAt;
    }
}

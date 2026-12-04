package com.chengukargbo.careeros.preparation;

import jakarta.persistence.*;

import java.time.OffsetDateTime;

@Entity
@Table(name = "submission_attempt_results")
public class SubmissionAttemptResult {
    public enum Status {
        SUBMISSION_INTERACTION_COMPLETED_PENDING_VERIFICATION,
        SUBMISSION_REFUSED_BEFORE_INTERACTION,
        SUBMISSION_PROVIDER_REJECTED,
        SUBMISSION_VERIFIED
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "authorization_id", unique = true)
    private SubmissionAuthorization authorization;

    @Column(name = "application_id", nullable = false)
    private Long applicationId;

    @Column(name = "session_id", nullable = false)
    private Long sessionId;

    @Column(name = "snapshot_id", nullable = false)
    private Long snapshotId;

    @Column(nullable = false, length = 30)
    private String provider;

    @Column(name = "provider_action_identity", nullable = false, length = 200)
    private String providerActionIdentity;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 70)
    private Status status;

    @Column(name = "interaction_count", nullable = false)
    private int interactionCount;

    @Column(name = "safe_message", length = 500)
    private String safeMessage;

    @Column(name = "occurred_at", nullable = false)
    private OffsetDateTime occurredAt;

    protected SubmissionAttemptResult() {}

    SubmissionAttemptResult(
            SubmissionAuthorization authorization, Status status, int count, String message) {
        this.authorization = authorization;
        applicationId = authorization.getApplicationId();
        sessionId = authorization.getSessionId();
        snapshotId = authorization.getSnapshotId();
        provider = authorization.getProvider();
        providerActionIdentity = authorization.getProviderActionIdentity();
        this.status = status;
        interactionCount = count;
        safeMessage = message;
        occurredAt = OffsetDateTime.now();
    }

    void verified() {
        status = Status.SUBMISSION_VERIFIED;
    }

    void rejected() {
        status = Status.SUBMISSION_PROVIDER_REJECTED;
    }

    public Long getId() {
        return id;
    }

    public SubmissionAuthorization getAuthorization() {
        return authorization;
    }

    public Long getApplicationId() {
        return applicationId;
    }

    public Long getSessionId() {
        return sessionId;
    }

    public Long getSnapshotId() {
        return snapshotId;
    }

    public String getProvider() {
        return provider;
    }

    public String getProviderActionIdentity() {
        return providerActionIdentity;
    }

    public Status getStatus() {
        return status;
    }

    public int getInteractionCount() {
        return interactionCount;
    }

    public String getSafeMessage() {
        return safeMessage;
    }

    public OffsetDateTime getOccurredAt() {
        return occurredAt;
    }
}

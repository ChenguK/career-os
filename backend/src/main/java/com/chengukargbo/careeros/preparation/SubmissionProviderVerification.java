package com.chengukargbo.careeros.preparation;

import jakarta.persistence.*;

import org.hibernate.annotations.Immutable;

import java.time.OffsetDateTime;

@Entity
@Immutable
@Table(name = "submission_provider_verifications")
public class SubmissionProviderVerification {
    public enum Outcome {
        ACCEPTED,
        REJECTED,
        PROCESSING_TIMEOUT,
        INDETERMINATE
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "submission_result_id", unique = true)
    private SubmissionAttemptResult result;

    @Column(name = "authorization_id", nullable = false)
    private Long authorizationId;

    @Column(name = "application_id", nullable = false)
    private Long applicationId;

    @Column(name = "session_id", nullable = false)
    private Long sessionId;

    @Column(name = "snapshot_id", nullable = false)
    private Long snapshotId;

    @Column(nullable = false, length = 30)
    private String provider;

    @Column(name = "verification_key", nullable = false, unique = true, length = 64)
    private String verificationKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private Outcome outcome;

    @Column(name = "provider_submission_reference_hash", length = 64)
    private String providerSubmissionReferenceHash;

    @Column(name = "confirmation_state_present", nullable = false)
    private boolean confirmationStatePresent;

    @Column(name = "observed_at", nullable = false)
    private OffsetDateTime observedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    protected SubmissionProviderVerification() {}

    SubmissionProviderVerification(
            SubmissionAttemptResult result,
            String key,
            Outcome outcome,
            String referenceHash,
            boolean confirmationStatePresent,
            OffsetDateTime observedAt) {
        this.result = result;
        authorizationId = result.getAuthorization().getId();
        applicationId = result.getApplicationId();
        sessionId = result.getSessionId();
        snapshotId = result.getSnapshotId();
        provider = result.getProvider();
        verificationKey = key;
        this.outcome = outcome;
        providerSubmissionReferenceHash = referenceHash;
        this.confirmationStatePresent = confirmationStatePresent;
        this.observedAt = observedAt;
        createdAt = OffsetDateTime.now();
    }

    public Long getId() {
        return id;
    }

    public SubmissionAttemptResult getResult() {
        return result;
    }

    public Long getAuthorizationId() {
        return authorizationId;
    }

    public String getVerificationKey() {
        return verificationKey;
    }

    public Outcome getOutcome() {
        return outcome;
    }

    public String getProviderSubmissionReferenceHash() {
        return providerSubmissionReferenceHash;
    }

    public boolean isConfirmationStatePresent() {
        return confirmationStatePresent;
    }

    public OffsetDateTime getObservedAt() {
        return observedAt;
    }
}

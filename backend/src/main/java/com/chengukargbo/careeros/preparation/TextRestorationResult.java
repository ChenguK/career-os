package com.chengukargbo.careeros.preparation;

import jakarta.persistence.*;

import org.hibernate.annotations.Immutable;

import java.time.OffsetDateTime;

@Entity
@Immutable
@Table(name = "text_restoration_results")
public class TextRestorationResult {
    public enum Outcome {
        RESTORED,
        ALREADY_MATCHED,
        FAILED_MISSING,
        FAILED_AMBIGUOUS,
        FAILED_MISMATCH,
        FAILED_SETTING,
        SKIPPED_AFTER_ABORT
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "authorization_id")
    private TextRestorationAuthorization authorization;

    @Column(name = "application_id", nullable = false)
    private Long applicationId;

    @Column(name = "session_id", nullable = false)
    private Long sessionId;

    @Column(name = "snapshot_id", nullable = false)
    private Long snapshotId;

    @Column(name = "external_id", nullable = false, length = 200)
    private String externalId;

    @Column(name = "canonical_key", length = 80)
    private String canonicalKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 40)
    private Outcome outcome;

    @Column(name = "safe_reason", length = 500)
    private String safeReason;

    @Column(name = "occurred_at", nullable = false)
    private OffsetDateTime occurredAt;

    protected TextRestorationResult() {}

    TextRestorationResult(
            TextRestorationAuthorization authorization,
            String externalId,
            String canonicalKey,
            Outcome outcome,
            String safeReason) {
        this.authorization = authorization;
        applicationId = authorization.getApplicationId();
        sessionId = authorization.getSessionId();
        snapshotId = authorization.getSnapshotId();
        this.externalId = externalId;
        this.canonicalKey = canonicalKey;
        this.outcome = outcome;
        this.safeReason = safeReason;
        occurredAt = OffsetDateTime.now();
    }

    public Outcome getOutcome() {
        return outcome;
    }

    public String getExternalId() {
        return externalId;
    }

    public String getCanonicalKey() {
        return canonicalKey;
    }

    public String getSafeReason() {
        return safeReason;
    }
}

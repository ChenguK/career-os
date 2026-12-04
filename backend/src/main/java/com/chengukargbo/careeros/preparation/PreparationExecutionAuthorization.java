package com.chengukargbo.careeros.preparation;

import jakarta.persistence.*;

import java.time.OffsetDateTime;

@Entity
@Table(name = "preparation_execution_authorizations")
class PreparationExecutionAuthorization {
    enum Result {
        AUTHORIZED,
        REFUSED
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "application_id", nullable = false)
    private Long applicationId;

    @Column(name = "session_id", nullable = false)
    private Long sessionId;

    @Column(name = "requested_approval_id", nullable = false)
    private Long requestedApprovalId;

    @Column(name = "authorized_approval_id")
    private Long authorizedApprovalId;

    @Column(name = "requested_plan_hash", nullable = false, length = 64)
    private String requestedPlanHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Result result;

    @Column(name = "refusal_reason", length = 50)
    private String refusalReason;

    @Column(name = "occurred_at", nullable = false)
    private OffsetDateTime occurredAt;

    @Column(name = "expires_at", nullable = false, updatable = false)
    private OffsetDateTime expiresAt;

    @Column(name = "begun_at")
    private OffsetDateTime begunAt;

    @Column(name = "legacy_authorization", nullable = false, updatable = false)
    private boolean legacyAuthorization;

    @Column(name = "legacy_execution_evidence", nullable = false, updatable = false)
    private boolean legacyExecutionEvidence;

    protected PreparationExecutionAuthorization() {}

    PreparationExecutionAuthorization(
            Long app,
            Long session,
            Long requested,
            Long authorized,
            String hash,
            Result result,
            String reason) {
        applicationId = app;
        sessionId = session;
        requestedApprovalId = requested;
        authorizedApprovalId = authorized;
        requestedPlanHash = hash;
        this.result = result;
        refusalReason = reason;
        occurredAt = OffsetDateTime.now();
        expiresAt = occurredAt;
        legacyAuthorization = true;
        legacyExecutionEvidence = true;
    }

    PreparationExecutionAuthorization(
            Long app,
            Long session,
            Long requested,
            Long authorized,
            String hash,
            Result result,
            String reason,
            OffsetDateTime occurredAt,
            OffsetDateTime expiresAt) {
        applicationId = app;
        sessionId = session;
        requestedApprovalId = requested;
        authorizedApprovalId = authorized;
        requestedPlanHash = hash;
        this.result = result;
        refusalReason = reason;
        this.occurredAt = occurredAt;
        this.expiresAt = expiresAt;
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

    Long getRequestedApprovalId() {
        return requestedApprovalId;
    }

    Long getAuthorizedApprovalId() {
        return authorizedApprovalId;
    }

    String getRequestedPlanHash() {
        return requestedPlanHash;
    }

    Result getResult() {
        return result;
    }

    String getRefusalReason() {
        return refusalReason;
    }

    OffsetDateTime getOccurredAt() {
        return occurredAt;
    }

    OffsetDateTime getExpiresAt() {
        return expiresAt;
    }

    OffsetDateTime getBegunAt() {
        return begunAt;
    }

    boolean isLegacyAuthorization() {
        return legacyAuthorization;
    }

    boolean isLegacyExecutionEvidence() {
        return legacyExecutionEvidence;
    }

    boolean expiredAt(OffsetDateTime now) {
        return legacyAuthorization || !now.isBefore(expiresAt);
    }

    void begin(OffsetDateTime now) {
        if (begunAt != null) {
            throw new IllegalStateException("Execution authorization was already consumed");
        }
        begunAt = now;
    }
}

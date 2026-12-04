package com.chengukargbo.careeros.preparation;

import jakarta.persistence.*;

import java.time.OffsetDateTime;

@Entity
@Table(name = "preparation_human_responses")
public class PreparationHumanResponse {
    public enum Status {
        DRAFT,
        APPROVED,
        REVOKED
    }

    public enum Scope {
        APPLICATION_ONLY,
        REUSABLE_WITH_EXPLICIT_APPROVAL
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "application_id", nullable = false)
    private Long applicationId;

    @Column(name = "session_id", nullable = false)
    private Long sessionId;

    @Column(name = "snapshot_id", nullable = false)
    private Long snapshotId;

    @Column(name = "snapshot_fingerprint", nullable = false, length = 64)
    private String snapshotFingerprint;

    @Column(name = "preparation_approval_id", nullable = false)
    private Long preparationApprovalId;

    @Column(name = "requirement_identity", nullable = false, length = 500)
    private String requirementIdentity;

    @Column(name = "requirement_classification", nullable = false, length = 40)
    private String requirementClassification;

    @Column(name = "expected_answer_type", nullable = false, length = 30)
    private String expectedAnswerType;

    @Column(name = "requirement_required", nullable = false)
    private boolean requirementRequired;

    @Enumerated(EnumType.STRING)
    @Column(name = "answer_scope", nullable = false, length = 40)
    private Scope answerScope;

    @Column(name = "answer_value", nullable = false, columnDefinition = "TEXT")
    private String answerValue;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status;

    @Column(name = "user_confirmed", nullable = false)
    private boolean userConfirmed;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "approved_at")
    private OffsetDateTime approvedAt;

    @Column(name = "revoked_at")
    private OffsetDateTime revokedAt;

    protected PreparationHumanResponse() {}

    PreparationHumanResponse(
            Long app,
            Long session,
            Long snapshot,
            String fingerprint,
            Long approvalId,
            String requirement,
            String classification,
            String answerType,
            boolean required,
            Scope scope,
            String value,
            boolean confirmed,
            boolean draft) {
        applicationId = app;
        sessionId = session;
        snapshotId = snapshot;
        snapshotFingerprint = fingerprint;
        preparationApprovalId = approvalId;
        requirementIdentity = requirement;
        requirementClassification = classification;
        expectedAnswerType = answerType;
        requirementRequired = required;
        answerScope = scope;
        answerValue = value;
        userConfirmed = confirmed;
        status = draft ? Status.DRAFT : Status.APPROVED;
        createdAt = OffsetDateTime.now();
        if (status == Status.APPROVED) {
            approvedAt = createdAt;
        }
    }

    void approve() {
        if (!userConfirmed) {
            throw new IllegalStateException("Explicit confirmation is required");
        }
        status = Status.APPROVED;
        approvedAt = OffsetDateTime.now();
    }

    void revoke() {
        status = Status.REVOKED;
        revokedAt = OffsetDateTime.now();
    }

    public Long getId() {
        return id;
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

    public String getSnapshotFingerprint() {
        return snapshotFingerprint;
    }

    public Long getPreparationApprovalId() {
        return preparationApprovalId;
    }

    public String getRequirementIdentity() {
        return requirementIdentity;
    }

    public String getRequirementClassification() {
        return requirementClassification;
    }

    public String getExpectedAnswerType() {
        return expectedAnswerType;
    }

    public boolean isRequirementRequired() {
        return requirementRequired;
    }

    public Scope getAnswerScope() {
        return answerScope;
    }

    public String getAnswerValue() {
        return answerValue;
    }

    public Status getStatus() {
        return status;
    }

    public boolean isUserConfirmed() {
        return userConfirmed;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public OffsetDateTime getApprovedAt() {
        return approvedAt;
    }

    public OffsetDateTime getRevokedAt() {
        return revokedAt;
    }
}

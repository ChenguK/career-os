package com.chengukargbo.careeros.preparation;

import jakarta.persistence.*;

import java.time.OffsetDateTime;

@Entity
@Table(name = "preparation_execution_attempts")
class PreparationExecutionAttempt {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "application_id", nullable = false, updatable = false)
    private Long applicationId;

    @Column(name = "session_id", nullable = false, updatable = false)
    private Long sessionId;

    @Column(name = "snapshot_id", nullable = false, updatable = false)
    private Long snapshotId;

    @Column(name = "preparation_approval_id", nullable = false, updatable = false)
    private Long preparationApprovalId;

    @Column(name = "execution_authorization_id", nullable = false, updatable = false, unique = true)
    private Long executionAuthorizationId;

    @Column(name = "field_plan_id", nullable = false, updatable = false)
    private Long fieldPlanId;

    @Column(name = "plan_hash", nullable = false, updatable = false, length = 64)
    private String planHash;

    @Column(name = "started_at", nullable = false, updatable = false)
    private OffsetDateTime startedAt;

    protected PreparationExecutionAttempt() {}

    PreparationExecutionAttempt(
            Long applicationId,
            Long sessionId,
            Long snapshotId,
            Long preparationApprovalId,
            Long executionAuthorizationId,
            Long fieldPlanId,
            String planHash,
            OffsetDateTime startedAt) {
        this.applicationId = applicationId;
        this.sessionId = sessionId;
        this.snapshotId = snapshotId;
        this.preparationApprovalId = preparationApprovalId;
        this.executionAuthorizationId = executionAuthorizationId;
        this.fieldPlanId = fieldPlanId;
        this.planHash = planHash;
        this.startedAt = startedAt;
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

    Long getPreparationApprovalId() {
        return preparationApprovalId;
    }

    Long getExecutionAuthorizationId() {
        return executionAuthorizationId;
    }

    Long getFieldPlanId() {
        return fieldPlanId;
    }

    String getPlanHash() {
        return planHash;
    }

    OffsetDateTime getStartedAt() {
        return startedAt;
    }
}

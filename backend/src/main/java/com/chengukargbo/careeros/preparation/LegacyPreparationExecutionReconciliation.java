package com.chengukargbo.careeros.preparation;

import jakarta.persistence.*;

import org.hibernate.annotations.Immutable;

import java.time.OffsetDateTime;

@Entity
@Immutable
@Table(name = "legacy_preparation_execution_reconciliations")
class LegacyPreparationExecutionReconciliation {
    enum Classification {
        LEGACY_EXECUTION_ABANDONED_UNCERTAIN,
        TERMINAL_FIELD_ONLY_EXECUTION_ABANDONED_UNCERTAIN
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "application_id", nullable = false, updatable = false)
    private Long applicationId;

    @Column(name = "session_id", nullable = false, updatable = false)
    private Long sessionId;

    @Column(name = "preparation_approval_id", nullable = false, updatable = false)
    private Long preparationApprovalId;

    @Column(name = "execution_authorization_id", nullable = false, updatable = false)
    private Long executionAuthorizationId;

    @Column(name = "approved_field_plan_id", nullable = false, updatable = false)
    private Long approvedFieldPlanId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 60, updatable = false)
    private Classification classification;

    @Column(name = "observed_field_result_count", nullable = false, updatable = false)
    private int observedFieldResultCount;

    @Column(name = "acknowledged_at", nullable = false, updatable = false)
    private OffsetDateTime acknowledgedAt;

    protected LegacyPreparationExecutionReconciliation() {}

    LegacyPreparationExecutionReconciliation(
            Long applicationId,
            Long sessionId,
            Long approvalId,
            Long authorizationId,
            Long planId,
            int resultCount,
            Classification classification) {
        this.applicationId = applicationId;
        this.sessionId = sessionId;
        preparationApprovalId = approvalId;
        executionAuthorizationId = authorizationId;
        approvedFieldPlanId = planId;
        this.classification = classification;
        observedFieldResultCount = resultCount;
        acknowledgedAt = OffsetDateTime.now();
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

    Long getPreparationApprovalId() {
        return preparationApprovalId;
    }

    Long getExecutionAuthorizationId() {
        return executionAuthorizationId;
    }

    Long getApprovedFieldPlanId() {
        return approvedFieldPlanId;
    }

    Classification getClassification() {
        return classification;
    }

    int getObservedFieldResultCount() {
        return observedFieldResultCount;
    }

    OffsetDateTime getAcknowledgedAt() {
        return acknowledgedAt;
    }
}

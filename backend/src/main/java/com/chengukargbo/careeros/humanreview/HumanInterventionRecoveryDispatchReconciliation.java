package com.chengukargbo.careeros.humanreview;

import jakarta.persistence.*;

import java.time.OffsetDateTime;

@Entity
@Table(name = "human_intervention_recovery_dispatch_reconciliations")
class HumanInterventionRecoveryDispatchReconciliation {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "recovery_operation_id", nullable = false, unique = true)
    private Long recoveryOperationId;

    @Column(nullable = false, length = 80)
    private String classification;

    @Column(name = "reviewed_by", nullable = false, length = 200)
    private String reviewedBy;

    @Column(name = "reviewed_at", nullable = false)
    private OffsetDateTime reviewedAt;

    @Column(name = "evidence_summary", nullable = false, length = 500)
    private String evidenceSummary;

    protected HumanInterventionRecoveryDispatchReconciliation() {}

    HumanInterventionRecoveryDispatchReconciliation(
            Long op, String actor, String evidence, OffsetDateTime now) {
        recoveryOperationId = op;
        classification = "PRE_SCHEMA75_NO_DISPATCH_OR_PROVIDER_INTERACTION";
        reviewedBy = actor;
        reviewedAt = now;
        evidenceSummary = evidence;
    }

    Long getRecoveryOperationId() {
        return recoveryOperationId;
    }
}

package com.chengukargbo.careeros.humanreview;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

interface HumanInterventionRecoveryDispatchReconciliationRepository
        extends JpaRepository<HumanInterventionRecoveryDispatchReconciliation, Long> {
    Optional<HumanInterventionRecoveryDispatchReconciliation> findByRecoveryOperationId(
            Long operationId);
}

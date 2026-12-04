package com.chengukargbo.careeros.humanreview;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

interface HumanInterventionRecoveryDispatchReconciliationRepository
        extends JpaRepository<HumanInterventionRecoveryDispatchReconciliation, Long> {
    Optional<HumanInterventionRecoveryDispatchReconciliation> findByRecoveryOperationId(
            Long operationId);
}

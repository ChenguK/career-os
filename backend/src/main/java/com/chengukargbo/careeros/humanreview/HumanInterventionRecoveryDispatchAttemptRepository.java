package com.chengukargbo.careeros.humanreview;

import jakarta.persistence.LockModeType;
import java.util.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

interface HumanInterventionRecoveryDispatchAttemptRepository
        extends JpaRepository<HumanInterventionRecoveryDispatchAttempt, Long> {
    Optional<HumanInterventionRecoveryDispatchAttempt> findByDispatchId(UUID id);

    List<HumanInterventionRecoveryDispatchAttempt>
            findByRecoveryOperationIdOrderByAttemptOrdinalAsc(Long operationId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from HumanInterventionRecoveryDispatchAttempt a where a.dispatchId=:id")
    Optional<HumanInterventionRecoveryDispatchAttempt> findForUpdate(@Param("id") UUID id);
}

package com.chengukargbo.careeros.humanreview;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface HumanInterventionRecoveryOperationRepository
        extends JpaRepository<HumanInterventionRecoveryOperation, Long> {
    java.util.List<HumanInterventionRecoveryOperation> findByApplicationIdOrderByIdAsc(
            Long applicationId);

    Optional<HumanInterventionRecoveryOperation> findByIdempotencyKey(String key);

    Optional<HumanInterventionRecoveryOperation>
            findFirstBySourceHumanReviewTaskIdAndRecoveryScopeHashAndStateInOrderByIdDesc(
                    Long taskId,
                    String scopeHash,
                    java.util.Collection<HumanInterventionRecoveryOperation.State> states);

    Optional<HumanInterventionRecoveryOperation>
            findFirstBySourceHumanReviewTaskIdAndRecoveryScopeHashOrderByIdDesc(
                    Long taskId, String scopeHash);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from HumanInterventionRecoveryOperation o where o.id=:id")
    Optional<HumanInterventionRecoveryOperation> findForUpdate(@Param("id") Long id);
}

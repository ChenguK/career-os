package com.chengukargbo.careeros.humanreview;
import java.util.Optional;
import org.springframework.data.jpa.repository.*;import org.springframework.data.repository.query.Param;import jakarta.persistence.LockModeType;
public interface HumanInterventionRecoveryOperationRepository extends JpaRepository<HumanInterventionRecoveryOperation,Long>{
    Optional<HumanInterventionRecoveryOperation> findByIdempotencyKey(String key);
    Optional<HumanInterventionRecoveryOperation> findFirstBySourceHumanReviewTaskIdAndRecoveryScopeHashAndStateInOrderByIdDesc(Long taskId,String scopeHash,java.util.Collection<HumanInterventionRecoveryOperation.State> states);
    @Lock(LockModeType.PESSIMISTIC_WRITE) @Query("select o from HumanInterventionRecoveryOperation o where o.id=:id") Optional<HumanInterventionRecoveryOperation> findForUpdate(@Param("id") Long id);
}

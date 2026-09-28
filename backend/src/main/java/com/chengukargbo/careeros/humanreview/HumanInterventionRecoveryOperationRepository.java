package com.chengukargbo.careeros.humanreview;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
public interface HumanInterventionRecoveryOperationRepository extends JpaRepository<HumanInterventionRecoveryOperation,Long>{
    Optional<HumanInterventionRecoveryOperation> findByIdempotencyKey(String key);
    Optional<HumanInterventionRecoveryOperation> findFirstBySourceHumanReviewTaskIdAndRecoveryScopeHashAndStateInOrderByIdDesc(Long taskId,String scopeHash,java.util.Collection<HumanInterventionRecoveryOperation.State> states);
}

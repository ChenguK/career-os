package com.chengukargbo.careeros.preparation;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LocalPreparationPlanRepository extends JpaRepository<LocalPreparationPlan, Long> {
    Optional<LocalPreparationPlan> findByApplicationIdAndSnapshotIdAndFingerprint(
            Long applicationId, Long snapshotId, String fingerprint);

    Optional<LocalPreparationPlan> findFirstByApplicationIdOrderByIdDesc(Long applicationId);
}

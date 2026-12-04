package com.chengukargbo.careeros.preparation;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface LocalPreparationPlanRepository extends JpaRepository<LocalPreparationPlan, Long> {
    Optional<LocalPreparationPlan> findByApplicationIdAndSnapshotIdAndFingerprint(
            Long applicationId, Long snapshotId, String fingerprint);

    Optional<LocalPreparationPlan> findFirstByApplicationIdOrderByIdDesc(Long applicationId);
}

package com.chengukargbo.careeros.humanreview;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface HumanReviewTaskRepository extends JpaRepository<HumanReviewTask, Long> {
    List<HumanReviewTask> findByApplicationIdAndPreparationSessionIdOrderByIdAsc(
            Long applicationId, Long preparationSessionId);

    List<HumanReviewTask> findByApplicationIdAndStateNotOrderByCreatedAtAsc(
            Long applicationId, HumanReviewTask.State state);

    java.util.Optional<HumanReviewTask> findFirstByApplicationIdOrderByCreatedAtDescIdDesc(
            Long applicationId);

    java.util.Optional<HumanReviewTask> findBySupervisedBrowserSessionIdAndBoundaryKeyAndStateNot(
            Long lifecycleId, String boundaryKey, HumanReviewTask.State state);
}

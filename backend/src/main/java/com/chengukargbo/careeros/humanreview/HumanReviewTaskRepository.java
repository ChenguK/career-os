package com.chengukargbo.careeros.humanreview;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
public interface HumanReviewTaskRepository extends JpaRepository<HumanReviewTask,Long> {
    List<HumanReviewTask> findByApplicationIdAndStateNotOrderByCreatedAtAsc(Long applicationId,HumanReviewTask.State state);
    java.util.Optional<HumanReviewTask> findFirstByApplicationIdOrderByCreatedAtDescIdDesc(Long applicationId);
}

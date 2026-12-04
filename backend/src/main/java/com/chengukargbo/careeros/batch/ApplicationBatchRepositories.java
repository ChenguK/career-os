package com.chengukargbo.careeros.batch;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

import java.util.*;

interface ApplicationBatchItemRepository extends JpaRepository<ApplicationBatchItem, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from ApplicationBatchItem i where i.batchId=:batchId order by i.queueOrder")
    List<ApplicationBatchItem> lockBatch(@Param("batchId") Long batchId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from ApplicationBatchItem i where i.applicationId=:app order by i.id")
    List<ApplicationBatchItem> lockApplication(@Param("app") Long app);

    List<ApplicationBatchItem> findByBatchIdOrderByQueueOrder(Long batchId);

    List<ApplicationBatchItem> findByApplicationId(Long applicationId);

    boolean existsByApplicationIdAndState(Long applicationId, ApplicationBatchItem.State state);

    Optional<ApplicationBatchItem> findByIdAndBatchId(Long id, Long batchId);
}

interface ApplicationBatchEventRepository extends JpaRepository<ApplicationBatchEvent, Long> {
    List<ApplicationBatchEvent> findByBatchIdOrderByOccurredAtAscIdAsc(Long batchId);
}

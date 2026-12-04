package com.chengukargbo.careeros.humanreview;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface AutomationBatchRepository extends JpaRepository<AutomationBatch, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select batch from AutomationBatch batch where batch.id = :id")
    Optional<AutomationBatch> lockById(@Param("id") Long id);
}

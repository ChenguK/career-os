package com.chengukargbo.careeros.applications.lock;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ApplicationLockHistoryRepository
        extends JpaRepository<ApplicationLockHistory, Long> {
    List<ApplicationLockHistory> findByApplicationIdOrderByOccurredAtAscIdAsc(Long applicationId);
}

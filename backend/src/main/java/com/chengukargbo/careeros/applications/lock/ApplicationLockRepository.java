package com.chengukargbo.careeros.applications.lock;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface ApplicationLockRepository extends JpaRepository<ApplicationLock, Long> {
    Optional<ApplicationLock> findByApplicationId(Long applicationId);
}

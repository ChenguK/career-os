package com.chengukargbo.careeros.generation;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.*;

public interface JobContextObservationRepository
        extends JpaRepository<JobContextObservation, Long> {
    Optional<JobContextObservation> findFirstByApplicationIdOrderByObservedAtDesc(Long id);
}

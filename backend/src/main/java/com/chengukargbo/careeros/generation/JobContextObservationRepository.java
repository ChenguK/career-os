package com.chengukargbo.careeros.generation;

import java.util.*;
import org.springframework.data.jpa.repository.JpaRepository;

public interface JobContextObservationRepository
        extends JpaRepository<JobContextObservation, Long> {
    Optional<JobContextObservation> findFirstByApplicationIdOrderByObservedAtDesc(Long id);
}

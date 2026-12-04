package com.chengukargbo.careeros.humanreview;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface HumanInterventionEventRepository
        extends JpaRepository<HumanInterventionEvent, Long> {
    List<HumanInterventionEvent> findByTaskIdOrderByIdAsc(Long taskId);

    boolean existsByTaskIdAndEventType(Long taskId, String eventType);
}

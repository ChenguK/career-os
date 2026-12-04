package com.chengukargbo.careeros.humanreview;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface ProviderFinalizationObservationRepository
        extends JpaRepository<ProviderFinalizationObservation, Long> {
    Optional<ProviderFinalizationObservation> findFirstBySupervisedBrowserSessionIdOrderByIdDesc(
            Long sessionId);

    Optional<ProviderFinalizationObservation> findFirstByApplicationIdOrderByIdDesc(
            Long applicationId);

    Optional<ProviderFinalizationObservation>
            findFirstByApplicationIdAndPreparationSessionIdOrderByIdDesc(
                    Long applicationId, Long preparationSessionId);
}

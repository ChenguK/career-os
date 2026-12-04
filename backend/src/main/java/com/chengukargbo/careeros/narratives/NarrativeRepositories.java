package com.chengukargbo.careeros.narratives;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.*;

interface GeneratedApplicationResponseRepository
        extends JpaRepository<GeneratedApplicationResponse, Long> {
    Optional<GeneratedApplicationResponse> findByApplicationIdAndExternalControlId(
            Long applicationId, String externalControlId);

    List<GeneratedApplicationResponse> findByApplicationIdOrderByIdAsc(Long applicationId);
}

interface ApplicationNarrativeSkipRepository extends JpaRepository<ApplicationNarrativeSkip, Long> {
    Optional<ApplicationNarrativeSkip> findByApplicationIdAndExternalControlId(
            Long applicationId, String externalControlId);

    List<ApplicationNarrativeSkip> findByApplicationIdOrderByIdAsc(Long applicationId);
}

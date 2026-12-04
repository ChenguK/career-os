package com.chengukargbo.careeros.resume;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.*;

public interface ResumeExtractionRepository extends JpaRepository<ResumeExtraction, Long> {
    Optional<ResumeExtraction> findFirstByCareerMaterialIdAndStatusOrderByExtractedAtDesc(
            Long id, ResumeExtraction.Status status);

    List<ResumeExtraction> findByCareerMaterialId(Long id);
}

package com.chengukargbo.careeros.resume;

import java.util.*;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ResumeExtractionRepository extends JpaRepository<ResumeExtraction, Long> {
    Optional<ResumeExtraction> findFirstByCareerMaterialIdAndStatusOrderByExtractedAtDesc(
            Long id, ResumeExtraction.Status status);

    List<ResumeExtraction> findByCareerMaterialId(Long id);
}

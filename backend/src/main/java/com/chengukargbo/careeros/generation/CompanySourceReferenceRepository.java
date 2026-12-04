package com.chengukargbo.careeros.generation;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CompanySourceReferenceRepository
        extends JpaRepository<CompanySourceReference, Long> {
    List<CompanySourceReference> findByApplicationIdOrderByIdAsc(Long applicationId);

    List<CompanySourceReference> findByApplicationIdAndCategoryOrderByIdAsc(
            Long applicationId, String category);

    boolean existsByApplicationIdAndCategoryAndTitleAndSourceFingerprint(
            Long applicationId, String category, String title, String fingerprint);
}

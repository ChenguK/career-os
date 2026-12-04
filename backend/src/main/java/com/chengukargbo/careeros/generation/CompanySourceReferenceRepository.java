package com.chengukargbo.careeros.generation;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface CompanySourceReferenceRepository
        extends JpaRepository<CompanySourceReference, Long> {
    List<CompanySourceReference> findByApplicationIdOrderByIdAsc(Long applicationId);

    List<CompanySourceReference> findByApplicationIdAndCategoryOrderByIdAsc(
            Long applicationId, String category);

    boolean existsByApplicationIdAndCategoryAndTitleAndSourceFingerprint(
            Long applicationId, String category, String title, String fingerprint);
}

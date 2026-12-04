package com.chengukargbo.careeros.writing;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.*;

interface WritingContentRepository extends JpaRepository<WritingContent, Long> {
    Optional<WritingContent> findByApplicationIdAndRequirementId(Long app, String requirement);

    @org.springframework.data.jpa.repository.Lock(
            jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query(
            "select c from WritingContent c where c.id=:id and c.applicationId=:app")
    Optional<WritingContent> lockOwned(
            @org.springframework.data.repository.query.Param("app") Long app,
            @org.springframework.data.repository.query.Param("id") Long id);
}

interface WritingRevisionRepository extends JpaRepository<WritingRevision, Long> {
    List<WritingRevision> findByWritingContent_IdOrderByNumberDesc(Long content);

    Optional<WritingRevision> findFirstByWritingContent_IdOrderByNumberDesc(Long content);
}

interface WritingSampleRepository extends JpaRepository<WritingSample, Long> {
    List<WritingSample> findByApprovedTrueOrderByCreatedAtDesc();
}

interface WritingArtifactRepository extends JpaRepository<WritingArtifact, Long> {
    List<WritingArtifact> findByRevision_WritingContent_IdOrderByIdDesc(Long content);

    List<WritingArtifact> findByRevision_WritingContent_ApplicationIdOrderByIdDesc(Long app);

    Optional<WritingArtifact> findByMaterial_Id(Long material);

    Optional<WritingArtifact> findByRevision_IdAndFormat(
            Long revision, WritingArtifact.Format format);

    Optional<WritingArtifact> findByIdAndRevision_WritingContent_ApplicationId(Long id, Long app);
}

interface WritingCheckRepository extends JpaRepository<WritingCheck, Long> {
    List<WritingCheck> findByRevision_WritingContent_IdOrderByIdAsc(Long content);
}

package com.chengukargbo.careeros.writing;
import java.util.*;import org.springframework.data.jpa.repository.JpaRepository;
interface WritingContentRepository extends JpaRepository<WritingContent,Long>{Optional<WritingContent> findByApplicationIdAndRequirementId(Long app,String requirement);}
interface WritingRevisionRepository extends JpaRepository<WritingRevision,Long>{List<WritingRevision> findByWritingContent_IdOrderByNumberDesc(Long content);Optional<WritingRevision> findFirstByWritingContent_IdOrderByNumberDesc(Long content);}
interface WritingSampleRepository extends JpaRepository<WritingSample,Long>{List<WritingSample> findByApprovedTrueOrderByCreatedAtDesc();}
interface WritingArtifactRepository extends JpaRepository<WritingArtifact,Long>{List<WritingArtifact> findByRevision_WritingContent_IdOrderByIdDesc(Long content);Optional<WritingArtifact> findByRevision_IdAndFormat(Long revision,WritingArtifact.Format format);Optional<WritingArtifact> findByIdAndRevision_WritingContent_ApplicationId(Long id,Long app);}
interface WritingCheckRepository extends JpaRepository<WritingCheck,Long>{List<WritingCheck> findByRevision_WritingContent_IdOrderByIdAsc(Long content);}

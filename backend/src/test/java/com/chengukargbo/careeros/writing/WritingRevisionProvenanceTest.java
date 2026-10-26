package com.chengukargbo.careeros.writing;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.ObjectMapper;

class WritingRevisionProvenanceTest {
 private final ObjectMapper json=new ObjectMapper();
 private final WritingContent owner=new WritingContent(7L,8L,"cover","Cover Letter","Cover letter",WritingContent.AiPolicy.AI_POLICY_UNKNOWN,WritingContent.RequestType.STANDARD_COVER_LETTER);
 private WritingRevision revision(long id,int number,Long parent,WritingRevision.Authorship authorship,String evidence){var r=new WritingRevision(owner,number,parent,null,"Preserved text",authorship);ReflectionTestUtils.setField(r,"id",id);if(evidence!=null)r.captureGenerationEvidence(evidence);return r;}
 private String assisted(){return "{\"provider\":\"FixtureProvider\",\"model\":\"fixture-model\",\"automaticRevision\":true,\"firstDraft\":{\"text\":\"Immutable first\"},\"critic\":{\"criticFindings\":[\"First draft finding\"]}}";}
 @Test void actualProviderAndRevisionAreDerivedFromFrozenEvidence(){var r=revision(3,3,2L,WritingRevision.Authorship.AI_GENERATED,assisted());var s=WritingRevisionProvenance.resolve(r,List.of(r),json);assertThat(s.kind()).isEqualTo("ASSISTED");assertThat(s.provider()).isEqualTo("FixtureProvider");assertThat(s.model()).isEqualTo("fixture-model");assertThat(s.automaticRevision()).isTrue();assertThat(s.userEdited()).isFalse();assertThat(s.originRevisionId()).isEqualTo(3);assertThat(s.criticTarget()).isEqualTo("FIRST_ASSISTED_DRAFT");}
 @Test void userEditsRetainOriginThroughMultipleParentRevisions(){var generated=revision(3,3,2L,WritingRevision.Authorship.AI_GENERATED,assisted());var edit=revision(4,4,3L,WritingRevision.Authorship.AI_GENERATED_USER_EDITED,null);var editAgain=revision(5,5,4L,WritingRevision.Authorship.AI_GENERATED_USER_EDITED,null);var s=WritingRevisionProvenance.resolve(editAgain,List.of(editAgain,edit,generated),json);assertThat(s.kind()).isEqualTo("ASSISTED");assertThat(s.userEdited()).isTrue();assertThat(s.originRevisionNumber()).isEqualTo(3);assertThat(s.parentRevisionId()).isEqualTo(4);assertThat(s.firstAssistedDraft()).isEqualTo("Immutable first");}
 @Test void deterministicEvidenceOverridesBroadAiAuthorship(){var r=revision(2,2,1L,WritingRevision.Authorship.AI_GENERATED,"{\"writingSource\":\"CareerOS deterministic cover-letter composer; no prior user-authored style sample selected\"}");var s=WritingRevisionProvenance.resolve(r,List.of(r),json);assertThat(s.kind()).isEqualTo("BASIC");assertThat(s.provider()).isNull();assertThat(s.criticFindings()).isEmpty();}
 @Test void basicFallbackDoesNotInheritAiAuthorshipFromItsParent(){var ai=revision(3,3,2L,WritingRevision.Authorship.AI_GENERATED,assisted());var basic=revision(4,4,3L,WritingRevision.Authorship.AI_GENERATED,"{\"writingSource\":\"CareerOS deterministic cover-letter composer\"}");assertThat(WritingRevisionProvenance.resolve(basic,List.of(basic,ai),json).kind()).isEqualTo("BASIC");}
 @Test void legacyLabelAndBrokenLineageDoNotInventProviderProvenance(){var r=revision(9,9,8L,WritingRevision.Authorship.AI_GENERATED_USER_EDITED,null);assertThat(WritingRevisionProvenance.resolve(r,List.of(r),json).kind()).isEqualTo("UNKNOWN");}
 @Test void currentCandidateDoesNotShowChecksFromObsoleteRevision(){
  var content=new WritingContent(7L,null,"cover","Letter","Cover letter",WritingContent.AiPolicy.AI_POLICY_UNKNOWN,WritingContent.RequestType.STANDARD_COVER_LETTER);ReflectionTestUtils.setField(content,"id",1L);
  var old=new WritingRevision(content,2,1L,null,"Old text",WritingRevision.Authorship.AI_GENERATED);ReflectionTestUtils.setField(old,"id",2L);
  var current=new WritingRevision(content,3,2L,null,"Current text",WritingRevision.Authorship.AI_GENERATED);ReflectionTestUtils.setField(current,"id",3L);current.captureGenerationEvidence(assisted());
  var contents=mock(WritingContentRepository.class);when(contents.findById(1L)).thenReturn(Optional.of(content));var revisions=mock(WritingRevisionRepository.class);when(revisions.findFirstByWritingContent_IdOrderByNumberDesc(1L)).thenReturn(Optional.of(current));when(revisions.findByWritingContent_IdOrderByNumberDesc(1L)).thenReturn(List.of(current,old));
  var checks=mock(WritingCheckRepository.class);when(checks.findByRevision_WritingContent_IdOrderByIdAsc(1L)).thenReturn(List.of(new WritingCheck(old,"STALE",WritingCheck.Category.STYLE,"Old finding"),new WritingCheck(current,"CURRENT",WritingCheck.Category.STYLE,"Current finding")));
  var service=new WritingWorkspaceService(contents,revisions,mock(WritingSampleRepository.class),mock(WritingArtifactRepository.class),checks,new WritingInstructionClassifier(),new WritingDocumentRenderer(),null,null,null,null,null,null,json,null);
  var view=service.get(7L,1L);assertThat(view.revisionId()).isEqualTo(3);assertThat(view.source().provider()).isEqualTo("FixtureProvider");assertThat(view.checks()).extracting(WritingWorkspaceService.Check::key).containsExactly("CURRENT");
 }
 @Test void newTemplateHasExplicitOriginButHistoricalUserLabelRemainsUnknown(){
  var template=revision(1,1,null,WritingRevision.Authorship.USER,"{\"origin\":\"SYSTEM_TEMPLATE\",\"version\":1}");
  var historical=revision(2,1,null,WritingRevision.Authorship.USER,null);
  assertThat(WritingRevisionProvenance.resolve(template,List.of(template),json).kind()).isEqualTo("SYSTEM_TEMPLATE");
  assertThat(WritingRevisionProvenance.resolve(historical,List.of(historical),json).kind()).isEqualTo("UNKNOWN");
 }
}

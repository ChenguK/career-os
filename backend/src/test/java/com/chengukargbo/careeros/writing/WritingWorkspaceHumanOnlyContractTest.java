package com.chengukargbo.careeros.writing;
import static org.assertj.core.api.Assertions.*;import static org.mockito.Mockito.*;import java.util.*;import org.junit.jupiter.api.Test;import com.chengukargbo.careeros.materials.GeneratedCoverLetterService;
class WritingWorkspaceHumanOnlyContractTest{
 @Test void approvalRechecksApplicantWrittenEligibilityAndNeverApprovesAssistedText(){
  var contents=mock(WritingContentRepository.class);var revisions=mock(WritingRevisionRepository.class);
  var owner=new WritingContent(99L,1L,"fixture","Response","Write it yourself",WritingContent.AiPolicy.AI_PROHIBITED,WritingContent.RequestType.OTHER);
  var assisted=new WritingRevision(owner,2,1L,null,"Preserved assisted text",WritingRevision.Authorship.AI_GENERATED_USER_EDITED);
  when(contents.findById(1L)).thenReturn(Optional.of(owner));when(revisions.findFirstByWritingContent_IdOrderByNumberDesc(any())).thenReturn(Optional.of(assisted));
  var service=new WritingWorkspaceService(contents,revisions,mock(WritingSampleRepository.class),mock(WritingArtifactRepository.class),mock(WritingCheckRepository.class),new WritingInstructionClassifier(),new WritingDocumentRenderer(),null,null,null,null,null,null,new tools.jackson.databind.ObjectMapper(),mock(GeneratedCoverLetterService.class));
  assertThatThrownBy(()->service.approve(99L,1L,null)).hasMessageContaining("applicant-written responses");
  assertThat(assisted.getStatus()).isEqualTo(WritingRevision.Status.DRAFT);verify(revisions,never()).save(any());
  assertThatThrownBy(()->service.saveSemanticSuggestion(99L,1L,"Replacement","fixture","model",1L)).hasMessageContaining("Assisted passage replacements are unavailable");
 }
 @Test void prohibitedPolicyCannotInvokeAiDrafting(){var contents=mock(WritingContentRepository.class);var owner=mock(WritingContent.class);when(owner.getApplicationId()).thenReturn(2517L);when(owner.getAiPolicy()).thenReturn(WritingContent.AiPolicy.AI_PROHIBITED);when(contents.findById(1L)).thenReturn(Optional.of(owner));var generated=mock(GeneratedCoverLetterService.class);var service=new WritingWorkspaceService(contents,mock(WritingRevisionRepository.class),mock(WritingSampleRepository.class),mock(WritingArtifactRepository.class),mock(WritingCheckRepository.class),new WritingInstructionClassifier(),new WritingDocumentRenderer(),null,null,null,null,null,null,new tools.jackson.databind.ObjectMapper(),generated);assertThatThrownBy(()->service.generateDraft(2517L,1L)).hasMessageContaining("not permitted");verifyNoInteractions(generated);}
}

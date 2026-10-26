package com.chengukargbo.careeros.writing;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import org.junit.jupiter.api.Test;
class WritingApprovalPolicyTest {
 @Test void explicitApplicantWrittenPolicyRejectsAssistedAndUnverifiedVersionsEvenAfterApproval(){
  var owner=new WritingContent(1L,1L,"fixture","Response","Write it yourself",WritingContent.AiPolicy.AI_PROHIBITED,WritingContent.RequestType.OTHER);
  for(var authorship:WritingRevision.Authorship.values()){
   var revision=new WritingRevision(owner,1,null,null,"Writing",authorship);revision.approve();
   if(authorship==WritingRevision.Authorship.USER_AUTHORED)assertThatCode(()->WritingApprovalPolicy.render(revision)).doesNotThrowAnyException();
   else assertThatThrownBy(()->WritingApprovalPolicy.render(revision)).hasMessageContaining("applicant-written responses");
  }
 }
 @Test void renderingRequiresSeparateWordingApproval(){
  var draft=new WritingRevision(null,3,2L,null,"Preserved writing",WritingRevision.Authorship.AI_GENERATED);
  assertThatThrownBy(()->WritingApprovalPolicy.render(draft)).hasMessageContaining("approve its wording");
  draft.approve();assertThatCode(()->WritingApprovalPolicy.render(draft)).doesNotThrowAnyException();
  assertThat(draft.getContent()).isEqualTo("Preserved writing");
 }
 @Test void editingDoesNotInheritApproval(){
  var approved=new WritingRevision(null,3,2L,null,"First",WritingRevision.Authorship.AI_GENERATED);approved.approve();
  var edited=new WritingRevision(null,4,3L,null,"Edited",WritingRevision.Authorship.AI_GENERATED_USER_EDITED);
  assertThatThrownBy(()->WritingApprovalPolicy.render(edited)).hasMessageContaining("approve its wording");
  assertThat(approved.getContent()).isEqualTo("First");
 }
 @Test void obsoleteArtifactCannotBeSelected(){
  var current=mock(WritingRevision.class);var old=mock(WritingRevision.class);
  when(current.getId()).thenReturn(4L);when(old.getId()).thenReturn(3L);when(current.getStatus()).thenReturn(WritingRevision.Status.APPROVED);
  assertThatThrownBy(()->WritingApprovalPolicy.select(current,old)).hasMessageContaining("older writing revision");
  assertThatCode(()->WritingApprovalPolicy.select(current,current)).doesNotThrowAnyException();
 }
 @Test void scaffoldCannotBeApprovedRenderedOrSelectedEvenWithApprovedStatus(){
  var owner=new WritingContent(7L,null,"cover","Letter","Cover letter",WritingContent.AiPolicy.AI_POLICY_UNKNOWN,WritingContent.RequestType.STANDARD_COVER_LETTER);
  var scaffold=new WritingRevision(owner,1,null,null,"Dear Hiring Manager,\n\nBest,\nApplicant",WritingRevision.Authorship.USER);
  assertThatThrownBy(()->WritingApprovalPolicy.eligible(scaffold)).hasMessageContaining("substantive");
  scaffold.approve();
  assertThatThrownBy(()->WritingApprovalPolicy.render(scaffold)).hasMessageContaining("substantive");
  assertThatThrownBy(()->WritingApprovalPolicy.select(scaffold,scaffold)).hasMessageContaining("substantive");
 }
}

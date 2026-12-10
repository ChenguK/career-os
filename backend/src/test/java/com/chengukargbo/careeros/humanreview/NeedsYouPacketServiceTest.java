package com.chengukargbo.careeros.humanreview;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;
import com.chengukargbo.careeros.handoff.HumanActionRequest.Category;
import com.chengukargbo.careeros.preparation.*;
import tools.jackson.databind.ObjectMapper;

class NeedsYouPacketServiceTest {
 @org.junit.jupiter.params.ParameterizedTest
 @org.junit.jupiter.params.provider.ValueSource(strings={"exact","changed fingerprint","changed snapshot","stale session","unapproved","changed value","unsupported","changed type"})
 void canonicalScalarReviewResumesOnlyItsMatchingCurrentTask(String condition){
  String id="id:availability",fingerprint="a".repeat(64);var type=com.chengukargbo.careeros.questions.QuestionEnums.AnswerType.BOOLEAN;
  var item=new AtsPreparationPlanDtos.Item(AtsPreparationPlanDtos.ItemKind.QUESTION,id,"Availability",true,"BOOLEAN",null,null,"APPLICATION_APPROVED_ANSWER",condition.equals("unsupported")?AtsPreparationPlanDtos.ItemStatus.UNSUPPORTED:AtsPreparationPlanDtos.ItemStatus.READY,false,condition.equals("changed value")?"false":"true",null,null,null,0);
  var plan=mock(AtsPreparationPlanDtos.Response.class);when(plan.items()).thenReturn(List.of(item));when(plan.snapshotId()).thenReturn(condition.equals("changed snapshot")?6L:5L);when(plans.get(1L)).thenReturn(plan);
  var questionReview=mock(QuestionReviewService.class);service.setQuestionReview(questionReview);var question=new QuestionReviewService.Item(id,fingerprint,1L,"Availability",type,true,null,List.of(),condition.equals("unapproved")?"DRAFT":"APPROVED","true",null);when(questionReview.get(1L)).thenReturn(new QuestionReviewService.Packet(1L,"Employer","Role",List.of(question),1,0,0,false));
  var observations=mock(FormObservationService.class);service.setObservations(observations);when(observations.snapshotQuestions(1L,5L)).thenReturn(List.of(new ObservationDtos.QuestionResponse(1L,5L,id,"Availability",condition.equals("changed type")?com.chengukargbo.careeros.questions.QuestionEnums.AnswerType.TEXT:type,true,"application",true,0,condition.equals("changed fingerprint")?"b".repeat(64):fingerprint,List.of())));
  var task=new HumanReviewService.TaskView(91L,1L,108L,Category.REVIEW_GENERATED_WRITTEN_RESPONSE,"QUESTION","Availability","PENDING",id,condition.equals("stale session")?5L:4L,"APPLICANT_QUESTION");when(reviews.writingTasks(1L)).thenReturn(List.of(task));when(reviews.details(1L)).thenReturn(List.of());
  var before=workflow.get(1L);when(workflow.get(1L)).thenReturn(new PreparationWorkflowDtos.RunView(1L,"Employer","Role",PreparationWorkflowDtos.WorkflowState.PREPARATION_NOT_STARTED,1,1,0,0,0,0,List.of(),false,false,PreparationWorkflowDtos.NextAction.NONE,List.of(),List.of(),List.of(),before.advanced()));
  var continuation=mock(com.chengukargbo.careeros.batch.LocalAnswerBatchContinuationService.class);service.setContinuation(continuation);service.reconcile(1L);
  if(condition.equals("exact")){verify(reviews).resolveLocal(1L,91L);verify(continuation).resumeForApplication(1L,List.of(108L));}else{verify(reviews,never()).resolveLocal(anyLong(),anyLong());verifyNoInteractions(continuation);}
  verify(approvals,never()).approve(anyLong(),any());verify(workflow,never()).save(anyLong(),any());
 }
 @org.junit.jupiter.params.ParameterizedTest
 @org.junit.jupiter.params.provider.ValueSource(strings={"exact","unsupported","changed question","changed form","changed snapshot","stale session","unapproved"})
 void reconcilesOnlyCurrentVerifiedReviewedSurveyTask(String condition){
  var context=new com.chengukargbo.careeros.questions.QuestionContext(com.chengukargbo.careeros.questions.QuestionContext.FormClassification.SURVEY,"ASHBY","fixture/11111111-1111-4111-8111-111111111111","survey","section:0","","gender","gender","ASHBY_FORM_CLASSIFICATION_V1","VERIFIED");
  String id=context.canonicalIdentity(),fingerprint="a".repeat(64);
  var binding=new SelectionExecutionBinding("GUARDED_SELECTION_V1",id,context,fingerprint,"b".repeat(64),"c".repeat(64),"ASHBY_RENDERED_RADIO_V2","ANSWER",true,"SINGLE_SELECT","d".repeat(64),"gender-labeled-radio-1","Fixture B");
  var item=mock(AtsPreparationPlanDtos.Item.class);when(item.externalId()).thenReturn(id);when(item.status()).thenReturn(condition.equals("unsupported")?AtsPreparationPlanDtos.ItemStatus.UNSUPPORTED:AtsPreparationPlanDtos.ItemStatus.READY);when(item.selectionBinding()).thenReturn(condition.equals("unsupported")?null:binding);
  var plan=mock(AtsPreparationPlanDtos.Response.class);when(plan.items()).thenReturn(List.of(item));when(plan.snapshotFingerprint()).thenReturn(condition.equals("changed form")?"e".repeat(64):"b".repeat(64));when(plan.snapshotId()).thenReturn(condition.equals("changed snapshot")?6L:5L);when(plans.get(1L)).thenReturn(plan);
  var questionReview=mock(QuestionReviewService.class);service.setQuestionReview(questionReview);
  var question=new QuestionReviewService.Item(id,condition.equals("changed question")?"e".repeat(64):fingerprint,1L,"Fixture choice",com.chengukargbo.careeros.questions.QuestionEnums.AnswerType.SINGLE_SELECT,true,context,List.of(new QuestionReviewService.Choice("Fixture B","Fixture B")),condition.equals("unapproved")?"DRAFT":"APPROVED","Fixture B",null);
  when(questionReview.get(1L)).thenReturn(new QuestionReviewService.Packet(1L,"Employer","Role",List.of(question),1,0,0,false));
  var task=new HumanReviewService.TaskView(91L,1L,108L,Category.REVIEW_GENERATED_WRITTEN_RESPONSE,"QUESTION","Fixture choice","PENDING",id,condition.equals("stale session")?5L:4L,"APPLICANT_QUESTION");
  when(reviews.writingTasks(1L)).thenReturn(List.of(task));when(reviews.details(1L)).thenReturn(List.of());
  var before=workflow.get(1L);when(workflow.get(1L)).thenReturn(new PreparationWorkflowDtos.RunView(1L,"Employer","Role",PreparationWorkflowDtos.WorkflowState.PREPARATION_NOT_STARTED,1,1,0,0,0,0,List.of(),false,false,PreparationWorkflowDtos.NextAction.NONE,List.of(),List.of(),List.of(),before.advanced()));
  var continuation=mock(com.chengukargbo.careeros.batch.LocalAnswerBatchContinuationService.class);service.setContinuation(continuation);when(continuation.resumeForApplication(1L,List.of(108L))).thenReturn("CareerOS resumed your batch");
  var packet=service.reconcile(1L);
  if(condition.equals("exact")){verify(reviews).resolveLocal(1L,91L);verify(continuation).resumeForApplication(1L,List.of(108L));assertThat(packet.continuationAccepted()).isTrue();}
  else {verify(reviews,never()).resolveLocal(anyLong(),anyLong());verifyNoInteractions(continuation);}
  verify(approvals,never()).approve(anyLong(),any());
 }

 @Test void staleSaveAndContinueAtUploadBoundaryReturnsAnExplicitNonMutatingResult(){var boundaries=mock(PreparationNextBoundaryService.class);var boundary=new PreparationNextBoundaryService.Boundary("MATERIAL_UPLOAD_AUTHORITY","REVIEW","MATERIAL_UPLOAD_AUTHORITY_REQUIRED","Provider Upload Approval","USER",true,"Needs You: Provider Upload Approval","LOCAL_MATERIAL","PAUSE");when(boundaries.get(1L)).thenReturn(boundary);when(boundaries.project(1L)).thenReturn(boundary);service.setBoundaries(boundaries);var result=service.submit(1L,new NeedsYouPacketService.Submit(List.of()));assertThat(result.errors()).singleElement().asString().contains("Save & Continue does not grant employer upload permission");verify(workflow,never()).save(anyLong(),any());verify(approvals,never()).approve(anyLong(),any());verify(reviews,never()).resolveLocal(anyLong(),anyLong());}
 @Test void repeatedAlreadyApprovedMaterialSaveDoesNotResumeOrResolveUnrelatedProviderWork(){var continuation=mock(com.chengukargbo.careeros.batch.LocalAnswerBatchContinuationService.class);service.setContinuation(continuation);var before=workflow.get(1L);when(workflow.get(1L)).thenReturn(new PreparationWorkflowDtos.RunView(1L,"Employer","Engineer",PreparationWorkflowDtos.WorkflowState.WAITING_FOR_MATERIAL,3,3,0,0,1,0,List.of(),false,false,PreparationWorkflowDtos.NextAction.MATERIAL_UPLOAD_AUTHORIZATION_REQUIRED,List.of(),List.of(),List.of(),before.advanced()));var provider=new HumanReviewService.TaskView(92L,1L,108L,Category.VERIFY_REQUIRED_MATERIAL,"REVIEW","Upload approval","PENDING",HumanReviewService.UPLOAD_AUTHORITY_CONTROL,4L,"LOCAL_MATERIAL");when(reviews.details(1L)).thenReturn(List.of(provider));when(reviews.writingTasks(1L)).thenReturn(List.of(provider));var status=mock(PreparationApprovalDtos.Response.class);when(status.status()).thenReturn(PreparationApprovalDtos.Status.CURRENT);when(approvals.status(1L)).thenReturn(status);var plan=mock(AtsPreparationPlanDtos.Response.class);var summary=mock(AtsPreparationPlanDtos.Summary.class);when(summary.automationReady()).thenReturn(true);when(plan.summary()).thenReturn(summary);when(plans.get(1L)).thenReturn(plan);service.submit(1L,new NeedsYouPacketService.Submit(List.of()));service.submit(1L,new NeedsYouPacketService.Submit(List.of()));verifyNoInteractions(continuation);verify(reviews,never()).resolveLocal(anyLong(),anyLong());verify(approvals,never()).approve(anyLong(),any());}
 @Test void completedMaterialsResolveAndContinueFromDurableTasksEvenWhenProjectionHidesThem(){
  var continuation=mock(com.chengukargbo.careeros.batch.LocalAnswerBatchContinuationService.class);service.setContinuation(continuation);
  var before=workflow.get(1L);var after=new PreparationWorkflowDtos.RunView(1L,"Employer","Engineer",PreparationWorkflowDtos.WorkflowState.PREPARATION_NOT_STARTED,3,3,0,0,0,0,List.of(),false,false,PreparationWorkflowDtos.NextAction.NONE,List.of(),List.of(),List.of(),before.advanced());when(workflow.get(1L)).thenReturn(after);
  when(reviews.details(1L)).thenReturn(List.of());var task=new HumanReviewService.TaskView(91L,1L,108L,Category.VERIFY_REQUIRED_MATERIAL,"REVIEW","Résumé","PENDING",HumanReviewService.RESUME_SELECTION_CONTROL,4L,"LOCAL_MATERIAL");when(reviews.writingTasks(1L)).thenReturn(List.of(task));
  var plan=mock(AtsPreparationPlanDtos.Response.class);var summary=mock(AtsPreparationPlanDtos.Summary.class);when(plan.summary()).thenReturn(summary);when(summary.automationReady()).thenReturn(true);when(plans.get(1L)).thenReturn(plan);when(continuation.resumeForApplication(1L,List.of(108L))).thenReturn("CareerOS resumed your batch");
  var packet=service.submit(1L,new NeedsYouPacketService.Submit(List.of()));verify(reviews).resolveLocal(1L,91L);verify(continuation).resumeForApplication(1L,List.of(108L));assertThat(packet.continuationAccepted()).isTrue();
 }
 private final HumanReviewService reviews=mock(HumanReviewService.class);private final ApplicationPreparationWorkflowService workflow=mock(ApplicationPreparationWorkflowService.class);private final AtsPreparationPlanService plans=mock(AtsPreparationPlanService.class);private final ObservedControlContractService controls=mock(ObservedControlContractService.class);private final QuestionAssistanceService assistance=mock(QuestionAssistanceService.class);private final SourceReferenceService sources=mock(SourceReferenceService.class);private final PreparationApprovalService approvals=mock(PreparationApprovalService.class);
 private final NeedsYouPacketService service=new NeedsYouPacketService(reviews,workflow,plans,controls,assistance,sources,approvals,new ObjectMapper());
 private final String principles="principles",essential="essential";
 @BeforeEach void setup(){
  var requests=List.of(new PreparationWorkflowDtos.HumanRequest(principles,"CUSTOM_WRITTEN_RESPONSE","Which principles resonate?","TEXT",true,"",false),new PreparationWorkflowDtos.HumanRequest(essential,"CONTEXTUAL_DECISION","Can you perform the essential functions?","SINGLE_SELECT",true,"",false));
  when(workflow.get(1L)).thenReturn(new PreparationWorkflowDtos.RunView(1L,"Corporate Tools","Software Engineer",PreparationWorkflowDtos.WorkflowState.WAITING_FOR_USER_INPUT,3,0,0,2,1,0,List.of(),false,false,PreparationWorkflowDtos.NextAction.NONE,requests,List.of(),List.of(),new PreparationWorkflowDtos.Advanced(4L,5L,"a".repeat(64),null)));
  when(reviews.details(1L)).thenReturn(List.of(task(10L,principles,"HUMAN_ONLY_NARRATIVE"),task(11L,essential,"APPLICANT_QUESTION"),task(12L,"HUMAN_COVER_LETTER_PDF","LOCAL_MATERIAL")));
  when(controls.current(1L,principles)).thenReturn(new ObservedControlContractService.Control(principles,"Which principles resonate?","TEXT",true,1,List.of()));
  when(controls.current(1L,essential)).thenReturn(new ObservedControlContractService.Control(essential,"Can you perform the essential functions?","SINGLE_SELECT",true,2,List.of(new ObservedControlContractService.Option("yes-id","Yes","Yes",0),new ObservedControlContractService.Option("no-id","No","No",1))));
  when(assistance.get(eq(1L),anyLong())).thenAnswer(call->new QuestionAssistanceService.Packet(call.getArgument(1),"Question",call.<Long>getArgument(1)==10L?QuestionAssistanceService.Mode.HUMAN_ONLY_NO_AI_ASSISTANCE:QuestionAssistanceService.Mode.FULL_AI_ASSISTANCE,null,null,null,List.of(),List.of(),List.of(),null,false));
  when(sources.get(1L,10L)).thenReturn(refs(10L,"COMPANY_PRINCIPLE"));when(sources.get(1L,11L)).thenReturn(refs(11L,"JOB_FUNCTION"));
  var approval=mock(PreparationApprovalDtos.Response.class);when(approval.status()).thenReturn(PreparationApprovalDtos.Status.NONE);when(approval.approvalId()).thenReturn(null);when(approvals.status(1L)).thenReturn(approval);
 }
 @Test void reconcilesOnePacketWithExplicitKindsExactOptionsAndLocalMaterial(){var packet=service.reconcile(1L);assertThat(packet.items()).extracting(NeedsYouPacketService.Item::kind).containsExactly("HUMAN_ONLY_NARRATIVE","APPLICANT_QUESTION","LOCAL_MATERIAL");assertThat(packet.items().get(1).options()).extracting(ObservedControlContractService.Option::externalOptionId).containsExactly("yes-id","no-id");verify(reviews).reconcileQueue(1L);}
 @org.junit.jupiter.params.ParameterizedTest
 @org.junit.jupiter.params.provider.ValueSource(ints={0,1})
 void knownControlHandbackUsesExistingContinuationOnlyAfterAllFactsAreReviewed(int unresolved){
  var questionReview=mock(QuestionReviewService.class);service.setQuestionReview(questionReview);
  var packet=mock(QuestionReviewService.Packet.class);when(packet.unresolved()).thenReturn(unresolved);when(packet.interactionRequired()).thenReturn(1);when(questionReview.get(1L)).thenReturn(packet);
  var continuation=mock(com.chengukargbo.careeros.batch.LocalAnswerBatchContinuationService.class);service.setContinuation(continuation);
  when(continuation.resumeForApplication(1L,List.of())).thenReturn("Saved scope checked");
  service.reconcile(1L);
  if(unresolved==0){verify(continuation).resumeForApplication(1L,List.of());}else{verifyNoInteractions(continuation);}
  verify(approvals,never()).approve(anyLong(),any());verify(workflow,never()).save(anyLong(),any());
 }
 @Test void periodicSnapshotDoesNotReconcileAcquireResumeOrSave(){var contexts=mock(com.chengukargbo.careeros.generation.JobContextAcquisitionService.class);service.setJobContexts(contexts);var continuation=mock(com.chengukargbo.careeros.batch.LocalAnswerBatchContinuationService.class);service.setContinuation(continuation);assertThat(service.current(1L).items()).hasSize(3);verify(contexts).current(1L);verify(contexts,never()).ensure(anyLong());verify(reviews,never()).reconcileQueue(anyLong());verify(reviews,never()).resolveLocal(anyLong(),anyLong());verify(workflow,never()).save(anyLong(),any());verifyNoInteractions(continuation);}
 @Test void savesExactObservedOptionIdentityAndProviderValue() throws Exception {var plan=mock(AtsPreparationPlanDtos.Response.class);var summary=mock(AtsPreparationPlanDtos.Summary.class);when(plan.summary()).thenReturn(summary);when(summary.automationReady()).thenReturn(false);when(plans.get(1L)).thenReturn(plan);service.submit(1L,new NeedsYouPacketService.Submit(List.of(new NeedsYouPacketService.Answer(11L,essential,null,List.of("yes-id"),false))));var request=ArgumentCaptor.forClass(PreparationWorkflowDtos.SaveResponseRequest.class);verify(workflow).save(eq(1L),request.capture());var stored=new ObjectMapper().readTree(request.getValue().answer());assertThat(stored.path("externalOptionId").asText()).isEqualTo("yes-id");assertThat(stored.path("value").asText()).isEqualTo("Yes");verify(reviews).resolveLocal(1L,11L);}
 @Test void applicantBusinessHoursDecisionLoadsWithoutSupplementaryJobReferences(){
  String id="availability",wording="Are you available to work U.S. business hours (EST–PST)?";var before=workflow.get(1L);
  var request=new PreparationWorkflowDtos.HumanRequest(id,"CONTEXTUAL_DECISION",wording,"SINGLE_SELECT",true,"",false);
  when(workflow.get(1L)).thenReturn(new PreparationWorkflowDtos.RunView(1L,"DevAltus","Senior Full Stack Software Engineer",PreparationWorkflowDtos.WorkflowState.WAITING_FOR_USER_INPUT,1,0,0,1,0,0,List.of(),false,false,PreparationWorkflowDtos.NextAction.NONE,List.of(request),List.of(),List.of(),before.advanced()));
  when(reviews.details(1L)).thenReturn(List.of(task(13L,id,"APPLICANT_QUESTION")));
  when(controls.current(1L,id)).thenReturn(new ObservedControlContractService.Control(id,wording,"SINGLE_SELECT",true,0,List.of(new ObservedControlContractService.Option("yes","Yes","Yes",0),new ObservedControlContractService.Option("no","No","No",1))));
  when(sources.get(1L,13L)).thenReturn(new SourceReferenceService.Packet(1L,13L,wording,false,List.of()));
  var packet=service.current(1L);assertThat(packet.company()).isEqualTo("DevAltus");assertThat(packet.items()).singleElement().satisfies(item->{assertThat(item.question()).isEqualTo(wording);assertThat(item.options()).extracting(ObservedControlContractService.Option::providerValue).containsExactly("Yes","No");assertThat(item.assistance()).isNull();});
  verify(reviews,never()).resolveLocal(anyLong(),anyLong());verify(workflow,never()).save(anyLong(),any());verify(approvals,never()).approve(anyLong(),any());
 }
 @Test void missingEmployerResearchFailsClosed(){when(sources.get(1L,10L)).thenReturn(refs(10L,"RESUME_EMPLOYMENT"));assertThatThrownBy(()->service.reconcile(1L)).hasMessageContaining("Authoritative employer or job support is unavailable");}
 @Test void lastRequiredAnswerResolvesLocalTaskAndAutomaticallyContinuesOwningBatch(){
  var continuation=mock(com.chengukargbo.careeros.batch.LocalAnswerBatchContinuationService.class);service.setContinuation(continuation);
  var task=new HumanReviewService.TaskView(11L,1L,108L,Category.REVIEW_GENERATED_WRITTEN_RESPONSE,"QUESTION","Can you perform the essential functions?","PENDING",essential,4L,"APPLICANT_QUESTION");
  var before=workflow.get(1L);var after=new PreparationWorkflowDtos.RunView(1L,"Employer","Engineer",PreparationWorkflowDtos.WorkflowState.WAITING_FOR_MATERIAL,3,2,0,0,1,0,List.of(),false,false,PreparationWorkflowDtos.NextAction.NONE,List.of(),List.of(),List.of(),before.advanced());
  var saved=new java.util.concurrent.atomic.AtomicBoolean();when(workflow.get(1L)).thenAnswer(call->saved.get()?after:before);
  when(reviews.details(1L)).thenAnswer(call->saved.get()?List.of():List.of(task));
  when(workflow.save(eq(1L),any())).thenAnswer(call->{saved.set(true);return after;});
  var plan=mock(AtsPreparationPlanDtos.Response.class);var summary=mock(AtsPreparationPlanDtos.Summary.class);when(plan.summary()).thenReturn(summary);when(plans.get(1L)).thenReturn(plan);
  when(continuation.resumeForApplication(1L,List.of(108L))).thenReturn("Required questions complete. CareerOS resumed your batch.");
  var packet=service.submit(1L,new NeedsYouPacketService.Submit(List.of(new NeedsYouPacketService.Answer(11L,essential,null,List.of("yes-id"),false))));
  verify(reviews).resolveLocal(1L,11L);verify(continuation).resumeForApplication(1L,List.of(108L));assertThat(packet.questionsComplete()).isTrue();assertThat(packet.continuationMessage()).contains("resumed");assertThat(packet.preparationApprovalId()).isNull();
 }
 @Test void numericNarrativeIsRejectedWithoutSavingOrResolvingTheAnswer(){when(controls.current(1L,principles)).thenReturn(new ObservedControlContractService.Control(principles,"How many years?","NUMBER",true,1,List.of()));var packet=service.submit(1L,new NeedsYouPacketService.Submit(List.of(new NeedsYouPacketService.Answer(10L,principles,"Learned six years ago and used it intermittently",List.of(),false))));assertThat(packet.errors()).singleElement().asString().contains("requires a number");verify(workflow,never()).save(anyLong(),any());verify(reviews,never()).resolveLocal(anyLong(),anyLong());}
 @Test void completedMaterialContinuesWithoutSubmittingAnotherQuestion(){
  var continuation=mock(com.chengukargbo.careeros.batch.LocalAnswerBatchContinuationService.class);service.setContinuation(continuation);
  var material=new HumanReviewService.TaskView(12L,1L,108L,Category.REVIEW_GENERATED_WRITTEN_RESPONSE,"VERIFY_REQUIRED_MATERIAL","Cover letter","PENDING",HumanReviewService.COVER_LETTER_WRITING_CONTROL,4L,"LOCAL_MATERIAL");
  when(reviews.details(1L)).thenReturn(List.of(material));
  when(workflow.get(1L)).thenReturn(new PreparationWorkflowDtos.RunView(1L,"Employer","Engineer",PreparationWorkflowDtos.WorkflowState.WAITING_FOR_MATERIAL,3,2,0,0,1,0,List.of(),false,false,PreparationWorkflowDtos.NextAction.NONE,List.of(),List.of(),List.of(),null));
  var plan=mock(AtsPreparationPlanDtos.Response.class);var summary=mock(AtsPreparationPlanDtos.Summary.class);when(plan.summary()).thenReturn(summary);when(summary.automationReady()).thenReturn(true);when(plans.get(1L)).thenReturn(plan);
  when(continuation.resumeForApplication(1L,List.of(108L))).thenReturn("CareerOS resumed your batch.");
  var packet=service.submit(1L,new NeedsYouPacketService.Submit(List.of()));
  verify(reviews).resolveLocal(1L,12L);verify(continuation).resumeForApplication(1L,List.of(108L));verify(workflow,never()).save(anyLong(),any());assertThat(packet.continuationAccepted()).isTrue();
 }
 @Test void absentMaterialDoesNotResumeAnEmptySubmission(){
  var continuation=mock(com.chengukargbo.careeros.batch.LocalAnswerBatchContinuationService.class);service.setContinuation(continuation);
  var plan=mock(AtsPreparationPlanDtos.Response.class);var summary=mock(AtsPreparationPlanDtos.Summary.class);when(plan.summary()).thenReturn(summary);when(plans.get(1L)).thenReturn(plan);
  var packet=service.submit(1L,new NeedsYouPacketService.Submit(List.of()));
  verifyNoInteractions(continuation);assertThat(packet.continuationAccepted()).isFalse();
 }
 @Test void booleanSelectionsUseCanonicalValuesAndDoNotGenerateNarrativeAssistance(){
  when(controls.current(1L,essential)).thenReturn(new ObservedControlContractService.Control(essential,"Synthetic decision?","BOOLEAN",true,2,List.of(new ObservedControlContractService.Option("true","Yes","Yes",0),new ObservedControlContractService.Option("false","No","No",1))));
  var plan=mock(AtsPreparationPlanDtos.Response.class);var summary=mock(AtsPreparationPlanDtos.Summary.class);when(plan.summary()).thenReturn(summary);when(plans.get(1L)).thenReturn(plan);
  service.current(1L);verify(assistance,never()).get(1L,11L);
  for(String choice:List.of("true","false"))service.submit(1L,new NeedsYouPacketService.Submit(List.of(new NeedsYouPacketService.Answer(11L,essential,null,List.of(choice),false))));
  var request=ArgumentCaptor.forClass(PreparationWorkflowDtos.SaveResponseRequest.class);verify(workflow,times(2)).save(eq(1L),request.capture());assertThat(request.getAllValues()).extracting(PreparationWorkflowDtos.SaveResponseRequest::answer).containsExactly("true","false");
 }
 @org.junit.jupiter.params.ParameterizedTest @org.junit.jupiter.params.provider.ValueSource(booleans={true,false})
 void automaticFactCompletionResumesOnlyAnOwningBatchWithCurrentRecordedEvidence(boolean currentEvidence){
  var before=workflow.get(1L);when(workflow.get(1L)).thenReturn(new PreparationWorkflowDtos.RunView(1L,"Employer","Engineer",PreparationWorkflowDtos.WorkflowState.PREPARATION_NOT_STARTED,1,1,0,0,0,0,List.of(),false,false,PreparationWorkflowDtos.NextAction.NONE,List.of(),List.of(),List.of(),before.advanced()));
  var task=new HumanReviewService.TaskView(91L,1L,108L,Category.REVIEW_GENERATED_WRITTEN_RESPONSE,"QUESTION","Phone","PENDING","name:phone",4L,"APPLICANT_QUESTION");when(reviews.writingTasks(1L)).thenReturn(List.of(task),List.of());when(reviews.details(1L)).thenReturn(List.of());
  var plan=mock(AtsPreparationPlanDtos.Response.class);when(plan.summary()).thenReturn(mock(AtsPreparationPlanDtos.Summary.class));when(plan.snapshotFingerprint()).thenReturn("current");when(plans.get(1L)).thenReturn(plan);when(reviews.currentFactResolution(1L,91L,"current")).thenReturn(currentEvidence);
  var continuation=mock(com.chengukargbo.careeros.batch.LocalAnswerBatchContinuationService.class);service.setContinuation(continuation);service.reconcile(1L);
  if(currentEvidence)verify(continuation).resumeForApplication(1L,List.of(108L));else verifyNoInteractions(continuation);
  verify(approvals,never()).approve(anyLong(),any());verify(workflow,never()).save(anyLong(),any());
 }
 private HumanReviewService.TaskView task(Long id,String external,String kind){return new HumanReviewService.TaskView(id,1L,null,Category.REVIEW_GENERATED_WRITTEN_RESPONSE,"QUESTION",external,"PENDING",external,4L,kind);}
 private SourceReferenceService.Packet refs(Long task,String kind){return new SourceReferenceService.Packet(1L,task,"",false,List.of(new SourceReferenceService.Reference(kind,"Source","Fact","https://example.test",null,"b".repeat(64),null,null,null,null)));}
}

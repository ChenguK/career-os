package com.chengukargbo.careeros.humanreview;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import com.chengukargbo.careeros.applications.ApplicationRepository;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.handoff.HumanActionRequest.Category;
import com.chengukargbo.careeros.preparation.ApplicationPreparationWorkflowService;
import com.chengukargbo.careeros.preparation.LocalPreparationPlanRepository;
import com.chengukargbo.careeros.preparation.PreparationWorkflowDtos;

@ExtendWith(MockitoExtension.class)
class HumanReviewServiceTest {
 @Test void cancelledBatchPreparationTaskIsSupersededWithoutGrantingAuthority(){
  var task=new HumanReviewTask(9L,200L,Category.REVIEW_REQUIRED_FIELDS,"Legacy preparation",HumanReviewService.PREPARATION_APPROVAL_CONTROL,null);
  var owner=mock(AutomationBatch.class);when(owner.getStatus()).thenReturn(AutomationBatch.Status.CANCELLED);when(batches.findById(200L)).thenReturn(Optional.of(owner));
  when(tasks.findByApplicationIdAndStateNotOrderByCreatedAtAsc(9L,HumanReviewTask.State.RESOLVED)).thenReturn(List.of(task));
  var run=mock(PreparationWorkflowDtos.RunView.class);when(workflow.get(9L)).thenReturn(run);
  service.reconcileQueue(9L);assertThat(task.getState()).isEqualTo(HumanReviewTask.State.RESOLVED);verifyNoMoreInteractions(batches);verify(workflow).get(9L);
 }
 @Test void resumeRequirementCreatesALocalTaskAfterTakingTheApplicationLock(){
  var run=mock(PreparationWorkflowDtos.RunView.class);when(run.waitingMaterialCount()).thenReturn(1);when(workflow.get(9L)).thenReturn(run);
  var plans=mock(com.chengukargbo.careeros.preparation.AtsPreparationPlanService.class);var response=mock(com.chengukargbo.careeros.preparation.AtsPreparationPlanDtos.Response.class);var item=mock(com.chengukargbo.careeros.preparation.AtsPreparationPlanDtos.Item.class);
  when(item.required()).thenReturn(true);when(item.inputType()).thenReturn("UPLOAD_RESUME");when(response.items()).thenReturn(List.of(item));when(plans.get(9L)).thenReturn(response);service.setPreparationPlans(plans);when(tasks.save(any())).thenAnswer(c->c.getArgument(0));
  var task=service.reconcileQueue(9L);assertThat(task.externalControlId()).isEqualTo(HumanReviewService.RESUME_SELECTION_CONTROL);assertThat(task.taskKind()).isEqualTo("LOCAL_MATERIAL");var order=inOrder(applications,tasks);order.verify(applications).lockForMaterialSelectionById(9L);order.verify(tasks,atLeastOnce()).findByApplicationIdAndStateNotOrderByCreatedAtAsc(9L,HumanReviewTask.State.RESOLVED);
 }
 @Test void writingGenerationIsNotProjectedAsActionableHumanWork(){var task=new HumanReviewTask(9L,4L,Category.REVIEW_GENERATED_WRITTEN_RESPONSE,"Generic question",null,null);when(tasks.findByApplicationIdAndStateNotOrderByCreatedAtAsc(9L,HumanReviewTask.State.RESOLVED)).thenReturn(List.of(task));var boundaries=mock(com.chengukargbo.careeros.preparation.PreparationNextBoundaryService.class);when(boundaries.currentWork(9L)).thenReturn(new com.chengukargbo.careeros.preparation.PreparationNextBoundaryService.Boundary("WRITING_GENERATION","REVIEW","COVER_LETTER_GENERATION_PENDING","Draft needed","CAREEROS",false,"Preparing cover letter",null,"CONTINUE"));service.setBoundaries(boundaries);assertThat(service.details(9L)).isEmpty();assertThat(service.summary(9L)).isEqualTo(HumanReviewService.Summary.empty());assertThat(task.getState()).isEqualTo(HumanReviewTask.State.PENDING);}
 @Test void humanAuthoredCoverLetterDoesNotCreateAnAiWritingTask(){var local=mock(LocalPreparationPlanRepository.class);var plan=mock(com.chengukargbo.careeros.preparation.LocalPreparationPlan.class);when(plan.getJson()).thenReturn("NEEDS_USER_AUTHORED_MATERIAL");when(local.findFirstByApplicationIdOrderByIdDesc(9L)).thenReturn(Optional.of(plan));service=new HumanReviewService(tasks,batches,applications,workflow,local);var run=mock(PreparationWorkflowDtos.RunView.class);when(run.waitingMaterialCount()).thenReturn(1);when(run.advanced()).thenReturn(new PreparationWorkflowDtos.Advanced(3L,4L,"fingerprint",null));when(workflow.get(9L)).thenReturn(run);var plans=mock(com.chengukargbo.careeros.preparation.AtsPreparationPlanService.class);var response=mock(com.chengukargbo.careeros.preparation.AtsPreparationPlanDtos.Response.class);var item=mock(com.chengukargbo.careeros.preparation.AtsPreparationPlanDtos.Item.class);when(item.required()).thenReturn(true);when(item.inputType()).thenReturn("UPLOAD_COVER_LETTER");when(response.items()).thenReturn(List.of(item));when(plans.get(9L)).thenReturn(response);service.setPreparationPlans(plans);when(tasks.save(any())).thenAnswer(call->call.getArgument(0));assertThat(service.reconcileQueue(9L).externalControlId()).isEqualTo("HUMAN_COVER_LETTER_PDF");verify(tasks,times(1)).save(any());}
 @Test void immutableActiveQueueProjectsQuestionsAndSupersedesGenericPlaceholder(){
  var placeholder=new HumanReviewTask(9L,4L,Category.REVIEW_GENERATED_WRITTEN_RESPONSE,"Application questions require human review",null,null);
  var run=mock(PreparationWorkflowDtos.RunView.class);
  var request=mock(PreparationWorkflowDtos.HumanRequest.class);
  when(request.requirementId()).thenReturn("phone");when(request.question()).thenReturn("Phone");
  when(run.state()).thenReturn(PreparationWorkflowDtos.WorkflowState.WAITING_FOR_USER_INPUT);when(run.humanRequests()).thenReturn(List.of(request));
  when(workflow.get(9L)).thenReturn(run);
  when(tasks.findByApplicationIdAndStateNotOrderByCreatedAtAsc(9L,HumanReviewTask.State.RESOLVED)).thenReturn(List.of(placeholder));
  when(tasks.findFirstByApplicationIdOrderByCreatedAtDescIdDesc(9L)).thenReturn(Optional.of(placeholder));
  when(tasks.save(any(HumanReviewTask.class))).thenAnswer(invocation->invocation.getArgument(0));
  var projected=service.reconcileQueue(9L);
  assertThat(projected.externalControlId()).isEqualTo("phone");assertThat(projected.batchId()).isEqualTo(4L);
  assertThat(placeholder.getState()).isEqualTo(HumanReviewTask.State.RESOLVED);
 }
 @Mock HumanReviewTaskRepository tasks; @Mock AutomationBatchRepository batches; @Mock ApplicationRepository applications;@Mock ApplicationPreparationWorkflowService workflow;@Mock HumanInterventionRecoveryOperationRepository recoveries;
 HumanReviewService service; @BeforeEach void setup(){var app=mock(com.chengukargbo.careeros.applications.Application.class);lenient().when(app.getStatus()).thenReturn(com.chengukargbo.careeros.applications.ApplicationStatus.SAVED);lenient().when(applications.findById(anyLong())).thenReturn(Optional.of(app));service=new HumanReviewService(tasks,batches,applications,workflow);service.setRecoveries(recoveries);}
 @Test void summaryUsesQuestionCaptchaReviewManualPriorityAndExposesEveryTaskCount(){var manual=new HumanReviewTask(7L,null,Category.PROVIDER_MANUAL_ACTION,"manual",null,null);var captcha=new HumanReviewTask(7L,null,Category.COMPLETE_HUMAN_CHALLENGE,"captcha",null,null);var question=new HumanReviewTask(7L,null,Category.REVIEW_GENERATED_WRITTEN_RESPONSE,"question",null,null);when(tasks.findByApplicationIdAndStateNotOrderByCreatedAtAsc(7L,HumanReviewTask.State.RESOLVED)).thenReturn(List.of(manual,captcha,question));assertThat(service.summary(7L)).isEqualTo(new HumanReviewService.Summary("QUESTION","question",3));assertThat(service.details(7L)).hasSize(3);}
 @Test void continueAloneCannotResolveFinalReviewAndFailureReturnsItToQueue(){var task=new HumanReviewTask(8L,null,Category.FINAL_APPLICATION_REVIEW,"review",null,null);task.start();when(tasks.findById(2L)).thenReturn(Optional.of(task));assertThatThrownBy(()->service.handBack(8L,2L,true,false)).isInstanceOf(BusinessValidationException.class);assertThat(service.technicalFailure(8L,2L).state()).isEqualTo("PENDING");var ready=mock(PreparationWorkflowDtos.RunView.class);when(ready.state()).thenReturn(PreparationWorkflowDtos.WorkflowState.READY_FOR_SUBMISSION);when(workflow.completeReview(8L)).thenReturn(ready);when(workflow.get(8L)).thenReturn(ready);when(tasks.findByApplicationIdAndStateNotOrderByCreatedAtAsc(8L,HumanReviewTask.State.RESOLVED)).thenReturn(List.of());assertThat(service.handBack(8L,2L,true,true).outcome()).isEqualTo("HUMAN_REVIEW_COMPLETE");}
 @Test void completedQuestionAdvancesToFinalReviewInTheSameQueue(){var question=new HumanReviewTask(9L,4L,Category.REVIEW_GENERATED_WRITTEN_RESPONSE,"question",null,33L);question.start();var review=new HumanReviewTask(9L,4L,Category.FINAL_APPLICATION_REVIEW,"review",null,33L);when(tasks.findById(3L)).thenReturn(Optional.of(question));var ready=mock(PreparationWorkflowDtos.RunView.class);when(ready.state()).thenReturn(PreparationWorkflowDtos.WorkflowState.READY_FOR_REVIEW);when(workflow.get(9L)).thenReturn(ready);when(tasks.save(any(HumanReviewTask.class))).thenReturn(review);when(tasks.findByApplicationIdAndStateNotOrderByCreatedAtAsc(9L,HumanReviewTask.State.RESOLVED)).thenReturn(List.of(),List.of(review));var transition=service.handBack(9L,3L,true,false);assertThat(transition.outcome()).isEqualTo("NEXT_HUMAN_TASK");assertThat(transition.nextTask().compactStatus()).isEqualTo("REVIEW");assertThat(question.getState()).isEqualTo(HumanReviewTask.State.RESOLVED);}
 @Test void successfulRecoverySuppressesItsEntireStaleCaptchaPredecessorChain(){
  HumanReviewTask first=mock(HumanReviewTask.class),second=mock(HumanReviewTask.class),third=mock(HumanReviewTask.class);when(first.getId()).thenReturn(410L);when(second.getId()).thenReturn(531L);when(third.getId()).thenReturn(567L);
  var one=mock(HumanInterventionRecoveryOperation.class);when(one.getState()).thenReturn(HumanInterventionRecoveryOperation.State.WAITING_FOR_HUMAN);when(one.getSourceHumanReviewTaskId()).thenReturn(410L);when(one.getResultingHumanReviewTaskId()).thenReturn(531L);
  var fifteen=mock(HumanInterventionRecoveryOperation.class);when(fifteen.getState()).thenReturn(HumanInterventionRecoveryOperation.State.WAITING_FOR_HUMAN);when(fifteen.getSourceHumanReviewTaskId()).thenReturn(531L);when(fifteen.getResultingHumanReviewTaskId()).thenReturn(567L);
  var twentyFour=mock(HumanInterventionRecoveryOperation.class);when(twentyFour.getState()).thenReturn(HumanInterventionRecoveryOperation.State.COMPLETED);when(twentyFour.getSourceHumanReviewTaskId()).thenReturn(567L);when(twentyFour.getResultingHumanReviewTaskId()).thenReturn(604L);
  when(tasks.findByApplicationIdAndStateNotOrderByCreatedAtAsc(2517L,HumanReviewTask.State.RESOLVED)).thenReturn(List.of(first,second,third));when(recoveries.findByApplicationIdOrderByIdAsc(2517L)).thenReturn(List.of(one,fifteen,twentyFour));
  assertThat(service.summary(2517L)).isEqualTo(HumanReviewService.Summary.empty());assertThat(service.details(2517L)).isEmpty();
 }
 @Test void currentPreparationApprovalPreventsCompletedCoverTaskFromBeingRecreated(){
  LocalPreparationPlanRepository plans=mock(LocalPreparationPlanRepository.class);
  service=new HumanReviewService(tasks,batches,applications,workflow,plans);
  var run=mock(PreparationWorkflowDtos.RunView.class);var advanced=new PreparationWorkflowDtos.Advanced(2907L,2678L,"fingerprint",2601L);
  when(run.state()).thenReturn(PreparationWorkflowDtos.WorkflowState.PREPARING);when(run.advanced()).thenReturn(advanced);when(workflow.get(2517L)).thenReturn(run);
  when(tasks.findByApplicationIdAndStateNotOrderByCreatedAtAsc(2517L,HumanReviewTask.State.RESOLVED)).thenReturn(List.of());
  when(tasks.findFirstByApplicationIdOrderByCreatedAtDescIdDesc(2517L)).thenReturn(Optional.empty());
  assertThat(service.reconcileQueue(2517L)).isNull();verify(tasks,never()).save(any(HumanReviewTask.class));verifyNoInteractions(plans);
 }
}

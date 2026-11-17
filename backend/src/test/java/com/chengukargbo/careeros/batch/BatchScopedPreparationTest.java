package com.chengukargbo.careeros.batch;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.lang.reflect.Field;
import java.util.*;
import org.junit.jupiter.api.Test;
import com.chengukargbo.careeros.applications.*;
import com.chengukargbo.careeros.automation.*;
import com.chengukargbo.careeros.automation.AutomationEnums.State;
import com.chengukargbo.careeros.humanreview.*;
import com.chengukargbo.careeros.preparation.ApplicationPreparationWorkflowService;
import com.chengukargbo.careeros.jobs.JobOpportunity;

class BatchScopedPreparationTest {
 final AutomationBatchRepository batches=mock(AutomationBatchRepository.class);
 final ApplicationBatchItemRepository items=mock(ApplicationBatchItemRepository.class);
 final ApplicationBatchEventRepository events=mock(ApplicationBatchEventRepository.class);
 final ApplicationRepository applications=mock(ApplicationRepository.class);
 final ApplicationAutomationService automation=mock(ApplicationAutomationService.class);
 final HumanReviewService humans=mock(HumanReviewService.class);
 final ApplicationPreparationWorkflowService preparation=mock(ApplicationPreparationWorkflowService.class);
 final ApplicationBatchService service=new ApplicationBatchService(batches,items,events,applications,automation,humans,preparation);
 final List<ApplicationBatchItem> ordered=new ArrayList<>();
 final List<ApplicationBatchEvent> journal=new ArrayList<>();
 final AutomationBatch batch=new AutomationBatch();
 final Map<Long,State> states=new HashMap<>();
 BatchScopedPreparationTest() throws Exception {
  id(batch,300L);batch.start();when(batches.findById(300L)).thenReturn(Optional.of(batch));
  when(items.lockBatch(300L)).thenReturn(ordered);when(items.findByBatchIdOrderByQueueOrder(300L)).thenReturn(ordered);
  when(events.findByBatchIdOrderByOccurredAtAscIdAsc(300L)).thenAnswer(i->List.copyOf(journal));
  when(events.save(any())).thenAnswer(i->{journal.add(i.getArgument(0));return i.getArgument(0);});
 }
 @Test void dateConflictBlocksPreviewAndIsRevalidatedBeforeAClaim()throws Exception{
  var app=app(2L,"https://fixture.example/jobs/2");
  when(humans.summary(2L)).thenReturn(HumanReviewService.Summary.empty());
  assertThat(service.preview(List.of(2L)).eligible()).isEqualTo(1);
  when(app.getApplicationDate()).thenReturn(java.time.LocalDate.of(2026,8,9));
  var preview=service.preview(List.of(2L));
  assertThat(preview.blockedBeforeProvider()).isEqualTo(1);
  assertThat(preview.issues().getFirst().reasons()).anyMatch(reason->reason.contains("Date Applied"));
  assertThat(service.claimNext(300L)).isNull();
  assertThat(ordered.getFirst().getResultCode()).isEqualTo("APPLICATION_DATE_CONFLICT");
  verify(automation,never()).approvePrep(anyLong());
 }
 @Test void olderFullExecutionConsentDoesNotBecomeDelegatedWriting()throws Exception{
  app(2L,"https://fixture.example/old-writing");var item=ordered.getFirst();item.claim("token",java.time.OffsetDateTime.now().plusMinutes(5));
  journal.add(new ApplicationBatchEvent(300L,null,"BATCH_SUBMISSION_AUTHORIZED","Original full execution, without writing delegation"));
  var owned=mock(com.chengukargbo.careeros.preparation.PreparationOwnedWorkService.class);service.setOwnedWork(owned);
  service.prepareOwnedWriting(300L,item.getId(),new ApplicationBatchService.FieldAuthorityRequest("token"));
  verify(owned).prepare(2L);verify(owned,never()).prepareDelegated(anyLong(),any(),any());
  assertThat(journal).noneMatch(e->"BATCH_WRITING_DELEGATED".equals(e.getEventType()));
 }
 @Test void expiredClaimStopsBeforeAnyWriting()throws Exception{
  app(2L,"https://fixture.example/expired-writing");var item=ordered.getFirst();item.claim("token",java.time.OffsetDateTime.now().minusSeconds(1));
  journal.add(new ApplicationBatchEvent(300L,null,"BATCH_SUBMISSION_AUTHORIZED","Scope"));journal.add(new ApplicationBatchEvent(300L,null,"BATCH_WRITING_DELEGATED","Explicit delegation"));
  var owned=mock(com.chengukargbo.careeros.preparation.PreparationOwnedWorkService.class);service.setOwnedWork(owned);
  assertThatThrownBy(()->service.prepareOwnedWriting(300L,item.getId(),new ApplicationBatchService.FieldAuthorityRequest("token"))).hasMessageContaining("Current application execution claim");verifyNoInteractions(owned);
 }
 @Test void authorizedBatchContinuesFourPeersPastMissingUrlWithoutSubmissionAuthority()throws Exception{
  journal.add(new ApplicationBatchEvent(300L,null,"BATCH_PREPARATION_AUTHORIZED","Scoped preparation only"));
  app(1L,null);for(long n=2;n<=5;n++)app(n,"https://employer.example/jobs/"+n);
  for(long n=2;n<=5;n++){
   var claim=service.claimNext(300L);assertThat(claim.item().applicationId()).isEqualTo(n);
   service.report(300L,claim.item().id(),new ApplicationBatchDtos.ReportRequest(claim.claimToken(),ApplicationBatchItem.State.WAITING_FOR_HUMAN,ApplicationBatchItem.CompactReason.QUESTION,"QUESTION_HUMAN_REVIEW_REQUIRED","Applicant decision needed",null));
   verify(automation).approvePrep(n);
  }
  assertThat(batch.getStatus()).isEqualTo(AutomationBatch.Status.PAUSED);
  assertThat(ordered.getFirst().getResultCode()).isEqualTo("APPLICATION_URL_REQUIRED");
  verify(automation,never()).approvePrep(1L);verify(automation,never()).approveSubmit(anyLong());
  verify(humans,never()).queuePreparationApproval(anyLong(),anyLong());
  assertThat(ordered).allMatch(i->i.getState()==ApplicationBatchItem.State.WAITING_FOR_HUMAN);
 }
 @Test void preparationConsentCannotBeReplayedAfterItWasConsumed()throws Exception{
  app(2L,"https://employer.example/jobs/2");journal.add(new ApplicationBatchEvent(300L,null,"BATCH_PREPARATION_AUTHORIZED","Scoped"));
  journal.add(new ApplicationBatchEvent(300L,2L,"ITEM_PREPARATION_AUTHORIZED","Previously consumed"));
  when(automation.findExistingState(2L)).thenReturn(State.NOT_APPROVED);
  assertThat(service.claimNext(300L)).isNull();verify(automation,never()).approvePrep(anyLong());
  verify(humans).queuePreparationApproval(2L,300L);
 }
 @Test void closedApplicationIsSkippedWithoutDeletingOrContactingEmployer()throws Exception{
  var app=app(1L,"https://employer.example/jobs/1");when(app.getStatus()).thenReturn(ApplicationStatus.CLOSED);
  assertThat(service.claimNext(300L)).isNull();assertThat(ordered.getFirst().getResultCode()).isEqualTo("JOB_CLOSED");
  verify(applications,never()).delete(any());verify(automation,never()).approvePrep(anyLong());verify(automation,never()).approveSubmit(anyLong());
 }
 @Test void approvedFieldsBindCurrentPlanOnceAndRequireTheLiveClaim()throws Exception{
  journal.add(new ApplicationBatchEvent(300L,null,"BATCH_PREPARATION_AUTHORIZED","Scoped"));app(2L,"https://employer.example/job/2");var claim=service.claimNext(300L);
  var plans=mock(com.chengukargbo.careeros.preparation.AtsPreparationPlanService.class);var approvals=mock(com.chengukargbo.careeros.preparation.PreparationApprovalService.class);service.preparationAuthority(plans,approvals);
  var plan=mock(com.chengukargbo.careeros.preparation.AtsPreparationPlanDtos.Response.class);var summary=mock(com.chengukargbo.careeros.preparation.AtsPreparationPlanDtos.Summary.class);when(plan.summary()).thenReturn(summary);when(summary.automationReady()).thenReturn(true);
  var field=mock(com.chengukargbo.careeros.preparation.AtsPreparationPlanDtos.Item.class);when(field.kind()).thenReturn(com.chengukargbo.careeros.preparation.AtsPreparationPlanDtos.ItemKind.QUESTION);when(field.status()).thenReturn(com.chengukargbo.careeros.preparation.AtsPreparationPlanDtos.ItemStatus.READY);when(plan.items()).thenReturn(List.of(field));when(plans.get(2L)).thenReturn(plan);
  var response=mock(com.chengukargbo.careeros.preparation.PreparationApprovalDtos.Response.class);when(response.currentPlanHash()).thenReturn("a".repeat(64));when(response.approvedPlanHash()).thenReturn("a".repeat(64));when(response.sessionId()).thenReturn(10L);when(response.approvalId()).thenReturn(20L);when(approvals.status(2L)).thenReturn(response);when(approvals.approve(eq(2L),any())).thenReturn(response);
  assertThatThrownBy(()->service.approvedFields(300L,2L,new ApplicationBatchService.FieldAuthorityRequest("foreign"))).hasMessageContaining("claim");
  var authority=service.approvedFields(300L,2L,new ApplicationBatchService.FieldAuthorityRequest(claim.claimToken()));assertThat(authority.sessionId()).isEqualTo(10L);assertThat(authority.preparationApprovalId()).isEqualTo(20L);
  assertThat(service.approvedFields(300L,2L,new ApplicationBatchService.FieldAuthorityRequest(claim.claimToken()))).isNull();verify(approvals,times(1)).approve(eq(2L),any());verify(automation,never()).approveSubmit(anyLong());
 }
 @Test void existingBrowserOwnershipSkipsOnlyThatApplicationWithoutGrantingNewAuthority()throws Exception{journal.add(new ApplicationBatchEvent(300L,null,"BATCH_PREPARATION_AUTHORIZED","Scoped"));app(2L,"https://employer.example/active");app(3L,"https://employer.example/next");var jdbc=mock(org.springframework.jdbc.core.JdbcTemplate.class);service.setTrackingJdbc(jdbc);when(jdbc.queryForObject(contains("supervised_browser_sessions"),eq(Boolean.class),eq(2L),eq(2L),eq(2L))).thenReturn(true);assertThat(service.claimNext(300L).item().applicationId()).isEqualTo(3L);assertThat(ordered.getFirst().getResultCode()).isEqualTo("APPLICATION_ALREADY_ACTIVE");verify(automation,never()).approvePrep(2L);verify(automation).approvePrep(3L);}

 @Test void fullExecutionRequiresSubmissionScopeAndCannotLeakToForeignClaim()throws Exception{
  journal.add(new ApplicationBatchEvent(300L,null,"BATCH_PREPARATION_AUTHORIZED","Legacy preparation"));app(2L,"https://fixture.invalid/job");var claim=service.claimNext(300L);
  var roots=mock(com.chengukargbo.careeros.preparation.ApplicationExecutionOperationService.class);service.fullExecutions(roots);
  assertThat(service.executeApproved(300L,2L,new ApplicationBatchService.FieldAuthorityRequest(claim.claimToken())).covered()).isFalse();
  assertThatThrownBy(()->service.executeApproved(300L,2L,new ApplicationBatchService.FieldAuthorityRequest("foreign"))).hasMessageContaining("claim");verifyNoInteractions(roots);
 }
 @Test void expiredBatchConsentCannotMintAnyOperation()throws Exception{
  journal.add(new ApplicationBatchEvent(300L,null,"BATCH_PREPARATION_AUTHORIZED","Preparation"));var consent=new ApplicationBatchEvent(300L,null,"BATCH_SUBMISSION_AUTHORIZED","Full execution");var time=ApplicationBatchEvent.class.getDeclaredField("occurredAt");time.setAccessible(true);journal.add(consent);
  app(2L,"https://fixture.invalid/job");var claim=service.claimNext(300L);time.set(consent,java.time.OffsetDateTime.now().minusHours(25));var roots=mock(com.chengukargbo.careeros.preparation.ApplicationExecutionOperationService.class);service.fullExecutions(roots);
  var result=service.executeApproved(300L,2L,new ApplicationBatchService.FieldAuthorityRequest(claim.claimToken()));assertThat(result.covered()).isTrue();assertThat(result.blockers()).anyMatch(v->v.contains("expired"));verifyNoInteractions(roots);
 }
 @Test void aNewBatchCannotAdoptAnOldUncertainExecution()throws Exception{
  journal.add(new ApplicationBatchEvent(300L,null,"BATCH_PREPARATION_AUTHORIZED","Prep"));journal.add(new ApplicationBatchEvent(300L,null,"BATCH_SUBMISSION_AUTHORIZED","Full"));app(2L,"https://fixture.invalid/job");var claim=service.claimNext(300L);
  var roots=mock(com.chengukargbo.careeros.preparation.ApplicationExecutionOperationService.class);service.fullExecutions(roots);when(roots.latest(2L)).thenReturn(new com.chengukargbo.careeros.preparation.ApplicationExecutionOperationService.Operation(UUID.randomUUID(),"INDETERMINATE","Unknown",java.time.OffsetDateTime.now(),false,false,null));
  var result=service.executeApproved(300L,2L,new ApplicationBatchService.FieldAuthorityRequest(claim.claimToken()));assertThat(result.operationId()).isNull();assertThat(result.blockers()).anyMatch(v->v.contains("cannot adopt"));verify(roots,never()).authorize(anyLong(),any());
 }
 @Test void dispatchedExecutionIsProcessingRatherThanAwaitingAnotherApproval()throws Exception{
  journal.add(new ApplicationBatchEvent(300L,null,"BATCH_PREPARATION_AUTHORIZED","Prep"));app(2L,"https://fixture.invalid/job");var claim=service.claimNext(300L);service.report(300L,2L,new ApplicationBatchDtos.ReportRequest(claim.claimToken(),ApplicationBatchItem.State.READY_FOR_SUBMISSION,null,"APPLICATION_EXECUTION_DISPATCHED","Processing",null));assertThat(batch.getStatus()).isEqualTo(AutomationBatch.Status.RUNNING);assertThat(service.claimNext(300L)).isNull();assertThat(batch.getStatus()).isEqualTo(AutomationBatch.Status.RUNNING);verify(humans,never()).queuePreparationApproval(anyLong(),anyLong());
 }
 Application app(Long key,String url)throws Exception{
  var app=mock(Application.class);var job=mock(JobOpportunity.class);when(app.getId()).thenReturn(key);when(app.getStatus()).thenReturn(ApplicationStatus.SAVED);when(app.getJobOpportunity()).thenReturn(job);when(job.getApplicationUrl()).thenReturn(url);when(applications.findById(key)).thenReturn(Optional.of(app));when(humans.summary(key)).thenReturn(HumanReviewService.Summary.empty());when(humans.executionExceptions(key)).thenReturn(HumanReviewService.Summary.empty());states.put(key,State.NOT_APPROVED);when(automation.findExistingState(key)).thenAnswer(i->states.get(key));when(automation.approvePrep(key)).thenAnswer(i->{states.put(key,State.APPROVED_FOR_PREP);return null;});var item=new ApplicationBatchItem(300L,key,ordered.size()+1);id(item,key);ordered.add(item);when(items.findByIdAndBatchId(key,300L)).thenReturn(Optional.of(item));return app;
 }
 static void id(Object o,Long key)throws Exception{Field f=o.getClass().getDeclaredField("id");f.setAccessible(true);f.set(o,key);}
}

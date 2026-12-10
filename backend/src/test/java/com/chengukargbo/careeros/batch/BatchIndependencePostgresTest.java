package com.chengukargbo.careeros.batch;

import static org.assertj.core.api.Assertions.*;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.test.context.transaction.TestTransaction;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import com.chengukargbo.careeros.automation.ApplicationAutomationService;
import com.chengukargbo.careeros.applications.ApplicationTrackerService;

@SpringBootTest @Transactional
class BatchIndependencePostgresTest {
 @org.springframework.test.context.bean.override.mockito.MockitoBean com.chengukargbo.careeros.batch.ApplicationBatchProcessorService processors;
 @Autowired com.chengukargbo.careeros.preparation.PreparationAuthorityService eligibility;
 @Autowired JdbcTemplate jdbc;
 @Autowired jakarta.persistence.EntityManager entities;
 @Autowired ApplicationBatchService batches;
 @Autowired ApplicationAutomationService automation;
 @Autowired ApplicationTrackerService tracker;
 @Autowired com.chengukargbo.careeros.humanreview.HumanReviewService humans;
 @Autowired com.chengukargbo.careeros.jobs.JobOpportunityService jobs;
 @Autowired com.chengukargbo.careeros.humanreview.SupervisedBrowserSessionService lifecycles;
 @org.junit.jupiter.params.ParameterizedTest
 @org.junit.jupiter.params.provider.ValueSource(booleans={false,true})
 void retainedInspectionDoesNotDuplicateTasksOrBlockPeers(boolean handbackBeforeReport){
  assertThat(jdbc.queryForObject("select current_database()",String.class)).startsWith("career_os_dry_run_");
  Long app=application("https://fixture.example/inspection"),peer=application("https://fixture.example/peer");
  var batch=batches.create(List.of(app,peer),true);
  batches.start(batch.id());
  var claim=batches.claimNext(batch.id());
  assertThat(claim.item().applicationId()).isEqualTo(app);
  Long target=jdbc.queryForObject("insert into application_form_targets(application_id,normalized_form_url,identity_source,last_confirmed_at,created_at,updated_at) values(?,'https://fixture.example/inspection','USER',now(),now(),now()) returning id",Long.class,app);
  Long session=jdbc.queryForObject("insert into application_preparation_sessions(application_id,form_target_id,state,started_at,last_progress_at,created_at,updated_at) values(?,?,'OPENING',now(),now(),now(),now()) returning id",Long.class,app,target);
  jdbc.update("insert into observation_worker_launches(session_id) values(?)",session);
  var retained=lifecycles.retainObservation(app,session,"VERIFICATION");
  lifecycles.requireController(retained.sessionId(),app);lifecycles.controllerPresence(retained.sessionId(),app);lifecycles.claimControllerLaunch(retained.sessionId(),app);lifecycles.state(retained.sessionId(),"WAITING_FOR_HUMAN");
  if(handbackBeforeReport){
   var command=lifecycles.command(retained.sessionId(),"HAND_BACK",app,retained.taskId());
   lifecycles.state(retained.sessionId(),"REVALIDATING");
   lifecycles.acknowledge(retained.sessionId(),command.commandVersion());
   jdbc.update("insert into form_observation_snapshots(form_target_id,preparation_session_id,sequence_number,snapshot_fingerprint,observed_at,created_at) values(?,?,1,repeat('c',64),now(),now())",target,session);
   lifecycles.completeObservation(retained.sessionId(),app,session);
  }
  batches.report(batch.id(),claim.item().id(),new ApplicationBatchDtos.ReportRequest(claim.claimToken(),ApplicationBatchItem.State.WAITING_FOR_HUMAN,ApplicationBatchItem.CompactReason.MANUAL,"INSPECTION_ASSISTANCE_REQUIRED","Complete employer verification",null));
  entities.flush();
  assertThat(jdbc.queryForObject("select state from application_batch_items where id=?",String.class,claim.item().id())).isEqualTo(handbackBeforeReport?"QUEUED":"WAITING_FOR_HUMAN");
  assertThat(jdbc.queryForObject("select count(*) from application_human_review_tasks where application_id=? and external_control_id like 'CAREEROS_READ_ONLY_INSPECTION:INITIAL_OBSERVATION_%'",Integer.class,app)).isEqualTo(1);
  if(!handbackBeforeReport)assertThat(batches.claimNext(batch.id()).item().applicationId()).isEqualTo(peer);
  assertThat(jdbc.queryForObject("select count(*) from submission_authorizations where application_id=?",Integer.class,app)).isZero();
 }
 @Test void routineFinalReviewReusesCurrentConsentOnceWithoutAnotherApprovalOrDispatch(){
  Long app=application("https://fixture.example/routine");var batch=batches.create(List.of(app),true,true,true);batches.start(batch.id());var claim=batches.claimNext(batch.id());assertThat(claim).isNotNull();
  batches.report(batch.id(),claim.item().id(),new ApplicationBatchDtos.ReportRequest(claim.claimToken(),ApplicationBatchItem.State.WAITING_FOR_HUMAN,ApplicationBatchItem.CompactReason.REVIEW,"FINAL_REVIEW_REQUIRED","Internal preparation finished",null));
  assertThat(jdbc.queryForObject("select state from application_batch_items where id=?",String.class,claim.item().id())).isEqualTo("QUEUED");
  assertThat(jdbc.queryForObject("select count(*) from application_batch_events where batch_id=? and event_type='BATCH_SUBMISSION_AUTHORIZED'",Integer.class,batch.id())).isEqualTo(1);
  var next=batches.claimNext(batch.id());assertThat(next).isNotNull();assertThat(next.item().id()).isEqualTo(claim.item().id());
  batches.report(batch.id(),next.item().id(),new ApplicationBatchDtos.ReportRequest(next.claimToken(),ApplicationBatchItem.State.WAITING_FOR_HUMAN,ApplicationBatchItem.CompactReason.REVIEW,"FINAL_REVIEW_REQUIRED","Internal preparation made no further progress",null));
  assertThat(jdbc.queryForObject("select state from application_batch_items where id=?",String.class,claim.item().id())).isEqualTo("WAITING_FOR_HUMAN");
  assertThat(jdbc.queryForObject("select count(*) from submission_authorizations where application_id=?",Integer.class,app)).isZero();
 }
 @Test void concurrentNewRunsForOneApplicationEstablishOnlyOneOwner() throws Exception {
  assertThat(jdbc.queryForObject("select current_database()",String.class)).startsWith("career_os_dry_run_");
  long app=application("https://fixture.example/concurrent-start");
  TestTransaction.flagForCommit();
  TestTransaction.end();
  var ready=new CountDownLatch(2);
  var start=new CountDownLatch(1);
  var threads=Executors.newFixedThreadPool(2);
  Callable<String> request=()->{
   ready.countDown();
   if(!start.await(5,TimeUnit.SECONDS))throw new IllegalStateException("Concurrent request did not start");
   try{
    var batch=batches.create(List.of(app),true,true,true);
    return batches.start(batch.id()).state();
   }catch(com.chengukargbo.careeros.common.exception.BusinessValidationException error){
    return error.getMessage();
   }
  };
  try{
   var first=threads.submit(request);
   var second=threads.submit(request);
   assertThat(ready.await(5,TimeUnit.SECONDS)).isTrue();
   start.countDown();
   assertThat(List.of(first.get(15,TimeUnit.SECONDS),second.get(15,TimeUnit.SECONDS)))
    .containsExactlyInAnyOrder("RUNNING","Application already belongs to an unfinished batch; continue its existing work");
   assertThat(jdbc.queryForObject("select count(*) from application_batch_items where application_id=?",Integer.class,app)).isEqualTo(1);
  }finally{
   threads.shutdownNow();
   try{
    for(long id:jdbc.queryForList("select batch_id from application_batch_items where application_id=?",Long.class,app))
     batches.cancel(id);
   }finally{
    TestTransaction.start();
   }
  }
 }
 @Test void failedProcessorLaunchTerminalizesOnlyUntouchedItems(){
  assertThat(jdbc.queryForObject("select current_database()",String.class)).startsWith("career_os_dry_run_");
  long app=application("https://fixture.example/failed-dispatch");
  var batch=batches.create(List.of(app),true);
  batches.start(batch.id());
  batches.recordProcessorLaunchFailure(batch.id(),901L);
  var result=batches.get(batch.id());
  assertThat(result.state()).isEqualTo("COMPLETED");
  assertThat(result.items()).singleElement().satisfies(item->{
   assertThat(item.state()).isEqualTo("FAILED");
   assertThat(item.resultCode()).isEqualTo("PROCESSOR_LAUNCH_FAILED");
  });
  assertThat(batches.create(List.of(app),true).id()).isNotEqualTo(batch.id());
 }
 @Test void replayedStartKeepsTheSameClaimAndDoesNotRestartACompletedBatch(){
  assertThat(jdbc.queryForObject("select current_database()",String.class)).startsWith("career_os_dry_run_");
  var batch=batches.create(List.of(application("https://fixture.example/repeated-start")),true);
  assertThat(batches.start(batch.id()).state()).isEqualTo("RUNNING");
  var claim=batches.claimNext(batch.id());
  assertThat(claim).isNotNull();
  assertThat(batches.start(batch.id()).state()).isEqualTo("RUNNING");
  batches.report(batch.id(),claim.item().id(),new ApplicationBatchDtos.ReportRequest(
   claim.claimToken(),ApplicationBatchItem.State.FAILED,null,"FIXTURE_STOP","Synthetic pre-submission failure",null));
  assertThat(batches.start(batch.id()).state()).isEqualTo("COMPLETED");
  assertThat(jdbc.queryForObject("select count(*) from application_batch_events where batch_id=? and event_type='BATCH_STARTED'",Integer.class,batch.id())).isEqualTo(1);
 }
 @Test void scopedConsentMissingLinkFourPeersAndIndependentBatchUseRealServices(){
  assertThat(jdbc.queryForObject("select current_database()",String.class)).startsWith("career_os_dry_run_");
  var ids=new ArrayList<Long>();ids.add(application(null));for(int n=0;n<4;n++)ids.add(application("https://fixture.example/job/"+UUID.randomUUID()));
  var batch=batches.create(ids,true);batches.start(batch.id());
  for(int n=1;n<ids.size();n++){
   var claim=batches.claimNext(batch.id());assertThat(claim.item().applicationId()).isEqualTo(ids.get(n));
   assertThat(automation.findExistingState(ids.get(n)).name()).isEqualTo("APPROVED_FOR_PREP");
   batches.report(batch.id(),claim.item().id(),new ApplicationBatchDtos.ReportRequest(claim.claimToken(),ApplicationBatchItem.State.WAITING_FOR_HUMAN,ApplicationBatchItem.CompactReason.CAPTCHA,"CAPTCHA_REQUIRED","Synthetic applicant challenge",null));
  }
  assertThat(batches.get(batch.id()).state()).isEqualTo("PAUSED");
  assertThat(tracker.needsYouQueue()).anyMatch(row->Objects.equals(row.applicationId(),ids.getFirst())&&row.nextBoundary().kind().equals("APPLICATION_LINK"));
  assertThat(jdbc.queryForObject("select count(*) from application_batch_events where batch_id=? and event_type='ITEM_PREPARATION_AUTHORIZED'",Integer.class,batch.id())).isEqualTo(4);
  var next=batches.create(List.of(application("https://fixture.example/independent")),true);batches.start(next.id());assertThat(batches.claimNext(next.id())).isNotNull();
  var linkTask=humans.queue(ids.getFirst(),null,com.chengukargbo.careeros.handoff.HumanActionRequest.Category.REVIEW_REQUIRED_FIELDS,"Verify listing identity","CAREEROS_APPLICATION_LINK",null);
  Long jobId=jdbc.queryForObject("select job_opportunity_id from applications where id=?",Long.class,ids.getFirst());var job=jobs.findById(jobId);
  jobs.update(jobId,new com.chengukargbo.careeros.jobs.dto.JobOpportunityRequest(job.companyId(),job.positionTitle(),job.department(),job.location(),job.remoteType(),job.employmentType(),job.salaryMin(),job.salaryMax(),job.salaryCurrency(),job.salaryNotes(),"https://fixture.example/corrected",job.source(),job.datePosted(),job.closingDate(),job.priority(),job.matchScore(),job.jobDescription(),job.notes()));
  assertThat(humans.details(ids.getFirst())).noneMatch(task->task.id().equals(linkTask.id()));
  entities.flush();entities.clear();
  batches.resume(batch.id());assertThat(batches.claimNext(batch.id()).item().applicationId()).isEqualTo(ids.getFirst());
  assertThat(batches.get(next.id()).state()).isEqualTo("RUNNING");assertThat(batches.get(batch.id()).state()).isEqualTo("RUNNING");
  assertThat(jdbc.queryForObject("select count(*) from applications where id=?",Integer.class,ids.getFirst())).isEqualTo(1);
  assertThat(jdbc.queryForObject("select count(*) from application_batch_events where batch_id=? and event_type='ITEM_REQUEUED'",Integer.class,batch.id())).isEqualTo(1);
  assertThatThrownBy(()->batches.create(List.of(ids.getFirst()),true)).hasMessageContaining("unfinished batch");
  assertThat(jdbc.queryForObject("select count(*) from submission_authorizations where application_id in ("+ids.stream().map(Object::toString).collect(java.util.stream.Collectors.joining(","))+")",Integer.class)).isZero();
 }
 @Test void explicitResumeConsentRequeuesLegacyApprovalsWithoutRewritingEarlierEvents(){
  assertThat(jdbc.queryForObject("select current_database()",String.class)).startsWith("career_os_dry_run_");var ids=java.util.stream.IntStream.range(0,4).mapToObj(i->application("https://fixture.example/legacy/"+UUID.randomUUID())).toList();var old=batches.create(ids);batches.start(old.id());assertThat(batches.claimNext(old.id())).isNull();
  var original=jdbc.queryForList("select id,event_type,safe_message,occurred_at from application_batch_events where batch_id=? order by id",old.id());
  assertThat(jdbc.queryForObject("select count(*) from application_human_review_tasks where batch_id=? and state<>'RESOLVED'",Integer.class,old.id())).isEqualTo(4);
  batches.acceptPreparationScope(old.id());batches.resume(old.id());
  assertThat(jdbc.queryForObject("select count(*) from application_human_review_tasks where batch_id=? and state<>'RESOLVED'",Integer.class,old.id())).isZero();
  assertThat(jdbc.queryForList("select id,event_type,safe_message,occurred_at from application_batch_events where batch_id=? order by id",old.id()).subList(0,original.size())).isEqualTo(original);
  assertThat(batches.claimNext(old.id()).item().applicationId()).isEqualTo(ids.getFirst());assertThat(jdbc.queryForObject("select count(*) from submission_authorizations where application_id=?",Integer.class,ids.getFirst())).isZero();
 }
 @Test void eligibilityConflictSkipsOnlyItsApplicationBeforePreparation(){
  assertThat(jdbc.queryForObject("select current_database()",String.class)).startsWith("career_os_dry_run_");
  Long conflict=application("https://fixture.example/eligibility/"+UUID.randomUUID()),peer=application("https://fixture.example/eligible/"+UUID.randomUUID());
  jdbc.update("update job_opportunities set job_description='In-office availability: 5 days/week in our New York or San Francisco office.' where id=(select job_opportunity_id from applications where id=?)",conflict);entities.clear();eligibility.confirmRemoteConstraint(conflict);
  var batch=batches.create(List.of(conflict,peer),true);batches.start(batch.id());var claim=batches.claimNext(batch.id());assertThat(claim.item().applicationId()).isEqualTo(peer);
  var item=batches.get(batch.id()).items().stream().filter(i->i.applicationId().equals(conflict)).findFirst().orElseThrow();assertThat(item.state()).isEqualTo("SKIPPED");assertThat(item.resultCode()).isEqualTo("JOB_ELIGIBILITY_CONFLICT");
  assertThat(jdbc.queryForObject("select count(*) from application_batch_events where batch_id=? and batch_item_id=? and event_type='ITEM_PREPARATION_AUTHORIZED'",Long.class,batch.id(),item.id())).isZero();
  assertThat(jdbc.queryForObject("select count(*) from application_execution_operations where application_id=?",Long.class,conflict)).isZero();
 }
 @Test void missingContextCanBeRecoveredBeforeAnyEligibilityDecisionOrMutation(){
  assertThat(jdbc.queryForObject("select current_database()",String.class)).startsWith("career_os_dry_run_");
  Long app=application("https://fixture.example/context/"+UUID.randomUUID());eligibility.confirmRemoteConstraint(app);
  assertThat(eligibility.constraint(app).state()).isEqualTo("REQUIREMENTS_UNAVAILABLE");assertThat(humans.summary(app).pendingCount()).isZero();
  var batch=batches.create(List.of(app),true);batches.start(batch.id());assertThat(batches.claimNext(batch.id()).item().applicationId()).isEqualTo(app);
  assertThatThrownBy(()->eligibility.requireEligible(app)).hasMessageContaining("verified job requirements");assertThat(jdbc.queryForObject("select count(*) from application_execution_operations where application_id=?",Long.class,app)).isZero();
 }
 @Test void cancelledPrePreparationOwnerCanBeReleasedWithoutAuthorityOrHistoryLoss(){
  Long app=application("https://fixture.example/stale/"+UUID.randomUUID());
  var old=batches.create(List.of(app));batches.start(old.id());assertThat(batches.claimNext(old.id())).isNull();batches.cancel(old.id());
  var original=jdbc.queryForList("select id,event_type,safe_message,occurred_at from application_batch_events where batch_id=? order by id",old.id());
  var task=jdbc.queryForMap("select id,explanation,created_at from application_human_review_tasks where application_id=?",app);
  assertThat(tracker.findByJobOpportunityId(jdbc.queryForObject("select job_opportunity_id from applications where id=?",Long.class,app)).nextBoundary().action().kind()).isEqualTo("START");
  assertThat(batches.releaseObsoleteOwnership(app)).isEqualTo(1);
  assertThat(batches.releaseObsoleteOwnership(app)).isZero();entities.flush();
  assertThat(batches.get(old.id()).state()).isEqualTo("CANCELLED");
  assertThat(batches.get(old.id()).items().getFirst().state()).isEqualTo("SKIPPED");
  assertThat(jdbc.queryForList("select id,event_type,safe_message,occurred_at from application_batch_events where batch_id=? order by id",old.id()).subList(0,original.size())).isEqualTo(original);
  assertThat(jdbc.queryForMap("select id,explanation,created_at from application_human_review_tasks where id=?",task.get("id"))).isEqualTo(task);
  assertThat(jdbc.queryForObject("select state from application_human_review_tasks where id=?",String.class,task.get("id"))).isEqualTo("RESOLVED");
  assertThat(jdbc.queryForObject("select count(*) from human_intervention_events where human_review_task_id=? and event_type='TASK_SUPERSEDED'",Integer.class,task.get("id"))).isEqualTo(1);
  assertThat(jdbc.queryForObject("select count(*) from application_batch_events where batch_id=? and event_type like '%AUTHORIZED'",Integer.class,old.id())).isZero();
  assertThat(jdbc.queryForObject("select status from applications where id=?",String.class,app)).isEqualTo("SAVED");
  assertThat(batches.create(List.of(app),true,true).id()).isNotEqualTo(old.id());
 }
 @Test void activeOwnerIsNeverReleasedAsStale(){
  Long app=application("https://fixture.example/active/"+UUID.randomUUID());var owner=batches.create(List.of(app));
  assertThat(batches.releaseObsoleteOwnership(app)).isZero();
  assertThat(tracker.findByJobOpportunityId(jdbc.queryForObject("select job_opportunity_id from applications where id=?",Long.class,app)).nextBoundary().action().kind()).isEqualTo("CONTINUE");
  assertThatThrownBy(()->batches.create(List.of(app),true,true)).hasMessageContaining("unfinished batch");
  assertThat(batches.get(owner.id()).items().getFirst().state()).isEqualTo("QUEUED");
 }
 @Test void terminalLifecycleSupersedesOldTasksOnceWithoutRewritingEvidence(){
  Long app=application("https://fixture.example/terminal/"+UUID.randomUUID());
  var task=humans.queue(app,null,com.chengukargbo.careeros.handoff.HumanActionRequest.Category.VERIFY_REQUIRED_MATERIAL,"Historical cover letter request","CAREEROS_COVER_LETTER_WRITING",null);entities.flush();
  jdbc.update("update applications set status='REJECTED' where id=?",app);entities.clear();
  var original=jdbc.queryForMap("select id,explanation,created_at from application_human_review_tasks where id=?",task.id());
  assertThat(humans.classifyLegacy(app)).singleElement().satisfies(c->assertThat(c.category()).isEqualTo("A"));
  assertThat(humans.supersedeObsoleteTasks(app)).isEqualTo(1);assertThat(humans.supersedeObsoleteTasks(app)).isZero();entities.flush();
  assertThat(jdbc.queryForMap("select id,explanation,created_at from application_human_review_tasks where id=?",task.id())).isEqualTo(original);
  assertThat(jdbc.queryForObject("select count(*) from human_intervention_events where human_review_task_id=? and event_type='TASK_SUPERSEDED'",Integer.class,task.id())).isEqualTo(1);
  assertThat(jdbc.queryForObject("select status from applications where id=?",String.class,app)).isEqualTo("REJECTED");
 }
 Long application(String url){Long company=jdbc.queryForObject("insert into companies(name) values(?) returning id",Long.class,"Synthetic batch "+UUID.randomUUID());Long job=jdbc.queryForObject("insert into job_opportunities(company_id,position_title,remote_type,salary_currency,priority,application_url,created_at,updated_at) values(?,'Synthetic batch role','REMOTE','USD',3,?,now(),now()) returning id",Long.class,company,url);return jdbc.queryForObject("insert into applications(job_opportunity_id,status,cover_letter_needed,created_at,updated_at) values(?,'SAVED',false,now(),now()) returning id",Long.class,job);}
}

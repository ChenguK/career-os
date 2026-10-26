package com.chengukargbo.careeros.batch;

import static org.assertj.core.api.Assertions.*;
import java.util.*;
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
 @Test void eligibilityConflictPausesOnlyItsApplicationBeforePreparation(){
  assertThat(jdbc.queryForObject("select current_database()",String.class)).startsWith("career_os_dry_run_");
  Long conflict=application("https://fixture.example/eligibility/"+UUID.randomUUID()),peer=application("https://fixture.example/eligible/"+UUID.randomUUID());
  jdbc.update("update job_opportunities set job_description='In-office availability: 5 days/week in our New York or San Francisco office.' where id=(select job_opportunity_id from applications where id=?)",conflict);entities.clear();eligibility.confirmRemoteConstraint(conflict);
  var batch=batches.create(List.of(conflict,peer),true);batches.start(batch.id());var claim=batches.claimNext(batch.id());assertThat(claim.item().applicationId()).isEqualTo(peer);
  var item=batches.get(batch.id()).items().stream().filter(i->i.applicationId().equals(conflict)).findFirst().orElseThrow();assertThat(item.state()).isEqualTo("WAITING_FOR_HUMAN");assertThat(item.resultCode()).isEqualTo("JOB_ELIGIBILITY_CONFLICT");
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
 Long application(String url){Long company=jdbc.queryForObject("insert into companies(name) values(?) returning id",Long.class,"Synthetic batch "+UUID.randomUUID());Long job=jdbc.queryForObject("insert into job_opportunities(company_id,position_title,remote_type,salary_currency,priority,application_url,created_at,updated_at) values(?,'Synthetic batch role','REMOTE','USD',3,?,now(),now()) returning id",Long.class,company,url);return jdbc.queryForObject("insert into applications(job_opportunity_id,status,cover_letter_needed,created_at,updated_at) values(?,'SAVED',false,now(),now()) returning id",Long.class,job);}
}

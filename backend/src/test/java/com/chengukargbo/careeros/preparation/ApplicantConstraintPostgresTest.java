package com.chengukargbo.careeros.preparation;
import static org.assertj.core.api.Assertions.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
@SpringBootTest @Transactional
class ApplicantConstraintPostgresTest {
 @Autowired com.chengukargbo.careeros.generation.ApplicationGenerationContextService contexts;
 @Autowired com.chengukargbo.careeros.applications.ApplicationRepository applications;
 @Autowired com.chengukargbo.careeros.writing.WritingWorkspaceService writing;
 @Autowired com.chengukargbo.careeros.intelligence.WritingIntelligenceService intelligence;
 @Autowired com.chengukargbo.careeros.applications.lock.ApplicationLockService locks;
 @Autowired ProviderUploadOperationService uploads;@Autowired ApplicationExecutionOperationService execution;
 @Autowired PreparationAuthorityService authority;@Autowired JdbcTemplate jdbc;@Autowired jakarta.persistence.EntityManager entities;
 @Autowired com.chengukargbo.careeros.humanreview.HumanReviewTaskRepository reviewTasks;
 @Autowired com.chengukargbo.careeros.humanreview.AutomationBatchRepository batchOwners;
 @Test void cancelledLegacyConsentIsSupersededWithAuditButNoAuthorityOrCompletionReceipt(){
  Long app=jdbc.queryForObject("select min(id) from applications where id not in (7,9354)",Long.class);
  var owner=new com.chengukargbo.careeros.humanreview.AutomationBatch();owner.cancel();batchOwners.saveAndFlush(owner);
  var task=reviewTasks.saveAndFlush(new com.chengukargbo.careeros.humanreview.HumanReviewTask(app,owner.getId(),com.chengukargbo.careeros.handoff.HumanActionRequest.Category.REVIEW_REQUIRED_FIELDS,"Original historical preparation-only request",com.chengukargbo.careeros.humanreview.HumanReviewService.PREPARATION_APPROVAL_CONTROL,null));
  jdbc.update("insert into human_intervention_events(human_review_task_id,event_type,resulting_intervention_state,reason_code,safe_metadata_json) values(?,'LEGACY_FIXTURE','PENDING_USER','ORIGINAL','{}'::jsonb)",task.getId());
  long operations=jdbc.queryForObject("select count(*) from application_execution_operations",Long.class);
  var workflow=org.mockito.Mockito.mock(ApplicationPreparationWorkflowService.class);org.mockito.Mockito.when(workflow.get(app)).thenReturn(org.mockito.Mockito.mock(PreparationWorkflowDtos.RunView.class));
  var service=new com.chengukargbo.careeros.humanreview.HumanReviewService(reviewTasks,batchOwners,applications,workflow);org.springframework.test.util.ReflectionTestUtils.invokeMethod(service,"setJdbc",jdbc);
  service.reconcileQueue(app);service.reconcileQueue(app);entities.flush();
  assertThat(task.getState()).isEqualTo(com.chengukargbo.careeros.humanreview.HumanReviewTask.State.RESOLVED);
  assertThat(task.getExplanation()).isEqualTo("Original historical preparation-only request");
  assertThat(jdbc.queryForObject("select count(*) from human_intervention_events where human_review_task_id=? and event_type='LEGACY_FIXTURE'",Long.class,task.getId())).isEqualTo(1);
  assertThat(jdbc.queryForObject("select count(*) from human_intervention_events where human_review_task_id=? and event_type='TASK_SUPERSEDED'",Long.class,task.getId())).isEqualTo(1);
  assertThat(service.completion(app,task.getId()).completed()).isFalse();
  assertThat(jdbc.queryForObject("select count(*) from application_execution_operations",Long.class)).isEqualTo(operations);
 }
 @Test void explicitAppConstraintReusesTaskJournalAndOverrideGrantsNoExecutionAuthority(){
  assertThat(jdbc.queryForObject("select current_database()",String.class)).isEqualTo("career_os_dry_run_continuation_repair");
  Long app=jdbc.queryForObject("select min(id) from applications where id not in (7,9354)",Long.class);
  Long other=jdbc.queryForObject("select max(id) from applications where id<>?",Long.class,app);
  officeJob(app);
  long authorizations=jdbc.queryForObject("select count(*) from application_execution_operations",Long.class);
  assertThat(authority.constraint(app).blocked()).isFalse();
  authority.confirmRemoteConstraint(app);authority.confirmRemoteConstraint(app);
  assertThat(authority.constraint(app).blocked()).isTrue();
  assertThatThrownBy(()->authority.requireEligible(app)).hasMessageContaining("remote");
  assertThat(authority.constraint(other).blocked()).isFalse();
  assertThat(jdbc.queryForObject("select count(*) from human_intervention_events e join application_human_review_tasks t on t.id=e.human_review_task_id where t.application_id=? and event_type='APPLICANT_CONSTRAINT_DECISION'",Long.class,app)).isEqualTo(1);
  assertThat(authority.decideConstraint(app,"OVERRIDE_THIS_APPLICATION").blocked()).isFalse();
  assertThat(jdbc.queryForObject("select count(*) from application_execution_operations",Long.class)).isEqualTo(authorizations);
  assertThat(jdbc.queryForObject("select count(*) from application_human_review_tasks where application_id=? and external_control_id='CAREEROS_JOB_ELIGIBILITY'",Long.class,app)).isEqualTo(1);
 }
 @Test void explicitSkipArchivesWithoutDeletingTheApplicationOrGrantingAuthority(){
  assertThat(jdbc.queryForObject("select current_database()",String.class)).isEqualTo("career_os_dry_run_continuation_repair");
  Long app=jdbc.queryForObject("select min(id) from applications where id not in (7,9354)",Long.class);
  officeJob(app);
  long operations=jdbc.queryForObject("select count(*) from application_execution_operations",Long.class);
  authority.confirmRemoteConstraint(app);authority.decideConstraint(app,"SKIP");entities.flush();
  assertThat(jdbc.queryForObject("select lock_state from application_locks where application_id=?",String.class,app)).isEqualTo("ARCHIVED");
  assertThat(jdbc.queryForObject("select count(*) from applications where id=?",Long.class,app)).isEqualTo(1);
  assertThat(jdbc.queryForObject("select count(*) from application_execution_operations",Long.class)).isEqualTo(operations);
  assertThatThrownBy(()->authority.requireEligible(app)).hasMessageContaining("archived");
  locks.restore(app,"Controlled restore");entities.flush();assertThat(authority.constraint(app).blocked()).isTrue();
 }

 private void officeJob(Long app){jdbc.update("update job_opportunities set job_description='In-office availability: 5 days/week in our New York or San Francisco office.',remote_type='UNKNOWN' where id=(select job_opportunity_id from applications where id=?)",app);entities.flush();entities.clear();}
 @Test void recoveredRequirementsReevaluateWithoutRewritingPreparationAndBlockAllMutation(){
  assertThat(jdbc.queryForObject("select current_database()",String.class)).startsWith("career_os_dry_run_");
  Long app=jdbc.queryForObject("select min(id) from applications where id not in (7,9354)",Long.class);
  String url="https://fixture.example/"+java.util.UUID.randomUUID();
  jdbc.update("update job_opportunities set job_description=null,remote_type='UNKNOWN',application_url=? where id=(select job_opportunity_id from applications where id=?)",url,app);jdbc.update("delete from job_context_observations where application_id=?",app);entities.clear();
  authority.confirmRemoteConstraint(app);assertThat(authority.constraint(app).state()).isEqualTo("REQUIREMENTS_UNAVAILABLE");
  var before=jdbc.queryForList("select id,state,checkpoint_snapshot_hash from application_preparation_sessions where application_id=? order by id",app);
  String title=applications.findWithJobOpportunityById(app).orElseThrow().getJobOpportunity().getPositionTitle();
  contexts.recordOfficial(app,new com.chengukargbo.careeros.generation.OfficialJobPostingSource.Posting(url,url,title,"Responsibilities\nBuild verified fixture software.\nRequirements\nIn-office availability: 5 days/week in our New York or San Francisco office."));
  var assessment=authority.constraint(app);assertThat(assessment.state()).isEqualTo("CONFLICT");assertThat(assessment.requirements()).contains("In-office availability: 5 days/week in our New York or San Francisco office.");
  authority.evaluate(app);authority.evaluate(app);assertThat(jdbc.queryForObject("select count(*) from human_intervention_events e join application_human_review_tasks t on t.id=e.human_review_task_id where t.application_id=? and e.event_type='JOB_ELIGIBILITY_EVALUATED'",Long.class,app)).isEqualTo(1);
  long calls=jdbc.queryForObject("select count(*) from writing_intelligence_steps",Long.class),operations=jdbc.queryForObject("select count(*) from application_execution_operations",Long.class);
  assertThatThrownBy(()->intelligence.coverLetter(app,"Cover letter",null)).isInstanceOf(PreparationAuthorityService.EligibilityConflict.class);
  assertThatThrownBy(()->writing.approve(app,-1L,-1L)).isInstanceOf(PreparationAuthorityService.EligibilityConflict.class);
  assertThatThrownBy(()->uploads.prepareSelectedDocuments(app,java.util.List.of())).isInstanceOf(PreparationAuthorityService.EligibilityConflict.class);
  assertThatThrownBy(()->execution.requireCurrent(app,java.util.UUID.randomUUID())).isInstanceOf(PreparationAuthorityService.EligibilityConflict.class);
  assertThat(jdbc.queryForObject("select count(*) from writing_intelligence_steps",Long.class)).isEqualTo(calls);assertThat(jdbc.queryForObject("select count(*) from application_execution_operations",Long.class)).isEqualTo(operations);
  assertThat(jdbc.queryForList("select id,state,checkpoint_snapshot_hash from application_preparation_sessions where application_id=? order by id",app)).isEqualTo(before);
 }
 @Test void promotingSameRemoteRuleToSearchScopePreservesExistingJobException(){
  Long app=jdbc.queryForObject("select min(id) from applications where id not in (7,9354)",Long.class);officeJob(app);
  authority.confirmRemoteConstraint(app);authority.decideConstraint(app,"OVERRIDE_THIS_APPLICATION");
  assertThat(authority.constraint(app).state()).isEqualTo("APPLICATION_EXCEPTION");authority.confirmRemoteForJobSearch(app);
  assertThat(authority.constraint(app).state()).isEqualTo("APPLICATION_EXCEPTION");assertThat(authority.constraint(app).blocked()).isFalse();
 }
 @Test void exceptionExpiresWhenVerifiedRequirementsChangeAndCannotChangeGlobalPreference(){
  Long app=jdbc.queryForObject("select min(id) from applications where id not in (7,9354)",Long.class);officeJob(app);String profile=jdbc.queryForObject("select md5(row_to_json(p)::text) from applicant_profiles p where profile_key='PRIMARY'",String.class);
  authority.confirmRemoteConstraint(app);var first=authority.constraint(app);authority.decideConstraint(app,"OVERRIDE_THIS_APPLICATION",first.version());assertThat(authority.constraint(app).state()).isEqualTo("APPLICATION_EXCEPTION");
  jdbc.update("update job_opportunities set job_description=job_description||' Required onsite management meetings.' where id=(select job_opportunity_id from applications where id=?)",app);entities.clear();
  assertThat(authority.constraint(app).blocked()).isTrue();assertThatThrownBy(()->authority.decideConstraint(app,"OVERRIDE_THIS_APPLICATION",first.version())).hasMessageContaining("changed");assertThat(jdbc.queryForObject("select md5(row_to_json(p)::text) from applicant_profiles p where profile_key='PRIMARY'",String.class)).isEqualTo(profile);
 }
 @Test void explicitSearchWideRuleGatesOtherApplicationsButAnExceptionStaysLocal(){
  assertThat(jdbc.queryForObject("select current_database()",String.class)).startsWith("career_os_dry_run_");
  Long source=jdbc.queryForObject("select min(id) from applications where id not in (7,9354)",Long.class),other=jdbc.queryForObject("select max(id) from applications where id not in (7,9354,?)",Long.class,source);
  officeJob(source);officeJob(other);String profile=jdbc.queryForObject("select md5(row_to_json(p)::text) from applicant_profiles p where profile_key='PRIMARY'",String.class);
  authority.confirmRemoteForJobSearch(source);authority.confirmRemoteForJobSearch(source);
  assertThat(authority.constraint(other).blocked()).isTrue();authority.evaluate(other);var current=authority.constraint(other);
  authority.decideConstraint(other,"OVERRIDE_THIS_APPLICATION",current.version());assertThat(authority.constraint(other).blocked()).isFalse();assertThat(authority.constraint(source).blocked()).isTrue();
  assertThat(jdbc.queryForObject("select count(*) from human_intervention_events where event_type='APPLICANT_CONSTRAINT_DECISION' and safe_metadata_json->>'scope'='JOB_SEARCH'",Long.class)).isEqualTo(1);
  assertThat(jdbc.queryForObject("select md5(row_to_json(p)::text) from applicant_profiles p where profile_key='PRIMARY'",String.class)).isEqualTo(profile);
 }
 @Test void preferenceAloneDoesNotCreateAHardBlockOrApplicantTask(){
  Long app=jdbc.queryForObject("select min(id) from applications where id not in (7,9354)",Long.class);officeJob(app);
  long tasksBefore=jdbc.queryForObject("select count(*) from application_human_review_tasks",Long.class);assertThat(authority.evaluate(app).blocked()).isFalse();assertThat(authority.constraint(app).state()).isEqualTo("NO_ESTABLISHED_HARD_CONSTRAINT");assertThat(jdbc.queryForObject("select count(*) from application_human_review_tasks",Long.class)).isEqualTo(tasksBefore);
 }
}

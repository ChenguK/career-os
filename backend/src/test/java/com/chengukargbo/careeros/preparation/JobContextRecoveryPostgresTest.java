package com.chengukargbo.careeros.preparation;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.test.web.servlet.MockMvc;
import com.chengukargbo.careeros.generation.*;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.preparation.ObservationDtos.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT) @AutoConfigureMockMvc @Transactional
class JobContextRecoveryPostgresTest {
 @org.springframework.boot.test.web.server.LocalServerPort int port;
 @org.springframework.test.context.bean.override.mockito.MockitoBean com.chengukargbo.careeros.batch.ApplicationBatchProcessorService processor;
 @org.springframework.test.context.bean.override.mockito.MockitoBean ObservationWorkerLaunchService worker;
 @Autowired jakarta.persistence.EntityManager entityManager;
 @Autowired JdbcTemplate jdbc;@Autowired JobContextAcquisitionService contexts;@Autowired PreparationWorkerService preparation;
 @Autowired MockMvc mvc;@Autowired com.chengukargbo.careeros.batch.ApplicationBatchService batches;
 Long app,job,session,snapshot,batch;String fingerprint;String url="https://job-boards.greenhouse.io/fixture/jobs/12345";
 @BeforeEach void fixture(){
  assertThat(jdbc.queryForObject("select current_database()",String.class)).startsWith("career_os_dry_run_");
  Long company=jdbc.queryForObject("insert into companies(name) values(?) returning id",Long.class,"Synthetic context recovery "+UUID.randomUUID());
  job=jdbc.queryForObject("insert into job_opportunities(company_id,position_title,remote_type,salary_currency,priority,application_url,created_at,updated_at) values(?,'Synthetic retry','REMOTE','USD',3,?,now(),now()) returning id",Long.class,company,url);
  app=jdbc.queryForObject("insert into applications(job_opportunity_id,status,cover_letter_needed,created_at,updated_at) values(?,'SAVED',false,now(),now()) returning id",Long.class,job);
  jdbc.update("insert into application_locks(application_id,lock_state,changed_at,reason,created_at,updated_at) values(?,'NOT_SUBMITTED',now(),'fixture',now(),now())",app);
  jdbc.update("insert into application_automation(application_id,state,submission_mode,ats_type,approved_for_prep_at,created_at,updated_at) values(?,'APPROVED_FOR_PREP','PREPARE_ONLY','GREENHOUSE',now(),now(),now())",app);
  Long target=jdbc.queryForObject("insert into application_form_targets(application_id,normalized_form_url,identity_source,last_confirmed_at,created_at,updated_at) values(?,?,'USER',now(),now(),now()) returning id",Long.class,app,url);
  session=jdbc.queryForObject("insert into application_preparation_sessions(application_id,form_target_id,state,started_at,last_progress_at,created_at,updated_at) values(?,?,'COLLECTING_QUESTIONS',now(),now(),now(),now()) returning id",Long.class,app,target);
  var observed=preparation.observations(app,session,new SnapshotInput(new FormIdentityInput(url,"12345","greenhouse:12345"),List.of(new QuestionInput("id:availability","What is your availability?",com.chengukargbo.careeros.questions.QuestionEnums.AnswerType.TEXT,true,"application",0,List.of())),List.of()));
  snapshot=observed.id();fingerprint=observed.fingerprint();
  batch=batches.create(List.of(app),true,true).id();batches.start(batch);
  var claim=batches.claimNext(batch);
  batches.report(batch,claim.item().id(),new com.chengukargbo.careeros.batch.ApplicationBatchDtos.ReportRequest(claim.claimToken(),com.chengukargbo.careeros.batch.ApplicationBatchItem.State.FAILED,null,"APPLICATION_WORKFLOW_FAILED","Current job context is required",null));
  doAnswer(call->{var c=contexts.browserContext(app);contexts.saveBrowserContext(app,new JobContextAcquisitionService.BrowserResult(c.sessionId(),c.snapshotId(),c.snapshotFingerprint(),posting()));return null;}).when(worker).captureContext(app,session);
  entityManager.flush();
 }
 OfficialJobPostingSource.Posting posting(){return new OfficialJobPostingSource.Posting(url,url,"Synthetic retry","Responsibilities: Build reliable software and collaborate with the team. Qualifications: TypeScript and React experience. ".repeat(3));}
 @Test void savedObservationRecoversIntoActionableQuestionsWithoutDuplicateOperations()throws Exception{
  mvc.perform(get("/api/applications/{id}/preparation/next-boundary",app)).andExpect(status().isOk()).andExpect(jsonPath("kind").value("JOB_CONTEXT_CAPTURE"));
  mvc.perform(post("/api/applications/{id}/preparation/next-boundary/continue-context",app)).andExpect(status().isOk()).andExpect(jsonPath("kind").value("APPLICATION_QUESTIONS"));
  assertThat(contexts.current(app).state()).isEqualTo("AVAILABLE");assertThat(contexts.browserContext(app).snapshotId()).isEqualTo(snapshot);
  assertThat(jdbc.queryForObject("select count(*) from application_preparation_sessions where application_id=?",Integer.class,app)).isEqualTo(1);
  assertThat(jdbc.queryForObject("select count(*) from form_observation_snapshots where preparation_session_id=?",Integer.class,session)).isEqualTo(1);
  assertThat(jdbc.queryForObject("select count(*) from application_execution_operations where application_id=?",Integer.class,app)).isZero();
  assertThat(jdbc.queryForObject("select count(*) from provider_upload_operations where application_id=?",Integer.class,app)).isZero();
  assertThat(jdbc.queryForObject("select count(*) from submission_authorizations where application_id=?",Integer.class,app)).isZero();
  assertThat(jdbc.queryForObject("select count(*) from application_batch_events where batch_id=? and safe_message='Current job context is required'",Integer.class,batch)).isEqualTo(1);
  assertThat(jdbc.queryForObject("select count(*) from application_human_review_tasks where application_id=? and state<>'RESOLVED'",Integer.class,app)).isPositive();
 }
 @Test void headedEditorContinuesTheSavedCheckpoint()throws Exception{
  org.springframework.test.context.transaction.TestTransaction.flagForCommit();org.springframework.test.context.transaction.TestTransaction.end();
  java.nio.file.Path root=java.nio.file.Path.of(System.getProperty("user.dir")).toAbsolutePath().getParent();
  var process=new ProcessBuilder(System.getenv().getOrDefault("CAREEROS_WORKER_NODE","node"),root.resolve("scripts/unified-editor-e2e.mjs").toString(),Integer.toString(port),app.toString(),job.toString(),"context").directory(root.toFile()).redirectError(ProcessBuilder.Redirect.INHERIT).start();
  try{assertThat(process.waitFor(90,java.util.concurrent.TimeUnit.SECONDS)).isTrue();String output=new String(process.getInputStream().readAllBytes());assertThat(process.exitValue()).as(output).isZero();assertThat(output).contains("VERIFIED_SAVED_OBSERVATION_CONTEXT_RECOVERY");
   assertThat(jdbc.queryForObject("select count(*) from form_observation_snapshots where preparation_session_id=?",Integer.class,session)).isEqualTo(1);
   assertThat(jdbc.queryForObject("select count(*) from application_batch_items where application_id=?",Integer.class,app)).isEqualTo(1);
   assertThat(jdbc.queryForObject("select count(*) from application_execution_operations where application_id=?",Integer.class,app)).isZero();
  }finally{process.destroyForcibly();jdbc.update("update automation_batches set status='CANCELLED' where id=?",batch);if(!org.springframework.test.context.transaction.TestTransaction.isActive())org.springframework.test.context.transaction.TestTransaction.start();}
 }
 @Test void validApplicantDescriptionIsReusedWithoutBrowserCapture()throws Exception{
  jdbc.update("update job_opportunities set job_description=? where id=?",posting().text(),job);entityManager.clear();
  mvc.perform(post("/api/applications/{id}/preparation/next-boundary/continue-context",app)).andExpect(status().isOk()).andExpect(jsonPath("kind").value("APPLICATION_QUESTIONS"));
  verify(worker,never()).captureContext(any(),any());
  assertThat(jdbc.queryForObject("select job_description from job_opportunities where id=?",String.class,job)).isEqualTo(posting().text());
 }
 @Test void staleSnapshotAndAppliedLifecycleCannotBecomeRecoveryAuthority(){
  jdbc.update("update application_preparation_sessions set checkpoint_snapshot_hash=? where id=?","f".repeat(64),session);
  assertThat(contexts.recoverable(app)).isFalse();
  assertThatThrownBy(()->contexts.browserContext(app)).hasMessageContaining("checkpoint");
  jdbc.update("update application_preparation_sessions set checkpoint_snapshot_hash=? where id=?",fingerprint,session);
  jdbc.update("update applications set status='APPLIED',application_date=current_date where id=?",app);entityManager.clear();
  assertThat(contexts.recoverable(app)).isFalse();
 }
 @Test void unavailableContextCreatesOneSpecificTaskAndPreservesCheckpoint()throws Exception{
  doThrow(new BusinessValidationException("Unavailable")).when(worker).captureContext(app,session);
  for(int i=0;i<2;i++)mvc.perform(post("/api/applications/{id}/preparation/next-boundary/continue-context",app)).andExpect(status().isOk()).andExpect(jsonPath("kind").value("JOB_CONTEXT"));
  assertThat(jdbc.queryForObject("select count(*) from application_human_review_tasks where application_id=? and external_control_id='CAREEROS_JOB_CONTEXT'",Integer.class,app)).isEqualTo(1);
  assertThat(contexts.browserContext(app).snapshotId()).isEqualTo(snapshot);
 }
 @Test void rejectsChangedSnapshotOrPostingWithoutSavingContext(){
  assertThatThrownBy(()->contexts.saveBrowserContext(app,new JobContextAcquisitionService.BrowserResult(session,snapshot,"0".repeat(64),posting()))).hasMessageContaining("changed");
  jdbc.update("update job_opportunities set application_url=? where id=?",url+"9",job);entityManager.clear();
  assertThatThrownBy(()->contexts.browserContext(app)).hasMessageContaining("posting changed");
 }
 @Test void expiredScopeIsNotRenewedByLocalContextRecovery()throws Exception{
  jdbc.update("update application_batch_events set occurred_at=now()-interval '25 hours' where batch_id=? and event_type='BATCH_SUBMISSION_AUTHORIZED'",batch);entityManager.clear();
  mvc.perform(post("/api/applications/{id}/preparation/next-boundary/continue-context",app)).andExpect(status().isOk());
  assertThat(jdbc.queryForObject("select count(*) from application_batch_events where batch_id=? and event_type='BATCH_SUBMISSION_AUTHORIZED'",Integer.class,batch)).isEqualTo(1);
  assertThat(jdbc.queryForObject("select result_code from application_batch_items where batch_id=?",String.class,batch)).isEqualTo("BATCH_AUTHORIZATION_EXPIRED");
 }
}

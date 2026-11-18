package com.chengukargbo.careeros.preparation;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT) @AutoConfigureMockMvc @Transactional
class FailedObservationRetryPostgresTest {
 @org.springframework.boot.test.web.server.LocalServerPort int port;
 @org.springframework.test.context.bean.override.mockito.MockitoBean com.chengukargbo.careeros.batch.ApplicationBatchProcessorService processor;
 @Autowired JdbcTemplate jdbc;@Autowired ApplicationPreparationService preparation;@Autowired MockMvc mvc;
 @org.springframework.test.context.bean.override.mockito.MockitoBean com.chengukargbo.careeros.generation.JobContextAcquisitionService jobContexts;
 Long app,session,target;String companyName;
 static final String PROOF="{\"providerMutated\":false,\"formDiscovered\":false,\"collectionBegan\":false,\"normalizationBegan\":false,\"persistenceBegan\":false,\"persistenceCompleted\":false}";
 @BeforeEach void fixture(){
  assertThat(jdbc.queryForObject("select current_database()",String.class)).startsWith("career_os_dry_run_");
  companyName="Synthetic failed observation "+java.util.UUID.randomUUID();
  Long company=jdbc.queryForObject("insert into companies(name) values(?) returning id",Long.class,companyName);
  Long job=jdbc.queryForObject("insert into job_opportunities(company_id,position_title,remote_type,salary_currency,priority,application_url,created_at,updated_at) values(?,'Synthetic retry','REMOTE','USD',3,'https://job-boards.greenhouse.io/fixture/jobs/12345',now(),now()) returning id",Long.class,company);
  app=jdbc.queryForObject("insert into applications(job_opportunity_id,status,cover_letter_needed,created_at,updated_at) values(?,'SAVED',false,now(),now()) returning id",Long.class,job);
  jdbc.update("insert into application_locks(application_id,lock_state,changed_at,reason,created_at,updated_at) values(?,'NOT_SUBMITTED',now(),'fixture',now(),now())",app);
  jdbc.update("insert into application_automation(application_id,state,submission_mode,ats_type,approved_for_prep_at,created_at,updated_at) values(?,'APPROVED_FOR_PREP','PREPARE_ONLY','UNKNOWN',now(),now(),now())",app);
  target=jdbc.queryForObject("insert into application_form_targets(application_id,normalized_form_url,identity_source,last_confirmed_at,created_at,updated_at) values(?,'https://job-boards.greenhouse.io/fixture/jobs/12345','USER',now(),now(),now()) returning id",Long.class,app);
  session=jdbc.queryForObject("insert into application_preparation_sessions(application_id,form_target_id,state,started_at,last_progress_at,completed_at,created_at,updated_at) values(?,?,'FAILED',now(),now(),now(),now(),now()) returning id",Long.class,app,target);
  jdbc.update("insert into observation_diagnostics(session_id,kind,phase,evidence_json) values(?,'PRIMARY','FORM_DISCOVERY',?)",session,PROOF);
 }
 @Autowired com.chengukargbo.careeros.batch.ApplicationBatchService batches;
 @Autowired com.chengukargbo.careeros.humanreview.HumanReviewService humans;
 @Autowired jakarta.persistence.EntityManager entities;
 @Autowired ObservationDiagnosticService diagnostics;
 @Test void recordedNavigationFailureCreatesOneActionableLinkTask(){
  jdbc.update("delete from observation_diagnostics where session_id=?",session);
  jdbc.update("update application_preparation_sessions set state='OPENING',completed_at=null where id=?",session);
  var evidence=new ObservationDiagnosticDtos.Evidence(ObservationDiagnosticDtos.Provider.GENERIC_HTML,
   ObservationDiagnosticDtos.Phase.FORM_DISCOVERY,ObservationDiagnosticDtos.Phase.FORM_DISCOVERY,
   false,false,null,false,false,false,false,java.time.OffsetDateTime.now(),
   ObservationDiagnosticDtos.Category.APPLICATION_DESTINATION_IDENTITY_UNVERIFIED,
   ObservationDiagnosticDtos.ExceptionType.Error,null,false);
  diagnostics.failure(app,session,evidence);
  diagnostics.failure(app,session,evidence);
  entities.flush();
  assertThat(jdbc.queryForObject("select count(*) from application_human_review_tasks where application_id=? and external_control_id='CAREEROS_APPLICATION_LINK' and state<>'RESOLVED'",Integer.class,app)).isEqualTo(1);
  assertThat(jdbc.queryForObject("select state from application_preparation_sessions where id=?",String.class,session)).isEqualTo("FAILED");
  assertThat(jdbc.queryForObject("select count(*) from submission_authorizations where application_id=?",Integer.class,app)).isZero();
 }

 @Test void applicationLinkRecoveryUsesOneExistingTaskAndPreservesTheFailedSession(){
  var first=humans.queueApplicationLink(app,session);
  assertThat(humans.queueApplicationLink(app,null).id()).isEqualTo(first.id());
  assertThat(first.externalControlId()).isEqualTo("CAREEROS_APPLICATION_LINK");
  assertThat(jdbc.queryForObject("select count(*) from application_human_review_tasks where application_id=? and external_control_id='CAREEROS_APPLICATION_LINK' and state<>'RESOLVED'",Integer.class,app)).isEqualTo(1);
  assertThat(jdbc.queryForObject("select state from application_preparation_sessions where id=?",String.class,session)).isEqualTo("FAILED");
  assertThat(jdbc.queryForObject("select count(*) from submission_authorizations where application_id=?",Integer.class,app)).isZero();
  humans.resolveApplicationLink(app,"https://tracking.example/job?token=private","https://employer.example/apply");
  entities.flush();
  assertThat(jdbc.queryForObject("select safe_metadata_json->>'previousUrl' from human_intervention_events where human_review_task_id=? and event_type='ACTIVITY_COMPLETED'",String.class,first.id()))
   .isEqualTo("https://tracking.example/job");
  assertThat(jdbc.queryForObject("select state from application_human_review_tasks where id=?",String.class,first.id())).isEqualTo("RESOLVED");
 }

 @Test void unverifiedDestinationOffersTheExistingLinkEditor(){
  jdbc.update("update observation_diagnostics set evidence_json=(evidence_json::jsonb || jsonb_build_object('category','APPLICATION_DESTINATION_IDENTITY_UNVERIFIED'))::text where session_id=?",session);
  var boundary=org.mockito.Mockito.mock(PreparationNextBoundaryService.Boundary.class);
  org.mockito.Mockito.when(boundary.kind()).thenReturn("PREPARATION");
  assertThat(batches.applicantAction(app,boundary).kind()).isEqualTo("EDIT_LINK");
  assertThat(jdbc.queryForObject("select state from application_preparation_sessions where id=?",String.class,session)).isEqualTo("FAILED");
 }
 @Test void preservesFailureAndCreatesOnlyFreshLocalRetryBeforeNewConsent()throws Exception{
  assertThat(preparation.get(app).observationRetryAvailable()).isTrue();
  mvc.perform(get("/api/applications/{id}/needs-you",app)).andExpect(status().isOk()).andExpect(jsonPath("company").value(companyName)).andExpect(jsonPath("coverLetter.selected").value(false));
  var next=preparation.retryObservation(app).session();assertThat(next.id()).isNotEqualTo(session);assertThat(next.previousSessionId()).isEqualTo(session);assertThat(next.state()).isEqualTo(PreparationEnums.SessionState.INITIALIZED);
  assertThat(jdbc.queryForObject("select state from application_preparation_sessions where id=?",String.class,session)).isEqualTo("FAILED");
  assertThat(jdbc.queryForObject("select count(*) from preparation_execution_authorizations where application_id=?",Integer.class,app)).isZero();
  assertThat(jdbc.queryForObject("select count(*) from submission_authorizations where application_id=?",Integer.class,app)).isZero();
  assertThat(jdbc.queryForObject("select count(*) from provider_upload_operations where application_id=?",Integer.class,app)).isZero();
  assertThat(preparation.get(app).observationRetryAvailable()).isFalse();
 }
 @Test void headedEditorRetriesWithoutAnotherApprovalScreenOrEmployerAction()throws Exception{
  Long job=jdbc.queryForObject("select job_opportunity_id from applications where id=?",Long.class,app);
  org.springframework.test.context.transaction.TestTransaction.flagForCommit();org.springframework.test.context.transaction.TestTransaction.end();
  java.nio.file.Path root=java.nio.file.Path.of(System.getProperty("user.dir")).toAbsolutePath();if(root.endsWith("backend"))root=root.getParent();
  var process=new ProcessBuilder(System.getenv().getOrDefault("CAREEROS_WORKER_NODE","node"),root.resolve("scripts/unified-editor-e2e.mjs").toString(),Integer.toString(port),app.toString(),job.toString(),"retry").directory(root.toFile()).redirectError(ProcessBuilder.Redirect.INHERIT).start();
  try{
   assertThat(process.waitFor(90,java.util.concurrent.TimeUnit.SECONDS)).isTrue();String output=new String(process.getInputStream().readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);assertThat(process.exitValue()).as(output).isZero();assertThat(output).contains("VERIFIED_FAILED_OBSERVATION_RETRY_WITH_FRESH_SCOPE");
   assertThat(jdbc.queryForObject("select state from application_preparation_sessions where id=?",String.class,session)).isEqualTo("FAILED");
   assertThat(jdbc.queryForObject("select previous_session_id from application_preparation_sessions where application_id=? order by id desc limit 1",Long.class,app)).isEqualTo(session);
   assertThat(jdbc.queryForObject("select count(*) from application_batch_events where batch_id in(select batch_id from application_batch_items where application_id=?) and event_type='BATCH_SUBMISSION_AUTHORIZED'",Integer.class,app)).isEqualTo(1);
   assertThat(jdbc.queryForObject("select count(*) from submission_authorizations where application_id=?",Integer.class,app)).isZero();
   assertThat(jdbc.queryForObject("select count(*) from provider_upload_operations where application_id=?",Integer.class,app)).isZero();
   assertThat(jdbc.queryForObject("select count(*) from preparation_execution_authorizations where application_id=?",Integer.class,app)).isZero();
  }finally{process.destroyForcibly();if(!org.springframework.test.context.transaction.TestTransaction.isActive())org.springframework.test.context.transaction.TestTransaction.start();}
 }
 @ParameterizedTest @ValueSource(strings={"providerMutated","formDiscovered","collectionBegan","normalizationBegan","persistenceBegan","persistenceCompleted"})
 void rechecksChangedEvidenceAtRetry(String field){assertThat(preparation.canRetryObservation(app)).isTrue();jdbc.update("update observation_diagnostics set evidence_json=? where session_id=?",PROOF.replace("\""+field+"\":false","\""+field+"\":true"),session);assertThat(preparation.canRetryObservation(app)).isFalse();assertThatThrownBy(()->preparation.retryObservation(app)).hasMessageContaining("safe retry");}
 @Test void missingEvidenceCannotGrantRetry(){jdbc.update("delete from observation_diagnostics where session_id=?",session);assertThat(preparation.canRetryObservation(app)).isFalse();assertThatThrownBy(()->preparation.retryObservation(app)).hasMessageContaining("safe retry");}
 @Test void existingSnapshotCannotGrantRetry(){jdbc.update("insert into form_observation_snapshots(form_target_id,preparation_session_id,sequence_number,snapshot_fingerprint,observed_at,created_at) values(?,?,1,repeat('a',64),now(),now())",target,session);assertThat(preparation.canRetryObservation(app)).isFalse();}
 @Test void olderUnknownSessionCannotBeIgnored(){jdbc.update("insert into application_preparation_sessions(application_id,form_target_id,state,started_at,last_progress_at,created_at,updated_at) values(?,?,'CANCELLED',now()-interval '1 day',now()-interval '1 day',now()-interval '1 day',now()-interval '1 day')",app,target);assertThat(preparation.canRetryObservation(app)).isFalse();}
 @Test void activeBatchOwnershipCannotBeBypassed(){Long batch=jdbc.queryForObject("insert into automation_batches(status,human_availability_mode,created_at,updated_at) values('RUNNING','ASK_EACH_TIME',now(),now()) returning id",Long.class);jdbc.update("insert into application_batch_items(batch_id,application_id,queue_order,state,updated_at) values(?,?,1,'RUNNING',now())",batch,app);assertThat(preparation.canRetryObservation(app)).isFalse();}
 @Test void blockedPreparationCannotGrantRetry(){jdbc.update("update application_automation set state='BLOCKED' where application_id=?",app);assertThat(preparation.canRetryObservation(app)).isFalse();}
 @Test void appliedApplicationCannotGrantRetry(){jdbc.update("update applications set status='APPLIED',application_date=current_date where id=?",app);assertThat(preparation.canRetryObservation(app)).isFalse();}
}

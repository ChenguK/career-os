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
 @Test void workerStatusEndpointUsesAReadOnlyOwnershipLookup()throws Exception{
  org.springframework.test.context.transaction.TestTransaction.flagForCommit();
  org.springframework.test.context.transaction.TestTransaction.end();
  try{
   var http=java.net.http.HttpClient.newHttpClient();
   var uri=java.net.URI.create("http://127.0.0.1:"+port+"/api/applications/"+app+"/preparation/sessions/"+session+"/observation-worker");
   var response=http.send(java.net.http.HttpRequest.newBuilder(uri).GET().build(),java.net.http.HttpResponse.BodyHandlers.ofString());
   assertThat(response.statusCode()).isEqualTo(200);
   assertThat(response.body()).isEqualTo("false");
   var foreign=http.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create(uri.toString().replace("/applications/"+app+"/","/applications/0/"))).GET().build(),java.net.http.HttpResponse.BodyHandlers.ofString());
   assertThat(foreign.statusCode()).isEqualTo(400);
   assertThat(jdbc.queryForObject("select count(*) from observation_worker_launches where session_id=?",Integer.class,session)).isZero();
  }finally{org.springframework.test.context.transaction.TestTransaction.start();}
 }
 @Test void headedControllerFirstVerificationJourney()throws Exception{headedControllerReturnsTheActualRetainedInspectionPage("verification");}
 @ParameterizedTest @ValueSource(strings={"verification","journey","lost"})
 void headedControllerReturnsTheActualRetainedInspectionPage(String mode)throws Exception{
  jdbc.update("delete from observation_diagnostics where session_id=?",session);
  jdbc.update("update application_preparation_sessions set state='INITIALIZED',completed_at=null where id=?",session);
  jdbc.update("update application_form_targets set normalized_form_url='https://inspection-fixture.example/application' where id=?",target);
  jdbc.update("update job_opportunities set application_url='https://inspection-fixture.example/application',normalized_application_url='https://inspection-fixture.example/application' where id=(select job_opportunity_id from applications where id=?)",app);
  jdbc.update("insert into observation_worker_launches(session_id) values(?)",session);
  org.springframework.test.context.transaction.TestTransaction.flagForCommit();org.springframework.test.context.transaction.TestTransaction.end();
  java.nio.file.Path root=java.nio.file.Path.of(System.getProperty("user.dir")).toAbsolutePath();if(root.endsWith("backend"))root=root.getParent();
  var process=new ProcessBuilder(System.getenv().getOrDefault("CAREEROS_WORKER_NODE","node"),root.resolve("scripts/retained-inspection-e2e.mjs").toString(),Integer.toString(port),app.toString(),session.toString(),mode).directory(root.toFile()).redirectError(ProcessBuilder.Redirect.INHERIT).start();
  try{
   assertThat(process.waitFor(90,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
   String output=new String(process.getInputStream().readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);
   assertThat(process.exitValue()).as(output).isZero();
   assertThat(output).contains(mode.equals("lost")?"VERIFIED_RETAINED_INSPECTION_SESSION_LOSS":"VERIFIED_RETAINED_INSPECTION_CONTROLLER_HAND_BACK");
   assertThat(jdbc.queryForObject("select count(*) from form_observation_snapshots where preparation_session_id=?",Integer.class,session)).isEqualTo(mode.equals("lost")?0:1);
   assertThat(jdbc.queryForObject("select count(*) from submission_authorizations where application_id=?",Integer.class,app)).isZero();
   assertThat(jdbc.queryForObject("select count(*) from material_upload_authorizations where application_id=?",Integer.class,app)).isZero();
  }finally{process.destroyForcibly();if(!org.springframework.test.context.transaction.TestTransaction.isActive())org.springframework.test.context.transaction.TestTransaction.start();}
 }
 @Autowired com.chengukargbo.careeros.humanreview.SupervisedBrowserSessionService lifecycles;
 private void activateOwnedInspection(){
  jdbc.update("delete from observation_diagnostics where session_id=?",session);
  jdbc.update("update application_preparation_sessions set state='OPENING',completed_at=null where id=?",session);
  jdbc.update("insert into observation_worker_launches(session_id) values(?) on conflict do nothing",session);
  entities.clear();
 }
 @ParameterizedTest @ValueSource(strings={"SIGN_IN","PAGE"})
 void retainedObservationReusesOneBrowserAndCompletesOnlyAfterVerifiedHandback(String kind){
  activateOwnedInspection();
  var review=lifecycles.retainObservation(app,session,kind);
  assertThat(lifecycles.retainObservation(app,session,kind)).isEqualTo(review);
  assertThat(lifecycles.get(review.sessionId()).state()).isEqualTo("WAITING_FOR_HUMAN");
  assertThat(lifecycles.get(review.sessionId()).active()).isTrue();
  assertThatThrownBy(()->lifecycles.completeObservation(review.sessionId(),app,session)).hasMessageContaining("revalidated");
  var command=lifecycles.command(review.sessionId(),"HAND_BACK",app,review.taskId());
  lifecycles.state(review.sessionId(),"REVALIDATING");
  lifecycles.acknowledge(review.sessionId(),command.commandVersion());
  jdbc.update("insert into form_observation_snapshots(form_target_id,preparation_session_id,sequence_number,snapshot_fingerprint,observed_at,created_at) values(?,?,1,repeat('b',64),now(),now())",target,session);
  assertThat(lifecycles.completeObservation(review.sessionId(),app,session).state()).isEqualTo("ENDED");
  entities.flush();
  assertThat(jdbc.queryForObject("select count(*) from supervised_browser_sessions where application_id=?",Integer.class,app)).isEqualTo(1);
  assertThat(jdbc.queryForObject("select state from application_human_review_tasks where id=?",String.class,review.taskId())).isEqualTo("RESOLVED");
  assertThat(jdbc.queryForObject("select count(*) from submission_authorizations where application_id=?",Integer.class,app)).isZero();
  assertThat(jdbc.queryForObject("select count(*) from material_upload_authorizations where application_id=?",Integer.class,app)).isZero();
 }
 @Test void staleOrRestartedInspectionDoesNotPromiseHandback(){
  activateOwnedInspection();
  var review=lifecycles.retainObservation(app,session,"VERIFICATION");
  entities.flush();
  jdbc.update("update supervised_browser_sessions set last_seen_at=now()-interval '3 minutes' where opaque_id=?",review.sessionId());
  entities.clear();
  assertThat(lifecycles.get(review.sessionId()).active()).isFalse();
  assertThatThrownBy(()->lifecycles.command(review.sessionId(),"FOCUS",app,review.taskId())).hasMessageContaining("no longer available");
  lifecycles.retireExpiredObservationAssistance();
  assertThat(lifecycles.get(review.sessionId()).state()).isEqualTo("FAILED");
  assertThat(lifecycles.get(review.sessionId()).active()).isFalse();
 }
 @Test void backendRestartRetiresOnlyRetainedInitialInspectionOwnership(){
  activateOwnedInspection();
  var review=lifecycles.retainObservation(app,session,"VERIFICATION");
  lifecycles.retireObservationAssistanceAfterRestart();
  assertThat(lifecycles.get(review.sessionId()).active()).isFalse();
  assertThat(lifecycles.get(review.sessionId()).terminalClassification()).isEqualTo("INSPECTION_BACKEND_RESTARTED");
  entities.flush();
  assertThat(jdbc.queryForObject("select state from application_preparation_sessions where id=?",String.class,session)).isEqualTo("FAILED");
  assertThat(jdbc.queryForObject("select count(*) from submission_authorizations where application_id=?",Integer.class,app)).isZero();
 }
 @Test void retainedInspectionCapacityKeepsDistinctApplicationsAssociated(){
  var owners=new java.util.HashSet<String>();
  for(int index=0;index<3;index++){
   if(index>0){entities.flush();fixture();}
   activateOwnedInspection();
   var review=lifecycles.retainObservation(app,session,"VERIFICATION");
   assertThat(owners.add(review.sessionId())).isTrue();
   assertThat(lifecycles.get(review.sessionId()).applicationId()).isEqualTo(app);
   assertThat(lifecycles.get(review.sessionId()).preparationSessionId()).isEqualTo(session);
   assertThat(lifecycles.retainObservation(app,session,"VERIFICATION")).isEqualTo(review);
  }
  entities.flush();fixture();activateOwnedInspection();
  assertThatThrownBy(()->lifecycles.retainObservation(app,session,"VERIFICATION")).hasMessageContaining("Three inspections");
  assertThat(jdbc.queryForObject("select count(*) from supervised_browser_sessions where application_id=?",Integer.class,app)).isZero();
 }
 @Autowired com.chengukargbo.careeros.humanreview.SupervisedBrowserSessionRepository browserSessions;
 @Autowired com.chengukargbo.careeros.humanreview.JobIntakeSessionService intakeSessions;
 @Test void intakeAndApplicationAssistanceShareCapacityAndReleaseEndedOwners() {
  for (int index = 0; index < 2; index++) {
   if (index > 0) { entities.flush(); fixture(); }
   activateOwnedInspection();
   lifecycles.retainObservation(app, session, "VERIFICATION");
  }
  // Start through the real service; this rollback-only test never launches its after-commit worker.
  var intake = intakeSessions.start("https://fixture.example/intake");
  assertThat(browserSessions.countRetainedInspections()).isEqualTo(3);
  assertThatThrownBy(() -> intakeSessions.start("https://fixture.example/another"))
   .hasMessageContaining("Three inspections");

  entities.flush(); fixture(); activateOwnedInspection();
  assertThatThrownBy(() -> lifecycles.retainObservation(app, session, "VERIFICATION"))
   .hasMessageContaining("Three inspections");
  intakeSessions.command(intake.sessionId(), "CANCEL");
  browserSessions.flush();
  assertThat(browserSessions.countRetainedInspections()).isEqualTo(2);
  var resumed = lifecycles.retainObservation(app, session, "VERIFICATION");
  assertThat(lifecycles.get(resumed.sessionId()).applicationId()).isEqualTo(app);
  assertThat(browserSessions.countRetainedInspections()).isEqualTo(3);
 }
 @Test void unavailablePopupIsRecordedWithoutClaimingBrowserBlocking(){
  activateOwnedInspection();
  var retained=lifecycles.retainObservation(app,session,"PAGE","POPUP_NOT_OBSERVED");
  entities.flush();
  assertThat(jdbc.queryForObject("select count(*) from human_intervention_events where human_review_task_id=? and event_type='INSPECTION_POPUP_NOT_OBSERVED'",Integer.class,retained.taskId())).isEqualTo(1);
  assertThat(lifecycles.get(retained.sessionId()).active()).isTrue();
 }
 @Test void unclaimedInspectionCannotCreateABrowserOwner(){
  jdbc.update("update application_preparation_sessions set state='OPENING',completed_at=null where id=?",session);
  assertThatThrownBy(()->lifecycles.retainObservation(app,session,"SIGN_IN")).hasMessageContaining("owned active observation");
  assertThat(jdbc.queryForObject("select count(*) from supervised_browser_sessions where application_id=?",Integer.class,app)).isZero();
 }
 @Autowired ObservationDiagnosticService diagnostics;
 @Autowired PreparationNextBoundaryService boundaries;
 @ParameterizedTest @ValueSource(strings={"APPLICATION_DESTINATION_INVALID","APPLICATION_DESTINATION_MISMATCH","APPLICATION_SEARCH_RESULTS"})
 void recordedNavigationFailureCreatesOneActionableLinkTask(String category){
  jdbc.update("delete from observation_diagnostics where session_id=?",session);
  jdbc.update("update application_preparation_sessions set state='OPENING',completed_at=null where id=?",session);
  var evidence=new ObservationDiagnosticDtos.Evidence(ObservationDiagnosticDtos.Provider.GENERIC_HTML,
   ObservationDiagnosticDtos.Phase.FORM_DISCOVERY,ObservationDiagnosticDtos.Phase.FORM_DISCOVERY,
   false,false,null,false,false,false,false,java.time.OffsetDateTime.now(),
   ObservationDiagnosticDtos.Category.valueOf(category),
   ObservationDiagnosticDtos.ExceptionType.Error,null,false);
  diagnostics.failure(app,session,evidence);
  diagnostics.failure(app,session,evidence);
  entities.flush();
  assertThat(jdbc.queryForObject("select count(*) from application_human_review_tasks where application_id=? and external_control_id='CAREEROS_APPLICATION_LINK' and state<>'RESOLVED'",Integer.class,app)).isEqualTo(1);
  assertThat(jdbc.queryForObject("select state from application_preparation_sessions where id=?",String.class,session)).isEqualTo("FAILED");
  assertThat(jdbc.queryForObject("select count(*) from submission_authorizations where application_id=?",Integer.class,app)).isZero();
 }

 @ParameterizedTest
 @ValueSource(strings={"OBSERVATION_INTERNAL_ERROR","APPLICATION_DESTINATION_IDENTITY_UNVERIFIED","APPLICATION_FORM_NOT_FOUND","BROWSER_DISCONNECTED","APPLICATION_VERIFICATION_UNCERTAIN"})
 void unknownInspectionFailureNeverCreatesLinkCorrection(String category) {
  activateOwnedInspection();
  var retained = lifecycles.retainObservation(app, session, "VERIFICATION");
  var evidence = new ObservationDiagnosticDtos.Evidence(ObservationDiagnosticDtos.Provider.GENERIC_HTML,
    ObservationDiagnosticDtos.Phase.FORM_DISCOVERY, ObservationDiagnosticDtos.Phase.FORM_DISCOVERY,
    false, false, null, false, false, false, false, java.time.OffsetDateTime.now(),
    ObservationDiagnosticDtos.Category.valueOf(category), ObservationDiagnosticDtos.ExceptionType.Error, null, false);
  diagnostics.failure(app, session, evidence);
  lifecycles.terminal(retained.sessionId(), "FAILED", "INSPECTION_FAILED", "Inspection could not be completed");
  entities.flush();
  assertThat(jdbc.queryForObject("select count(*) from application_human_review_tasks where application_id=? and external_control_id='CAREEROS_APPLICATION_LINK'", Integer.class, app)).isZero();
 }

 @Test void recognizedVerificationCreatesACaptchaTaskWithAnAccurateExplanation() {
  activateOwnedInspection();
  var retained = lifecycles.retainObservation(app, session, "VERIFICATION");
  assertThat(jdbc.queryForObject("select category from application_human_review_tasks where id=?",String.class,retained.taskId())).isEqualTo("COMPLETE_HUMAN_CHALLENGE");
  assertThat(jdbc.queryForObject("select explanation from application_human_review_tasks where id=?",String.class,retained.taskId())).contains("CAPTCHA", "controlled browser");
 }

 @Test void browserConditionEvidenceUsesExistingPrivacySafeDiagnosticRecords() {
  activateOwnedInspection();
  var browser = new ObservationDiagnosticDtos.BrowserEvidence(ObservationDiagnosticDtos.BrowserCondition.VERIFICATION,
    java.util.List.of(ObservationDiagnosticDtos.BrowserSignal.VISIBLE_CHALLENGE_WIDGET), 1);
  var evidence = new ObservationDiagnosticDtos.Evidence(ObservationDiagnosticDtos.Provider.GENERIC_HTML,
    ObservationDiagnosticDtos.Phase.FORM_DISCOVERY, ObservationDiagnosticDtos.Phase.FORM_DISCOVERY,
    false, false, null, false, false, false, false, java.time.OffsetDateTime.now(), null, null, null, false, null, null, browser);
  diagnostics.progress(app, session, evidence);
  var saved = jdbc.queryForObject("select evidence_json from observation_diagnostics where session_id=? order by id desc limit 1",String.class,session);
  assertThat(saved).contains("browserObservation", "VISIBLE_CHALLENGE_WIDGET", "VERIFICATION");
  assertThat(saved).doesNotContain("https://", "http://", "cookie", "token");
 }

 @Test void legacyInternalFailureLinkTaskIsPreservedButDoesNotControlPresentation() {
  var historical = humans.queueApplicationLink(app, session);
  assertThat(boundaries.get(app).kind()).isNotEqualTo("APPLICATION_LINK");
  assertThat(jdbc.queryForObject("select count(*) from application_human_review_tasks where id=?",Integer.class,historical.id())).isEqualTo(1);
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

 @Test void unverifiedDestinationDoesNotImplyAnIncorrectLink(){
  jdbc.update("update observation_diagnostics set evidence_json=(evidence_json::jsonb || jsonb_build_object('category','APPLICATION_DESTINATION_IDENTITY_UNVERIFIED'))::text where session_id=?",session);
  var boundary=org.mockito.Mockito.mock(PreparationNextBoundaryService.Boundary.class);
  org.mockito.Mockito.when(boundary.kind()).thenReturn("PREPARATION");
  assertThat(batches.applicantAction(app,boundary).kind()).isNotEqualTo("EDIT_LINK");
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
 @Test void headedFailedPreparationCanRecordAnApplicantReportedOutcomeWithoutRetry()throws Exception{
  Long job=jdbc.queryForObject("select job_opportunity_id from applications where id=?",Long.class,app);
  org.springframework.test.context.transaction.TestTransaction.flagForCommit();org.springframework.test.context.transaction.TestTransaction.end();
  var root=java.nio.file.Path.of(System.getProperty("user.dir")).toAbsolutePath().getParent();
  var process=new ProcessBuilder(System.getenv().getOrDefault("CAREEROS_WORKER_NODE","node"),root.resolve("scripts/unified-editor-e2e.mjs").toString(),Integer.toString(port),app.toString(),job.toString(),"manual").directory(root.toFile()).redirectError(ProcessBuilder.Redirect.INHERIT).start();
  try{assertThat(process.waitFor(90,java.util.concurrent.TimeUnit.SECONDS)).isTrue();String output=new String(process.getInputStream().readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);assertThat(process.exitValue()).as(output).isZero();assertThat(output).contains("VERIFIED_FAILED_PREPARATION_MANUAL_OUTCOME_WITH_EXPLICIT_DATE");
   assertThat(jdbc.queryForObject("select state from application_preparation_sessions where id=?",String.class,session)).isEqualTo("FAILED");
   assertThat(jdbc.queryForObject("select count(*) from submission_authorizations where application_id=?",Integer.class,app)).isZero();
   assertThat(jdbc.queryForObject("select count(*) from application_batch_items where application_id=?",Integer.class,app)).isZero();
  }finally{process.destroyForcibly();org.springframework.test.context.transaction.TestTransaction.start();}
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
 @Autowired com.chengukargbo.careeros.humanreview.SupervisedBrowserSessionService browsers;
 @Test void laterAssistanceCannotOverrideTheOriginalControllerPauseOrLaunchClaim(){
  var lifecycle=browsers.create(app,session);var gate=browsers.requireController(lifecycle.sessionId(),app);
  browsers.controllerPresence(lifecycle.sessionId(),app);browsers.controllerDecision(lifecycle.sessionId(),app,true);browsers.claimControllerLaunch(lifecycle.sessionId(),app);browsers.state(lifecycle.sessionId(),"ACTIVE");
  browsers.controllerDecision(lifecycle.sessionId(),app,false);
  var later=humans.queue(app,null,com.chengukargbo.careeros.handoff.HumanActionRequest.Category.COMPLETE_HUMAN_CHALLENGE,"Fixture verification",null,session);
  jdbc.update("update application_human_review_tasks set supervised_browser_session_id=(select id from supervised_browser_sessions where opaque_id=?) where id=?",lifecycle.sessionId(),later.id());entities.clear();
  var current=browsers.controllerStatus(lifecycle.sessionId(),app);assertThat(current.taskId()).isEqualTo(gate.taskId());assertThat(current.accepted()).isFalse();assertThat(current.launchClaimed()).isTrue();
 }
 @Test void inspectionControllerPresencePrecedesVisibleLaunchWithoutGrantingExecution(){
  var retained=browsers.createInspection(app,session,"INITIAL_OBSERVATION_VERIFICATION_"+session);
  var gate=browsers.requireController(retained.sessionId(),app);assertThat(gate.present()).isFalse();
  assertThatThrownBy(()->browsers.claimControllerLaunch(retained.sessionId(),app)).hasMessageContaining("ready, connected");
  assertThatThrownBy(()->browsers.command(retained.sessionId(),"HAND_BACK",app,retained.taskId())).hasMessageContaining("still opening");
  assertThat(browsers.controllerPresence(retained.sessionId(),app).present()).isTrue();
  assertThat(browsers.claimControllerLaunch(retained.sessionId(),app).launchClaimed()).isTrue();
  assertThatThrownBy(()->browsers.claimControllerLaunch(retained.sessionId(),app)).hasMessageContaining("ready, connected");
  assertThat(jdbc.queryForObject("select count(*) from submission_authorizations where application_id=?",Integer.class,app)).isZero();
  assertThat(jdbc.queryForObject("select count(*) from preparation_execution_authorizations where application_id=?",Integer.class,app)).isZero();
 }
 @Test void cogStyleReadOnlyCollectionFailureAllowsFreshInspectionButPreservesFailedSession(){
  jdbc.update("update observation_diagnostics set phase='CONTROL_COLLECTION',evidence_json=? where session_id=?",PROOF.replace("\"formDiscovered\":false","\"formDiscovered\":true").replace("\"collectionBegan\":false","\"collectionBegan\":true").replace("}",",\"category\":\"CUSTOM_VALIDATION_UNSUPPORTED\"}"),session);
  assertThat(preparation.canRetryObservation(app)).isTrue();var next=preparation.retryObservation(app);assertThat(next.session().id()).isNotEqualTo(session);assertThat(jdbc.queryForObject("select state from application_preparation_sessions where id=?",String.class,session)).isEqualTo("FAILED");
 }
 @Test void missingEvidenceCannotGrantRetry(){jdbc.update("delete from observation_diagnostics where session_id=?",session);assertThat(preparation.canRetryObservation(app)).isFalse();assertThatThrownBy(()->preparation.retryObservation(app)).hasMessageContaining("safe retry");}
 @Test void existingSnapshotCannotGrantRetry(){jdbc.update("insert into form_observation_snapshots(form_target_id,preparation_session_id,sequence_number,snapshot_fingerprint,observed_at,created_at) values(?,?,1,repeat('a',64),now(),now())",target,session);assertThat(preparation.canRetryObservation(app)).isFalse();}
 @Test void olderUnknownSessionCannotBeIgnored(){jdbc.update("insert into application_preparation_sessions(application_id,form_target_id,state,started_at,last_progress_at,created_at,updated_at) values(?,?,'CANCELLED',now()-interval '1 day',now()-interval '1 day',now()-interval '1 day',now()-interval '1 day')",app,target);assertThat(preparation.canRetryObservation(app)).isFalse();}
 @Test void activeBatchOwnershipCannotBeBypassed(){Long batch=jdbc.queryForObject("insert into automation_batches(status,human_availability_mode,created_at,updated_at) values('RUNNING','ASK_EACH_TIME',now(),now()) returning id",Long.class);jdbc.update("insert into application_batch_items(batch_id,application_id,queue_order,state,updated_at) values(?,?,1,'RUNNING',now())",batch,app);assertThat(preparation.canRetryObservation(app)).isFalse();}
 @Test void blockedPreparationCannotGrantRetry(){jdbc.update("update application_automation set state='BLOCKED' where application_id=?",app);assertThat(preparation.canRetryObservation(app)).isFalse();}
 @Test void appliedApplicationCannotGrantRetry(){jdbc.update("update applications set status='APPLIED',application_date=current_date where id=?",app);assertThat(preparation.canRetryObservation(app)).isFalse();}
 @ParameterizedTest @ValueSource(strings={"CUSTOM_FIELD_IDENTITY_MISSING","CUSTOM_VALIDATION_UNSUPPORTED","OTHER_READ_ONLY_CONTROL_FAILURE"})
 void collectionRetryUsesPhaseEvidenceInsteadOfAnErrorAllowlist(String category){
  jdbc.update("update observation_diagnostics set phase='CONTROL_COLLECTION',evidence_json=(?::jsonb || jsonb_build_object('formDiscovered',true,'collectionBegan',true,'category',?))::text where session_id=?",PROOF,category,session);
  assertThat(preparation.canRetryObservation(app)).isTrue();
  var boundary=org.mockito.Mockito.mock(PreparationNextBoundaryService.Boundary.class);
  org.mockito.Mockito.when(boundary.kind()).thenReturn("PREPARATION");
  assertThat(batches.applicantAction(app,boundary).kind()).isEqualTo("RETRY");
  assertThat(boundaries.get(app).action().kind()).isEqualTo("RETRY");
  var next=preparation.retryObservation(app);
  assertThat(next.session().id()).isNotEqualTo(session);
  assertThat(jdbc.queryForObject("select state from application_preparation_sessions where id=?",String.class,session)).isEqualTo("FAILED");
  assertThat(jdbc.queryForObject("select count(*) from form_observation_snapshots where preparation_session_id=?",Integer.class,next.session().id())).isZero();
  assertThatThrownBy(()->preparation.retryObservation(app)).hasMessageContaining("safe retry");
 }
 @ParameterizedTest @ValueSource(strings={"AUTHORIZED","REFUSED"})
 void modernUnconsumedAuthorizationIsNotMutationEvidence(String result){
  jdbc.update("insert into preparation_execution_authorizations(application_id,session_id,requested_approval_id,requested_plan_hash,result,occurred_at,expires_at,legacy_authorization,legacy_execution_evidence) values(?,?,1,repeat('a',64),?,now(),now()+interval '1 hour',false,false)",app,session,result);
  assertThat(preparation.canRetryObservation(app)).isTrue();
  jdbc.update("update preparation_execution_authorizations set legacy_execution_evidence=true where application_id=?",app);
  assertThat(preparation.canRetryObservation(app)).isFalse();
 }

 @Test void oneRetryTransactionPreservesOldInspectionAndCreatesFreshScopedOwner(){
  var retained=browsers.createInspection(app,session,"INITIAL_OBSERVATION_PAGE_"+session);
  browsers.terminal(retained.sessionId(),"FAILED","INSPECTION_ASSISTANCE_STOPPED","Fixture inspection ended without employer changes");entities.flush();
  var batch=batches.create(java.util.List.of(app),true,true,true,true);
  var fresh=preparation.get(app).session();assertThat(fresh.id()).isNotEqualTo(session);
  assertThat(jdbc.queryForObject("select state from application_preparation_sessions where id=?",String.class,session)).isEqualTo("FAILED");
  assertThat(jdbc.queryForObject("select count(*) from application_human_review_tasks where id=?",Integer.class,retained.taskId())).isEqualTo(1);
  assertThat(humans.executionExceptions(app).pendingCount()).isZero();
  assertThat(batches.hasCurrentContinuationScope(batch.id())).isTrue();batches.start(batch.id());
  var claim=batches.claimNext(batch.id());assertThat(claim).isNotNull();assertThat(claim.item().applicationId()).isEqualTo(app);
  assertThat(jdbc.queryForObject("select count(*) from application_batch_events where batch_id=? and event_type='BATCH_SUBMISSION_AUTHORIZED'",Integer.class,batch.id())).isEqualTo(1);
  assertThat(jdbc.queryForObject("select count(*) from submission_authorizations where application_id=?",Integer.class,app)).isZero();
 }
 @Test void retryCannotConvertNarrowPreparationConsentIntoSubmissionConsent(){
  assertThatThrownBy(()->batches.create(java.util.List.of(app),true,false,false,true)).hasMessageContaining("explicit single-application");
 }
 @Test void endedReadOnlyBrowserDoesNotOwnFreshPreparation(){
  var browser=browsers.createInspection(app,session,"INITIAL_OBSERVATION_VERIFICATION_"+session);
  entities.flush();
  assertThat(preparation.canRetryObservation(app)).isFalse();
  browsers.terminal(browser.sessionId(),"FAILED","INSPECTION_ASSISTANCE_STOPPED","Fixture inspection ended without employer changes");
  entities.flush();
  assertThat(preparation.canRetryObservation(app)).isTrue();
  assertThat(jdbc.queryForObject("select count(*) from supervised_browser_sessions where opaque_id=?",Integer.class,browser.sessionId())).isEqualTo(1);
 }
 @Test void consumedModernAuthorityStillBlocksRetry(){
  jdbc.update("insert into preparation_execution_authorizations(application_id,session_id,requested_approval_id,requested_plan_hash,result,occurred_at,expires_at,begun_at,legacy_authorization,legacy_execution_evidence) values(?,?,1,repeat('a',64),'AUTHORIZED',now(),now()+interval '1 hour',now(),false,false)",app,session);
  assertThat(preparation.canRetryObservation(app)).isFalse();
 }

 @ParameterizedTest @ValueSource(strings={"AUTHORIZED","DISPATCHED","INDETERMINATE","CONFIRMED"})
 void uploadJournalNeverBecomesFreshObservationAuthority(String state){
  Long snapshot=jdbc.queryForObject("insert into form_observation_snapshots(form_target_id,preparation_session_id,sequence_number,snapshot_fingerprint,observed_at,created_at) values(?,?,1,repeat('a',64),now(),now()) returning id",Long.class,target,session);
  Long approval=jdbc.queryForObject("insert into preparation_approvals(application_id,session_id,snapshot_id,snapshot_fingerprint,schema_version,plan_hash,version_number,approval_source,approved_at,created_at) values(?,?,?,repeat('a',64),'1',repeat('b',64),1,'USER',now(),now()) returning id",Long.class,app,session,snapshot);
  var operation=java.util.UUID.randomUUID();
  jdbc.update("insert into provider_upload_operations(id,application_id,preparation_approval_id,scope_hash,scope_json,state,expires_at,safe_message) values(?,?,?,repeat('c',64),'{}',?,now()+interval '1 hour','Fixture upload evidence')",operation,app,approval,state);
  assertThat(preparation.canRetryObservation(app)).isFalse();
  assertThat(preparation.observationRetryBlocker(app)).contains("outcome check");
  assertThatThrownBy(()->preparation.retryObservation(app)).hasMessageContaining("safe retry");
  assertThat(jdbc.queryForObject("select state from provider_upload_operations where id=?",String.class,operation)).isEqualTo(state);
 }

 @Test void contradictoryProgressCannotBeOverriddenByAFailureFlag(){
  jdbc.update("insert into observation_diagnostics(session_id,kind,phase,evidence_json) values(?,'PROGRESS','FORM_DISCOVERY',?)",session,PROOF.replace("\"providerMutated\":false","\"providerMutated\":true"));
  assertThat(preparation.canRetryObservation(app)).isFalse();
 }

 @Test void partialInspectionIsDurableButCannotAuthorizeExecution()throws Exception{
  activateOwnedInspection();
  String evidence="""
   {"provider":"GREENHOUSE","phase":"CONTROL_COLLECTION","operation":"CONTROL_COLLECTION",
    "formDiscovered":true,"collectionBegan":true,"controlCount":2,"normalizationBegan":false,
    "persistenceBegan":false,"persistenceCompleted":false,"providerMutated":false,"observedAt":"%s",
    "inspection":{"complete":false,"stage":"SHARED_CONTROLS",
      "issues":[{"cause":"MISSING_IDENTITY","tag":"input","inputType":"text","label":"Employment preference",
        "required":true,"visible":true,"enabled":true,"position":1,"upload":false,"options":["Remote","Hybrid"]}],
      "controls":[{"externalId":"id:email","label":"Email","answerType":"TEXT","required":true,"options":[]}]}}
   """.formatted(java.time.OffsetDateTime.now());
  mvc.perform(post("/api/applications/{app}/preparation/sessions/{session}/observation-diagnostics/progress",app,session)
   .contentType("application/json").content(evidence)).andExpect(status().isNoContent());
  assertThat(jdbc.queryForObject("select evidence_json::jsonb#>>'{inspection,complete}' from observation_diagnostics where session_id=? order by id desc limit 1",String.class,session)).isEqualTo("false");
  assertThat(jdbc.queryForObject("select evidence_json::jsonb#>>'{inspection,controls,0,label}' from observation_diagnostics where session_id=? order by id desc limit 1",String.class,session)).isEqualTo("Email");
  var retained=lifecycles.retainObservation(app,session,"CONTROL");
  assertThat(jdbc.queryForObject("select explanation from application_human_review_tasks where id=?",String.class,retained.taskId())).contains("Employment preference");
  assertThat(boundaries.get(app).kind()).isEqualTo("INSPECTION_CONTROL");
  mvc.perform(post("/api/applications/{app}/preparation/sessions/{session}/observation-diagnostics/progress",app,session)
   .contentType("application/json").content(evidence.replace("Employment preference","Another question"))).andExpect(status().isNoContent());
  assertThat(lifecycles.retainObservation(app,session,"CONTROL")).isEqualTo(retained);
  assertThat(jdbc.queryForObject("select explanation from application_human_review_tasks where id=?",String.class,retained.taskId())).contains("Another question").doesNotContain("Employment preference");

  assertThat(jdbc.queryForObject("select count(*) from form_observation_snapshots where preparation_session_id=?",Integer.class,session)).isZero();
  assertThat(jdbc.queryForObject("select count(*) from preparation_execution_authorizations where application_id=?",Integer.class,app)).isZero();
  assertThat(jdbc.queryForObject("select count(*) from submission_authorizations where application_id=?",Integer.class,app)).isZero();
  mvc.perform(post("/api/applications/{app}/preparation/sessions/{session}/observation-diagnostics/progress",app,session)
   .contentType("application/json").content(evidence.replace("\"complete\":false","\"complete\":true"))).andExpect(status().isBadRequest());
  diagnostics.workerExited(app,session,null);
  assertThat(jdbc.queryForObject("select evidence_json::jsonb#>>'{inspection,issues,0,label}' from observation_diagnostics where session_id=? and kind='PRIMARY'",String.class,session)).isEqualTo("Another question");
  assertThat(preparation.observationRetryWarning(app)).contains("may encounter");
 }
 @Test void repeatedIdentityFailuresWarnWithoutRevokingSafeRetry(){
  jdbc.update("update observation_diagnostics set phase='CONTROL_COLLECTION',evidence_json=(?::jsonb || jsonb_build_object('formDiscovered',true,'collectionBegan',true,'category','CUSTOM_FIELD_IDENTITY_MISSING'))::text where session_id=?",PROOF,session);
  Long older=jdbc.queryForObject("insert into application_preparation_sessions(application_id,form_target_id,state,started_at,last_progress_at,completed_at,created_at,updated_at) values(?,?,'FAILED',now()-interval '1 day',now()-interval '1 day',now()-interval '1 day',now()-interval '1 day',now()-interval '1 day') returning id",Long.class,app,target);
  jdbc.update("insert into observation_diagnostics(session_id,kind,phase,evidence_json) select ?,'PRIMARY',phase,evidence_json from observation_diagnostics where session_id=? and kind='PRIMARY'",older,session);
  assertThat(preparation.canRetryObservation(app)).isTrue();
  assertThat(preparation.observationRetryWarning(app)).contains("may encounter");
  assertThat(preparation.retryObservation(app).session().id()).isNotEqualTo(session);
 }

}

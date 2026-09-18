package com.chengukargbo.careeros.preparation;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.UnexpectedRollbackException;
import org.springframework.transaction.support.TransactionTemplate;
import com.chengukargbo.careeros.generation.ApplicationGenerationContextService;
import com.chengukargbo.careeros.materials.GeneratedCoverLetterService;
import com.chengukargbo.careeros.automation.*;
import com.chengukargbo.careeros.questions.QuestionEnums.AnswerType;
import static com.chengukargbo.careeros.preparation.ObservationDtos.*;
import static com.chengukargbo.careeros.preparation.PreparationEnums.MaterialType;

@SpringBootTest @AutoConfigureMockMvc
class SnapshotRollbackRootCausePostgresTest {
 @Autowired JdbcTemplate jdbc;
 @Autowired PlatformTransactionManager transactions;
 @Autowired PreparationWorkerService workers;
 @Autowired FormObservationService observations;
 @Autowired GeneratedCoverLetterService generated;
 @Autowired PreparationReadinessReconciliationListener listener;
 @Autowired ObservationDiagnosticService diagnostics;
 @Autowired org.springframework.test.web.servlet.MockMvc mvc;
 @Autowired tools.jackson.databind.ObjectMapper json;
 @MockitoSpyBean ApplicationGenerationContextService contexts;
 @MockitoSpyBean ApplicationAutomationService automation;
 @MockitoSpyBean FormObservationSnapshotRepository snapshots;
 record Fixture(Long app,Long session) {}
 Fixture fixture(){
  Long job=jdbc.queryForObject("INSERT INTO job_opportunities(position_title,remote_type,salary_currency,priority,created_at,updated_at) VALUES ('Sanitized persistence fixture','REMOTE','USD',3,now(),now()) RETURNING id",Long.class);
  Long app=jdbc.queryForObject("INSERT INTO applications(job_opportunity_id,status,cover_letter_needed,created_at,updated_at) VALUES (?,'SAVED',false,now(),now()) RETURNING id",Long.class,job);
  Long target=jdbc.queryForObject("INSERT INTO application_form_targets(application_id,normalized_form_url,identity_source,last_confirmed_at,created_at,updated_at) VALUES (?,'https://example.test/application','USER',now(),now(),now()) RETURNING id",Long.class,app);
  Long session=jdbc.queryForObject("INSERT INTO application_preparation_sessions(application_id,form_target_id,state,started_at,last_progress_at,created_at,updated_at) VALUES (?,?,'COLLECTING_QUESTIONS',now(),now(),now(),now()) RETURNING id",Long.class,app,target);
  jdbc.update("INSERT INTO application_automation(application_id,state,submission_mode,ats_type,created_at,updated_at) VALUES (?,'NEEDS_ANSWERS','PREPARE_ONLY','UNKNOWN',now(),now())",app);
  return new Fixture(app,session);
 }
 // Reconstruct only the sanitized normalized shape, never historical provider facts.
 SnapshotInput input(){
  var questions=new ArrayList<QuestionInput>();var controls=new ArrayList<ContractControl>();
  for(int i=0;i<15;i++){
   String id="fixture-field-"+i;boolean required=i<10;
   var options=i<10?List.<OptionInput>of():List.of(new OptionInput(id+":a","a","Choice A",0),new OptionInput(id+":b","b","Choice B",1));
   questions.add(new QuestionInput(id,"Sanitized field "+i,i<10?AnswerType.TEXT:AnswerType.SINGLE_SELECT,required,i,options));
   controls.add(new ContractControl(id,required?Requiredness.REQUIRED:Requiredness.OPTIONAL,null,null,null));
  }
  controls.add(new ContractControl("fixture-cover",Requiredness.REQUIRED,null,null,false,5242880L));
  return new SnapshotInput(null,questions,List.of(new MaterialRequirementInput("fixture-cover",MaterialType.COVER_LETTER,"Cover Letter",true,"application/pdf,.pdf",15,"application")),
   new CustomObservationContract("1.0","fixture-form",controls,List.of(new RepeatedGroup("fixture-projects",List.of(),true)),true,"fixture-submit",0));
 }
 @Test void oldBeforeCommitReadinessLosesFirstMissingResumeExceptionAndRollsBackEntireSnapshot(){
  var first=new AtomicReference<Throwable>();var fixture=new AtomicReference<Fixture>();
  // Reintroduce the exact historical guard inside the real transactional proxy.
  // Increment 131 intentionally removes this guard in production; the proof must
  // not depend on today's user-controlled Profile default or extraction state.
  doAnswer(invocation->{try{Long appId=invocation.getArgument(0);if(jdbc.queryForObject("SELECT resume_material_id IS NULL FROM applications WHERE id=?",Boolean.class,appId))throw new com.chengukargbo.careeros.common.exception.BusinessValidationException("The application requires a selected resume authority");return invocation.callRealMethod();}catch(RuntimeException primary){first.compareAndSet(null,primary);throw primary;}}).when(contexts).build(anyLong(),isNull(),eq("Cover Letter"));
  assertThatThrownBy(()->new TransactionTemplate(transactions).execute(status->{var f=fixture();fixture.set(f);workers.observations(f.app,f.session,input());
   // Reproduce the exact removed readiness pattern with the same real transactional services.
   try{generated.ensureCurrent(f.app,"fixture-cover","Cover Letter");}catch(RuntimeException caughtAndContinued){}
   assertThat(status.isRollbackOnly()).isTrue();return null;})).isInstanceOf(UnexpectedRollbackException.class);
  assertThat(first.get()).isInstanceOf(com.chengukargbo.careeros.common.exception.BusinessValidationException.class).hasMessage("The application requires a selected resume authority");
  assertThat(jdbc.queryForObject("SELECT count(*) FROM form_observation_snapshots s JOIN application_form_targets t ON t.id=s.form_target_id WHERE t.application_id=?",Integer.class,fixture.get().app)).isZero();
  assertThat(jdbc.queryForObject("SELECT count(*) FROM applications WHERE id=?",Integer.class,fixture.get().app)).isZero();
 }
 @Test void repairedSixteenControlPipelineReadinessIsNonGeneratingAndFingerprintIsStable(){
  new TransactionTemplate(transactions).execute(status->{var f=fixture();var first=workers.observations(f.app,f.session,input());
   listener.reconcile(PreparationReadinessChanged.application(f.app));
   assertThat(status.isRollbackOnly()).isFalse();assertThat(first.activeQuestionCount()).isEqualTo(15);assertThat(first.materialRequirementCount()).isEqualTo(1);
   assertThat(jdbc.queryForObject("SELECT count(*) FROM observed_options o JOIN observed_questions q ON q.id=o.observed_question_id WHERE q.snapshot_id=?",Integer.class,first.id())).isEqualTo(10);
   assertThat(jdbc.queryForObject("SELECT custom_contract_json FROM form_observation_snapshots WHERE id=?",String.class,first.id())).contains("5242880","fixture-projects");
   var second=observations.reconcile(f.app,input());assertThat(second.fingerprint()).isEqualTo(first.fingerprint());
   verify(contexts,never()).build(anyLong(),any(),any());
   status.setRollbackOnly();return null;
  });
 }
 void cleanup(Fixture f){
  Long job=jdbc.queryForObject("SELECT job_opportunity_id FROM applications WHERE id=?",Long.class,f.app);
  jdbc.update("DELETE FROM observation_diagnostics WHERE session_id=?",f.session);
  jdbc.update("DELETE FROM observation_worker_launches WHERE session_id=?",f.session);
  jdbc.update("DELETE FROM applications WHERE id=? AND job_opportunity_id=?",f.app,job);
  jdbc.update("DELETE FROM job_opportunities WHERE id=? AND position_title='Sanitized persistence fixture'",job);
 }
 @Test void realBeforeCommitConstraintFailureRollsBackSnapshotButPrimaryDiagnosticSurvivesHttp() throws Exception {
  var f=new TransactionTemplate(transactions).execute(status->fixture());
  try{
   var phase=ObservationDiagnosticDtos.Phase.SNAPSHOT_PERSISTENCE;
   diagnostics.progress(f.app,f.session,new ObservationDiagnosticDtos.Evidence(ObservationDiagnosticDtos.Provider.CORPORATE_TOOLS,phase,phase,true,true,16,true,true,false,false,java.time.OffsetDateTime.now(),null,null,null,false));
   doAnswer(invocation->{if(invocation.getArgument(0).equals(f.app))jdbc.update("INSERT INTO observation_worker_launches(session_id) VALUES (-1)");return invocation.callRealMethod();}).when(automation).recalculate(anyLong());
   mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/applications/"+f.app+"/preparation/sessions/"+f.session+"/observations")
    .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content(json.writeValueAsString(input())))
    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isInternalServerError())
    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.snapshotPersistenceFailure.stage").value("READINESS_RECONCILIATION"))
    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.observationFailureReason").value("DATABASE_CONSTRAINT_REJECTED"));
   assertThat(jdbc.queryForObject("SELECT count(*) FROM form_observation_snapshots WHERE preparation_session_id=?",Integer.class,f.session)).isZero();
   String retained=jdbc.queryForObject("SELECT evidence_json FROM observation_diagnostics WHERE session_id=? AND kind='PRIMARY'",String.class,f.session);
   assertThat(retained).contains("DataIntegrityViolationException","READINESS_RECONCILIATION","DATABASE_CONSTRAINT_REJECTED","\"snapshotIdentityAllocated\": true","\"childPersistenceBegan\": true","\"rollbackOnlyObserved\": true");
   assertThat(retained).doesNotContain("INSERT INTO","observation_worker_launches","UnexpectedRollbackException");
   assertThat(jdbc.queryForObject("SELECT state FROM application_preparation_sessions WHERE id=?",String.class,f.session)).isEqualTo("FAILED");
   assertThat(jdbc.queryForObject("SELECT count(*) FROM preparation_session_events WHERE session_id=? AND event_type='SESSION_FAILED'",Integer.class,f.session)).isEqualTo(1);
  }finally{cleanup(f);}
 }
 @Test void firstParentInsertConstraintRetainsRootWithoutInventingChildPersistence() throws Exception {
  var f=new TransactionTemplate(transactions).execute(status->fixture());
  try{
   Long target=jdbc.queryForObject("SELECT form_target_id FROM application_preparation_sessions WHERE id=?",Long.class,f.session);
   jdbc.update("INSERT INTO form_observation_snapshots(form_target_id,sequence_number,snapshot_fingerprint,observed_at,created_at) VALUES (?,1,?,now(),now())",target,"a".repeat(64));
   // Deliberately inject a stale sequence preflight to exercise the real PostgreSQL unique constraint.
   doReturn(Optional.empty()).when(snapshots).findFirstByFormTargetApplicationIdOrderBySequenceNumberDesc(f.app);
   mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/applications/"+f.app+"/preparation/sessions/"+f.session+"/observations")
    .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content(json.writeValueAsString(input())))
    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isInternalServerError())
    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.snapshotPersistenceFailure.stage").value("SNAPSHOT_FLUSH"))
    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.snapshotPersistenceFailure.snapshotIdentityAllocated").value(false))
    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.snapshotPersistenceFailure.childPersistenceBegan").value(false))
    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.observationFailureReason").value("DATABASE_DUPLICATE_ID"));
   assertThat(jdbc.queryForObject("SELECT count(*) FROM form_observation_snapshots WHERE preparation_session_id=?",Integer.class,f.session)).isZero();
   assertThat(jdbc.queryForObject("SELECT evidence_json FROM observation_diagnostics WHERE session_id=? AND kind='PRIMARY'",String.class,f.session)).contains("SNAPSHOT_FLUSH","DATABASE_DUPLICATE_ID");
  }finally{cleanup(f);}
 }
}

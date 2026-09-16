package com.chengukargbo.careeros.preparation;
import static org.assertj.core.api.Assertions.*;
import java.time.OffsetDateTime;import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;import org.springframework.transaction.annotation.Transactional;
import jakarta.persistence.EntityManager;import tools.jackson.databind.ObjectMapper;
import static com.chengukargbo.careeros.preparation.ObservationDiagnosticDtos.*;
@SpringBootTest @Transactional
class ObservationDiagnosticPostgresTest {
 @Autowired ObservationDiagnosticService service;@Autowired JdbcTemplate jdbc;@Autowired EntityManager entities;
 record Fixture(Long app,Long target,Long session){}
 Fixture fixture(String state){
  var job=jdbc.queryForObject("INSERT INTO job_opportunities(position_title,remote_type,salary_currency,priority,created_at,updated_at) VALUES ('Observation fixture','REMOTE','USD',3,now(),now()) RETURNING id",Long.class);
  var app=jdbc.queryForObject("INSERT INTO applications(job_opportunity_id,status,cover_letter_needed,created_at,updated_at) VALUES (?,'SAVED',false,now(),now()) RETURNING id",Long.class,job);
  var target=jdbc.queryForObject("INSERT INTO application_form_targets(application_id,normalized_form_url,identity_source,last_confirmed_at,created_at,updated_at) VALUES (?,'https://example.test/application','USER',now(),now(),now()) RETURNING id",Long.class,app);
  var session=jdbc.queryForObject("INSERT INTO application_preparation_sessions(application_id,form_target_id,state,started_at,last_progress_at,created_at,updated_at) VALUES (?,?,?,now(),now(),now(),now()) RETURNING id",Long.class,app,target,state);
  return new Fixture(app,target,session);
 }
 Evidence evidence(Phase phase,Category category,boolean secondary){return new Evidence(Provider.CORPORATE_TOOLS,phase,phase,true,phase!=Phase.SCHEMA_CAPTURE,3,phase==Phase.CONTROL_NORMALIZATION,phase==Phase.SNAPSHOT_PERSISTENCE,false,false,OffsetDateTime.now(),category,ExceptionType.Error,null,secondary);}
 @Test void primaryAndSecondaryCommitAtomicallyAndFallbackNeverOverwrites(){
  var f=fixture("COLLECTING_QUESTIONS");service.failure(f.app,f.session,evidence(Phase.SCHEMA_CAPTURE,Category.CUSTOM_VALIDATION_UNSUPPORTED,true));entities.flush();
  assertThat(jdbc.queryForObject("SELECT state FROM application_preparation_sessions WHERE id=?",String.class,f.session)).isEqualTo("FAILED");
  var rows=service.read(f.app,f.session);assertThat(rows).hasSize(2);assertThat(rows.get(0).get("evidence_json").toString()).contains("CUSTOM_VALIDATION_UNSUPPORTED");assertThat(rows.get(1).get("evidence_json").toString()).contains("FAILURE_REPORTING_FAILED");
  service.workerExited(f.app,f.session,null);assertThat(service.read(f.app,f.session)).hasSize(2);
  assertThat(jdbc.queryForObject("SELECT count(*) FROM preparation_session_events WHERE session_id=? AND event_type='SESSION_FAILED'",Integer.class,f.session)).isEqualTo(1);
 }
 @Test void unexpectedExitUsesLatestProgressIncludingRepeatedPhaseCounts(){
  var f=fixture("COLLECTING_QUESTIONS");service.progress(f.app,f.session,evidence(Phase.CONTROL_COLLECTION,null,false));service.progress(f.app,f.session,evidence(Phase.SCHEMA_CAPTURE,null,false));service.progress(f.app,f.session,evidence(Phase.CONTROL_COLLECTION,null,false));
  service.workerExited(f.app,f.session,null);entities.flush();var rows=service.read(f.app,f.session);assertThat(rows).hasSize(4);
  assertThat(rows.getLast().get("evidence_json").toString()).contains("WORKER_EXITED","CONTROL_COLLECTION","\"controlCount\":3");
  assertThat(jdbc.queryForObject("SELECT count(*) FROM form_observation_snapshots WHERE preparation_session_id=?",Integer.class,f.session)).isZero();
 }
 @Test void acceptedSnapshotWinsOverLostHttpAcknowledgement(){
  var f=fixture("COLLECTING_QUESTIONS");jdbc.update("INSERT INTO form_observation_snapshots(form_target_id,preparation_session_id,sequence_number,snapshot_fingerprint,observed_at,created_at) VALUES (?,?,1,?,now(),now())",f.target,f.session,"a".repeat(64));
  service.workerExited(f.app,f.session,evidence(Phase.SNAPSHOT_PERSISTENCE,Category.OBSERVATION_PERSISTENCE_FAILED,false));assertThat(service.read(f.app,f.session)).isEmpty();
 }
 @Test void workerClaimIsDurableAndSingleUse(){
  var f=fixture("INITIALIZED");service.claim(f.app,f.session);assertThatThrownBy(()->service.claim(f.app,f.session)).hasMessageContaining("already launched");
 }
 @Test void wrongApplicationAndMutationFactsFailClosed(){
  var f=fixture("COLLECTING_QUESTIONS");assertThatThrownBy(()->service.failure(f.app+1000000,f.session,evidence(Phase.CONTROL_COLLECTION,Category.OBSERVATION_INTERNAL_ERROR,false))).hasMessageContaining("invalid");
  var e=evidence(Phase.CONTROL_COLLECTION,Category.OBSERVATION_INTERNAL_ERROR,false);
  assertThatThrownBy(()->service.failure(f.app,f.session,new Evidence(e.provider(),e.phase(),e.operation(),true,true,3,false,false,false,true,e.observedAt(),e.category(),e.exceptionType(),null,false))).hasMessageContaining("invalid");assertThat(service.read(f.app,f.session)).isEmpty();
 }
 @Test void allFailureBoundariesPersistWithNoSnapshot(){
  for(var phase:Phase.values()){var f=fixture("COLLECTING_QUESTIONS");service.failure(f.app,f.session,evidence(phase,phase==Phase.SNAPSHOT_PERSISTENCE?Category.OBSERVATION_PERSISTENCE_FAILED:Category.CUSTOM_REQUIREDNESS_UNRESOLVED,false));entities.flush();
   assertThat(service.read(f.app,f.session).getFirst().get("phase")).isEqualTo(phase.name());assertThat(jdbc.queryForObject("SELECT count(*) FROM form_observation_snapshots WHERE preparation_session_id=?",Integer.class,f.session)).isZero();}
 }
 @Test void previousDynamicProviderCodeWasNotABackendEnum(){
  assertThatThrownBy(()->PreparationEnums.ProviderFailureCode.valueOf("CORPORATE_TOOLS_OBSERVATION_PERSIST_FAILED")).isInstanceOf(IllegalArgumentException.class);
  assertThat(new ObjectMapper().writeValueAsString(evidence(Phase.SNAPSHOT_PERSISTENCE,Category.OBSERVATION_PERSISTENCE_FAILED,false))).doesNotContain("CORPORATE_TOOLS_OBSERVATION_PERSIST_FAILED");
 }
}

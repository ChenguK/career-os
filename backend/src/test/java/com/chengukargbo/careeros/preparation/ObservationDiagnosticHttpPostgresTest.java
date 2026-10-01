package com.chengukargbo.careeros.preparation;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest @AutoConfigureMockMvc @Transactional
class ObservationDiagnosticHttpPostgresTest {
 @Autowired MockMvc mvc;
 @Autowired JdbcTemplate jdbc;
 @Autowired ObjectMapper json;
 record Fixture(Long app,Long session) {}
 Fixture fixture(){
  Long job=jdbc.queryForObject("INSERT INTO job_opportunities(position_title,remote_type,salary_currency,priority,created_at,updated_at) VALUES ('Offline HTTP fixture','REMOTE','USD',3,now(),now()) RETURNING id",Long.class);
  Long app=jdbc.queryForObject("INSERT INTO applications(job_opportunity_id,status,cover_letter_needed,created_at,updated_at) VALUES (?,'SAVED',false,now(),now()) RETURNING id",Long.class,job);
  Long target=jdbc.queryForObject("INSERT INTO application_form_targets(application_id,normalized_form_url,identity_source,last_confirmed_at,created_at,updated_at) VALUES (?,'https://example.test/application','USER',now(),now(),now()) RETURNING id",Long.class,app);
  Long session=jdbc.queryForObject("INSERT INTO application_preparation_sessions(application_id,form_target_id,state,started_at,last_progress_at,created_at,updated_at) VALUES (?,?,'OPENING',now(),now(),now(),now()) RETURNING id",Long.class,app,target);
  return new Fixture(app,session);
 }
 @SuppressWarnings("unchecked") List<Map<String,Object>> workerPayloads() throws Exception {
  String node=System.getenv().getOrDefault("CAREEROS_WORKER_NODE","node");
  var version=new ProcessBuilder(node,"--version").redirectErrorStream(true).start();
  String resolvedVersion=new String(version.getInputStream().readAllBytes(),java.nio.charset.StandardCharsets.UTF_8).trim();
  assertThat(version.waitFor()).as("Unable to execute configured worker Node runtime: "+node).isZero();
  assertThat(resolvedVersion).as("Backend observation-contract tests require Node 20; use scripts/test-backend.sh")
   .matches("v20\\..+");
  var process=new ProcessBuilder(node,"scripts/observationContractPayloads.mjs")
   .directory(Path.of("../careeros-worker").toFile()).redirectErrorStream(true).start();
  String output=new String(process.getInputStream().readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);
  assertThat(process.waitFor()).as(output).isZero();
  return (List<Map<String,Object>>)(List<?>)json.readValue(output,List.class);
 }
 String route(Fixture f,String action){return "/api/applications/"+f.app+"/preparation/sessions/"+f.session+"/observation-diagnostics/"+action;}
 void send(Fixture f,String action,Map<String,Object> payload,int expected) throws Exception {
  mvc.perform(post(route(f,action)).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(payload))).andExpect(status().is(expected));
 }
 List<Map<String,Object>> rows(Fixture f){return jdbc.queryForList("SELECT kind,evidence_json FROM observation_diagnostics WHERE session_id=? ORDER BY id",f.session);}
 @Test void session2659ActualWorkerFirstCheckpointBindsAndPersistsWithoutFailureMetadata() throws Exception {
  var f=fixture();var p=workerPayloads().getFirst();
  assertThat(p).doesNotContainKeys("reportingFailed","category","reportingHttpStatus");
  send(f,"progress",p,204);
  assertThat(rows(f)).hasSize(1);assertThat(rows(f).getFirst().get("kind")).isEqualTo("PROGRESS");
  assertThat(rows(f).getFirst().get("evidence_json").toString()).contains("FORM_DISCOVERY","\"reportingFailed\":false");
  assertThat(jdbc.queryForObject("SELECT state FROM application_preparation_sessions WHERE id=?",String.class,f.session)).isEqualTo("OPENING");
  assertThat(jdbc.queryForObject("SELECT count(*) FROM preparation_session_events WHERE session_id=?",Integer.class,f.session)).isZero();
 }
 @Test void actualWorkerSixPhasePayloadsAndMinimumTruthfulKnowledgePassHttp() throws Exception {
  var payloads=workerPayloads();var f=fixture();
  for(var p:payloads.subList(0,6)){var minimum=new LinkedHashMap<>(p);minimum.remove("controlCount");send(f,"progress",minimum,204);send(f,"progress",p,204);}
  assertThat(rows(f)).hasSize(12);assertThat(rows(f).getLast().get("evidence_json").toString()).contains("SNAPSHOT_PERSISTENCE","\"controlCount\":16","\"persistenceBegan\":true");
 }
 @Test void optionalReportingBooleanAbsenceNullAndFalseAreEquivalentButTrueIsNotProgress() throws Exception {
  var f=fixture();var p=new LinkedHashMap<>(workerPayloads().getFirst());
  send(f,"progress",p,204);p.put("reportingFailed",null);send(f,"progress",p,204);
  p.put("reportingFailed",false);p.put("controlCount",0);send(f,"progress",p,204);
  p.put("reportingFailed",true);send(f,"progress",p,400);assertThat(rows(f)).hasSize(3);
 }
 @Test void actualWorkerPrimaryAndSecondaryFailuresRemainSeparateAndImmutable() throws Exception {
  var payloads=workerPayloads();var f=fixture();send(f,"failure",payloads.get(7),204);
  assertThat(rows(f)).hasSize(2);assertThat(rows(f).getFirst().get("evidence_json").toString()).contains("OBSERVATION_INTERNAL_ERROR");
  assertThat(rows(f).getLast().get("evidence_json").toString()).contains("FAILURE_REPORTING_FAILED","503");
  send(f,"failure",payloads.get(6),204);assertThat(rows(f)).hasSize(2);
 }
 @Test void failureOnlyFieldsMayBeOmittedAndUnknownSecondaryTransportStatusIsAllowed() throws Exception {
  for(Boolean reporting:Arrays.asList(null,false,true)){
   var f=fixture();var p=new LinkedHashMap<>(workerPayloads().get(6));
   p.remove("reason");p.remove("httpStatus");p.remove("reportingHttpStatus");p.remove("exceptionType");
   if(reporting==null)p.remove("reportingFailed");else p.put("reportingFailed",reporting);
   send(f,"failure",p,204);assertThat(rows(f)).hasSize(Boolean.TRUE.equals(reporting)?2:1);
  }
 }
 @Test void requiredFactsAndIdentifiersRemainFailClosed() throws Exception {
  var base=workerPayloads().getFirst();var f=fixture();
  for(String field:List.of("provider","phase","operation","observedAt","formDiscovered","collectionBegan","normalizationBegan","persistenceBegan","persistenceCompleted","providerMutated")){
   var p=new LinkedHashMap<>(base);p.remove(field);send(f,"progress",p,400);
  }
  var p=new LinkedHashMap<>(base);p.put("providerMutated",true);send(f,"progress",p,400);
  p=new LinkedHashMap<>(base);p.put("controlCount",-1);send(f,"progress",p,400);
  p=new LinkedHashMap<>(base);p.put("phase","NOT_A_PHASE");send(f,"progress",p,400);
  send(new Fixture(f.app+1000000,f.session),"progress",base,400);
  send(f,"failure",base,400);assertThat(rows(f)).isEmpty();
 }
}

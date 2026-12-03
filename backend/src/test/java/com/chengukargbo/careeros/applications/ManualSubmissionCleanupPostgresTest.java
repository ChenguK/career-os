package com.chengukargbo.careeros.applications;
import java.util.UUID;import static org.assertj.core.api.Assertions.*;
import org.junit.jupiter.api.Test;import org.springframework.beans.factory.annotation.Autowired;import org.springframework.boot.test.context.SpringBootTest;import org.springframework.jdbc.core.JdbcTemplate;import org.springframework.transaction.annotation.Transactional;import jakarta.persistence.EntityManager;
@SpringBootTest @Transactional class ManualSubmissionCleanupPostgresTest {
 @Autowired JdbcTemplate jdbc;@Autowired ManualSubmissionCleanupService cleanup;@Autowired EntityManager em;
 @Test void cleanupIsScopedIdempotentAndPreservesOtherApplication(){
  Long a=fixture(),b=fixture();Long batch=jdbc.queryForObject("insert into automation_batches(status,human_availability_mode) values('PAUSED','ASK_EACH_TIME') returning id",Long.class);
  jdbc.update("insert into application_batch_items(batch_id,application_id,queue_order,state,compact_reason) values(?,?,0,'WAITING_FOR_HUMAN','MANUAL'),(?,?,1,'WAITING_FOR_HUMAN','MANUAL')",batch,a,batch,b);
  cleanup.cleanup(a);em.flush();em.clear();cleanup.cleanup(a);em.flush();em.clear();
  assertThat(jdbc.queryForObject("select state from supervised_browser_sessions where application_id=?",String.class,a)).isEqualTo("CANCELLED");
  assertThat(jdbc.queryForObject("select command_version from supervised_browser_sessions where application_id=?",Integer.class,a)).isEqualTo(1);
  assertThat(jdbc.queryForObject("select state from supervised_browser_sessions where application_id=?",String.class,b)).isEqualTo("WAITING_FOR_HUMAN");
  assertThat(jdbc.queryForObject("select state from application_human_review_tasks where application_id=?",String.class,a)).isEqualTo("RESOLVED");
  assertThat(jdbc.queryForObject("select state from application_human_review_tasks where application_id=?",String.class,b)).isEqualTo("IN_PROGRESS");
  assertThat(jdbc.queryForObject("select state from application_batch_items where application_id=?",String.class,a)).isEqualTo("SKIPPED");
  assertThat(jdbc.queryForObject("select state from application_batch_items where application_id=?",String.class,b)).isEqualTo("WAITING_FOR_HUMAN");
 }
 @Test void recordingManualOutcomeNeverRewritesIndeterminateUploadEvidence(){
  Long app=fixture();Long prep=jdbc.queryForObject("select preparation_session_id from supervised_browser_sessions where application_id=?",Long.class,app);
  Long target=jdbc.queryForObject("select form_target_id from application_preparation_sessions where id=?",Long.class,prep);
  Long snapshot=jdbc.queryForObject("insert into form_observation_snapshots(form_target_id,preparation_session_id,sequence_number,snapshot_fingerprint,observed_at,created_at) values(?,?,1,repeat('b',64),now(),now()) returning id",Long.class,target,prep);
  Long approval=jdbc.queryForObject("insert into preparation_approvals(application_id,session_id,snapshot_id,snapshot_fingerprint,schema_version,plan_hash,version_number,approval_source,approved_at,created_at) values(?,?,?,repeat('b',64),'1',repeat('a',64),1,'USER',now(),now()) returning id",Long.class,app,prep,snapshot);
  UUID operation=UUID.randomUUID();jdbc.update("insert into provider_upload_operations(id,application_id,preparation_approval_id,scope_hash,scope_json,state,expires_at,safe_message) values(?,?,?,repeat('c',64),'{}','INDETERMINATE',now()-interval '1 day','Earlier upload uncertain')",operation,app,approval);
  String before=jdbc.queryForObject("select to_jsonb(p)::text from provider_upload_operations p where id=?",String.class,operation);
  cleanup.cleanup(app);em.flush();
  assertThat(jdbc.queryForObject("select to_jsonb(p)::text from provider_upload_operations p where id=?",String.class,operation)).isEqualTo(before);
  assertThat(jdbc.queryForObject("select count(*) from provider_upload_operation_reconciliations where operation_id=?",Integer.class,operation)).isZero();
 }
 private Long fixture(){
  Long job=jdbc.queryForObject("insert into job_opportunities(position_title,remote_type,salary_currency,priority,created_at,updated_at) values('Cleanup fixture','REMOTE','USD',3,now(),now()) returning id",Long.class);
  Long app=jdbc.queryForObject("insert into applications(job_opportunity_id,status,cover_letter_needed,application_date,created_at,updated_at) values(?,'APPLIED',false,current_date,now(),now()) returning id",Long.class,job);
  Long target=jdbc.queryForObject("insert into application_form_targets(application_id,normalized_form_url,identity_source,last_confirmed_at,created_at,updated_at) values(?,'https://example.test/apply','USER',now(),now(),now()) returning id",Long.class,app);
  Long prep=jdbc.queryForObject("insert into application_preparation_sessions(application_id,form_target_id,state,started_at,last_progress_at,created_at,updated_at) values(?,?,'READY_FOR_REVIEW',now(),now(),now(),now()) returning id",Long.class,app,target);
  jdbc.update("insert into supervised_browser_sessions(opaque_id,application_id,preparation_session_id,state,command,last_seen_at,created_at) values(?,?,?,'WAITING_FOR_HUMAN','NONE',now(),now())",UUID.randomUUID().toString(),app,prep);
  jdbc.update("insert into application_human_review_tasks(application_id,category,compact_status,explanation,state,preparation_session_id) values(?,'PROVIDER_MANUAL_ACTION','MANUAL','Fixture','IN_PROGRESS',?)",app,prep);return app;
 }
}

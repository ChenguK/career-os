package com.chengukargbo.careeros.preparation;

import static org.assertj.core.api.Assertions.assertThat;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest @Transactional
class ManualReviewContinuationPostgresTest {
 @Autowired JdbcTemplate jdbc;
 @Test void boundedRestorationCapabilityAndItemsPersistThroughPostgres(){
  Long job=jdbc.queryForObject("insert into job_opportunities(position_title,remote_type,salary_currency,priority,created_at,updated_at) values('Continuation fixture','REMOTE','USD',3,now(),now()) returning id",Long.class);
  Long app=jdbc.queryForObject("insert into applications(job_opportunity_id,status,cover_letter_needed,created_at,updated_at) values(?,'SAVED',false,now(),now()) returning id",Long.class,job);
  Long target=jdbc.queryForObject("insert into application_form_targets(application_id,normalized_form_url,identity_source,last_confirmed_at,created_at,updated_at) values(?,'https://example.test/continuation','USER',now(),now(),now()) returning id",Long.class,app);
  Long session=jdbc.queryForObject("insert into application_preparation_sessions(application_id,form_target_id,state,started_at,last_progress_at,completed_at,current_page,checkpoint,checkpoint_snapshot_hash,created_at,updated_at) values(?,?,'READY_FOR_REVIEW',now(),now(),now(),'application','questions-reviewed',repeat('a',64),now(),now()) returning id",Long.class,app,target);
  Long snapshot=jdbc.queryForObject("insert into form_observation_snapshots(form_target_id,preparation_session_id,sequence_number,snapshot_fingerprint,observed_at,created_at) values(?,?,1,repeat('a',64),now(),now()) returning id",Long.class,target,session);
  Long approval=jdbc.queryForObject("insert into preparation_approvals(application_id,session_id,snapshot_id,snapshot_fingerprint,schema_version,plan_hash,version_number,approval_source,approved_at,created_at) values(?,?,?,repeat('a',64),'1',repeat('b',64),1,'USER',now(),now()) returning id",Long.class,app,session,snapshot);
  Long plan=jdbc.queryForObject("insert into approved_field_plans(session_id,generated_at,created_at) values(?,now(),now()) returning id",Long.class,session);
  Long authorization=jdbc.queryForObject("insert into text_restoration_authorizations(application_id,session_id,snapshot_id,snapshot_fingerprint,preparation_approval_id,approval_version,approved_plan_hash,approved_field_plan_id,expected_field_count,authorization_source,operation,issued_at,expires_at,refill_authorized,upload_authorized,contextual_answer_authorized,submission_authorized) values(?,?,?,repeat('a',64),?,1,repeat('b',64),?,3,'USER','TEXT_RESTORATION_ONLY',now(),now()+interval '15 minutes',true,false,false,false) returning id",Long.class,app,session,snapshot,approval,plan);
  jdbc.update("insert into text_restoration_authorization_items(authorization_id,external_id,canonical_key,input_type,approved_value,display_order) values(?,'field-one','one','TEXT','sanitized',0),(?,'field-two','two','TEXT','sanitized',1),(?,'field-three','three','TEXT','sanitized',2)",authorization,authorization,authorization);
  assertThat(jdbc.queryForObject("select count(*) from text_restoration_authorization_items where authorization_id=?",Integer.class,authorization)).isEqualTo(3);
  assertThat(jdbc.queryForMap("select refill_authorized,upload_authorized,contextual_answer_authorized,submission_authorized from text_restoration_authorizations where id=?",authorization)).containsEntry("refill_authorized",true).containsEntry("upload_authorized",false).containsEntry("contextual_answer_authorized",false).containsEntry("submission_authorized",false);
  jdbc.update("insert into text_restoration_progress_events(authorization_id,application_id,session_id,snapshot_id,provider,form_target_id,external_id,control_type,phase,progress_state,operation,interaction_began,control_changed,occurred_at) values(?,?,?,?, 'ASHBY',?, 'field-one','TEXT','INTERACTING','RESTORED','RESTORE_CAPTURED_VALUE',true,true,now()),(?,?,?,?, 'ASHBY',?, 'field-two','TEXT','LOCATING','NOT_ATTEMPTED','RESTORE_CAPTURED_VALUE',false,false,now())",authorization,app,session,snapshot,target,authorization,app,session,snapshot,target);
  jdbc.update("insert into text_restoration_progress_events(authorization_id,application_id,session_id,snapshot_id,provider,form_target_id,external_id,control_type,phase,progress_state,operation,failure_category,safe_message,interaction_began,control_changed,occurred_at) values(?,?,?,?, 'ASHBY',?, 'field-three','TEXT','READBACK','FAILED','VERIFY_CAPTURED_VALUE','READBACK_MISMATCH','CareerOS could not verify provider field field-three.',true,true,now())",authorization,app,session,snapshot,target);
  assertThat(jdbc.queryForList("select external_id,progress_state from text_restoration_progress_events where authorization_id=? order by id",authorization)).extracting(row->row.get("progress_state")).containsExactly("RESTORED","NOT_ATTEMPTED","FAILED");
 }
}

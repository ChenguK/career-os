package com.chengukargbo.careeros.humanreview;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@Transactional
class RecoveryLifecyclePersistencePostgresTest {
    @Autowired JdbcTemplate jdbc;

    @Test
    void endedDispatchLifecycleDoesNotBlockFreshLifecycleForSameRecoveryOperation() {
        Long job = jdbc.queryForObject("""
            insert into job_opportunities(position_title,remote_type,salary_currency,priority,created_at,updated_at)
            values('Recovery lifecycle fixture','REMOTE','USD',3,now(),now()) returning id
            """, Long.class);
        Long app = jdbc.queryForObject("""
            insert into applications(job_opportunity_id,status,cover_letter_needed,created_at,updated_at)
            values(?,'SAVED',false,now(),now()) returning id
            """, Long.class, job);
        Long target = jdbc.queryForObject("""
            insert into application_form_targets(application_id,normalized_form_url,identity_source,last_confirmed_at,created_at,updated_at)
            values(?,'https://example.test/recovery-lifecycle','USER',now(),now(),now()) returning id
            """, Long.class, app);
        Long session = jdbc.queryForObject("""
            insert into application_preparation_sessions(application_id,form_target_id,state,started_at,last_progress_at,completed_at,current_page,checkpoint,checkpoint_snapshot_hash,created_at,updated_at)
            values(?,?,'READY_FOR_REVIEW',now(),now(),now(),'application','questions-reviewed',repeat('a',64),now(),now()) returning id
            """, Long.class, app, target);
        Long snapshot = jdbc.queryForObject("""
            insert into form_observation_snapshots(form_target_id,preparation_session_id,sequence_number,snapshot_fingerprint,observed_at,created_at)
            values(?,?,1,repeat('a',64),now(),now()) returning id
            """, Long.class, target, session);
        Long approval = jdbc.queryForObject("""
            insert into preparation_approvals(application_id,session_id,snapshot_id,snapshot_fingerprint,schema_version,plan_hash,version_number,approval_source,approved_at,created_at)
            values(?,?,?,repeat('a',64),'1',repeat('b',64),1,'USER',now(),now()) returning id
            """, Long.class, app, session, snapshot);
        Long plan = jdbc.queryForObject("""
            insert into approved_field_plans(session_id,generated_at,created_at) values(?,now(),now()) returning id
            """, Long.class, session);
        Long historicalLifecycle = lifecycle(app, session, null, null, "FAILED", true);
        Long task = jdbc.queryForObject("""
            insert into application_human_review_tasks(application_id,category,compact_status,explanation,state,preparation_session_id,
              created_at,updated_at,owner_key,supervised_browser_session_id,intervention_state,boundary_key,recovery_required_at,recovery_reason_code)
            values(?,'COMPLETE_HUMAN_CHALLENGE','CAPTCHA','Fixture','IN_PROGRESS',?,now(),now(),'PRIMARY',?,
              'RECOVERY_REQUIRED','HUMAN_CHALLENGE:CAPTCHA',now(),'OWNING_LIFECYCLE_ENDED_BEFORE_POST_HUMAN_VERIFICATION') returning id
            """, Long.class, app, session, historicalLifecycle);
        Long operation = jdbc.queryForObject("""
            insert into human_intervention_recovery_operations(application_id,preparation_session_id,source_human_review_task_id,
              historical_supervised_browser_session_id,snapshot_id,snapshot_fingerprint,preparation_approval_id,approval_version,
              approved_field_plan_id,approved_plan_hash,idempotency_key,recovery_scope_hash,restore_approved_text,
              reconstruct_approved_material,create_supervised_lifecycle,return_to_human_boundary,submission_authorized,state,
              requested_at,authorized_at,authorized_by,authorization_expires_at,started_at,created_at,updated_at)
            values(?,?,?,?,?,repeat('a',64),?,1,?,repeat('b',64),repeat('c',64),repeat('d',64),true,true,true,true,false,
              'STARTING',now(),now(),'CURRENT_USER',now()+interval '15 minutes',now(),now(),now()) returning id
            """, Long.class, app, session, task, historicalLifecycle, snapshot, approval, plan);

        Long firstDispatch = dispatch(operation, 1, "ABANDONED", true);
        Long endedRecoveryLifecycle = lifecycle(app, session, operation, firstDispatch, "FAILED", true);
        jdbc.update("update human_intervention_recovery_dispatch_attempts set supervised_browser_session_id=? where id=?",
            endedRecoveryLifecycle, firstDispatch);

        Long secondDispatch = dispatch(operation, 2, "CLAIMED", false);
        Long activeRecoveryLifecycle = lifecycle(app, session, operation, secondDispatch, "INITIALIZED", false);
        jdbc.update("update human_intervention_recovery_dispatch_attempts set supervised_browser_session_id=? where id=?",
            activeRecoveryLifecycle, secondDispatch);

        assertThat(jdbc.queryForObject("""
            select count(*) from supervised_browser_sessions
            where human_intervention_recovery_operation_id=?
            """, Integer.class, operation)).isEqualTo(2);
        assertThat(jdbc.queryForObject("""
            select count(*) from supervised_browser_sessions
            where human_intervention_recovery_operation_id=? and ended_at is null
            """, Integer.class, operation)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
            select human_intervention_recovery_dispatch_attempt_id from supervised_browser_sessions where id=?
            """, Long.class, activeRecoveryLifecycle)).isEqualTo(secondDispatch);
        assertThat(jdbc.queryForObject("""
            select submission_authorized from human_intervention_recovery_operations where id=?
            """, Boolean.class, operation)).isFalse();
    }

    private Long dispatch(Long operation, int ordinal, String state, boolean terminal) {
        return jdbc.queryForObject("""
            insert into human_intervention_recovery_dispatch_attempts(recovery_operation_id,dispatch_id,attempt_ordinal,state,
              claimant_id,created_at,claimed_at,lease_expires_at,heartbeat_at,terminal_at,safe_classification,updated_at)
            values(?,gen_random_uuid(),?,?, 'CAREEROS_BACKEND',now(),now(),now()+interval '2 minutes',now(),
              case when ? then now() else null end,case when ? then 'FIXTURE_ABANDONED' else null end,now()) returning id
            """, Long.class, operation, ordinal, state, terminal, terminal);
    }

    private Long lifecycle(Long app, Long session, Long operation, Long dispatch, String state, boolean ended) {
        return jdbc.queryForObject("""
            insert into supervised_browser_sessions(opaque_id,application_id,preparation_session_id,state,command,command_version,
              last_seen_at,ended_at,created_at,human_intervention_recovery_operation_id,human_intervention_recovery_dispatch_attempt_id,
              terminal_classification,terminal_message,terminal_observed_at)
            values(gen_random_uuid()::text,?,?,?,'NONE',0,now(),case when ? then now() else null end,now(),?,?,
              case when ? then 'FIXTURE_TERMINAL' else null end,case when ? then 'Terminal test fixture' else null end,
              case when ? then now() else null end) returning id
            """, Long.class, app, session, state, ended, operation, dispatch, ended, ended, ended);
    }
}

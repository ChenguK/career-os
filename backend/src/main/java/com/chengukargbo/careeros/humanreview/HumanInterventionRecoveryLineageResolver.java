package com.chengukargbo.careeros.humanreview;

import com.chengukargbo.careeros.common.exception.BusinessValidationException;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
class HumanInterventionRecoveryLineageResolver {
    private final JdbcTemplate jdbc;

    HumanInterventionRecoveryLineageResolver(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    HumanInterventionRecoveryOperation.Lineage resolve(Long applicationId, Long taskId) {
        var rows =
                jdbc.queryForList(
                        """
            select t.application_id,t.preparation_session_id,t.id task_id,t.supervised_browser_session_id lifecycle_id,
                   a.id approval_id,a.snapshot_id,a.snapshot_fingerprint,a.version_number,p.id plan_id,a.plan_hash,
                   (select r.id from material_verification_recovery_assessments r
                    where r.application_id=t.application_id and r.preparation_session_id=t.preparation_session_id
                    order by r.assessed_at desc,r.id desc limit 1) recovery_assessment_id
              from application_human_review_tasks t
              join preparation_approvals a on a.application_id=t.application_id and a.session_id=t.preparation_session_id
              join approved_field_plans p on p.session_id=t.preparation_session_id
             where t.id=? and t.application_id=?
               and not exists(select 1 from preparation_approvals newer where newer.application_id=a.application_id and newer.version_number>a.version_number)
            """,
                        taskId,
                        applicationId);
        if (rows.size() != 1) {
            throw new BusinessValidationException(
                    "Authoritative recovery lineage is unavailable or ambiguous");
        }
        Map<String, Object> r = rows.getFirst();
        return new HumanInterventionRecoveryOperation.Lineage(
                n(r, "application_id"),
                n(r, "preparation_session_id"),
                n(r, "task_id"),
                n(r, "lifecycle_id"),
                nullable(r, "recovery_assessment_id"),
                n(r, "snapshot_id"),
                (String) r.get("snapshot_fingerprint"),
                n(r, "approval_id"),
                ((Number) r.get("version_number")).intValue(),
                n(r, "plan_id"),
                (String) r.get("plan_hash"));
    }

    boolean executionStateValid(HumanInterventionRecoveryOperation.Lineage l) {
        Boolean valid =
                jdbc.queryForObject(
                        """
            select exists(
              select 1 from applications a
              join application_locks k on k.application_id=a.id
              join application_automation c on c.application_id=a.id
              join application_preparation_sessions s on s.id=? and s.application_id=a.id
              join supervised_browser_sessions old on old.id=? and old.application_id=a.id and old.preparation_session_id=s.id
              join application_human_review_tasks t on t.id=? and t.application_id=a.id and t.preparation_session_id=s.id and t.supervised_browser_session_id=old.id
             where a.id=? and a.status='SAVED' and a.application_date is null and k.lock_state='NOT_SUBMITTED'
               and c.state='APPROVED_FOR_PREP' and c.submission_mode='PREPARE_ONLY'
               and t.intervention_state='RECOVERY_REQUIRED' and old.ended_at is not null
               and not exists(select 1 from supervised_browser_sessions live where live.application_id=a.id and live.ended_at is null)
               and not exists(select 1 from submission_authorizations sa where sa.application_id=a.id and sa.submission_authorized=true)
               and not exists(select 1 from submission_attempt_results sr where sr.application_id=a.id)
            )""",
                        Boolean.class,
                        l.sessionId(),
                        l.lifecycleId(),
                        l.taskId(),
                        l.applicationId());
        return Boolean.TRUE.equals(valid);
    }

    boolean executionStateValidForDispatch(
            HumanInterventionRecoveryOperation.Lineage l, Long operationId) {
        Boolean valid =
                jdbc.queryForObject(
                        """
            select exists(
              select 1 from applications a
              join application_locks k on k.application_id=a.id
              join application_automation c on c.application_id=a.id
              join application_preparation_sessions s on s.id=? and s.application_id=a.id
              join supervised_browser_sessions old on old.id=? and old.application_id=a.id and old.preparation_session_id=s.id
              join application_human_review_tasks t on t.id=? and t.application_id=a.id and t.preparation_session_id=s.id and t.supervised_browser_session_id=old.id
             where a.id=? and a.status='SAVED' and a.application_date is null and k.lock_state='NOT_SUBMITTED'
               and c.state='APPROVED_FOR_PREP' and c.submission_mode='PREPARE_ONLY' and t.intervention_state='RECOVERY_REQUIRED' and old.ended_at is not null
               and not exists(select 1 from supervised_browser_sessions live where live.application_id=a.id and live.ended_at is null and live.human_intervention_recovery_operation_id is distinct from ?)
               and not exists(select 1 from submission_authorizations sa where sa.application_id=a.id and sa.submission_authorized=true)
               and not exists(select 1 from submission_attempt_results sr where sr.application_id=a.id)
            )""",
                        Boolean.class,
                        l.sessionId(),
                        l.lifecycleId(),
                        l.taskId(),
                        l.applicationId(),
                        operationId);
        return Boolean.TRUE.equals(valid);
    }

    boolean completedReviewStateValid(
            HumanInterventionRecoveryOperation.Lineage l, Long operationId) {
        Boolean valid =
                jdbc.queryForObject(
                        """
            select exists(
              select 1 from applications a
              join application_locks k on k.application_id=a.id
              join application_automation c on c.application_id=a.id
              join application_preparation_sessions s on s.id=? and s.application_id=a.id and s.state='READY_FOR_REVIEW'
              join supervised_browser_sessions old on old.id=? and old.application_id=a.id and old.preparation_session_id=s.id
              join application_human_review_tasks t on t.id=? and t.application_id=a.id and t.preparation_session_id=s.id and t.supervised_browser_session_id=old.id
             where a.id=? and a.status='SAVED' and a.application_date is null and k.lock_state='NOT_SUBMITTED'
               and c.state='APPROVED_FOR_PREP' and c.submission_mode='PREPARE_ONLY'
               and t.state='RESOLVED' and t.intervention_state='COMPLETED' and old.ended_at is not null and old.terminal_classification='COMPLETED'
               and exists(select 1 from preparation_execution_attempts e join preparation_execution_authorizations x on x.id=e.execution_authorization_id
                 join preparation_execution_attempt_events ee on ee.attempt_id=e.id
                 where x.session_id=s.id and ee.event_type in ('COMPLETED','FAILED_LOCAL','FAILED_AFTER_CONTACT','FAILED_AFTER_MUTATION','FAILED_BEFORE_PROVIDER','FAILED_AFTER_PROVIDER'))
               and not exists(select 1 from supervised_browser_sessions live where live.application_id=a.id and live.ended_at is null
                 and (cast(? as bigint) is null or live.human_intervention_recovery_operation_id is distinct from cast(? as bigint)))
               and not exists(select 1 from submission_authorizations sa where sa.application_id=a.id and sa.submission_authorized=true)
               and not exists(select 1 from submission_attempt_results sr where sr.application_id=a.id)
               and not exists(select 1 from application_status_history h where h.application_id=a.id and h.new_status in ('APPLIED','SUBMITTED'))
            )""",
                        Boolean.class,
                        l.sessionId(),
                        l.lifecycleId(),
                        l.taskId(),
                        l.applicationId(),
                        operationId,
                        operationId);
        return Boolean.TRUE.equals(valid);
    }

    HumanInterventionRecoveryOperation.AcceptedAttachmentEvidence acceptedAttachmentEvidence(
            HumanInterventionRecoveryOperation.Lineage l) {
        return acceptedAttachmentEvidence(l, null);
    }

    HumanInterventionRecoveryOperation.AcceptedAttachmentEvidence
            acceptedAttachmentEvidenceForDispatch(
                    HumanInterventionRecoveryOperation.Lineage l, Long operationId) {
        if (operationId == null) {
            throw new IllegalArgumentException("Recovery operation identity is required");
        }
        return acceptedAttachmentEvidence(l, operationId);
    }

    private HumanInterventionRecoveryOperation.AcceptedAttachmentEvidence
            acceptedAttachmentEvidence(
                    HumanInterventionRecoveryOperation.Lineage l, Long operationId) {
        var rows =
                jdbc.queryForList(
                        """
            select pred.id predecessor_operation_id,d.id predecessor_dispatch_id,
                   ma.career_material_id material_id,ma.id material_authorization_id,
                   r.id upload_result_id,v.id provider_verification_id
              from application_human_review_tasks t
              join supervised_browser_sessions old on old.id=t.supervised_browser_session_id
              join human_intervention_recovery_operations pred on pred.id=t.human_intervention_recovery_operation_id
              join human_intervention_recovery_dispatch_attempts d on d.id=t.human_intervention_recovery_dispatch_attempt_id
               and d.recovery_operation_id=pred.id and d.supervised_browser_session_id=old.id
              join material_upload_results r on r.supervised_browser_session_id=old.id
               and r.application_id=t.application_id and r.session_id=t.preparation_session_id and r.interaction_count=1
              join material_upload_authorizations ma on ma.id=r.authorization_id
               and ma.application_id=t.application_id and ma.session_id=t.preparation_session_id
               and ma.maximum_upload_interactions=1
               and ma.consumed_at is not null and ma.human_intervention_recovery_operation_id=pred.id
               and ma.human_intervention_recovery_dispatch_attempt_id=d.id
              join material_upload_provider_verifications v on v.upload_result_id=r.id
               and v.outcome='PROVIDER_ACCEPTED' and v.human_intervention_recovery_operation_id=pred.id
             where t.id=? and t.application_id=? and t.preparation_session_id=? and old.id=? and old.ended_at is not null
               and t.intervention_state='RECOVERY_REQUIRED'
               and t.recovery_reason_code='OWNING_LIFECYCLE_ENDED_BEFORE_POST_HUMAN_VERIFICATION'
               and not exists(select 1 from material_upload_results later where later.supervised_browser_session_id=old.id and later.id<>r.id)
               and not exists(select 1 from supervised_browser_sessions live where live.application_id=t.application_id and live.ended_at is null
                 and (cast(? as bigint) is null or live.human_intervention_recovery_operation_id is distinct from cast(? as bigint)))
               and not exists(select 1 from submission_authorizations sa where sa.application_id=t.application_id and sa.submission_authorized=true)
               and not exists(select 1 from submission_attempt_results sr where sr.application_id=t.application_id)
            """,
                        l.taskId(),
                        l.applicationId(),
                        l.sessionId(),
                        l.lifecycleId(),
                        operationId,
                        operationId);
        if (rows.size() != 1) {
            throw new BusinessValidationException(
                    "Accepted-attachment recovery evidence is unavailable or ambiguous");
        }
        var r = rows.getFirst();
        return new HumanInterventionRecoveryOperation.AcceptedAttachmentEvidence(
                n(r, "predecessor_operation_id"),
                n(r, "predecessor_dispatch_id"),
                n(r, "material_id"),
                n(r, "material_authorization_id"),
                n(r, "upload_result_id"),
                n(r, "provider_verification_id"));
    }

    private static Long n(Map<String, Object> r, String k) {
        Object v = r.get(k);
        if (v == null) {
            throw new BusinessValidationException("Recovery lineage is incomplete: " + k);
        }
        return ((Number) v).longValue();
    }

    private static Long nullable(Map<String, Object> r, String k) {
        Object v = r.get(k);
        return v == null ? null : ((Number) v).longValue();
    }
}

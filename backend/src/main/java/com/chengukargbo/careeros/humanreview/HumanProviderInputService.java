package com.chengukargbo.careeros.humanreview;

import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.handoff.HumanActionRequest.Category;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;

@Service
@Transactional
public class HumanProviderInputService {
    public record Request(
            Long preparationSessionId,
            Long snapshotId,
            Long preparationApprovalId,
            Long approvedFieldPlanId,
            String supervisedBrowserSessionId,
            String provider,
            String formExternalKey,
            String externalGroupId,
            String reasonCode,
            String sectionLabel) {}

    public record View(
            Long boundaryId,
            Long taskId,
            String state,
            String provider,
            String formExternalKey,
            String externalGroupId,
            String reasonCode,
            String sectionLabel,
            Long supervisedBrowserSessionId,
            OffsetDateTime presentedAt,
            OffsetDateTime handBackAt,
            OffsetDateTime validatedAt,
            String validationOutcome,
            OffsetDateTime returnChannelReadyAt,
            String completionDisposition,
            boolean semanticContentValidated) {}

    private final JdbcTemplate jdbc;
    private final SupervisedBrowserSessionRepository lifecycles;
    private final HumanInterventionService interventions;

    HumanProviderInputService(
            JdbcTemplate jdbc,
            SupervisedBrowserSessionRepository lifecycles,
            HumanInterventionService interventions) {
        this.jdbc = jdbc;
        this.lifecycles = lifecycles;
        this.interventions = interventions;
    }

    public View create(Long applicationId, Request r) {
        if (r == null
                || !safe(r.provider(), 80)
                || !safe(r.formExternalKey(), 255)
                || !safe(r.externalGroupId(), 200)
                || !safe(r.reasonCode(), 100)
                || !r.reasonCode().matches("[A-Z0-9_]+")
                || !safe(r.sectionLabel(), 160)) {
            throw invalid();
        }
        var lifecycle =
                lifecycles
                        .findByOpaqueId(r.supervisedBrowserSessionId())
                        .orElseThrow(() -> invalid());
        if (!lifecycle.getApplicationId().equals(applicationId)
                || !lifecycle.getPreparationSessionId().equals(r.preparationSessionId())
                || lifecycle.getEndedAt() != null) {
            throw invalid();
        }
        Integer lineage =
                jdbc.queryForObject(
                        """
            select count(*) from application_preparation_sessions s
            join form_observation_snapshots snap on snap.id=? and snap.preparation_session_id=s.id
            join preparation_approvals a on a.id=? and a.application_id=s.application_id and a.session_id=s.id and a.snapshot_id=snap.id
            join approved_field_plans p on p.id=? and p.session_id=s.id
            where s.id=? and s.application_id=?""",
                        Integer.class,
                        r.snapshotId(),
                        r.preparationApprovalId(),
                        r.approvedFieldPlanId(),
                        r.preparationSessionId(),
                        applicationId);
        if (lineage == null || lineage != 1) {
            throw invalid();
        }
        var existing =
                jdbc.query(
                        "select id from human_provider_input_boundaries where supervised_browser_session_id=? and external_group_id=?",
                        rs -> rs.next() ? rs.getLong(1) : null,
                        lifecycle.getId(),
                        r.externalGroupId());
        if (existing != null) {
            return get(existing);
        }
        String explanation =
                "Corporate Tools has a section that needs to be completed directly on its application. Complete the "
                        + r.sectionLabel()
                        + " section, or leave it blank if you don't want to add an item. Then return here and choose Hand Back.";
        var task =
                interventions.request(
                        applicationId,
                        r.preparationSessionId(),
                        lifecycle.getId(),
                        Category.HUMAN_PROVIDER_INPUT_REQUIRED,
                        explanation,
                        r.externalGroupId(),
                        "HUMAN_PROVIDER_INPUT:" + r.externalGroupId());
        Long id =
                jdbc.queryForObject(
                        """
            insert into human_provider_input_boundaries(application_id,preparation_session_id,snapshot_id,preparation_approval_id,approved_field_plan_id,
              supervised_browser_session_id,human_review_task_id,provider,form_external_key,external_group_id,reason_code,section_label,state)
            values (?,?,?,?,?,?,?,?,?,?,?,?, 'PREPARING_RETURN_CHANNEL') returning id""",
                        Long.class,
                        applicationId,
                        r.preparationSessionId(),
                        r.snapshotId(),
                        r.preparationApprovalId(),
                        r.approvedFieldPlanId(),
                        lifecycle.getId(),
                        task.getId(),
                        r.provider(),
                        r.formExternalKey(),
                        r.externalGroupId(),
                        r.reasonCode(),
                        r.sectionLabel());
        return get(id);
    }

    public View returnChannelReady(Long applicationId, Long id) {
        var view = get(id);
        if (!view.state().equals("PREPARING_RETURN_CHANNEL")) {
            throw invalid();
        }
        Integer ready =
                jdbc.queryForObject(
                        """
            select count(*) from human_provider_input_boundaries b
            join supervised_browser_sessions s on s.id=b.supervised_browser_session_id
            join application_human_review_tasks t on t.id=b.human_review_task_id
            left join human_intervention_recovery_dispatch_attempts d on d.id=s.human_intervention_recovery_dispatch_attempt_id
            where b.id=? and b.application_id=? and s.ended_at is null and s.state='WAITING_FOR_HUMAN'
              and t.state<>'RESOLVED' and t.supervised_browser_session_id=s.id
              and (d.id is null or d.state='WAITING_FOR_HUMAN') and s.last_seen_at>now()-interval '10 seconds'""",
                        Integer.class,
                        id,
                        applicationId);
        if (ready == null || ready != 1) {
            throw new BusinessValidationException("Human return channel is not ready");
        }
        jdbc.update(
                "update human_provider_input_boundaries set state='WAITING_FOR_USER',presented_at=now(),return_channel_ready_at=now(),worker_waiting_at=now(),controller_resolvable_at=now(),updated_at=now() where id=? and application_id=? and state='PREPARING_RETURN_CHANNEL'",
                id,
                applicationId);
        jdbc.update(
                "update application_human_review_tasks set return_channel_ready_at=now(),worker_waiting_at=now(),controller_resolvable_at=now(),updated_at=now() where id=? and application_id=? and state<>'RESOLVED'",
                view.taskId(),
                applicationId);
        return get(id);
    }

    public View handBackIntent(Long applicationId, Long id, String disposition) {
        var view = get(id);
        if (!view.state().equals("WAITING_FOR_USER")
                || !java.util.Set.of("COMPLETED_DIRECTLY", "INTENTIONALLY_LEFT_UNUSED")
                        .contains(disposition)) {
            throw invalid();
        }
        jdbc.update(
                "update human_provider_input_boundaries set state='HAND_BACK_REQUESTED',hand_back_at=now(),completion_disposition=?,updated_at=now() where id=? and application_id=?",
                disposition,
                id,
                applicationId);
        return get(id);
    }

    public View handBackIntentForTask(Long applicationId, Long taskId, String disposition) {
        Long id =
                jdbc.queryForObject(
                        "select id from human_provider_input_boundaries where application_id=? and human_review_task_id=?",
                        Long.class,
                        applicationId,
                        taskId);
        return handBackIntent(applicationId, id, disposition);
    }

    public View complete(Long applicationId, Long id, String outcome, String disposition) {
        var view = get(id);
        if (!view.state().equals("WAITING_FOR_USER")
                && !view.state().equals("USER_IN_CONTROL")
                && !view.state().equals("HAND_BACK_REQUESTED")) {
            throw invalid();
        }
        String resolved = disposition == null ? view.completionDisposition() : disposition;
        if (!"HUMAN_COMPLETED_PROVIDER_OPAQUE".equals(outcome)
                || !java.util.Set.of("COMPLETED_DIRECTLY", "INTENTIONALLY_LEFT_UNUSED")
                        .contains(resolved)) {
            throw invalid();
        }
        jdbc.update(
                "update human_provider_input_boundaries set state='COMPLETED',hand_back_at=coalesce(hand_back_at,now()),validated_at=now(),validation_outcome=?,completion_disposition=?,semantic_content_validated=false,post_completion_state='PENDING',updated_at=now() where id=? and application_id=?",
                outcome,
                resolved,
                id,
                applicationId);
        interventions.completeAfterProviderVerification(applicationId, view.taskId());
        return get(id);
    }

    public void continuation(
            Long applicationId, Long id, String state, String classification, String nextBoundary) {
        var view = get(id);
        if (!view.state().equals("COMPLETED")
                || !java.util.Set.of("SUCCEEDED", "FAILED_BROWSER_RETAINED", "FAILED_BROWSER_LOST")
                        .contains(state)) {
            throw invalid();
        }
        if (classification != null && (!classification.matches("[A-Z][A-Z0-9_]{2,99}"))) {
            throw invalid();
        }
        if (nextBoundary != null
                && (!safe(nextBoundary, 100) || !nextBoundary.matches("[A-Z][A-Z0-9_]{2,99}"))) {
            throw invalid();
        }
        jdbc.update(
                "update human_provider_input_boundaries set post_completion_state=?,post_completion_failure_classification=?,next_boundary=?,post_completion_observed_at=now(),updated_at=now() where id=? and application_id=?",
                state,
                classification,
                nextBoundary,
                id,
                applicationId);
    }

    @Transactional(readOnly = true)
    public View get(Long id) {
        return jdbc.query(
                "select id,human_review_task_id,state,provider,form_external_key,external_group_id,reason_code,section_label,supervised_browser_session_id,presented_at,hand_back_at,validated_at,validation_outcome,return_channel_ready_at,completion_disposition,semantic_content_validated from human_provider_input_boundaries where id=?",
                rs -> {
                    if (!rs.next()) {
                        throw invalid();
                    }
                    return new View(
                            rs.getLong(1),
                            rs.getLong(2),
                            rs.getString(3),
                            rs.getString(4),
                            rs.getString(5),
                            rs.getString(6),
                            rs.getString(7),
                            rs.getString(8),
                            rs.getLong(9),
                            rs.getObject(10, OffsetDateTime.class),
                            rs.getObject(11, OffsetDateTime.class),
                            rs.getObject(12, OffsetDateTime.class),
                            rs.getString(13),
                            rs.getObject(14, OffsetDateTime.class),
                            rs.getString(15),
                            rs.getBoolean(16));
                },
                id);
    }

    private static boolean safe(String v, int max) {
        return v != null && !v.isBlank() && v.length() <= max;
    }

    private static BusinessValidationException invalid() {
        return new BusinessValidationException("Human provider input boundary is invalid");
    }
}

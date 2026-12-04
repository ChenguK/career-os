package com.chengukargbo.careeros.humanreview;

import com.chengukargbo.careeros.applications.ManualSubmissionService;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.handoff.HumanActionRequest.Category;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.*;
import java.util.*;

@Service
@Transactional
public class HumanFinalizationService {
    public enum ExecutionMode {
        AUTONOMOUS,
        SUPERVISED_SUBMISSION,
        HUMAN_FINALIZATION,
        MANUAL
    }

    public record Request(
            Long preparationSessionId,
            Long snapshotId,
            Long preparationApprovalId,
            Long approvedFieldPlanId,
            String supervisedBrowserSessionId,
            String provider,
            String formExternalKey,
            int preparedAnswerCount,
            boolean materialAttached,
            List<String> humanOwnedActions) {}

    public record View(
            Long boundaryId,
            Long applicationId,
            Long taskId,
            String provider,
            String formExternalKey,
            String executionMode,
            String state,
            int preparedAnswerCount,
            boolean materialAttached,
            List<String> humanOwnedActions,
            boolean browserLiveAtTransfer,
            OffsetDateTime transferredAt,
            String submissionOutcome,
            String outcomeProvenance,
            OffsetDateTime outcomeAt,
            boolean finalSubmissionConsent,
            String observedConfirmation) {}

    private final JdbcTemplate jdbc;
    private final SupervisedBrowserSessionRepository lifecycles;
    private final HumanInterventionService interventions;
    private final ManualSubmissionService manual;

    HumanFinalizationService(
            JdbcTemplate jdbc,
            SupervisedBrowserSessionRepository lifecycles,
            HumanInterventionService interventions,
            ManualSubmissionService manual) {
        this.jdbc = jdbc;
        this.lifecycles = lifecycles;
        this.interventions = interventions;
        this.manual = manual;
    }

    @org.springframework.beans.factory.annotation.Autowired
    private SupervisedBrowserSessionService browsers;

    @org.springframework.beans.factory.annotation.Autowired
    private com.chengukargbo.careeros.applications.ApplicationRepository applications;

    @org.springframework.beans.factory.annotation.Autowired
    private com.chengukargbo.careeros.preparation.ApplicationContinuationService continuation;

    @org.springframework.beans.factory.annotation.Autowired
    private com.chengukargbo.careeros.preparation.QuestionReviewService questionReview;

    @org.springframework.beans.factory.annotation.Autowired
    private com.chengukargbo.careeros.preparation.AtsPreparationPlanService plans;

    @org.springframework.beans.factory.annotation.Autowired
    private com.chengukargbo.careeros.preparation.SupervisedPreparationContinuationService launcher;

    @org.springframework.beans.factory.annotation.Autowired
    private tools.jackson.databind.ObjectMapper mapper;

    public record ApplicantEntry(boolean available, String explanation) {}

    public record ApplicantContract(
            Long applicationId,
            String sessionId,
            Long preparationSessionId,
            Long snapshotId,
            Long preparationApprovalId,
            Long approvedFieldPlanId,
            String normalizedFormUrl,
            String formExternalKey,
            String scopeHash,
            boolean applicantOwned,
            boolean automatedMutationAuthorized) {}

    @Transactional(readOnly = true)
    public ApplicantEntry applicantEntry(Long app) {
        try {
            applicantContext(app);
            return new ApplicantEntry(
                    true,
                    "You complete the employer form yourself. CareerOS will not fill answers, upload, or submit. Earlier uncertainty remains unchanged; check for an existing application or draft before proceeding.");
        } catch (BusinessValidationException failure) {
            return new ApplicantEntry(false, failure.getMessage());
        }
    }

    private Map<String, Object> applicantContext(Long app) {
        return applicantContext(app, null);
    }

    private Map<String, Object> applicantContext(Long app, Long retryOf) {
        var application = applications.findById(app).orElseThrow(HumanFinalizationService::invalid);
        if (!Set.of(
                        com.chengukargbo.careeros.applications.ApplicationStatus.SAVED,
                        com.chengukargbo.careeros.applications.ApplicationStatus.PREPARING)
                .contains(application.getStatus())) {
            throw new BusinessValidationException(
                    "This application is no longer awaiting completion.");
        }
        if (Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "select exists(select 1 from application_locks where application_id=? and lock_state<>'NOT_SUBMITTED') or exists(select 1 from tracked_entry_removals r join applications a on a.job_opportunity_id=r.job_opportunity_id where a.id=?) or exists(select 1 from provider_form_inspections where application_id=? and state in ('AUTHORIZED','DISPATCHED','RUNNING')) or exists(select 1 from application_execution_operations where application_id=? and (state in ('AUTHORIZED','PREPARING','FORM_INSPECTED','RESTORING_ANSWERS','UPLOADING_DOCUMENTS','UPLOADS_VERIFIED','FINAL_FORM_VALIDATED','SUBMISSION_INITIATED') or submission_initiated_at is not null))",
                        Boolean.class,
                        app,
                        app,
                        app,
                        app))) {
            throw new BusinessValidationException(
                    "An existing lock, inspection or execution must be resolved before applicant-led entry.");
        }
        if (!continuation.get(app).preparationComplete()) {
            throw new BusinessValidationException(
                    "Review the saved answers and selected documents before supervised completion.");
        }
        if (Boolean.TRUE.equals(
                        jdbc.queryForObject(
                                "select "
                                        + com.chengukargbo.careeros.reconciliation
                                                .HistoricalReconciliationService.submissionBlock(),
                                Boolean.class,
                                app))
                || Boolean.TRUE.equals(
                        jdbc.queryForObject(
                                "select exists(select 1 from submission_attempt_results where application_id=? and interaction_count>0) or exists(select 1 from human_finalization_boundaries where application_id=? and (state='USER_CONFIRMED_SUBMITTED' or state='SUBMISSION_UNCERTAIN' and id is distinct from cast(? as bigint)))",
                                Boolean.class,
                                app,
                                app,
                                retryOf))) {
            throw new BusinessValidationException(
                    "A previous submission needs verification before another completion session.");
        }
        if (Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "select exists(select 1 from human_finalization_boundaries f join supervised_browser_sessions s on s.id=f.supervised_browser_session_id join human_intervention_events e on e.human_review_task_id=f.human_review_task_id and e.event_type='MANUAL_SUBMISSION_CONSENT' where f.application_id=? and s.ended_at is not null and f.id is distinct from cast(? as bigint))",
                        Boolean.class,
                        app,
                        retryOf))) {
            throw new BusinessValidationException(
                    "A closed manual submission session needs outcome verification before another session. Do not repeat an uncertain submission.");
        }
        var rows =
                jdbc.queryForList(
                        "select a.session_id,a.snapshot_id,a.id approval_id,p.id plan_id,t.normalized_form_url,t.external_form_key from preparation_approvals a join approved_field_plans p on p.session_id=a.session_id join application_preparation_sessions s on s.id=a.session_id join application_form_targets t on t.id=s.form_target_id and t.application_id=a.application_id where a.application_id=? order by a.id desc,p.id desc limit 1",
                        app);
        if (rows.isEmpty()) {
            throw new BusinessValidationException(
                    "Approved preparation lineage is unavailable. Review preparation before supervised completion.");
        }
        var row = rows.getFirst();
        var uri = java.net.URI.create((String) row.get("normalized_form_url"));
        if (!"https".equals(uri.getScheme())
                || uri.getHost() == null
                || uri.getUserInfo() != null
                || row.get("external_form_key") == null) {
            throw invalid();
        }
        return row;
    }

    private String applicantScope(Long app, Map<String, Object> row) {
        try {
            return java.util.HexFormat.of()
                    .formatHex(
                            java.security.MessageDigest.getInstance("SHA-256")
                                    .digest(
                                            mapper.writeValueAsBytes(
                                                    List.of(
                                                            row,
                                                            questionReview.get(app),
                                                            plans.get(app),
                                                            jdbc.queryForList(
                                                                    "select id,content_sha256,file_size,active from career_materials where id in (select resume_material_id from applications where id=?) or id in (select material_id from preparation_approval_items where approval_id=?) order by id",
                                                                    app,
                                                                    row.get("approval_id"))))));
        } catch (Exception failure) {
            throw new BusinessValidationException("Saved preparation could not be verified.");
        }
    }

    public ApplicantContract startApplicantLed(Long app, boolean acknowledged) {
        return startApplicantLed(app, acknowledged, null);
    }

    public ApplicantContract prepareRetry(Long app, Long prior, boolean acknowledged) {
        return startApplicantLed(app, acknowledged, prior);
    }

    private ApplicantContract startApplicantLed(Long app, boolean acknowledged, Long retryOf) {
        if (!acknowledged) {
            throw new BusinessValidationException(
                    "Choose applicant-controlled completion explicitly.");
        }
        applications
                .lockForMaterialSelectionById(app)
                .orElseThrow(HumanFinalizationService::invalid);
        if (retryOf != null) {
            requireUnconfirmedRetrySource(app, retryOf);
        }
        var row = applicantContext(app, retryOf);
        var active = browsers.active(app);
        if (active != null) {
            var retained =
                    lifecycles
                            .findByOpaqueId(active.sessionId())
                            .orElseThrow(HumanFinalizationService::invalid);
            if (retained.getLastSeenAt().isBefore(OffsetDateTime.now().minusMinutes(2))) {
                throw new BusinessValidationException(
                        "The retained browser is disconnected. Close that session before starting another.");
            }
            if (!Objects.equals(retryOf, retrySource(app, retained.getId()))) {
                throw invalid();
            }
            return applicantContract(app, active.sessionId());
        }
        if (retryOf != null
                && Boolean.TRUE.equals(
                        jdbc.queryForObject(
                                """
      select exists(select 1 from human_intervention_events e join application_human_review_tasks t
        on t.id=e.human_review_task_id where t.application_id=? and e.event_type='APPLICANT_SUBMISSION_RETRY'
        and e.safe_metadata_json->>'priorBoundaryId'=cast(? as text))
      """,
                                Boolean.class,
                                app,
                                retryOf))) {
            throw new BusinessValidationException(
                    "The authorized retry session has ended. Review its saved outcome before continuing.");
        }
        if (launcher.hasOwnedWorker(app)) {
            throw new BusinessValidationException(
                    "A provider worker already owns this application.");
        }
        launcher.requireApplicantLedRuntime();
        var browser = browsers.create(app, ((Number) row.get("session_id")).longValue());
        var gate = browsers.requireController(browser.sessionId(), app);
        var task =
                consentTasks.findById(gate.taskId()).orElseThrow(HumanFinalizationService::invalid);
        String hash = applicantScope(app, row);
        consentEvents.saveAndFlush(
                new HumanInterventionEvent(
                        task.getId(),
                        task.getSupervisedBrowserSession().getId(),
                        "APPLICANT_LED_ENTRY",
                        task.getInterventionState(),
                        task.getInterventionState(),
                        "APPLICANT_OWNS_INTERACTIONS",
                        "{\"scopeHash\":\"" + hash + "\",\"automatedMutationAuthorized\":false}"));
        if (retryOf != null) {
            consentEvents.saveAndFlush(
                    new HumanInterventionEvent(
                            task.getId(),
                            task.getSupervisedBrowserSession().getId(),
                            "APPLICANT_SUBMISSION_RETRY",
                            task.getInterventionState(),
                            task.getInterventionState(),
                            "DUPLICATE_RISK_ACKNOWLEDGED",
                            mapper.writeValueAsString(
                                    Map.of(
                                            "priorBoundaryId",
                                            retryOf,
                                            "finalSubmissionAuthorized",
                                            false))));
            hold(app, retryOf, 0);
        }
        var reasons = new ArrayList<String>();
        reasons.add("AUTOMATED_PREPARATION_RESTRICTED");
        if (questionReview.get(app).items().stream()
                .anyMatch(q -> q.context() != null && q.context().survey())) {
            reasons.add("LIVE_SURVEY_EXECUTION_UNSUPPORTED");
        }
        if (Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "select exists(select 1 from provider_upload_operations where application_id=? and state='INDETERMINATE')",
                        Boolean.class,
                        app))) {
            reasons.add("HISTORICAL_UPLOAD_REQUIRES_CHECK");
        }
        for (String reason : reasons) {
            String explanation =
                    switch (reason) {
                        case "LIVE_SURVEY_EXECUTION_UNSUPPORTED" ->
                                "Survey execution is not delegated in this fallback; live survey support must be verified separately.";
                        case "HISTORICAL_UPLOAD_REQUIRES_CHECK" ->
                                "An earlier employer interaction remains uncertain. Check for an existing application or draft; do not replay it.";
                        default ->
                                "The applicant explicitly chose manual completion. This entry delegates no automated employer changes.";
                    };
            String metadata =
                    mapper.writeValueAsString(
                            Map.of(
                                    "provider",
                                    java.net
                                            .URI
                                            .create((String) row.get("normalized_form_url"))
                                            .getHost(),
                                    "explanation",
                                    explanation,
                                    "manualAction",
                                    "Complete and verify the employer form directly; check existing application status first",
                                    "automationRemainsUnsupported",
                                    !reason.equals("AUTOMATED_PREPARATION_RESTRICTED")));
            consentEvents.saveAndFlush(
                    new HumanInterventionEvent(
                            task.getId(),
                            task.getSupervisedBrowserSession().getId(),
                            "MANUAL_COMPLETION_BLOCKER",
                            task.getInterventionState(),
                            task.getInterventionState(),
                            reason,
                            metadata));
        }
        org.springframework.transaction.support.TransactionSynchronizationManager
                .registerSynchronization(
                        new org.springframework.transaction.support.TransactionSynchronization() {
                            public void afterCommit() {
                                launcher.launchApplicantLed(
                                        app, browser.sessionId(), browser.preparationSessionId());
                            }
                        });
        return applicantContract(app, browser.sessionId());
    }

    @Transactional(readOnly = true)
    public ApplicantContract applicantContract(Long app, String id) {
        var browser = lifecycles.findByOpaqueId(id).orElseThrow(HumanFinalizationService::invalid);
        if (!browser.getApplicationId().equals(app) || browser.getEndedAt() != null) {
            throw invalid();
        }
        var row = applicantContext(app, retrySource(app, browser.getId()));
        var stored =
                jdbc.query(
                        "select e.safe_metadata_json->>'scopeHash' from human_intervention_events e join application_human_review_tasks t on t.id=e.human_review_task_id where e.supervised_browser_session_id=? and t.application_id=? and e.event_type='APPLICANT_LED_ENTRY' order by e.id desc limit 1",
                        rs -> rs.next() ? rs.getString(1) : null,
                        browser.getId(),
                        app);
        if (stored == null
                || !stored.equals(applicantScope(app, row))
                || !browser.getPreparationSessionId()
                        .equals(((Number) row.get("session_id")).longValue())) {
            throw new BusinessValidationException(
                    "This browser is not owned by the current applicant-led preparation. Close or reconcile the existing session first.");
        }
        return new ApplicantContract(
                app,
                id,
                browser.getPreparationSessionId(),
                ((Number) row.get("snapshot_id")).longValue(),
                ((Number) row.get("approval_id")).longValue(),
                ((Number) row.get("plan_id")).longValue(),
                (String) row.get("normalized_form_url"),
                (String) row.get("external_form_key"),
                stored,
                true,
                false);
    }

    private void requireUnconfirmedRetrySource(Long app, Long retryOf) {
        var prior = latest(app);
        if (prior == null
                || !retryOf.equals(prior.boundaryId())
                || !"SUBMISSION_UNCERTAIN".equals(prior.state())
                || "ACCEPTED".equals(prior.observedConfirmation())) {
            throw invalid();
        }
    }

    private Long retrySource(Long app, Long browserId) {
        return jdbc.query(
                """
      select (e.safe_metadata_json->>'priorBoundaryId')::bigint
      from human_intervention_events e join application_human_review_tasks t on t.id=e.human_review_task_id
      where t.application_id=? and e.supervised_browser_session_id=? and e.event_type='APPLICANT_SUBMISSION_RETRY'
      order by e.id desc limit 1
      """,
                rs -> rs.next() ? rs.getLong(1) : null,
                app,
                browserId);
    }

    public record ManualObservation(String outcome, String referenceHash) {}

    public void applicantObservation(Long app, Long id, ManualObservation evidence) {
        var v = get(app, id);
        if (!v.finalSubmissionConsent()
                || !"ACTIVE".equals(v.state())
                || evidence == null
                || "ACCEPTED".equals(evidence.outcome()) && evidence.referenceHash() == null
                || !Set.of("ACCEPTED", "REJECTED", "INDETERMINATE", "PROCESSING_TIMEOUT")
                        .contains(evidence.outcome())
                || evidence.referenceHash() != null
                        && !evidence.referenceHash().matches("[0-9a-f]{64}")) {
            throw invalid();
        }
        var task = consentTasks.findById(v.taskId()).orElseThrow(HumanFinalizationService::invalid);
        var browser =
                lifecycles
                        .findByOpaqueIdForUpdate(task.getSupervisedBrowserSession().getOpaqueId())
                        .orElseThrow(HumanFinalizationService::invalid);
        if (browser.getEndedAt() != null) {
            throw invalid();
        }
        if (!consentEvents.existsByTaskIdAndEventType(
                task.getId(), "MANUAL_SUBMISSION_OBSERVATION")) {
            consentEvents.saveAndFlush(
                    new HumanInterventionEvent(
                            task.getId(),
                            browser.getId(),
                            "MANUAL_SUBMISSION_OBSERVATION",
                            task.getInterventionState(),
                            task.getInterventionState(),
                            evidence.outcome(),
                            "{\"referenceHash\":"
                                    + (evidence.referenceHash() == null
                                            ? "null"
                                            : "\"" + evidence.referenceHash() + "\"")
                                    + ",\"provenance\":\"PROVIDER_OBSERVATION\",\"automatedInteraction\":false}"));
        }
    }

    public View create(Long app, Request r) {
        if (r == null
                || !safe(r.provider(), 80)
                || !safe(r.formExternalKey(), 255)
                || r.preparedAnswerCount() < 0
                || r.humanOwnedActions() == null
                || r.humanOwnedActions().isEmpty()) {
            throw invalid();
        }
        var lifecycle =
                lifecycles
                        .findByOpaqueId(r.supervisedBrowserSessionId())
                        .orElseThrow(HumanFinalizationService::invalid);
        if (!lifecycle.getApplicationId().equals(app)
                || !lifecycle.getPreparationSessionId().equals(r.preparationSessionId())
                || lifecycle.getEndedAt() != null) {
            throw invalid();
        }
        Integer lineage =
                jdbc.queryForObject(
                        "select count(*) from form_observation_snapshots s join preparation_approvals a on a.snapshot_id=s.id join approved_field_plans p on p.id=? and p.session_id=s.preparation_session_id where s.id=? and a.id=? and s.preparation_session_id=? and a.application_id=?",
                        Integer.class,
                        r.approvedFieldPlanId(),
                        r.snapshotId(),
                        r.preparationApprovalId(),
                        r.preparationSessionId(),
                        app);
        if (lineage == null || lineage != 1) {
            throw invalid();
        }
        Long existing =
                jdbc.query(
                        "select id from human_finalization_boundaries where supervised_browser_session_id=?",
                        rs -> rs.next() ? rs.getLong(1) : null,
                        lifecycle.getId());
        if (existing != null) {
            return get(app, existing);
        }
        var task =
                interventions.request(
                        app,
                        r.preparationSessionId(),
                        lifecycle.getId(),
                        Category.PROVIDER_MANUAL_ACTION,
                        "Finish the remaining provider items, review the live application, and submit it yourself. Then report what happened.",
                        "HUMAN_FINALIZATION",
                        "HUMAN_FINALIZATION:" + r.formExternalKey());
        String prepared =
                "{\"preparedAnswerCount\":"
                        + r.preparedAnswerCount()
                        + ",\"materialAttached\":"
                        + r.materialAttached()
                        + "}";
        String actions = json(r.humanOwnedActions());
        Long id =
                jdbc.queryForObject(
                        "insert into human_finalization_boundaries(application_id,preparation_session_id,snapshot_id,preparation_approval_id,approved_field_plan_id,supervised_browser_session_id,human_review_task_id,provider,form_external_key,execution_mode,prepared_summary,human_owned_actions,state,browser_live_at_transfer,transferred_at) values(?,?,?,?,?,?,?,?,?,'HUMAN_FINALIZATION',?::jsonb,?::jsonb,'ACTIVE',true,now()) returning id",
                        Long.class,
                        app,
                        r.preparationSessionId(),
                        r.snapshotId(),
                        r.preparationApprovalId(),
                        r.approvedFieldPlanId(),
                        lifecycle.getId(),
                        task.getId(),
                        r.provider(),
                        r.formExternalKey(),
                        prepared,
                        actions);
        return get(app, id);
    }

    @org.springframework.beans.factory.annotation.Autowired
    private HumanInterventionEventRepository consentEvents;

    @org.springframework.beans.factory.annotation.Autowired
    private HumanReviewTaskRepository consentTasks;

    public View consent(Long app, Long id, boolean acknowledged) {
        if (applications != null) {
            var application =
                    applications
                            .lockForMaterialSelectionById(app)
                            .orElseThrow(HumanFinalizationService::invalid);
            if (!Set.of("SAVED", "PREPARING").contains(application.getStatus().name())
                    || application.getApplicationDate() != null) {
                throw invalid();
            }
        }
        var v = get(app, id);
        if (!acknowledged || !Set.of("ACTIVE", "NOT_SUBMITTED").contains(v.state())) {
            throw invalid();
        }
        var task = consentTasks.findById(v.taskId()).orElseThrow(HumanFinalizationService::invalid);
        if (v.humanOwnedActions().contains("APPLICANT_LED")) {
            var gate =
                    browsers.controllerStatus(
                            task.getSupervisedBrowserSession().getOpaqueId(), app);
            if (gate == null || !gate.accepted() || !gate.present()) {
                throw new BusinessValidationException(
                        "Reconnect and resume the companion before final submission review.");
            }
            applicantContract(app, task.getSupervisedBrowserSession().getOpaqueId());
        }
        var browser = task.getSupervisedBrowserSession();
        if (browser != null) {
            browser =
                    lifecycles
                            .findByOpaqueIdForUpdate(browser.getOpaqueId())
                            .orElseThrow(HumanFinalizationService::invalid);
        }
        if (!task.getApplicationId().equals(app)
                || task.getState() == HumanReviewTask.State.RESOLVED
                || browser == null
                || browser.getEndedAt() != null
                || browser.getState() != SupervisedBrowserSession.State.WAITING_FOR_HUMAN) {
            throw invalid();
        }
        if (Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "select exists(select 1 from application_human_review_tasks where supervised_browser_session_id=? and external_control_id like 'CAREEROS_READ_ONLY_INSPECTION:%')",
                        Boolean.class, browser.getId()))) {
            throw invalid();
        }
        if (!consentEvents.existsByTaskIdAndEventType(task.getId(), "MANUAL_SUBMISSION_CONSENT")) {
            consentEvents.saveAndFlush(
                    new HumanInterventionEvent(
                            task.getId(),
                            browser.getId(),
                            "MANUAL_SUBMISSION_CONSENT",
                            task.getInterventionState(),
                            task.getInterventionState(),
                            "APPLICANT_CONTROLLED_ONLY",
                            "{\"automatedSubmissionAuthorized\":false}"));
        }
        return get(app, id);
    }

    public void feedback(Long app, Long id, String comment) {
        var v = get(app, id);
        if (comment == null || comment.isBlank()) {
            return;
        }
        if (comment.length() > 4000) {
            throw new BusinessValidationException("Keep the comment under 4,000 characters.");
        }
        var task = consentTasks.findById(v.taskId()).orElseThrow(HumanFinalizationService::invalid);
        String metadata =
                mapper.writeValueAsString(Map.of("comment", comment.trim(), "source", "APPLICANT"));
        if (!Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "select exists(select 1 from human_intervention_events where human_review_task_id=? and event_type='APPLICANT_REVIEW_FEEDBACK' and safe_metadata_json=?::jsonb)",
                        Boolean.class,
                        task.getId(),
                        metadata))) {
            consentEvents.saveAndFlush(
                    new HumanInterventionEvent(
                            task.getId(),
                            task.getSupervisedBrowserSession().getId(),
                            "APPLICANT_REVIEW_FEEDBACK",
                            task.getInterventionState(),
                            task.getInterventionState(),
                            "USER_COMMENT",
                            metadata));
        }
    }

    public View outcome(Long app, Long id, String outcome, String comment) {
        feedback(app, id, comment);
        return outcome(app, id, outcome);
    }

    public View outcome(Long app, Long id, String outcome) {
        var v = get(app, id);
        if (!Set.of("YES_SUBMITTED", "NO", "UNSURE").contains(outcome)) {
            throw invalid();
        }
        if ("USER_CONFIRMED_SUBMITTED".equals(v.state())) {
            return v;
        }
        if (!"ACTIVE".equals(v.state())
                && !"NOT_SUBMITTED".equals(v.state())
                && !"SUBMISSION_UNCERTAIN".equals(v.state())
                && !"BROWSER_LOST".equals(v.state())) {
            throw invalid();
        }
        if ("YES_SUBMITTED".equals(outcome)) {
            manual.markApplied(app, LocalDate.now());
            jdbc.update(
                    "update human_finalization_boundaries set state='USER_CONFIRMED_SUBMITTED',submission_outcome='USER_CONFIRMED_SUBMITTED',outcome_provenance=?,outcome_at=now(),updated_at=now() where id=? and application_id=? and state<>'USER_CONFIRMED_SUBMITTED'",
                    "ACCEPTED".equals(v.observedConfirmation()) ? "PROVIDER_OBSERVATION" : "USER",
                    id,
                    app);
            jdbc.update(
                    "update application_human_review_tasks set state='RESOLVED',intervention_state='COMPLETED',resolved_at=now(),updated_at=now() where id=?",
                    v.taskId());
        } else if ("NO".equals(outcome)) {
            jdbc.update(
                    "update human_finalization_boundaries set state='NOT_SUBMITTED',submission_outcome='NOT_SUBMITTED',outcome_provenance='USER',outcome_at=now(),updated_at=now() where id=? and application_id=?",
                    id,
                    app);
        } else {
            jdbc.update(
                    "update human_finalization_boundaries set state='SUBMISSION_UNCERTAIN',submission_outcome='SUBMISSION_UNCERTAIN',outcome_provenance='USER',outcome_at=now(),updated_at=now() where id=? and application_id=?",
                    id,
                    app);
            jdbc.update(
                    "update application_human_review_tasks set explanation='Confirm whether the manually finalized provider application submitted successfully.',updated_at=now() where id=?",
                    v.taskId());
        }
        return get(app, id);
    }

    public record Hold(OffsetDateTime returnAt) {}

    @Transactional(readOnly = true)
    public Hold currentHold(Long app, Long id) {
        var boundary = get(app, id);
        if (!"SUBMISSION_UNCERTAIN".equals(boundary.state())) {
            return new Hold(null);
        }
        return new Hold(
                jdbc.query(
                        """
      select case when deadline>now() then deadline end from (
        select (safe_metadata_json->>'returnAt')::timestamptz as deadline
        from human_intervention_events where human_review_task_id=? and event_type='SUBMISSION_RECOVERY_HOLD'
        order by id desc limit 1
      ) latest
      """,
                        rs -> rs.next() ? rs.getObject(1, OffsetDateTime.class) : null,
                        boundary.taskId()));
    }

    public Hold hold(Long app, Long id, int hours) {
        if (!Set.of(0, 1, 3, 6, 12, 24, 48, 72, 168).contains(hours)) {
            throw invalid();
        }
        var application =
                applications
                        .lockForMaterialSelectionById(app)
                        .orElseThrow(HumanFinalizationService::invalid);
        var boundary = get(app, id);
        if (!"SUBMISSION_UNCERTAIN".equals(boundary.state())
                || "ACCEPTED".equals(boundary.observedConfirmation())
                || !Set.of("SAVED", "PREPARING").contains(application.getStatus().name())
                || application.getApplicationDate() != null) {
            throw new BusinessValidationException(
                    "This submission is no longer awaiting confirmation.");
        }
        jdbc.update(
                """
      insert into human_intervention_events(human_review_task_id,event_type,resulting_intervention_state,reason_code,safe_metadata_json,created_at)
      values (?,'SUBMISSION_RECOVERY_HOLD','PENDING_USER',?,jsonb_build_object('hours',cast(? as integer),
          'returnAt', now()+cast(? as integer)*interval '1 hour'),now())
      """,
                boundary.taskId(),
                hours == 0 ? "HOLD_CANCELLED" : "HOLD_SET",
                hours,
                hours);
        return currentHold(app, id);
    }

    public void browserLost(Long app, Long id) {
        jdbc.update(
                "update human_finalization_boundaries set state='BROWSER_LOST',browser_live_at_transfer=false,updated_at=now() where id=? and application_id=? and state='ACTIVE'",
                id,
                app);
    }

    @Transactional(readOnly = true)
    public View latest(Long app) {
        Long id =
                jdbc.query(
                        "select id from human_finalization_boundaries where application_id=? order by id desc limit 1",
                        rs -> rs.next() ? rs.getLong(1) : null,
                        app);
        return id == null ? null : get(app, id);
    }

    static List<String> parseHumanOwnedActions(
            tools.jackson.databind.ObjectMapper mapper, String stored) {
        if (stored == null) {
            return List.of();
        }
        try {
            var array = mapper.readTree(stored);
            if (!array.isArray()) {
                throw invalid();
            }
            var actions = new ArrayList<String>();
            for (var entry : array) {
                if (!entry.isTextual()) {
                    throw invalid();
                }
                if (!entry.asText().isBlank()) {
                    actions.add(entry.asText());
                }
            }
            return List.copyOf(actions);
        } catch (tools.jackson.core.JacksonException malformed) {
            throw invalid();
        }
    }

    @Transactional(readOnly = true)
    public View get(Long app, Long id) {
        return jdbc.query(
                "select id,application_id,human_review_task_id,provider,form_external_key,execution_mode,state,(prepared_summary->>'preparedAnswerCount')::int,(prepared_summary->>'materialAttached')::boolean,human_owned_actions,browser_live_at_transfer,transferred_at,submission_outcome,outcome_provenance,outcome_at from human_finalization_boundaries where id=? and application_id=?",
                rs -> {
                    if (!rs.next()) {
                        throw invalid();
                    }
                    List<String> actions = parseHumanOwnedActions(mapper, rs.getString(10));
                    return new View(
                            rs.getLong(1),
                            rs.getLong(2),
                            rs.getLong(3),
                            rs.getString(4),
                            rs.getString(5),
                            rs.getString(6),
                            rs.getString(7),
                            rs.getInt(8),
                            rs.getBoolean(9),
                            actions,
                            rs.getBoolean(11),
                            rs.getObject(12, OffsetDateTime.class),
                            rs.getString(13),
                            rs.getString(14),
                            rs.getObject(15, OffsetDateTime.class),
                            consentEvents.existsByTaskIdAndEventType(
                                    rs.getLong(3), "MANUAL_SUBMISSION_CONSENT"),
                            jdbc.query(
                                    "select reason_code from human_intervention_events where human_review_task_id=? and event_type='MANUAL_SUBMISSION_OBSERVATION' order by id desc limit 1",
                                    row -> row.next() ? row.getString(1) : null,
                                    rs.getLong(3)));
                },
                id,
                app);
    }

    private static String json(List<String> values) {
        return values.stream()
                .map(v -> "\"" + v.replace("\\", "\\\\").replace("\"", "\\\"") + "\"")
                .collect(java.util.stream.Collectors.joining(",", "[", "]"));
    }

    private static boolean safe(String v, int max) {
        return v != null && !v.isBlank() && v.length() <= max;
    }

    private static BusinessValidationException invalid() {
        return new BusinessValidationException("Human Finalization boundary is invalid");
    }
}

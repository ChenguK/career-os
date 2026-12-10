package com.chengukargbo.careeros.preparation;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

/** Reconstructs the actual local boundary, never infers it from coarse automation state. */
@Service
public class PreparationNextBoundaryService {
    @org.springframework.beans.factory.annotation.Autowired
    @org.springframework.context.annotation.Lazy
    private ApplicationResumeSelectionService resumeSelections;

    public record Boundary(
            String kind,
            String compactReason,
            String resultCode,
            String safeReason,
            String owner,
            boolean actionableUserWork,
            String compactStatus,
            String controllerType,
            String batchPolicy,
            com.chengukargbo.careeros.batch.ApplicationBatchService.ApplicantAction action) {
        public Boundary(
                String kind,
                String compactReason,
                String resultCode,
                String safeReason,
                String owner,
                boolean actionable,
                String compactStatus,
                String controllerType,
                String batchPolicy) {
            this(
                    kind,
                    compactReason,
                    resultCode,
                    safeReason,
                    owner,
                    actionable,
                    compactStatus,
                    controllerType,
                    batchPolicy,
                    null);
        }
    }

    private com.chengukargbo.careeros.batch.ApplicationBatchService batches;

    @org.springframework.beans.factory.annotation.Autowired
    void batchActions(
            @org.springframework.context.annotation.Lazy
                    com.chengukargbo.careeros.batch.ApplicationBatchService value) {
        batches = value;
    }

    private Boundary withAction(Long app, Boundary boundary) {
        if (batches == null) {
            return boundary;
        }
        var action = batches.applicantAction(app, boundary);
        boolean remaining = "REVIEW_PREPARATION".equals(action.kind());
        return new Boundary(
                remaining ? "PREPARATION" : boundary.kind(),
                remaining ? "REVIEW" : boundary.compactReason(),
                remaining ? "PREPARATION_REQUIREMENTS_PENDING" : boundary.resultCode(),
                ("RETRY".equals(action.kind()) || remaining)
                        ? action.reason()
                        : boundary.safeReason(),
                remaining ? "USER" : boundary.owner(),
                (remaining || boundary.actionableUserWork())
                        && !"START".equals(action.kind())
                        && !"CONTINUE".equals(action.kind())
                        && !"RETRY".equals(action.kind()),
                remaining
                        ? "Needs You — Finish application preparation"
                        : "RETRY".equals(action.kind())
                                ? "Preparation stopped"
                                : boundary.compactStatus(),
                remaining ? "LOCAL_MATERIAL" : boundary.controllerType(),
                boundary.batchPolicy(),
                action);
    }

    private QuestionReviewService questionReview;

    @org.springframework.beans.factory.annotation.Autowired
    void questionReview(@org.springframework.context.annotation.Lazy QuestionReviewService value) {
        questionReview = value;
    }

    private final ApplicationPreparationWorkflowService workflow;
    private final AtsPreparationPlanService plans;
    private com.chengukargbo.careeros.generation.JobContextAcquisitionService jobContexts;

    @org.springframework.beans.factory.annotation.Autowired
    void contexts(com.chengukargbo.careeros.generation.JobContextAcquisitionService value) {
        jobContexts = value;
    }

    private com.chengukargbo.careeros.intelligence.WritingIntelligenceService intelligence;

    @org.springframework.beans.factory.annotation.Autowired
    void intelligence(com.chengukargbo.careeros.intelligence.WritingIntelligenceService value) {
        intelligence = value;
    }

    private PreparationAuthorityService authority;

    @org.springframework.beans.factory.annotation.Autowired
    void authority(PreparationAuthorityService value) {
        authority = value;
    }

    @org.springframework.beans.factory.annotation.Autowired
    @org.springframework.context.annotation.Lazy
    private AutomaticFormVerification verification;

    private JdbcTemplate jdbc;

    @org.springframework.beans.factory.annotation.Autowired
    void setJdbc(JdbcTemplate value) {
        jdbc = value;
    }

    public PreparationNextBoundaryService(
            ApplicationPreparationWorkflowService workflow, AtsPreparationPlanService plans) {
        this.workflow = workflow;
        this.plans = plans;
    }

    /** Existing applicant handoffs own presentation independently of newer execution-operation records.
     * A stale or foreign lifecycle must never expose controls for a different browser. */
    String activeHandoffKind(Long app) {
        if (jdbc == null) {
            return null;
        }
        var inspections =
                jdbc.queryForList(
                        "select t.external_control_id from application_human_review_tasks t join supervised_browser_sessions s on s.id=t.supervised_browser_session_id where t.application_id=? and s.application_id=t.application_id and s.preparation_session_id=t.preparation_session_id and not exists(select 1 from application_preparation_sessions newer where newer.application_id=s.application_id and newer.id>s.preparation_session_id) and s.ended_at is null and s.last_seen_at>now()-interval '2 minutes' and s.state in ('INITIALIZED','WAITING_FOR_HUMAN','REVALIDATING') and t.state<>'RESOLVED' and t.external_control_id like 'CAREEROS_READ_ONLY_INSPECTION:INITIAL_OBSERVATION_%' order by t.id desc limit 1",
                        String.class, app);
        if (!inspections.isEmpty()) {
            String control = inspections.getFirst();
            if (control.contains("_CONTROL_")) {
                return "INSPECTION_CONTROL";
            }
            if (control.contains("_SIGN_IN_")) {
                return "INSPECTION_SIGN_IN";
            }
            if (control.contains("_POSSIBLE_VERIFICATION_")) {
                return "INSPECTION_POSSIBLE_VERIFICATION";
            }
            if (control.contains("_VERIFICATION_")) {
                return "INSPECTION_VERIFICATION";
            }
            return "INSPECTION_ASSISTANCE";
        }
        if (Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "select exists(select 1 from application_human_review_tasks t join supervised_browser_sessions s on s.id=t.supervised_browser_session_id where t.application_id=? and s.application_id=t.application_id and s.preparation_session_id=t.preparation_session_id and not exists(select 1 from application_preparation_sessions newer where newer.application_id=s.application_id and newer.id>s.preparation_session_id) and s.ended_at is null and s.state='INITIALIZED' and t.state<>'RESOLVED' and t.external_control_id='CAREEROS_SUPERVISED_READINESS')",
                        Boolean.class,
                        app))) {
            return "BROWSER_READINESS";
        }
        var rows =
                jdbc.queryForList(
                        """
    select t.category,t.boundary_key
    from application_human_review_tasks t join supervised_browser_sessions s on s.id=t.supervised_browser_session_id
    where t.application_id=? and s.application_id=t.application_id and s.preparation_session_id=t.preparation_session_id
      and not exists(select 1 from application_preparation_sessions newer where newer.application_id=s.application_id and newer.id>s.preparation_session_id)
      and s.ended_at is null and s.last_seen_at>now()-interval '2 minutes'
      and s.state in ('INITIALIZED','WAITING_FOR_HUMAN','REVALIDATING') and t.state in ('PENDING','IN_PROGRESS')
      and ((t.category='PROVIDER_MANUAL_ACTION' and t.boundary_key in ('HUMAN_CHALLENGE:AUTHENTICATION','HUMAN_CHALLENGE:POSSIBLE_VERIFICATION') and t.return_channel_ready_at is not null)
        or (t.category in ('COMPLETE_HUMAN_CHALLENGE','HUMAN_PROVIDER_INPUT_REQUIRED','FINAL_APPLICATION_REVIEW') and t.return_channel_ready_at is not null)
        or (t.category='PROVIDER_MANUAL_ACTION' and t.external_control_id='HUMAN_FINALIZATION'
          and exists(select 1 from human_finalization_boundaries f where f.human_review_task_id=t.id and f.supervised_browser_session_id=s.id and f.application_id=t.application_id and f.state='ACTIVE')))
    order by t.id desc limit 1
    """,
                        app);
        if (rows.isEmpty()) {
            return null;
        }
        var row = rows.getFirst();
        if ("HUMAN_CHALLENGE:AUTHENTICATION".equals(row.get("boundary_key"))) {
            return "BROWSER_AUTHENTICATION";
        }
        if ("HUMAN_CHALLENGE:POSSIBLE_VERIFICATION".equals(row.get("boundary_key"))) {
            return "BROWSER_VERIFICATION_UNCERTAIN";
        }
        return switch (row.get("category").toString()) {
            case "COMPLETE_HUMAN_CHALLENGE" -> "CAPTCHA";
            case "HUMAN_PROVIDER_INPUT_REQUIRED" -> "PROVIDER_INTERACTION";
            case "FINAL_APPLICATION_REVIEW" -> "FINAL_REVIEW";
            default -> "HUMAN_FINALIZATION";
        };
    }

    private static Boundary providerBoundary(String kind) {
        return switch (kind) {
            case "INSPECTION_CONTROL" ->
                    user(
                            kind,
                            "MANUAL",
                            "INSPECTION_ASSISTANCE_REQUIRED",
                            "Needs You — Review application question",
                            "READ_ONLY_INSPECTION");
            case "INSPECTION_ASSISTANCE" ->
                    user(
                            kind,
                            "MANUAL",
                            "INSPECTION_ASSISTANCE_REQUIRED",
                            "Application needs your help",
                            "READ_ONLY_INSPECTION");
            case "INSPECTION_SIGN_IN" ->
                    user(
                            kind,
                            "MANUAL",
                            "INSPECTION_ASSISTANCE_REQUIRED",
                            "Needs You — Sign in",
                            "READ_ONLY_INSPECTION");
            case "INSPECTION_POSSIBLE_VERIFICATION" ->
                    user(
                            kind,
                            "MANUAL",
                            "APPLICATION_VERIFICATION_UNCERTAIN",
                            "Check possible employer verification",
                            "READ_ONLY_INSPECTION");
            case "INSPECTION_VERIFICATION" ->
                    user(
                            kind,
                            "CAPTCHA",
                            "INSPECTION_ASSISTANCE_REQUIRED",
                            "Needs You — Complete verification",
                            "READ_ONLY_INSPECTION");
            case "BROWSER_READINESS" ->
                    user(
                            kind,
                            "REVIEW",
                            "SUPERVISED_READINESS_REQUIRED",
                            "Ready for supervised browsing",
                            "BROWSER_READINESS");
            case "BROWSER_AUTHENTICATION" ->
                    user(
                            kind,
                            "MANUAL",
                            "APPLICATION_SIGN_IN_REQUIRED",
                            "Sign in in the controlled employer browser",
                            "PROVIDER_INTERACTION");
            case "BROWSER_VERIFICATION_UNCERTAIN" ->
                    user(
                            kind,
                            "MANUAL",
                            "APPLICATION_VERIFICATION_UNCERTAIN",
                            "Check the possible employer verification step",
                            "PROVIDER_INTERACTION");
            case "CAPTCHA" -> user(kind, "CAPTCHA", "CAPTCHA_REQUIRED", "CAPTCHA", "CAPTCHA");
            case "PROVIDER_INTERACTION" ->
                    user(
                            kind,
                            "MANUAL",
                            "PROVIDER_INPUT_REQUIRED",
                            "Provider Input",
                            "PROVIDER_INTERACTION");
            case "FINAL_REVIEW" ->
                    user(
                            kind,
                            "REVIEW",
                            "FINAL_REVIEW_REQUIRED",
                            "Finish Application",
                            "FINAL_REVIEW");
            default ->
                    user(
                            kind,
                            "MANUAL",
                            "HUMAN_FINALIZATION_REQUIRED",
                            "Finish Application",
                            "HUMAN_FINALIZATION");
        };
    }

    private static Boundary user(
            String kind, String compact, String code, String message, String controller) {
        return new Boundary(
                kind,
                compact,
                code,
                message,
                "USER",
                true,
                "Needs You: " + message,
                controller,
                "PAUSE");
    }

    @Transactional(readOnly = true)
    public Boundary get(Long app) {
        return withAction(app, project(app, false));
    }

    /** Local work without action decoration, used when validating a new start. */
    public Boundary currentWork(Long app) {
        return project(app, false);
    }

    public Boundary project(Long app) {
        return withAction(app, project(app, true));
    }

    private Boundary project(Long app, boolean includeActiveProcessing) {
        if (jdbc != null) {
            if (Boolean.TRUE.equals(
                    jdbc.queryForObject(
                            "select exists(select 1 from tracked_entry_removals r join applications a on a.job_opportunity_id=r.job_opportunity_id where a.id=?)",
                            Boolean.class,
                            app))) {
                return new Boundary(
                        "REMOVED",
                        null,
                        "TRACKER_ENTRY_REMOVED",
                        "Removed from active tracking",
                        "TERMINAL",
                        false,
                        "Removed from tracker",
                        null,
                        "STOP");
            }
            var application =
                    jdbc.queryForMap(
                            "select status,application_date from applications where id=?", app);
            if ("APPLIED".equals(application.get("status"))) {
                return new Boundary(
                        "APPLIED",
                        null,
                        "APPLICATION_APPLIED",
                        "Application submitted",
                        "TERMINAL",
                        false,
                        "Applied"
                                + (application.get("application_date") == null
                                        ? ""
                                        : " — " + application.get("application_date")),
                        null,
                        "STOP");
            }
            if (Boolean.TRUE.equals(
                    jdbc.queryForObject(
                            "select exists(select 1 from application_locks where application_id=? and lock_state='ARCHIVED')",
                            Boolean.class,
                            app))) {
                return new Boundary(
                        "TERMINAL",
                        null,
                        "APPLICATION_ARCHIVED",
                        "Application archived",
                        "TERMINAL",
                        false,
                        "Archived",
                        null,
                        "STOP");
            }
            String status = application.get("status").toString();
            if (!status.equals("SAVED") && !status.equals("PREPARING")) {
                return new Boundary(
                        "TERMINAL",
                        null,
                        "PREPARATION_FINISHED",
                        "Preparation no longer active",
                        "TERMINAL",
                        false,
                        java.util.Arrays.stream(
                                        status.toLowerCase(java.util.Locale.ROOT).split("_"))
                                .map(
                                        word ->
                                                Character.toUpperCase(word.charAt(0))
                                                        + word.substring(1))
                                .collect(java.util.stream.Collectors.joining(" ")),
                        null,
                        "STOP");
            }
            var recoveryHold =
                    jdbc.query(
                            """
       select coalesce((e.safe_metadata_json->>'returnAt')::timestamptz > now(), false)
       from human_finalization_boundaries f left join human_intervention_events e
         on e.human_review_task_id=f.human_review_task_id and e.event_type='SUBMISSION_RECOVERY_HOLD'
       where f.id=(select max(id) from human_finalization_boundaries where application_id=?)
         and f.state='SUBMISSION_UNCERTAIN'
       order by e.id desc limit 1
       """,
                            rs -> rs.next() ? rs.getBoolean(1) : null,
                            app);
            if (Boolean.TRUE.equals(recoveryHold)) {
                return new Boundary(
                        "SUBMISSION_HOLD",
                        null,
                        "SUBMISSION_RECOVERY_HOLD",
                        "Application on hold",
                        "USER",
                        false,
                        "Application on hold",
                        "HUMAN_FINALIZATION",
                        "PAUSE");
            }
            if (Boolean.FALSE.equals(recoveryHold)) {
                return user(
                        "HUMAN_FINALIZATION",
                        "MANUAL",
                        "SUBMISSION_CONFIRMATION_REQUIRED",
                        "Check submission status",
                        "HUMAN_FINALIZATION");
            }
            if (authority != null && authority.constraint(app).blocked()) {
                return new Boundary(
                        "ELIGIBILITY",
                        "REVIEW",
                        "JOB_ELIGIBILITY_CONFLICT",
                        authority.constraint(app).message(),
                        "USER",
                        false,
                        "Not a match",
                        "JOB_EDITOR",
                        "STOP");
            }
            var handoff = activeHandoffKind(app);
            if (handoff != null) {
                return providerBoundary(handoff);
            }
            if (Boolean.TRUE.equals(
                    jdbc.queryForObject(
                            "select exists(select 1 from application_batch_items where application_id=? and state='WAITING_FOR_HUMAN' and result_code='APPLICATION_URL_REQUIRED') or exists(select 1 from application_human_review_tasks where application_id=? and state<>'RESOLVED' and external_control_id='CAREEROS_APPLICATION_LINK' and (preparation_session_id is null or exists(select 1 from observation_diagnostics d where d.session_id=preparation_session_id and d.kind='PRIMARY' and d.evidence_json::jsonb->>'category' in ('APPLICATION_DESTINATION_INVALID','APPLICATION_DESTINATION_MISMATCH','APPLICATION_SEARCH_RESULTS'))))",
                            Boolean.class,
                            app,
                            app))) {
                return user(
                        "APPLICATION_LINK",
                        "MANUAL",
                        "APPLICATION_URL_REQUIRED",
                        "Fix Application Link",
                        "JOB_EDITOR");
            }
            if (jobContexts != null && jobContexts.recoverable(app)) {
                if ("UNAVAILABLE".equals(jobContexts.current(app).state())
                        && Boolean.TRUE.equals(
                                jdbc.queryForObject(
                                        "select exists(select 1 from application_human_review_tasks where application_id=? and state<>'RESOLVED' and external_control_id='CAREEROS_JOB_CONTEXT')",
                                        Boolean.class,
                                        app))) {
                    return user(
                            "JOB_CONTEXT",
                            "MANUAL",
                            "JOB_CONTEXT_REQUIRED",
                            "Supply Job Description",
                            "JOB_EDITOR");
                }
                return new Boundary(
                        "JOB_CONTEXT_CAPTURE",
                        null,
                        "JOB_CONTEXT_MISSING",
                        "CareerOS needs the job description to continue. It will try to retrieve it from the employer's posting.",
                        "CAREEROS",
                        false,
                        "Needs job details",
                        null,
                        "CONTINUE");
            }
            if (verification != null) {
                Long snapshot =
                        jdbc.query(
                                """
        SELECT id FROM form_observation_snapshots
        WHERE form_target_id IN (SELECT id FROM application_form_targets WHERE application_id=?)
        ORDER BY id DESC LIMIT 1
        """,
                                rs -> rs.next() ? rs.getLong(1) : null,
                                app);
                if (snapshot != null
                        && java.util.Set.of("CHECKING", "QUEUED", "COOLDOWN", "RETRY")
                                .contains(
                                        java.util.Objects.toString(
                                                verification.status(app, snapshot), ""))) {
                    return new Boundary(
                            "FORM_VERIFICATION",
                            null,
                            "FORM_VERIFICATION_PENDING",
                            "CareerOS is checking the employer form",
                            "CAREEROS",
                            false,
                            "Checking Employer Form",
                            "FORM_VERIFICATION",
                            "WAIT");
                }
            }
            if (workflow.adoptedLocalReview(app) && !workflow.get(app).humanRequests().isEmpty()) {
                return user(
                        "APPLICATION_QUESTIONS",
                        "QUESTION",
                        "QUESTION_HUMAN_REVIEW_REQUIRED",
                        "Application Questions",
                        "APPLICANT_QUESTIONS");
            }
            var execution =
                    jdbc.queryForList(
                            "select state,expires_at<now() as expired from application_execution_operations where application_id=? and state<>'RECONCILED_NO_APPLICATION_CHANGE' order by created_at desc limit 1",
                            app);
            if (!execution.isEmpty() && !"CONFIRMED".equals(execution.getFirst().get("state"))) {
                String state = execution.getFirst().get("state").toString();
                if (Boolean.TRUE.equals(execution.getFirst().get("expired"))
                        || java.util.Set.of(
                                        "FAILED", "INDETERMINATE", "CHANGES_REQUIRED", "REVOKED")
                                .contains(state)) {
                    return user(
                            "APPLICATION_EXECUTION",
                            "REVIEW",
                            "APPLICATION_EXECUTION_REVIEW_REQUIRED",
                            "Check Application Status",
                            "LOCAL_MATERIAL");
                }
                if (!Boolean.TRUE.equals(
                        jdbc.queryForObject(
                                "select exists(select 1 from application_human_review_tasks where application_id=? and state<>'RESOLVED' and return_channel_ready_at is not null and category in ('COMPLETE_HUMAN_CHALLENGE','HUMAN_PROVIDER_INPUT_REQUIRED','PROVIDER_MANUAL_ACTION'))",
                                Boolean.class,
                                app))) {
                    return new Boundary(
                            "APPLICATION_EXECUTION",
                            "REVIEW",
                            "APPLICATION_EXECUTION_PROCESSING",
                            "CareerOS is completing the approved application",
                            "CAREEROS",
                            false,
                            "Processing application",
                            "LOCAL_MATERIAL",
                            "WAIT");
                }
            }
            var uploads =
                    jdbc.queryForList(
                            "select state,expires_at<now() as expired from provider_upload_operations where application_id=? and state<>'RECONCILED_NO_APPLICATION_CHANGE' order by created_at desc limit 1",
                            app);
            if (execution.isEmpty() && !uploads.isEmpty()) {
                String state = uploads.getFirst().get("state").toString();
                boolean expired = Boolean.TRUE.equals(uploads.getFirst().get("expired"));
                if (!state.equals("CONFIRMED")) {
                    if (expired || state.equals("FAILED") || state.equals("INDETERMINATE")) {
                        return user(
                                "PROVIDER_UPLOAD_RECOVERY",
                                "REVIEW",
                                "PROVIDER_UPLOAD_RECONCILIATION_REQUIRED",
                                "Verify Attachment",
                                "LOCAL_MATERIAL");
                    }
                    if (!Boolean.TRUE.equals(
                            jdbc.queryForObject(
                                    "select exists(select 1 from application_human_review_tasks where application_id=? and state<>'RESOLVED' and return_channel_ready_at is not null and category in ('COMPLETE_HUMAN_CHALLENGE','HUMAN_PROVIDER_INPUT_REQUIRED','FINAL_APPLICATION_REVIEW','PROVIDER_MANUAL_ACTION'))",
                                    Boolean.class,
                                    app))) {
                        return new Boundary(
                                "PROVIDER_UPLOAD_PROCESSING",
                                "REVIEW",
                                "PROVIDER_UPLOAD_PROCESSING",
                                "CareerOS is preparing and uploading the approved documents",
                                "CAREEROS",
                                false,
                                "Preparing documents for employer",
                                "LOCAL_MATERIAL",
                                "WAIT");
                    }
                }
            }
            var provider =
                    jdbc.queryForList(
                            "select category from application_human_review_tasks t where application_id=? and state<>'RESOLVED' and coalesce(t.intervention_state,'PENDING_USER') not in ('CANCELLED','COMPLETED') and (t.preparation_session_id is null or t.preparation_session_id=(select max(s.id) from application_preparation_sessions s where s.application_id=t.application_id)) and (category in ('COMPLETE_HUMAN_CHALLENGE','HUMAN_PROVIDER_INPUT_REQUIRED','FINAL_APPLICATION_REVIEW') or category='PROVIDER_MANUAL_ACTION' and external_control_id is null) and (category<>'HUMAN_PROVIDER_INPUT_REQUIRED' or return_channel_ready_at is not null) and (category<>'COMPLETE_HUMAN_CHALLENGE' or supervised_browser_session_id is null or return_channel_ready_at is not null) and not exists(select 1 from human_intervention_recovery_operations o where o.source_human_review_task_id=t.id and o.state='COMPLETED') order by id desc limit 1",
                            app);
            if (!provider.isEmpty()) {
                String category = provider.getFirst().get("category").toString();
                return category.equals("COMPLETE_HUMAN_CHALLENGE")
                        ? user("CAPTCHA", "CAPTCHA", "CAPTCHA_REQUIRED", "CAPTCHA", "CAPTCHA")
                        : category.equals("FINAL_APPLICATION_REVIEW")
                                ? user(
                                        "FINAL_REVIEW",
                                        "REVIEW",
                                        "FINAL_REVIEW_REQUIRED",
                                        "Finish Application",
                                        "FINAL_REVIEW")
                                : category.equals("PROVIDER_MANUAL_ACTION")
                                        ? user(
                                                "HUMAN_FINALIZATION",
                                                "MANUAL",
                                                "HUMAN_FINALIZATION_REQUIRED",
                                                "Finish Application",
                                                "HUMAN_FINALIZATION")
                                        : user(
                                                "PROVIDER_INTERACTION",
                                                "MANUAL",
                                                "PROVIDER_INPUT_REQUIRED",
                                                "Provider Input",
                                                "PROVIDER_INTERACTION");
            }
            if (includeActiveProcessing
                    && Boolean.TRUE.equals(
                            jdbc.queryForObject(
                                    "select exists(select 1 from application_batch_items where application_id=? and state='RUNNING')",
                                    Boolean.class,
                                    app))) {
                return new Boundary(
                        "PROCESSING",
                        null,
                        "PROCESSING",
                        "CareerOS is processing this application",
                        "CAREEROS",
                        false,
                        "Preparing application",
                        null,
                        "CONTINUE");
            }
            if (resumeSelections != null && resumeSelections.selectionNeeded(app)) {
                return user(
                        "MATERIAL",
                        "REVIEW",
                        "RESUME_SELECTION_REQUIRED",
                        "Choose or confirm a résumé for this application.",
                        "LOCAL_MATERIAL");
            }
            if (Boolean.TRUE.equals(
                    jdbc.queryForObject(
                            "select exists(select 1 from application_human_review_tasks where application_id=? and state<>'RESOLVED' and external_control_id='CAREEROS_PREPARATION_APPROVAL')",
                            Boolean.class,
                            app))) {
                return user(
                        "PREPARATION_AUTHORITY",
                        "REVIEW",
                        "PREPARATION_APPROVAL_REQUIRED",
                        "Start application",
                        "PREPARATION_APPROVAL");
            }
            if (!Boolean.TRUE.equals(
                    jdbc.queryForObject(
                            "select exists(select 1 from application_preparation_sessions where application_id=?)",
                            Boolean.class,
                            app))) {
                return new Boundary(
                        "NONE",
                        null,
                        "NO_PREPARATION_WORK",
                        "No active preparation work",
                        "NONE",
                        false,
                        "No action needed",
                        null,
                        "STOP");
            }
        }
        var run = workflow.get(app);
        // Known answers can still require employer control verification. That must not hide
        // local material preparation; the execution path retains those control checks.
        var reviewed =
                questionReview == null || run.humanRequests().isEmpty()
                        ? null
                        : questionReview.get(app);
        if (!run.humanRequests().isEmpty()
                && (reviewed == null
                        || reviewed.unresolved() > 0
                        || reviewed.interactionRequired() == 0)) {
            return user(
                    "APPLICATION_QUESTIONS",
                    "QUESTION",
                    "QUESTION_HUMAN_REVIEW_REQUIRED",
                    "Application Questions",
                    "APPLICANT_QUESTIONS");
        }
        if (run.waitingMaterialCount() > 0) {
            var materialPlan = plans.get(app);
            if (materialPlan.items().stream()
                    .filter(i -> i.required() && i.kind() == AtsPreparationPlanDtos.ItemKind.UPLOAD)
                    .allMatch(i -> i.status() == AtsPreparationPlanDtos.ItemStatus.READY)) {
                return user(
                        "MATERIAL_UPLOAD_AUTHORITY",
                        "REVIEW",
                        "MATERIAL_UPLOAD_AUTHORITY_REQUIRED",
                        "Application Review",
                        "LOCAL_MATERIAL");
            }
            boolean cover =
                    materialPlan.items().stream()
                            .anyMatch(
                                    i ->
                                            i.required()
                                                    && "UPLOAD_COVER_LETTER".equals(i.inputType())
                                                    && i.status()
                                                            != AtsPreparationPlanDtos.ItemStatus
                                                                    .READY);
            if (cover) {
                boolean drafted =
                        jdbc != null
                                && Boolean.TRUE.equals(
                                        jdbc.queryForObject(
                                                "select exists(select 1 from writing_revisions r join writing_contents c on c.id=r.writing_content_id where c.application_id=? and c.requirement_id='CAREEROS_COVER_LETTER_WRITING' and r.authorship='AI_GENERATED')",
                                                Boolean.class,
                                                app));
                boolean humanOnly =
                        jdbc != null
                                && Boolean.TRUE.equals(
                                        jdbc.queryForObject(
                                                "select coalesce((select plan_json like '%NEEDS_USER_AUTHORED_MATERIAL%' from local_preparation_plans where application_id=? order by id desc limit 1),false)",
                                                Boolean.class, app));
                boolean generationStopped =
                        jdbc != null
                                && Boolean.TRUE.equals(
                                        jdbc.queryForObject(
                                                "select exists(select 1 from application_batch_items where application_id=? and (state='FAILED' and safe_reason like 'Assisted generation is unavailable%' or state='WAITING_FOR_HUMAN' and result_code='COVER_LETTER_WRITING_REVIEW_REQUIRED') and id=(select max(id) from application_batch_items where application_id=?))",
                                                Boolean.class, app, app));
                if (!drafted
                        && !humanOnly
                        && (generationStopped
                                || intelligence != null && !intelligence.available())) {
                    return user(
                            "WRITING",
                            "REVIEW",
                            "COVER_LETTER_WRITING_REVIEW_REQUIRED",
                            intelligence != null && intelligence.available()
                                    ? "Review or retry your cover-letter draft in the writing workspace."
                                    : "Assisted writing is unavailable. Choose a basic draft or write your cover letter in the writing workspace.",
                            "LOCAL_WRITING");
                }
                if (!drafted && !humanOnly) {
                    return new Boundary(
                            "WRITING_GENERATION",
                            "REVIEW",
                            "COVER_LETTER_GENERATION_PENDING",
                            "CareerOS must prepare the cover-letter draft before requesting review",
                            "CAREEROS",
                            false,
                            "Preparing cover letter",
                            null,
                            "CONTINUE");
                }
                return user(
                        "WRITING",
                        "REVIEW",
                        "COVER_LETTER_WRITING_REVIEW_REQUIRED",
                        "Cover Letter",
                        "LOCAL_WRITING");
            }
            boolean resumeMissing =
                    materialPlan.items().stream()
                            .anyMatch(
                                    i ->
                                            i.required()
                                                    && "UPLOAD_RESUME".equals(i.inputType())
                                                    && i.status()
                                                            != AtsPreparationPlanDtos.ItemStatus
                                                                    .READY);
            return user(
                    "MATERIAL",
                    "REVIEW",
                    "MATERIAL_SELECTION_REQUIRED",
                    resumeMissing
                            ? "Choose a résumé before CareerOS can prepare the employer application."
                            : "Review application materials",
                    "LOCAL_MATERIAL");
        }
        if (!run.humanRequests().isEmpty()) {
            return user(
                    "APPLICATION_QUESTIONS",
                    "QUESTION",
                    "QUESTION_HUMAN_REVIEW_REQUIRED",
                    "Application Questions",
                    "APPLICANT_QUESTIONS");
        }
        if (run.readyForSubmission()) {
            return user(
                    "SUBMISSION",
                    "REVIEW",
                    "SUBMISSION_AUTHORITY_REQUIRED",
                    "Submission Approval",
                    "SUBMISSION_AUTHORITY");
        }
        if (run.state() == PreparationWorkflowDtos.WorkflowState.READY_FOR_REVIEW) {
            return user(
                    "FINAL_REVIEW",
                    "REVIEW",
                    "FINAL_REVIEW_REQUIRED",
                    "Finish Application",
                    "FINAL_REVIEW");
        }
        if (run.waitingVerificationCount() > 0) {
            return new Boundary(
                    "PROVIDER_VERIFICATION",
                    "MANUAL",
                    "PROVIDER_VERIFICATION_REQUIRED",
                    "Provider material verification is required",
                    "PROVIDER",
                    false,
                    "Waiting for provider verification",
                    null,
                    "WAIT");
        }
        if (run.state() == PreparationWorkflowDtos.WorkflowState.PREPARING
                || run.state() == PreparationWorkflowDtos.WorkflowState.PREPARATION_NOT_STARTED) {
            return new Boundary(
                    "PREPARATION",
                    "MANUAL",
                    "PREPARATION_IN_PROGRESS",
                    "CareerOS preparation has work remaining",
                    "CAREEROS",
                    false,
                    "Preparing application",
                    null,
                    "CONTINUE");
        }
        if (run.state() == PreparationWorkflowDtos.WorkflowState.BLOCKED_UNSUPPORTED
                || run.state() == PreparationWorkflowDtos.WorkflowState.BLOCKED_PROVIDER_STATE
                || run.state() == PreparationWorkflowDtos.WorkflowState.PREPARATION_STALE) {
            return new Boundary(
                    "BLOCKED",
                    "MANUAL",
                    "PREPARATION_BLOCKED",
                    String.join("; ", run.blockers()),
                    "CAREEROS",
                    false,
                    "Preparation blocked",
                    null,
                    "WAIT");
        }
        return user(
                "PROVIDER_AUTHORITY",
                "REVIEW",
                "PREPARATION_AUTHORITY_REQUIRED",
                "Start application",
                "PREPARATION_APPROVAL");
    }
}

@RestController
@RequestMapping("/api/applications/{applicationId}/preparation/next-boundary")
class PreparationNextBoundaryController {
    private final PreparationNextBoundaryService service;
    private final PreparationOwnedWorkService owned;

    PreparationNextBoundaryController(
            PreparationNextBoundaryService service, PreparationOwnedWorkService owned) {
        this.service = service;
        this.owned = owned;
    }

    @org.springframework.beans.factory.annotation.Autowired
    com.chengukargbo.careeros.generation.JobContextAcquisitionService contexts;

    @org.springframework.beans.factory.annotation.Autowired ObservationWorkerLaunchService worker;

    @org.springframework.beans.factory.annotation.Autowired
    com.chengukargbo.careeros.humanreview.HumanReviewService humans;

    @org.springframework.beans.factory.annotation.Autowired
    com.chengukargbo.careeros.humanreview.HumanReviewTaskRepository tasks;

    @org.springframework.beans.factory.annotation.Autowired
    com.chengukargbo.careeros.batch.ApplicationBatchService batches;

    @org.springframework.beans.factory.annotation.Autowired
    com.chengukargbo.careeros.batch.LocalAnswerBatchContinuationService continuation;

    @GetMapping("/job-context")
    public com.chengukargbo.careeros.generation.JobContextAcquisitionService.BrowserContext context(
            @PathVariable Long applicationId) {
        return contexts.browserContext(applicationId);
    }

    @PostMapping("/job-context")
    public com.chengukargbo.careeros.generation.JobContextAcquisitionService.Result contextResult(
            @PathVariable Long applicationId,
            @RequestBody
                    com.chengukargbo.careeros.generation.JobContextAcquisitionService.BrowserResult
                            result) {
        return contexts.saveBrowserContext(applicationId, result);
    }

    private final java.util.concurrent.ConcurrentHashMap<Long, Object> contextLocks =
            new java.util.concurrent.ConcurrentHashMap<>();

    @PostMapping("/continue-context")
    public PreparationNextBoundaryService.Boundary recover(@PathVariable Long applicationId) {
        synchronized (contextLocks.computeIfAbsent(applicationId, ignored -> new Object())) {
            return recoverContext(applicationId);
        }
    }

    private PreparationNextBoundaryService.Boundary recoverContext(Long applicationId) {
        var checkpoint = contexts.browserContext(applicationId);
        if (checkpoint.missing()) {
            try {
                worker.captureContext(applicationId, checkpoint.sessionId());
            } catch (
                    com.chengukargbo.careeros.common.exception.BusinessValidationException
                            unavailable) {
                if (tasks
                        .findByApplicationIdAndStateNotOrderByCreatedAtAsc(
                                applicationId,
                                com.chengukargbo.careeros.humanreview.HumanReviewTask.State
                                        .RESOLVED)
                        .stream()
                        .noneMatch(t -> "CAREEROS_JOB_CONTEXT".equals(t.getExternalControlId()))) {
                    humans.queue(
                            applicationId,
                            null,
                            com.chengukargbo.careeros.handoff.HumanActionRequest.Category
                                    .PROVIDER_MANUAL_ACTION,
                            "CareerOS could not verify the job description. Add or review the description in Job Details to continue. Your saved application form is preserved.",
                            "CAREEROS_JOB_CONTEXT",
                            checkpoint.sessionId());
                }
                return service.get(applicationId);
            }
        }
        if (contexts.browserContext(applicationId).missing()) {
            throw new com.chengukargbo.careeros.common.exception.BusinessValidationException(
                    "The job description is still unavailable");
        }
        tasks
                .findByApplicationIdAndStateNotOrderByCreatedAtAsc(
                        applicationId,
                        com.chengukargbo.careeros.humanreview.HumanReviewTask.State.RESOLVED)
                .stream()
                .filter(t -> "CAREEROS_JOB_CONTEXT".equals(t.getExternalControlId()))
                .forEach(
                        t -> {
                            t.resolve();
                            tasks.save(t);
                        });
        var ids = batches.recoverLocalContext(applicationId);
        var boundary = owned.prepare(applicationId);
        if (boundary.actionableUserWork()) {
            humans.reconcileQueue(applicationId);
        }
        continuation.resume(ids);
        return boundary;
    }

    @GetMapping
    public PreparationNextBoundaryService.Boundary get(@PathVariable Long applicationId) {
        return service.get(applicationId);
    }

    @PostMapping("/prepare-owned-work")
    public PreparationNextBoundaryService.Boundary prepare(@PathVariable Long applicationId) {
        return owned.prepare(applicationId);
    }
}

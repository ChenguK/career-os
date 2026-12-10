package com.chengukargbo.careeros.humanreview;

import com.chengukargbo.careeros.applications.ApplicationRepository;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.handoff.HumanActionRequest.Category;
import com.chengukargbo.careeros.preparation.ApplicationPreparationWorkflowService;
import com.chengukargbo.careeros.preparation.PreparationWorkflowDtos.WorkflowState;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@Service
@Transactional
public class HumanReviewService {
    public static final String PREPARATION_APPROVAL_CONTROL = "CAREEROS_PREPARATION_APPROVAL";
    public static final String COVER_LETTER_WRITING_CONTROL = "CAREEROS_COVER_LETTER_WRITING";
    public static final String FORM_VERIFICATION_PREFIX = "CAREEROS_FORM_VERIFICATION:";
    public static final String OPTIONAL_COVER_LETTER_CONTROL = "CAREEROS_OPTIONAL_COVER_LETTER";
    public static final String RESUME_SELECTION_CONTROL = "CAREEROS_RESUME_SELECTION";
    public static final String UPLOAD_AUTHORITY_CONTROL = "CAREEROS_PROVIDER_UPLOAD_AUTHORITY";
    private com.chengukargbo.careeros.preparation.AtsPreparationPlanService preparationPlans;
    private com.chengukargbo.careeros.preparation.PreparationNextBoundaryService boundaries;

    @org.springframework.beans.factory.annotation.Autowired
    void setBoundaries(com.chengukargbo.careeros.preparation.PreparationNextBoundaryService value) {
        boundaries = value;
    }

    @org.springframework.beans.factory.annotation.Autowired
    void setPreparationPlans(
            com.chengukargbo.careeros.preparation.AtsPreparationPlanService plans) {
        preparationPlans = plans;
    }

    private final com.chengukargbo.careeros.preparation.LocalPreparationPlanRepository localPlans;

    public record Summary(String compactStatus, String detail, long pendingCount) {
        public static Summary empty() {
            return new Summary(null, null, 0);
        }
    }

    public record TaskView(
            Long id,
            Long applicationId,
            Long batchId,
            Category category,
            String compactStatus,
            String explanation,
            String state,
            String externalControlId,
            Long preparationSessionId,
            String taskKind,
            String supervisedBrowserSessionId) {
        public TaskView(
                Long id,
                Long applicationId,
                Long batchId,
                Category category,
                String compactStatus,
                String explanation,
                String state,
                String externalControlId,
                Long preparationSessionId,
                String taskKind) {
            this(
                    id,
                    applicationId,
                    batchId,
                    category,
                    compactStatus,
                    explanation,
                    state,
                    externalControlId,
                    preparationSessionId,
                    taskKind,
                    null);
        }
    }

    public record Transition(
            String outcome,
            TaskView completedTask,
            TaskView nextTask,
            String workflowState,
            String message) {}

    public record LocalProgress(int total, int completed) {}

    public LocalProgress localProgress(Long applicationId, Long sessionId) {
        Map<String, HumanReviewTask> latest = new LinkedHashMap<>();
        if (sessionId != null) {
            for (var task :
                    tasks.findByApplicationIdAndPreparationSessionIdOrderByIdAsc(
                            applicationId, sessionId)) {
                if (task.getCategory() == Category.REVIEW_GENERATED_WRITTEN_RESPONSE
                        && task.getExternalControlId() != null
                        && !task.getExternalControlId().startsWith("NARRATIVE:")
                        && new com.chengukargbo.careeros.preparation.ApplicantFactSemanticResolver()
                                .resolve(
                                        task.getExplanation(),
                                        com.chengukargbo.careeros.questions.QuestionEnums.AnswerType
                                                .TEXT)
                                .requiresHumanConfirmation()) {
                    latest.put(task.getExternalControlId(), task);
                }
            }
        }
        return new LocalProgress(
                latest.size(),
                (int)
                        latest.values().stream()
                                .filter(task -> task.getState() == HumanReviewTask.State.RESOLVED)
                                .count());
    }

    private final HumanReviewTaskRepository tasks;
    private final AutomationBatchRepository batches;
    private final ApplicationRepository applications;
    private final ApplicationPreparationWorkflowService workflow;
    private HumanInterventionRecoveryOperationRepository recoveries;
    private org.springframework.jdbc.core.JdbcTemplate jdbc;

    @org.springframework.beans.factory.annotation.Autowired
    public HumanReviewService(
            HumanReviewTaskRepository tasks,
            AutomationBatchRepository batches,
            ApplicationRepository applications,
            ApplicationPreparationWorkflowService workflow,
            com.chengukargbo.careeros.preparation.LocalPreparationPlanRepository localPlans) {
        this.tasks = tasks;
        this.batches = batches;
        this.applications = applications;
        this.workflow = workflow;
        this.localPlans = localPlans;
    }

    public HumanReviewService(
            HumanReviewTaskRepository tasks,
            AutomationBatchRepository batches,
            ApplicationRepository applications,
            ApplicationPreparationWorkflowService workflow) {
        this(tasks, batches, applications, workflow, null);
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setRecoveries(HumanInterventionRecoveryOperationRepository value) {
        recoveries = value;
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setJdbc(org.springframework.jdbc.core.JdbcTemplate value) {
        jdbc = value;
    }

    public AutomationBatch createBatch() {
        return batches.save(new AutomationBatch());
    }

    public AutomationBatch availability(Long id, String decision) {
        AutomationBatch batch =
                batches.findById(id)
                        .orElseThrow(
                                () ->
                                        new BusinessValidationException(
                                                "Automation batch not found"));
        if ("SAVE_FOR_LATER".equals(decision) || "TIMEOUT".equals(decision)) {
            batch.deferHumanTasks();
        } else if (!"YES".equals(decision)) {
            throw new BusinessValidationException("Unsupported availability decision");
        }
        return batch;
    }

    public TaskView queue(
            Long applicationId,
            Long batchId,
            Category category,
            String explanation,
            String externalControlId,
            Long sessionId) {
        if (!applications.existsById(applicationId)) {
            throw new BusinessValidationException("Application not found");
        }
        if (batchId != null && !batches.existsById(batchId)) {
            throw new BusinessValidationException("Automation batch not found");
        }
        return view(
                tasks.save(
                        new HumanReviewTask(
                                applicationId,
                                batchId,
                                category,
                                explanation,
                                externalControlId,
                                sessionId)));
    }

    public TaskView queueApplicationLink(Long applicationId, Long sessionId) {
        applications.lockForMaterialSelectionById(applicationId);
        return active(applicationId).stream()
                .filter(task -> "CAREEROS_APPLICATION_LINK".equals(task.getExternalControlId()))
                .findFirst()
                .map(this::view)
                .orElseGet(
                        () ->
                                queue(
                                        applicationId,
                                        null,
                                        Category.REVIEW_REQUIRED_FIELDS,
                                        "Review the direct application link for this employer and position.",
                                        "CAREEROS_APPLICATION_LINK",
                                        sessionId));
    }

    public TaskView queuePreparationApproval(Long applicationId, Long batchId) {
        return active(applicationId).stream()
                .filter(
                        t ->
                                PREPARATION_APPROVAL_CONTROL.equals(t.getExternalControlId())
                                        && Objects.equals(batchId, t.getBatchId()))
                .findFirst()
                .map(this::view)
                .orElseGet(
                        () ->
                                queue(
                                        applicationId,
                                        batchId,
                                        Category.REVIEW_REQUIRED_FIELDS,
                                        "Review this application and approve CareerOS to prepare it. This does not authorize provider submission.",
                                        PREPARATION_APPROVAL_CONTROL,
                                        null));
    }

    public void resolveAutomaticResumeSelection(Long applicationId) {
        active(applicationId).stream()
                .filter(task -> RESUME_SELECTION_CONTROL.equals(task.getExternalControlId()))
                .forEach(
                        task -> {
                            task.resolve();
                            recordActivityCompletion(task, "AUTOMATIC_RESUME_SELECTED");
                        });
    }

    public void resolveApplicationLink(Long applicationId) {
        resolveApplicationLink(applicationId, null, null);
    }

    public void resolveApplicationLink(Long applicationId, String previousUrl, String currentUrl) {
        String metadata =
                new tools.jackson.databind.ObjectMapper()
                        .writeValueAsString(
                                Map.of(
                                        "previousUrl",
                                        navigationHistoryUrl(previousUrl),
                                        "currentUrl",
                                        navigationHistoryUrl(currentUrl)));
        active(applicationId).stream()
                .filter(task -> "CAREEROS_APPLICATION_LINK".equals(task.getExternalControlId()))
                .forEach(
                        task -> {
                            task.resolve();
                            recordTaskEvent(
                                    task,
                                    "APPLICATION_LINK_CORRECTED",
                                    "ACTIVITY_COMPLETED",
                                    metadata);
                        });
    }

    private String navigationHistoryUrl(String value) {
        if (value == null) {
            return "";
        }
        try {
            var uri = java.net.URI.create(value);
            if (!Set.of("https", "http").contains(uri.getScheme()) || uri.getHost() == null) {
                return "";
            }
            return uri.getScheme()
                    + "://"
                    + uri.getHost()
                    + (uri.getPort() == -1 ? "" : ":" + uri.getPort())
                    + Objects.toString(uri.getRawPath(), "");
        } catch (IllegalArgumentException error) {
            return "";
        }
    }

    public void supersedePreparationApproval(Long applicationId, Long batchId) {
        active(applicationId).stream()
                .filter(
                        t ->
                                PREPARATION_APPROVAL_CONTROL.equals(t.getExternalControlId())
                                        && Objects.equals(batchId, t.getBatchId()))
                .forEach(
                        t -> {
                            t.resolve();
                            recordTaskEvent(
                                    t, "LEGACY_PREPARATION_APPROVAL_SUPERSEDED", "TASK_SUPERSEDED");
                        });
    }

    public void resolvePreparationApproval(Long applicationId, Long batchId) {
        active(applicationId).stream()
                .filter(
                        t ->
                                PREPARATION_APPROVAL_CONTROL.equals(t.getExternalControlId())
                                        && Objects.equals(batchId, t.getBatchId()))
                .forEach(
                        t -> {
                            t.resolve();
                            recordActivityCompletion(t, "PREPARATION_APPROVAL_ACCEPTED");
                        });
    }

    @Transactional(readOnly = true)
    public List<TaskView> details(Long applicationId) {
        return visible(applicationId).stream().map(this::view).toList();
    }

    @Transactional(readOnly = true)
    public Summary summary(Long applicationId) {
        List<HumanReviewTask> active = visible(applicationId);
        if (active.isEmpty()) {
            return Summary.empty();
        }
        HumanReviewTask top =
                active.stream()
                        .min(Comparator.comparingInt(t -> priority(t.getCompactStatus())))
                        .orElseThrow();
        return new Summary(top.getCompactStatus().name(), top.getExplanation(), active.size());
    }

    @Transactional(readOnly = true)
    public Summary executionExceptions(Long applicationId) {
        var pending =
                visible(applicationId).stream()
                        .filter(
                                t ->
                                        !PREPARATION_APPROVAL_CONTROL.equals(
                                                        t.getExternalControlId())
                                                && !UPLOAD_AUTHORITY_CONTROL.equals(
                                                        t.getExternalControlId())
                                                && !(t.getExternalControlId() == null
                                                        && t.getCategory()
                                                                == Category
                                                                        .FINAL_APPLICATION_REVIEW))
                        .toList();
        if (pending.isEmpty()) {
            return Summary.empty();
        }
        var top =
                pending.stream()
                        .min(Comparator.comparingInt(t -> priority(t.getCompactStatus())))
                        .orElseThrow();
        return new Summary(top.getCompactStatus().name(), top.getExplanation(), pending.size());
    }

    public TaskView localWritingTask(Long applicationId) {
        return tasks
                .findByApplicationIdAndStateNotOrderByCreatedAtAsc(
                        applicationId, HumanReviewTask.State.RESOLVED)
                .stream()
                .filter(t -> COVER_LETTER_WRITING_CONTROL.equals(t.getExternalControlId()))
                .findFirst()
                .map(this::view)
                .orElseThrow(
                        () -> new BusinessValidationException("Local writing work is unavailable"));
    }

    @Transactional(readOnly = true)
    public List<TaskView> writingTasks(Long applicationId) {
        return active(applicationId).stream().map(this::view).toList();
    }

    private boolean internalPreparationTask(HumanReviewTask task) {
        String key = Objects.toString(task.getExternalControlId(), "");
        return OPTIONAL_COVER_LETTER_CONTROL.equals(key)
                || key.startsWith(FORM_VERIFICATION_PREFIX);
    }

    private boolean submissionHeld(HumanReviewTask task) {
        return jdbc != null
                && Boolean.TRUE.equals(
                        jdbc.query(
                                """
            select (safe_metadata_json->>'returnAt')::timestamptz>now()
            from human_intervention_events where human_review_task_id=? and event_type='SUBMISSION_RECOVERY_HOLD'
            order by id desc limit 1
            """,
                                rs -> rs.next() && rs.getBoolean(1),
                                task.getId()));
    }

    private boolean obsoleteObservationTask(HumanReviewTask task) {
        if (jdbc == null
                || task.getPreparationSessionId() == null
                || task.getExternalControlId() == null
                || !task.getExternalControlId()
                        .startsWith("CAREEROS_READ_ONLY_INSPECTION:INITIAL_OBSERVATION_")) {
            return false;
        }
        return Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "select exists(select 1 from application_preparation_sessions where application_id=? and id>?)",
                        Boolean.class,
                        task.getApplicationId(),
                        task.getPreparationSessionId()));
    }

    private List<HumanReviewTask> visible(Long applicationId) {
        var current =
                active(applicationId).stream()
                        .filter(t -> !internalPreparationTask(t) && !submissionHeld(t))
                        .filter(t -> !obsoleteObservationTask(t))
                        .toList();
        if (boundaries == null || current.isEmpty()) {
            return current;
        }
        // Applicant action labels can group questions/materials under "Preparation".
        // Task visibility must use the underlying work, not that presentation decoration.
        var boundary = boundaries.currentWork(applicationId);
        if (boundary == null) {
            return current;
        }
        current =
                current.stream()
                        .filter(
                                t ->
                                        !"CAREEROS_APPLICATION_LINK"
                                                        .equals(t.getExternalControlId())
                                                || "APPLICATION_LINK".equals(boundary.kind()))
                        .toList();
        if (!boundary.actionableUserWork()) {
            return current.stream()
                    .filter(
                            t ->
                                    t.getExternalControlId() != null
                                            && (t.getExternalControlId()
                                                            .startsWith(
                                                                    "CAREEROS_READ_ONLY_INSPECTION:")
                                                    || SupervisedBrowserSessionService
                                                            .CONTROLLER_READINESS
                                                            .equals(t.getExternalControlId())))
                    .toList();
        }
        return current.stream()
                .filter(
                        t ->
                                t.getCategory() != Category.REVIEW_GENERATED_WRITTEN_RESPONSE
                                        || "APPLICATION_QUESTIONS".equals(boundary.kind()))
                .toList();
    }

    public TaskView start(Long applicationId, Long taskId) {
        HumanReviewTask task = owned(applicationId, taskId);
        task.start();
        return view(task);
    }

    public record CompletionReceipt(boolean completed, String message) {}

    @Transactional(readOnly = true)
    public CompletionReceipt completion(Long app, Long taskId) {
        var task = owned(app, taskId);
        if (task.getState() != HumanReviewTask.State.RESOLVED) {
            return new CompletionReceipt(false, null);
        }
        if (task.getInterventionState() == HumanReviewTask.InterventionState.CANCELLED
                || task.getInterventionState() == HumanReviewTask.InterventionState.FAILED) {
            return new CompletionReceipt(false, null);
        }
        if (jdbc != null
                && Boolean.TRUE.equals(
                        jdbc.queryForObject(
                                "select exists(select 1 from human_finalization_boundaries f join applications a on a.id=f.application_id where f.human_review_task_id=? and a.id=? and a.status='APPLIED' and f.state='USER_CONFIRMED_SUBMITTED')",
                                Boolean.class,
                                taskId,
                                app))) {
            return new CompletionReceipt(
                    true, "Application submitted. CareerOS has updated its status to Applied.");
        }
        if (task.getInterventionState() == HumanReviewTask.InterventionState.COMPLETED
                && jdbc != null
                && Boolean.TRUE.equals(
                        jdbc.queryForObject(
                                "select exists(select 1 from human_intervention_events where human_review_task_id=? and event_type='INTERVENTION_COMPLETED')",
                                Boolean.class,
                                taskId))) {
            return new CompletionReceipt(
                    true,
                    task.getCategory() == Category.COMPLETE_HUMAN_CHALLENGE
                            ? "CAPTCHA completed. CareerOS can continue preparing this application."
                            : "Your changes were checked and saved. CareerOS can continue this application.");
        }
        if (task.getExternalControlId() != null
                && task.getExternalControlId().startsWith("CAREEROS_READ_ONLY_INSPECTION:")
                && task.getSupervisedBrowserSession() != null
                && task.getSupervisedBrowserSession().getState()
                        == SupervisedBrowserSession.State.ENDED) {
            return new CompletionReceipt(
                    true, "Employer form review completed. Your saved application is unchanged.");
        }
        if (jdbc != null
                && Boolean.TRUE.equals(
                        jdbc.queryForObject(
                                "select exists(select 1 from human_intervention_events where human_review_task_id=? and event_type='ACTIVITY_COMPLETED')",
                                Boolean.class,
                                taskId))) {
            return new CompletionReceipt(
                    true,
                    "Your assistance was accepted and saved. CareerOS can continue this application.");
        }
        return new CompletionReceipt(false, null);
    }

    private void recordActivityCompletion(HumanReviewTask task, String reason) {
        recordTaskEvent(task, reason, "ACTIVITY_COMPLETED");
    }

    private void recordTaskEvent(HumanReviewTask task, String reason, String event) {
        recordTaskEvent(task, reason, event, "{}");
    }

    private void recordTaskEvent(
            HumanReviewTask task, String reason, String event, String metadata) {
        if (jdbc != null) {
            jdbc.update(
                    "insert into human_intervention_events(human_review_task_id,supervised_browser_session_id,event_type,previous_intervention_state,resulting_intervention_state,reason_code,safe_metadata_json,created_at) select id,supervised_browser_session_id,?,intervention_state,coalesce(intervention_state,'COMPLETED'),?, cast(? as jsonb),now() from application_human_review_tasks t where id=? and not exists(select 1 from human_intervention_events e where e.human_review_task_id=t.id and e.event_type=?)",
                    event,
                    reason,
                    metadata,
                    task.getId(),
                    event);
        }
    }

    public void feedback(Long app, Long taskId, String comment) {
        owned(app, taskId);
        if (comment == null || comment.isBlank()) {
            return;
        }
        if (comment.length() > 4000) {
            throw new BusinessValidationException("Keep the comment under 4,000 characters.");
        }
        jdbc.update(
                "insert into human_intervention_events(human_review_task_id,supervised_browser_session_id,event_type,previous_intervention_state,resulting_intervention_state,reason_code,safe_metadata_json,created_at) select id,supervised_browser_session_id,'APPLICANT_REVIEW_FEEDBACK',intervention_state,coalesce(intervention_state,'PENDING_USER'),'USER_COMMENT',jsonb_build_object('comment',cast(? as text),'source','APPLICANT'),now() from application_human_review_tasks t where id=? and not exists(select 1 from human_intervention_events e where e.human_review_task_id=t.id and e.event_type='APPLICANT_REVIEW_FEEDBACK' and e.safe_metadata_json->>'comment'=?)",
                comment.trim(),
                taskId,
                comment.trim());
    }

    public TaskView saveForLater(Long applicationId, Long taskId) {
        HumanReviewTask task = owned(applicationId, taskId);
        task.queue();
        return view(task);
    }

    public TaskView technicalFailure(Long applicationId, Long taskId) {
        return saveForLater(applicationId, taskId);
    }

    public record LegacyTaskClassification(
            Long taskId, Long applicationId, String category, String reason) {}

    @Transactional(readOnly = true)
    public List<LegacyTaskClassification> classifyLegacy(Long app) {
        var application = applications.findById(app).orElseThrow();
        boolean terminal = !Set.of("SAVED", "PREPARING").contains(application.getStatus().name());
        return tasks
                .findByApplicationIdAndStateNotOrderByCreatedAtAsc(
                        app, HumanReviewTask.State.RESOLVED)
                .stream()
                .map(
                        task -> {
                            if (terminal) {
                                return new LegacyTaskClassification(
                                        task.getId(),
                                        app,
                                        "A",
                                        "Application has left active preparation; task cannot authorize or reopen it.");
                            }
                            if (task.getExternalControlId() == null
                                    && task.getBatchId() != null
                                    && task.getSupervisedBrowserSession() == null
                                    && Set.of(
                                                    Category.PROVIDER_MANUAL_ACTION,
                                                    Category.FINAL_APPLICATION_REVIEW)
                                            .contains(task.getCategory())
                                    && jdbc != null
                                    && Boolean.TRUE.equals(
                                            jdbc.queryForObject(
                                                    """
                                        select exists(select 1 from application_batch_items i where i.batch_id=? and i.application_id=?
                                          and i.state='WAITING_FOR_HUMAN' and i.result_code in ('APPLICATION_SAFETY_BLOCKED','RESUME_SELECTION_REQUIRED','PREPARATION_REQUIREMENTS_PENDING')
                                          and exists(select 1 from application_preparation_sessions s join form_observation_snapshots f on f.preparation_session_id=s.id where s.application_id=i.application_id and s.state='WAITING_FOR_USER' and s.id=(select max(id) from application_preparation_sessions where application_id=i.application_id)))
                                        and not exists(select 1 from application_execution_operations where application_id=?)
                                        and not exists(select 1 from provider_upload_operations where application_id=?)
                                        and not exists(select 1 from preparation_execution_authorizations where application_id=? and (begun_at is not null or legacy_execution_evidence))
                                        and not exists(select 1 from supervised_browser_sessions where application_id=? and ended_at is null)
                                        and not exists(select 1 from material_upload_authorizations where application_id=? and consumed_at is not null)
                                        and not exists(select 1 from submission_authorizations where application_id=? and consumed_at is not null)
                                        and not exists(select 1 from text_restoration_authorizations where application_id=? and consumed_at is not null)
                                        """,
                                                    Boolean.class,
                                                    task.getBatchId(),
                                                    app,
                                                    app,
                                                    app,
                                                    app,
                                                    app,
                                                    app,
                                                    app,
                                                    app))
                                    && preparationPlans != null
                                    && preparationPlans.get(app).summary().blockedRequired() > 0) {
                                return new LegacyTaskClassification(
                                        task.getId(),
                                        app,
                                        "A",
                                        "Generic pre-execution preparation fallback is superseded by current question and material requirements; history is retained.");
                            }
                            if (PREPARATION_APPROVAL_CONTROL.equals(task.getExternalControlId())
                                    && task.getBatchId() != null
                                    && batches.findById(task.getBatchId())
                                            .map(
                                                    b ->
                                                            Set.of(
                                                                            AutomationBatch.Status
                                                                                    .CANCELLED,
                                                                            AutomationBatch.Status
                                                                                    .COMPLETED)
                                                                    .contains(b.getStatus()))
                                            .orElse(false)) {
                                return new LegacyTaskClassification(
                                        task.getId(),
                                        app,
                                        "A",
                                        "Terminal batch's preparation-consent request cannot continue or authorize a new execution.");
                            }
                            if (task.getCategory() == Category.FINAL_APPLICATION_REVIEW
                                    && task.getPreparationSessionId() == null) {
                                return new LegacyTaskClassification(
                                        task.getId(),
                                        app,
                                        "D",
                                        "Legacy review lacks a preparation-session checkpoint. Review saved evidence; do not assume external failure.");
                            }
                            return new LegacyTaskClassification(
                                    task.getId(),
                                    app,
                                    "B",
                                    COVER_LETTER_WRITING_CONTROL.equals(task.getExternalControlId())
                                            ? "Writing or eligibility requires current policy and evidence review; old authority is not delegated writing consent."
                                            : "Applicant decision or employer interaction remains unresolved.");
                        })
                .toList();
    }

    public int supersedeObsoleteTasks(Long app) {
        applications.lockForMaterialSelectionById(app);
        var obsolete =
                classifyLegacy(app).stream()
                        .filter(c -> c.category().equals("A"))
                        .map(LegacyTaskClassification::taskId)
                        .collect(java.util.stream.Collectors.toSet());
        int count = 0;
        for (var task :
                tasks.findByApplicationIdAndStateNotOrderByCreatedAtAsc(
                        app, HumanReviewTask.State.RESOLVED)) {
            if (obsolete.contains(task.getId())) {
                task.resolve();
                recordTaskEvent(task, "LEGACY_TASK_NO_LONGER_ACTIONABLE", "TASK_SUPERSEDED");
                count++;
            }
        }
        return count;
    }

    private com.chengukargbo.careeros.preparation.ApplicantFactResolutionService applicantFacts;

    @org.springframework.beans.factory.annotation.Autowired
    void applicantFacts(
            com.chengukargbo.careeros.preparation.ApplicantFactResolutionService value) {
        applicantFacts = value;
    }

    @org.springframework.beans.factory.annotation.Value(
            "${careeros.cover-letter.recommend-optional:true}")
    private boolean recommendOptionalCoverLetters = true;

    @org.springframework.beans.factory.annotation.Autowired
    private com.chengukargbo.careeros.narratives.ApplicationWritingPolicyService writingPolicies;

    @org.springframework.beans.factory.annotation.Autowired
    private com.chengukargbo.careeros.applications.lock.ApplicationLockGuard materialLocks;

    public record CoverLetterStep(String availability, boolean recommended, boolean skipped) {}

    @Transactional(readOnly = true)
    public CoverLetterStep coverLetterStep(
            Long app, com.chengukargbo.careeros.preparation.AtsPreparationPlanDtos.Response plan) {
        if (plan == null) {
            return new CoverLetterStep("UNKNOWN", false, false);
        }
        var fields =
                plan.items().stream()
                        .filter(item -> "UPLOAD_COVER_LETTER".equals(item.inputType()))
                        .toList();
        if (fields.isEmpty()) {
            return new CoverLetterStep("ABSENT", false, false);
        }
        if (fields.stream().anyMatch(item -> item.required())) {
            return new CoverLetterStep("REQUIRED", false, false);
        }
        boolean skipped =
                jdbc != null
                        && Boolean.TRUE.equals(
                                jdbc.queryForObject(
                                        """
            select exists(select 1 from human_intervention_events e
            join application_human_review_tasks t on t.id=e.human_review_task_id
            where t.application_id=? and e.event_type='OPTIONAL_COVER_LETTER_SKIPPED')
            """,
                                        Boolean.class,
                                        app));
        return new CoverLetterStep("OPTIONAL", recommendOptionalCoverLetters, skipped);
    }

    public Long chooseCoverLetter(Long app, boolean skip) {
        var application = applications.lockForMaterialSelectionById(app).orElseThrow();
        if (!Set.of("SAVED", "PREPARING").contains(application.getStatus().name())) {
            throw new BusinessValidationException(
                    "This application is no longer open for material changes.");
        }
        var plan = preparationPlans.get(app);
        var step = coverLetterStep(app, plan);
        if (!"OPTIONAL".equals(step.availability())) {
            throw new BusinessValidationException(
                    "The current form does not accept an optional cover letter.");
        }
        if (skip && step.skipped()) {
            return null;
        }
        if (skip
                && plan.items().stream()
                        .anyMatch(
                                item ->
                                        "UPLOAD_COVER_LETTER".equals(item.inputType())
                                                && item.artifactId() != null)) {
            throw new BusinessValidationException(
                    "A cover letter is already selected for this application.");
        }
        materialLocks.requireMaterialChange(app);
        var run = workflow.get(app);
        var activeTask =
                active(app).stream()
                        .filter(t -> OPTIONAL_COVER_LETTER_CONTROL.equals(t.getExternalControlId()))
                        .findFirst();
        var task =
                activeTask.orElseGet(
                        () -> {
                            boolean humanOnly =
                                    writingPolicies.resolve(app, null).policy()
                                                    == com.chengukargbo.careeros.narratives
                                                            .ApplicationWritingSemantics
                                                            .EmployerWritingPolicy
                                                            .USER_AUTHORED_REQUIRED
                                            || localPlans != null
                                                    && localPlans
                                                            .findFirstByApplicationIdOrderByIdDesc(
                                                                    app)
                                                            .map(
                                                                    savedPlan ->
                                                                            savedPlan
                                                                                    .getJson()
                                                                                    .contains(
                                                                                            "NEEDS_USER_AUTHORED_MATERIAL"))
                                                            .orElse(false);
                            return tasks.save(
                                    new HumanReviewTask(
                                            app,
                                            null,
                                            Category.VERIFY_REQUIRED_MATERIAL,
                                            humanOnly
                                                    ? "Write this cover letter without AI assistance."
                                                    : "Cover letter",
                                            OPTIONAL_COVER_LETTER_CONTROL,
                                            run.advanced() == null
                                                    ? null
                                                    : run.advanced().sessionId()));
                        });
        if (!skip) {
            return task.getId();
        }
        task.resolve();
        recordTaskEvent(
                task, "APPLICANT_SKIPPED_OPTIONAL_COVER_LETTER", "OPTIONAL_COVER_LETTER_SKIPPED");
        return null;
    }

    public TaskView reconcileQueue(Long applicationId) {
        return reconcileQueue(applicationId, null);
    }

    public TaskView reconcileQueue(Long applicationId, Long owningBatchId) {
        // Serialize task discovery/creation across simultaneously opened controllers.
        supersedeObsoleteTasks(applicationId);
        if (!Set.of("SAVED", "PREPARING")
                .contains(applications.findById(applicationId).orElseThrow().getStatus().name())) {
            return null;
        }
        if (applicantFacts != null) {
            applicantFacts.reconcile(applicationId);
        }
        List<HumanReviewTask> current =
                new ArrayList<>(
                        active(applicationId).stream()
                                .filter(t -> !internalPreparationTask(t))
                                .toList());
        // A cancelled owner's consent request cannot authorize or resume a new run.
        for (var task : current) {
            if (PREPARATION_APPROVAL_CONTROL.equals(task.getExternalControlId())
                    && task.getBatchId() != null
                    && batches.findById(task.getBatchId())
                            .map(b -> b.getStatus() == AutomationBatch.Status.CANCELLED)
                            .orElse(false)) {
                task.resolve();
                recordTaskEvent(task, "LEGACY_PREPARATION_APPROVAL_SUPERSEDED", "TASK_SUPERSEDED");
            }
        }
        current.removeIf(task -> task.getState() == HumanReviewTask.State.RESOLVED);
        var run = workflow.get(applicationId);
        if (applicantFacts != null && run.advanced() != null) {
            var resolved =
                    applicantFacts.get(applicationId).stream()
                            .filter(
                                    f ->
                                            !f.requiresHumanConfirmation()
                                                    || applicantFacts.knownAnswerAwaitingControl(
                                                            applicationId, f.externalId()))
                            .collect(
                                    java.util.stream.Collectors.toMap(
                                            com.chengukargbo.careeros.preparation
                                                            .ApplicantFactResolutionService
                                                            .Resolution
                                                    ::externalId,
                                            f -> f));
            var currentPlan = preparationPlans == null ? null : preparationPlans.get(applicationId);
            for (var task : current) {
                if (task.getCategory() == Category.REVIEW_GENERATED_WRITTEN_RESPONSE
                        && Objects.equals(
                                task.getPreparationSessionId(), run.advanced().sessionId())
                        && resolved.containsKey(task.getExternalControlId())
                        && currentPlan != null
                        && Objects.equals(currentPlan.snapshotId(), run.advanced().snapshotId())
                        && currentPlan.items().stream()
                                .anyMatch(
                                        i ->
                                                Objects.equals(
                                                                i.externalId(),
                                                                task.getExternalControlId())
                                                        && (i.status()
                                                                                == com.chengukargbo
                                                                                        .careeros
                                                                                        .preparation
                                                                                        .AtsPreparationPlanDtos
                                                                                        .ItemStatus
                                                                                        .READY
                                                                        && Set.of(
                                                                                        "VERIFIED_APPLICANT_PROFILE",
                                                                                        "DERIVED_VERIFIED_VALUE",
                                                                                        "VERIFIED_RESUME",
                                                                                        "VERIFIED_APPLICANT_KNOWLEDGE",
                                                                                        "APPROVED_ANSWER")
                                                                                .contains(
                                                                                        i
                                                                                                .authoritySource())
                                                                || applicantFacts
                                                                        .knownAnswerAwaitingControl(
                                                                                applicationId,
                                                                                i.externalId())))) {
                    task.resolve();
                    {
                        var fact = resolved.get(task.getExternalControlId());
                        var metadata = new java.util.LinkedHashMap<String, Object>();
                        metadata.put(
                                "browserControlStillRequiresAssistance",
                                applicantFacts.knownAnswerAwaitingControl(
                                        applicationId, task.getExternalControlId()));
                        metadata.put("source", fact.authoritySource());
                        metadata.put("canonicalKey", fact.canonicalKey());
                        metadata.put("mappingEvidence", fact.mappingEvidence());
                        metadata.put("components", fact.components());
                        metadata.put("snapshotFingerprint", currentPlan.snapshotFingerprint());
                        metadata.put("profileVersion", applicantFacts.profileVersion());
                        recordTaskEvent(
                                task,
                                "CURRENT_VERIFIED_APPLICANT_FACT",
                                "SYSTEM_FACT_RESOLVED",
                                new tools.jackson.databind.ObjectMapper()
                                        .writeValueAsString(metadata));
                    }
                }
            }
            current.removeIf(t -> t.getState() == HumanReviewTask.State.RESOLVED);
        }
        var previous =
                tasks.findFirstByApplicationIdOrderByCreatedAtDescIdDesc(applicationId)
                        .orElse(null);
        Long
                batchId =
                        owningBatchId != null
                                ? owningBatchId
                                : previous == null ? null : previous.getBatchId(),
                sessionId = run.advanced() == null ? null : run.advanced().sessionId();
        Set<String> existing = new HashSet<>();
        current.stream()
                .map(HumanReviewTask::getExternalControlId)
                .filter(Objects::nonNull)
                .forEach(existing::add);
        if (run.humanRequests().isEmpty()) {
            current.stream()
                    .filter(
                            task ->
                                    task.getExternalControlId() == null
                                            && task.getCategory()
                                                    == Category.REVIEW_GENERATED_WRITTEN_RESPONSE)
                    .forEach(HumanReviewTask::resolve);
            current.removeIf(task -> task.getState() == HumanReviewTask.State.RESOLVED);
        }
        if (run.waitingMaterialCount() > 0
                && preparationPlans != null
                && preparationPlans.get(applicationId).items().stream()
                        .anyMatch(
                                item ->
                                        item.required()
                                                && "UPLOAD_COVER_LETTER".equals(item.inputType())
                                                && item.status()
                                                        != com.chengukargbo.careeros.preparation
                                                                .AtsPreparationPlanDtos.ItemStatus
                                                                .READY)
                && (localPlans == null
                        || localPlans
                                .findFirstByApplicationIdOrderByIdDesc(applicationId)
                                .map(
                                        plan ->
                                                !plan.getJson()
                                                        .contains("NEEDS_USER_AUTHORED_MATERIAL"))
                                .orElse(true))
                && existing.add(COVER_LETTER_WRITING_CONTROL)) {
            current.add(
                    tasks.save(
                            new HumanReviewTask(
                                    applicationId,
                                    batchId,
                                    Category.VERIFY_REQUIRED_MATERIAL,
                                    "Cover letter — generate a CareerOS suggestion, review or edit it, then explicitly approve generation and selection of an application document. No provider upload is authorized.",
                                    COVER_LETTER_WRITING_CONTROL,
                                    sessionId)));
        }
        if (run.state() == WorkflowState.WAITING_FOR_USER_INPUT) {
            for (var request : run.humanRequests()) {
                if (existing.add(request.requirementId())) {
                    current.add(
                            tasks.save(
                                    new HumanReviewTask(
                                            applicationId,
                                            batchId,
                                            Category.REVIEW_GENERATED_WRITTEN_RESPONSE,
                                            request.question(),
                                            request.requirementId(),
                                            sessionId)));
                }
            }
        }
        if (run.state() == WorkflowState.WAITING_FOR_USER_INPUT && !run.humanRequests().isEmpty()) {
            current.stream()
                    .filter(
                            task ->
                                    task.getExternalControlId() == null
                                            && task.getCategory()
                                                    == Category.REVIEW_GENERATED_WRITTEN_RESPONSE)
                    .forEach(HumanReviewTask::resolve);
            current.removeIf(task -> task.getState() == HumanReviewTask.State.RESOLVED);
        }
        boolean coverNeeded =
                run.advanced() != null
                        && run.advanced().preparationApprovalId() == null
                        && localPlans != null
                        && localPlans
                                .findFirstByApplicationIdOrderByIdDesc(applicationId)
                                .map(p -> p.getJson().contains("NEEDS_USER_AUTHORED_MATERIAL"))
                                .orElse(false);
        if (coverNeeded && existing.add("HUMAN_COVER_LETTER_PDF")) {
            current.add(
                    tasks.save(
                            new HumanReviewTask(
                                    applicationId,
                                    batchId,
                                    Category.PROVIDER_MANUAL_ACTION,
                                    "Provide the employer-required human-authored cover letter as a searchable PDF (maximum 5,242,880 bytes)",
                                    "HUMAN_COVER_LETTER_PDF",
                                    sessionId)));
        }
        if (run.waitingMaterialCount() > 0
                && preparationPlans != null
                && preparationPlans.get(applicationId).items().stream()
                        .anyMatch(
                                item ->
                                        item.required()
                                                && "UPLOAD_RESUME".equals(item.inputType())
                                                && item.status()
                                                        != com.chengukargbo.careeros.preparation
                                                                .AtsPreparationPlanDtos.ItemStatus
                                                                .READY)
                && existing.add(RESUME_SELECTION_CONTROL)) {
            current.add(
                    tasks.save(
                            new HumanReviewTask(
                                    applicationId,
                                    batchId,
                                    Category.VERIFY_REQUIRED_MATERIAL,
                                    "Choose and confirm a résumé from your CareerOS library. No employer upload is authorized.",
                                    RESUME_SELECTION_CONTROL,
                                    sessionId)));
        }
        if (run.waitingMaterialCount() > 0
                && preparationPlans != null
                && preparationPlans.get(applicationId).summary() != null
                && preparationPlans.get(applicationId).summary().automationReady()
                && existing.add(UPLOAD_AUTHORITY_CONTROL)) {
            current.add(
                    tasks.save(
                            new HumanReviewTask(
                                    applicationId,
                                    batchId,
                                    Category.VERIFY_REQUIRED_MATERIAL,
                                    "Documents are ready. Provider upload requires separate explicit authorization; no upload or submission has occurred.",
                                    UPLOAD_AUTHORITY_CONTROL,
                                    sessionId)));
        }
        if (!current.isEmpty()) {
            return view(ordered(current).getFirst());
        }
        if (run.state() != WorkflowState.READY_FOR_REVIEW) {
            return null;
        }
        return view(
                tasks.save(
                        new HumanReviewTask(
                                applicationId,
                                batchId,
                                Category.FINAL_APPLICATION_REVIEW,
                                "Final review — confirm the prepared application is ready for a separately authorized submission",
                                null,
                                sessionId)));
    }

    @Transactional(readOnly = true)
    public boolean currentFactResolution(Long app, Long task, String fingerprint) {
        return jdbc != null
                && Boolean.TRUE.equals(
                        jdbc.queryForObject(
                                "select exists(select 1 from human_intervention_events e join application_human_review_tasks t on t.id=e.human_review_task_id where t.application_id=? and t.id=? and t.state='RESOLVED' and e.event_type='SYSTEM_FACT_RESOLVED' and e.safe_metadata_json->>'snapshotFingerprint'=?)",
                                Boolean.class,
                                app,
                                task,
                                fingerprint));
    }

    public void resolveLocal(Long applicationId, Long taskId) {
        var task = owned(applicationId, taskId);
        task.resolve();
        recordActivityCompletion(task, "LOCAL_ASSISTANCE_ACCEPTED");
    }

    public void resolveDelegatedWriting(Long applicationId, Long taskId) {
        var task = owned(applicationId, taskId);
        if (!COVER_LETTER_WRITING_CONTROL.equals(task.getExternalControlId())) {
            throw new BusinessValidationException(
                    "Delegated writing completion requires its writing task");
        }
        task.resolve();
        recordActivityCompletion(task, "SYSTEM_DELEGATED_WRITING_ACCEPTED");
    }

    public void beginUploadAuthority(Long app, List<Long> ids) {
        ids.stream()
                .map(id -> owned(app, id))
                .filter(t -> UPLOAD_AUTHORITY_CONTROL.equals(t.getExternalControlId()))
                .forEach(HumanReviewTask::start);
    }

    public void completeUploadAuthority(Long app, List<Long> ids) {
        ids.stream()
                .map(id -> owned(app, id))
                .filter(t -> UPLOAD_AUTHORITY_CONTROL.equals(t.getExternalControlId()))
                .forEach(HumanReviewTask::resolve);
    }

    public void resolveForManualSubmission(Long applicationId) {
        active(applicationId).forEach(HumanReviewTask::resolve);
    }

    public void resolveForTrackerRemoval(Long applicationId) {
        active(applicationId).forEach(HumanReviewTask::resolve);
    }

    public Transition handBack(
            Long applicationId,
            Long taskId,
            boolean conditionSatisfied,
            boolean finalReviewAcknowledged) {
        HumanReviewTask task = owned(applicationId, taskId);
        if (task.getExternalControlId() != null
                && (task.getExternalControlId().startsWith("CAREEROS_READ_ONLY_INSPECTION:")
                        || SupervisedBrowserSessionService.CONTROLLER_READINESS.equals(
                                task.getExternalControlId()))) {
            throw new BusinessValidationException(
                    "Return control through the read-only inspection browser");
        }
        if (!conditionSatisfied) {
            return new Transition(
                    "STILL_UNRESOLVED",
                    null,
                    view(task),
                    workflow.get(applicationId).state().name(),
                    "Human Review remains unresolved after revalidation");
        }
        if (task.getCategory() == Category.FINAL_APPLICATION_REVIEW && !finalReviewAcknowledged) {
            throw new BusinessValidationException("Final review acknowledgement is required");
        }
        if (task.getCategory() == Category.FINAL_APPLICATION_REVIEW) {
            workflow.completeReview(applicationId);
        }
        task.resolve();
        recordActivityCompletion(task, "VERIFIED_HAND_BACK_ACCEPTED");
        TaskView completed = view(task);
        var current = workflow.get(applicationId);
        ensureFinalReview(applicationId, task, current.state());
        List<HumanReviewTask> remaining = active(applicationId);
        if (remaining.isEmpty()) {
            return new Transition(
                    "HUMAN_REVIEW_COMPLETE",
                    completed,
                    null,
                    current.state().name(),
                    "Human Review complete");
        }
        HumanReviewTask next = ordered(remaining).getFirst();
        next.start();
        return new Transition(
                "NEXT_HUMAN_TASK",
                completed,
                view(next),
                current.state().name(),
                "Continue with the next Human Review task");
    }

    private void ensureFinalReview(
            Long applicationId, HumanReviewTask completed, WorkflowState state) {
        if (state != WorkflowState.READY_FOR_REVIEW
                || completed.getCategory() == Category.FINAL_APPLICATION_REVIEW) {
            return;
        }
        if (active(applicationId).stream()
                .anyMatch(t -> t.getCategory() == Category.FINAL_APPLICATION_REVIEW)) {
            return;
        }
        tasks.save(
                new HumanReviewTask(
                        applicationId,
                        completed.getBatchId(),
                        Category.FINAL_APPLICATION_REVIEW,
                        "Final review — confirm the prepared application is ready for a separately authorized submission",
                        null,
                        completed.getPreparationSessionId()));
    }

    private List<HumanReviewTask> active(Long id) {
        var active =
                tasks.findByApplicationIdAndStateNotOrderByCreatedAtAsc(
                        id, HumanReviewTask.State.RESOLVED);
        if (active.isEmpty()) {
            return active;
        }
        if (recoveries == null) {
            return actionable(active);
        }
        var history = recoveries.findByApplicationIdOrderByIdAsc(id);
        Set<Long> superseded = new HashSet<>();
        history.stream()
                .filter(o -> o.getState() == HumanInterventionRecoveryOperation.State.COMPLETED)
                .map(HumanInterventionRecoveryOperation::getSourceHumanReviewTaskId)
                .forEach(superseded::add);
        boolean changed;
        do {
            changed = false;
            for (var operation : history) {
                if (operation.getResultingHumanReviewTaskId() != null
                        && superseded.contains(operation.getResultingHumanReviewTaskId())) {
                    changed |= superseded.add(operation.getSourceHumanReviewTaskId());
                }
            }
        } while (changed);
        return actionable(
                active.stream()
                        .filter(task -> task.getId() == null || !superseded.contains(task.getId()))
                        .toList());
    }

    private List<HumanReviewTask> actionable(List<HumanReviewTask> values) {
        return values.stream()
                .filter(
                        task ->
                                jdbc == null
                                        || !requiresExecutionReturnChannel(task)
                                        || Boolean.TRUE.equals(
                                                jdbc.queryForObject(
                                                        "select return_channel_ready_at is not null from application_human_review_tasks where id=?",
                                                        Boolean.class,
                                                        task.getId())))
                .toList();
    }

    private static boolean requiresExecutionReturnChannel(HumanReviewTask task) {
        // Read-only inspection owns a separate, already-validated session command channel.
        // Its applicant-facing CAPTCHA label does not turn it into an execution intervention.
        if (task.getExternalControlId() != null
                && task.getExternalControlId().startsWith("CAREEROS_READ_ONLY_INSPECTION:")) {
            return false;
        }
        boolean browserAssistance =
                task.getCategory() == Category.PROVIDER_MANUAL_ACTION
                        && task.getSupervisedBrowserSession() != null
                        && task.getBoundaryKey() != null
                        && task.getBoundaryKey().startsWith("HUMAN_CHALLENGE:");
        return browserAssistance
                || task.getCategory() == Category.HUMAN_PROVIDER_INPUT_REQUIRED
                || task.getCategory() == Category.COMPLETE_HUMAN_CHALLENGE
                        && task.getSupervisedBrowserSession() != null;
    }

    private HumanReviewTask owned(Long app, Long id) {
        HumanReviewTask task =
                tasks.findById(id)
                        .orElseThrow(
                                () ->
                                        new BusinessValidationException(
                                                "Human review task not found"));
        if (!task.getApplicationId().equals(app)) {
            throw new BusinessValidationException(
                    "Human review task belongs to another application");
        }
        return task;
    }

    private List<HumanReviewTask> ordered(List<HumanReviewTask> values) {
        return values.stream()
                .sorted(
                        Comparator.comparingInt(
                                        (HumanReviewTask t) -> priority(t.getCompactStatus()))
                                .thenComparing(HumanReviewTask::getCreatedAt)
                                .thenComparing(
                                        HumanReviewTask::getId,
                                        Comparator.nullsLast(Long::compareTo)))
                .toList();
    }

    private static int priority(HumanReviewTask.CompactStatus s) {
        return switch (s) {
            case QUESTION -> 0;
            case CAPTCHA -> 1;
            case REVIEW -> 2;
            case MANUAL -> 3;
        };
    }

    private TaskView view(HumanReviewTask t) {
        return new TaskView(
                t.getId(),
                t.getApplicationId(),
                t.getBatchId(),
                t.getCategory(),
                t.getCompactStatus().name(),
                t.getExplanation(),
                t.getState().name(),
                t.getExternalControlId(),
                t.getPreparationSessionId(),
                RESUME_SELECTION_CONTROL.equals(t.getExternalControlId())
                                || UPLOAD_AUTHORITY_CONTROL.equals(t.getExternalControlId())
                        ? "LOCAL_MATERIAL"
                        : kind(t),
                t.getSupervisedBrowserSession() == null
                        ? null
                        : t.getSupervisedBrowserSession().getOpaqueId());
    }

    private static String kind(HumanReviewTask task) {
        if (task.getExternalControlId() != null
                && task.getExternalControlId().startsWith("CAREEROS_BROWSER_ASSISTANCE:")) {
            return "BROWSER_ASSISTANCE";
        }
        if ("CAREEROS_JOB_ELIGIBILITY".equals(task.getExternalControlId())) {
            return "JOB_EDITOR";
        }
        if (PREPARATION_APPROVAL_CONTROL.equals(task.getExternalControlId())) {
            return "PREPARATION_APPROVAL";
        }
        if (COVER_LETTER_WRITING_CONTROL.equals(task.getExternalControlId())) {
            return "LOCAL_MATERIAL";
        }
        if (task.getCategory() == Category.COMPLETE_HUMAN_CHALLENGE) {
            return "CAPTCHA";
        }
        if (task.getCategory() == Category.FINAL_APPLICATION_REVIEW) {
            return "FINAL_REVIEW";
        }
        if ("HUMAN_COVER_LETTER_PDF".equals(task.getExternalControlId())) {
            return "LOCAL_MATERIAL";
        }
        if (task.getCategory() == Category.HUMAN_PROVIDER_INPUT_REQUIRED
                || task.getCategory() == Category.PROVIDER_MANUAL_ACTION) {
            return "PROVIDER_INTERACTION";
        }
        if (task.getCompactStatus() == HumanReviewTask.CompactStatus.QUESTION) {
            return QuestionAssistanceService.classify(task.getExplanation())
                            == QuestionAssistanceService.Mode.HUMAN_ONLY_NO_AI_ASSISTANCE
                    ? "HUMAN_ONLY_NARRATIVE"
                    : "APPLICANT_QUESTION";
        }
        return "PROVIDER_INTERACTION";
    }
}

package com.chengukargbo.careeros.batch;

import com.chengukargbo.careeros.applications.Application;
import com.chengukargbo.careeros.applications.ApplicationNotFoundException;
import com.chengukargbo.careeros.applications.ApplicationRepository;
import com.chengukargbo.careeros.applications.ApplicationStatus;
import com.chengukargbo.careeros.automation.ApplicationAutomationService;
import com.chengukargbo.careeros.automation.AutomationEnums.State;
import com.chengukargbo.careeros.batch.ApplicationBatchDtos.Batch;
import com.chengukargbo.careeros.batch.ApplicationBatchDtos.Claim;
import com.chengukargbo.careeros.batch.ApplicationBatchDtos.Item;
import com.chengukargbo.careeros.batch.ApplicationBatchDtos.Preview;
import com.chengukargbo.careeros.batch.ApplicationBatchDtos.PreviewIssue;
import com.chengukargbo.careeros.batch.ApplicationBatchDtos.PreviewResume;
import com.chengukargbo.careeros.batch.ApplicationBatchDtos.ReportRequest;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.common.url.ApplicationUrlService;
import com.chengukargbo.careeros.generation.JobContextAcquisitionService;
import com.chengukargbo.careeros.handoff.HumanActionRequest.Category;
import com.chengukargbo.careeros.humanreview.AutomationBatch;
import com.chengukargbo.careeros.humanreview.AutomationBatchRepository;
import com.chengukargbo.careeros.humanreview.HumanReviewService;
import com.chengukargbo.careeros.preparation.ApplicationExecutionOperationService;
import com.chengukargbo.careeros.preparation.ApplicationPreparationWorkflowService;
import com.chengukargbo.careeros.preparation.ApplicationResumeSelectionService;
import com.chengukargbo.careeros.preparation.AtsPreparationPlanDtos;
import com.chengukargbo.careeros.preparation.AtsPreparationPlanService;
import com.chengukargbo.careeros.preparation.PreparationApprovalDtos;
import com.chengukargbo.careeros.preparation.PreparationApprovalService;
import com.chengukargbo.careeros.preparation.PreparationAuthorityService;
import com.chengukargbo.careeros.preparation.PreparationNextBoundaryService;
import com.chengukargbo.careeros.preparation.PreparationOwnedWorkService;
import com.chengukargbo.careeros.preparation.PreparationWorkflowDtos.WorkflowState;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Service
@Transactional
public class ApplicationBatchService {
    private PreparationNextBoundaryService nextBoundaries;
    private JdbcTemplate trackingJdbc;

    @Autowired
    void setTrackingJdbc(JdbcTemplate value) {
        trackingJdbc = value;
    }

    private PreparationOwnedWorkService ownedWork;

    @Autowired
    void setOwnedWork(PreparationOwnedWorkService value) {
        ownedWork = value;
    }

    @Autowired
    void setNextBoundaries(PreparationNextBoundaryService value) {
        nextBoundaries = value;
    }

    private PreparationAuthorityService eligibility;

    @Autowired
    void eligibility(PreparationAuthorityService value) {
        eligibility = value;
    }

    @Autowired private ApplicationResumeSelectionService resumeSelection;
    private static final Duration LEASE = Duration.ofMinutes(5);
    private final AutomationBatchRepository batches;
    private final ApplicationBatchItemRepository items;
    private final ApplicationBatchEventRepository events;
    private final ApplicationRepository applications;
    private final ApplicationAutomationService automation;
    private final HumanReviewService humans;
    private final ApplicationPreparationWorkflowService preparation;

    public ApplicationBatchService(
            AutomationBatchRepository batches,
            ApplicationBatchItemRepository items,
            ApplicationBatchEventRepository events,
            ApplicationRepository applications,
            ApplicationAutomationService automation,
            HumanReviewService humans,
            ApplicationPreparationWorkflowService preparation) {
        this.batches = batches;
        this.items = items;
        this.events = events;
        this.applications = applications;
        this.automation = automation;
        this.humans = humans;
        this.preparation = preparation;
    }

    // Late wiring preserves the existing lazy integration graph and direct-construction service
    // tests.
    private JobContextAcquisitionService contextAcquisition;

    @Autowired
    void contextAcquisition(JobContextAcquisitionService value) {
        contextAcquisition = value;
    }

    private AtsPreparationPlanService preparationPlans;
    private PreparationApprovalService preparationApprovals;

    @Autowired
    void preparationAuthority(
            AtsPreparationPlanService plans, PreparationApprovalService approvals) {
        preparationPlans = plans;
        preparationApprovals = approvals;
    }

    private ApplicationExecutionOperationService fullExecutions;

    @Autowired
    void fullExecutions(@Lazy ApplicationExecutionOperationService value) {
        fullExecutions = value;
    }

    public void projectManualSubmission(Long id) {
        humans.resolveForManualSubmission(id);
        for (var item : items.findByApplicationId(id)) {
            if (terminal(item)) {
                continue;
            }
            finish(
                    item,
                    ApplicationBatchItem.State.SKIPPED,
                    null,
                    "MANUALLY_SUBMITTED",
                    "Application was submitted manually by user");
            completeIfDone(
                    batch(item.getBatchId()),
                    items.findByBatchIdOrderByQueueOrder(item.getBatchId()));
        }
    }

    public void removeTrackedEntry(Long id) {
        for (var item : items.lockApplication(id)) {
            if (item.getState() == ApplicationBatchItem.State.RUNNING) {
                throw new BusinessValidationException(
                        "Wait for the active application to reach a safe boundary");
            }
            if (!terminal(item)) {
                finish(
                        item,
                        ApplicationBatchItem.State.SKIPPED,
                        null,
                        "TRACKER_ENTRY_REMOVED",
                        "Entry removed from active tracking; historical evidence retained");
            }
            var owner = batch(item.getBatchId());
            var all = items.findByBatchIdOrderByQueueOrder(item.getBatchId());
            if ((owner.getStatus() == AutomationBatch.Status.PAUSED
                            || owner.getStatus() == AutomationBatch.Status.CREATED)
                    && all.stream().allMatch(this::terminal)) {
                owner.complete();
                event(
                        owner.getId(),
                        null,
                        "BATCH_COMPLETED",
                        "All entries reached terminal checkpoints after tracker removal");
            } else {
                completeIfDone(owner, all);
            }
        }
    }

    @Transactional(readOnly = true)
    public Preview preview(List<Long> ids) {
        return preview(ids, true);
    }

    private Preview preview(List<Long> ids, boolean detailed) {
        List<Long> selected = clean(ids);
        List<PreviewIssue> issues = new ArrayList<>();
        List<PreviewResume> resumes = new ArrayList<>();
        int applied = 0, blocked = 0, human = 0;
        for (Long id : selected) {
            Application app = application(id);
            if (alreadyApplied(app)) {
                applied++;
                continue;
            }
            String stop = preparationBlock(app);
            if (stop == null
                    && detailed
                    && eligibility != null
                    && eligibility.constraint(id).blocked()) {
                stop = eligibility.constraint(id).message();
            }
            if (stop != null) {
                blocked++;
                issues.add(
                        new PreviewIssue(
                                id,
                                app.getJobOpportunity() == null
                                        ? null
                                        : app.getJobOpportunity().getPositionTitle(),
                                List.of(stop)));
                continue;
            }
            List<String> reasons = new ArrayList<>();
            if (app.getJobOpportunity() != null && missingUrl(app)) {
                reasons.add("Add a working employer application link.");
            }
            if (detailed && resumeSelection != null) {
                var resume = resumeSelection.previewResume(app);
                if (resume != null) {
                    resumes.add(
                            new PreviewResume(
                                    id,
                                    app.getJobOpportunity() == null
                                            ? null
                                            : app.getJobOpportunity().getPositionTitle(),
                                    resume.filename(),
                                    resume.proposed()));
                } else if (app.getResumeMaterial() == null) {
                    reasons.add(
                            "CareerOS could not identify a unique suitable résumé. Choose one if the employer requires it.");
                } else {
                    reasons.add("The selected résumé could not be verified.");
                }
            }
            if (humans.summary(id).pendingCount() > 0) {
                reasons.add("An applicant review step is pending.");
            }
            if (detailed
                    && fullExecutions != null
                    && trackingJdbc != null
                    && Boolean.TRUE.equals(
                            trackingJdbc.queryForObject(
                                    "select exists(select 1 from preparation_approvals where application_id=?)",
                                    Boolean.class,
                                    id))) {
                reasons.addAll(fullExecutions.review(id).blockers());
            }
            if (!reasons.isEmpty()) {
                human++;
                issues.add(
                        new PreviewIssue(
                                id,
                                app.getJobOpportunity() == null
                                        ? null
                                        : app.getJobOpportunity().getPositionTitle(),
                                List.copyOf(reasons)));
            } else if (automation.findExistingState(id) == State.NOT_APPROVED) {
                human++;
            }
        }
        return new Preview(
                selected.size(),
                selected.size() - applied - blocked,
                applied,
                blocked,
                human,
                List.copyOf(issues),
                List.copyOf(resumes));
    }

    private String preparationBlock(Application app) {
        if (app.getStatus() == ApplicationStatus.CLOSED) {
            return "This application is closed.";
        }
        if (ApplicationStatus.conflictsWithApplicationDate(
                app.getStatus(), app.getApplicationDate())) {
            return "CareerOS found conflicting submission information. Review the saved Date Applied before preparation.";
        }
        return null;
    }

    /** Release only a terminal owner's untouched pre-preparation checkpoint. No replay or new consent. */
    public int releaseObsoleteOwnership(Long app) {
        applications.lockForMaterialSelectionById(app);
        if (trackingJdbc == null) {
            return 0;
        }
        if (hasEmployerEvidence(app)) {
            return 0;
        }
        int released = 0;
        for (var item : items.lockApplication(app)) {
            var owner = batch(item.getBatchId());
            if (terminal(item)
                    || !Set.of(AutomationBatch.Status.CANCELLED, AutomationBatch.Status.COMPLETED)
                            .contains(owner.getStatus())) {
                continue;
            }
            if (!untouchedPreparation(item)) {
                continue;
            }
            finish(
                    item,
                    ApplicationBatchItem.State.SKIPPED,
                    null,
                    "OBSOLETE_OWNERSHIP_RELEASED",
                    "Cancelled or completed batch never started this application; historical preparation request retained without renewing authority");
            humans.supersedePreparationApproval(app, owner.getId());
            released++;
        }
        items.flush();
        return released;
    }

    private boolean hasEmployerEvidence(Long app) {
        return trackingJdbc == null
                || Boolean.TRUE.equals(
                        trackingJdbc.queryForObject(
                                "select exists(select 1 from application_execution_operations where application_id=?) or exists(select 1 from provider_upload_operations where application_id=?) or exists(select 1 from preparation_execution_authorizations where application_id=?) or exists(select 1 from material_upload_authorizations where application_id=?) or exists(select 1 from submission_authorizations where application_id=?) or exists(select 1 from supervised_browser_sessions where application_id=? and ended_at is null)",
                                Boolean.class,
                                app,
                                app,
                                app,
                                app,
                                app,
                                app));
    }

    private boolean untouchedPreparation(ApplicationBatchItem item) {
        return item.getState() == ApplicationBatchItem.State.WAITING_FOR_HUMAN
                && "PREPARATION_APPROVAL_REQUIRED".equals(item.getResultCode())
                && item.getStartedAt() == null
                && events.findByBatchIdOrderByOccurredAtAscIdAsc(item.getBatchId()).stream()
                        .noneMatch(
                                e ->
                                        Objects.equals(e.getBatchItemId(), item.getId())
                                                && Set.of(
                                                                "ITEM_STARTED",
                                                                "ITEM_FIELDS_AUTHORIZED",
                                                                "ITEM_FULL_EXECUTION_AUTHORIZED")
                                                        .contains(e.getEventType()));
    }

    @org.springframework.beans.factory.annotation.Autowired
    @org.springframework.context.annotation.Lazy
    private com.chengukargbo.careeros.preparation.ApplicationPreparationService observationRetries;

    public record ApplicantAction(
            String kind, String label, Long batchId, String reason, boolean freshAuthorization) {}

    @Transactional(readOnly = true)
    public ApplicantAction applicantAction(
            Long app, PreparationNextBoundaryService.Boundary boundary) {
        if ("TERMINAL".equals(boundary.owner())) {
            return new ApplicantAction(
                    "NONE", boundary.compactStatus(), null, boundary.safeReason(), false);
        }
        if ("ELIGIBILITY".equals(boundary.kind())) {
            return new ApplicantAction(
                    "NOT_ELIGIBLE", "Not Eligible", null, boundary.safeReason(), false);
        }
        if (missingUrl(application(app))) {
            return new ApplicantAction(
                    "REVIEW",
                    "Edit Application Link",
                    null,
                    "This application needs a working employer application link.",
                    false);
        }
        if (Set.of("APPLICATION_EXECUTION", "PROVIDER_UPLOAD_RECOVERY").contains(boundary.kind())
                && boundary.actionableUserWork()) {
            return new ApplicantAction(
                    "CHECK_STATUS", "Check Submission Status", null, boundary.safeReason(), false);
        }
        if (activelyOwned(app)) {
            return boundary.actionableUserWork()
                    ? new ApplicantAction(
                            "REVIEW", "Review Needs You", null, boundary.safeReason(), false)
                    : new ApplicantAction(
                            "PROGRESS",
                            "View Progress",
                            null,
                            "CareerOS is processing the existing browser or execution.",
                            false);
        }
        if ("BLOCKED".equals(boundary.kind())) {
            return new ApplicantAction(
                    "CHECK_STATUS", "Check Submission Status", null, boundary.safeReason(), false);
        }
        var ownership =
                items.findByApplicationId(app).stream()
                        .filter(i -> !terminal(i))
                        .sorted(Comparator.comparing(ApplicationBatchItem::getId).reversed())
                        .toList();
        for (var item : ownership) {
            var owner = batch(item.getBatchId());
            boolean ended =
                    Set.of(AutomationBatch.Status.CANCELLED, AutomationBatch.Status.COMPLETED)
                            .contains(owner.getStatus());
            if (ended && untouchedPreparation(item) && !hasEmployerEvidence(app)) {
                continue;
            }
            if (ended) {
                return new ApplicantAction(
                        "CHECK_STATUS",
                        "Check Submission Status",
                        owner.getId(),
                        "The previous execution needs a saved status check before another attempt.",
                        false);
            }
            if (owner.getStatus() == AutomationBatch.Status.PAUSED) {
                var remaining = remainingPreparation(app, owner.getId(), boundary);
                if (remaining != null) {
                    return remaining;
                }
            }
            if (boundary.actionableUserWork()
                    && !Set.of(
                                    "PREPARATION_AUTHORITY",
                                    "PROVIDER_AUTHORITY",
                                    "MATERIAL_UPLOAD_AUTHORITY",
                                    "SUBMISSION",
                                    "FINAL_REVIEW")
                            .contains(boundary.kind())) {
                return new ApplicantAction(
                        "REVIEW", "Review Needs You", owner.getId(), boundary.safeReason(), false);
            }
            if (owner.getStatus() == AutomationBatch.Status.CREATED) {
                return new ApplicantAction(
                        "CONTINUE",
                        "Continue Application",
                        owner.getId(),
                        "Continue the existing application without creating a duplicate batch.",
                        !submissionScope(owner.getId())
                                || "WRITING_GENERATION".equals(boundary.kind())
                                        && !writingScope(owner.getId()));
            }
            if (owner.getStatus() == AutomationBatch.Status.PAUSED
                    && (untouchedPreparation(item)
                            || !hasEmployerEvidence(app)
                                    && Set.of(
                                                    "WRITING_GENERATION",
                                                    "JOB_CONTEXT_CAPTURE",
                                                    "PREPARATION",
                                                    "FINAL_REVIEW",
                                                    "MATERIAL_UPLOAD_AUTHORITY",
                                                    "SUBMISSION")
                                            .contains(boundary.kind()))) {
                return new ApplicantAction(
                        "CONTINUE",
                        "Continue Application",
                        owner.getId(),
                        "Continue from the saved preparation checkpoint.",
                        !submissionScope(owner.getId())
                                || "WRITING_GENERATION".equals(boundary.kind())
                                        && !writingScope(owner.getId()));
            }
            if (owner.getStatus() == AutomationBatch.Status.PAUSED) {
                return new ApplicantAction(
                        "NONE",
                        "Needs attention",
                        owner.getId(),
                        "Saved evidence does not establish a safe continuation. Support must inspect the previous attempt before further employer actions.",
                        false);
            }
            return new ApplicantAction(
                    "PROGRESS",
                    "View Progress",
                    owner.getId(),
                    "This application already has an execution owner.",
                    false);
        }
        var issue = preparationIssue(app);
        if (issue != null) {
            return issue;
        }
        if (trackingJdbc != null
                && Boolean.TRUE.equals(
                        trackingJdbc.queryForObject(
                                "select exists(select 1 from application_preparation_sessions s join observation_diagnostics d on d.session_id=s.id where s.id=(select max(id) from application_preparation_sessions where application_id=?) and s.state='FAILED' and d.kind='PRIMARY' and d.evidence_json::jsonb->>'category' in ('APPLICATION_DESTINATION_INVALID','APPLICATION_DESTINATION_MISMATCH','APPLICATION_SEARCH_RESULTS'))",
                                Boolean.class,
                                app))) {
            return new ApplicantAction(
                    "EDIT_LINK",
                    "Review Application Link",
                    null,
                    "CareerOS could not identify one verified application destination. Review the direct link for this employer and position.",
                    false);
        }
        if (observationRetries != null && observationRetries.canRetryObservation(app)) {
            return new ApplicantAction(
                    "RETRY",
                    "Start a New Attempt",
                    null,
                    "CareerOS couldn't read part of the employer application. No employer-changing action was recorded for this attempt, and the saved execution evidence permits a fresh preparation."
                            + observationRetries.observationRetryWarning(app),
                    true);
        }
        if (boundary.actionableUserWork()
                && !Set.of(
                                "PREPARATION_AUTHORITY",
                                "PROVIDER_AUTHORITY",
                                "MATERIAL_UPLOAD_AUTHORITY")
                        .contains(boundary.kind())) {
            return new ApplicantAction(
                    "REVIEW", "Review Needs You", null, boundary.safeReason(), false);
        }
        if ("JOB_CONTEXT_CAPTURE".equals(boundary.kind())) {
            return new ApplicantAction(
                    "CONTINUE", "Continue Application", null, boundary.safeReason(), false);
        }
        if (trackingJdbc != null
                && Boolean.TRUE.equals(
                        trackingJdbc.queryForObject(
                                "select coalesce((select state='FAILED' from application_preparation_sessions where application_id=? order by id desc limit 1),false)",
                                Boolean.class,
                                app))) {
            return new ApplicantAction(
                    "NONE",
                    "Needs attention",
                    null,
                    observationRetries == null
                            ? "Saved retry evidence is unavailable. Support must check this attempt before employer actions are repeated."
                            : observationRetries.observationRetryBlocker(app),
                    false);
        }
        return new ApplicantAction(
                "START",
                "Start This Application",
                null,
                "Start with fresh scoped application authorization.",
                true);
    }

    /** Uses the execution plan, not batch history, to expose actionable preparation work. */
    private ApplicantAction remainingPreparation(
            Long app, Long batchId, PreparationNextBoundaryService.Boundary boundary) {
        if (preparationPlans == null || trackingJdbc == null) {
            return null;
        }
        if (boundary != null
                && "WRITING_GENERATION".equals(boundary.kind())
                && "CAREEROS".equals(boundary.owner())) {
            return null;
        }
        if (!Boolean.TRUE.equals(
                trackingJdbc.queryForObject(
                        "select exists(select 1 from application_preparation_sessions s join form_observation_snapshots f on f.preparation_session_id=s.id where s.application_id=? and s.state in ('WAITING_FOR_USER','READY_FOR_REVIEW') and s.id=(select max(id) from application_preparation_sessions where application_id=s.application_id))",
                        Boolean.class,
                        app))) {
            return null;
        }
        var plan = preparationPlans.get(app);
        if (plan.summary().automationReady() && plan.summary().blockedRequired() == 0) {
            return null;
        }
        var pending =
                plan.items().stream()
                        .filter(
                                i ->
                                        i.required()
                                                && i.status()
                                                        != AtsPreparationPlanDtos.ItemStatus.READY)
                        .toList();
        long documents =
                pending.stream()
                        .filter(i -> i.kind() == AtsPreparationPlanDtos.ItemKind.UPLOAD)
                        .count();
        long controls =
                pending.stream()
                        .filter(
                                i ->
                                        i.kind() == AtsPreparationPlanDtos.ItemKind.QUESTION
                                                && i.status()
                                                        == AtsPreparationPlanDtos.ItemStatus
                                                                .UNSUPPORTED)
                        .count();
        long answers = pending.size() - documents - controls;
        return new ApplicantAction(
                "REVIEW_PREPARATION",
                "Review remaining requirements",
                batchId,
                "The employer form was read successfully. Finish application preparation: "
                        + controls
                        + " questions need browser assistance; "
                        + answers
                        + " required answers need review; "
                        + documents
                        + " documents need selection or approval.",
                false);
    }

    /** Re-evaluate local facts, never error-text equality or a stale terminal-state label. */
    private ApplicantAction preparationIssue(Long app) {
        if (trackingJdbc == null) {
            return null;
        }
        if (alreadyApplied(application(app))) {
            return null;
        }
        boolean missingResume = resumeSelection != null && resumeSelection.selectionNeeded(app);
        if (missingResume) {
            return new ApplicantAction(
                    "EDIT_MATERIALS",
                    "Resolve Résumé Selection",
                    null,
                    "Choose or confirm an approved résumé for this application before continuing.",
                    false);
        }
        var prior =
                items.findByApplicationId(app).stream()
                        .max(Comparator.comparing(ApplicationBatchItem::getId))
                        .orElse(null);
        if (prior == null
                || prior.getState() != ApplicationBatchItem.State.BLOCKED
                || !Set.of(
                                "PROVIDER_SUBMISSION_UNSUPPORTED",
                                "PROVIDER_IDENTITY_UNKNOWN",
                                "MATERIAL_SCOPE_EMPTY",
                                "PREPARATION_RECONCILIATION_REQUIRED")
                        .contains(Objects.toString(prior.getResultCode(), ""))
                || fullExecutions == null) {
            return null;
        }
        var review = fullExecutions.review(app);
        if ("MATERIAL_SCOPE_EMPTY".equals(prior.getResultCode())
                && review.documents().isEmpty()
                && preparationPlans.get(app).items().stream()
                        .noneMatch(
                                i ->
                                        i.kind() == AtsPreparationPlanDtos.ItemKind.UPLOAD
                                                && i.artifactId() != null)) {
            return new ApplicantAction(
                    "NONE",
                    "Review application materials",
                    prior.getBatchId(),
                    "The current plan has no selected upload documents. Automatic execution requires a verified document scope. Select materials in Application Details, or apply on the employer site and use Mark as Applied.",
                    false);
        }
        if ("PREPARATION_RECONCILIATION_REQUIRED".equals(prior.getResultCode())
                && !review.canAuthorize()) {
            var boundary = nextBoundaries.currentWork(app);
            if (boundary.actionableUserWork()) {
                return new ApplicantAction(
                        "REVIEW",
                        "Review Needs You",
                        prior.getBatchId(),
                        boundary.safeReason(),
                        false);
            }
            if (Set.of("WRITING_GENERATION", "JOB_CONTEXT_CAPTURE").contains(boundary.kind())) {
                return null;
            }
            var approval = preparationApprovals.status(app);
            if (approval.status() == PreparationApprovalDtos.Status.STALE
                    && !hasEmployerEvidence(app)
                    && preparationPlans.get(app).summary().automationReady()) {
                return null;
            }
            return new ApplicantAction(
                    "NONE",
                    "Review saved preparation",
                    prior.getBatchId(),
                    "Automatic execution cannot safely use the current approved preparation. "
                            + String.join(" ", review.blockers())
                            + " Review the saved answers and materials, or complete the employer application and use Mark as Applied.",
                    false);
        }
        if ("UNKNOWN".equals(review.providerCapability())) {
            return new ApplicantAction(
                    "NONE",
                    "Employer form verification needed",
                    prior.getBatchId(),
                    "CareerOS could not establish the current employer form identity or submission capability. No incorrect link was established. Review the saved inspection before another employer action.",
                    false);
        }
        if ("UNSUPPORTED".equals(review.providerCapability())) {
            return new ApplicantAction(
                    "NONE",
                    "Automatic submission unavailable",
                    prior.getBatchId(),
                    "Automatic submission is unavailable for this verified provider. Apply on the employer site and use Mark as Applied to record your result.",
                    false);
        }
        return null;
    }

    public Batch create(List<Long> ids) {
        return create(ids, false);
    }

    /** One existing batch transaction owns the safe retry checkpoint and its explicit scope. */
    public Batch create(
            List<Long> ids,
            boolean preparationAuthorized,
            boolean submissionAuthorized,
            boolean writingAuthorized,
            boolean retryPreparation) {
        if (retryPreparation
                && (!submissionAuthorized
                        || !preparationAuthorized
                        || ids == null
                        || ids.size() != 1)) {
            throw new BusinessValidationException(
                    "A preparation retry requires explicit single-application execution scope");
        }
        if (retryPreparation) {
            applications.lockForMaterialSelectionById(ids.getFirst());
            observationRetries.retryObservation(ids.getFirst());
        }
        return create(ids, preparationAuthorized, submissionAuthorized, writingAuthorized);
    }

    public Batch create(
            List<Long> ids,
            boolean preparationAuthorized,
            boolean submissionAuthorized,
            boolean writingAuthorized) {
        if (writingAuthorized && !submissionAuthorized) {
            throw new BusinessValidationException(
                    "Writing delegation requires full application authorization");
        }
        var created = create(ids, preparationAuthorized, submissionAuthorized);
        if (writingAuthorized) {
            recordWritingScope(created.id());
        }
        return created;
    }

    public void acceptSubmissionScope(Long id, boolean writingAuthorized) {
        acceptSubmissionScope(id);
        if (writingAuthorized) {
            recordWritingScope(id);
        }
    }

    private void recordWritingScope(Long id) {
        if (!writingScope(id)) {
            event(
                    id,
                    null,
                    "BATCH_WRITING_DELEGATED",
                    "Applicant delegated permitted evidence-supported writing generation, validation, system approval, document generation and selection for this batch under its current 24-hour full-execution scope. Personal review requirements and employer restrictions remain binding.");
        }
    }

    private boolean writingScope(Long id) {
        return submissionScope(id)
                && events.findByBatchIdOrderByOccurredAtAscIdAsc(id).stream()
                        .anyMatch(
                                e ->
                                        "BATCH_WRITING_DELEGATED".equals(e.getEventType())
                                                && e.getOccurredAt()
                                                        .plusHours(24)
                                                        .isAfter(OffsetDateTime.now()));
    }

    public Batch create(
            List<Long> ids, boolean preparationAuthorized, boolean submissionAuthorized) {
        List<Long> clean = clean(ids);
        if (trackingJdbc != null) {
            for (Long id : clean.stream().sorted().toList()) {
                applications.lockForMaterialSelectionById(id);
                releaseObsoleteOwnership(id);
                if (items.findByApplicationId(id).stream().anyMatch(i -> !terminal(i))) {
                    throw new BusinessValidationException(
                            "Application already belongs to an unfinished batch; continue its existing work");
                }
                if (clean.size() == 1) {
                    if ((preparationAuthorized || submissionAuthorized)
                            && resumeSelection != null) {
                        resumeSelection.selectAutomatically(id);
                    }
                    var issue = preparationIssue(id);
                    if (issue != null) {
                        throw new BusinessValidationException(issue.reason());
                    }
                }
                if (Boolean.TRUE.equals(
                        trackingJdbc.queryForObject(
                                "select exists(select 1 from tracked_entry_removals r join applications a on a.job_opportunity_id=r.job_opportunity_id where a.id=?)",
                                Boolean.class,
                                id))) {
                    throw new BusinessValidationException(
                            "Removed entries cannot start a new batch");
                }
            }
        }
        AutomationBatch b = batches.saveAndFlush(new AutomationBatch());
        for (int n = 0; n < clean.size(); n++) {
            items.save(new ApplicationBatchItem(b.getId(), clean.get(n), n + 1));
        }
        event(b.getId(), null, "BATCH_CREATED", clean.size() + " applications selected");
        if (preparationAuthorized || submissionAuthorized) {
            event(
                    b.getId(),
                    null,
                    "BATCH_PREPARATION_AUTHORIZED",
                    "Applicant authorized initialization, employer inspection and supported preparation using existing approved answers; upload and submission retain separate operation-specific authority");
        }
        if (submissionAuthorized) {
            recordSubmissionScope(b.getId());
        }
        return view(b);
    }

    public Batch create(List<Long> ids, boolean preparationAuthorized) {
        return create(ids, preparationAuthorized, false);
    }

    public void acceptSubmissionScope(Long id) {
        acceptPreparationScope(id);
        recordSubmissionScope(id);
    }

    private void recordSubmissionScope(Long id) {
        if (!submissionScope(id)) {
            event(
                    id,
                    null,
                    "BATCH_SUBMISSION_AUTHORIZED",
                    "Applicant authorized selected eligible applications through verified submission using approved information, documents and existing writing policies. Valid for 24 hours; changed or uncertain operations require review.");
        }
    }

    @Transactional(readOnly = true)
    public boolean hasCurrentContinuationScope(Long id) {
        return events.findByBatchIdOrderByOccurredAtAscIdAsc(id).stream()
                .anyMatch(
                        e ->
                                Set.of(
                                                        "BATCH_PREPARATION_AUTHORIZED",
                                                        "BATCH_SUBMISSION_AUTHORIZED")
                                                .contains(e.getEventType())
                                        && e.getOccurredAt()
                                                .plusHours(24)
                                                .isAfter(OffsetDateTime.now()));
    }

    private boolean submissionScope(Long id) {
        return events.findByBatchIdOrderByOccurredAtAscIdAsc(id).stream()
                .anyMatch(
                        e ->
                                "BATCH_SUBMISSION_AUTHORIZED".equals(e.getEventType())
                                        && e.getOccurredAt()
                                                .plusHours(24)
                                                .isAfter(OffsetDateTime.now()));
    }

    public void acceptPreparationScope(Long id) {
        var owner = batch(id);
        if (owner.getStatus() != AutomationBatch.Status.CREATED
                && owner.getStatus() != AutomationBatch.Status.PAUSED) {
            throw new BusinessValidationException(
                    "Preparation consent can be granted only before starting or resuming a batch");
        }
        var journal = events.findByBatchIdOrderByOccurredAtAscIdAsc(id);
        if (journal.stream()
                .noneMatch(e -> "BATCH_PREPARATION_AUTHORIZED".equals(e.getEventType()))) {
            event(
                    id,
                    null,
                    "BATCH_PREPARATION_AUTHORIZED",
                    "Applicant authorized this batch's inspection and supported approved-answer preparation; uploads and submission retain separate authority");
        }
        for (var item : items.lockBatch(id)) {
            if (item.getState() == ApplicationBatchItem.State.WAITING_FOR_HUMAN
                    && ("PREPARATION_APPROVAL_REQUIRED".equals(item.getResultCode())
                                    && journal.stream()
                                            .noneMatch(
                                                    e ->
                                                            Objects.equals(
                                                                            e.getBatchItemId(),
                                                                            item.getId())
                                                                    && "ITEM_PREPARATION_AUTHORIZED"
                                                                            .equals(
                                                                                    e
                                                                                            .getEventType()))
                            || "BATCH_AUTHORIZATION_EXPIRED".equals(item.getResultCode())
                                    && journal.stream()
                                            .noneMatch(
                                                    e ->
                                                            Objects.equals(
                                                                            e.getBatchItemId(),
                                                                            item.getId())
                                                                    && "ITEM_FULL_EXECUTION_AUTHORIZED"
                                                                            .equals(
                                                                                    e
                                                                                            .getEventType())))) {
                humans.resolvePreparationApproval(item.getApplicationId(), id);
                item.requeue("Applicant granted preparation consent for this existing batch");
                items.save(item);
                event(
                        id,
                        item.getId(),
                        "ITEM_REQUEUED",
                        "Redundant legacy preparation approval replaced by current explicit batch preparation consent; no employer action was replayed");
            }
        }
    }

    public List<Long> recoverLocalContext(Long app) {
        applications.lockForMaterialSelectionById(app);
        // Validate current observation ownership, non-submitted lifecycle and absence of employer
        // operations again.
        if (contextAcquisition == null || contextAcquisition.browserContext(app).missing()) {
            throw new BusinessValidationException(
                    "Verified job details are required before preparation can resume");
        }
        var latest =
                items.lockApplication(app).stream()
                        .max(Comparator.comparing(ApplicationBatchItem::getId));
        if (latest.isEmpty()) {
            return List.of();
        }
        var item = latest.get();
        if (item.getState() != ApplicationBatchItem.State.FAILED
                || !"Current job context is required".equals(item.getSafeReason())) {
            return List.of();
        }
        var owner = batch(item.getBatchId());
        if (owner.getStatus() != AutomationBatch.Status.COMPLETED
                && owner.getStatus() != AutomationBatch.Status.PAUSED) {
            return List.of();
        }
        item.requeue("Verified job details saved; continuing from the existing form observation");
        items.saveAndFlush(item);
        owner.reopenLocalPreparation();
        batches.saveAndFlush(owner);
        event(
                owner.getId(),
                item.getId(),
                "LOCAL_CONTEXT_RECOVERED",
                "Missing local context resolved. Original failure history and saved observation retained; no employer operation repeated.");
        if (!submissionScope(owner.getId())) {
            humans.queuePreparationApproval(app, owner.getId());
            finish(
                    item,
                    ApplicationBatchItem.State.WAITING_FOR_HUMAN,
                    ApplicationBatchItem.CompactReason.REVIEW,
                    "BATCH_AUTHORIZATION_EXPIRED",
                    "Job details are saved. Authorize this application again before employer execution; previous authority was not renewed.");
        }
        items.flush();
        return List.of(owner.getId());
    }

    public Batch start(Long id) {
        AutomationBatch batch =
                batches.lockById(id)
                        .orElseThrow(
                                () ->
                                        new BusinessValidationException(
                                                "Application batch not found"));
        if (batch.getStatus() == AutomationBatch.Status.RUNNING
                || batch.getStatus() == AutomationBatch.Status.COMPLETED) {
            return view(batch);
        }
        if (batch.getStatus() != AutomationBatch.Status.CREATED
                && batch.getStatus() != AutomationBatch.Status.PAUSED) {
            throw new BusinessValidationException(
                    "This batch cannot be started from its current state");
        }
        if (batch.getStatus() == AutomationBatch.Status.PAUSED) {
            reconcileInFlight(id);
            if (items.lockBatch(id).stream()
                    .noneMatch(i -> i.getState() == ApplicationBatchItem.State.QUEUED)) {
                return view(batch);
            }
        }
        boolean firstStart = batch.getStatus() == AutomationBatch.Status.CREATED;
        batch.start();
        event(
                id,
                null,
                firstStart ? "BATCH_STARTED" : "BATCH_RESUMED",
                "Sequential processing enabled");
        reconcileInFlight(id);
        return view(batch);
    }

    public void recordProcessorLaunchFailure(Long batchId, Long processorRunId) {
        AutomationBatch batch =
                batches.lockById(batchId)
                        .orElseThrow(
                                () ->
                                        new BusinessValidationException(
                                                "Application batch not found"));
        if (batch.getStatus() != AutomationBatch.Status.RUNNING) {
            return;
        }
        var ordered = items.lockBatch(batchId);
        event(
                batchId,
                null,
                "PROCESSOR_LAUNCH_FAILED",
                "Processor run " + processorRunId + " could not start");
        for (var item : ordered) {
            if (item.getState() == ApplicationBatchItem.State.QUEUED
                    && item.getStartedAt() == null) {
                finish(
                        item,
                        ApplicationBatchItem.State.FAILED,
                        null,
                        "PROCESSOR_LAUNCH_FAILED",
                        "CareerOS could not start the application worker.");
            }
        }
        completeIfDone(batch, ordered);
        if (batch.getStatus() == AutomationBatch.Status.RUNNING
                && ordered.stream()
                        .noneMatch(
                                item ->
                                        item.getState() == ApplicationBatchItem.State.RUNNING
                                                || item.getState()
                                                                == ApplicationBatchItem.State
                                                                        .READY_FOR_SUBMISSION
                                                        && "APPLICATION_EXECUTION_DISPATCHED"
                                                                .equals(item.getResultCode()))) {
            batch.pause();
            event(
                    batchId,
                    null,
                    "BATCH_PAUSED",
                    "Processing stopped before worker launch. Existing checkpoints were preserved.");
        }
    }

    public Batch pause(Long id) {
        AutomationBatch b = batch(id);
        b.requestPause();
        if (items.findByBatchIdOrderByQueueOrder(id).stream()
                .noneMatch(i -> i.getState() == ApplicationBatchItem.State.RUNNING)) {
            b.pause();
            event(id, null, "BATCH_PAUSED", "Paused at an application boundary");
        }
        return view(b);
    }

    public Batch cancel(Long id) {
        AutomationBatch b = batch(id);
        if (items.findByBatchIdOrderByQueueOrder(id).stream()
                .anyMatch(
                        i ->
                                i.getState() == ApplicationBatchItem.State.RUNNING
                                        || "APPLICATION_EXECUTION_DISPATCHED"
                                                        .equals(i.getResultCode())
                                                && activelyOwned(i.getApplicationId()))) {
            throw new BusinessValidationException(
                    "Cancel is available at the next safe application boundary");
        }
        b.cancel();
        event(id, null, "BATCH_CANCELLED", "No new items will start");
        return view(b);
    }

    public Batch resume(Long id) {
        AutomationBatch b =
                batches.lockById(id)
                        .orElseThrow(
                                () ->
                                        new BusinessValidationException(
                                                "Application batch not found"));
        if (b.getStatus() == AutomationBatch.Status.RUNNING) {
            return view(b);
        }
        if (b.getStatus() != AutomationBatch.Status.PAUSED) {
            throw new BusinessValidationException("Only a paused batch can resume");
        }
        reconcileInFlight(id);
        if (items.lockBatch(id).stream()
                .noneMatch(i -> i.getState() == ApplicationBatchItem.State.QUEUED)) {
            return view(b);
        }
        b.start();
        event(id, null, "BATCH_RESUMED", "Batch resumed from durable state");
        reconcileInFlight(id);
        return view(b);
    }

    @Transactional(readOnly = true)
    public Batch get(Long id) {
        return view(batch(id));
    }

    @Transactional(readOnly = true)
    public List<Batch> list() {
        return batches.findAll().stream()
                .sorted(Comparator.comparing(AutomationBatch::getCreatedAt).reversed())
                .map(this::view)
                .toList();
    }

    public Claim claimNext(Long id) {
        AutomationBatch b = batch(id);
        if (b.getStatus() != AutomationBatch.Status.RUNNING) {
            throw new BusinessValidationException("Batch is not running");
        }
        List<ApplicationBatchItem> ordered = items.lockBatch(id);
        if (ordered.stream().anyMatch(i -> i.getState() == ApplicationBatchItem.State.RUNNING)) {
            throw new BusinessValidationException("Batch already has a running application");
        }
        if (b.isPauseRequested()) {
            b.pause();
            event(id, null, "BATCH_PAUSED", "Paused at an application boundary");
            return null;
        }
        for (ApplicationBatchItem item : ordered) {
            if (item.getState() != ApplicationBatchItem.State.QUEUED) {
                continue;
            }
            Application app = application(item.getApplicationId());
            if (finishUnclaimableApplication(id, item, app)) {
                continue;
            }
            if (!prepareApplicationClaim(id, item, app)) {
                continue;
            }
            return claimApplication(id, item, app);
        }
        completeIfDone(b, ordered);
        return null;
    }

    /** Terminal facts and existing ownership are checked before any preparation authority is consumed. */
    private boolean finishUnclaimableApplication(
            Long id, ApplicationBatchItem item, Application app) {
        if (alreadyApplied(app)) {
            finish(
                    item,
                    ApplicationBatchItem.State.SKIPPED,
                    null,
                    "ALREADY_APPLIED",
                    "Application lifecycle already records submission");
            return true;
        }
        if (app.getStatus() == ApplicationStatus.CLOSED) {
            finish(
                    item,
                    ApplicationBatchItem.State.SKIPPED,
                    null,
                    "JOB_CLOSED",
                    "Application is closed");
            return true;
        }
        String preparationBlock = preparationBlock(app);
        if (preparationBlock != null) {
            finish(
                    item,
                    ApplicationBatchItem.State.BLOCKED,
                    ApplicationBatchItem.CompactReason.MANUAL,
                    "APPLICATION_DATE_CONFLICT",
                    preparationBlock);
            return true;
        }
        if (activelyOwned(app.getId())) {
            finish(
                    item,
                    ApplicationBatchItem.State.SKIPPED,
                    null,
                    "APPLICATION_ALREADY_ACTIVE",
                    "An existing browser or execution owns this application; its work was not changed");
            return true;
        }
        if (app.getJobOpportunity() != null && missingUrl(app)) {
            finish(
                    item,
                    ApplicationBatchItem.State.WAITING_FOR_HUMAN,
                    ApplicationBatchItem.CompactReason.MANUAL,
                    "APPLICATION_URL_REQUIRED",
                    "No application link is saved. Fix Application Link before preparation; no employer interaction occurred.");
            return true;
        }
        if (eligibility != null && eligibility.constraint(app.getId()).blocked()) {
            finish(
                    item,
                    ApplicationBatchItem.State.SKIPPED,
                    null,
                    "JOB_ELIGIBILITY_CONFLICT",
                    eligibility.constraint(app.getId()).message());
            return true;
        }
        if (!submissionScope(id)
                && events.findByBatchIdOrderByOccurredAtAscIdAsc(id).stream()
                        .anyMatch(e -> "BATCH_SUBMISSION_AUTHORIZED".equals(e.getEventType()))) {
            humans.queuePreparationApproval(app.getId(), id);
            finish(
                    item,
                    ApplicationBatchItem.State.WAITING_FOR_HUMAN,
                    ApplicationBatchItem.CompactReason.REVIEW,
                    "BATCH_AUTHORIZATION_EXPIRED",
                    "The 24-hour batch authorization expired. Explicitly resume this batch to grant fresh scope; no employer interaction was started.");
            return true;
        }
        return false;
    }

    /** Reuse the existing batch scope and queue only the assistance needed before claiming work. */
    private boolean prepareApplicationClaim(Long id, ApplicationBatchItem item, Application app) {
        if (resumeSelection != null) {
            resumeSelection.selectAutomatically(app.getId());
        }
        var human =
                submissionScope(id)
                        ? humans.executionExceptions(app.getId())
                        : humans.summary(app.getId());
        if (human.pendingCount() > 0) {
            finish(
                    item,
                    ApplicationBatchItem.State.WAITING_FOR_HUMAN,
                    ApplicationBatchItem.CompactReason.valueOf(human.compactStatus()),
                    "HUMAN_REVIEW_PENDING",
                    human.detail());
            return false;
        }
        State state = automation.findExistingState(app.getId());
        if (state == State.NOT_APPROVED
                && events.findByBatchIdOrderByOccurredAtAscIdAsc(id).stream()
                        .anyMatch(e -> "BATCH_PREPARATION_AUTHORIZED".equals(e.getEventType()))) {
            if (events.findByBatchIdOrderByOccurredAtAscIdAsc(id).stream()
                    .noneMatch(
                            e ->
                                    Objects.equals(e.getBatchItemId(), item.getId())
                                            && "ITEM_PREPARATION_AUTHORIZED"
                                                    .equals(e.getEventType()))) {
                if (trackingJdbc != null
                        && Boolean.TRUE.equals(
                                trackingJdbc.queryForObject(
                                        "select exists(select 1 from application_locks where application_id=? and lock_state not in ('NOT_SUBMITTED','TESTING'))",
                                        Boolean.class,
                                        app.getId()))) {
                    finish(
                            item,
                            ApplicationBatchItem.State.BLOCKED,
                            ApplicationBatchItem.CompactReason.MANUAL,
                            "APPLICATION_SAFETY_BLOCKED",
                            "Application lock prevents employer preparation");
                    return false;
                }
                automation.approvePrep(app.getId());
                event(
                        id,
                        item.getId(),
                        "ITEM_PREPARATION_AUTHORIZED",
                        "Batch-scoped preparation consent consumed for this application; no upload or submission authority granted");
                state = automation.findExistingState(app.getId());
            }
        }
        if (state == State.NOT_APPROVED) {
            humans.queuePreparationApproval(app.getId(), id);
            finish(
                    item,
                    ApplicationBatchItem.State.WAITING_FOR_HUMAN,
                    ApplicationBatchItem.CompactReason.REVIEW,
                    "PREPARATION_APPROVAL_REQUIRED",
                    "Review and approve preparation before CareerOS analyzes this application");
            return false;
        }
        if (state == State.READY_FOR_REVIEW && !submissionScope(id)) {
            queueHuman(
                    item,
                    ApplicationBatchItem.CompactReason.REVIEW,
                    "FINAL_REVIEW_REQUIRED",
                    "Application is ready for human final review");
            return false;
        }
        if (state == State.APPROVED_TO_SUBMIT && !submissionScope(id)) {
            finish(
                    item,
                    ApplicationBatchItem.State.READY_FOR_SUBMISSION,
                    null,
                    "SUBMISSION_AUTHORITY_REQUIRED",
                    "Batch membership does not authorize submission");
            return false;
        }
        return true;
    }

    private Claim claimApplication(Long id, ApplicationBatchItem item, Application app) {
        if (items.existsByApplicationIdAndState(app.getId(), ApplicationBatchItem.State.RUNNING)) {
            throw new BusinessValidationException(
                    "Application already has an active batch execution claim");
        }
        String token = UUID.randomUUID().toString();
        OffsetDateTime expires = OffsetDateTime.now().plus(LEASE);
        item.claim(token, expires);
        events.save(
                new ApplicationBatchEvent(
                        id,
                        item.getId(),
                        "ITEM_STARTED",
                        "Application claimed for sequential processing"));
        return new Claim(id, Item.from(item), token, expires);
    }

    public Batch report(Long batchId, Long itemId, ReportRequest request) {
        AutomationBatch b = batch(batchId);
        ApplicationBatchItem item =
                items.lockBatch(batchId).stream()
                        .filter(value -> Objects.equals(value.getId(), itemId))
                        .findFirst()
                        .orElseThrow(() -> new BusinessValidationException("Batch item not found"));
        if (item.getState() == ApplicationBatchItem.State.SUBMITTED
                && alreadyApplied(application(item.getApplicationId()))) {
            return view(b);
        }
        if (item.getState() != ApplicationBatchItem.State.RUNNING
                || !Objects.equals(item.getClaimToken(), request.claimToken())) {
            throw new BusinessValidationException("Current batch execution claim is required");
        }
        if (request.state() == ApplicationBatchItem.State.RUNNING
                || request.state() == ApplicationBatchItem.State.QUEUED) {
            throw new BusinessValidationException("Worker result must end the current claim");
        }
        if (request.state() == ApplicationBatchItem.State.SUBMITTED
                && !alreadyApplied(application(item.getApplicationId()))) {
            throw new BusinessValidationException(
                    "Batch cannot establish submitted lifecycle evidence");
        }
        if (request.state() == ApplicationBatchItem.State.WAITING_FOR_HUMAN) {
            if (request.compactReason() == null) {
                throw new BusinessValidationException("Human review reason is required");
            }
            queueHuman(item, request.compactReason(), request.resultCode(), request.safeReason());
        } else {
            finish(
                    item,
                    request.state(),
                    request.compactReason(),
                    request.resultCode(),
                    request.safeReason());
        }
        if (request.state() == ApplicationBatchItem.State.FAILED
                && request.resultCode() != null
                && request.resultCode().startsWith("GLOBAL_")) {
            b.fail();
            event(batchId, itemId, "BATCH_FAILED", "Infrastructure failure paused orchestration");
        } else if (b.isPauseRequested()) {
            b.pause();
            event(
                    batchId,
                    null,
                    "BATCH_PAUSED",
                    "Paused after current application reached a safe boundary");
        } else {
            if (request.state() == ApplicationBatchItem.State.WAITING_FOR_HUMAN
                    && submissionScope(batchId)
                    && Set.of("FINAL_REVIEW_REQUIRED", "PREPARATION_APPROVAL_REQUIRED")
                            .contains(Objects.toString(request.resultCode(), ""))) {
                // Internal preparation review is not a second consent. Existing reconciliation
                // requeues only when requirements, exceptions and ownership permit it.
                boolean checked =
                        events.findByBatchIdOrderByOccurredAtAscIdAsc(batchId).stream()
                                .anyMatch(
                                        e ->
                                                Objects.equals(e.getBatchItemId(), itemId)
                                                        && "ITEM_ROUTINE_CONTINUATION_CHECKED"
                                                                .equals(e.getEventType()));
                if (!checked) {
                    reconcileInFlight(batchId);
                    event(
                            batchId,
                            itemId,
                            "ITEM_ROUTINE_CONTINUATION_CHECKED",
                            "Existing authorization checked at the internal preparation boundary; no new applicant consent or employer action granted");
                }
            }
            completeIfDone(b, items.findByBatchIdOrderByQueueOrder(batchId));
        }
        return view(b);
    }

    public Batch reconcile(Long id) {
        AutomationBatch b = batch(id);
        if (Set.of(AutomationBatch.Status.CANCELLED, AutomationBatch.Status.COMPLETED)
                .contains(b.getStatus())) {
            for (var item : items.findByBatchIdOrderByQueueOrder(id)) {
                releaseObsoleteOwnership(item.getApplicationId());
            }
            return view(b);
        }
        items.lockBatch(id).forEach(ApplicationBatchItem::reconcilePendingCompletion);
        reconcileInFlight(id);
        completeIfDone(b, items.findByBatchIdOrderByQueueOrder(id));
        return view(b);
    }

    public void projectVerifiedSubmission(Long applicationId) {
        for (var item : items.findByApplicationId(applicationId)) {
            if (item.getState() == ApplicationBatchItem.State.SUBMITTED) {
                continue;
            }
            finish(
                    item,
                    ApplicationBatchItem.State.SUBMITTED,
                    null,
                    "PROVIDER_SUBMISSION_ACCEPTED",
                    "Application submitted by CareerOS");
            AutomationBatch batch = batch(item.getBatchId());
            completeIfDone(batch, items.findByBatchIdOrderByQueueOrder(batch.getId()));
        }
    }

    private void reconcileInFlight(Long id) {
        for (var item : items.lockBatch(id)) {
            if (item.getState() == ApplicationBatchItem.State.READY_FOR_SUBMISSION
                    && "APPLICATION_EXECUTION_DISPATCHED".equals(item.getResultCode())
                    && trackingJdbc != null) {
                var delegation =
                        events.findByBatchIdOrderByOccurredAtAscIdAsc(id).stream()
                                .filter(
                                        e ->
                                                Objects.equals(e.getBatchItemId(), item.getId())
                                                        && "ITEM_FULL_EXECUTION_AUTHORIZED"
                                                                .equals(e.getEventType()))
                                .findFirst();
                if (delegation.isPresent()) {
                    var rows =
                            trackingJdbc.queryForList(
                                    "select state,safe_message from application_execution_operations where id=? and application_id=?",
                                    UUID.fromString(delegation.get().getSafeMessage()),
                                    item.getApplicationId());
                    if (!rows.isEmpty()
                            && Set.of("FAILED", "INDETERMINATE", "CHANGES_REQUIRED", "REVOKED")
                                    .contains(rows.getFirst().get("state"))) {
                        queueHuman(
                                item,
                                ApplicationBatchItem.CompactReason.MANUAL,
                                "APPLICATION_EXECUTION_" + rows.getFirst().get("state"),
                                rows.getFirst().get("safe_message").toString());
                        continue;
                    }
                }
            }
            if (item.getState() == ApplicationBatchItem.State.WAITING_FOR_HUMAN
                    && "APPLICATION_URL_REQUIRED".equals(item.getResultCode())
                    && !missingUrl(application(item.getApplicationId()))) {
                item.requeue("Application link corrected; fresh preparation claim required");
                items.save(item);
                event(
                        id,
                        item.getId(),
                        "ITEM_REQUEUED",
                        "Saved application link corrected without replacing the application or replaying employer actions");
                continue;
            }
            if (!terminal(item) && alreadyApplied(application(item.getApplicationId()))) {
                humans.resolveForManualSubmission(item.getApplicationId());
                finish(
                        item,
                        ApplicationBatchItem.State.SKIPPED,
                        null,
                        "MANUALLY_SUBMITTED",
                        "Application was submitted manually by user");
                continue;
            }
            if (item.getState() == ApplicationBatchItem.State.RUNNING
                    && (item.getClaimExpiresAt() == null
                            || item.getClaimExpiresAt().isBefore(OffsetDateTime.now()))) {
                queueHuman(
                        item,
                        ApplicationBatchItem.CompactReason.MANUAL,
                        "IN_FLIGHT_RECONCILIATION_REQUIRED",
                        "Prior process ended mid-application; durable evidence must be reviewed and no irreversible action was replayed");
            } else if (item.getState() == ApplicationBatchItem.State.WAITING_FOR_HUMAN) {
                if (Set.of(
                                "APPLICATION_SAFETY_BLOCKED",
                                "PREPARATION_REQUIREMENTS_PENDING",
                                "RESUME_SELECTION_REQUIRED")
                        .contains(Objects.toString(item.getResultCode(), ""))) {
                    humans.reconcileQueue(item.getApplicationId(), id);
                }
                if (eligibility != null
                        && eligibility.constraint(item.getApplicationId()).blocked()) {
                    continue;
                }
                if (nextBoundaries != null
                        && "QUESTION_HUMAN_REVIEW_REQUIRED".equals(item.getResultCode())
                        && preparation.get(item.getApplicationId()).humanRequests().isEmpty()
                        && preparation.get(item.getApplicationId()).waitingMaterialCount() > 0
                        && !submissionScope(id)) {
                    humans.reconcileQueue(item.getApplicationId(), id);
                    var boundary =
                            ownedWork == null
                                    ? nextBoundaries.get(item.getApplicationId())
                                    : ownedWork.prepare(item.getApplicationId());
                    finish(
                            item,
                            ApplicationBatchItem.State.WAITING_FOR_HUMAN,
                            ApplicationBatchItem.CompactReason.valueOf(boundary.compactReason()),
                            boundary.resultCode(),
                            boundary.safeReason());
                }
                if ("PREPARATION_APPROVAL_REQUIRED".equals(item.getResultCode())
                        && automation.findExistingState(item.getApplicationId())
                                != State.NOT_APPROVED) {
                    humans.resolvePreparationApproval(item.getApplicationId(), id);
                }
                if (nextBoundaries != null
                        && "SUBMISSION_HOLD"
                                .equals(nextBoundaries.get(item.getApplicationId()).kind())) {
                    continue;
                }
                var boundary =
                        nextBoundaries == null
                                ? null
                                : nextBoundaries.currentWork(item.getApplicationId());
                if (boundary != null
                        && "WRITING_GENERATION".equals(boundary.kind())
                        && "CAREEROS".equals(boundary.owner())
                        && !writingScope(id)) {
                    // The applicant action offers explicit renewal; handback cannot add delegation.
                    continue;
                }
                // Re-enter the existing claimed worker for delegated local writing. Do not
                // generate an unclaimed draft here or require known controls to be filled first.
                if (boundary != null
                        && "WRITING_GENERATION".equals(boundary.kind())
                        && "CAREEROS".equals(boundary.owner())
                        && writingScope(id)
                        && !hasEmployerEvidence(item.getApplicationId())) {
                    item.requeue(
                            "Approved answers handed back; prepare required writing under current scope");
                    items.save(item);
                    event(
                            id,
                            item.getId(),
                            "ITEM_REQUEUED",
                            "Required local writing returned to the existing execution owner");
                    continue;
                }
                if (remainingPreparation(item.getApplicationId(), id, boundary) != null) {
                    continue;
                }
                if ((submissionScope(id)
                                        ? humans.executionExceptions(item.getApplicationId())
                                        : humans.summary(item.getApplicationId()))
                                .pendingCount()
                        == 0) {
                    if (preparation.get(item.getApplicationId()).state()
                                    == WorkflowState.READY_FOR_SUBMISSION
                            && !submissionScope(id)) {
                        finish(
                                item,
                                ApplicationBatchItem.State.READY_FOR_SUBMISSION,
                                null,
                                "SUBMISSION_AUTHORITY_REQUIRED",
                                "Human Review complete; separate submission authority is required");
                        event(
                                id,
                                item.getId(),
                                "ITEM_READY_FOR_SUBMISSION",
                                "Resolved Human Review reached the final pre-submission boundary");
                    } else {
                        item.requeue(
                                "Human Review resolved; current application authority will be reconstructed before continuing");
                        items.save(item);
                        event(
                                id,
                                item.getId(),
                                "ITEM_REQUEUED",
                                "Resolved Human Review returned the application to the safe queue");
                    }
                }
            }
        }
    }

    public PreparationNextBoundaryService.Boundary prepareOwnedWriting(
            Long batchId, Long itemId, FieldAuthorityRequest request) {
        var item = requireCurrentClaim(batchId, itemId, request.claimToken());
        if (!writingScope(batchId)) {
            return ownedWork.prepare(item.getApplicationId());
        }
        requireWritingClaim(batchId, itemId, request.claimToken());
        return ownedWork.prepareDelegated(
                item.getApplicationId(),
                () -> requireWritingClaim(batchId, itemId, request.claimToken()),
                proof -> event(batchId, itemId, "ITEM_WRITING_SYSTEM_APPROVAL", proof));
    }

    private ApplicationBatchItem requireCurrentClaim(Long batchId, Long itemId, String token) {
        var owner = batch(batchId);
        var item =
                items.lockBatch(batchId).stream()
                        .filter(i -> Objects.equals(i.getId(), itemId))
                        .findFirst()
                        .orElseThrow(() -> new BusinessValidationException("Batch item not found"));
        if (owner.getStatus() != AutomationBatch.Status.RUNNING
                || owner.isPauseRequested()
                || item.getState() != ApplicationBatchItem.State.RUNNING
                || token == null
                || !token.equals(item.getClaimToken())
                || item.getClaimExpiresAt() == null
                || !item.getClaimExpiresAt().isAfter(OffsetDateTime.now())) {
            throw new BusinessValidationException(
                    "Current application execution claim is required");
        }
        if (trackingJdbc != null
                && !Boolean.TRUE.equals(
                        trackingJdbc.queryForObject(
                                "select exists(select 1 from application_batch_items i join automation_batches b on b.id=i.batch_id where i.id=? and b.id=? and b.status='RUNNING' and not b.pause_requested and i.state='RUNNING' and i.claim_token=? and i.claim_expires_at>now())",
                                Boolean.class,
                                itemId,
                                batchId,
                                token))) {
            throw new BusinessValidationException(
                    "The application claim was paused, expired or changed; writing cannot continue");
        }
        return item;
    }

    private ApplicationBatchItem requireWritingClaim(Long batchId, Long itemId, String token) {
        var item = requireCurrentClaim(batchId, itemId, token);
        if (!writingScope(batchId)) {
            throw new BusinessValidationException("Current scoped writing delegation is required");
        }
        if (activelyOwned(item.getApplicationId())
                || fullExecutions.latest(item.getApplicationId()) != null) {
            throw new BusinessValidationException(
                    "Existing employer execution must be resolved before delegated preparation");
        }
        if (eligibility != null) {
            eligibility.requireEligible(item.getApplicationId());
        }
        return item;
    }

    public record FieldAuthorityRequest(String claimToken) {}

    public record FieldAuthority(Long sessionId, Long preparationApprovalId, String planHash) {}

    public FieldAuthority approvedFields(Long batchId, Long itemId, FieldAuthorityRequest request) {
        var batch = batch(batchId);
        var item =
                items.lockBatch(batchId).stream()
                        .filter(i -> Objects.equals(i.getId(), itemId))
                        .findFirst()
                        .orElseThrow(() -> new BusinessValidationException("Batch item not found"));
        if (batch.getStatus() != AutomationBatch.Status.RUNNING
                || item.getState() != ApplicationBatchItem.State.RUNNING
                || !Objects.equals(item.getClaimToken(), request.claimToken())
                || item.getClaimExpiresAt() == null
                || item.getClaimExpiresAt().isBefore(OffsetDateTime.now())) {
            throw new BusinessValidationException(
                    "Current application execution claim is required");
        }
        var journal = events.findByBatchIdOrderByOccurredAtAscIdAsc(batchId);
        if (journal.stream()
                .noneMatch(e -> "BATCH_PREPARATION_AUTHORIZED".equals(e.getEventType()))) {
            return null;
        }
        if (journal.stream()
                .anyMatch(
                        e ->
                                Objects.equals(e.getBatchItemId(), itemId)
                                        && "ITEM_FIELDS_AUTHORIZED".equals(e.getEventType()))) {
            return null;
        }
        if (activelyOwned(item.getApplicationId())) {
            return null;
        }
        var permission = automation.findExistingState(item.getApplicationId());
        if (permission == State.NOT_APPROVED || permission == State.BLOCKED) {
            return null;
        }
        if (eligibility != null) {
            eligibility.requireEligible(item.getApplicationId());
        }
        var plan = preparationPlans.get(item.getApplicationId());
        if (!plan.summary().automationReady()
                || plan.summary().blockedRequired() != 0
                || plan.items().stream()
                        .noneMatch(
                                i ->
                                        i.kind() == AtsPreparationPlanDtos.ItemKind.QUESTION
                                                && i.status()
                                                        == AtsPreparationPlanDtos.ItemStatus
                                                                .READY)) {
            return null;
        }
        var current = preparationApprovals.status(item.getApplicationId());
        var approval =
                preparationApprovals.approve(
                        item.getApplicationId(),
                        new PreparationApprovalDtos.ApproveRequest(
                                current.currentPlanHash(), true));
        event(
                batchId,
                itemId,
                "ITEM_FIELDS_AUTHORIZED",
                "Batch preparation scope bound once to current approved answers and immutable plan; uploads and submission not authorized");
        return new FieldAuthority(
                approval.sessionId(), approval.approvalId(), approval.approvedPlanHash());
    }

    public record ExecutionDispatch(
            boolean covered, String operationId, String state, List<String> blockers) {}

    public ExecutionDispatch executeApproved(
            Long batchId, Long itemId, FieldAuthorityRequest request) {
        var owner = batch(batchId);
        var item =
                items.lockBatch(batchId).stream()
                        .filter(i -> Objects.equals(i.getId(), itemId))
                        .findFirst()
                        .orElseThrow(() -> new BusinessValidationException("Batch item not found"));
        if (owner.getStatus() != AutomationBatch.Status.RUNNING
                || item.getState() != ApplicationBatchItem.State.RUNNING
                || !Objects.equals(item.getClaimToken(), request.claimToken())
                || item.getClaimExpiresAt() == null
                || !item.getClaimExpiresAt().isAfter(OffsetDateTime.now())) {
            throw new BusinessValidationException(
                    "Current application execution claim is required");
        }
        if (!submissionScope(batchId)) {
            boolean expired =
                    events.findByBatchIdOrderByOccurredAtAscIdAsc(batchId).stream()
                            .anyMatch(e -> "BATCH_SUBMISSION_AUTHORIZED".equals(e.getEventType()));
            return new ExecutionDispatch(
                    expired,
                    null,
                    null,
                    expired
                            ? List.of(
                                    "The original 24-hour batch authorization expired. Fresh authorization is required before another employer interaction.")
                            : List.of());
        }
        // Never adopt or replay an old execution, including one from a different batch.
        var journal = events.findByBatchIdOrderByOccurredAtAscIdAsc(batchId);
        if (journal.stream()
                .anyMatch(
                        e ->
                                Objects.equals(e.getBatchItemId(), itemId)
                                        && "ITEM_FULL_EXECUTION_AUTHORIZED"
                                                .equals(e.getEventType()))) {
            return new ExecutionDispatch(
                    true,
                    null,
                    null,
                    List.of(
                            "This application already consumed its batch execution scope. Check its saved outcome before continuing."));
        }
        if (activelyOwned(item.getApplicationId())) {
            return new ExecutionDispatch(
                    true,
                    null,
                    null,
                    List.of("An existing browser or execution owns this application."));
        }
        if (fullExecutions.latest(item.getApplicationId()) != null) {
            return new ExecutionDispatch(
                    true,
                    null,
                    null,
                    List.of(
                            "A previous application execution must be resolved through its existing outcome or recovery path. This batch cannot adopt or repeat it."));
        }
        if (eligibility != null) {
            eligibility.requireEligible(item.getApplicationId());
        }
        if (resumeSelection != null) {
            resumeSelection.selectAutomatically(item.getApplicationId());
        }
        var plan = preparationPlans.get(item.getApplicationId());
        if (!plan.summary().automationReady() || plan.summary().blockedRequired() != 0) {
            return new ExecutionDispatch(
                    true,
                    null,
                    "PREPARATION_REQUIREMENTS_PENDING",
                    List.of(
                            "Required answers or selected materials are not ready for supported execution."));
        }
        var approval = preparationApprovals.status(item.getApplicationId());
        if (approval.status() == PreparationApprovalDtos.Status.STALE
                && !hasEmployerEvidence(item.getApplicationId())) {
            approval =
                    preparationApprovals.approve(
                            item.getApplicationId(),
                            new PreparationApprovalDtos.ApproveRequest(
                                    approval.currentPlanHash(), true));
        }
        if (approval.status() != PreparationApprovalDtos.Status.NONE
                && (approval.status() != PreparationApprovalDtos.Status.CURRENT
                        || approval.integrity() != PreparationApprovalDtos.Integrity.MATCHING)) {
            return new ExecutionDispatch(
                    true,
                    null,
                    null,
                    List.of(
                            "The previous approved scope changed, was revoked or was already executed. Review is required."));
        }
        if (approval.status() == PreparationApprovalDtos.Status.NONE) {
            preparationApprovals.approve(
                    item.getApplicationId(),
                    new PreparationApprovalDtos.ApproveRequest(approval.currentPlanHash(), true));
        }
        var review = fullExecutions.review(item.getApplicationId());
        if (!review.canAuthorize()) {
            return new ExecutionDispatch(
                    true,
                    null,
                    "UNSUPPORTED".equals(review.providerCapability())
                            ? "UNSUPPORTED"
                            : "UNKNOWN".equals(review.providerCapability())
                                    ? "PROVIDER_IDENTITY_UNKNOWN"
                                    : review.documents().isEmpty()
                                            ? "MATERIAL_SCOPE_EMPTY"
                                            : "PREPARATION_REVIEW_REQUIRED",
                    review.blockers());
        }
        // Existing full-execution service creates the root and delegates upload/submission checks.
        var operation =
                fullExecutions.authorize(
                        item.getApplicationId(),
                        new ApplicationExecutionOperationService.Consent(review.scopeHash(), true));
        event(batchId, itemId, "ITEM_FULL_EXECUTION_AUTHORIZED", operation.id().toString());
        return new ExecutionDispatch(true, operation.id().toString(), operation.state(), List.of());
    }

    private boolean activelyOwned(Long app) {
        return trackingJdbc != null
                && Boolean.TRUE.equals(
                        trackingJdbc.queryForObject(
                                "select exists(select 1 from supervised_browser_sessions where application_id=? and ended_at is null) or exists(select 1 from application_execution_operations where application_id=? and state in ('AUTHORIZED','PREPARING','FORM_INSPECTED','RESTORING_ANSWERS','UPLOADING_DOCUMENTS','UPLOADS_VERIFIED','FINAL_FORM_VALIDATED','SUBMISSION_INITIATED')) or exists(select 1 from provider_upload_operations where application_id=? and state in ('AUTHORIZED','DISPATCHED','RUNNING','UPLOAD_ATTEMPTED'))",
                                Boolean.class,
                                app,
                                app,
                                app));
    }

    private boolean missingUrl(Application app) {
        try {
            return new ApplicationUrlService()
                            .normalize(app.getJobOpportunity().getApplicationUrl())
                    == null;
        } catch (BusinessValidationException invalid) {
            return true;
        }
    }

    private boolean terminal(ApplicationBatchItem item) {
        return Set.of(
                        ApplicationBatchItem.State.COMPLETED,
                        ApplicationBatchItem.State.SUBMITTED,
                        ApplicationBatchItem.State.SKIPPED,
                        ApplicationBatchItem.State.BLOCKED,
                        ApplicationBatchItem.State.FAILED)
                .contains(item.getState());
    }

    private void queueHuman(
            ApplicationBatchItem item,
            ApplicationBatchItem.CompactReason reason,
            String code,
            String safe) {
        if ("INSPECTION_ASSISTANCE_REQUIRED".equals(code)) {
            boolean retained =
                    trackingJdbc != null
                            && Boolean.TRUE.equals(
                                    trackingJdbc.queryForObject(
                                            "select exists(select 1 from supervised_browser_sessions s join application_human_review_tasks t on t.supervised_browser_session_id=s.id where s.application_id=? and s.ended_at is null and t.state<>'RESOLVED' and t.external_control_id like 'CAREEROS_READ_ONLY_INSPECTION:INITIAL_OBSERVATION_%')",
                                            Boolean.class, item.getApplicationId()));
            if (retained) {
                finish(item, ApplicationBatchItem.State.WAITING_FOR_HUMAN, reason, code, safe);
            } else if (trackingJdbc != null
                    && Boolean.TRUE.equals(
                            trackingJdbc.queryForObject(
                                    "select exists(select 1 from form_observation_snapshots f join application_preparation_sessions s on s.id=f.preparation_session_id where s.id=(select max(id) from application_preparation_sessions where application_id=?))",
                                    Boolean.class,
                                    item.getApplicationId()))) {
                item.requeue(
                        "Inspection handback completed before the waiting result was recorded");
                items.save(item);
                event(
                        item.getBatchId(),
                        item.getId(),
                        "ITEM_REQUEUED",
                        "Saved inspection accepted; fresh execution claim required");
            } else {
                finish(
                        item,
                        ApplicationBatchItem.State.FAILED,
                        null,
                        "INSPECTION_BROWSER_LOST",
                        "The inspection browser is unavailable. Use the supported safe retry when available.");
            }
            return;
        }
        if ("APPLICATION_LINK_REVIEW_REQUIRED".equals(code)) {
            humans.queueApplicationLink(item.getApplicationId(), null);
            finish(item, ApplicationBatchItem.State.WAITING_FOR_HUMAN, reason, code, safe);
            return;
        }
        if (Set.of("CAPTCHA_REQUIRED", "PROVIDER_INPUT_REQUIRED")
                        .contains(Objects.toString(code, ""))
                && humans.writingTasks(item.getApplicationId()).stream()
                        .anyMatch(
                                task ->
                                        task.supervisedBrowserSessionId() != null
                                                && ("CAPTCHA_REQUIRED".equals(code)
                                                                ? "CAPTCHA"
                                                                : "PROVIDER_INTERACTION")
                                                        .equals(task.taskKind()))) {
            finish(item, ApplicationBatchItem.State.WAITING_FOR_HUMAN, reason, code, safe);
            return;
        }
        if (code != null
                && (code.contains("WRITING")
                        || code.contains("MATERIAL_SELECTION")
                        || code.contains("MATERIAL_UPLOAD_AUTHORITY")
                        || code.equals("QUESTION_HUMAN_REVIEW_REQUIRED")
                        || code.equals("PREPARATION_REQUIREMENTS_PENDING")
                        || code.equals("RESUME_SELECTION_REQUIRED"))) {
            humans.reconcileQueue(item.getApplicationId(), item.getBatchId());
            finish(item, ApplicationBatchItem.State.WAITING_FOR_HUMAN, reason, code, safe);
            return;
        }
        Category category =
                switch (reason) {
                    case QUESTION -> Category.REVIEW_GENERATED_WRITTEN_RESPONSE;
                    case CAPTCHA -> Category.COMPLETE_HUMAN_CHALLENGE;
                    case REVIEW -> Category.FINAL_APPLICATION_REVIEW;
                    case MANUAL -> Category.PROVIDER_MANUAL_ACTION;
                };
        humans.queue(
                item.getApplicationId(),
                item.getBatchId(),
                category,
                safe == null ? reason.name() : safe,
                null,
                null);
        finish(item, ApplicationBatchItem.State.WAITING_FOR_HUMAN, reason, code, safe);
    }

    private void finish(
            ApplicationBatchItem item,
            ApplicationBatchItem.State state,
            ApplicationBatchItem.CompactReason reason,
            String code,
            String safe) {
        item.finish(state, reason, code, safe);
        items.save(item);
        String type =
                switch (state) {
                    case WAITING_FOR_HUMAN -> "ITEM_WAITING_FOR_HUMAN";
                    case SKIPPED -> "ITEM_SKIPPED";
                    case FAILED -> "ITEM_FAILED";
                    default -> "ITEM_COMPLETED";
                };
        events.save(new ApplicationBatchEvent(item.getBatchId(), item.getId(), type, safe));
    }

    private void completeIfDone(AutomationBatch b, List<ApplicationBatchItem> all) {
        if (b.getStatus() != AutomationBatch.Status.RUNNING) {
            return;
        }
        if (all.stream()
                .allMatch(
                        i ->
                                Set.of(
                                                ApplicationBatchItem.State.COMPLETED,
                                                ApplicationBatchItem.State.SUBMITTED,
                                                ApplicationBatchItem.State.SKIPPED,
                                                ApplicationBatchItem.State.BLOCKED,
                                                ApplicationBatchItem.State.FAILED)
                                        .contains(i.getState()))) {
            b.complete();
            event(
                    b.getId(),
                    null,
                    "BATCH_COMPLETED",
                    "Every batch item reached a terminal durable boundary");
        } else if (all.stream()
                .noneMatch(
                        i ->
                                i.getState() == ApplicationBatchItem.State.QUEUED
                                        || i.getState() == ApplicationBatchItem.State.RUNNING
                                        || i.getState()
                                                        == ApplicationBatchItem.State
                                                                .READY_FOR_SUBMISSION
                                                && "APPLICATION_EXECUTION_DISPATCHED"
                                                        .equals(i.getResultCode()))) {
            b.pause();
            event(
                    b.getId(),
                    null,
                    "BATCH_PAUSED",
                    "Remaining preparation or applicant assistance must be resolved before this batch can continue");
        }
    }

    private Batch view(AutomationBatch b) {
        List<ApplicationBatchItem> all = items.findByBatchIdOrderByQueueOrder(b.getId());
        var base =
                ApplicationBatchDtos.view(
                        b,
                        all,
                        preview(
                                all.stream().map(ApplicationBatchItem::getApplicationId).toList(),
                                false),
                        app -> nextBoundaries == null ? null : nextBoundaries.project(app));
        var journal = events.findByBatchIdOrderByOccurredAtAscIdAsc(b.getId());
        var projected =
                base.items().stream()
                        .map(
                                dto -> {
                                    var item =
                                            all.stream()
                                                    .filter(i -> i.getId().equals(dto.id()))
                                                    .findFirst()
                                                    .orElseThrow();
                                    boolean confirmed = false, uncertain = false, assisted = false;
                                    var delegation =
                                            journal.stream()
                                                    .filter(
                                                            e ->
                                                                    Objects.equals(
                                                                                    e
                                                                                            .getBatchItemId(),
                                                                                    item.getId())
                                                                            && "ITEM_FULL_EXECUTION_AUTHORIZED"
                                                                                    .equals(
                                                                                            e
                                                                                                    .getEventType()))
                                                    .findFirst();
                                    if (trackingJdbc != null && delegation.isPresent()) {
                                        java.util.UUID operation;
                                        try {
                                            operation =
                                                    java.util.UUID.fromString(
                                                            delegation.get().getSafeMessage());
                                        } catch (IllegalArgumentException invalid) {
                                            return dto;
                                        }
                                        var states =
                                                trackingJdbc.queryForList(
                                                        "select state from application_execution_operations where id=? and application_id=?",
                                                        String.class,
                                                        operation,
                                                        item.getApplicationId());
                                        confirmed = states.contains("CONFIRMED");
                                        uncertain = states.contains("INDETERMINATE");
                                        assisted =
                                                Boolean.TRUE.equals(
                                                        trackingJdbc.queryForObject(
                                                                "select exists(select 1 from human_intervention_events e join application_human_review_tasks t on t.id=e.human_review_task_id where t.application_id=? and (e.event_type='INTERVENTION_COMPLETED' or e.event_type='ACTIVITY_COMPLETED' and e.reason_code in ('LOCAL_ASSISTANCE_ACCEPTED','VERIFIED_HAND_BACK_ACCEPTED','APPLICATION_LINK_CORRECTED')) and e.created_at>=? and e.created_at<=?)",
                                                                Boolean.class,
                                                                item.getApplicationId(),
                                                                b.getCreatedAt(),
                                                                item.getCompletedAt() == null
                                                                        ? OffsetDateTime.now()
                                                                        : item.getCompletedAt()));
                                    }
                                    return ApplicationBatchDtos.outcome(
                                            dto,
                                            ApplicationBatchOutcome.classify(
                                                    item, confirmed, assisted, uncertain));
                                })
                        .toList();
        return new Batch(
                base.id(),
                base.state(),
                base.humanAvailabilityMode(),
                base.pauseRequested(),
                base.createdAt(),
                base.startedAt(),
                base.completedAt(),
                base.preview(),
                base.progress(),
                projected);
    }

    private AutomationBatch batch(Long id) {
        return batches.findById(id)
                .orElseThrow(() -> new BusinessValidationException("Application batch not found"));
    }

    private Application application(Long id) {
        return applications.findById(id).orElseThrow(() -> new ApplicationNotFoundException(id));
    }

    private boolean alreadyApplied(Application a) {
        return a.getStatus() != ApplicationStatus.SAVED
                && a.getStatus() != ApplicationStatus.PREPARING
                && a.getApplicationDate() != null;
    }

    private List<Long> clean(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            throw new BusinessValidationException("Select at least one application");
        }
        List<Long> v = ids.stream().filter(Objects::nonNull).distinct().toList();
        if (v.size() != ids.size()) {
            throw new BusinessValidationException(
                    "An application cannot appear twice in one batch");
        }
        v.forEach(this::application);
        return v;
    }

    private void event(Long b, Long i, String t, String m) {
        events.save(new ApplicationBatchEvent(b, i, t, m));
    }
}

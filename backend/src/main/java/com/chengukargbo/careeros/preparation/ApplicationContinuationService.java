package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.humanreview.HumanReviewService;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.OffsetDateTime;
import java.util.*;

/** One read-only applicant continuation decision. It cannot create execution permission. */
@Service
@Transactional(readOnly = true)
public class ApplicationContinuationService {
    public enum State {
        PREPARATION_INCOMPLETE,
        FINAL_REVIEW_NEEDED,
        HISTORICAL_RECOVERY_REQUIRED,
        EXISTING_DRAFT_REQUIRES_SUPPORT,
        CURRENT_FORM_REVIEW_REQUIRED,
        READY_FOR_AUTHORIZATION,
        EXECUTING,
        OUTCOME_INDETERMINATE,
        SUBMITTED_VERIFIED,
        PROVIDER_ACTIVITY,
        BLOCKED
    }

    public enum Action {
        REVIEW_QUESTIONS,
        REVIEW_APPLICATION,
        RESOLVE_PREVIOUS_ATTEMPT,
        RETURN_TO_APPLICATION,
        CONTINUE_APPLICATION
    }

    public record Material(Long id, String type, String filename, boolean ready) {}

    public record Decision(
            State state,
            String currentStep,
            String message,
            boolean preparationComplete,
            int approvedQuestions,
            int totalQuestions,
            int skippedQuestions,
            int unresolvedRequiredQuestions,
            List<Material> materials,
            Action action,
            String actionLabel,
            UUID recoveryOperationId,
            boolean recoveryAvailable,
            List<String> details) {}

    public record Saved(boolean saved) {}

    private final JdbcTemplate jdbc;
    private final QuestionReviewService questions;
    private final AtsPreparationPlanService plans;
    private final PreparationNextBoundaryService boundaries;
    private final ProviderFormInspectionService recovery;
    private final ApplicationExecutionOperationService executions;
    private final HumanReviewService tasks;

    public ApplicationContinuationService(
            JdbcTemplate jdbc,
            QuestionReviewService q,
            AtsPreparationPlanService p,
            PreparationNextBoundaryService b,
            ProviderFormInspectionService r,
            ApplicationExecutionOperationService e,
            HumanReviewService t) {
        this.jdbc = jdbc;
        questions = q;
        plans = p;
        boundaries = b;
        recovery = r;
        executions = e;
        tasks = t;
    }

    @org.springframework.beans.factory.annotation.Autowired
    @org.springframework.context.annotation.Lazy
    private SupervisedPreparationContinuationService continuation;

    @org.springframework.beans.factory.annotation.Autowired
    private AutomaticFormVerification verification;

    public Decision get(Long app) {
        var review = questions.get(app);
        AtsPreparationPlanDtos.Response plan;
        try {
            plan = plans.get(app);
        } catch (BusinessValidationException unavailable) {
            return new Decision(
                    State.PREPARATION_INCOMPLETE,
                    "Application preparation",
                    "The application requirements still need local preparation.",
                    false,
                    review.approved(),
                    review.items().size(),
                    review.skipped(),
                    review.unresolved(),
                    List.of(),
                    Action.REVIEW_APPLICATION,
                    "Review Application",
                    null,
                    false,
                    List.of());
        }
        var materials =
                plan.items().stream()
                        .filter(i -> i.kind() == AtsPreparationPlanDtos.ItemKind.UPLOAD)
                        .map(
                                i ->
                                        new Material(
                                                i.artifactId(),
                                                i.inputType().replace("UPLOAD_", ""),
                                                i.artifactName(),
                                                i.status()
                                                        == AtsPreparationPlanDtos.ItemStatus.READY))
                        .toList();
        int unresolved =
                (int)
                        review.items().stream()
                                .filter(i -> i.required() && !i.state().equals("APPROVED"))
                                .count();
        boolean complete =
                unresolved == 0
                        && plan.items().stream()
                                .filter(AtsPreparationPlanDtos.Item::required)
                                .allMatch(
                                        i ->
                                                i.status()
                                                                == AtsPreparationPlanDtos.ItemStatus
                                                                        .READY
                                                        || i.kind()
                                                                        == AtsPreparationPlanDtos
                                                                                .ItemKind.QUESTION
                                                                && review.items().stream()
                                                                        .anyMatch(
                                                                                q ->
                                                                                        q.externalId()
                                                                                                        .equals(
                                                                                                                i
                                                                                                                        .externalId())
                                                                                                && q.state()
                                                                                                        .equals(
                                                                                                                "APPROVED")));
        var context = new Context(review, materials, complete, unresolved);
        var operation = executions.latest(app);
        if (operation != null
                && operation.state().equals("CONFIRMED")
                && Boolean.TRUE.equals(
                        jdbc.queryForObject(
                                "select exists(select 1 from submission_authorizations a join submission_attempt_results r on r.authorization_id=a.id join submission_provider_verifications v on v.submission_result_id=r.id where a.application_execution_operation_id=? and v.outcome='ACCEPTED')",
                                Boolean.class,
                                operation.id()))) {
            return decide(
                    context,
                    State.SUBMITTED_VERIFIED,
                    "Application submitted",
                    "The employer confirmed receipt of your application.",
                    null,
                    null,
                    null,
                    false,
                    List.of());
        }
        if (Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "select "
                                + com.chengukargbo.careeros.reconciliation
                                        .HistoricalReconciliationService.submissionBlock(),
                        Boolean.class,
                        app))) {
            return decide(
                    context,
                    State.SUBMITTED_VERIFIED,
                    "Application submitted",
                    "Independently reviewed historical evidence confirms submission. Do not submit again.",
                    null,
                    null,
                    null,
                    false,
                    List.of(
                            "The original historical operation remains unchanged; the linked reconciliation decision records this outcome."));
        }
        var boundary = boundaries.project(app);
        if (Set.of("REMOVED", "TERMINAL").contains(boundary.kind())) {
            return decide(
                    context,
                    State.BLOCKED,
                    "Application inactive",
                    "This application is no longer active for preparation or employer execution.",
                    null,
                    null,
                    null,
                    false,
                    List.of(
                            "Return to CareerOS to review the application lifecycle. Restore an eligible application there before preparation; employer execution is unavailable in this state."));
        }
        if ("ELIGIBILITY".equals(boundary.kind())) {
            return decide(
                    context,
                    State.BLOCKED,
                    "Not a match — Review required",
                    boundary.safeReason(),
                    null,
                    null,
                    null,
                    false,
                    List.of(
                            "Review Job Requirements in the application editor to skip this application or make an explicit exception. Your saved preparation and earlier execution evidence are preserved."));
        }
        if (Set.of(
                                "CAPTCHA",
                                "PROVIDER_INTERACTION",
                                "FINAL_REVIEW",
                                "HUMAN_FINALIZATION",
                                "BROWSER_READINESS")
                        .contains(boundary.kind())
                && boundaries.activeHandoffKind(app) != null) {
            return decide(
                    context,
                    State.PROVIDER_ACTIVITY,
                    "Employer application",
                    "Your supervised employer application needs your attention. Returning to it does not authorize CareerOS to repeat earlier employer actions.",
                    Action.RETURN_TO_APPLICATION,
                    "Return to Application",
                    null,
                    false,
                    List.of());
        }
        if (operation != null
                && Set.of(
                                "AUTHORIZED",
                                "PREPARING",
                                "FORM_INSPECTED",
                                "RESTORING_ANSWERS",
                                "UPLOADING_DOCUMENTS",
                                "UPLOADS_VERIFIED",
                                "FINAL_FORM_VALIDATED",
                                "SUBMISSION_INITIATED")
                        .contains(operation.state())
                && operation.expiresAt().isAfter(OffsetDateTime.now())) {
            return decide(
                    context,
                    State.EXECUTING,
                    "Application in progress",
                    "CareerOS is carrying out your existing authorization. Submission is not yet confirmed.",
                    null,
                    null,
                    null,
                    false,
                    List.of());
        }
        if (boundary.kind().equals("PROVIDER_UPLOAD_PROCESSING")) {
            return decide(
                    context,
                    State.EXECUTING,
                    "Employer action in progress",
                    "CareerOS is carrying out the previously authorized employer action. Do not repeat it.",
                    null,
                    null,
                    null,
                    false,
                    List.of());
        }

        if (boundary.action() != null
                && "PROGRESS".equals(boundary.action().kind())
                && !boundary.actionableUserWork()) {
            return decide(
                    context,
                    State.EXECUTING,
                    "Application in progress",
                    boundary.action().reason(),
                    null,
                    null,
                    null,
                    false,
                    List.of());
        }
        if (complete && continuation != null && continuation.canRestoreLocalReview(app)) {
            return decide(
                    context,
                    State.READY_FOR_AUTHORIZATION,
                    "Retry preparation",
                    "The previous preparation stopped before answers or uploads began. Continue to pre-filled application to authorize a fresh attempt with your saved answers and selected documents.",
                    Action.CONTINUE_APPLICATION,
                    "Continue to pre-filled application",
                    null,
                    false,
                    List.of());
        }
        if (complete
                && plan.summary().automationReady()
                && Boolean.TRUE.equals(
                        jdbc.queryForObject(
                                "select exists(select 1 from application_preparation_sessions s where s.application_id=? and s.state='WAITING_FOR_USER' and s.id=(select id from application_preparation_sessions where application_id=? order by created_at desc,id desc limit 1) and not exists(select 1 from preparation_approvals a where a.application_id=s.application_id and a.session_id=s.id and a.snapshot_id=?)) and exists(select 1 from provider_upload_operations o where o.application_id=? and "
                                        + com.chengukargbo.careeros.reconciliation
                                                .HistoricalReconciliationService.unresolved("o")
                                        + ")",
                                Boolean.class,
                                app,
                                app,
                                plan.snapshotId(),
                                app))) {
            return decide(
                    context,
                    State.READY_FOR_AUTHORIZATION,
                    "Continue Application",
                    "Your required answers and selected documents are ready. Authorize supported answer filling and selected document uploads in the current form. Submission remains a separate step.",
                    Action.CONTINUE_APPLICATION,
                    "Continue Application",
                    null,
                    false,
                    List.of(
                            "Approved optional survey answers remain saved. Unsupported controls will not be changed automatically.",
                            "An older applicant-led browser may be closed before current preparation starts. Earlier upload uncertainty remains recorded and prevents automatic upload replay."));
        }
        if (Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "select exists(select 1 from application_preparation_sessions s where s.application_id=? and s.state='FAILED' and s.id=(select id from application_preparation_sessions where application_id=s.application_id order by created_at desc,id desc limit 1) and exists(select 1 from provider_upload_operations o join preparation_approvals p on p.id=o.preparation_approval_id where p.session_id=s.id and o.created_at>(select min(created_at) from provider_upload_operations where application_id=s.application_id)))",
                        Boolean.class,
                        app))) {
            return decide(
                    context,
                    State.BLOCKED,
                    "Preparation needs attention",
                    "The latest preparation stopped. Your answers and documents are saved. A safe automatic retry is not yet available. If this persists, use the manual fallback or ask for help checking this attempt before repeating any employer action.",
                    null,
                    null,
                    null,
                    false,
                    List.of(
                            "A current failure must be resolved before starting again. Earlier records have not replaced this preparation activity."));
        }
        var historical =
                jdbc.queryForList(
                        "select o.id,o.state from provider_upload_operations o where o.application_id=? and "
                                + com.chengukargbo.careeros.reconciliation
                                        .HistoricalReconciliationService.unresolved("o")
                                + " order by o.created_at,o.id",
                        app);
        var details = new ArrayList<String>();
        if (plan.items().stream()
                .anyMatch(
                        i ->
                                i.externalId().startsWith("survey:")
                                        && i.status()
                                                == AtsPreparationPlanDtos.ItemStatus.UNSUPPORTED)) {
            details.add(
                    "Survey answers are approved locally. Employer-side survey execution is not yet supported.");
        }
        if (!historical.isEmpty()) {
            UUID id = (UUID) historical.getFirst().get("id");
            var decisions =
                    jdbc.queryForList(
                            "select confirmed_outcome from historical_reconciliation_events where operation_id=? order by created_at desc,id desc limit 1",
                            id);
            String historicalOutcome =
                    decisions.isEmpty()
                            ? "UNRESOLVED"
                            : Objects.toString(
                                    decisions.getFirst().get("confirmed_outcome"), "UNRESOLVED");
            if (historicalOutcome.equals("EXISTING_DRAFT_OR_ATTACHMENTS")) {
                return decide(
                        context,
                        State.EXISTING_DRAFT_REQUIRES_SUPPORT,
                        "Employer assistance needed",
                        "Reviewed evidence indicates an existing draft or attachments. CareerOS has no verified way to resume it safely. Ask the employer how to continue without replacing or duplicating it.",
                        null,
                        null,
                        id,
                        false,
                        List.of());
            }
            if (historicalOutcome.equals("VERIFIED_NO_APPLICATION_CHANGING_EFFECT")) {
                return decide(
                        context,
                        State.CURRENT_FORM_REVIEW_REQUIRED,
                        "Review the current form",
                        "Independent review is complete. A current form inspection and compatibility review are required before fresh authorization.",
                        null,
                        null,
                        id,
                        false,
                        List.of());
            }
            details.add(
                    "Saved evidence does not establish the earlier external outcome. A current form inspection cannot establish that earlier outcome.");
            details.add(
                    "Add existing employer confirmation or application-status evidence for independent review. If none exists, ask the employer whether an application, draft or attachments exist. No execution is authorized by evidence review.");
            return decide(
                    context,
                    State.HISTORICAL_RECOVERY_REQUIRED,
                    "Verify Attachment",
                    "Earlier attachment completion is unknown. Check the attachments in the employer browser before another upload. CareerOS will not repeat an uncertain upload or submission.",
                    null,
                    null,
                    id,
                    false,
                    List.of(
                            "Supported answer preparation is independent of the earlier upload. A current blank form does not establish what happened previously."));
        }
        String formCheck =
                verification == null ? null : verification.status(app, plan.snapshotId());
        if ("CHECKING".equals(formCheck) || "QUEUED".equals(formCheck)) {
            return decide(
                    context,
                    State.PREPARATION_INCOMPLETE,
                    "Checking employer form",
                    "CareerOS is checking the current employer form.",
                    null,
                    null,
                    null,
                    false,
                    List.of());
        }
        if (Set.of("COOLDOWN", "RETRY").contains(Objects.toString(formCheck, ""))) {
            return decide(
                    context,
                    State.PREPARATION_INCOMPLETE,
                    "Employer form check pending",
                    "Employer-form verification is temporarily unavailable. CareerOS will retry.",
                    null,
                    null,
                    null,
                    false,
                    List.of());
        }
        if ("FAILED".equals(formCheck)) {
            return decide(
                    context,
                    State.PREPARATION_INCOMPLETE,
                    "Employer form needs review",
                    "CareerOS could not verify the current employer form automatically. Open the questions to refresh it manually.",
                    Action.REVIEW_QUESTIONS,
                    "Review Employer Form",
                    null,
                    false,
                    List.of());
        }
        if (complete && "VERIFIED".equals(formCheck)) {
            var cover = tasks.coverLetterStep(app, plan);
            if (cover.recommended()
                    && !cover.skipped()
                    && materials.stream()
                            .noneMatch(m -> "COVER_LETTER".equals(m.type()) && m.ready())) {
                return decide(
                        context,
                        State.PREPARATION_INCOMPLETE,
                        "Application preparation",
                        "Review the optional cover letter before final review.",
                        null,
                        null,
                        null,
                        false,
                        List.of());
            }
        }
        if (!complete) {
            return decide(
                    context,
                    State.PREPARATION_INCOMPLETE,
                    "Application preparation",
                    unresolved > 0
                            ? unresolved + " required questions need review."
                            : "Review the remaining required application materials.",
                    unresolved > 0 ? Action.REVIEW_QUESTIONS : Action.REVIEW_APPLICATION,
                    unresolved > 0 ? "Review Questions" : "Review Application",
                    null,
                    false,
                    List.of());
        }
        if (operation != null && Set.of("INDETERMINATE", "FAILED").contains(operation.state())) {
            return decide(
                    context,
                    State.OUTCOME_INDETERMINATE,
                    "Previous outcome needs verification",
                    "The employer outcome is not verified. CareerOS will not repeat the application. Obtain an identifiable employer confirmation or status response; no verified historical-status query is currently available.",
                    null,
                    null,
                    null,
                    false,
                    details);
        }
        if (boundary.kind().equals("APPLIED")) {
            return decide(
                    context,
                    State.BLOCKED,
                    "Application recorded as submitted",
                    "CareerOS records this application as submitted. Additional employer verification is not available in the current execution ledger.",
                    null,
                    null,
                    null,
                    false,
                    details);
        }
        if (!details.isEmpty()) {
            return decide(
                    context,
                    State.BLOCKED,
                    "Execution unavailable",
                    "Local preparation is complete, but the employer workflow is not yet supported for this application. Save for Later while the missing execution capability is implemented and verified; no safe employer action is available now.",
                    null,
                    null,
                    null,
                    false,
                    details);
        }
        ApplicationExecutionOperationService.Review authorization;
        try {
            authorization = executions.review(app);
        } catch (BusinessValidationException unavailable) {
            return decide(
                    context,
                    State.BLOCKED,
                    "Execution readiness unavailable",
                    "Local preparation is complete, but CareerOS cannot yet verify a supported final authorization.",
                    null,
                    null,
                    null,
                    false,
                    List.of(
                            "The current preparation approval and execution capabilities require further review."));
        }
        if (authorization.canAuthorize()) {
            return decide(
                    context,
                    State.READY_FOR_AUTHORIZATION,
                    "Final application review",
                    "Review the exact approved application before authorizing one submission attempt.",
                    Action.REVIEW_APPLICATION,
                    "Review Application",
                    null,
                    false,
                    details);
        }
        return decide(
                context,
                State.FINAL_REVIEW_NEEDED,
                "Application review required",
                "Local preparation is complete. Review the remaining execution-readiness requirements.",
                Action.REVIEW_APPLICATION,
                "Review Application",
                null,
                false,
                authorization.blockers());
    }

    @Transactional
    public Saved saveForLater(Long app) {
        for (var task : tasks.writingTasks(app)) {
            if (!task.state().equals("RESOLVED")) {
                tasks.saveForLater(app, task.id());
            }
        }
        return new Saved(true);
    }

    private record Context(
            QuestionReviewService.Packet review,
            List<Material> materials,
            boolean complete,
            int unresolved) {}

    private Decision decide(
            Context c,
            State state,
            String step,
            String message,
            Action action,
            String label,
            UUID operation,
            boolean available,
            List<String> details) {
        return new Decision(
                state,
                step,
                message,
                c.complete(),
                c.review().approved(),
                c.review().items().size(),
                c.review().skipped(),
                c.unresolved(),
                c.materials(),
                action,
                label,
                operation,
                available,
                List.copyOf(details));
    }
}

@RestController
@RequestMapping("/api/applications/{applicationId}/continuation")
class ApplicationContinuationController {
    private final ApplicationContinuationService service;
    private final LocalWorkflowRecoveryService localRecovery;

    ApplicationContinuationController(
            ApplicationContinuationService service, LocalWorkflowRecoveryService localRecovery) {
        this.service = service;
        this.localRecovery = localRecovery;
    }

    @GetMapping
    ApplicationContinuationService.Decision get(
            @PathVariable Long applicationId, java.security.Principal principal) {
        var decision = service.get(applicationId);
        // This decision is rebuilt from canonical current preparation, not an inert local
        // projection.
        // The POST still validates the exact plan and issues fresh, single-use field authority.
        if (decision.action() == ApplicationContinuationService.Action.CONTINUE_APPLICATION) {
            return decision;
        }
        var recovery = localRecovery.check(principal, applicationId);
        if (!recovery.escalationRequired()
                || decision.recoveryAvailable()
                || decision.state() == ApplicationContinuationService.State.SUBMITTED_VERIFIED) {
            return decision;
        }
        return new ApplicationContinuationService.Decision(
                ApplicationContinuationService.State.BLOCKED,
                "Application needs attention",
                "CareerOS could not safely prepare the next step. Your approved work is saved. Save for Later and return to CareerOS. Further verification is required before CareerOS can continue.",
                decision.preparationComplete(),
                decision.approvedQuestions(),
                decision.totalQuestions(),
                decision.skippedQuestions(),
                decision.unresolvedRequiredQuestions(),
                decision.materials(),
                null,
                null,
                null,
                false,
                decision.details());
    }

    @PostMapping("/save-for-later")
    ApplicationContinuationService.Saved save(@PathVariable Long applicationId) {
        return service.saveForLater(applicationId);
    }
}

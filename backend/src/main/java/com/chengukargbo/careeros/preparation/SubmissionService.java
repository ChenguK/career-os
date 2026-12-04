package com.chengukargbo.careeros.preparation;

import static com.chengukargbo.careeros.preparation.SubmissionDtos.*;

import com.chengukargbo.careeros.applications.*;
import com.chengukargbo.careeros.applications.history.*;
import com.chengukargbo.careeros.applications.lock.*;
import com.chengukargbo.careeros.automation.*;
import com.chengukargbo.careeros.automation.AutomationEnums.*;
import com.chengukargbo.careeros.batch.ApplicationBatchService;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.handoff.HumanActionRequest.Category;
import com.chengukargbo.careeros.humanreview.HumanReviewService;
import com.chengukargbo.careeros.materials.GeneratedCoverLetterService;
import com.chengukargbo.careeros.questions.QuestionReadinessService;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.*;
import java.util.*;

@Service
@Transactional
public class SubmissionService {
    static final int LIFETIME_MINUTES = 5;
    private final ApplicationRepository applications;
    private final ApplicationPreparationSessionRepository sessions;
    private final FormObservationSnapshotRepository snapshots;
    private final PreparationApprovalRepository approvals;
    private final PreparationApprovalRevocationRepository revocations;
    private final PreparationExecutionAuthorizationRepository executions;
    private final ApprovedFieldPlanRepository plans;
    private final ApprovedFieldPlanItemRepository planItems;
    private final FieldPreparationResultRepository fieldResults;
    private final MaterialUploadResultRepository uploadResults;
    private final MaterialUploadProviderVerificationRepository uploadVerifications;
    private final MaterialUploadRetentionVerificationRepository retentionVerifications;
    private final SubmissionAuthorizationRepository authorizations;
    private final SubmissionAttemptResultRepository results;
    private final SubmissionProviderVerificationRepository verifications;
    private final ApplicationLockGuard lockGuard;
    private final ApplicationLockService locks;
    private final ApplicationAutomationService automation;
    private final QuestionReadinessService questionReadiness;
    private final SubmissionProviderPolicyRegistry providerPolicies;
    private final ApplicationStatusHistoryService statusHistory;
    private final PreparationManualReviewCompletionRepository reviewCompletions;
    private GeneratedCoverLetterService coverLetters;
    @Autowired private org.springframework.jdbc.core.JdbcTemplate executionJdbc;
    @Autowired private GuardedSelectionPlanningService selectionPlanning;
    @Autowired private HistoricalExecutionInheritanceService inheritedHistory;
    private ApplicationExecutionOperationService applicationExecutions;

    @Autowired
    void applicationExecutions(
            @org.springframework.context.annotation.Lazy
                    ApplicationExecutionOperationService value) {
        applicationExecutions = value;
    }

    private ApplicationBatchService batches;
    private HumanReviewService humanReview;

    public SubmissionService(
            ApplicationRepository applications,
            ApplicationPreparationSessionRepository sessions,
            FormObservationSnapshotRepository snapshots,
            PreparationApprovalRepository approvals,
            PreparationApprovalRevocationRepository revocations,
            PreparationExecutionAuthorizationRepository executions,
            ApprovedFieldPlanRepository plans,
            ApprovedFieldPlanItemRepository planItems,
            FieldPreparationResultRepository fieldResults,
            MaterialUploadResultRepository uploadResults,
            MaterialUploadProviderVerificationRepository uploadVerifications,
            MaterialUploadRetentionVerificationRepository retentionVerifications,
            SubmissionAuthorizationRepository authorizations,
            SubmissionAttemptResultRepository results,
            SubmissionProviderVerificationRepository verifications,
            ApplicationLockGuard lockGuard,
            ApplicationLockService locks,
            ApplicationAutomationService automation,
            QuestionReadinessService questionReadiness,
            SubmissionProviderPolicyRegistry providerPolicies,
            ApplicationStatusHistoryService statusHistory,
            PreparationManualReviewCompletionRepository reviewCompletions) {
        this.applications = applications;
        this.sessions = sessions;
        this.snapshots = snapshots;
        this.approvals = approvals;
        this.revocations = revocations;
        this.executions = executions;
        this.plans = plans;
        this.planItems = planItems;
        this.fieldResults = fieldResults;
        this.uploadResults = uploadResults;
        this.uploadVerifications = uploadVerifications;
        this.retentionVerifications = retentionVerifications;
        this.authorizations = authorizations;
        this.results = results;
        this.verifications = verifications;
        this.lockGuard = lockGuard;
        this.locks = locks;
        this.automation = automation;
        this.questionReadiness = questionReadiness;
        this.providerPolicies = providerPolicies;
        this.statusHistory = statusHistory;
        this.reviewCompletions = reviewCompletions;
    }

    @Autowired(required = false)
    void setCoverLetters(GeneratedCoverLetterService value) {
        coverLetters = value;
    }

    @Autowired(required = false)
    void setBatches(ApplicationBatchService value) {
        batches = value;
    }

    @Autowired(required = false)
    void setHumanReview(HumanReviewService value) {
        humanReview = value;
    }

    @Transactional(readOnly = true)
    public Readiness readiness(Long applicationId) {
        try {
            return readiness(validate(applicationId, null));
        } catch (Ineligible failure) {
            return ineligible(applicationId, failure);
        } catch (BusinessValidationException failure) {
            return ineligible(
                    applicationId, new Ineligible("INVARIANT_FAILED", failure.getMessage()));
        }
    }

    public AuthorizationResponse authorize(Long applicationId, AuthorizeRequest request) {
        return authorize(applicationId, request, null);
    }

    public AuthorizationResponse authorizeDelegated(Long app, AuthorizeRequest request, UUID root) {
        applicationExecutions.requireSubmission(app, root);
        return authorize(app, request, root);
    }

    private AuthorizationResponse authorize(
            Long applicationId, AuthorizeRequest request, UUID root) {
        if (!request.userAcknowledgedFinalSubmission()) {
            throw error("Explicit final-submission acknowledgement is required");
        }
        Validated value = validate(applicationId, request, root);
        OffsetDateTime now = OffsetDateTime.now();
        SubmissionAuthorization active = active(value.session().getId(), now);
        if (active != null) {
            if (!Objects.equals(active.getApplicationExecutionOperationId(), root)
                    || !same(active, value)) {
                throw error("A conflicting submission authorization is already active");
            }
            return response(active, now);
        }
        SubmissionAuthorization created =
                new SubmissionAuthorization(
                        value.application(),
                        value.session(),
                        value.approval(),
                        value.execution(),
                        value.plan(),
                        value.provider(),
                        now,
                        now.plusMinutes(LIFETIME_MINUTES));
        if (root != null) {
            created.bindApplicationExecution(root);
        }
        return response(authorizations.saveAndFlush(created), now);
    }

    @Transactional(readOnly = true)
    public ExecutionContract contract(Long applicationId, Long authorizationId) {
        SubmissionAuthorization a = requireCurrent(authorizationId);
        Validated v = validate(applicationId, null, a.getApplicationExecutionOperationId());
        if (!same(a, v)) {
            throw error("Submission authorization identity no longer matches");
        }
        var materials =
                v.approval().getItems().stream()
                        .filter(item -> "UPLOAD".equals(item.getItemKind()) && item.isRequired())
                        .map(
                                item ->
                                        new ExecutionMaterial(
                                                item.getMaterialId(),
                                                item.getMaterialType(),
                                                item.getExternalId()))
                        .toList();
        var optional =
                v.approval().getItems().stream()
                        .filter(item -> !item.isRequired())
                        .map(PreparationApprovalItem::getExternalId)
                        .toList();
        return new ExecutionContract(
                a.getId(),
                a.getApplicationId(),
                a.getSessionId(),
                a.getSnapshotId(),
                a.getSnapshotFingerprint(),
                a.getApprovalId(),
                a.getExecutionId(),
                a.getPlanId(),
                a.getApprovedPlanHash(),
                a.getFormTargetId(),
                a.getFormNormalizedUrl(),
                a.getProvider(),
                a.getCapability(),
                a.getProviderActionIdentity(),
                a.getMaximumSubmissionInteractions(),
                a.isSubmissionAuthorized(),
                a.isFieldPreparationAuthorized(),
                a.isMaterialUploadAuthorized(),
                a.isContextualAnswerAuthorized(),
                a.getExpiresAt(),
                materials,
                optional,
                expectedForms(v));
    }

    public void beginInteraction(
            Long applicationId, Long authorizationId, InteractionRequest request) {
        SubmissionAuthorization authorization =
                requireExecution(applicationId, request.sessionId(), authorizationId);
        SubmissionAuthorization locked =
                authorizations
                        .findForUpdate(authorization.getId())
                        .orElseThrow(() -> error("Submission authorization not found"));
        if (locked.getConsumedAt() != null) {
            throw error("Submission authorization is consumed");
        }
        if (locked.getRevokedAt() != null || !locked.getExpiresAt().isAfter(OffsetDateTime.now())) {
            throw error("Submission authorization is not current");
        }
        if (locked.getApplicationExecutionOperationId() != null) {
            applicationExecutions.submissionInitiated(
                    applicationId, locked.getApplicationExecutionOperationId());
        }
        locked.consume();
        authorizations.saveAndFlush(locked);
    }

    public AuthorizationResponse revoke(
            Long applicationId, Long authorizationId, RevokeRequest request) {
        SubmissionAuthorization authorization = requireHistorical(applicationId, authorizationId);
        if (!Objects.equals(authorization.getSessionId(), request.sessionId())) {
            throw error("Submission authorization identity is invalid");
        }
        if (authorization.getConsumedAt() != null) {
            throw error("Consumed submission authorization cannot be revoked");
        }
        if (authorization.getRevokedAt() == null) {
            authorization.revoke();
            authorizations.saveAndFlush(authorization);
        }
        return response(authorization, OffsetDateTime.now());
    }

    public ResultResponse record(Long applicationId, Long authorizationId, ResultRequest request) {
        SubmissionAuthorization authorization = requireHistorical(applicationId, authorizationId);
        SubmissionAttemptResult existing =
                results.findByAuthorization_Id(authorizationId).orElse(null);
        if (existing != null) {
            return resultResponse(existing, authorization);
        }
        SubmissionAttemptResult.Status status =
                SubmissionAttemptResult.Status.valueOf(request.status());
        if (request.interactionAttempted()
                != (status
                        == SubmissionAttemptResult.Status
                                .SUBMISSION_INTERACTION_COMPLETED_PENDING_VERIFICATION)) {
            throw error("Submission interaction evidence is inconsistent");
        }
        if (request.interactionAttempted() && authorization.getConsumedAt() == null) {
            throw error("Submission interaction was not authorized to begin");
        }
        if (!request.interactionAttempted() && authorization.getConsumedAt() == null) {
            authorization.revoke();
            authorizations.saveAndFlush(authorization);
        }
        SubmissionAttemptResult saved =
                results.saveAndFlush(
                        new SubmissionAttemptResult(
                                authorization,
                                status,
                                request.interactionAttempted() ? 1 : 0,
                                clean(request.safeMessage())));
        if (status == SubmissionAttemptResult.Status.SUBMISSION_REFUSED_BEFORE_INTERACTION
                && humanReview != null
                && humanReview.summary(applicationId).pendingCount() == 0) {
            humanReview.queue(
                    applicationId,
                    null,
                    Category.PROVIDER_MANUAL_ACTION,
                    "The provider submission control requires attention in an untimed supervised review. No submission was attempted.",
                    null,
                    authorization.getSessionId());
        }
        return resultResponse(saved, authorization);
    }

    public VerificationResponse verify(
            Long applicationId, Long resultId, VerificationRequest request) {
        SubmissionAttemptResult result =
                results.findById(resultId).orElseThrow(() -> error("Submission result not found"));
        SubmissionAuthorization authorization = result.getAuthorization();
        providerPolicies.require(authorization.getProvider());
        SubmissionProviderVerification byKey =
                verifications.findByVerificationKey(request.verificationKey()).orElse(null);
        if (byKey != null) {
            if (Objects.equals(result.getApplicationId(), applicationId)
                    && byKey.getResult().getId().equals(resultId)
                    && byKey.getOutcome().name().equals(request.outcome())) {
                return verificationResponse(byKey, false);
            }
            throw error("Submission verification idempotency conflict");
        }
        validateVerificationLineage(applicationId, result, authorization, request);
        if (verifications.findByResult_Id(resultId).isPresent()) {
            throw error("Submission result already has provider verification");
        }
        SubmissionProviderVerification.Outcome outcome =
                SubmissionProviderVerification.Outcome.valueOf(request.outcome());
        if (outcome == SubmissionProviderVerification.Outcome.ACCEPTED
                && (!request.confirmationStatePresent()
                        || request.providerSubmissionReferenceHash() == null)) {
            throw error(
                    "Accepted submission requires deterministic provider confirmation evidence");
        }
        SubmissionProviderVerification verification =
                verifications.saveAndFlush(
                        new SubmissionProviderVerification(
                                result,
                                request.verificationKey(),
                                outcome,
                                request.providerSubmissionReferenceHash(),
                                request.confirmationStatePresent(),
                                request.observedAt()));
        boolean transitioned = false;
        if (outcome == SubmissionProviderVerification.Outcome.ACCEPTED) {
            var application = applications.findById(applicationId).orElseThrow();
            if (application.getStatus() == ApplicationStatus.SAVED
                    && application.getApplicationDate() == null
                    && lockGuard.state(applicationId) == ApplicationLockState.NOT_SUBMITTED) {
                transitionVerified(applicationId, result);
                automation.recordSubmitted(applicationId);
                if (coverLetters != null) {
                    coverLetters.cleanup(applicationId, "PROVIDER_SUBMISSION_ACCEPTED");
                }
                transitioned = true;
            }
            result.verified();
            if (batches != null) {
                batches.projectVerifiedSubmission(applicationId);
            }
        } else {
            if (outcome == SubmissionProviderVerification.Outcome.REJECTED) {
                result.rejected();
            }
            if (humanReview != null && humanReview.summary(applicationId).pendingCount() == 0) {
                humanReview.queue(
                        applicationId,
                        null,
                        Category.PROVIDER_MANUAL_ACTION,
                        outcome == SubmissionProviderVerification.Outcome.REJECTED
                                ? "Provider rejected submission because application validation requires attention"
                                : "CareerOS cannot determine whether the provider accepted the submission.",
                        null,
                        authorization.getSessionId());
            }
        }
        results.saveAndFlush(result);
        return verificationResponse(verification, transitioned);
    }

    private Validated validate(Long applicationId, AuthorizeRequest request) {
        return validate(applicationId, request, null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    private PreparationAuthorityService authority;

    private Validated validate(Long applicationId, AuthorizeRequest request, UUID root) {
        if (authority != null) {
            authority.requireEligible(applicationId);
        }
        if (inheritedHistory != null && inheritedHistory.blocked(applicationId)) {
            throw new Ineligible(
                    "HISTORICAL_REQUISITION_BLOCK",
                    "Historical employer activity for this applicant and requisition blocks submission.");
        }
        if (root != null) {
            applicationExecutions.requireSubmission(applicationId, root);
        }
        if (executionJdbc != null) {
            if (root == null
                    && Boolean.TRUE.equals(
                            executionJdbc.queryForObject(
                                    "select exists(select 1 from application_execution_operations where application_id=? and state not in ('CONFIRMED','FAILED','CHANGES_REQUIRED','REVOKED','RECONCILED_NO_APPLICATION_CHANGE'))",
                                    Boolean.class,
                                    applicationId))) {
                throw ineligible(
                        "APPLICATION_EXECUTION_OWNS_SUBMISSION",
                        "The active full application operation owns submission; another workflow cannot submit concurrently.");
            }
            if (Boolean.TRUE.equals(
                    executionJdbc.queryForObject(
                            "select exists(select 1 from submission_authorizations a where a.application_id=? and a.consumed_at is not null and not exists(select 1 from submission_provider_verifications v where v.authorization_id=a.id and v.outcome='REJECTED'))",
                            Boolean.class,
                            applicationId))) {
                throw ineligible(
                        "PRIOR_SUBMISSION_OUTCOME_UNRESOLVED",
                        "A previous submission may have reached the employer. Reconcile its outcome before another interaction.");
            }
        }
        Application application =
                applications
                        .findById(applicationId)
                        .orElseThrow(
                                () -> ineligible("APPLICATION_NOT_FOUND", "Application not found"));
        if (application.getStatus() != ApplicationStatus.SAVED
                || application.getApplicationDate() != null) {
            throw ineligible(
                    "APPLICATION_NOT_SAVED", "Application must remain unsubmitted and SAVED");
        }
        if (lockGuard.state(applicationId) != ApplicationLockState.NOT_SUBMITTED) {
            throw ineligible("APPLICATION_LOCKED", "Submission lock must be NOT_SUBMITTED");
        }
        var permission = automation.get(applicationId);
        if (executionJdbc != null
                && Boolean.TRUE.equals(
                        executionJdbc.queryForObject(
                                "select "
                                        + com.chengukargbo.careeros.reconciliation
                                                .HistoricalReconciliationService.submissionBlock(),
                                Boolean.class,
                                applicationId))) {
            throw ineligible(
                    "HISTORICAL_SUBMISSION_CONFIRMED",
                    "Independently reviewed historical evidence confirms submission. Duplicate submission is blocked.");
        }
        ApplicationPreparationSession session =
                sessions.findFirstByApplicationIdOrderByCreatedAtDescIdDesc(applicationId)
                        .orElseThrow(
                                () ->
                                        ineligible(
                                                "SESSION_MISSING",
                                                "Preparation session not found"));
        if (session.getState() != PreparationEnums.SessionState.READY_FOR_REVIEW) {
            throw ineligible("SESSION_NOT_READY", "Preparation session is not ready for review");
        }
        boolean explicitlyAuthorized =
                permission.state() == State.APPROVED_TO_SUBMIT
                        && permission.submissionMode()
                                == SubmissionMode.REQUIRE_REVIEW_BEFORE_SUBMIT;
        if (root == null
                && !explicitlyAuthorized
                && reviewCompletions.findBySessionId(session.getId()).isEmpty()) {
            throw ineligible(
                    "SUBMISSION_PERMISSION",
                    "Submission permission requires completed final review and explicit final-submission confirmation");
        }
        PreparationExecutionAuthorization execution =
                executions
                        .findFirstBySessionIdAndResultOrderByOccurredAtDescIdDesc(
                                session.getId(),
                                PreparationExecutionAuthorization.Result.AUTHORIZED)
                        .orElseThrow(
                                () ->
                                        ineligible(
                                                "EXECUTION_MISSING",
                                                "Authorized preparation execution not found"));
        if (execution.getBegunAt() == null && !execution.isLegacyAuthorization()) {
            throw ineligible("EXECUTION_NOT_BEGUN", "Preparation execution has not begun");
        }
        PreparationApproval approval =
                approvals
                        .findById(execution.getAuthorizedApprovalId())
                        .orElseThrow(
                                () ->
                                        ineligible(
                                                "APPROVAL_MISSING",
                                                "Preparation approval not found"));
        PreparationApproval latestApproval =
                approvals
                        .findFirstByApplicationIdOrderByVersionNumberDescIdDesc(applicationId)
                        .orElseThrow();
        if (!latestApproval.getId().equals(approval.getId())
                || revocations.existsByApprovalId(approval.getId())
                || !approval.getSession().getId().equals(session.getId())
                || !approval.getPlanHash().equals(execution.getRequestedPlanHash())) {
            throw ineligible(
                    "APPROVAL_LINEAGE_MISMATCH",
                    "Current preparation approval lineage does not match");
        }
        if (selectionPlanning != null) {
            selectionPlanning.requireCurrent(approval);
        }
        FormObservationSnapshot snapshot = approval.getSnapshot();
        FormObservationSnapshot latestSnapshot =
                snapshots
                        .findFirstByFormTargetApplicationIdOrderBySequenceNumberDesc(applicationId)
                        .orElseThrow();
        if (!latestSnapshot.getId().equals(snapshot.getId())
                || !approval.getSnapshotFingerprint().equals(snapshot.getSnapshotFingerprint())
                || !snapshot.getFormTarget().getId().equals(session.getFormTarget().getId())) {
            throw ineligible(
                    "SNAPSHOT_LINEAGE_MISMATCH", "Current observation snapshot does not match");
        }
        ApprovedFieldPlan plan =
                plans.findBySessionId(session.getId())
                        .orElseThrow(
                                () ->
                                        ineligible(
                                                "FIELD_PLAN_MISSING",
                                                "Approved field plan not found"));
        List<ApprovedFieldPlanItem> fields =
                planItems.findByPlanIdOrderByDisplayOrderAscIdAsc(plan.getId());
        List<FieldPreparationResult> prepared =
                fieldResults.findByPlanItemPlanIdOrderByPlanItemDisplayOrderAscIdAsc(plan.getId());
        if (prepared.size() != fields.size()
                || prepared.stream()
                        .anyMatch(
                                value ->
                                        value.getOutcome()
                                                != FieldPreparationResult.Outcome.PREPARED)) {
            throw ineligible(
                    "FIELD_PREPARATION_INCOMPLETE", "Every approved field must be prepared");
        }
        var questions = questionReadiness.assessApplicationQuestions(applicationId);
        if (!questions.ready()) {
            throw ineligible(
                    "REQUIRED_QUESTIONS_UNRESOLVED", "Required questions remain unresolved");
        }
        int requiredMaterials =
                (int)
                        approval.getItems().stream()
                                .filter(
                                        item ->
                                                "UPLOAD".equals(item.getItemKind())
                                                        && item.isRequired())
                                .count();
        int acceptedMaterials = acceptedRequiredMaterials(applicationId, approval);
        if (acceptedMaterials != requiredMaterials) {
            throw ineligible(
                    "REQUIRED_MATERIALS_UNVERIFIED",
                    "Required material preparation is neither verified nor safely provisional for provider submission validation");
        }
        SubmissionProviderPolicy.Descriptor provider;
        try {
            provider =
                    providerPolicies.authorize(
                            new SubmissionProviderPolicy.Context(
                                    permission.atsType(), session.getFormTarget(), snapshot));
        } catch (BusinessValidationException failure) {
            throw ineligible("PROVIDER_SUBMISSION_UNSUPPORTED", failure.getMessage());
        }
        if (results.findByApplicationIdOrderByOccurredAtDescIdDesc(applicationId).stream()
                .anyMatch(
                        r -> r.getStatus() == SubmissionAttemptResult.Status.SUBMISSION_VERIFIED)) {
            throw ineligible(
                    "SUBMISSION_ALREADY_VERIFIED", "A successful submission already exists");
        }
        if (request != null
                && (!Objects.equals(request.sessionId(), session.getId())
                        || !Objects.equals(request.snapshotId(), snapshot.getId())
                        || !Objects.equals(request.preparationApprovalId(), approval.getId())
                        || !Objects.equals(request.executionAuthorizationId(), execution.getId())
                        || !Objects.equals(request.approvedFieldPlanId(), plan.getId())
                        || !Objects.equals(request.planHash(), approval.getPlanHash()))) {
            throw ineligible(
                    "REQUEST_IDENTITY_MISMATCH",
                    "Requested final-submission lineage does not match");
        }
        return new Validated(
                application,
                session,
                snapshot,
                approval,
                execution,
                plan,
                fields.size(),
                prepared.size(),
                questions.requiredUnresolved(),
                requiredMaterials,
                acceptedMaterials,
                permission,
                provider);
    }

    private int acceptedRequiredMaterials(Long applicationId, PreparationApproval approval) {
        var required =
                approval.getItems().stream()
                        .filter(item -> "UPLOAD".equals(item.getItemKind()) && item.isRequired())
                        .toList();
        var uploads = uploadResults.findByApplicationIdOrderByOccurredAtDescIdDesc(applicationId);
        int accepted = 0;
        for (var item : required) {
            boolean match =
                    uploads.stream()
                            .anyMatch(
                                    result ->
                                            Objects.equals(
                                                            result.getSnapshotId(),
                                                            approval.getSnapshot().getId())
                                                    && Objects.equals(
                                                            result.getMaterialId(),
                                                            item.getMaterialId())
                                                    && Objects.equals(
                                                            result.getExternalId(),
                                                            item.getExternalId())
                                                    && satisfiedForSubmission(result, true));
            if (match) {
                accepted++;
            }
        }
        return accepted;
    }

    private boolean satisfiedForSubmission(MaterialUploadResult result, boolean required) {
        var latest =
                retentionVerifications.findFirstByUploadResultIdOrderByObservedAtDescIdDesc(
                        result.getId());
        if (latest.isPresent()) {
            return latest.get().getOutcome()
                    == MaterialUploadRetentionVerification.Outcome.ATTACHED_VERIFIED;
        }
        return uploadVerifications
                .findByUploadResultId(result.getId())
                .map(
                        v ->
                                RequiredMaterialSatisfactionPolicy.evaluate(required, result, v)
                                        != RequiredMaterialSatisfactionPolicy.State.NOT_SATISFIED)
                .orElse(false);
    }

    private SubmissionAuthorization requireExecution(
            Long applicationId, Long sessionId, Long authorizationId) {
        SubmissionAuthorization value = requireCurrent(authorizationId);
        Validated current =
                validate(applicationId, null, value.getApplicationExecutionOperationId());
        if (!Objects.equals(value.getSessionId(), sessionId) || !same(value, current)) {
            throw error("Submission authorization identity no longer matches");
        }
        return value;
    }

    private SubmissionAuthorization requireCurrent(Long id) {
        SubmissionAuthorization value =
                authorizations
                        .findById(id)
                        .orElseThrow(() -> error("Submission authorization not found"));
        if (value.getRevokedAt() != null) {
            throw error("Submission authorization is revoked");
        }
        if (value.getConsumedAt() != null) {
            throw error("Submission authorization is consumed");
        }
        if (!value.getExpiresAt().isAfter(OffsetDateTime.now())) {
            throw error("Submission authorization is expired");
        }
        return value;
    }

    private SubmissionAuthorization requireHistorical(Long app, Long id) {
        SubmissionAuthorization value =
                authorizations
                        .findById(id)
                        .orElseThrow(() -> error("Submission authorization not found"));
        if (!Objects.equals(value.getApplicationId(), app)
                || !value.isSubmissionAuthorized()
                || value.isFieldPreparationAuthorized()
                || value.isMaterialUploadAuthorized()
                || value.isContextualAnswerAuthorized()
                || value.getMaximumSubmissionInteractions() != 1) {
            throw error("Submission authorization identity is invalid");
        }
        return value;
    }

    private void validateVerificationLineage(
            Long app,
            SubmissionAttemptResult result,
            SubmissionAuthorization auth,
            VerificationRequest request) {
        if (!Objects.equals(result.getApplicationId(), app)
                || !Objects.equals(auth.getApplicationId(), app)
                || !Objects.equals(result.getProvider(), auth.getProvider())
                || !Objects.equals(
                        result.getProviderActionIdentity(), auth.getProviderActionIdentity())
                || auth.getConsumedAt() == null
                || result.getInteractionCount() != 1
                || result.getStatus()
                        != SubmissionAttemptResult.Status
                                .SUBMISSION_INTERACTION_COMPLETED_PENDING_VERIFICATION) {
            throw error("Submission result is not eligible for provider verification");
        }
    }

    private void transitionVerified(Long applicationId, SubmissionAttemptResult result) {
        Application application = applications.findById(applicationId).orElseThrow();
        if (application.getStatus() != ApplicationStatus.SAVED
                || application.getApplicationDate() != null
                || lockGuard.state(applicationId) != ApplicationLockState.NOT_SUBMITTED) {
            throw error("Application lifecycle no longer permits verified submission");
        }
        locks.initialize(application);
        ApplicationStatus previous = application.getStatus();
        application.recordVerifiedAutomatedSubmission(LocalDate.now());
        applications.saveAndFlush(application);
        statusHistory.recordTransition(
                application, previous, ApplicationTransitionSource.AUTOMATION);
        locks.recordVerifiedAutomatedSubmission(applicationId);
    }

    private Readiness readiness(Validated v) {
        OffsetDateTime now = OffsetDateTime.now();
        SubmissionAuthorization active = active(v.session().getId(), now);
        return new Readiness(
                active == null,
                active == null ? null : "CURRENT_AUTHORIZATION_EXISTS",
                active == null ? null : "A current submission authorization already exists",
                v.application().getId(),
                v.session().getId(),
                v.snapshot().getId(),
                v.snapshot().getSnapshotFingerprint(),
                v.approval().getId(),
                v.execution().getId(),
                v.plan().getId(),
                v.approval().getPlanHash(),
                v.provider().provider(),
                true,
                v.planned(),
                v.prepared(),
                v.unresolved(),
                v.requiredMaterials(),
                v.acceptedMaterials(),
                active == null ? null : active.getId(),
                false,
                v.permission().state().name(),
                v.permission().submissionMode().name(),
                ApplicationLockState.NOT_SUBMITTED.name());
    }

    private Readiness ineligible(Long app, Ineligible failure) {
        return new Readiness(
                false,
                failure.code,
                failure.getMessage(),
                app,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                false,
                0,
                0,
                0,
                0,
                0,
                null,
                false,
                null,
                null,
                null);
    }

    private SubmissionAuthorization active(Long session, OffsetDateTime now) {
        return authorizations.findBySession_IdOrderByIssuedAtDescIdDesc(session).stream()
                .filter(a -> status(a, now).equals("CURRENT"))
                .findFirst()
                .orElse(null);
    }

    private String status(SubmissionAuthorization a, OffsetDateTime now) {
        if (a.getRevokedAt() != null) {
            return "REVOKED";
        }
        if (a.getConsumedAt() != null) {
            return "CONSUMED";
        }
        if (!a.getExpiresAt().isAfter(now)) {
            return "EXPIRED";
        }
        return "CURRENT";
    }

    private boolean same(SubmissionAuthorization a, Validated v) {
        return Objects.equals(a.getApplicationId(), v.application().getId())
                && Objects.equals(a.getSessionId(), v.session().getId())
                && Objects.equals(a.getSnapshotId(), v.snapshot().getId())
                && Objects.equals(a.getApprovalId(), v.approval().getId())
                && Objects.equals(a.getExecutionId(), v.execution().getId())
                && Objects.equals(a.getPlanId(), v.plan().getId())
                && Objects.equals(a.getApprovedPlanHash(), v.approval().getPlanHash())
                && Objects.equals(a.getProvider(), v.provider().provider())
                && Objects.equals(a.getCapability(), v.provider().capability())
                && Objects.equals(
                        a.getProviderActionIdentity(), v.provider().providerActionIdentity());
    }

    private AuthorizationResponse response(SubmissionAuthorization a, OffsetDateTime now) {
        return new AuthorizationResponse(
                a.getId(),
                status(a, now),
                a.getApplicationId(),
                a.getSessionId(),
                a.getSnapshotId(),
                a.getSnapshotFingerprint(),
                a.getApprovalId(),
                a.getExecutionId(),
                a.getPlanId(),
                a.getApprovedPlanHash(),
                a.getFormTargetId(),
                a.getProvider(),
                a.getCapability(),
                a.getProviderActionIdentity(),
                a.getMaximumSubmissionInteractions(),
                a.isSubmissionAuthorized(),
                a.isFieldPreparationAuthorized(),
                a.isMaterialUploadAuthorized(),
                a.isContextualAnswerAuthorized(),
                a.getIssuedAt(),
                a.getExpiresAt(),
                a.getConsumedAt());
    }

    private ResultResponse resultResponse(SubmissionAttemptResult r, SubmissionAuthorization a) {
        return new ResultResponse(
                r.getId(),
                a.getId(),
                r.getStatus().name(),
                r.getInteractionCount(),
                r.getSafeMessage(),
                r.getOccurredAt(),
                a.getConsumedAt() != null,
                a.getRevokedAt() != null);
    }

    private VerificationResponse verificationResponse(
            SubmissionProviderVerification v, boolean transitioned) {
        Application app = applications.findById(v.getResult().getApplicationId()).orElseThrow();
        return new VerificationResponse(
                v.getId(),
                v.getResult().getId(),
                v.getOutcome().name(),
                transitioned,
                app.getStatus().name(),
                lockGuard.state(app.getId()).name(),
                v.getObservedAt());
    }

    private static String clean(String value) {
        if (value == null) {
            return null;
        }
        String safe = value.replaceAll("[\\r\\n]+", " ").trim();
        return safe.length() > 500 ? safe.substring(0, 500) : safe;
    }

    private static Ineligible ineligible(String code, String message) {
        return new Ineligible(code, message);
    }

    private static BusinessValidationException error(String message) {
        return new BusinessValidationException(message);
    }

    private record Validated(
            Application application,
            ApplicationPreparationSession session,
            FormObservationSnapshot snapshot,
            PreparationApproval approval,
            PreparationExecutionAuthorization execution,
            ApprovedFieldPlan plan,
            int planned,
            int prepared,
            long unresolved,
            int requiredMaterials,
            int acceptedMaterials,
            AutomationDtos.Response permission,
            SubmissionProviderPolicy.Descriptor provider) {}

    private static final class Ineligible extends BusinessValidationException {
        private final String code;

        private Ineligible(String code, String message) {
            super(message);
            this.code = code;
        }
    }

    private java.util.List<SubmissionDtos.ExpectedForm> expectedForms(Validated v) {
        var grouped = new java.util.TreeMap<String, java.util.List<ObservedQuestion>>();
        for (var question : v.approval().getSnapshot().getQuestions()) {
            if (question.isActive() && question.getContext() != null) {
                var context = question.getContext();
                grouped.computeIfAbsent(
                                context.classification().name() + "|" + context.sourceFormId(),
                                key -> new java.util.ArrayList<>())
                        .add(question);
            }
        }
        return grouped.values().stream()
                .map(
                        questions -> {
                            var context = questions.getFirst().getContext();
                            boolean skipped =
                                    context.survey()
                                            && questions.stream()
                                                    .allMatch(
                                                            q ->
                                                                    v.approval().getItems().stream()
                                                                            .anyMatch(
                                                                                    item ->
                                                                                            item.getExternalId()
                                                                                                            .equals(
                                                                                                                    q
                                                                                                                            .getExternalQuestionId())
                                                                                                    && item
                                                                                                                    .getSelectionBinding()
                                                                                                            != null
                                                                                                    && "SKIP"
                                                                                                            .equals(
                                                                                                                    item.getSelectionBinding()
                                                                                                                            .disposition())));
                            return new SubmissionDtos.ExpectedForm(
                                    context.sourceFormId(),
                                    context.classification().name(),
                                    skipped ? "SKIP" : "ANSWER",
                                    questions.stream().anyMatch(ObservedQuestion::isRequired));
                        })
                .toList();
    }
}

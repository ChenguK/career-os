package com.chengukargbo.careeros.preparation;

import static com.chengukargbo.careeros.preparation.PreparationWorkflowDtos.*;

import com.chengukargbo.careeros.applications.*;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.companies.Company;
import com.chengukargbo.careeros.humanreview.ProviderFinalizationObservationRepository;
import com.chengukargbo.careeros.humanreview.SupervisedBrowserSessionRepository;
import com.chengukargbo.careeros.jobs.JobOpportunity;
import com.chengukargbo.careeros.questions.QuestionQueueService;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@Service
@Transactional
public class ApplicationPreparationWorkflowService {
    private final ApplicationRepository applications;
    private final ApplicationPreparationSessionRepository sessions;
    private final FormObservationSnapshotRepository snapshots;
    private final PreparationApprovalRepository approvals;
    private final PreparationHumanResponseRepository responses;
    private final AtsPreparationPlanService plans;
    private final ObservedQuestionRepository observedQuestions;
    private final PreparationApprovalRevocationRepository approvalRevocations;
    private final QuestionQueueService questions;
    private final ApprovedFieldPlanRepository fieldPlans;
    private final ApprovedFieldPlanItemRepository fieldItems;
    private final FieldPreparationResultRepository fieldResults;
    private final PreparationReviewRepository reviews;
    private final PreparationManualReviewCompletionRepository reviewCompletions;
    private final MaterialUploadResultRepository uploadResults;
    private final MaterialUploadProviderVerificationRepository uploadVerifications;
    private final MaterialUploadRetentionVerificationRepository retentionVerifications;
    private final MaterialVerificationRecoveryAssessmentRepository recoveryAssessments;
    private final com.chengukargbo.careeros.answers.ApprovedAnswerService approvedAnswers;
    private final SupervisedBrowserSessionRepository browserSessions;
    private final ProviderFinalizationObservationRepository finalizations;
    private org.springframework.jdbc.core.JdbcTemplate jdbc;

    @org.springframework.beans.factory.annotation.Autowired
    void setJdbc(org.springframework.jdbc.core.JdbcTemplate value) {
        jdbc = value;
    }

    private ApplicantFactResolutionService applicantFacts;

    @org.springframework.beans.factory.annotation.Autowired
    void setApplicantFacts(ApplicantFactResolutionService value) {
        applicantFacts = value;
    }

    private PreparationReviewService reviewViews;
    private FinalReviewCompletenessService reviewCompleteness;

    ApplicationPreparationWorkflowService(
            ApplicationRepository applications,
            ApplicationPreparationSessionRepository sessions,
            FormObservationSnapshotRepository snapshots,
            PreparationApprovalRepository approvals,
            PreparationApprovalRevocationRepository approvalRevocations,
            PreparationHumanResponseRepository responses,
            AtsPreparationPlanService plans,
            QuestionQueueService questions,
            ApprovedFieldPlanRepository fieldPlans,
            ApprovedFieldPlanItemRepository fieldItems,
            FieldPreparationResultRepository fieldResults,
            PreparationReviewRepository reviews,
            PreparationManualReviewCompletionRepository reviewCompletions,
            MaterialUploadResultRepository uploadResults,
            MaterialUploadProviderVerificationRepository uploadVerifications,
            MaterialUploadRetentionVerificationRepository retentionVerifications,
            MaterialVerificationRecoveryAssessmentRepository recoveryAssessments,
            com.chengukargbo.careeros.answers.ApprovedAnswerService approvedAnswers,
            ObservedQuestionRepository observedQuestions,
            SupervisedBrowserSessionRepository browserSessions,
            ProviderFinalizationObservationRepository finalizations) {
        this.applications = applications;
        this.sessions = sessions;
        this.snapshots = snapshots;
        this.approvals = approvals;
        this.approvalRevocations = approvalRevocations;
        this.responses = responses;
        this.plans = plans;
        this.questions = questions;
        this.fieldPlans = fieldPlans;
        this.fieldItems = fieldItems;
        this.fieldResults = fieldResults;
        this.reviews = reviews;
        this.reviewCompletions = reviewCompletions;
        this.uploadResults = uploadResults;
        this.uploadVerifications = uploadVerifications;
        this.retentionVerifications = retentionVerifications;
        this.recoveryAssessments = recoveryAssessments;
        this.approvedAnswers = approvedAnswers;
        this.observedQuestions = observedQuestions;
        this.browserSessions = browserSessions;
        this.finalizations = finalizations;
    }

    @org.springframework.beans.factory.annotation.Autowired
    void setReviewViews(PreparationReviewService value) {
        reviewViews = value;
    }

    @org.springframework.beans.factory.annotation.Autowired
    void setReviewCompleteness(FinalReviewCompletenessService value) {
        reviewCompleteness = value;
    }

    @Transactional(readOnly = true)
    public RunView get(Long applicationId) {
        return reconstruct(applicationId);
    }

    @Transactional(readOnly = true)
    public RunView resume(Long applicationId) {
        return reconstruct(applicationId);
    }

    public RunView save(Long applicationId, SaveResponseRequest request) {
        var latestApproval =
                approvals
                        .findFirstByApplicationIdOrderByVersionNumberDescIdDesc(applicationId)
                        .filter(a -> !approvalRevocations.existsByApprovalId(a.getId()));
        if (latestApproval.isEmpty() || adoptedLocalReview(applicationId)) {
            BaseContext b = baseContext(applicationId);
            var item = requireRequest(b.plan, request.requirementId());
            boolean reusableAllowed = item.canonicalKey() != null;
            if (request.answerScope()
                            == PreparationHumanResponse.Scope.REUSABLE_WITH_EXPLICIT_APPROVAL
                    && !reusableAllowed) {
                throw new BusinessValidationException(
                        "This response cannot be reused outside this application");
            }
            ObservedQuestion observed =
                    observedQuestions
                            .findBySnapshotIdOrderByDisplayOrderAscExternalQuestionIdAsc(
                                    b.snapshot.getId())
                            .stream()
                            .filter(q -> q.getExternalQuestionId().equals(item.externalId()))
                            .findFirst()
                            .orElseThrow(
                                    () ->
                                            new BusinessValidationException(
                                                    "Observed application question is unavailable"));
            var classification =
                    item.canonicalKey() == null
                            ? com.chengukargbo.careeros.questions.QuestionEnums.Classification
                                    .CONTEXTUAL
                            : com.chengukargbo.careeros.questions.QuestionEnums.Classification
                                    .VERIFIED_REUSABLE;
            questions.reconcileObserved(
                    applicationId,
                    observed,
                    item.canonicalKey(),
                    classification,
                    item.canonicalKey() != null);
            questions.answerObserved(
                    applicationId, item.externalId(), request.answer().trim(), true);
            if (request.answerScope()
                    == PreparationHumanResponse.Scope.REUSABLE_WITH_EXPLICIT_APPROVAL) {
                promote(applicationId, item, request.answer().trim());
            }
            return reconstruct(applicationId);
        }
        Context c = context(applicationId);
        var item = requireRequest(c.plan, request.requirementId());
        String category = category(item);
        boolean reusableAllowed = questions.reusableObserved(applicationId, item.externalId());
        if (request.answerScope() == PreparationHumanResponse.Scope.REUSABLE_WITH_EXPLICIT_APPROVAL
                && !reusableAllowed) {
            throw new BusinessValidationException(
                    "This response cannot be reused outside this application");
        }
        current(c, request.requirementId())
                .ifPresent(
                        existing -> {
                            validateResponses(c, List.of(existing));
                            existing.revoke();
                        });
        boolean custom = "CUSTOM_WRITTEN_RESPONSE".equals(category);
        var saved =
                responses.saveAndFlush(
                        new PreparationHumanResponse(
                                applicationId,
                                c.session.getId(),
                                c.snapshot.getId(),
                                c.snapshot.getSnapshotFingerprint(),
                                c.approval.getId(),
                                item.externalId(),
                                category,
                                item.inputType(),
                                item.required(),
                                request.answerScope(),
                                request.answer().trim(),
                                true,
                                custom));
        if (!custom) {
            questions.answerObserved(
                    applicationId, item.externalId(), saved.getAnswerValue(), true);
            if (request.answerScope()
                    == PreparationHumanResponse.Scope.REUSABLE_WITH_EXPLICIT_APPROVAL) {
                promote(applicationId, item, saved.getAnswerValue());
            }
        }
        return reconstruct(applicationId);
    }

    public RunView approve(Long applicationId, Long responseId) {
        Context c = context(applicationId);
        PreparationHumanResponse response = requireCurrentResponse(c, responseId);
        response.approve();
        responses.saveAndFlush(response);
        questions.answerObserved(
                applicationId, response.getRequirementIdentity(), response.getAnswerValue(), true);
        return reconstruct(applicationId);
    }

    public RunView revoke(Long applicationId, Long responseId) {
        Context c = context(applicationId);
        PreparationHumanResponse response = requireCurrentResponse(c, responseId);
        response.revoke();
        responses.saveAndFlush(response);
        questions.revokeObserved(applicationId, response.getRequirementIdentity());
        return reconstruct(applicationId);
    }

    public PreparationReviewDtos.Response prepareReview(Long applicationId) {
        Context c = context(applicationId);
        RunView view = reconstruct(applicationId);
        if (view.state() != WorkflowState.READY_FOR_REVIEW) {
            throw new BusinessValidationException("Preparation is not ready for final review");
        }
        PreparationReview review =
                reviews.findBySessionId(c.session.getId())
                        .orElseGet(() -> createReviewFromCompletedEvidence(c));
        return reviewViews.response(review);
    }

    @Transactional(readOnly = true)
    public PreparationReviewDtos.Response review(Long applicationId) {
        Context c = context(applicationId);
        return reviewViews.response(
                reviews.findBySessionId(c.session.getId())
                        .orElseThrow(
                                () ->
                                        new BusinessValidationException(
                                                "Final review artifact is not available")));
    }

    public RunView completeReview(Long applicationId) {
        Context c = context(applicationId);
        RunView view = reconstruct(applicationId);
        if (view.state() != WorkflowState.READY_FOR_REVIEW) {
            throw new BusinessValidationException("Preparation is not ready for final review");
        }
        PreparationReview review =
                reviews.findBySessionId(c.session.getId())
                        .orElseThrow(
                                () ->
                                        new BusinessValidationException(
                                                "Inspect the final review artifact before confirming review completion"));
        if (reviewCompleteness != null && !reviewCompleteness.blockers(c.snapshot).isEmpty()) {
            throw new BusinessValidationException(
                    FinalReviewCompletenessService.UNRESOLVED_REPEATABLE_GROUP);
        }
        reviewCompletions
                .findBySessionId(c.session.getId())
                .orElseGet(
                        () ->
                                reviewCompletions.saveAndFlush(
                                        new PreparationManualReviewCompletion(
                                                applicationId,
                                                c.session.getId(),
                                                c.snapshot.getId(),
                                                c.snapshot.getSnapshotFingerprint(),
                                                c.approval.getId(),
                                                review.getId())));
        return reconstruct(applicationId);
    }

    private PreparationReview createReviewFromCompletedEvidence(Context c) {
        if (c.session.getState() != PreparationEnums.SessionState.READY_FOR_REVIEW) {
            throw new BusinessValidationException("Preparation review package is unavailable");
        }
        ApprovedFieldPlan plan =
                fieldPlans
                        .findBySessionId(c.session.getId())
                        .orElseThrow(
                                () ->
                                        new BusinessValidationException(
                                                "Approved field plan not found"));
        List<ApprovedFieldPlanItem> items =
                fieldItems.findByPlanIdOrderByDisplayOrderAscIdAsc(plan.getId());
        List<FieldPreparationResult> results =
                fieldResults.findByPlanItemPlanIdOrderByPlanItemDisplayOrderAscIdAsc(plan.getId());
        if (items.size() != results.size()
                || results.stream()
                        .anyMatch(
                                result ->
                                        result.getOutcome()
                                                == FieldPreparationResult.Outcome.FAILED)) {
            throw new BusinessValidationException(
                    "Completed preparation evidence is insufficient for final review");
        }
        Map<Long, FieldPreparationResult> byItem = new HashMap<>();
        results.forEach(result -> byItem.put(result.getPlanItem().getId(), result));
        PreparationReview review =
                new PreparationReview(c.session, c.snapshot.getSnapshotFingerprint());
        items.forEach(item -> review.addField(item, byItem.get(item.getId())));
        for (var item : c.approval.getItems()) {
            if (!"UPLOAD".equals(item.getItemKind())) {
                continue;
            }
            if (item.getMaterialId() == null
                    || item.getMaterialSha256() == null
                    || item.getMaterialOriginalFilename() == null) {
                throw new BusinessValidationException("Preparation material lineage is incomplete");
            }
            MaterialUploadResult result =
                    uploadResults
                            .findByApplicationIdOrderByOccurredAtDescIdDesc(
                                    c.session.getApplication().getId())
                            .stream()
                            .filter(
                                    r ->
                                            Objects.equals(r.getSessionId(), c.session.getId())
                                                    && Objects.equals(
                                                            r.getSnapshotId(), c.snapshot.getId())
                                                    && Objects.equals(
                                                            r.getMaterialId(), item.getMaterialId())
                                                    && Objects.equals(
                                                            r.getExternalId(),
                                                            item.getExternalId()))
                            .findFirst()
                            .orElse(null);
            review.addMaterial(c.approval, item, result, materialReviewStatus(result));
        }
        return reviews.saveAndFlush(review);
    }

    private String materialReviewStatus(MaterialUploadResult result) {
        if (result == null) {
            return "APPROVED_NOT_UPLOADED";
        }
        return uploadVerifications
                .findByUploadResultId(result.getId())
                .map(v -> v.getOutcome().name())
                .orElseGet(() -> result.getStatus().name());
    }

    private RunView reconstruct(Long applicationId) {
        Application app =
                applications
                        .findById(applicationId)
                        .orElseThrow(() -> new ApplicationNotFoundException(applicationId));
        Context c;
        try {
            c = context(applicationId);
        } catch (BusinessValidationException missing) {
            if ("Preparation has not been approved".equals(missing.getMessage())
                    || "PREPARATION_STALE".equals(missing.getMessage())
                            && adoptedLocalReview(applicationId)) {
                return preApproval(app, baseContext(applicationId));
            }
            var job = app.getJobOpportunity();
            WorkflowState state =
                    "PREPARATION_STALE".equals(missing.getMessage())
                            ? WorkflowState.PREPARATION_STALE
                            : WorkflowState.PREPARATION_NOT_STARTED;
            return new RunView(
                    applicationId,
                    job.getCompany() == null ? null : job.getCompany().getName(),
                    job.getPositionTitle(),
                    state,
                    0,
                    0,
                    0,
                    0,
                    0,
                    0,
                    List.of(missing.getMessage()),
                    false,
                    false,
                    NextAction.NONE,
                    List.of(),
                    List.of(),
                    List.of(),
                    null);
        }
        Map<String, PreparationHumanResponse> currentResponses;
        try {
            currentResponses = currentResponses(c);
            validateResponses(c, currentResponses.values());
        } catch (BusinessValidationException drift) {
            return stale(app, "PREPARATION_STALE");
        }
        Set<String> approved =
                currentResponses.values().stream()
                        .filter(r -> r.getStatus() == PreparationHumanResponse.Status.APPROVED)
                        .map(PreparationHumanResponse::getRequirementIdentity)
                        .collect(java.util.stream.Collectors.toSet());
        List<HumanRequest> requests = new ArrayList<>(), optionalRequests = new ArrayList<>();
        int ready = 0, materials = 0, verifying = 0;
        List<String> blockers = new ArrayList<>();
        for (var item : c.plan.items()) {
            if (item.kind() == AtsPreparationPlanDtos.ItemKind.UPLOAD) {
                if (!item.required()) {
                    continue;
                }
                MaterialState material = materialState(applicationId, c.snapshot.getId(), item);
                if (material == MaterialState.SATISFIED || material == MaterialState.PROVISIONAL) {
                    ready++;
                } else if (material == MaterialState.VERIFYING) {
                    verifying++;
                } else {
                    materials++;
                }
                continue;
            }
            if (item.status() == AtsPreparationPlanDtos.ItemStatus.READY
                    || approved.contains(item.externalId())) {
                ready++;
                continue;
            }
            if (knownAnswerAwaitingControl(applicationId, item)) {
                if (item.required()) {
                    blockers.add(controlAssistance(item));
                }
                continue;
            }
            HumanRequest request =
                    new HumanRequest(
                            item.externalId(),
                            category(item),
                            item.label(),
                            item.inputType(),
                            item.required(),
                            item.explanation(),
                            questions.reusableObserved(applicationId, item.externalId()));
            if (!item.required()) {
                optionalRequests.add(request);
                continue;
            }
            if (item.status() == AtsPreparationPlanDtos.ItemStatus.UNSUPPORTED
                    && item.mappingState() == null) {
                blockers.add(
                        "CareerOS cannot safely complete a required application control; handle it manually");
                continue;
            }
            requests.add(request);
        }
        int completed = completed(c.session.getId());
        boolean reviewAvailable =
                reviews.findBySessionId(c.session.getId()).isPresent()
                        || c.session.getState() == PreparationEnums.SessionState.READY_FOR_REVIEW;
        var reviewCompletion = reviewCompletions.findBySessionId(c.session.getId());
        if (reviewCompletion.isPresent() && !completionMatches(c, reviewCompletion.get())) {
            return stale(app, "PREPARATION_STALE");
        }
        boolean manual = reviewCompletion.isPresent();
        WorkflowState state;
        NextAction next = NextAction.NONE;
        boolean readySubmission = false;
        if (!requests.isEmpty()) {
            state = WorkflowState.WAITING_FOR_USER_INPUT;
        } else if (!blockers.isEmpty()) {
            state = WorkflowState.BLOCKED_UNSUPPORTED;
        } else if (materials > 0) {
            state = WorkflowState.WAITING_FOR_MATERIAL;
            next = NextAction.MATERIAL_UPLOAD_AUTHORIZATION_REQUIRED;
        } else if (verifying > 0) {
            state = WorkflowState.WAITING_FOR_PROVIDER_VERIFICATION;
            if (recovery(applicationId, c.snapshot.getId())
                    .map(
                            v ->
                                    v.getDisposition()
                                            == MaterialVerificationRecoveryAssessment.Disposition
                                                    .FRESH_AUTHORITY_REQUIRED)
                    .orElse(false)) {
                next = NextAction.MATERIAL_UPLOAD_AUTHORIZATION_REQUIRED;
            }
        } else if (!manual) {
            state = reviewAvailable ? WorkflowState.READY_FOR_REVIEW : WorkflowState.PREPARING;
            next = reviewAvailable ? NextAction.MANUAL_REVIEW_REQUIRED : NextAction.NONE;
        } else {
            var evidence =
                    finalizations.findFirstByApplicationIdAndPreparationSessionIdOrderByIdDesc(
                            applicationId, c.session.getId());
            var legacy =
                    browserSessions.findFirstByApplicationIdAndPreparationSessionIdOrderByIdDesc(
                            applicationId, c.session.getId());
            boolean providerReady =
                    legacy.isEmpty()
                            || evidence.map(v -> "READY".equals(v.getClassification()))
                                    .orElseGet(
                                            () ->
                                                    "READY"
                                                            .equals(
                                                                    legacy.get()
                                                                            .getFinalizationState()));
            if (providerReady) {
                state = WorkflowState.READY_FOR_SUBMISSION;
                next = NextAction.SUBMISSION_AUTHORIZATION_REQUIRED;
                readySubmission = true;
            } else {
                state = WorkflowState.BLOCKED_PROVIDER_STATE;
                blockers.add(
                        evidence.map(v -> providerBlocker(v.getClassification()))
                                .orElse(
                                        "Preparation is complete, but current provider finalization readiness has not been established"));
            }
        }
        var recovery =
                recovery(applicationId, c.snapshot.getId())
                        .map(
                                v ->
                                        new Recovery(
                                                v.getId(),
                                                v.getDurability().name(),
                                                v.getDisposition().name(),
                                                v.getReasonCode()))
                        .orElse(null);
        var job = app.getJobOpportunity();
        return new RunView(
                applicationId,
                job.getCompany() == null ? null : job.getCompany().getName(),
                job.getPositionTitle(),
                state,
                c.plan.items().size(),
                ready,
                completed,
                requests.size(),
                materials,
                verifying,
                List.copyOf(blockers),
                manual,
                readySubmission,
                next,
                List.copyOf(requests),
                List.copyOf(optionalRequests),
                currentResponses.values().stream().map(this::dto).toList(),
                new Advanced(
                        c.session.getId(),
                        c.snapshot.getId(),
                        c.snapshot.getSnapshotFingerprint(),
                        c.approval.getId(),
                        recovery));
    }

    private Optional<MaterialVerificationRecoveryAssessment> recovery(Long app, Long snapshot) {
        return uploadResults.findByApplicationIdOrderByOccurredAtDescIdDesc(app).stream()
                .filter(r -> r.getSnapshotId().equals(snapshot))
                .map(r -> recoveryAssessments.findByUploadResult_Id(r.getId()))
                .flatMap(Optional::stream)
                .findFirst();
    }

    private Context context(Long app) {
        ApplicationPreparationSession session =
                sessions.findFirstByApplicationIdOrderByCreatedAtDescIdDesc(app)
                        .orElseThrow(
                                () ->
                                        new BusinessValidationException(
                                                "Preparation has not started"));
        FormObservationSnapshot snapshot =
                snapshots
                        .findFirstByFormTargetApplicationIdOrderBySequenceNumberDesc(app)
                        .orElseThrow(
                                () ->
                                        new BusinessValidationException(
                                                "Application requirements have not been observed"));
        PreparationApproval approval =
                approvals
                        .findFirstByApplicationIdOrderByVersionNumberDescIdDesc(app)
                        .orElseThrow(
                                () ->
                                        new BusinessValidationException(
                                                "Preparation has not been approved"));
        if (approvalRevocations.existsByApprovalId(approval.getId())
                || snapshot.getPreparationSession() == null
                || !snapshot.getPreparationSession().getId().equals(session.getId())
                || !approval.getSession().getId().equals(session.getId())
                || !approval.getSnapshot().getId().equals(snapshot.getId())
                || !approval.getSnapshotFingerprint().equals(snapshot.getSnapshotFingerprint())) {
            throw new BusinessValidationException("PREPARATION_STALE");
        }
        return new Context(session, snapshot, approval, plans.get(app));
    }

    boolean adoptedLocalReview(Long app) {
        return jdbc != null
                && Boolean.TRUE.equals(
                        jdbc.queryForObject(
                                "select exists(select 1 from provider_form_inspections i join form_observation_snapshots s on s.id=i.adopted_snapshot_id join application_preparation_sessions p on p.id=s.preparation_session_id where i.application_id=? and i.state='ADOPTED' and p.id=(select id from application_preparation_sessions where application_id=? order by created_at desc,id desc limit 1) and s.id=(select id from form_observation_snapshots where form_target_id=s.form_target_id order by sequence_number desc limit 1) and not exists(select 1 from preparation_approvals a where a.session_id=p.id and a.snapshot_id=s.id))",
                                Boolean.class,
                                app,
                                app));
    }

    private BaseContext baseContext(Long app) {
        ApplicationPreparationSession session =
                sessions.findFirstByApplicationIdOrderByCreatedAtDescIdDesc(app)
                        .orElseThrow(
                                () ->
                                        new BusinessValidationException(
                                                "Preparation has not started"));
        FormObservationSnapshot snapshot =
                snapshots
                        .findFirstByFormTargetApplicationIdOrderBySequenceNumberDesc(app)
                        .orElseThrow(
                                () ->
                                        new BusinessValidationException(
                                                "Application requirements have not been observed"));
        if (snapshot.getPreparationSession() == null
                || !snapshot.getPreparationSession().getId().equals(session.getId())) {
            throw new BusinessValidationException("PREPARATION_STALE");
        }
        return new BaseContext(session, snapshot, plans.get(app));
    }

    private RunView preApproval(Application app, BaseContext c) {
        List<HumanRequest> required = new ArrayList<>(), optional = new ArrayList<>();
        int ready = 0, materials = 0;
        List<String> blockers = new ArrayList<>();
        for (var item : c.plan.items()) {
            if (item.status() == AtsPreparationPlanDtos.ItemStatus.READY) {
                ready++;
                continue;
            }
            if (item.kind() == AtsPreparationPlanDtos.ItemKind.UPLOAD) {
                if (item.required()) {
                    materials++;
                }
                continue;
            }
            if (knownAnswerAwaitingControl(app.getId(), item)) {
                if (item.required()) {
                    blockers.add(controlAssistance(item));
                }
                continue;
            }
            var request =
                    new HumanRequest(
                            item.externalId(),
                            category(item),
                            item.label(),
                            item.inputType(),
                            item.required(),
                            item.explanation(),
                            item.canonicalKey() != null);
            if (item.required()) {
                required.add(request);
            } else {
                optional.add(request);
            }
        }
        var job = app.getJobOpportunity();
        WorkflowState state =
                !required.isEmpty()
                        ? WorkflowState.WAITING_FOR_USER_INPUT
                        : !blockers.isEmpty()
                                ? WorkflowState.BLOCKED_UNSUPPORTED
                                : materials > 0
                                        ? WorkflowState.WAITING_FOR_MATERIAL
                                        : WorkflowState.PREPARATION_NOT_STARTED;
        return new RunView(
                app.getId(),
                job.getCompany() == null ? null : job.getCompany().getName(),
                job.getPositionTitle(),
                state,
                c.plan.items().size(),
                ready,
                0,
                required.size(),
                materials,
                0,
                blockers,
                false,
                false,
                NextAction.NONE,
                List.copyOf(required),
                List.copyOf(optional),
                List.of(),
                new Advanced(
                        c.session.getId(),
                        c.snapshot.getId(),
                        c.snapshot.getSnapshotFingerprint(),
                        null));
    }

    private boolean knownAnswerAwaitingControl(Long app, AtsPreparationPlanDtos.Item item) {
        return item.status() == AtsPreparationPlanDtos.ItemStatus.UNSUPPORTED
                && applicantFacts != null
                && applicantFacts.knownAnswerAwaitingControl(app, item.externalId());
    }

    private String controlAssistance(AtsPreparationPlanDtos.Item item) {
        return "CareerOS already has your answer for "
                + item.label()
                + ", but cannot yet select and verify this employer control. Browser assistance is needed for this control; you do not need to answer it again.";
    }

    private void validateResponses(Context c, Collection<PreparationHumanResponse> values) {
        for (var response : values) {
            var item =
                    c.plan.items().stream()
                            .filter(i -> i.externalId().equals(response.getRequirementIdentity()))
                            .findFirst()
                            .orElseThrow(
                                    () -> new BusinessValidationException("PREPARATION_STALE"));
            if (!response.getPreparationApprovalId().equals(c.approval.getId())
                    || !response.getExpectedAnswerType().equals(item.inputType())
                    || response.isRequirementRequired() != item.required()
                    || !response.getRequirementClassification().equals(category(item))) {
                throw new BusinessValidationException("PREPARATION_STALE");
            }
        }
    }

    private RunView stale(Application app, String message) {
        var job = app.getJobOpportunity();
        return new RunView(
                app.getId(),
                job.getCompany() == null ? null : job.getCompany().getName(),
                job.getPositionTitle(),
                WorkflowState.PREPARATION_STALE,
                0,
                0,
                0,
                0,
                0,
                0,
                List.of(message),
                false,
                false,
                NextAction.NONE,
                List.of(),
                List.of(),
                List.of(),
                null);
    }

    private AtsPreparationPlanDtos.Item requireRequest(
            AtsPreparationPlanDtos.Response plan, String id) {
        return plan.items().stream()
                .filter(
                        i ->
                                i.externalId().equals(id)
                                        && i.kind() == AtsPreparationPlanDtos.ItemKind.QUESTION
                                        && i.status() != AtsPreparationPlanDtos.ItemStatus.READY)
                .findFirst()
                .orElseThrow(
                        () ->
                                new BusinessValidationException(
                                        "Human input request is not current"));
    }

    private Optional<PreparationHumanResponse> current(Context c, String req) {
        return responses
                .findByApplicationIdAndSessionIdAndSnapshotIdOrderByCreatedAtAscIdAsc(
                        c.session.getApplication().getId(), c.session.getId(), c.snapshot.getId())
                .stream()
                .filter(r -> r.getRequirementIdentity().equals(req) && r.getRevokedAt() == null)
                .reduce((a, b) -> b);
    }

    private Map<String, PreparationHumanResponse> currentResponses(Context c) {
        Map<String, PreparationHumanResponse> out = new LinkedHashMap<>();
        responses
                .findByApplicationIdAndSessionIdAndSnapshotIdOrderByCreatedAtAscIdAsc(
                        c.session.getApplication().getId(), c.session.getId(), c.snapshot.getId())
                .stream()
                .filter(r -> r.getRevokedAt() == null)
                .forEach(r -> out.put(r.getRequirementIdentity(), r));
        return out;
    }

    private PreparationHumanResponse requireCurrentResponse(Context c, Long id) {
        PreparationHumanResponse value =
                responses
                        .findById(id)
                        .orElseThrow(
                                () -> new BusinessValidationException("Human response not found"));
        if (!value.getApplicationId().equals(c.session.getApplication().getId())
                || !value.getSessionId().equals(c.session.getId())
                || !value.getSnapshotId().equals(c.snapshot.getId())
                || !value.getSnapshotFingerprint().equals(c.snapshot.getSnapshotFingerprint())
                || value.getRevokedAt() != null) {
            throw new BusinessValidationException("Human response lineage is stale");
        }
        return value;
    }

    private int completed(Long session) {
        return fieldPlans
                .findBySessionId(session)
                .map(
                        p ->
                                (int)
                                        fieldResults
                                                .findByPlanItemPlanIdOrderByPlanItemDisplayOrderAscIdAsc(
                                                        p.getId())
                                                .stream()
                                                .filter(
                                                        r ->
                                                                r.getOutcome()
                                                                        == FieldPreparationResult
                                                                                .Outcome.PREPARED)
                                                .count())
                .orElse(0);
    }

    private MaterialState materialState(Long app, Long snapshot, AtsPreparationPlanDtos.Item item) {
        var result =
                uploadResults.findByApplicationIdOrderByOccurredAtDescIdDesc(app).stream()
                        .filter(
                                r ->
                                        r.getSnapshotId().equals(snapshot)
                                                && r.getExternalId().equals(item.externalId())
                                                && Objects.equals(
                                                        r.getMaterialId(), item.artifactId()))
                        .findFirst();
        if (result.isEmpty()) {
            return MaterialState.NEEDS_AUTHORIZATION;
        }
        var latest =
                retentionVerifications.findFirstByUploadResultIdOrderByObservedAtDescIdDesc(
                        result.get().getId());
        if (latest.isPresent()) {
            return latest.get().getOutcome()
                            == MaterialUploadRetentionVerification.Outcome.ATTACHED_VERIFIED
                    ? MaterialState.SATISFIED
                    : MaterialState.VERIFYING;
        }
        var verification = uploadVerifications.findByUploadResultId(result.get().getId());
        if (verification.isEmpty()) {
            return MaterialState.VERIFYING;
        }
        return switch (RequiredMaterialSatisfactionPolicy.evaluate(
                item.required(), result.get(), verification.get())) {
            case VERIFIED_ATTACHED -> MaterialState.SATISFIED;
            case PROVISIONALLY_SATISFIED_FOR_SUBMISSION -> MaterialState.PROVISIONAL;
            case NOT_SATISFIED -> MaterialState.VERIFYING;
        };
    }

    private boolean completionMatches(Context c, PreparationManualReviewCompletion value) {
        return value.getApplicationId().equals(c.session.getApplication().getId())
                && value.getSessionId().equals(c.session.getId())
                && value.getSnapshotId().equals(c.snapshot.getId())
                && value.getSnapshotFingerprint().equals(c.snapshot.getSnapshotFingerprint())
                && value.getPreparationApprovalId().equals(c.approval.getId());
    }

    private String category(AtsPreparationPlanDtos.Item item) {
        if (item.inputType().startsWith("UPLOAD")) {
            return "MATERIAL_REQUIREMENT";
        }
        if (item.inputType().equals("TEXT")
                && (item.canonicalKey() == null
                        || item.status() == AtsPreparationPlanDtos.ItemStatus.NEEDS_ANSWER)) {
            return "CUSTOM_WRITTEN_RESPONSE";
        }
        if (item.status() == AtsPreparationPlanDtos.ItemStatus.UNSUPPORTED
                || item.status() == AtsPreparationPlanDtos.ItemStatus.NEEDS_ANSWER) {
            return "CONTEXTUAL_DECISION";
        }
        return "KNOWN_DETERMINISTIC_PREFERENCE";
    }

    private void promote(Long applicationId, AtsPreparationPlanDtos.Item item, String value) {
        com.chengukargbo.careeros.answers.AnswerType type;
        String text = null;
        Boolean bool = null;
        java.math.BigDecimal number = null;
        try {
            switch (item.inputType()) {
                case "BOOLEAN" -> {
                    type = com.chengukargbo.careeros.answers.AnswerType.BOOLEAN;
                    if (value.equalsIgnoreCase("yes") || value.equalsIgnoreCase("true")) {
                        bool = true;
                    } else if (value.equalsIgnoreCase("no") || value.equalsIgnoreCase("false")) {
                        bool = false;
                    } else {
                        throw new IllegalArgumentException();
                    }
                }
                case "NUMBER" -> {
                    type = com.chengukargbo.careeros.answers.AnswerType.NUMBER;
                    number = new java.math.BigDecimal(value);
                }
                default -> {
                    type = com.chengukargbo.careeros.answers.AnswerType.TEXT;
                    text = value;
                }
            }
        } catch (RuntimeException invalid) {
            throw new BusinessValidationException(
                    "Reusable response does not match the expected answer type");
        }
        var request =
                new com.chengukargbo.careeros.answers.dto.ApprovedAnswerRequest(
                        item.canonicalKey(),
                        item.label(),
                        type,
                        text,
                        bool,
                        number,
                        com.chengukargbo.careeros.answers.AnswerClassification.VERIFIED_REUSABLE,
                        true,
                        com.chengukargbo.careeros.answers.AnswerSource.MANUAL,
                        null,
                        "Approved from application preparation workflow");
        var existing =
                approvedAnswers.findAll().stream()
                        .filter(a -> a.canonicalKey().equals(item.canonicalKey()))
                        .findFirst();
        String origin =
                applications
                        .findById(applicationId)
                        .map(Application::getJobOpportunity)
                        .map(JobOpportunity::getCompany)
                        .map(Company::getName)
                        .filter(name -> !name.isBlank())
                        .orElse("Unknown");
        Long id =
                existing.map(a -> approvedAnswers.update(a.id(), request).id())
                        .orElseGet(() -> approvedAnswers.create(request, origin).id());
        approvedAnswers.approve(id);
    }

    private HumanResponse dto(PreparationHumanResponse r) {
        return new HumanResponse(
                r.getId(),
                r.getRequirementIdentity(),
                r.getRequirementClassification(),
                r.getExpectedAnswerType(),
                r.getAnswerScope().name(),
                r.getStatus().name(),
                r.isUserConfirmed(),
                r.getCreatedAt(),
                r.getApprovedAt(),
                r.getRevokedAt());
    }

    private record Context(
            ApplicationPreparationSession session,
            FormObservationSnapshot snapshot,
            PreparationApproval approval,
            AtsPreparationPlanDtos.Response plan) {}

    private record BaseContext(
            ApplicationPreparationSession session,
            FormObservationSnapshot snapshot,
            AtsPreparationPlanDtos.Response plan) {}

    private enum MaterialState {
        NEEDS_AUTHORIZATION,
        VERIFYING,
        PROVISIONAL,
        SATISFIED
    }

    private String providerBlocker(String classification) {
        return switch (classification) {
            case "CHALLENGE_BLOCKED" ->
                    "Preparation is complete; the provider challenge still requires human attention";
            case "DISABLED_PROVIDER_VALIDATION" ->
                    "Preparation is complete; the provider still marks one or more required controls invalid";
            case "PENDING_PROVIDER_STATE" ->
                    "Preparation is complete; the provider is still processing application state";
            case "MISSING", "AMBIGUOUS", "HIDDEN" ->
                    "Preparation is complete; the provider finalization control is not safely available";
            default ->
                    "Preparation is complete, but the provider finalization control is not ready";
        };
    }
}

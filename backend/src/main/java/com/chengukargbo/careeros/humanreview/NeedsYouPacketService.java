package com.chengukargbo.careeros.humanreview;

import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.preparation.*;

import org.springframework.stereotype.Service;

import tools.jackson.databind.ObjectMapper;

import java.util.*;

@Service
public class NeedsYouPacketService {
    public record Item(
            Long taskId,
            String kind,
            String requirementId,
            String question,
            boolean required,
            String answerType,
            boolean reusableAllowed,
            List<ObservedControlContractService.Option> options,
            QuestionAssistanceService.Packet assistance,
            SourceReferenceService.Packet sources) {}

    public record Packet(
            Long applicationId,
            String company,
            String role,
            String state,
            List<Item> items,
            Long preparationApprovalId,
            List<String> errors,
            int totalQuestions,
            int completedQuestions,
            boolean questionsComplete,
            String continuationMessage,
            com.chengukargbo.careeros.generation.JobContextAcquisitionService.Result jobContext,
            boolean continuationAccepted,
            com.chengukargbo.careeros.writing.ApplicationCoverLetterSelectionService.Selection
                    coverLetter,
            List<String> remainingPreparationBlockers,
            PreparationNextBoundaryService.Boundary nextBoundary,
            ApplicationContinuationService.Decision continuation,
            HumanReviewService.CoverLetterStep coverLetterStep) {}

    public record Answer(
            Long taskId,
            String requirementId,
            String text,
            List<String> externalOptionIds,
            boolean reuse) {}

    public record Submit(List<Answer> answers) {}

    private final HumanReviewService reviews;
    private final ApplicationPreparationWorkflowService workflow;
    private final AtsPreparationPlanService plans;
    private final ObservedControlContractService controls;
    private final QuestionAssistanceService assistance;
    private final SourceReferenceService sources;
    private final PreparationApprovalService approvals;
    private final ObjectMapper json;
    private com.chengukargbo.careeros.generation.JobContextAcquisitionService jobContexts;
    private com.chengukargbo.careeros.batch.LocalAnswerBatchContinuationService continuation;
    private com.chengukargbo.careeros.writing.ApplicationCoverLetterSelectionService selections;
    private PreparationNextBoundaryService boundaries;
    private ApplicationContinuationService applicationContinuation;

    @org.springframework.beans.factory.annotation.Autowired
    void setApplicationContinuation(ApplicationContinuationService value) {
        applicationContinuation = value;
    }

    private QuestionReviewService questionReview;
    private FormObservationService observations;

    @org.springframework.beans.factory.annotation.Autowired
    void setObservations(FormObservationService value) {
        observations = value;
    }

    @org.springframework.beans.factory.annotation.Autowired
    void setQuestionReview(QuestionReviewService value) {
        questionReview = value;
    }

    @org.springframework.beans.factory.annotation.Autowired
    void setBoundaries(PreparationNextBoundaryService value) {
        boundaries = value;
    }

    @org.springframework.beans.factory.annotation.Autowired
    void setSelections(
            com.chengukargbo.careeros.writing.ApplicationCoverLetterSelectionService value) {
        selections = value;
    }

    @org.springframework.beans.factory.annotation.Autowired
    void setJobContexts(com.chengukargbo.careeros.generation.JobContextAcquisitionService value) {
        jobContexts = value;
    }

    @org.springframework.beans.factory.annotation.Autowired
    void setContinuation(
            com.chengukargbo.careeros.batch.LocalAnswerBatchContinuationService value) {
        continuation = value;
    }

    public NeedsYouPacketService(
            HumanReviewService reviews,
            ApplicationPreparationWorkflowService workflow,
            AtsPreparationPlanService plans,
            ObservedControlContractService controls,
            QuestionAssistanceService assistance,
            SourceReferenceService sources,
            PreparationApprovalService approvals,
            ObjectMapper json) {
        this.reviews = reviews;
        this.workflow = workflow;
        this.plans = plans;
        this.controls = controls;
        this.assistance = assistance;
        this.sources = sources;
        this.approvals = approvals;
        this.json = json;
    }

    @org.springframework.beans.factory.annotation.Autowired
    private AutomaticFormVerification formVerification;

    public Packet open(Long applicationId) {
        formVerification.requestOnOpen(applicationId);
        return reconcile(applicationId);
    }

    public synchronized Packet reconcile(Long applicationId) {
        if (jobContexts != null) {
            jobContexts.ensure(applicationId);
        }
        var before = reviews.writingTasks(applicationId);
        reviews.reconcileQueue(applicationId);
        String message = completeReviewedQuestions(applicationId);
        // A saved answer awaiting browser readback is not missing applicant information.
        // The existing continuation service preserves explicit pauses and expired authority.
        if (message == null && continuation != null && questionReview != null) {
            var reviewed = questionReview.get(applicationId);
            if (reviewed.unresolved() == 0 && reviewed.interactionRequired() > 0) {
                message =
                        continuation.resumeForApplication(
                                applicationId,
                                before.stream()
                                        .map(HumanReviewService.TaskView::batchId)
                                        .filter(Objects::nonNull)
                                        .distinct()
                                        .toList());
            }
        }

        if (message == null
                && continuation != null
                && workflow.get(applicationId).humanRequests().isEmpty()) {
            var remaining =
                    reviews.writingTasks(applicationId).stream()
                            .map(HumanReviewService.TaskView::id)
                            .collect(java.util.stream.Collectors.toSet());
            String fingerprint = plans.get(applicationId).snapshotFingerprint();
            var owners =
                    before.stream()
                            .filter(
                                    t ->
                                            t.category()
                                                            == com.chengukargbo.careeros.handoff
                                                                    .HumanActionRequest.Category
                                                                    .REVIEW_GENERATED_WRITTEN_RESPONSE
                                                    && t.externalControlId() != null
                                                    && !remaining.contains(t.id())
                                                    && reviews.currentFactResolution(
                                                            applicationId, t.id(), fingerprint))
                            .map(HumanReviewService.TaskView::batchId)
                            .filter(Objects::nonNull)
                            .distinct()
                            .toList();
            if (!owners.isEmpty()) {
                message = continuation.resumeForApplication(applicationId, owners);
            }
        }
        return packet(applicationId, List.of(), message);
    }

    private String completeReviewedQuestions(Long applicationId) {
        if (questionReview == null) {
            return null;
        }
        var questionTasks =
                reviews.writingTasks(applicationId).stream()
                        .filter(
                                task ->
                                        task.category()
                                                        == com.chengukargbo.careeros.handoff
                                                                .HumanActionRequest.Category
                                                                .REVIEW_GENERATED_WRITTEN_RESPONSE
                                                && task.externalControlId() != null)
                        .toList();
        if (questionTasks.isEmpty()) {
            return null;
        }
        var reviewed = questionReview.get(applicationId);
        var current = plans.get(applicationId);
        var run = workflow.get(applicationId);
        if (run.advanced() == null
                || !Objects.equals(current.snapshotId(), run.advanced().snapshotId())) {
            return null;
        }
        var owners = new LinkedHashSet<Long>();
        boolean completed = false;
        // Read durable tasks: the applicant projection can hide a just-completed question.
        for (var task : questionTasks) {
            String id = task.externalControlId();
            if (!Objects.equals(task.preparationSessionId(), run.advanced().sessionId())) {
                continue;
            }
            var answers =
                    reviewed.items().stream()
                            .filter(
                                    q ->
                                            id.equals(q.externalId())
                                                    && Set.of("APPROVED", "SKIPPED")
                                                            .contains(q.state()))
                            .toList();
            var items =
                    current.items().stream()
                            .filter(
                                    i ->
                                            id.equals(i.externalId())
                                                    && i.status()
                                                            == AtsPreparationPlanDtos.ItemStatus
                                                                    .READY)
                            .toList();
            if (answers.size() != 1 || items.size() != 1) {
                continue;
            }
            var binding = items.getFirst().selectionBinding();
            if (binding != null) {
                binding.validate();
                if (!id.equals(binding.canonicalId())
                        || !Objects.equals(current.snapshotFingerprint(), binding.formFingerprint())
                        || !answers.getFirst().fingerprint().equals(binding.questionFingerprint())
                        || !Objects.equals(
                                "SKIPPED".equals(answers.getFirst().state()),
                                "SKIP".equals(binding.disposition()))) {
                    continue;
                }
            } else {
                // Ordinary canonical questions use the same completion path. Recognition
                // resolves local work only; the owning batch still validates execution consent.
                var answer = answers.getFirst();
                var item = items.getFirst();
                if (observations == null
                        || !"APPROVED".equals(answer.state())
                        || !Set.of("TEXT", "NUMBER", "BOOLEAN", "SINGLE_SELECT")
                                .contains(item.inputType())
                        || !item.inputType().equals(answer.answerType().name())) {
                    continue;
                }
                if ("SINGLE_SELECT".equals(item.inputType())) {
                    var selected = controls.approvedSelection(applicationId, id, answer.answer());
                    if (selected == null
                            || !selected.available()
                            || !Objects.equals(selected.executableValue(), item.safeValue())) {
                        continue;
                    }
                } else if (!Objects.equals(item.safeValue(), answer.answer())) {
                    continue;
                }
                var exact =
                        observations.snapshotQuestions(applicationId, current.snapshotId()).stream()
                                .filter(
                                        q ->
                                                q.active()
                                                        && id.equals(q.externalQuestionId())
                                                        && q.fingerprint()
                                                                .equals(answer.fingerprint())
                                                        && q.answerType() == answer.answerType()
                                                        && q.required() == answer.required()
                                                        && q.questionText()
                                                                .equals(answer.questionText()))
                                .toList();
                if (exact.size() != 1) {
                    continue;
                }
            }
            reviews.resolveLocal(applicationId, task.id());
            completed = true;
            if (task.batchId() != null) {
                owners.add(task.batchId());
            }
        }
        if (!completed) {
            return null;
        }
        reviews.reconcileQueue(applicationId);
        if (continuation != null && workflow.get(applicationId).humanRequests().isEmpty()) {
            return continuation.resumeForApplication(applicationId, List.copyOf(owners));
        }
        return "Your answer is saved. CareerOS will check the remaining application requirements before continuing.";
    }

    public record CoverLetterChoice(Long taskId) {}

    public CoverLetterChoice chooseCoverLetter(Long applicationId, boolean skip) {
        return new CoverLetterChoice(reviews.chooseCoverLetter(applicationId, skip));
    }

    public Packet current(Long applicationId) {
        return packet(applicationId, List.of(), null, false);
    }

    public synchronized Packet submit(Long applicationId, Submit request) {
        List<String> errors = new ArrayList<>();
        if (boundaries != null) {
            var boundary = boundaries.get(applicationId);
            if (java.util.Set.of(
                            "APPLICATION_EXECUTION",
                            "MATERIAL_UPLOAD_AUTHORITY",
                            "PROVIDER_UPLOAD_PROCESSING",
                            "PROVIDER_UPLOAD_RECOVERY")
                    .contains(boundary.kind())) {
                return packet(
                        applicationId,
                        List.of(
                                "Preparation is already saved. Use the document-upload action to continue, or review the current upload outcome. Save & Continue does not grant employer upload permission."),
                        null,
                        false);
            }
        }
        List<Long> batchIds =
                java.util.stream.Stream.concat(
                                reviews.details(applicationId).stream(),
                                reviews.writingTasks(applicationId).stream())
                        .map(HumanReviewService.TaskView::batchId)
                        .filter(Objects::nonNull)
                        .distinct()
                        .toList();
        Map<String, HumanReviewService.TaskView> active = new LinkedHashMap<>();
        reviews.details(applicationId)
                .forEach(
                        task -> {
                            if (task.externalControlId() != null) {
                                active.put(task.externalControlId(), task);
                            }
                        });
        List<Answer> submitted = request.answers() == null ? List.of() : request.answers();
        for (Answer answer : submitted) {
            try {
                var task = active.get(answer.requirementId());
                if (task == null || !Objects.equals(task.id(), answer.taskId())) {
                    throw new BusinessValidationException("Needs You item is no longer current");
                }
                if ("HUMAN_COVER_LETTER_PDF".equals(answer.requirementId())) {
                    continue;
                }
                var control = controls.current(applicationId, answer.requirementId());
                String value = value(control, answer);
                var run = workflow.get(applicationId);
                var human =
                        run.humanRequests().stream()
                                .filter(item -> item.requirementId().equals(answer.requirementId()))
                                .findFirst()
                                .orElseThrow(
                                        () ->
                                                new BusinessValidationException(
                                                        "Needs You requirement is no longer unresolved"));
                if (answer.reuse() && !human.reusableAllowed()) {
                    throw new BusinessValidationException(
                            "This answer is application-specific and cannot be reused");
                }
                workflow.save(
                        applicationId,
                        new PreparationWorkflowDtos.SaveResponseRequest(
                                answer.requirementId(),
                                value,
                                answer.reuse()
                                        ? PreparationHumanResponse.Scope
                                                .REUSABLE_WITH_EXPLICIT_APPROVAL
                                        : PreparationHumanResponse.Scope.APPLICATION_ONLY,
                                true));
                reviews.resolveLocal(applicationId, answer.taskId());
            } catch (RuntimeException failure) {
                errors.add(answer.requirementId() + ": " + failure.getMessage());
            }
        }
        boolean preparationReady = false;
        if (errors.isEmpty()) {
            try {
                preparationReady = finalizeLocal(applicationId);
            } catch (RuntimeException failure) {
                errors.add(failure.getMessage());
            }
        }
        reviews.reconcileQueue(applicationId);
        String message = null;
        if (errors.isEmpty()
                && workflow.get(applicationId).humanRequests().isEmpty()
                && (!submitted.isEmpty() || preparationReady)
                && continuation != null) {
            try {
                message = continuation.resumeForApplication(applicationId, batchIds);
            } catch (RuntimeException failure) {
                errors.add(
                        "Preparation saved, but CareerOS could not confirm automatic continuation. Your saved work has not been lost.");
            }
        }
        if (message == null && errors.isEmpty()) {
            message =
                    "Preparation saved. Review the current preparation boundary below; upload and submission remain separately authorized.";
        }
        return packet(applicationId, List.copyOf(errors), message);
    }

    private boolean finalizeLocal(Long applicationId) {
        var plan = plans.get(applicationId);
        if (plan.items().stream().anyMatch(i -> i.externalId().startsWith("survey:"))) {
            return false;
        }
        if (!plan.summary().automationReady()) {
            return false;
        }
        var local =
                java.util.stream.Stream.concat(
                                reviews.details(applicationId).stream(),
                                reviews.writingTasks(applicationId).stream())
                        .distinct()
                        .filter(
                                task ->
                                        "HUMAN_COVER_LETTER_PDF".equals(task.externalControlId())
                                                || HumanReviewService.COVER_LETTER_WRITING_CONTROL
                                                        .equals(task.externalControlId())
                                                || HumanReviewService.RESUME_SELECTION_CONTROL
                                                        .equals(task.externalControlId()))
                        .toList();
        if (local.isEmpty()
                && approvals.status(applicationId).status()
                        == PreparationApprovalDtos.Status.CURRENT) {
            return false;
        }
        for (var task : local) {
            reviews.resolveLocal(applicationId, task.id());
        }
        String hash = approvals.currentPlanHash(applicationId);
        approvals.approve(applicationId, new PreparationApprovalDtos.ApproveRequest(hash, true));
        return true;
    }

    private Packet packet(Long applicationId, List<String> errors, String continuationMessage) {
        return packet(applicationId, errors, continuationMessage, true);
    }

    private Packet packet(
            Long applicationId,
            List<String> errors,
            String continuationMessage,
            boolean acquireContext) {
        var run = workflow.get(applicationId);
        List<Item> items = new ArrayList<>();
        // Before any observation there is no approval plan or question contract to project.
        if (run.advanced() == null
                && run.state() == PreparationWorkflowDtos.WorkflowState.PREPARATION_NOT_STARTED) {
            return new Packet(
                    applicationId,
                    run.company(),
                    run.role(),
                    run.state().name(),
                    List.of(),
                    null,
                    errors,
                    0,
                    0,
                    false,
                    "The employer form has not been identified. Return to the application editor to check progress and available retry options.",
                    null,
                    false,
                    selections == null
                            ? null
                            : selections.current(
                                    applicationId,
                                    "application/pdf",
                                    com.chengukargbo.careeros.materials.HumanCoverLetterService
                                            .MAXIMUM_BYTES),
                    List.of(),
                    null,
                    null,
                    new HumanReviewService.CoverLetterStep("UNKNOWN", false, false));
        }

        if (continuationMessage == null
                && java.util.stream.Stream.concat(
                                run.humanRequests().stream(), run.optionalRequests().stream())
                        .anyMatch(r -> r.requirementId().startsWith("survey:"))) {
            continuationMessage =
                    "Review employer survey answers in Application questions. CareerOS can continue only with a verified control and current application authorization.";
        }
        Map<String, PreparationWorkflowDtos.HumanRequest> requests = new LinkedHashMap<>();
        run.humanRequests().forEach(item -> requests.put(item.requirementId(), item));
        run.optionalRequests().forEach(item -> requests.put(item.requirementId(), item));
        for (var task : reviews.details(applicationId)) {
            String id = task.externalControlId();
            if (id == null) {
                continue;
            }
            if (HumanReviewService.RESUME_SELECTION_CONTROL.equals(id)) {
                continue;
            }
            if (HumanReviewService.UPLOAD_AUTHORITY_CONTROL.equals(id)) {
                continue;
            }
            if ("HUMAN_COVER_LETTER_PDF".equals(id)
                    || HumanReviewService.COVER_LETTER_WRITING_CONTROL.equals(id)) {
                items.add(
                        new Item(
                                task.id(),
                                "LOCAL_MATERIAL",
                                id,
                                task.explanation(),
                                true,
                                "PDF",
                                false,
                                List.of(),
                                null,
                                null));
                continue;
            }
            var request = requests.get(id);
            if (id.startsWith("survey:")) {
                continue;
            }
            if (request == null || id.startsWith("NARRATIVE:")) {
                continue;
            }
            var control = controls.current(applicationId, id);
            QuestionAssistanceService.Packet help =
                    "TEXT".equals(control.answerType())
                            ? assistance.get(applicationId, task.id())
                            : null;
            SourceReferenceService.Packet refs = sources.get(applicationId, task.id());
            boolean employerContext =
                    SourceReferenceService.requiresEmployerContext(request.question());
            if (employerContext
                    && refs.references().stream()
                            .noneMatch(
                                    ref ->
                                            ref.kind().startsWith("COMPANY_")
                                                    || ref.kind().startsWith("JOB_"))) {
                throw new BusinessValidationException(
                        "Authoritative employer or job support is unavailable for "
                                + request.question());
            }
            items.add(
                    new Item(
                            task.id(),
                            help != null
                                            && help.mode()
                                                    == QuestionAssistanceService.Mode
                                                            .HUMAN_ONLY_NO_AI_ASSISTANCE
                                    ? "HUMAN_ONLY_NARRATIVE"
                                    : "APPLICANT_QUESTION",
                            id,
                            request.question().matches("(?:name|id):.*")
                                    ? "Question text could not be identified."
                                    : request.question(),
                            request.required(),
                            control.answerType(),
                            request.reusableAllowed(),
                            control.options(),
                            help,
                            refs));
        }
        items.sort(
                Comparator.comparing(
                        item ->
                                item.kind().equals("LOCAL_MATERIAL")
                                        ? Integer.MAX_VALUE
                                        : controls.current(applicationId, item.requirementId())
                                                .displayOrder()));
        var approval = approvals.status(applicationId);
        String state =
                approval.status() == PreparationApprovalDtos.Status.CURRENT
                        ? "READY_FOR_PROVIDER_PREPARATION"
                        : run.state().name();
        var progress =
                reviews.localProgress(
                        applicationId, run.advanced() == null ? null : run.advanced().sessionId());
        int unresolved =
                (int) items.stream().filter(item -> !"LOCAL_MATERIAL".equals(item.kind())).count();
        int total = progress == null || progress.total() == 0 ? unresolved : progress.total(),
                completed = progress == null ? 0 : progress.completed();
        var review = questionReview == null ? null : questionReview.get(applicationId);
        if (review != null && !review.items().isEmpty()) {
            total = review.items().size();
            completed = review.approved();
        }
        var selected =
                selections == null
                        ? null
                        : selections.current(
                                applicationId,
                                "application/pdf",
                                com.chengukargbo.careeros.materials.HumanCoverLetterService
                                        .MAXIMUM_BYTES);
        var plan = selections == null ? null : plans.get(applicationId);
        return new Packet(
                applicationId,
                run.company(),
                run.role(),
                state,
                List.copyOf(items),
                approval.approvalId(),
                errors,
                total,
                completed,
                review != null && !review.items().isEmpty()
                        ? review.items().stream()
                                .noneMatch(i -> i.required() && !"APPROVED".equals(i.state()))
                        : run.humanRequests().isEmpty(),
                continuationMessage,
                jobContexts == null
                        ? null
                        : acquireContext
                                ? jobContexts.ensure(applicationId)
                                : jobContexts.current(applicationId),
                errors.isEmpty()
                        && continuationMessage != null
                        && continuationMessage.contains("CareerOS resumed your batch"),
                selected,
                plan == null ? List.of() : plan.summary().blockers(),
                boundaries == null ? null : boundaries.project(applicationId),
                applicationContinuation == null ? null : applicationContinuation.get(applicationId),
                reviews.coverLetterStep(applicationId, plan));
    }

    private String value(ObservedControlContractService.Control control, Answer answer) {
        String type = control.answerType();
        if ("TEXT".equals(type) || "NUMBER".equals(type)) {
            String value = Objects.toString(answer.text(), "").trim();
            if (control.required() && value.isBlank()) {
                throw new BusinessValidationException("Answer is required");
            }
            if ("NUMBER".equals(type) && !value.isBlank()) {
                try {
                    new java.math.BigDecimal(value);
                } catch (NumberFormatException invalid) {
                    throw new BusinessValidationException(
                            "This provider question requires a number. Please supply the truthful requested measure; narrative experience cannot be converted into a verified duration.");
                }
            }
            return value;
        }
        List<String> ids = Objects.requireNonNullElse(answer.externalOptionIds(), List.of());
        if (control.required() && ids.isEmpty()) {
            throw new BusinessValidationException("Select an answer");
        }
        if (("BOOLEAN".equals(type) || "SINGLE_SELECT".equals(type)) && ids.size() != 1) {
            throw new BusinessValidationException("Select exactly one answer");
        }
        var selected =
                ids.stream()
                        .map(
                                id ->
                                        control.options().stream()
                                                .filter(
                                                        option ->
                                                                option.externalOptionId()
                                                                        .equals(id))
                                                .findFirst()
                                                .orElseThrow(
                                                        () ->
                                                                new BusinessValidationException(
                                                                        "Selected option does not match the observation")))
                        .toList();
        try {
            if ("MULTI_SELECT".equals(type)) {
                return json.writeValueAsString(
                        selected.stream()
                                .map(
                                        option ->
                                                Map.of(
                                                        "externalOptionId",
                                                        option.externalOptionId(),
                                                        "value",
                                                        option.providerValue()))
                                .toList());
            }
            var option = selected.getFirst();
            if ("BOOLEAN".equals(type)) {
                if (!Set.of("true", "false").contains(option.externalOptionId())) {
                    throw new BusinessValidationException("Boolean option identity is unsupported");
                }
                return option.externalOptionId();
            }
            return json.writeValueAsString(
                    Map.of(
                            "externalOptionId",
                            option.externalOptionId(),
                            "value",
                            option.providerValue()));
        } catch (Exception failure) {
            throw new BusinessValidationException("Selected answer could not be preserved");
        }
    }
}

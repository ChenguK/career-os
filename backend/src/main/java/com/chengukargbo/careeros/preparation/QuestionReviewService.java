package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.questions.*;
import com.chengukargbo.careeros.questions.QuestionEnums.*;

import jakarta.validation.constraints.*;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/** Local projection of the current observed questions. Reading never creates answers or authority. */
@Service
@Transactional
public class QuestionReviewService {
    public record Choice(String value, String label) {}

    public record Item(
            String externalId,
            String fingerprint,
            Long questionId,
            String questionText,
            AnswerType answerType,
            boolean required,
            QuestionContext context,
            List<Choice> options,
            String state,
            String answer,
            String reason,
            boolean employerSelectionRequired,
            String referenceAnswer) {
        @com.fasterxml.jackson.annotation.JsonProperty
        public String factualAnswerType() {
            return (context == null
                                    || context.classification()
                                            == QuestionContext.FormClassification.APPLICATION)
                            && Set.of(AnswerType.BOOLEAN, AnswerType.SINGLE_SELECT)
                                    .contains(answerType)
                            && ApplicantFactSemanticResolver.factualBoolean(questionText)
                    ? "BOOLEAN"
                    : answerType.name();
        }

        public Item(
                String externalId,
                String fingerprint,
                Long questionId,
                String text,
                AnswerType type,
                boolean required,
                QuestionContext context,
                List<Choice> options,
                String state,
                String answer,
                String reason) {
            this(
                    externalId,
                    fingerprint,
                    questionId,
                    text,
                    type,
                    required,
                    context,
                    options,
                    state,
                    answer,
                    reason,
                    false,
                    null);
        }
    }

    public record Packet(
            Long applicationId,
            String company,
            String role,
            List<Item> items,
            int approved,
            int skipped,
            int unresolved,
            boolean historicalUncertain,
            int automaticallyResolved) {
        @com.fasterxml.jackson.annotation.JsonProperty
        public int interactionRequired() {
            return (int)
                    items.stream().filter(i -> "INTERACTION_REQUIRED".equals(i.state())).count();
        }

        public Packet(
                Long applicationId,
                String company,
                String role,
                List<Item> items,
                int approved,
                int skipped,
                int unresolved,
                boolean historicalUncertain) {
            this(
                    applicationId,
                    company,
                    role,
                    items,
                    approved,
                    skipped,
                    unresolved,
                    historicalUncertain,
                    0);
        }
    }

    public record Write(
            @NotBlank @Size(max = 200) String externalId,
            @NotBlank @Pattern(regexp = "[0-9a-f]{64}") String expectedFingerprint,
            @Size(max = 10000) String answer) {}

    private ApplicantFactResolutionService facts;
    private com.chengukargbo.careeros.intelligence.ApplicantKnowledgeService knowledge;
    private com.chengukargbo.careeros.questions.QuestionAnswerHistoryService answerHistory;

    @org.springframework.beans.factory.annotation.Autowired
    void clarificationHistory(
            com.chengukargbo.careeros.intelligence.ApplicantKnowledgeService knowledge,
            com.chengukargbo.careeros.questions.QuestionAnswerHistoryService history) {
        this.knowledge = knowledge;
        this.answerHistory = history;
    }

    @org.springframework.beans.factory.annotation.Autowired
    void facts(ApplicantFactResolutionService value) {
        facts = value;
    }

    private final FormObservationSnapshotRepository snapshots;
    private final ObservedQuestionRepository observed;
    private final QuestionQueueService queue;
    private final AtsPreparationPlanService plans;
    private final JdbcTemplate jdbc;
    private final com.chengukargbo.careeros.applications.ApplicationRepository applications;

    public QuestionReviewService(
            FormObservationSnapshotRepository s,
            ObservedQuestionRepository o,
            QuestionQueueService q,
            AtsPreparationPlanService p,
            JdbcTemplate j,
            com.chengukargbo.careeros.applications.ApplicationRepository a) {
        snapshots = s;
        observed = o;
        queue = q;
        plans = p;
        jdbc = j;
        applications = a;
    }

    @Transactional(readOnly = true)
    public Packet get(Long app) {
        var available = snapshots.findFirstByFormTargetApplicationIdOrderBySequenceNumberDesc(app);
        if (available.isEmpty()) {
            var job =
                    applications
                            .findById(app)
                            .orElseThrow(() -> error("Application is unavailable."))
                            .getJobOpportunity();
            return new Packet(
                    app,
                    job.getCompany() == null ? null : job.getCompany().getName(),
                    job.getPositionTitle(),
                    List.of(),
                    0,
                    0,
                    0,
                    false);
        }
        var snapshot = available.get();
        var owned = queue.all(app);
        var plan = plans.get(app);
        List<Item> items = new ArrayList<>();
        int automaticallyResolved = 0;
        for (var q :
                observed.findBySnapshotIdOrderByDisplayOrderAscExternalQuestionIdAsc(
                        snapshot.getId())) {
            if (!q.isActive()) {
                continue;
            }
            var saved =
                    owned.stream()
                            .filter(
                                    a ->
                                            Objects.equals(
                                                    a.externalQuestionKey(),
                                                    q.getExternalQuestionId()))
                            .findFirst()
                            .orElse(null);
            var planned =
                    plan.items().stream()
                            .filter(
                                    i ->
                                            i.kind() == AtsPreparationPlanDtos.ItemKind.QUESTION
                                                    && i.externalId()
                                                            .equals(q.getExternalQuestionId()))
                            .findFirst()
                            .orElse(null);
            boolean survey = q.getContext() != null && q.getContext().survey();
            boolean knownControlPending =
                    facts != null
                            && facts.knownAnswerAwaitingControl(app, q.getExternalQuestionId());
            // An unresolved queue row is not a reason to ask for an unchanged verified
            // profile fact again. Preserve explicit answers, drafts, sensitive items and blocks.
            if (!survey
                    && (q.getContext() == null
                            || q.getContext().classification()
                                    == QuestionContext.FormClassification.APPLICATION)
                    && planned != null
                    && planned.status() == AtsPreparationPlanDtos.ItemStatus.READY
                    && planned.authoritySource() != null
                    && Set.of(
                                    "VERIFIED_APPLICANT_PROFILE",
                                    "DERIVED_VERIFIED_VALUE",
                                    "VERIFIED_RESUME",
                                    "VERIFIED_APPLICANT_KNOWLEDGE",
                                    "APPROVED_ANSWER")
                            .contains(planned.authoritySource())
                    && (saved == null
                            || Objects.equals(
                                            saved.observedFingerprint(), q.getQuestionFingerprint())
                                    && saved.status() != Status.BLOCKED
                                    && saved.classification() != Classification.SENSITIVE
                                    && saved.approvedAnswer() == null
                                    && (saved.proposedAnswer() == null
                                            || saved.status() == Status.NEEDS_REVIEW
                                                    && saved.approvedAnswerId() != null
                                                    && saved.approvedAnswerId() > 0
                                                    && saved.answeredAt() == null))) {
                automaticallyResolved++;
                continue;
            }
            // Keep reviewed items in the sequence, including approved/skipped work, without pulling
            // in profile fields.
            if (!survey
                    && (saved == null || saved.observedFingerprint() == null)
                    && (!q.isRequired()
                            || planned == null
                            || planned.status() == AtsPreparationPlanDtos.ItemStatus.READY)) {
                continue;
            }
            String state = "UNANSWERED", answer = null;
            boolean current =
                    saved != null
                            && Objects.equals(
                                    saved.observedFingerprint(), q.getQuestionFingerprint());
            if (saved != null) {
                if (saved.status() == Status.BLOCKED
                        || q.getContext() != null
                                && q.getContext().classification()
                                        == QuestionContext.FormClassification.UNKNOWN) {
                    state = "BLOCKED";
                } else if (!current) {
                    state = "CHANGED";
                } else if (saved.status() == Status.APPROVED
                        && facts != null
                        && facts.staleExperienceAnswer(app, q, saved.approvedAnswer())) {
                    state = "CHANGED";
                    answer = saved.approvedAnswer();
                } else if (saved.status() == Status.APPROVED) {
                    answer = QuestionReviewValues.valid(q, saved.approvedAnswer(), true);
                    state = answer == null ? "CHANGED" : "APPROVED";
                } else if (queue.reviewSkipped(saved.id(), q.getQuestionFingerprint())) {
                    state = "SKIPPED";
                    answer = QuestionReviewValues.valid(q, saved.proposedAnswer(), false);
                } else if (saved.proposedAnswer() != null) {
                    answer = QuestionReviewValues.valid(q, saved.proposedAnswer(), false);
                    state = answer == null ? "CHANGED" : "DRAFT";
                }
            }
            if (q.getQuestionText().matches("(?:name|id):.*") && state.equals("UNANSWERED")) {
                state = "BLOCKED";
            }
            boolean structured =
                    q.getFieldEvidence() != null
                            && q.getFieldEvidence().requiresStructuredSelection();
            boolean pendingControl =
                    knownControlPending
                            || structured
                                    && ("APPROVED".equals(state)
                                            || "UNANSWERED".equals(state)
                                                    && facts != null
                                                    && facts.referenceValue(q) != null);
            if (pendingControl) {
                state = "INTERACTION_REQUIRED";
            }
            items.add(
                    new Item(
                            q.getExternalQuestionId(),
                            q.getQuestionFingerprint(),
                            saved == null ? null : saved.id(),
                            displayQuestion(q.getQuestionText()),
                            q.getAnswerType(),
                            q.isRequired(),
                            q.getContext(),
                            q.getOptions().stream()
                                    .filter(ObservedOption::isActive)
                                    .map(o -> new Choice(o.getOptionValue(), o.getOptionLabel()))
                                    .toList(),
                            state,
                            answer,
                            pendingControl
                                    ? "Your saved information answers this question. CareerOS still needs to discover or verify the employer's selection control."
                                    : planned == null
                                            ? "Review the current employer question."
                                            : planned.explanation(),
                            pendingControl,
                            pendingControl && answer != null
                                    ? answer
                                    : facts == null ? null : facts.referenceValue(q)));
        }
        items.sort(Comparator.comparing(i -> "INTERACTION_REQUIRED".equals(i.state())));
        var job = snapshot.getFormTarget().getApplication().getJobOpportunity();
        int approved = (int) items.stream().filter(i -> i.state().equals("APPROVED")).count(),
                skipped = (int) items.stream().filter(i -> i.state().equals("SKIPPED")).count();
        boolean uncertain =
                Boolean.TRUE.equals(
                        jdbc.queryForObject(
                                "select exists(select 1 from provider_upload_operations where application_id=? and state='INDETERMINATE')",
                                Boolean.class,
                                app));
        return new Packet(
                app,
                job.getCompany() == null ? null : job.getCompany().getName(),
                job.getPositionTitle(),
                List.copyOf(items),
                approved,
                skipped,
                (int)
                        items.stream()
                                .filter(
                                        i ->
                                                !Set.of(
                                                                "APPROVED",
                                                                "SKIPPED",
                                                                "INTERACTION_REQUIRED")
                                                        .contains(i.state()))
                                .count(),
                uncertain,
                automaticallyResolved);
    }

    public QuestionDtos.QuestionResponse save(Long app, Write request) {
        lock(app);
        var q = current(app, request);
        String value = QuestionReviewValues.valid(q, request.answer(), false);
        if (value == null) {
            throw error("Choose an answer matching the current employer control and choices.");
        }
        var item = adopt(app, q);
        requireAvailable(item);
        if ((item.status() == Status.APPROVED || item.status() == Status.ANSWERED)
                && Objects.equals(
                        QuestionReviewValues.valid(
                                q,
                                item.status() == Status.APPROVED
                                        ? item.approvedAnswer()
                                        : item.proposedAnswer(),
                                item.status() == Status.APPROVED),
                        value)) {
            return item;
        }
        return queue.answer(item.id(), value, q.getQuestionFingerprint());
    }

    public QuestionDtos.QuestionResponse approve(Long app, Write request) {
        lock(app);
        var q = current(app, request);
        var item =
                queue.all(app).stream()
                        .filter(
                                a ->
                                        Objects.equals(
                                                a.externalQuestionKey(), q.getExternalQuestionId()))
                        .findFirst()
                        .orElseThrow(() -> error("Save this answer before approving it."));
        requireAvailable(item);
        if (!Objects.equals(item.observedFingerprint(), q.getQuestionFingerprint())
                || QuestionReviewValues.valid(q, request.answer(), false) == null
                || !Objects.equals(
                        QuestionReviewValues.valid(
                                q, item.proposedAnswer(), item.status() == Status.APPROVED),
                        QuestionReviewValues.valid(q, request.answer(), false))) {
            throw error("The saved answer or question version changed. Reload this question.");
        }
        var approved = queue.approve(item.id(), q.getQuestionFingerprint());
        if (knowledge != null && answerHistory != null) {
            for (var fact : knowledge.history()) {
                var experience = fact.meaning().experience();
                if (fact.disposition().equals("APPROVED")
                        && experience != null
                        && Objects.equals(experience.applicationId(), app)
                        && Objects.equals(
                                experience.externalQuestionId(), q.getExternalQuestionId())
                        && Objects.equals(
                                experience.questionFingerprint(), q.getQuestionFingerprint())
                        && Objects.equals(
                                experience.approvedAnswerHash(),
                                PreparationAuthorityService.answerHash(request.answer()))) {
                    answerHistory.bindKnowledge(
                            app,
                            request.externalId(),
                            fact.id(),
                            request.expectedFingerprint(),
                            experience.approvedAnswerHash());
                }
            }
        }
        return approved;
    }

    public Packet skip(Long app, Write request) {
        lock(app);
        var q = current(app, request);
        if (q.isRequired()) {
            throw error("Required questions cannot be skipped.");
        }
        var item = adopt(app, q);
        requireAvailable(item);
        queue.skipReview(item.id(), q.getQuestionFingerprint());
        return get(app);
    }

    private QuestionDtos.QuestionResponse adopt(Long app, ObservedQuestion q) {
        var saved =
                queue.all(app).stream()
                        .filter(
                                a ->
                                        Objects.equals(
                                                a.externalQuestionKey(), q.getExternalQuestionId()))
                        .findFirst()
                        .orElse(null);
        if (saved != null
                && Objects.equals(saved.observedFingerprint(), q.getQuestionFingerprint())) {
            return saved;
        }
        return queue.reconcileObserved(
                app,
                q,
                null,
                q.getContext() != null && q.getContext().survey()
                        ? Classification.SENSITIVE
                        : saved == null ? Classification.CONTEXTUAL : saved.classification(),
                false);
    }

    private ObservedQuestion current(Long app, Write request) {
        var s = snapshot(app);
        var q =
                observed
                        .findBySnapshotIdOrderByDisplayOrderAscExternalQuestionIdAsc(s.getId())
                        .stream()
                        .filter(ObservedQuestion::isActive)
                        .filter(v -> v.getExternalQuestionId().equals(request.externalId()))
                        .findFirst()
                        .orElseThrow(
                                () ->
                                        error(
                                                "This question is no longer active. Reload the review."));
        if (!q.getQuestionFingerprint().equals(request.expectedFingerprint())) {
            throw error("The question version changed. Reload and review this question.");
        }
        if (q.getContext() != null) {
            try {
                q.getContext().validate();
            } catch (IllegalArgumentException e) {
                throw error("This question classification is unsupported.");
            }
        }
        return q;
    }

    private FormObservationSnapshot snapshot(Long app) {
        return snapshots
                .findFirstByFormTargetApplicationIdOrderBySequenceNumberDesc(app)
                .orElseThrow(() -> error("No inspected question scope is available."));
    }

    private void requireAvailable(QuestionDtos.QuestionResponse item) {
        if (item.status() == Status.BLOCKED) {
            throw error("This question is blocked. Resolve its review status before answering.");
        }
    }

    private void lock(Long app) {
        jdbc.queryForList("select id from applications where id=? for update", app);
    }

    private String displayQuestion(String text) {
        return text == null || text.matches("(?:name|id):.*")
                ? "Question text could not be identified."
                : text;
    }

    private BusinessValidationException error(String message) {
        return new BusinessValidationException(message);
    }
}

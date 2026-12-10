package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.humanreview.QuestionAssistanceService;
import com.chengukargbo.careeros.intelligence.*;
import com.chengukargbo.careeros.intelligence.ApplicantKnowledgeService.*;
import com.chengukargbo.careeros.narratives.ApplicationWritingPolicyService;
import com.chengukargbo.careeros.questions.QuestionEnums.*;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

/** Clarifies applicant information inside the existing question workflow. No browser authority. */
@Service
@Transactional
public class ApplicantClarificationService {
    public enum Kind {
        ANSWER_KNOWN,
        MISSING_FACT,
        WRITTEN_EXPLANATION,
        APPLICANT_DECISION,
        EXPLICIT_DISCLOSURE,
        BROWSER_INTERACTION,
        UNCLEAR,
        HUMAN_AUTHORED
    }

    public record Engagement(Long id, String description) {}

    public record Decision(
            Kind kind,
            String topic,
            String prompt,
            List<String> known,
            List<String> missing,
            boolean narrative,
            boolean aiAllowed,
            boolean writingAvailable,
            String parentQuestionId,
            Long knowledgeId,
            Experience experience,
            List<Engagement> engagements,
            ExperienceSummary summary,
            Handling handling) {
        public Decision(
                Kind kind,
                String topic,
                String prompt,
                List<String> known,
                List<String> missing,
                boolean narrative,
                boolean aiAllowed,
                boolean writingAvailable,
                String parent,
                Long knowledge,
                Experience experience,
                List<Engagement> engagements,
                ExperienceSummary summary) {
            this(
                    kind,
                    topic,
                    prompt,
                    known,
                    missing,
                    narrative,
                    aiAllowed,
                    writingAvailable,
                    parent,
                    knowledge,
                    experience,
                    engagements,
                    summary,
                    null);
        }

        public Decision(
                Kind kind,
                String topic,
                String prompt,
                List<String> known,
                List<String> missing,
                boolean narrative,
                boolean aiAllowed,
                boolean writingAvailable,
                String parent,
                Long knowledge,
                Experience experience,
                List<Engagement> engagements) {
            this(
                    kind,
                    topic,
                    prompt,
                    known,
                    missing,
                    narrative,
                    aiAllowed,
                    writingAvailable,
                    parent,
                    knowledge,
                    experience,
                    engagements,
                    null);
        }
    }

    public record SavedTestimony(
            Long id, String topic, String statement, String context, boolean reusable) {}

    public record Handling(
            String format,
            String prompt,
            List<String> known,
            String savedDraft,
            Long proposedFactId,
            String savedNotes,
            boolean writingEligible,
            String message,
            boolean contextAvailable,
            List<WritingIntelligenceProvider.Evidence> references,
            WritingIntelligenceStepService.AnswerProgress writingProgress,
            List<AnswerStyle> answerStyles,
            AnswerStyle recommendedStyle,
            boolean hasVerifiedDraft,
            String savedStyle,
            AnswerStyle selectedStyle,
            String factualAnswer,
            List<SavedTestimony> savedTestimony) {}

    public record GeneralInput(
            String externalId,
            String expectedFingerprint,
            String notes,
            Boolean generate,
            Boolean fresh,
            String style,
            Boolean rewrite,
            String previousAnswer) {
        public GeneralInput(
                String id, String fingerprint, String notes, Boolean generate, Boolean fresh) {
            this(id, fingerprint, notes, generate, fresh, null, null, null);
        }

        public GeneralInput(String id, String fingerprint, String notes, Boolean generate) {
            this(id, fingerprint, notes, generate, null);
        }

        public GeneralInput(String externalId, String expectedFingerprint, String notes) {
            this(externalId, expectedFingerprint, notes, null, null);
        }
    }

    private com.chengukargbo.careeros.generation.JobContextAcquisitionService jobContexts;

    @org.springframework.beans.factory.annotation.Autowired
    void jobContexts(com.chengukargbo.careeros.generation.JobContextAcquisitionService value) {
        jobContexts = value;
    }

    public record ExperienceSummary(
            String requestedCategory,
            String requestedValue,
            String format,
            List<WritingIntelligenceProvider.Evidence> supporting,
            boolean narrativeAvailable,
            String explanation) {}

    public record ContextDraft(
            String externalId,
            String expectedFingerprint,
            Boolean fresh,
            String style,
            Boolean rewrite,
            String previousAnswer) {
        public ContextDraft(String id, String fingerprint, Boolean fresh) {
            this(id, fingerprint, fresh, null, null, null);
        }

        public ContextDraft(String id, String fingerprint) {
            this(id, fingerprint, null);
        }
    }

    private org.springframework.jdbc.core.JdbcTemplate jdbc;

    @org.springframework.beans.factory.annotation.Autowired
    void jdbc(org.springframework.jdbc.core.JdbcTemplate value) {
        jdbc = value;
    }

    public record Input(
            String externalId,
            String expectedFingerprint,
            BigDecimal duration,
            String unit,
            boolean approximate,
            ExperienceContext context,
            String organization,
            String workDescription,
            LocalDate startDate,
            LocalDate endDate,
            String scope,
            Long engagementRevisionId,
            Long parentRevisionId,
            Boolean generate,
            Boolean fresh,
            String style,
            Boolean rewrite,
            String previousAnswer) {
        public Input(
                String id,
                String fingerprint,
                BigDecimal duration,
                String unit,
                boolean approximate,
                ExperienceContext context,
                String organization,
                String work,
                LocalDate start,
                LocalDate end,
                String scope,
                Long engagement,
                Long parent,
                Boolean generate,
                Boolean fresh) {
            this(
                    id,
                    fingerprint,
                    duration,
                    unit,
                    approximate,
                    context,
                    organization,
                    work,
                    start,
                    end,
                    scope,
                    engagement,
                    parent,
                    generate,
                    fresh,
                    null,
                    null,
                    null);
        }

        public Input(
                String id,
                String fingerprint,
                BigDecimal duration,
                String unit,
                boolean approximate,
                ExperienceContext context,
                String organization,
                String work,
                LocalDate start,
                LocalDate end,
                String scope,
                Long engagement,
                Long parent,
                Boolean generate) {
            this(
                    id,
                    fingerprint,
                    duration,
                    unit,
                    approximate,
                    context,
                    organization,
                    work,
                    start,
                    end,
                    scope,
                    engagement,
                    parent,
                    generate,
                    null);
        }

        public Input(
                String externalId,
                String expectedFingerprint,
                BigDecimal duration,
                String unit,
                boolean approximate,
                ExperienceContext context,
                String organization,
                String workDescription,
                LocalDate startDate,
                LocalDate endDate,
                String scope,
                Long engagementRevisionId,
                Long parentRevisionId) {
            this(
                    externalId,
                    expectedFingerprint,
                    duration,
                    unit,
                    approximate,
                    context,
                    organization,
                    workDescription,
                    startDate,
                    endDate,
                    scope,
                    engagementRevisionId,
                    parentRevisionId,
                    null);
        }
    }

    public record Suggested(
            Long knowledgeId,
            String text,
            String message,
            boolean generated,
            String provider,
            String model,
            boolean requiresFactConfirmation,
            String failureCategory,
            boolean retryable,
            String writingState,
            java.time.OffsetDateTime retryAt) {
        public Suggested(
                Long id,
                String text,
                String message,
                boolean generated,
                String provider,
                String model,
                boolean confirm,
                String category,
                boolean retryable) {
            this(
                    id,
                    text,
                    message,
                    generated,
                    provider,
                    model,
                    confirm,
                    category,
                    retryable,
                    generated ? "VERIFIED" : null,
                    null);
        }

        public Suggested(
                Long id,
                String text,
                String message,
                boolean generated,
                String provider,
                String model,
                boolean confirm) {
            this(id, text, message, generated, provider, model, confirm, null, false);
        }

        public Suggested(
                Long id,
                String text,
                String message,
                boolean generated,
                String provider,
                String model) {
            this(id, text, message, generated, provider, model, true);
        }
    }

    public record Confirmation(
            String externalId,
            String expectedFingerprint,
            Long knowledgeId,
            String answer,
            boolean factsConfirmed,
            Boolean deferApproval) {
        public Confirmation(
                String externalId,
                String expectedFingerprint,
                Long knowledgeId,
                String answer,
                boolean factsConfirmed) {
            this(externalId, expectedFingerprint, knowledgeId, answer, factsConfirmed, false);
        }
    }

    public record TestimonyInput(
            String externalId,
            String expectedFingerprint,
            String topic,
            String statement,
            ExperienceContext context,
            boolean reusable,
            boolean confirmed,
            Long parentRevisionId) {}

    /** Explicit applicant testimony. No résumé match, AI interpretation or duration inference. */
    public View confirmTestimony(Long app, TestimonyInput input) {
        requireActive(app);
        var q = current(app, input.externalId(), input.expectedFingerprint());
        if (!input.confirmed()
                || input.context() == null
                || input.context() == ExperienceContext.UNVERIFIED_RESUME_INFERENCE) {
            throw error("Confirm your description and its experience context.");
        }
        if (input.statement() == null
                || input.statement().isBlank()
                || input.statement().length() > 1500
                || input.topic() == null
                || input.topic().isBlank()) {
            throw error(
                    "Enter a skill or responsibility and a description of up to 1,500 characters.");
        }
        var contexts =
                new ArrayList<String>(
                        List.of(
                                "APPLICANT_TESTIMONY",
                                "ORIGIN_APPLICATION:" + app,
                                "CONTEXT:" + input.context().name()));
        if (input.reusable()) {
            contexts.add("GLOBAL");
        } else {
            contexts.addAll(
                    List.of("APPLICATION:" + app, "QUESTION:" + q.getQuestionFingerprint()));
        }
        jdbc.queryForList(
                "select pg_advisory_xact_lock(19520, hashtext(?))",
                input.topic().strip().toLowerCase(Locale.ROOT));
        var active = knowledge.approvedFor(input.topic());
        var unchanged =
                active.stream()
                        .filter(
                                v ->
                                        v.kind().equals("SKILL")
                                                && v.originalLanguage()
                                                        .strip()
                                                        .equals(input.statement().strip())
                                                && testimonyScope(v)
                                                        .equals(testimonyScope(contexts))
                                                && (input.parentRevisionId() == null
                                                        || v.id().equals(input.parentRevisionId())
                                                        || input.parentRevisionId()
                                                                .equals(v.parentRevisionId())))
                        .findFirst();
        if (unchanged.isPresent()) {
            return unchanged.get();
        }
        if (input.parentRevisionId() != null) {
            var prior =
                    knowledge.history().stream()
                            .filter(v -> v.id().equals(input.parentRevisionId()))
                            .findFirst()
                            .orElseThrow(() -> error("This saved experience is unavailable."));
            if (prior.meaning().usageContexts().stream()
                    .anyMatch(
                            v ->
                                    v.startsWith("QUESTION:")
                                            && !v.equals(
                                                    "QUESTION:" + q.getQuestionFingerprint()))) {
                throw error("This correction belongs to another question version.");
            }
            if (prior.meaning().usageContexts().contains("GLOBAL") && !input.reusable()) {
                throw error(
                        "A reusable correction must explicitly retain future-use scope. You can add a separate question-only description instead.");
            }
            if (!prior.meaning().usageContexts().contains("APPLICANT_TESTIMONY")
                    || active.stream().noneMatch(v -> v.id().equals(prior.id()))
                    || prior.meaning().experience() != null) {
                throw error(
                        "Correct the saved duration through its existing experience clarification, keeping duration and context separate.");
            }
            if (!prior.meaning().usageContexts().contains("GLOBAL")
                    && !prior.meaning().usageContexts().contains("APPLICATION:" + app)) {
                throw error("This correction belongs to another application.");
            }
        }
        var meaning =
                new Meaning(
                        null, null, null, null, null, contexts, List.of(), List.of(), null,
                        List.of());
        return knowledge.save(
                new ApplicantKnowledgeService.Input(
                        input.topic(),
                        ApplicantKnowledgeService.Kind.SKILL,
                        input.statement(),
                        meaning,
                        Disposition.APPROVED,
                        input.parentRevisionId(),
                        null));
    }

    private Set<String> testimonyScope(View fact) {
        return testimonyScope(fact.meaning().usageContexts());
    }

    private Set<String> testimonyScope(List<String> contexts) {
        return contexts.stream()
                .filter(value -> !value.startsWith("ORIGIN_APPLICATION:"))
                .collect(java.util.stream.Collectors.toSet());
    }

    private List<SavedTestimony> savedTestimony(
            List<WritingIntelligenceProvider.Evidence> evidence) {
        var byId =
                knowledge.history().stream()
                        .collect(
                                java.util.stream.Collectors.toMap(
                                        v -> "KNOWLEDGE:" + v.id(), v -> v));
        return evidence.stream()
                .filter(
                        e ->
                                e.source() != null
                                        && "APPLICANT_TESTIMONY".equals(e.source().sourceSection()))
                .map(e -> byId.get(e.id()))
                .filter(Objects::nonNull)
                .map(
                        v ->
                                new SavedTestimony(
                                        v.id(),
                                        v.topic(),
                                        v.originalLanguage(),
                                        v.meaning().usageContexts().stream()
                                                .filter(c -> c.startsWith("CONTEXT:"))
                                                .findFirst()
                                                .map(c -> c.substring(8))
                                                .orElse("UNSPECIFIED_EXPERIENCE"),
                                        v.meaning().usageContexts().contains("GLOBAL")))
                .toList();
    }

    private com.chengukargbo.careeros.questions.QuestionAnswerHistoryService answerHistory;

    @org.springframework.beans.factory.annotation.Autowired
    void answerHistory(com.chengukargbo.careeros.questions.QuestionAnswerHistoryService value) {
        answerHistory = value;
    }

    private final ApplicantFactResolutionService facts;
    private final ApplicantKnowledgeService knowledge;
    private final WritingIntelligenceService writing;
    private final com.chengukargbo.careeros.generation.ApplicantResumeContextResolver
            resumeContexts;
    private final com.chengukargbo.careeros.resume.ResumeExtractionService resumeExtractions;
    private final ApplicationWritingPolicyService policies;
    private final QuestionReviewService review;
    private final com.chengukargbo.careeros.applications.ApplicationRepository applications;

    public ApplicantClarificationService(
            ApplicantFactResolutionService facts,
            ApplicantKnowledgeService knowledge,
            WritingIntelligenceService writing,
            com.chengukargbo.careeros.generation.ApplicantResumeContextResolver resumeContexts,
            com.chengukargbo.careeros.resume.ResumeExtractionService resumeExtractions,
            ApplicationWritingPolicyService policies,
            QuestionReviewService review,
            com.chengukargbo.careeros.applications.ApplicationRepository applications) {
        this.facts = facts;
        this.knowledge = knowledge;
        this.writing = writing;
        this.resumeContexts = resumeContexts;
        this.resumeExtractions = resumeExtractions;
        this.policies = policies;
        this.review = review;
        this.applications = applications;
    }

    @Transactional(readOnly = true)
    public Decision get(Long app, String externalId, String fingerprint) {
        return get(app, externalId, fingerprint, null);
    }

    private Decision get(Long app, String externalId, String fingerprint, UUID invocation) {
        var q = observed(app, externalId, fingerprint);
        var decision = classify(app, q);
        var parsed = ExperienceQuestion.parse(q.getQuestionText(), q.getAnswerType());
        ExperienceSummary summary =
                parsed.isPresent()
                                && decision.kind() != Kind.BROWSER_INTERACTION
                                && decision.kind() != Kind.EXPLICIT_DISCLOSURE
                        ? experienceSummary(app, q, parsed.get(), decision)
                        : null;
        return new Decision(
                decision.kind(),
                decision.topic(),
                decision.prompt(),
                decision.known(),
                decision.missing(),
                summary == null
                        ? decision.narrative()
                        : Set.of("EXPLANATION", "CONTEXTUAL_DURATION").contains(summary.format()),
                decision.aiAllowed(),
                writing.available(),
                decision.parentQuestionId(),
                decision.knowledgeId(),
                decision.experience(),
                decision.engagements(),
                summary,
                handling(app, q, decision, invocation));
    }

    private Decision classify(Long app, ObservedQuestion q) {
        String externalId = q.getExternalQuestionId();
        String instruction = instruction(q);
        boolean ai =
                QuestionAssistanceService.classify(instruction)
                                == QuestionAssistanceService.Mode.FULL_AI_ASSISTANCE
                        && !policies.resolve(app, externalId)
                                .policy()
                                .name()
                                .matches(".*(?:HUMAN|USER_AUTHORED|PROHIBITED).*");
        if (q.getContext() != null
                && q.getContext().classification()
                        == com.chengukargbo.careeros.questions.QuestionContext.FormClassification
                                .UNKNOWN) {
            return decision(
                    Kind.UNCLEAR,
                    null,
                    "Refresh the employer form before answering an unidentified section.",
                    false,
                    q);
        }
        if (q.getContext() != null
                && q.getContext().classification()
                        != com.chengukargbo.careeros.questions.QuestionContext.FormClassification
                                .APPLICATION) {
            return decision(
                    Kind.EXPLICIT_DISCLOSURE,
                    null,
                    "Choose your own response to this disclosure.",
                    ai,
                    q);
        }
        var parsed = ExperienceQuestion.parse(q.getQuestionText(), q.getAnswerType());
        if (parsed.isPresent()) {
            var question = parsed.get();
            String topic = ExperienceQuestion.topicKey(question.topic());
            var relevantKnowledge = knowledge.approvedFor(topic);
            var saved = relevantKnowledge.stream().filter(v -> compatible(v, question)).toList();
            View value = saved.size() == 1 ? saved.getFirst() : null;
            if (question.usage() && value == null) {
                return decision(
                        Kind.APPLICANT_DECISION,
                        null,
                        "Confirm whether you have used this technology professionally.",
                        false,
                        q);
            }
            var pending =
                    knowledge.history().stream()
                            .filter(
                                    v ->
                                            v.disposition().equals("PROPOSED")
                                                    && knowledge.history().stream()
                                                            .noneMatch(
                                                                    child ->
                                                                            Objects.equals(
                                                                                    child
                                                                                            .parentRevisionId(),
                                                                                    v.id()))
                                                    && sameQuestion(v, app, q))
                            .reduce((a, b) -> b)
                            .orElse(null);
            var shown = pending != null ? pending : value;
            List<String> known = new ArrayList<>();
            if (value != null) {
                known.add(
                        "Applicant-confirmed "
                                + value.meaning()
                                        .experience()
                                        .duration()
                                        .stripTrailingZeros()
                                        .toPlainString()
                                + " "
                                + value.meaning().experience().unit().toLowerCase(Locale.ROOT)
                                + " — "
                                + value.meaning()
                                        .experience()
                                        .context()
                                        .name()
                                        .toLowerCase(Locale.ROOT)
                                        .replace('_', ' '));
            }
            relevantKnowledge.stream()
                    .filter(
                            v ->
                                    v.meaning().experience() != null
                                            && !compatible(v, question)
                                            && "APPLICANT_CONFIRMED"
                                                    .equals(
                                                            v.meaning()
                                                                    .experience()
                                                                    .verificationStatus()))
                    .limit(3)
                    .forEach(
                            v -> {
                                var e = v.meaning().experience();
                                known.add(
                                        "Saved account: "
                                                + e.duration().stripTrailingZeros().toPlainString()
                                                + " "
                                                + e.unit().toLowerCase(Locale.ROOT)
                                                + " — "
                                                + e.context()
                                                        .name()
                                                        .toLowerCase(Locale.ROOT)
                                                        .replace('_', ' ')
                                                + ". This does not establish the requested duration or scope.");
                            });
            known.addAll(relevantResume(app, q, question.topic()));
            return new Decision(
                    value != null && !question.narrative()
                            ? Kind.ANSWER_KNOWN
                            : question.narrative() ? Kind.WRITTEN_EXPLANATION : Kind.MISSING_FACT,
                    question.topic(),
                    "How many "
                            + question.unit().toLowerCase(Locale.ROOT)
                            + " of "
                            + (question.category() == ExperienceQuestion.Category.PROFESSIONAL
                                    ? "professional "
                                    : question.category() == ExperienceQuestion.Category.COMMERCIAL
                                            ? "commercial or production "
                                            : "total hands-on ")
                            + "experience do you have with "
                            + question.topic()
                            + "?",
                    List.copyOf(known),
                    value == null
                            ? List.of("Your explicitly confirmed duration and experience context.")
                            : List.of(),
                    question.narrative(),
                    ai,
                    writing.available(),
                    parent(q),
                    shown == null ? null : shown.id(),
                    shown == null
                            ? null
                            : displayExperience(question, shown.meaning().experience()),
                    engagements());
        }
        var mapping = facts.identify(q);
        if (!mapping.requiresHumanConfirmation()
                && facts.resolve(q, mapping.canonicalKey()).available()) {
            return decision(
                    Kind.ANSWER_KNOWN, null, "CareerOS already has this verified answer.", ai, q);
        }
        if (q.getQuestionText().matches("(?:name|id):.*")
                || q.getQuestionText().equals("Question text could not be identified.")) {
            return decision(
                    Kind.UNCLEAR,
                    null,
                    "Refresh the employer form before answering an unidentified question.",
                    false,
                    q);
        }
        String text = ApplicantFactSemanticResolver.normalize(q.getQuestionText());
        Kind kind =
                text.matches(
                                ".*\\b(consent|certify|attest|disability|veteran|criminal|gender|ethnic|authorized|authorization|sponsorship)\\b.*")
                        ? Kind.EXPLICIT_DISCLOSURE
                        : com.chengukargbo.careeros.humanreview.SourceReferenceService
                                                .applicantAvailabilityQuestion(q.getQuestionText())
                                        || text.matches(
                                                ".*\\b(willing|prefer|relocate|travel|salary|compensation)\\b.*")
                                ? Kind.APPLICANT_DECISION
                                : narrativeQuestion(text)
                                        ? (ai ? Kind.WRITTEN_EXPLANATION : Kind.HUMAN_AUTHORED)
                                        : q.getAnswerType() != AnswerType.TEXT
                                                        || durationQuestion(text)
                                                        || text.matches(
                                                                "(?:what|when|where|how many|how much|do you|are you|have you|please indicate|please provide|enter).*")
                                                ? Kind.MISSING_FACT
                                                : Kind.UNCLEAR;
        return decision(
                kind,
                null,
                kind == Kind.APPLICANT_DECISION
                        ? "Confirm your own decision; CareerOS will not infer consent or availability."
                        : kind == Kind.UNCLEAR
                                ? "CareerOS cannot determine what information this question requires. Refresh the employer form or ask for help identifying it."
                                : "Provide only the missing information requested by this employer.",
                ai,
                q);
    }

    private boolean durationQuestion(String text) {
        return text.matches(".*\\b(years|months)\\b.*experience.*");
    }

    private boolean narrativeQuestion(String text) {
        return text.matches(
                "(?:please )?(?:describe|explain|tell us about|summarize|why|what makes you|how (?:are|would|did) you).*");
    }

    private boolean motivationQuestion(String text) {
        return text.matches(".*\\b(why|motivation|interested|interest|want to work)\\b.*");
    }

    private String generalTopic(ObservedQuestion q) {
        return "clarification_"
                + PreparationAuthorityService.answerHash(
                                q.getQuestionText() + "|" + q.getAnswerType())
                        .substring(0, 40);
    }

    private Optional<View> generalNotes(Long app, ObservedQuestion q) {
        var history = knowledge.history();
        return history.stream()
                .filter(
                        v ->
                                v.topic().equals(generalTopic(q))
                                        && v.disposition().equals("PROPOSED")
                                        && v.meaning()
                                                .usageContexts()
                                                .contains("APPLICATION:" + app)
                                        && v.meaning()
                                                .usageContexts()
                                                .contains("QUESTION:" + q.getQuestionFingerprint()))
                .filter(
                        v ->
                                history.stream()
                                        .noneMatch(
                                                child ->
                                                        Objects.equals(
                                                                child.parentRevisionId(), v.id())))
                .reduce((a, b) -> b);
    }

    private String answerFormat(ObservedQuestion q, Decision decision) {
        if (decision.kind() == Kind.BROWSER_INTERACTION) {
            return "BROWSER";
        }
        if (decision.kind() == Kind.UNCLEAR) {
            return "UNKNOWN";
        }
        if (ApplicantFactSemanticResolver.ageThreshold(q.getQuestionText()).isPresent()) {
            return "BOOLEAN";
        }
        if (q.getAnswerType() != AnswerType.TEXT) {
            return q.getAnswerType().name();
        }
        var experience = ExperienceQuestion.parse(q.getQuestionText(), q.getAnswerType());
        if (experience.isPresent()) {
            return switch (ExperienceAnswerFormat.forDrafting(q, experience.get())) {
                case CONTEXTUAL_DURATION -> "CONTEXTUAL_DURATION";
                case EXPLANATION -> "NARRATIVE";
                case AMBIGUOUS -> "UNKNOWN";
                default -> "NUMBER";
            };
        }
        if (ExperienceAnswerFormat.requestsDuration(q)) {
            return switch (ExperienceAnswerFormat.forDrafting(q, null)) {
                case CONTEXTUAL_DURATION -> "CONTEXTUAL_DURATION";
                case EXPLANATION -> "NARRATIVE";
                case AMBIGUOUS -> "UNKNOWN";
                default -> "NUMBER";
            };
        }
        if (q.getFieldEvidence() != null && "date".equals(q.getFieldEvidence().inputType())) {
            return "DATE";
        }
        String text = ApplicantFactSemanticResolver.normalize(q.getQuestionText());
        if (durationQuestion(text)
                || text.matches(".*\\b(how many|numeric|number of)\\b.*")
                || q.getFieldEvidence() != null
                        && "number".equals(q.getFieldEvidence().inputType())) {
            return "NUMBER";
        }
        return decision.narrative()
                        || decision.kind() == Kind.WRITTEN_EXPLANATION
                        || decision.kind() == Kind.HUMAN_AUTHORED
                ? "NARRATIVE"
                : "SHORT_TEXT";
    }

    private Handling handling(Long app, ObservedQuestion q, Decision decision, UUID invocation) {
        String format = answerFormat(q, decision);
        String text = ApplicantFactSemanticResolver.normalize(q.getQuestionText());
        String prompt = decision.prompt();
        List<String> known = new ArrayList<>(decision.known());
        var notes = generalNotes(app, q);
        boolean contextual = format.equals("CONTEXTUAL_DURATION");
        if (contextual && notes.isEmpty()) {
            notes = approvedDurationNotes(app, q);
        }
        boolean narrative = format.equals("NARRATIVE") || contextual;
        String factual =
                decision.topic() != null && decision.experience() != null
                        ? decision.experience().duration().toPlainString()
                        : notes.map(View::originalLanguage)
                                .orElse(
                                        contextual || decision.topic() != null
                                                ? Objects.toString(approvedDuration(app, q), "")
                                                : "");
        var parsed = ExperienceQuestion.parse(q.getQuestionText(), q.getAnswerType());
        var evidence =
                narrative
                        ? (parsed.isPresent() && decision.experience() != null
                                ? experienceWritingEvidence(
                                        app,
                                        q,
                                        parsed.get(),
                                        decision.experience(),
                                        contextual,
                                        invocation)
                                : generalWritingEvidence(app, q, factual, contextual, invocation))
                        : List.<WritingIntelligenceProvider.Evidence>of();
        if (narrative) {
            known.addAll(
                    evidence.stream()
                            .filter(e -> e.kind().startsWith("APPLICANT"))
                            .map(WritingIntelligenceProvider.Evidence::text)
                            .limit(4)
                            .toList());
            prompt =
                    motivationQuestion(text)
                            ? "What genuinely interests you about this role? A short factual note is enough; CareerOS can help with wording."
                            : "CareerOS can use the relevant saved evidence below. Add a short factual detail only if something important is missing.";
        } else if (durationQuestion(text) && decision.topic() == null) {
            prompt =
                    "What professional duration do you report for the employer’s "
                            + q.getQuestionText().replaceFirst("^.*[—–]\\s*", "")
                            + " field? Enter the requested value; CareerOS will not add separate or overlapping technology durations.";
        } else if (decision.kind() == Kind.APPLICANT_DECISION
                || decision.kind() == Kind.EXPLICIT_DISCLOSURE) {
            prompt =
                    "Choose your own response using the employer’s actual options. CareerOS will not infer this decision.";
        } else if (format.equals("NUMBER")) {
            prompt =
                    "What value does this employer request? Enter a number; no paragraph is needed.";
        } else if (format.equals("DATE")) {
            prompt = "What date should CareerOS use for this employer question?";
        }
        if (contextual) {
            prompt =
                    "How many "
                            + (q.getQuestionText().toLowerCase(Locale.ROOT).contains("months")
                                    ? "months"
                                    : "years")
                            + " have you worked "
                            + (ExperienceQuestion.category(q.getQuestionText())
                                            == ExperienceQuestion.Category.PROFESSIONAL
                                    ? "professionally "
                                    : "")
                            + "with "
                            + Objects.toString(
                                    ExperienceQuestion.requestedSubject(q.getQuestionText()),
                                    "these skills")
                            + "?";
        }
        boolean contextAvailable = relevantContext(evidence);
        boolean sufficient =
                (!contextual || numericFact(factual) != null)
                        && evidence.stream().anyMatch(e -> e.kind().startsWith("APPLICANT"))
                        && (!motivationQuestion(text) || notes.isPresent());
        boolean eligible =
                narrative
                        && decision.aiAllowed()
                        && sufficient
                        && jobContexts.current(app).fingerprint() != null;
        String message =
                decision.kind() == Kind.UNCLEAR
                        ? decision.prompt()
                        : format.equals("UNKNOWN")
                                ? "The saved employer evidence does not establish the answer format. Refresh the employer form before preparing wording."
                                : narrative && !decision.aiAllowed()
                                        ? "This employer requires applicant-authored writing. Use factual references and write your own response; CareerOS will not generate it."
                                        : narrative && !writing.available()
                                                ? "AI writing is temporarily unavailable. Your information is saved. You can write your own answer."
                                                : contextual && !contextAvailable
                                                        ? "No relevant supporting experience is available. AI wording must stay limited to your confirmed factual answer."
                                                        : narrative && !sufficient
                                                                ? "A short factual clarification is needed before CareerOS can prepare a truthful draft."
                                                                : narrative && !eligible
                                                                        ? "Saved job context is unavailable. Add or verify the job details before requesting job-specific writing."
                                                                        : "";
        var styles = AnswerStylePolicy.options(q, format, decision.aiAllowed(), contextAvailable);
        AnswerStyle activeStyle = styles.recommended();
        String recentStyle = writing.latestAnswerStyle(app, q.getQuestionText(), evidence);
        if (recentStyle != null
                && styles.available().stream().map(Enum::name).anyMatch(recentStyle::equals)) {
            activeStyle = AnswerStyle.valueOf(recentStyle);
        }
        String styledInstruction =
                writingInstruction(q, factual, contextual) + activeStyle.instructions();
        var prior =
                eligible ? writing.savedAnswerVersion(app, q.getQuestionText(), evidence) : null;
        String saved =
                eligible
                        ? writing.savedClarifiedAnswer(
                                        app, q.getQuestionText(), evidence, styledInstruction)
                                .filter(
                                        value ->
                                                fits(q, value)
                                                        && (!contextual
                                                                || contextualAnswer(
                                                                        q, value, factual,
                                                                        evidence)))
                                .orElse(null)
                        : null;
        var progress =
                saved != null
                        ? new WritingIntelligenceStepService.AnswerProgress(
                                "VERIFIED", "Your checked answer is ready for review.", null)
                        : eligible
                                ? writing.answerProgress(
                                        app, q.getQuestionText(), evidence, styledInstruction)
                                : null;
        if (saved == null && prior != null && fits(q, prior.text())) {
            saved = prior.text();
        }
        if (prior != null && progress != null && progress.state().equals("SUPERSEDED")) {
            progress =
                    new WritingIntelligenceStepService.AnswerProgress(
                            "SUPERSEDED",
                            "Your saved answer is kept. Rewrite with AI to use the selected style and current writing requirements.",
                            null);
        }
        if (prior != null && !prior.limitation().isBlank()) {
            message = prior.limitation();
        }
        return new Handling(
                format,
                prompt,
                List.copyOf(known),
                saved,
                notes.filter(v -> v.disposition().equals("PROPOSED")).map(View::id).orElse(null),
                notes.map(View::originalLanguage).orElse(null),
                eligible,
                message,
                contextAvailable,
                evidence.stream()
                        .filter(
                                e ->
                                        e.kind().startsWith("APPLICANT")
                                                && !e.id().startsWith("CLARIFIED:"))
                        .toList(),
                progress,
                styles.available(),
                styles.recommended(),
                prior != null,
                prior == null ? null : prior.style(),
                activeStyle,
                contextual
                                && numericFact(factual) != null
                                && fits(q, durationEvidence(q, factual).text())
                        ? durationEvidence(q, factual).text()
                        : null,
                savedTestimony(evidence));
    }

    private WritingIntelligenceService.Draft writeAnswer(
            Long app,
            ObservedQuestion q,
            List<WritingIntelligenceProvider.Evidence> evidence,
            String instruction,
            boolean fresh,
            String requested,
            boolean rewrite,
            String previous,
            UUID invocation) {
        var d = classify(app, q);
        var styles =
                AnswerStylePolicy.options(
                        q, answerFormat(q, d), d.aiAllowed(), relevantContext(evidence));
        var style = AnswerStylePolicy.select(styles, requested);
        if (style == AnswerStyle.DIRECT) {
            throw error("Use the structured factual answer; Direct does not request AI prose.");
        }
        return invocation == null
                ? writing.styledClarifiedAnswer(
                        app,
                        q.getQuestionText(),
                        q.getAnswerType().name(),
                        evidence,
                        instruction + style.instructions(),
                        fresh,
                        rewrite,
                        previous)
                : writing.continuedClarifiedAnswer(
                        app,
                        q.getQuestionText(),
                        q.getAnswerType().name(),
                        evidence,
                        instruction + style.instructions(),
                        fresh,
                        rewrite,
                        previous,
                        invocation);
    }

    private Suggested completed(
            Suggested result,
            WritingIntelligenceService.Draft draft,
            boolean rewrite,
            String previous) {
        if (com.chengukargbo.careeros.intelligence.FactFirstAnswer.applies(draft.evidencePacket())
                && com.chengukargbo.careeros.intelligence.FactFirstAnswer.prepare(
                                        draft.evidencePacket())
                                .route()
                        == com.chengukargbo.careeros.intelligence.FactFirstAnswer.Route.FACTUAL) {
            result =
                    new Suggested(
                            result.knowledgeId(),
                            result.text(),
                            "Factual answer prepared from your saved information without AI polishing. Review it, then Save & Continue.",
                            result.generated(),
                            "CAREEROS",
                            "FACTUAL",
                            result.requiresFactConfirmation());
        }
        if (draft.evidencePacket().priorDraft() != null) {
            previous = draft.evidencePacket().priorDraft();
            rewrite = true;
        }
        if (result.generated()
                && rewrite
                && previous != null
                && (sameWording(result.text(), previous)
                        || (com.chengukargbo.careeros.intelligence.FactFirstAnswer.current(
                                        draft.evidencePacket())
                                && com.chengukargbo.careeros.intelligence.FactFirstAnswer
                                        .equivalentZeroDurationAnswer(
                                                com.chengukargbo.careeros.intelligence
                                                        .FactFirstAnswer.prepare(
                                                        draft.evidencePacket()),
                                                result.text(),
                                                previous))
                        || draft.limitations().contains("UNCHANGED_REWRITE"))) {
            return new Suggested(
                    result.knowledgeId(),
                    "",
                    "AI checked a new attempt but did not produce meaningfully different wording. Your current answer was kept.",
                    false,
                    result.provider(),
                    result.model(),
                    result.requiresFactConfirmation(),
                    null,
                    false,
                    "UNCHANGED",
                    null);
        }
        String note =
                draft.limitations().stream()
                        .filter(v -> v.startsWith("STYLE_LIMITATION: "))
                        .map(v -> v.substring("STYLE_LIMITATION: ".length()))
                        .findFirst()
                        .orElse("");
        if (!note.isBlank()) {
            return new Suggested(
                    result.knowledgeId(),
                    result.text(),
                    result.message() + " " + note,
                    result.generated(),
                    result.provider(),
                    result.model(),
                    result.requiresFactConfirmation(),
                    result.failureCategory(),
                    result.retryable(),
                    result.writingState(),
                    result.retryAt());
        }
        return result;
    }

    private boolean sameWording(String a, String b) {
        return a.toLowerCase(Locale.ROOT)
                .replaceAll("[\\p{P}\\p{Z}\\s]+", "")
                .equals(b.toLowerCase(Locale.ROOT).replaceAll("[\\p{P}\\p{Z}\\s]+", ""));
    }

    private Suggested rejected(WritingIntelligenceService.Draft draft, Long id, boolean confirm) {
        String message =
                !draft.factuality().passed()
                        ? "CareerOS could not confirm the AI-edited wording. Your answer was kept."
                        : !draft.recommended()
                                ? "The edited answer did not include the supporting context requested by this style. Your answer was kept."
                                : "The suggested wording does not fit this employer's answer requirements. Your current answer was kept.";
        return new Suggested(
                id,
                "",
                message,
                false,
                draft.provider(),
                draft.model(),
                confirm,
                "ANSWER_VALIDATION_REJECTED",
                false,
                "REJECTED",
                null);
    }

    private Suggested writingFailure(
            Long id, boolean confirm, WritingIntelligenceProvider.Failure failure) {
        String category = failure.code();
        String message =
                switch (category) {
                    case "INTELLIGENCE_RATE_LIMITED" ->
                            "AI writing is temporarily busy. Your answer is still here. Try again later.";
                    case "INTELLIGENCE_TIMEOUT", "INTELLIGENCE_CONNECTION_FAILED" ->
                            "The writing service could not connect. Your answer was not changed. Try again.";
                    case "WRITING_CONTEXT_CHANGED", "WRITING_EVIDENCE_CHANGED" ->
                            "Saved writing used earlier information. Write a new answer to use your current details.";
                    case "WRITING_FACTS_REQUIRED" ->
                            "CareerOS needs the missing factual information before polishing this answer. Add it here; your current wording was kept.";
                    case "AI_PROHIBITED" -> "This employer asks you to write the answer yourself.";
                    case "INTELLIGENCE_AUTHENTICATION_FAILED", "INTELLIGENCE_MODEL_UNAVAILABLE" ->
                            "AI writing needs a settings update. Your answer is still here. You can write it yourself or ask for help.";
                    case "PROVIDER_UNAVAILABLE", "INTELLIGENCE_PROVIDER_UNAVAILABLE" ->
                            "AI writing is temporarily unavailable. Your answer is still here. Try again later.";
                    default ->
                            "AI writing could not finish. Your answer was not changed. You can write it yourself or try again later.";
                };
        boolean retry =
                Set.of(
                                "INTELLIGENCE_RATE_LIMITED",
                                "INTELLIGENCE_TIMEOUT",
                                "INTELLIGENCE_CONNECTION_FAILED",
                                "PROVIDER_UNAVAILABLE",
                                "INTELLIGENCE_PROVIDER_UNAVAILABLE")
                        .contains(category);
        boolean checking =
                Set.of("FIRST_CRITIC", "SINGLE_REVISION", "REVISION_CRITIC")
                        .contains(Objects.toString(failure.writingStage(), ""));
        if (checking && retry) {
            message =
                    com.chengukargbo.careeros.intelligence.WritingIntelligenceStepService
                            .answerMessage(failure.writingStage(), category);
        }
        if (category.equals("WRITING_IN_PROGRESS")) {
            message = "CareerOS is already checking this answer. Your edits are still here.";
        }
        return new Suggested(
                id,
                "",
                message,
                false,
                null,
                null,
                confirm,
                category,
                retry,
                checking
                        ? "VERIFICATION_PENDING"
                        : category.equals("WRITING_IN_PROGRESS") ? "CHECKING" : "GENERATION_FAILED",
                failure.retryAt());
    }

    private boolean contextualAnswer(
            ObservedQuestion q,
            String text,
            String fact,
            List<WritingIntelligenceProvider.Evidence> evidence) {
        if (!contextualDurationMatches(q, text, fact)) {
            return false;
        }
        String subject = ExperienceQuestion.requestedSubject(q.getQuestionText());
        if (subject != null
                && !ApplicantFactSemanticResolver.normalize(text)
                        .contains(ApplicantFactSemanticResolver.normalize(subject))) {
            return false;
        }
        return true;
    }

    private boolean relevantContext(List<WritingIntelligenceProvider.Evidence> evidence) {
        return evidence.stream()
                .anyMatch(
                        e ->
                                Set.of(
                                                        "APPLICANT_PROJECT",
                                                        "APPLICANT_EMPLOYMENT",
                                                        "APPLICANT_SKILLS",
                                                        "APPLICANT_CONFIRMED_CONTEXT",
                                                        "APPLICANT_EXPERIENCE_CONTEXT")
                                                .contains(e.kind())
                                        && !e.id().equals("CLARIFIED:CONTEXT")
                                        && !e.text().isBlank());
    }

    private Optional<View> approvedDurationNotes(Long app, ObservedQuestion q) {
        return knowledge.history().stream()
                .filter(
                        v ->
                                v.disposition().equals("APPROVED")
                                        && v.topic().equals(generalTopic(q))
                                        && v.meaning()
                                                .usageContexts()
                                                .contains("APPLICATION:" + app)
                                        && v.meaning()
                                                .usageContexts()
                                                .contains("QUESTION:" + q.getQuestionFingerprint())
                                        && numericFact(v.originalLanguage()) != null)
                .reduce((a, b) -> b);
    }

    private String numericFact(String text) {
        try {
            var value = new BigDecimal(text.strip());
            return value.signum() < 0
                            || Math.abs((long) value.scale()) > 1000
                            || value.precision() > 3000
                    ? null
                    : value.stripTrailingZeros().toPlainString();
        } catch (Exception invalid) {
            return null;
        }
    }

    private boolean durationMatches(String answer, String fact) {
        String number = numericFact(fact);
        return number != null
                && (number.equals(numericFact(answer))
                        || answer.matches(
                                "(?is)(?:I have\\s+)?"
                                        + java.util.regex.Pattern.quote(number)
                                        + "(?:\\s|[,;:]|\\.(?!\\d)).*"));
    }

    private boolean contextualDurationMatches(ObservedQuestion q, String text, String fact) {
        return durationMatches(text, fact)
                || numericFact(fact) != null
                        && com.chengukargbo.careeros.intelligence.FactFirstAnswer
                                .sameZeroProfessionalDuration(
                                        q.getQuestionText(),
                                        durationEvidence(q, fact).text(),
                                        text);
    }

    private WritingIntelligenceProvider.Evidence durationEvidence(ObservedQuestion q, String fact) {
        String number = numericFact(fact);
        return new WritingIntelligenceProvider.Evidence(
                "CLARIFIED:DURATION",
                ExperienceQuestion.category(q.getQuestionText())
                                == ExperienceQuestion.Category.PROFESSIONAL
                        ? "APPLICANT_PROFESSIONAL_DURATION"
                        : "APPLICANT_EXPERIENCE_DURATION",
                number
                        + " "
                        + (q.getQuestionText().toLowerCase(Locale.ROOT).contains("months")
                                ? "months"
                                : "years")
                        + " of "
                        + (ExperienceQuestion.category(q.getQuestionText())
                                        == ExperienceQuestion.Category.PROFESSIONAL
                                ? "professional "
                                : "")
                        + "experience"
                        + (ExperienceQuestion.requestedSubject(q.getQuestionText()) == null
                                ? " for this question"
                                : " with "
                                        + ExperienceQuestion.requestedSubject(q.getQuestionText()))
                        + ".");
    }

    private List<WritingIntelligenceProvider.Evidence> generalWritingEvidence(
            Long app, ObservedQuestion q, String notes, boolean contextual, UUID invocation) {
        var result = new ArrayList<>(generalEvidence(app, q, notes, invocation));
        if ((contextual || ExperienceAnswerFormat.requestsDuration(q))
                && numericFact(notes) != null) {
            result.addFirst(durationEvidence(q, notes));
        }
        return List.copyOf(result);
    }

    private List<WritingIntelligenceProvider.Evidence> experienceWritingEvidence(
            Long app,
            ObservedQuestion q,
            ExperienceQuestion meaning,
            Experience experience,
            boolean contextual,
            UUID invocation) {
        var result = new ArrayList<>(evidence(meaning, experience));
        if (contextual) {
            result.set(0, durationEvidence(q, experience.duration().toPlainString()));
        }
        result.addAll(generalEvidence(app, q, null, invocation));
        return List.copyOf(result);
    }

    private String projectClassification(
            com.chengukargbo.careeros.resume.StructuredResume.Provenance source) {
        String section =
                source == null
                        ? ""
                        : Objects.toString(source.sourceSection(), "").toLowerCase(Locale.ROOT);
        return section.contains("personal")
                ? "PERSONAL_PROJECT"
                : section.contains("open source") || section.contains("open-source")
                        ? "OPEN_SOURCE_PROJECT"
                        : section.contains("bootcamp") || section.contains("training")
                                ? "TRAINING_PROJECT"
                                : "PROJECT_PAYMENT_UNVERIFIED";
    }

    private WritingIntelligenceProvider.EvidenceSource resumeSource(
            com.chengukargbo.careeros.materials.CareerMaterial material,
            String title,
            String classification,
            List<String> technologies,
            com.chengukargbo.careeros.resume.StructuredResume.Provenance source) {
        return new WritingIntelligenceProvider.EvidenceSource(
                title,
                classification,
                List.copyOf(technologies),
                "RESUME:" + material.getId(),
                material.getContentSha256(),
                source == null ? null : source.sourceSection(),
                source == null ? null : source.startLine(),
                source == null ? null : source.endLine());
    }

    private WritingIntelligenceProvider.Evidence questionEvidence(ObservedQuestion q) {
        var f = q.getFieldEvidence();
        var c = f == null ? null : f.constraints();
        var field =
                new WritingIntelligenceProvider.AnswerField(
                        f == null ? null : f.inputType(),
                        f == null ? null : f.instructions(),
                        f == null ? null : f.placeholder(),
                        f == null ? null : f.maxLength(),
                        c == null ? null : c.pattern(),
                        c == null ? null : c.inputMode(),
                        new com.chengukargbo.careeros.writing.WritingInstructionClassifier()
                                .classify(
                                        q.getQuestionText()
                                                + " "
                                                + (f == null
                                                        ? ""
                                                        : Objects.toString(f.instructions(), "")))
                                .policy()
                                .name());
        return new WritingIntelligenceProvider.Evidence(
                "QUESTION:" + q.getQuestionFingerprint(),
                "EMPLOYER_QUESTION",
                q.getQuestionText(),
                null,
                field);
    }

    private String writingInstruction(ObservedQuestion q, String number, boolean contextual) {
        return com.chengukargbo.careeros.intelligence.ApplicantWritingContext.VERSION
                + " "
                + instruction(q)
                + (contextual
                        ? " Start with the exact factual number "
                                + numericFact(number)
                                + ". Name the requested skill or tool group. Follow the selected answer style and its completeness requirements. Do not change the duration or imply professional experience from personal projects."
                        : "");
    }

    private List<WritingIntelligenceProvider.Evidence> generalEvidence(
            Long app, ObservedQuestion q, String notes, UUID invocation) {
        List<WritingIntelligenceProvider.Evidence> result = new ArrayList<>();
        result.add(questionEvidence(q));
        var job = jobContexts.current(app);
        String jobText = job.fullText();
        if (jobText == null) {
            jobText =
                    applications
                            .findById(app)
                            .orElseThrow()
                            .getJobOpportunity()
                            .getJobDescription();
        }
        if (job.fingerprint() != null && jobText != null) {
            result.add(
                    new WritingIntelligenceProvider.Evidence(
                            "JOB:" + job.fingerprint(),
                            "AUTHORITATIVE_JOB_CONTEXT",
                            jobText.substring(0, Math.min(1600, jobText.length()))));
        }
        try {
            var material = resumeContexts.resolve(applications.findById(app).orElseThrow());
            var resume = resumeExtractions.requireStructure(material.getId());
            var retriever = new com.chengukargbo.careeros.humanreview.ApplicantEvidenceRetriever();
            var matches =
                    writing.questionAwareEvidence(app, invocation)
                            ? retriever.retrieveForQuestionWriting(
                                    q.getQuestionText(), jobText, resume)
                            : retriever.retrieveForWriting(q.getQuestionText(), jobText, resume);
            for (var match : matches) {
                if (match.kind().equals("RESUME_PROJECT")) {
                    resume.projects().stream()
                            .filter(p -> p.name().equals(match.title()))
                            .findFirst()
                            .ifPresent(
                                    p ->
                                            result.add(
                                                    new WritingIntelligenceProvider.Evidence(
                                                            "RESUME:"
                                                                    + material.getId()
                                                                    + ":PROJECT:"
                                                                    + p.name(),
                                                            "APPLICANT_PROJECT",
                                                            p.name()
                                                                    + ": "
                                                                    + Objects.toString(
                                                                            p.description(), "")
                                                                    + (p.technologies().isEmpty()
                                                                            ? ""
                                                                            : " Technologies: "
                                                                                    + String.join(
                                                                                            ", ",
                                                                                            p
                                                                                                    .technologies())
                                                                                    + "."),
                                                            resumeSource(
                                                                    material,
                                                                    p.name(),
                                                                    projectClassification(
                                                                            p.provenance()),
                                                                    p.technologies(),
                                                                    p.provenance()))));
                }
                if (match.kind().equals("RESUME_EMPLOYMENT")) {
                    resume.employment().stream()
                            .filter(e -> (e.title() + " at " + e.employer()).equals(match.title()))
                            .findFirst()
                            .ifPresent(
                                    e ->
                                            result.add(
                                                    new WritingIntelligenceProvider.Evidence(
                                                            "RESUME:"
                                                                    + material.getId()
                                                                    + ":EMPLOYMENT:"
                                                                    + e.employer(),
                                                            "APPLICANT_EMPLOYMENT",
                                                            e.title()
                                                                    + " at "
                                                                    + e.employer()
                                                                    + ": "
                                                                    + String.join(
                                                                            " ",
                                                                            e.responsibilities())
                                                                    + " Accomplishments: "
                                                                    + String.join(
                                                                            " ", e.achievements())
                                                                    + " Technologies: "
                                                                    + String.join(
                                                                            ", ", e.technologies()),
                                                            resumeSource(
                                                                    material,
                                                                    e.title()
                                                                            + " at "
                                                                            + e.employer(),
                                                                    "WORK_HISTORY_AS_RECORDED",
                                                                    e.technologies(),
                                                                    e.provenance()))));
                }
                if (match.kind().equals("RESUME_SKILL")) {
                    result.add(
                            new WritingIntelligenceProvider.Evidence(
                                    "RESUME:" + material.getId() + ":SKILL:" + match.title(),
                                    "APPLICANT_SKILLS",
                                    match.title(),
                                    resumeSource(
                                            material,
                                            match.title(),
                                            "RESUME_SKILL_NO_DURATION_INFERENCE",
                                            List.of(match.title()),
                                            match.provenance())));
                }
            }
        } catch (BusinessValidationException unavailable) {
            /* Missing local evidence is shown as missing, never fabricated. */
        }
        String query =
                " "
                        + ApplicantFactSemanticResolver.normalize(
                                new com.chengukargbo.careeros.humanreview
                                                .ApplicantEvidenceRetriever()
                                        .writingQuery(q.getQuestionText(), jobText))
                        + " ";
        // Reuse current applicant-confirmed accounts as well as résumé evidence;
        // question-scoped notes never acquire global scope through writing.
        var topics =
                knowledge.history().stream()
                        .map(View::topic)
                        .map(t -> t.toLowerCase(Locale.ROOT))
                        .distinct()
                        .toList();
        int retained = 0;
        var seen = new HashSet<List<Object>>();
        var catalog = com.chengukargbo.careeros.evidence.SkillRelationshipCatalog.DEFAULT;
        boolean questionAware = writing.questionAwareEvidence(app, invocation);
        var requestedSkills =
                questionAware ? catalog.recognize(q.getQuestionText()) : Set.<String>of();
        String subject =
                ApplicantFactSemanticResolver.normalize(
                        ExperienceQuestion.requestedSubject(q.getQuestionText()));
        for (String topic : topics) {
            if (!query.contains(" " + ApplicantFactSemanticResolver.normalize(topic) + " ")
                    && !(questionAware
                            && !subject.isBlank()
                            && subject.equals(ApplicantFactSemanticResolver.normalize(topic)))
                    && Collections.disjoint(requestedSkills, catalog.recognize(topic))) {
                continue;
            }
            for (var fact : knowledge.approvedFor(topic)) {
                if (retained >= 6) {
                    break;
                }
                boolean testimony = fact.meaning().usageContexts().contains("APPLICANT_TESTIMONY");
                if (questionAware
                        && testimony
                        && !subject.isBlank()
                        && !requestedSkills.isEmpty()
                        && !subject.equals(ApplicantFactSemanticResolver.normalize(fact.topic()))
                        && Collections.disjoint(requestedSkills, catalog.recognize(fact.topic()))) {
                    continue;
                }
                if (testimony
                        && !seen.add(
                                List.of(topic, fact.originalLanguage(), testimonyScope(fact)))) {
                    continue;
                }
                var experience = fact.meaning().experience();
                if (experience != null) {
                    if (!"APPLICANT_CONFIRMED".equals(experience.verificationStatus())
                            || !"GLOBAL".equals(experience.scope())
                            || Objects.toString(experience.workDescription(), "").isBlank()) {
                        continue;
                    }
                    result.add(
                            new WritingIntelligenceProvider.Evidence(
                                    "KNOWLEDGE:" + fact.id(),
                                    "APPLICANT_EXPERIENCE_CONTEXT",
                                    experience
                                                    .context()
                                                    .name()
                                                    .toLowerCase(Locale.ROOT)
                                                    .replace('_', ' ')
                                            + ": "
                                            + experience.workDescription(),
                                    new WritingIntelligenceProvider.EvidenceSource(
                                            fact.topic(),
                                            experience.context().name(),
                                            List.of(),
                                            "KNOWLEDGE:" + fact.id(),
                                            null,
                                            null,
                                            null,
                                            null)));
                } else {
                    if (fact.meaning().usageContexts().stream()
                            .anyMatch(
                                    v ->
                                            v.startsWith("APPLICATION:")
                                                            && !v.equals("APPLICATION:" + app)
                                                    || v.startsWith("QUESTION:")
                                                            && !v.equals(
                                                                    "QUESTION:"
                                                                            + q
                                                                                    .getQuestionFingerprint()))) {
                        continue;
                    }
                    result.add(
                            new WritingIntelligenceProvider.Evidence(
                                    "KNOWLEDGE:" + fact.id(),
                                    "APPLICANT_CONFIRMED_CONTEXT",
                                    fact.originalLanguage(),
                                    new WritingIntelligenceProvider.EvidenceSource(
                                            fact.topic(),
                                            fact.meaning()
                                                            .usageContexts()
                                                            .contains("APPLICANT_TESTIMONY")
                                                    ? fact.meaning().usageContexts().stream()
                                                            .filter(v -> v.startsWith("CONTEXT:"))
                                                            .map(
                                                                    v ->
                                                                            "APPLICANT_CONFIRMED_"
                                                                                    + v.substring(
                                                                                            8))
                                                            .findFirst()
                                                            .orElse("APPLICANT_CONFIRMED_FACT")
                                                    : "APPLICANT_CONFIRMED_FACT",
                                            List.of(),
                                            "KNOWLEDGE:" + fact.id(),
                                            null,
                                            fact.meaning()
                                                            .usageContexts()
                                                            .contains("APPLICANT_TESTIMONY")
                                                    ? "APPLICANT_TESTIMONY"
                                                    : null,
                                            null,
                                            null)));
                }
                retained++;
            }
        }
        if (notes != null && !notes.isBlank()) {
            result.add(
                    new WritingIntelligenceProvider.Evidence(
                            "CLARIFIED:NOTES", "APPLICANT_SUPPLIED_CONTEXT", notes));
        }
        return List.copyOf(result);
    }

    /** Reuses the existing writer, knowledge revisions and application answer approval. */
    public Suggested generalDraft(Long app, GeneralInput input) {
        return generalDraft(app, input, null);
    }

    public Suggested generalDraft(Long app, GeneralInput input, UUID invocation) {
        var application = applications.findById(app).orElseThrow();
        if (!Set.of("SAVED", "PREPARING").contains(application.getStatus().name())) {
            throw error("Historical application answers are preserved.");
        }
        var q = current(app, input.externalId(), input.expectedFingerprint());
        var decision = get(app, input.externalId(), input.expectedFingerprint(), invocation);
        if (input.style() != null) {
            AnswerStylePolicy.select(
                    new AnswerStylePolicy.Options(
                            decision.handling().answerStyles(),
                            decision.handling().recommendedStyle()),
                    input.style());
        }
        if (!Set.of("NUMBER", "DATE", "SHORT_TEXT", "NARRATIVE", "CONTEXTUAL_DURATION")
                        .contains(decision.handling().format())
                || decision.kind() == Kind.ANSWER_KNOWN
                || decision.kind() == Kind.UNCLEAR
                || decision.kind() == Kind.BROWSER_INTERACTION
                || decision.kind() == Kind.EXPLICIT_DISCLOSURE
                || decision.kind() == Kind.APPLICANT_DECISION
                || decision.topic() != null) {
            throw error(
                    "Use this question’s existing factual, choice or browser-assistance interaction.");
        }
        boolean contextual = decision.handling().format().equals("CONTEXTUAL_DURATION");
        String notes = Objects.toString(input.notes(), "").strip();
        if (contextual && numericFact(notes) == null) {
            throw error(
                    "Supply the actual non-negative duration before requesting contextual wording.");
        }
        if (notes.length() > 3000) {
            throw error("Keep the factual clarification within 3000 characters.");
        }
        View proposal =
                generalNotes(app, q).filter(v -> v.originalLanguage().equals(notes)).orElse(null);
        if (proposal == null && contextual) {
            var approved =
                    approvedDurationNotes(app, q)
                            .filter(
                                    v ->
                                            Objects.equals(
                                                    numericFact(v.originalLanguage()),
                                                    numericFact(notes)));
            if (approved.isPresent()) {
                Long parent = approved.get().parentRevisionId();
                proposal =
                        knowledge.history().stream()
                                .filter(v -> Objects.equals(v.id(), parent))
                                .findFirst()
                                .orElse(null);
            }
        }
        if (!notes.isBlank() && proposal == null) {
            var meaning =
                    new Meaning(
                            null,
                            null,
                            null,
                            null,
                            null,
                            List.of("APPLICATION:" + app, "QUESTION:" + q.getQuestionFingerprint()),
                            List.of(),
                            List.of(),
                            null,
                            List.of());
            proposal =
                    knowledge.save(
                            new ApplicantKnowledgeService.Input(
                                    generalTopic(q),
                                    ApplicantKnowledgeService.Kind.CAREER_STORY,
                                    notes,
                                    meaning,
                                    Disposition.PROPOSED,
                                    null,
                                    null));
        }
        if (!decision.handling().format().equals("NARRATIVE") && !contextual) {
            if (notes.isBlank()) {
                throw error("Supply the missing factual value.");
            }
            validateGeneralValue(q, decision, notes);
            return new Suggested(
                    proposal.id(),
                    notes,
                    "Value prepared in the employer’s requested format. Confirm the factual information to save it with this application.",
                    false,
                    null,
                    null,
                    true);
        }
        if (Boolean.FALSE.equals(input.generate())) {
            return new Suggested(
                    proposal == null ? null : proposal.id(),
                    "",
                    "Your factual notes are saved locally. Save & Continue approves your answer and these notes for this question.",
                    false,
                    null,
                    null,
                    proposal != null);
        }
        if (!decision.aiAllowed()) {
            return new Suggested(
                    proposal == null ? null : proposal.id(),
                    "",
                    "Your factual notes are saved locally. This employer requires your own writing.",
                    false,
                    null,
                    null,
                    proposal != null);
        }
        var evidence = generalWritingEvidence(app, q, notes, contextual, invocation);
        var selected =
                AnswerStylePolicy.select(
                        AnswerStylePolicy.options(
                                q,
                                decision.handling().format(),
                                decision.aiAllowed(),
                                relevantContext(evidence)),
                        input.style());
        if (selected == AnswerStyle.DIRECT) {
            if (notes.isBlank() || !fits(q, notes)) {
                throw error("Supply the requested factual answer.");
            }
            return new Suggested(
                    proposal == null ? null : proposal.id(),
                    notes,
                    "Direct answer prepared without AI writing. Review it before Save & Continue.",
                    false,
                    null,
                    null,
                    proposal != null);
        }
        if (jobContexts.current(app).fingerprint() == null
                || evidence.stream().noneMatch(e -> e.kind().startsWith("APPLICANT"))
                || motivationQuestion(ApplicantFactSemanticResolver.normalize(q.getQuestionText()))
                        && notes.isBlank()) {
            return new Suggested(
                    proposal == null ? null : proposal.id(),
                    "",
                    "Your notes are saved. Supply the missing factual detail or personal motivation; CareerOS will not invent it.",
                    false,
                    null,
                    null,
                    proposal != null);
        }
        try {
            var draft =
                    writeAnswer(
                            app,
                            q,
                            evidence,
                            writingInstruction(q, notes, contextual),
                            Boolean.TRUE.equals(input.fresh()),
                            input.style(),
                            Boolean.TRUE.equals(input.rewrite()),
                            input.previousAnswer(),
                            invocation);
            boolean valid =
                    !(!draft.recommended()
                            || !draft.factuality().passed()
                            || !fits(q, draft.text())
                            || contextual && !contextualAnswer(q, draft.text(), notes, evidence));
            writing.clarifiedValidation(
                    app, draft, valid ? "ACCEPTED" : "ANSWER_VALIDATION_REJECTED");
            if (!valid) {
                return rejected(draft, proposal == null ? null : proposal.id(), proposal != null);
            }
            return completed(
                    new Suggested(
                            proposal == null ? null : proposal.id(),
                            draft.text(),
                            "Review or edit the suggested answer. Only new factual notes need confirmation; existing verified facts remain approved.",
                            true,
                            draft.provider(),
                            draft.model(),
                            proposal != null),
                    draft,
                    Boolean.TRUE.equals(input.rewrite()),
                    input.previousAnswer());
        } catch (WritingIntelligenceProvider.Failure failure) {
            return writingFailure(
                    proposal == null ? null : proposal.id(), proposal != null, failure);
        }
    }

    boolean applicantEvidenceChanged(
            Long app,
            String external,
            String fingerprint,
            UUID invocation,
            List<WritingIntelligenceProvider.Evidence> saved) {
        var question = current(app, external, fingerprint);
        var current = generalEvidence(app, question, null, invocation);
        return !confirmedWritingFacts(saved).equals(confirmedWritingFacts(current));
    }

    private Set<WritingIntelligenceProvider.Evidence> confirmedWritingFacts(
            List<WritingIntelligenceProvider.Evidence> evidence) {
        return evidence.stream()
                .filter(fact -> fact.id().matches("KNOWLEDGE:[0-9]+"))
                .collect(java.util.stream.Collectors.toSet());
    }

    public Suggested recheckGeneral(
            Long app, UUID invocation, GeneralInput input, Long knowledgeId) {
        requireActive(app);
        var q = current(app, input.externalId(), input.expectedFingerprint());
        var decision = get(app, input.externalId(), input.expectedFingerprint(), invocation);
        if (!decision.aiAllowed()) {
            throw error("This employer requires your own writing. Your answer is preserved.");
        }
        boolean contextual = decision.handling().format().equals("CONTEXTUAL_DURATION");
        var evidence = generalWritingEvidence(app, q, input.notes(), contextual, invocation);
        var draft = writing.recheckSavedAnswer(app, invocation, evidence);
        if (!draft.recommended()
                || !draft.factuality().passed()
                || !fits(q, draft.text())
                || contextual && !contextualAnswer(q, draft.text(), input.notes(), evidence)) {
            return rejected(draft, knowledgeId, knowledgeId != null);
        }
        return new Suggested(
                knowledgeId,
                draft.text(),
                "Your edited answer is ready to review. CareerOS rechecked the saved result without a new AI request.",
                true,
                draft.provider(),
                draft.model(),
                knowledgeId != null);
    }

    private void validateGeneralValue(ObservedQuestion q, Decision decision, String answer) {
        String format = decision.handling().format();
        if (format.equals("NUMBER")) {
            try {
                var value = new BigDecimal(answer);
                if (durationQuestion(ApplicantFactSemanticResolver.normalize(q.getQuestionText()))
                        && value.signum() < 0) {
                    throw new NumberFormatException();
                }
            } catch (NumberFormatException invalid) {
                throw error(
                        "Enter the requested numeric value, without prose or an inferred combined duration.");
            }
        }
        if (format.equals("DATE")) {
            try {
                LocalDate.parse(answer);
            } catch (java.time.format.DateTimeParseException invalid) {
                throw error("Enter a valid date.");
            }
        }
        if (!fits(q, answer) || QuestionReviewValues.valid(q, answer, false) == null) {
            throw error("The answer does not match the current employer control.");
        }
    }

    private QuestionReviewService.Packet confirmGeneral(
            Long app, ObservedQuestion q, Confirmation input) {
        var proposal =
                knowledge.history().stream()
                        .filter(
                                v ->
                                        Objects.equals(v.id(), input.knowledgeId())
                                                && v.topic().equals(generalTopic(q))
                                                && v.meaning()
                                                        .usageContexts()
                                                        .contains("APPLICATION:" + app)
                                                && v.meaning()
                                                        .usageContexts()
                                                        .contains(
                                                                "QUESTION:"
                                                                        + q
                                                                                .getQuestionFingerprint()))
                        .findFirst()
                        .orElseThrow(
                                () ->
                                        error(
                                                "This clarification belongs to a different application or question version."));
        if (!input.factsConfirmed()) {
            throw error("Confirm the factual information before retaining it.");
        }
        var decision = get(app, q.getExternalQuestionId(), q.getQuestionFingerprint());
        validateGeneralValue(q, decision, input.answer());
        String format = decision.handling().format();
        if (format.equals("CONTEXTUAL_DURATION")
                && !contextualDurationMatches(q, input.answer(), proposal.originalLanguage())) {
            throw error(
                    "Keep the exact factual duration at the start of this answer. The wording cannot change it.");
        }
        if (!Set.of("NARRATIVE", "CONTEXTUAL_DURATION").contains(format)) {
            boolean unchanged =
                    format.equals("NUMBER")
                            ? new BigDecimal(input.answer())
                                            .compareTo(new BigDecimal(proposal.originalLanguage()))
                                    == 0
                            : input.answer().strip().equals(proposal.originalLanguage().strip());
            if (!unchanged) {
                throw error(
                        "The factual value changed. Update the missing value and prepare it again before confirming.");
            }
        }
        var write =
                new QuestionReviewService.Write(
                        input.externalId(), input.expectedFingerprint(), input.answer());
        var saved = review.save(app, write);
        var approved =
                Boolean.TRUE.equals(input.deferApproval()) ? saved : review.approve(app, write);
        if (knowledge.history().stream()
                .noneMatch(
                        v ->
                                Objects.equals(v.parentRevisionId(), proposal.id())
                                        && v.disposition().equals("APPROVED"))) {
            knowledge.save(
                    new ApplicantKnowledgeService.Input(
                            proposal.topic(),
                            ApplicantKnowledgeService.Kind.CAREER_STORY,
                            proposal.originalLanguage(),
                            proposal.meaning(),
                            Disposition.APPROVED,
                            proposal.id(),
                            approved.id()));
        }
        return review.get(app);
    }

    private boolean sameExperience(Experience a, Experience b) {
        return a.durationIn(b.unit()) != null
                && a.durationIn(b.unit()).compareTo(b.duration()) == 0
                && a.approximate() == b.approximate()
                && a.context() == b.context()
                && Objects.equals(a.organization(), b.organization())
                && Objects.equals(a.workDescription(), b.workDescription())
                && Objects.equals(a.startDate(), b.startDate())
                && Objects.equals(a.endDate(), b.endDate())
                && Objects.equals(a.scope(), b.scope())
                && Objects.equals(a.engagementRevisionId(), b.engagementRevisionId());
    }

    private Experience displayExperience(ExperienceQuestion q, Experience e) {
        var duration = e.durationIn(q.unit());
        if (duration == null) {
            return e;
        }
        return new Experience(
                duration,
                q.unit(),
                e.approximate(),
                e.context(),
                e.organization(),
                e.workDescription(),
                e.startDate(),
                e.endDate(),
                e.scope(),
                e.engagementRevisionId(),
                e.evidenceSource(),
                e.verificationStatus(),
                e.verifiedAt(),
                e.applicationId(),
                e.externalQuestionId(),
                e.questionFingerprint(),
                e.approvedAnswerHash());
    }

    private Decision decision(
            Kind kind, String topic, String prompt, boolean ai, ObservedQuestion q) {
        return new Decision(
                kind, topic, prompt, List.of(), List.of(), false, ai, false, parent(q), null, null,
                List.of());
    }

    private String parent(ObservedQuestion q) {
        return q.getFieldEvidence() == null ? null : q.getFieldEvidence().parentQuestionId();
    }

    private boolean compatible(View v, ExperienceQuestion q) {
        var e = v.meaning().experience();
        return e != null
                && "APPLICANT_CONFIRMED".equals(e.verificationStatus())
                && "GLOBAL".equals(e.scope())
                && (q.usage() || e.durationIn(q.unit()) != null)
                && ExperienceQuestion.compatible(q.category(), e);
    }

    private List<Engagement> engagements() {
        return knowledge.history().stream()
                .filter(
                        v ->
                                v.kind().equals("CAREER_STORY")
                                        && v.disposition().equals("APPROVED")
                                        && v.meaning()
                                                .usageContexts()
                                                .contains("EXPERIENCE_ENGAGEMENT"))
                .filter(
                        v ->
                                knowledge.approvedFor(v.topic()).stream()
                                        .anyMatch(a -> a.id().equals(v.id())))
                .map(v -> new Engagement(v.id(), v.originalLanguage()))
                .toList();
    }

    private boolean sameQuestion(View v, Long app, ObservedQuestion q) {
        var e = v.meaning().experience();
        return e != null
                && Objects.equals(e.applicationId(), app)
                && Objects.equals(e.externalQuestionId(), q.getExternalQuestionId())
                && Objects.equals(e.questionFingerprint(), q.getQuestionFingerprint());
    }

    private String instruction(ObservedQuestion q) {
        var field = q.getFieldEvidence();
        return q.getQuestionText()
                + " "
                + (field == null ? "" : Objects.toString(field.instructions(), ""))
                + (field != null && field.maxLength() != null
                        ? " Maximum answer length: " + field.maxLength() + " characters."
                        : "");
    }

    private List<String> relevantResume(Long app, ObservedQuestion q, String topic) {
        try {
            var material = resumeContexts.resolve(applications.findById(app).orElseThrow());
            var resume = resumeExtractions.requireStructure(material.getId());
            String key = ExperienceQuestion.topicKey(topic);
            return resume.projects().stream()
                    .filter(
                            p ->
                                    p.provenance() != null
                                            && p.technologies().stream()
                                                    .anyMatch(
                                                            t ->
                                                                    ExperienceQuestion.topicKey(t)
                                                                            .equals(key)))
                    .limit(3)
                    .map(
                            p ->
                                    "Résumé project: "
                                            + p.name()
                                            + " lists "
                                            + topic
                                            + ". Professional duration is not established by this mention.")
                    .toList();
        } catch (BusinessValidationException unavailable) {
            return List.of();
        }
    }

    public Suggested suggest(Long app, Input input) {
        return suggest(app, input, null);
    }

    public Suggested suggest(Long app, Input input, UUID invocation) {
        requireActive(app);
        var q = current(app, input.externalId(), input.expectedFingerprint());
        var question =
                ExperienceQuestion.parse(q.getQuestionText(), q.getAnswerType())
                        .orElseThrow(
                                () ->
                                        error(
                                                "This question requires its existing answer or explicit-choice workflow."));
        var decision = get(app, input.externalId(), input.expectedFingerprint(), invocation);
        if (input.style() != null) {
            AnswerStylePolicy.select(
                    new AnswerStylePolicy.Options(
                            decision.handling().answerStyles(),
                            decision.handling().recommendedStyle()),
                    input.style());
        }
        if (decision.kind() == Kind.BROWSER_INTERACTION
                || decision.kind() == Kind.EXPLICIT_DISCLOSURE) {
            throw error("This control cannot use experience clarification.");
        }
        if (input.duration() == null || !question.unit().equals(input.unit())) {
            throw error("Supply the requested duration and unit.");
        }
        // An answer to an explicit professional-duration question confirms that scope,
        // without inventing paid employment, a client or any supporting engagement.
        ExperienceContext context =
                input.context() != null
                        ? input.context()
                        : question.professional()
                                ? ExperienceContext.PROFESSIONAL_UNSPECIFIED
                                : ExperienceContext.UNSPECIFIED_EXPERIENCE;
        String description = Objects.toString(input.workDescription(), "").strip();
        if (input.engagementRevisionId() != null) {
            var engagement =
                    engagements().stream()
                            .filter(e -> e.id().equals(input.engagementRevisionId()))
                            .findFirst()
                            .orElseThrow(() -> error("The saved engagement is unavailable."));
            var savedContext =
                    knowledge.history().stream()
                            .filter(v -> v.id().equals(engagement.id()))
                            .findFirst()
                            .orElseThrow()
                            .meaning()
                            .usageContexts()
                            .stream()
                            .filter(value -> value.startsWith("CONTEXT:"))
                            .findFirst()
                            .orElse(null);
            if (savedContext != null && !savedContext.equals("CONTEXT:" + context.name())) {
                throw error(
                        "The saved engagement has a different work context. Correct that engagement or describe a different one; CareerOS will not turn personal work into professional experience.");
            }
            if (description.isBlank()) {
                description = engagement.description();
            }
        }
        var experience =
                new Experience(
                        input.duration(),
                        input.unit(),
                        input.approximate(),
                        context,
                        input.organization(),
                        description,
                        input.startDate(),
                        input.endDate(),
                        Objects.toString(input.scope(), "GLOBAL"),
                        input.engagementRevisionId(),
                        null,
                        null,
                        null,
                        app,
                        input.externalId(),
                        input.expectedFingerprint(),
                        null);
        if (!ExperienceQuestion.compatible(question.category(), experience)
                && input.duration().signum() > 0) {
            throw error(
                    "Personal projects, training and volunteer work or another incompatible context cannot be recorded as professional duration or as the different duration category requested. Enter only the requested category, or edit the employer answer yourself.");
        }
        String topic = ExperienceQuestion.topicKey(question.topic());
        Long parent = input.parentRevisionId();
        if (parent != null
                && knowledge.history().stream()
                        .noneMatch(v -> v.id().equals(parent) && v.topic().equals(topic))) {
            throw error("The saved experience version changed. Reload before correcting it.");
        }
        String original =
                "Applicant stated "
                        + input.duration().toPlainString()
                        + " "
                        + input.unit().toLowerCase(Locale.ROOT)
                        + " with "
                        + question.topic()
                        + "; context: "
                        + context
                        + ". "
                        + description;
        var meaning =
                new Meaning(
                        null,
                        null,
                        null,
                        null,
                        null,
                        List.of(),
                        List.of(),
                        List.of(),
                        null,
                        List.of(),
                        experience);
        // Identical attempts reuse the existing proposal. No duplicate verified facts or answers.
        View verified =
                knowledge.approvedFor(topic).stream()
                        .filter(
                                v ->
                                        v.meaning().experience() != null
                                                && sameExperience(
                                                        v.meaning().experience(), experience))
                        .findFirst()
                        .orElse(null);
        View proposal =
                verified != null
                        ? verified
                        : knowledge.history().stream()
                                .filter(
                                        v ->
                                                v.disposition().equals("PROPOSED")
                                                        && v.topic().equals(topic)
                                                        && sameQuestion(v, app, q)
                                                        && v.originalLanguage().equals(original)
                                                        && Objects.equals(
                                                                v.parentRevisionId(), parent)
                                                        && Objects.equals(
                                                                v.meaning()
                                                                        .experience()
                                                                        .organization(),
                                                                input.organization())
                                                        && Objects.equals(
                                                                v.meaning().experience().scope(),
                                                                experience.scope())
                                                        && v.meaning().experience().approximate()
                                                                == input.approximate()
                                                        && Objects.equals(
                                                                v.meaning()
                                                                        .experience()
                                                                        .startDate(),
                                                                input.startDate())
                                                        && Objects.equals(
                                                                v.meaning().experience().endDate(),
                                                                input.endDate())
                                                        && Objects.equals(
                                                                v.meaning()
                                                                        .experience()
                                                                        .engagementRevisionId(),
                                                                input.engagementRevisionId()))
                                .reduce((a, b) -> b)
                                .orElse(null);
        if (proposal == null) {
            proposal =
                    knowledge.save(
                            new ApplicantKnowledgeService.Input(
                                    topic,
                                    ApplicantKnowledgeService.Kind.SKILL,
                                    original,
                                    meaning,
                                    Disposition.PROPOSED,
                                    parent,
                                    null));
        }
        if (!ExperienceAnswerFormat.forDrafting(q, question).permitsProse()) {
            return new Suggested(
                    proposal.id(),
                    formatValue(q, question, proposal.meaning().experience()),
                    "Duration formatted for the employer control. No LLM or employer interaction was needed. Confirming saves this fact and your application answer.",
                    false,
                    null,
                    null,
                    !proposal.disposition().equals("APPROVED"));
        }
        if (Boolean.FALSE.equals(input.generate())) {
            return new Suggested(
                    proposal == null ? null : proposal.id(),
                    "",
                    "Your factual notes are saved locally. Save & Continue approves your answer and these notes for this question.",
                    false,
                    null,
                    null,
                    !proposal.disposition().equals("APPROVED"));
        }
        if (!decision.aiAllowed()) {
            return new Suggested(
                    proposal.id(),
                    "",
                    "Your clarification is saved locally. Write this answer yourself; the employer requires human-authored writing.",
                    false,
                    null,
                    null,
                    !proposal.disposition().equals("APPROVED"));
        }
        boolean contextual =
                ExperienceAnswerFormat.forDrafting(q, question)
                        == ExperienceAnswerFormat.CONTEXTUAL_DURATION;
        var evidence =
                experienceWritingEvidence(
                        app, q, question, proposal.meaning().experience(), contextual, invocation);
        var selected =
                AnswerStylePolicy.select(
                        AnswerStylePolicy.options(
                                q,
                                decision.handling().format(),
                                decision.aiAllowed(),
                                relevantContext(evidence)),
                        input.style());
        if (selected == AnswerStyle.DIRECT) {
            return new Suggested(
                    proposal.id(),
                    proposal.meaning().experience().duration().stripTrailingZeros().toPlainString(),
                    "Direct answer prepared without AI writing.",
                    false,
                    null,
                    null,
                    !proposal.disposition().equals("APPROVED"));
        }
        try {
            var draft =
                    writeAnswer(
                            app,
                            q,
                            evidence,
                            writingInstruction(
                                    q,
                                    proposal.meaning().experience().duration().toPlainString(),
                                    contextual),
                            Boolean.TRUE.equals(input.fresh()),
                            input.style(),
                            Boolean.TRUE.equals(input.rewrite()),
                            input.previousAnswer(),
                            invocation);
            boolean valid =
                    !(!draft.recommended()
                            || !draft.factuality().passed()
                            || !fits(q, draft.text())
                            || contextual
                                    && !contextualAnswer(
                                            q,
                                            draft.text(),
                                            proposal.meaning()
                                                    .experience()
                                                    .duration()
                                                    .toPlainString(),
                                            evidence));
            writing.clarifiedValidation(
                    app, draft, valid ? "ACCEPTED" : "ANSWER_VALIDATION_REJECTED");
            if (!valid) {
                return rejected(draft, proposal.id(), !proposal.disposition().equals("APPROVED"));
            }
            return completed(
                    new Suggested(
                            proposal.id(),
                            draft.text(),
                            proposal.disposition().equals("APPROVED")
                                    ? "Suggested wording requires your review. Your saved facts remain confirmed; only this answer needs approval."
                                    : "Suggested wording requires your review. Confirm your own experience with Save & Continue; no external proof is required.",
                            true,
                            draft.provider(),
                            draft.model(),
                            !proposal.disposition().equals("APPROVED")),
                    draft,
                    Boolean.TRUE.equals(input.rewrite()),
                    input.previousAnswer());
        } catch (WritingIntelligenceProvider.Failure unavailable) {
            return writingFailure(
                    proposal.id(), !proposal.disposition().equals("APPROVED"), unavailable);
        }
    }

    private ExperienceSummary experienceSummary(
            Long app, ObservedQuestion q, ExperienceQuestion meaning, Decision decision) {
        String value = approvedDuration(app, q);
        if (value == null
                && decision.experience() != null
                && decision.knowledgeId() != null
                && knowledge.approvedFor(ExperienceQuestion.topicKey(meaning.topic())).stream()
                        .anyMatch(
                                v ->
                                        v.id().equals(decision.knowledgeId())
                                                && compatible(v, meaning))) {
            value = decision.experience().duration().stripTrailingZeros().toPlainString();
        }
        var format = ExperienceAnswerFormat.forDrafting(q, meaning);
        var supporting = supportingExperience(app, meaning);
        boolean enough =
                meaning.category() == ExperienceQuestion.Category.PROJECT
                        ? !supporting.isEmpty()
                        : value != null;
        String explanation =
                switch (format) {
                    case DURATION ->
                            "Use the factual duration. Optional wording requires a verified text contract; other experience remains separate from this fact.";
                    case EXACT_CHOICE ->
                            "Use the exact supported employer choice. Additional experience does not change the confirmed duration.";
                    case AMBIGUOUS ->
                            "The saved employer evidence does not establish that explanatory text is permitted. Keep the literal answer; inspect the form before enriching it.";
                    case CONTEXTUAL_DURATION ->
                            "Optional wording can start with the factual number. Employer-form compatibility is checked separately before automated entry.";
                    case EXPLANATION ->
                            "The employer permits explanation. Relevant experience may inform optional wording without changing its category or duration. Your approved answer stays unchanged until you approve an edit.";
                };
        return new ExperienceSummary(
                meaning.category().name(),
                value,
                format.name(),
                supporting,
                format.permitsProse() && enough && decision.aiAllowed(),
                explanation);
    }

    private String approvedDuration(Long app, ObservedQuestion q) {
        var values =
                jdbc.queryForList(
                        "select approved_answer from application_questions where application_id=? and external_question_key=? and status='APPROVED' and observed_fingerprint=?",
                        String.class,
                        app,
                        q.getExternalQuestionId(),
                        q.getQuestionFingerprint());
        if (values.size() != 1
                || values.getFirst() == null
                || facts.staleExperienceAnswer(app, q, values.getFirst())) {
            return null;
        }
        try {
            var value = new BigDecimal(values.getFirst().strip());
            return value.signum() < 0 ? null : value.stripTrailingZeros().toPlainString();
        } catch (NumberFormatException notDuration) {
            return null;
        }
    }

    private List<WritingIntelligenceProvider.Evidence> supportingExperience(
            Long app, ExperienceQuestion question) {
        List<WritingIntelligenceProvider.Evidence> result = new ArrayList<>();
        try {
            var material = resumeContexts.resolve(applications.findById(app).orElseThrow());
            var resume = resumeExtractions.requireStructure(material.getId());
            String key = ExperienceQuestion.topicKey(question.topic());
            for (int i = 0; i < resume.projects().size() && result.size() < 6; i++) {
                var project = resume.projects().get(i);
                if (project.provenance() == null
                        || project.technologies().stream()
                                .noneMatch(t -> ExperienceQuestion.topicKey(t).equals(key))) {
                    continue;
                }
                // A résumé project alone proves neither payment nor professional duration.
                String section =
                        Objects.toString(project.provenance().sourceSection(), "")
                                .toLowerCase(Locale.ROOT);
                String category =
                        section.contains("personal")
                                ? "Personal project"
                                : section.contains("open source") || section.contains("open-source")
                                        ? "Open-source project"
                                        : section.contains("bootcamp")
                                                ? "Bootcamp project"
                                                : "Résumé project";
                String text =
                        category
                                + ": "
                                + project.name()
                                + " uses "
                                + question.topic()
                                + ". "
                                + Objects.toString(project.description(), "");
                result.add(
                        new WritingIntelligenceProvider.Evidence(
                                "RESUME:" + material.getId() + ":PROJECT:" + i,
                                "APPLICANT_PROJECT",
                                text,
                                resumeSource(
                                        material,
                                        project.name(),
                                        projectClassification(project.provenance()),
                                        project.technologies(),
                                        project.provenance())));
            }
        } catch (BusinessValidationException unavailable) {
            /* No extraction or employer contact on this read-only path. */
        }
        for (var fact : knowledge.approvedFor(ExperienceQuestion.topicKey(question.topic()))) {
            var experience = fact.meaning().experience();
            if (experience == null
                    || !"APPLICANT_CONFIRMED".equals(experience.verificationStatus())
                    || !"GLOBAL".equals(experience.scope())) {
                continue;
            }
            String description = Objects.toString(experience.workDescription(), "").strip();
            if (result.size() < 10 && (!description.isBlank() || !experience.professional())) {
                String context =
                        experience.context().name().toLowerCase(Locale.ROOT).replace('_', ' ');
                String text =
                        description.isBlank()
                                ? "Applicant-confirmed experience context: "
                                        + context
                                        + ". This does not establish an additional duration."
                                : context + ": " + description;
                result.add(
                        new WritingIntelligenceProvider.Evidence(
                                "KNOWLEDGE:" + fact.id() + ":CONTEXT",
                                "APPLICANT_EXPERIENCE_CONTEXT",
                                text,
                                new WritingIntelligenceProvider.EvidenceSource(
                                        question.topic(),
                                        experience.context().name(),
                                        List.of(),
                                        "KNOWLEDGE:" + fact.id(),
                                        null,
                                        null,
                                        null,
                                        null)));
            }
        }
        return List.copyOf(result);
    }

    /** Optional wording only. Never changes facts, answers, tasks, or execution authority. */
    public Suggested contextualDraft(Long app, ContextDraft input) {
        return contextualDraft(app, input, null);
    }

    public Suggested contextualDraft(Long app, ContextDraft input, UUID invocation) {
        // A wording suggestion does not mutate the application. Avoid holding its write lock
        // across provider calls and independently committed writing-journal records.
        var application = applications.findById(app).orElseThrow();
        if (!Set.of("SAVED", "PREPARING").contains(application.getStatus().name())) {
            throw error("This application's historical answers are preserved.");
        }
        var q = current(app, input.externalId(), input.expectedFingerprint());
        var meaning =
                ExperienceQuestion.parse(q.getQuestionText(), q.getAnswerType())
                        .orElseThrow(() -> error("The employer's experience question is unclear."));
        var decision = get(app, input.externalId(), input.expectedFingerprint(), invocation);
        if (input.style() != null) {
            AnswerStylePolicy.select(
                    new AnswerStylePolicy.Options(
                            decision.handling().answerStyles(),
                            decision.handling().recommendedStyle()),
                    input.style());
        }
        var summary = decision.summary();
        if (summary == null || !summary.narrativeAvailable()) {
            throw error(
                    "Explanatory writing is not established for this question, or the requested fact is missing. Keep the existing answer.");
        }
        boolean contextual =
                ExperienceAnswerFormat.forDrafting(q, meaning)
                        == ExperienceAnswerFormat.CONTEXTUAL_DURATION;
        var evidence =
                decision.experience() != null
                        ? experienceWritingEvidence(
                                app, q, meaning, decision.experience(), contextual, invocation)
                        : generalWritingEvidence(
                                app, q, summary.requestedValue(), contextual, invocation);
        var selected =
                AnswerStylePolicy.select(
                        AnswerStylePolicy.options(
                                q,
                                decision.handling().format(),
                                decision.aiAllowed(),
                                relevantContext(evidence)),
                        input.style());
        if (selected == AnswerStyle.DIRECT) {
            if (summary.requestedValue() == null) {
                throw error("Supply the requested factual answer.");
            }
            return new Suggested(
                    null,
                    summary.requestedValue(),
                    "Direct answer prepared without AI writing.",
                    false,
                    null,
                    null,
                    false);
        }
        try {
            var draft =
                    writeAnswer(
                            app,
                            q,
                            evidence,
                            writingInstruction(q, summary.requestedValue(), contextual),
                            Boolean.TRUE.equals(input.fresh()),
                            input.style(),
                            Boolean.TRUE.equals(input.rewrite()),
                            input.previousAnswer(),
                            invocation);
            boolean valid =
                    !(!draft.recommended()
                            || !draft.factuality().passed()
                            || !fits(q, draft.text())
                            || contextual
                                    && !contextualAnswer(
                                            q, draft.text(), summary.requestedValue(), evidence));
            writing.clarifiedValidation(
                    app, draft, valid ? "ACCEPTED" : "ANSWER_VALIDATION_REJECTED");
            if (!valid) {
                return rejected(draft, null, false);
            }
            return completed(
                    new Suggested(
                            null,
                            draft.text(),
                            "Optional suggested wording. Review or edit it, then use the existing Save & Continue to approve this answer. Your confirmed facts are unchanged.",
                            true,
                            draft.provider(),
                            draft.model(),
                            false),
                    draft,
                    Boolean.TRUE.equals(input.rewrite()),
                    input.previousAnswer());
        } catch (WritingIntelligenceProvider.Failure unavailable) {
            return writingFailure(null, false, unavailable);
        }
    }

    private List<WritingIntelligenceProvider.Evidence> evidence(
            ExperienceQuestion q, Experience e) {
        String duration =
                "I have "
                        + (e.approximate() ? "approximately " : "")
                        + e.duration().stripTrailingZeros().toPlainString()
                        + " "
                        + e.unit().toLowerCase(Locale.ROOT)
                        + " of "
                        + (q.professional() ? "professional " : "")
                        + "experience with "
                        + q.topic()
                        + ".";
        List<WritingIntelligenceProvider.Evidence> result = new ArrayList<>();
        result.add(
                new WritingIntelligenceProvider.Evidence(
                        "CLARIFIED:DURATION",
                        q.professional()
                                ? "APPLICANT_PROFESSIONAL_DURATION"
                                : "APPLICANT_EXPERIENCE_DURATION",
                        duration));
        if (e.workDescription() != null && !e.workDescription().isBlank()) {
            result.add(
                    new WritingIntelligenceProvider.Evidence(
                            "CLARIFIED:WORK",
                            "APPLICANT_CONFIRMED_CONTEXT",
                            e.workDescription(),
                            new WritingIntelligenceProvider.EvidenceSource(
                                    "Applicant clarification",
                                    e.context().name(),
                                    List.of(),
                                    "QUESTION:"
                                            + Objects.toString(e.questionFingerprint(), "CURRENT"),
                                    null,
                                    null,
                                    null,
                                    null)));
        }
        result.add(
                new WritingIntelligenceProvider.Evidence(
                        "CLARIFIED:CONTEXT",
                        "APPLICANT_EXPERIENCE_CONTEXT",
                        e.context().name().replace('_', ' ')
                                + (e.organization() == null ? "" : " at " + e.organization())));
        return List.copyOf(result);
    }

    public QuestionReviewService.Packet confirm(Long app, Confirmation input) {
        requireActive(app);
        var q = current(app, input.externalId(), input.expectedFingerprint());
        if (knowledge.history().stream()
                .anyMatch(
                        v ->
                                Objects.equals(v.id(), input.knowledgeId())
                                        && v.meaning().experience() == null)) {
            return confirmGeneral(app, q, input);
        }
        var proposal =
                knowledge.history().stream()
                        .filter(
                                v ->
                                        Objects.equals(v.id(), input.knowledgeId())
                                                && (sameQuestion(v, app, q)
                                                        || v.disposition().equals("APPROVED")
                                                                && ExperienceQuestion.parse(
                                                                                q.getQuestionText(),
                                                                                q.getAnswerType())
                                                                        .map(
                                                                                topic ->
                                                                                        v.topic()
                                                                                                        .equals(
                                                                                                                ExperienceQuestion
                                                                                                                        .topicKey(
                                                                                                                                topic
                                                                                                                                        .topic()))
                                                                                                && compatible(
                                                                                                        v,
                                                                                                        topic)
                                                                                                && knowledge
                                                                                                        .approvedFor(
                                                                                                                v
                                                                                                                        .topic())
                                                                                                        .stream()
                                                                                                        .anyMatch(
                                                                                                                a ->
                                                                                                                        a.id().equals(
                                                                                                                                        v
                                                                                                                                                .id())))
                                                                        .orElse(false)))
                        .findFirst()
                        .orElseThrow(
                                () ->
                                        error(
                                                "This clarification belongs to another question or earlier form version."));
        var activeIds =
                knowledge.approvedFor(proposal.topic()).stream()
                        .map(View::id)
                        .collect(java.util.stream.Collectors.toSet());
        var previousConfirmation =
                knowledge.history().stream()
                        .filter(
                                v ->
                                        Objects.equals(v.parentRevisionId(), proposal.id())
                                                && v.disposition().equals("APPROVED"))
                        .findFirst()
                        .orElse(null);
        if (proposal.disposition().equals("APPROVED") && !activeIds.contains(proposal.id())
                || previousConfirmation != null && !activeIds.contains(previousConfirmation.id())) {
            throw error("The saved experience fact changed. Reload before approving this answer.");
        }
        if (!input.factsConfirmed() && !proposal.disposition().equals("APPROVED")) {
            throw error("Confirm the factual duration and experience context before saving.");
        }
        if (!Set.of("PROPOSED", "APPROVED").contains(proposal.disposition())) {
            throw error("This clarification is unavailable.");
        }
        var question =
                ExperienceQuestion.parse(q.getQuestionText(), q.getAnswerType())
                        .orElseThrow(() -> error("The question meaning changed."));
        if (!ExperienceAnswerFormat.forDrafting(q, question).permitsProse()
                && !Objects.equals(
                        QuestionReviewValues.valid(q, input.answer(), false),
                        formatValue(q, question, proposal.meaning().experience()))) {
            throw error("The answer must match the duration you confirmed.");
        }
        if (ExperienceAnswerFormat.forDrafting(q, question)
                        == ExperienceAnswerFormat.CONTEXTUAL_DURATION
                && !contextualDurationMatches(
                        q,
                        input.answer(),
                        proposal.meaning().experience().duration().toPlainString())) {
            throw error("Keep the exact factual duration at the start of this answer.");
        }
        if (!fits(q, input.answer())) {
            throw error("Your answer exceeds the employer control’s observed length limit.");
        }
        var write =
                new QuestionReviewService.Write(
                        input.externalId(), input.expectedFingerprint(), input.answer());
        review.save(app, write);
        if (!Boolean.TRUE.equals(input.deferApproval())) {
            review.approve(app, write);
        }
        Long confirmedKnowledgeId =
                knowledge.history().stream()
                        .filter(
                                v ->
                                        Objects.equals(v.parentRevisionId(), proposal.id())
                                                && v.disposition().equals("APPROVED"))
                        .map(View::id)
                        .findFirst()
                        .orElse(proposal.id());
        if (proposal.disposition().equals("PROPOSED")
                && knowledge.history().stream()
                        .noneMatch(
                                v ->
                                        Objects.equals(v.parentRevisionId(), proposal.id())
                                                && v.disposition().equals("APPROVED"))) {
            var m = proposal.meaning();
            var e = m.experience();
            Long engagement = retainEngagement(proposal, e);
            var bound =
                    new Experience(
                            e.duration(),
                            e.unit(),
                            e.approximate(),
                            e.context(),
                            e.organization(),
                            e.workDescription(),
                            e.startDate(),
                            e.endDate(),
                            e.scope(),
                            engagement,
                            e.evidenceSource(),
                            e.verificationStatus(),
                            e.verifiedAt(),
                            app,
                            input.externalId(),
                            input.expectedFingerprint(),
                            PreparationAuthorityService.answerHash(input.answer()));
            var confirmed =
                    new Meaning(
                            m.firstUseTimeframe(),
                            m.approximateDuration(),
                            m.professionalDuration(),
                            m.frequency(),
                            m.recency(),
                            m.usageContexts(),
                            m.supportingProjects(),
                            m.supportingEmployment(),
                            m.training(),
                            m.interpretations(),
                            bound);
            confirmedKnowledgeId =
                    knowledge
                            .save(
                                    new ApplicantKnowledgeService.Input(
                                            proposal.topic(),
                                            ApplicantKnowledgeService.Kind.SKILL,
                                            proposal.originalLanguage(),
                                            confirmed,
                                            Disposition.APPROVED,
                                            proposal.id(),
                                            null))
                            .id();
        }
        if (!Boolean.TRUE.equals(input.deferApproval())) {
            answerHistory.bindKnowledge(
                    app,
                    input.externalId(),
                    confirmedKnowledgeId,
                    input.expectedFingerprint(),
                    PreparationAuthorityService.answerHash(input.answer()));
        }
        // Existing controller reconciliation/handback resumes the original owning operation.
        return review.get(app);
    }

    private Long retainEngagement(View proposal, Experience e) {
        if (e.engagementRevisionId() != null
                || e.workDescription() == null
                || e.workDescription().isBlank()) {
            return e.engagementRevisionId();
        }
        String description =
                e.context().name().replace('_', ' ')
                        + (e.organization() == null ? "" : " at " + e.organization())
                        + ": "
                        + e.workDescription();
        String topic =
                "engagement_"
                        + PreparationAuthorityService.answerHash(
                                        description
                                                + "|"
                                                + e.scope()
                                                + "|"
                                                + e.startDate()
                                                + "|"
                                                + e.endDate())
                                .substring(0, 40);
        var saved = knowledge.approvedFor(topic);
        if (saved.size() == 1) {
            return saved.getFirst().id();
        }
        var meaning =
                new Meaning(
                        null,
                        null,
                        null,
                        null,
                        null,
                        List.of("EXPERIENCE_ENGAGEMENT", "CONTEXT:" + e.context().name()),
                        List.of(),
                        List.of(),
                        null,
                        List.of());
        return knowledge
                .save(
                        new ApplicantKnowledgeService.Input(
                                topic,
                                ApplicantKnowledgeService.Kind.CAREER_STORY,
                                description,
                                meaning,
                                Disposition.APPROVED,
                                null,
                                null))
                .id();
    }

    private String formatValue(ObservedQuestion q, ExperienceQuestion question, Experience e) {
        String scalar =
                question.usage()
                        ? Boolean.toString(e.duration().signum() > 0)
                        : e.durationIn(question.unit()).stripTrailingZeros().toPlainString();
        if (q.getAnswerType() != AnswerType.SINGLE_SELECT) {
            return scalar;
        }
        var labels =
                new HashSet<>(
                        List.of(
                                scalar,
                                scalar + " " + question.unit().toLowerCase(Locale.ROOT),
                                scalar
                                        + " "
                                        + (question.unit().equals("YEARS") ? "year" : "month")));
        if (question.usage()) {
            labels.add(e.duration().signum() > 0 ? "yes" : "no");
        }
        var choices =
                q.getOptions().stream()
                        .filter(ObservedOption::isActive)
                        .filter(
                                o ->
                                        labels.contains(
                                                        o.getOptionLabel()
                                                                .strip()
                                                                .toLowerCase(Locale.ROOT))
                                                || labels.contains(o.getOptionValue()))
                        .toList();
        if (choices.size() != 1) {
            throw error(
                    "The confirmed fact does not match one exact employer option. Review the current choices; CareerOS will not guess a range.");
        }
        return choices.getFirst().getOptionValue();
    }

    private boolean fits(ObservedQuestion q, String answer) {
        return answer != null
                && answer.length() <= 10000
                && (q.getFieldEvidence() == null
                        || q.getFieldEvidence().maxLength() == null
                        || answer.length() <= q.getFieldEvidence().maxLength());
    }

    private void requireActive(Long app) {
        var application = applications.lockForMaterialSelectionById(app).orElseThrow();
        if (!Set.of("SAVED", "PREPARING").contains(application.getStatus().name())) {
            throw error(
                    "This application's submitted or historical answers are preserved. Update reusable facts for future active applications instead.");
        }
    }

    private ObservedQuestion current(Long app, String id, String fingerprint) {
        var q = observed(app, id, fingerprint);
        if (q.getContext() != null
                && q.getContext().classification()
                        == com.chengukargbo.careeros.questions.QuestionContext.FormClassification
                                .UNKNOWN) {
            throw error("Refresh the unclear employer form before answering.");
        }
        return q;
    }

    private ObservedQuestion observed(Long app, String id, String fingerprint) {
        var q =
                facts.currentQuestion(app, id)
                        .orElseThrow(() -> error("This question is no longer active."));
        if (!Objects.equals(q.getQuestionFingerprint(), fingerprint)) {
            throw error("The employer question changed. Reload before confirming facts.");
        }
        return q;
    }

    private BusinessValidationException error(String message) {
        return new BusinessValidationException(message);
    }
}

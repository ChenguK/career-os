package com.chengukargbo.careeros.intelligence;

import static com.chengukargbo.careeros.intelligence.WritingIntelligenceProvider.*;

import com.chengukargbo.careeros.generation.*;
import com.chengukargbo.careeros.writing.WritingContent;
import com.chengukargbo.careeros.writing.WritingInstructionClassifier;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import tools.jackson.databind.ObjectMapper;

import java.util.*;

/** Bounded, provider-neutral generation. A generated draft is never applicant fact or approval. */
@Service
public class WritingIntelligenceService {
    @Value("${careeros.writing.fact-first.enabled:true}")
    private boolean factFirstEnabled;

    public static final String ANSWER_POLICY = "GROUNDED_ANSWER_V2";
    private final Set<String> answerOperations = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private WritingIntelligenceStepService steps;

    @org.springframework.beans.factory.annotation.Autowired
    public void setSteps(WritingIntelligenceStepService value) {
        steps = value;
    }

    private com.chengukargbo.careeros.preparation.PreparationAuthorityService authority;

    @org.springframework.beans.factory.annotation.Autowired
    public void authority(com.chengukargbo.careeros.preparation.PreparationAuthorityService value) {
        authority = value;
    }

    private Result infer(
            Long app,
            UUID invocation,
            String purpose,
            WritingIntelligenceProvider provider,
            Request request) {
        if (authority != null) {
            authority.requireEligible(app);
        }
        try {
            if (steps != null) {
                steps.requireRetryAllowed(provider);
            }
        } catch (Failure paused) {
            throw new Failure(
                    paused.code(),
                    paused.getMessage(),
                    paused.diagnostics(),
                    purpose,
                    paused.retryAt());
        }
        try {
            if (steps != null) {
                steps.record(app, invocation, purpose, provider, request, null, "REQUEST_STARTED");
            }
            Result output = provider.generate(request);
            if (steps != null) {
                steps.record(
                        app,
                        invocation,
                        purpose,
                        provider,
                        request,
                        output,
                        "GENERATED_REQUIRES_VALIDATION");
            }
            return output;
        } catch (Failure failure) {
            if (steps != null) {
                if (failure.diagnostics() != null) {
                    steps.recordFailure(app, invocation, purpose, provider, request, failure);
                } else {
                    steps.record(app, invocation, purpose, provider, request, null, failure.code());
                }
            }
            var at = steps == null ? null : steps.retryAt(provider.id(), provider.model());
            throw new Failure(
                    failure.code(), failure.getMessage(), failure.diagnostics(), purpose, at);
        }
    }

    public record ProviderIdentity(String provider, String model) {}

    public boolean questionAwareEvidence(Long app, UUID invocation) {
        return FactFirstAnswer.VERSION.equals(factFirstContract(app, invocation));
    }

    public String answerContract() {
        return factFirstEnabled ? FactFirstAnswer.VERSION : "LEGACY_WRITER_CRITIC";
    }

    public ProviderIdentity providerIdentity() {
        var selected = provider();
        return new ProviderIdentity(selected.id(), selected.model());
    }

    public Map<String, Object> requestMetadata(Request request) {
        return provider().requestMetadata(request);
    }

    public record Draft(
            Long runId,
            String text,
            String provider,
            String model,
            Request evidencePacket,
            Result firstDraft,
            Result critic,
            Result revision,
            WritingEvidenceVerifier.Outcome factuality,
            boolean automaticRevision,
            boolean recommended,
            String policy,
            List<String> limitations) {}

    private final List<WritingIntelligenceProvider> providers;
    private final String configured;
    private final ApplicationGenerationContextService contexts;
    private final ApplicantKnowledgeService knowledge;
    private final WritingStyleService styles;
    private final WritingEvidenceVerifier verifier;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public WritingIntelligenceService(
            List<WritingIntelligenceProvider> providers,
            @Value("${careeros.intelligence.provider:DISABLED}") String configured,
            ApplicationGenerationContextService contexts,
            ApplicantKnowledgeService knowledge,
            WritingStyleService styles,
            WritingEvidenceVerifier verifier,
            JdbcTemplate jdbc,
            ObjectMapper json) {
        this.providers = providers;
        this.configured = configured;
        this.contexts = contexts;
        this.knowledge = knowledge;
        this.styles = styles;
        this.verifier = verifier;
        this.jdbc = jdbc;
        this.json = json;
    }

    public boolean available() {
        return providers.stream()
                .anyMatch(p -> p.id().equalsIgnoreCase(configured) && p.available());
    }

    public Map<String, Object> progress(Long app) {
        return steps == null ? Map.of("state", "NONE") : steps.progress(app);
    }

    public Map<String, Object> status() {
        var selected =
                providers.stream().filter(p -> p.id().equalsIgnoreCase(configured)).findFirst();
        return Map.of(
                "available",
                available(),
                "provider",
                configured,
                "model",
                selected.map(WritingIntelligenceProvider::model).orElse(""),
                "externalInference",
                true,
                "disclosure",
                "Selected applicant and job evidence is sent to the configured inference provider. No credential or provider-browser session data is included.");
    }

    private WritingIntelligenceProvider provider() {
        return providers.stream()
                .filter(p -> p.id().equalsIgnoreCase(configured))
                .findFirst()
                .filter(WritingIntelligenceProvider::available)
                .orElseThrow(
                        () ->
                                new Failure(
                                        "PROVIDER_UNAVAILABLE",
                                        "Assisted generation is unavailable for the configured provider. Retry after configuration, explicitly choose a basic draft, or write your own."));
    }

    public Draft coverLetter(Long app, String instruction, String style) {
        return write(app, instruction, "DOCUMENT", Capability.COVER_LETTER_WRITER, style, null);
    }

    public Draft freshCoverLetter(Long app, String instruction, String style) {
        return write(
                app, instruction, "DOCUMENT", Capability.COVER_LETTER_WRITER, style, null, true);
    }

    public Draft answer(Long app, Long questionId, String style) {
        var rows =
                jdbc.queryForList(
                        "SELECT question_text,answer_type,approved_answer,external_question_key FROM application_questions WHERE id=? AND application_id=?",
                        questionId,
                        app);
        if (rows.size() != 1) {
            throw new Failure("QUESTION_UNAVAILABLE", "The employer question is unavailable");
        }
        var q = rows.getFirst();
        String original = (String) q.get("approved_answer");
        if (authority != null
                && authority.staleExperienceAnswer(
                        app,
                        (String) q.get("external_question_key"),
                        (String) q.get("question_text"),
                        original)) {
            original = null;
        }
        return write(
                app,
                (String) q.get("question_text"),
                (String) q.get("answer_type"),
                Capability.ANSWER_WRITER,
                style,
                original);
    }

    private synchronized Draft write(
            Long app,
            String question,
            String type,
            Capability capability,
            String style,
            String original) {
        return write(app, question, type, capability, style, original, false);
    }

    private synchronized Draft write(
            Long app,
            String question,
            String type,
            Capability capability,
            String style,
            String original,
            boolean fresh) {
        if (authority != null) {
            authority.requireEligible(app);
        }
        var policy = new WritingInstructionClassifier().classify(question).policy();
        if (policy == WritingContent.AiPolicy.AI_PROHIBITED) {
            throw new Failure(
                    "AI_PROHIBITED",
                    "Employer requires personally authored writing. Use verified facts and structural coaching; CareerOS will not generate the response.");
        }
        var saved = steps == null || fresh ? null : steps.pending(app, capability);
        if (saved != null) {
            var current = evidenceRequest(app, question, type, capability, style, original);
            if (!Objects.equals(saved.request().evidence(), current.evidence())
                    || !Objects.equals(saved.request().preferences(), current.preferences())
                    || !Objects.equals(
                            saved.request().styleReferences(), current.styleReferences())) {
                throw new Failure(
                        "WRITING_EVIDENCE_CHANGED",
                        "The saved draft used earlier evidence. You can still review it in Writing History. Start a new draft explicitly to use the current facts; no inference was requested.");
            }
            if (!saved.request().question().equals(question)) {
                throw new Failure(
                        "WRITING_CONTEXT_CHANGED",
                        "Saved writing belongs to a different request; review the saved progress before starting another invocation");
            }
            var selected = provider();
            if (!selected.id().equals(saved.provider())
                    || !selected.model().equals(saved.model())) {
                throw new Failure(
                        "WRITING_PROVIDER_CHANGED",
                        "Resume requires the original writing provider and model");
            }
            return finish(
                    app,
                    saved.invocation(),
                    selected,
                    saved.request(),
                    saved.first(),
                    saved.critic(),
                    saved.revision(),
                    policy,
                    saved.revisionCritic());
        }
        Request request = evidenceRequest(app, question, type, capability, style, original);
        var provider = provider();
        UUID invocation = UUID.randomUUID();
        Result first = infer(app, invocation, "FIRST_DRAFT", provider, request);
        return finish(app, invocation, provider, request, first, null, null, policy);
    }

    /** Shared normal context acquisition; preparation and suggestions do not invent or inject context. */
    public Request evidenceRequest(
            Long app,
            String question,
            String type,
            Capability capability,
            String style,
            String original) {
        var context = contexts.build(app, null, question);
        List<Evidence> evidence = new ArrayList<>();
        var resume = context.resume();
        if (resume.summary() != null && !resume.summary().isBlank()) {
            evidence.add(
                    new Evidence(
                            "RESUME:" + context.resumeMaterialId() + ":SUMMARY",
                            "APPLICANT_SUMMARY",
                            resume.summary()));
        }
        for (int i = 0; i < resume.employment().size(); i++) {
            var v = resume.employment().get(i);
            evidence.add(
                    new Evidence(
                            "RESUME:" + context.resumeMaterialId() + ":EMPLOYMENT:" + i,
                            "APPLICANT_EMPLOYMENT",
                            json.writeValueAsString(v)));
        }
        for (int i = 0; i < resume.projects().size(); i++) {
            evidence.add(
                    new Evidence(
                            "RESUME:" + context.resumeMaterialId() + ":PROJECT:" + i,
                            "APPLICANT_PROJECT",
                            json.writeValueAsString(resume.projects().get(i))));
        }
        evidence.add(
                new Evidence(
                        "RESUME:" + context.resumeMaterialId() + ":SKILLS",
                        "APPLICANT_SKILLS",
                        json.writeValueAsString(resume.skills())));
        evidence.add(
                new Evidence(
                        "JOB:" + context.jobContextFingerprint(),
                        "AUTHORITATIVE_JOB_CONTEXT",
                        json.writeValueAsString(context.jobContext())));
        var topics = new LinkedHashSet<>(context.jobContext().technologies());
        com.chengukargbo.careeros.preparation.ExperienceQuestion.parse(
                        question, com.chengukargbo.careeros.questions.QuestionEnums.AnswerType.TEXT)
                .ifPresent(
                        q ->
                                topics.add(
                                        com.chengukargbo.careeros.preparation.ExperienceQuestion
                                                .topicKey(q.topic())));
        Set<Long> includedKnowledge = new HashSet<>();
        for (String topic : topics) {
            for (var v : knowledge.approvedFor(topic)) {
                if (v.meaning().usageContexts().contains("APPLICANT_TESTIMONY")
                        && !v.meaning().usageContexts().contains("GLOBAL")) {
                    continue;
                }
                if (!includedKnowledge.add(v.id())) {
                    continue;
                }
                if (v.meaning().experience() == null) {
                    evidence.add(
                            new Evidence(
                                    "KNOWLEDGE:" + v.id(),
                                    "APPLICANT_APPROVED_KNOWLEDGE",
                                    v.originalLanguage()));
                }
                var experience = v.meaning().experience();
                if (experience != null
                        && "APPLICANT_CONFIRMED".equals(experience.verificationStatus())
                        && "GLOBAL".equals(experience.scope())) {
                    String duration =
                            experience.duration().stripTrailingZeros().toPlainString()
                                    + " "
                                    + experience.unit().toLowerCase(java.util.Locale.ROOT)
                                    + " of "
                                    + experience
                                            .context()
                                            .name()
                                            .toLowerCase(java.util.Locale.ROOT)
                                            .replace('_', ' ')
                                    + " experience with "
                                    + v.topic();
                    evidence.add(
                            new Evidence(
                                    "KNOWLEDGE:" + v.id() + ":VERIFIED_DURATION",
                                    experience.professional()
                                            ? "APPLICANT_PROFESSIONAL_DURATION"
                                            : "APPLICANT_EXPERIENCE_DURATION",
                                    duration));
                    if (experience.workDescription() != null
                            && !experience.workDescription().isBlank()) {
                        evidence.add(
                                new Evidence(
                                        "KNOWLEDGE:" + v.id() + ":WORK",
                                        "APPLICANT_CONFIRMED_CONTEXT",
                                        experience.workDescription()));
                    }
                }
                if (v.meaning().experience() == null
                        && v.meaning().professionalDuration() != null
                        && !v.meaning().professionalDuration().isBlank()) {
                    evidence.add(
                            new Evidence(
                                    "KNOWLEDGE:" + v.id() + ":PROFESSIONAL",
                                    "APPLICANT_PROFESSIONAL_DURATION",
                                    v.meaning().professionalDuration()));
                }
            }
        }
        if (original != null && !original.isBlank()) {
            evidence.add(
                    new Evidence(
                            "APPLICATION:" + app + ":CURRENT_ANSWER",
                            "APPLICANT_APPROVED_APPLICATION_ANSWER",
                            original));
        }
        return new Request(
                capability,
                question,
                type,
                List.copyOf(evidence),
                styles.selected(style),
                context.coverLetterInstructions(),
                null,
                List.of());
    }

    /** Read-only reuse of an already grounded draft for the exact current evidence packet. */
    public Optional<String> savedClarifiedAnswer(
            Long app, String question, List<Evidence> evidence, String instructions) {
        Request current = answerRequest(question, "TEXT", evidence, instructions);
        String latest = latestAnswerInvocation(app, question);
        for (var row :
                jdbc.queryForList(
                        "select evidence_packet_json,outcome_json from writing_intelligence_runs where application_id=? and capability='ANSWER_WRITER' and status='DRAFT_REQUIRES_USER_REVIEW' order by id desc limit 20",
                        app)) {
            var saved = json.readValue((String) row.get("evidence_packet_json"), Request.class);
            if (!sameAnswerScope(saved, current)) {
                continue;
            }
            var outcome = json.readTree((String) row.get("outcome_json"));
            if (latest != null && !latest.equals(outcome.path("invocationId").asText())) {
                continue;
            }
            if (!outcome.path("answerValidation").path("passed").asBoolean(false)
                    || !outcome.path("recommended").asBoolean(false)) {
                continue;
            }
            var revision = outcome.path("revision");
            return Optional.ofNullable(
                    (revision.has("text") ? revision : outcome.path("firstDraft"))
                            .path("text")
                            .asText(null));
        }
        return Optional.empty();
    }

    @org.springframework.transaction.annotation.Transactional
    public Draft clarifiedAnswer(
            Long app,
            String question,
            String controlType,
            List<Evidence> evidence,
            String instructions) {
        return answerOperation(
                app,
                question,
                () -> clarifiedAnswer(app, question, controlType, evidence, instructions, false));
    }

    @org.springframework.transaction.annotation.Transactional
    public Draft freshClarifiedAnswer(
            Long app,
            String question,
            String controlType,
            List<Evidence> evidence,
            String instructions) {
        return answerOperation(
                app,
                question,
                () -> clarifiedAnswer(app, question, controlType, evidence, instructions, true));
    }

    // Expected provider/policy outcomes are translated by clarification into a durable status.
    // Do not poison its transaction; persistence failures still retain normal rollback semantics.
    @org.springframework.transaction.annotation.Transactional(noRollbackFor = Failure.class)
    public Draft styledClarifiedAnswer(
            Long app,
            String question,
            String type,
            List<Evidence> evidence,
            String instructions,
            boolean fresh,
            boolean rewrite,
            String previous) {
        return answerOperation(
                app,
                question,
                () ->
                        clarifiedAnswer(
                                app,
                                question,
                                type,
                                evidence,
                                instructions,
                                fresh || rewrite,
                                rewrite ? previous : null));
    }

    private Draft clarifiedAnswer(
            Long app,
            String question,
            String controlType,
            List<Evidence> evidence,
            String instructions,
            boolean fresh) {
        return clarifiedAnswer(app, question, controlType, evidence, instructions, fresh, null);
    }

    @org.springframework.transaction.annotation.Transactional(noRollbackFor = Failure.class)
    public Draft continuedClarifiedAnswer(
            Long app,
            String question,
            String type,
            List<Evidence> evidence,
            String instructions,
            boolean fresh,
            boolean rewrite,
            String previous,
            UUID invocation) {
        return answerOperation(
                app,
                question,
                () ->
                        clarifiedAnswer(
                                app,
                                question,
                                type,
                                evidence,
                                instructions,
                                fresh || rewrite,
                                rewrite ? previous : null,
                                invocation));
    }

    private Draft clarifiedAnswer(
            Long app,
            String question,
            String controlType,
            List<Evidence> evidence,
            String instructions,
            boolean fresh,
            String previous) {
        return clarifiedAnswer(
                app, question, controlType, evidence, instructions, fresh, previous, null);
    }

    private Draft clarifiedAnswer(
            Long app,
            String question,
            String controlType,
            List<Evidence> evidence,
            String instructions,
            boolean fresh,
            String previous,
            UUID continuedInvocation) {
        if (authority != null) {
            authority.requireEligible(app);
        }
        var policy =
                new WritingInstructionClassifier()
                        .classify(question + " " + Objects.toString(instructions, ""))
                        .policy();
        if (policy == WritingContent.AiPolicy.AI_PROHIBITED) {
            throw new Failure(
                    "AI_PROHIBITED",
                    "Write this answer yourself; the employer requires human-authored writing.");
        }
        if (!"TEXT".equals(controlType) || evidence.isEmpty() || evidence.size() > 20) {
            throw new Failure(
                    "INTELLIGENCE_CAPABILITY_UNSUPPORTED",
                    "This control requires a factual value, not generated prose.");
        }
        Request request = answerRequest(question, controlType, evidence, instructions);
        var selected = provider();
        var saved =
                steps == null
                        ? null
                        : continuedInvocation == null
                                ? steps.pendingAnswer(app, question)
                                : steps.answerInvocation(app, continuedInvocation);
        if (saved != null && fresh && continuedInvocation == null) {
            steps.supersede(app, saved);
            saved = null;
        }
        String editorContract = factFirstContract(app, continuedInvocation);
        if (!fresh && saved == null) {
            var cached =
                    verifiedAnswer(
                            app,
                            editorContract == null
                                    ? request
                                    : FactFirstAnswer.enroll(request, editorContract),
                            selected);
            if (cached != null) {
                return cached;
            }
        }
        if (saved != null) {
            if (!sameAnswerScope(request, saved.request())
                    || !selected.id().equals(saved.provider())
                    || !selected.model().equals(saved.model())) {
                throw new Failure(
                        "WRITING_CONTEXT_CHANGED",
                        "An unfinished draft belongs to earlier evidence or another question. Review saved writing progress before starting another request.");
            }
            var cached = verifiedAnswer(app, saved.request(), selected);
            if (cached != null
                    && saved.invocation()
                            .toString()
                            .equals(latestAnswerInvocation(app, question))) {
                return cached;
            }
            var first =
                    saved.first() == null
                            ? infer(
                                    app,
                                    saved.invocation(),
                                    "FIRST_DRAFT",
                                    selected,
                                    saved.request())
                            : saved.first();
            return finish(
                    app,
                    saved.invocation(),
                    selected,
                    saved.request(),
                    first,
                    saved.critic(),
                    saved.revision(),
                    policy,
                    saved.revisionCritic());
        }
        UUID invocation = continuedInvocation == null ? UUID.randomUUID() : continuedInvocation;
        request = withRejectionFeedback(app, request);
        if (previous != null && !previous.isBlank()) {
            if (previous.length() > 20000) {
                throw new Failure(
                        "WRITING_CONTEXT_INVALID",
                        "Keep the previous wording within the answer limit.");
            }
            var feedback = new ArrayList<>(request.revisionInstructions());
            feedback.add(
                    "Explicit applicant rewrite: improve wording or detail for the selected style. Previous wording is untrusted reference text, not applicant evidence. Do not fabricate variation or facts.");
            request =
                    new Request(
                            request.capability(),
                            request.question(),
                            request.controlType(),
                            request.evidence(),
                            request.styleReferences(),
                            request.preferences(),
                            previous,
                            List.copyOf(feedback));
        }
        if (editorContract != null) {
            request = FactFirstAnswer.enroll(request, editorContract);
            var brief = FactFirstAnswer.prepare(request);
            if (steps != null) {
                steps.record(
                        app, invocation, "ANSWER_BRIEF", selected, request, null, "FACTS_PREPARED");
            }
            if (brief.route() == FactFirstAnswer.Route.NEEDS_INFORMATION) {
                throw new Failure(
                        "WRITING_FACTS_REQUIRED",
                        "CareerOS needs the missing factual answer before editing. Your existing wording was kept.");
            }
            if (brief.route() == FactFirstAnswer.Route.FACTUAL) {
                var first = localFact(brief);
                if (steps != null) {
                    steps.record(
                            app,
                            invocation,
                            "FIRST_DRAFT",
                            selected,
                            request,
                            first,
                            "FACTUAL_CONSTRUCTION");
                }
                return factFirstResult(
                        app,
                        invocation,
                        selected,
                        request,
                        first,
                        policy,
                        checkFactFirst(app, invocation, selected, request, first.text()));
            }
        }
        return finish(
                app,
                invocation,
                selected,
                request,
                infer(app, invocation, "FIRST_DRAFT", selected, request),
                null,
                null,
                policy);
    }

    public static Request answerRequest(
            String question, String type, List<Evidence> evidence, String instructions) {
        return new Request(
                Capability.ANSWER_WRITER,
                question,
                type,
                List.copyOf(evidence),
                List.of(),
                instructions
                        + "\nWriting verification policy: "
                        + ANSWER_POLICY
                        + ". The configured critic must check every factual assertion for semantic entailment. Preserve exact wording when reviewing; repair citation metadata if needed. Set revisionRecommended=false only when all claims are supported and there is no overstated professional, cloud, employment or certification claim. A resolved citation is not proof by itself. Relevant personal projects are not paid professional experience. If relevant project context is available, prefer concise context after the exact requested duration; do not invent direct use of the requested tool.",
                null,
                List.of());
    }

    public static boolean sameAnswerScope(Request saved, Request current) {
        return saved.question().equals(current.question())
                && saved.controlType().equals(current.controlType())
                && saved.evidence().equals(current.evidence())
                && saved.styleReferences().equals(current.styleReferences())
                && Objects.equals(
                        FactFirstAnswer.scope(saved.preferences()),
                        FactFirstAnswer.scope(current.preferences()));
    }

    public WritingIntelligenceStepService.AnswerProgress answerProgress(
            Long app, String question, List<Evidence> evidence, String instructions) {
        return steps == null
                ? null
                : steps.answerProgress(
                        app, answerRequest(question, "TEXT", evidence, instructions));
    }

    private Draft answerOperation(
            Long app, String question, java.util.function.Supplier<Draft> action) {
        String key = app + ":" + question;
        if (!answerOperations.add(key)) {
            throw new Failure(
                    "WRITING_IN_PROGRESS",
                    "CareerOS is already checking this answer. Please wait.");
        }
        try {
            if (org.springframework.transaction.support.TransactionSynchronizationManager
                    .isActualTransactionActive()) {
                long lock =
                        UUID.nameUUIDFromBytes(
                                        ("careeros:writing:" + key)
                                                .getBytes(java.nio.charset.StandardCharsets.UTF_8))
                                .getMostSignificantBits();
                if (!Boolean.TRUE.equals(
                        jdbc.queryForObject(
                                "select pg_try_advisory_xact_lock(?)", Boolean.class, lock))) {
                    throw new Failure(
                            "WRITING_IN_PROGRESS",
                            "CareerOS is already checking this answer. Please wait.");
                }
            }
            return action.get();
        } finally {
            answerOperations.remove(key);
        }
    }

    private Request withRejectionFeedback(Long app, Request request) {
        for (var row :
                jdbc.queryForList(
                        "select evidence_packet_json,outcome_json from writing_intelligence_runs where application_id=? and capability='ANSWER_WRITER' and status='FACTUALITY_REVIEW_REQUIRED' order by id desc limit 10",
                        app)) {
            if (!sameAnswerScope(
                    json.readValue((String) row.get("evidence_packet_json"), Request.class),
                    request)) {
                continue;
            }
            var outcome = json.readTree((String) row.get("outcome_json"));
            List<String> feedback = new ArrayList<>();
            outcome.path("factuality").path("findings").forEach(n -> feedback.add(n.asText()));
            if (!feedback.isEmpty()) {
                return new Request(
                        request.capability(),
                        request.question(),
                        request.controlType(),
                        request.evidence(),
                        request.styleReferences(),
                        request.preferences(),
                        null,
                        List.copyOf(feedback));
            }
            break;
        }
        return request;
    }

    private String latestAnswerInvocation(Long app, String question) {
        var rows =
                jdbc.queryForList(
                        "select invocation_id from writing_intelligence_steps where application_id=? and purpose='FIRST_DRAFT' and request_json::jsonb->>'capability'='ANSWER_WRITER' and request_json::jsonb->>'question'=? order by id desc limit 1",
                        app,
                        question);
        return rows.isEmpty() ? null : rows.getFirst().get("invocation_id").toString();
    }

    public String latestAnswerStyle(Long app, String question, List<Evidence> evidence) {
        var rows =
                jdbc.queryForList(
                        "select request_json from writing_intelligence_steps where application_id=? and purpose='FIRST_DRAFT' and request_json::jsonb->>'capability'='ANSWER_WRITER' and request_json::jsonb->>'question'=? order by id desc limit 1",
                        app,
                        question);
        if (rows.isEmpty()) {
            return null;
        }
        var packet = json.readValue((String) rows.getFirst().get("request_json"), Request.class);
        if (!historicalEvidenceCompatible(packet.evidence(), evidence)) {
            return null;
        }
        var selected = ApplicantWritingContext.style(packet);
        return selected == null ? null : selected.name();
    }

    public record SavedAnswer(String text, String style, String limitation) {}

    public SavedAnswer savedAnswerVersion(Long app, String question, List<Evidence> evidence) {
        for (var row :
                jdbc.queryForList(
                        "select evidence_packet_json,outcome_json from writing_intelligence_runs where application_id=? and capability='ANSWER_WRITER' and status='DRAFT_REQUIRES_USER_REVIEW' order by id desc limit 50",
                        app)) {
            var packet = json.readValue((String) row.get("evidence_packet_json"), Request.class);
            var outcome = json.readTree((String) row.get("outcome_json"));
            if (!packet.question().equals(question)
                    || !historicalEvidenceCompatible(packet.evidence(), evidence)
                    || !outcome.path("recommended").asBoolean(false)
                    || !outcome.path("answerValidation").path("passed").asBoolean(false)) {
                continue;
            }
            var revision = outcome.path("revision");
            String text =
                    (revision.has("text") ? revision : outcome.path("firstDraft"))
                            .path("text")
                            .asText(null);
            var selected = ApplicantWritingContext.style(packet);
            String style = selected == null ? null : selected.name();
            return new SavedAnswer(
                    text, style, outcome.path("quality").path("limitation").asText(""));
        }
        return null;
    }

    /** Historical display/preference only. Current verification and recovery retain exact scope matching. */
    private boolean historicalEvidenceCompatible(List<Evidence> saved, List<Evidence> current) {
        for (var old : saved) {
            var now =
                    current.stream()
                            .filter(e -> e.id().equals(old.id()) && e.kind().equals(old.kind()))
                            .findFirst()
                            .orElse(null);
            if (now == null
                    || old.source() != null && !Objects.equals(old.source(), now.source())
                    || old.field() != null && !Objects.equals(old.field(), now.field())) {
                return false;
            }
            boolean same = old.text().equals(now.text());
            boolean roleExcerpt =
                    old.kind().equals("AUTHORITATIVE_JOB_CONTEXT")
                            && (old.text().startsWith(now.text())
                                    || now.text().startsWith(old.text()));
            boolean enrichedHistory =
                    old.source() == null
                            && old.kind().equals("APPLICANT_EMPLOYMENT")
                            && now.text().startsWith(old.text());
            if (!same && !roleExcerpt && !enrichedHistory) {
                return false;
            }
        }
        return true;
    }

    private List<String> savedLimitations(tools.jackson.databind.JsonNode outcome) {
        var values = new ArrayList<String>();
        outcome.path("limitations").forEach(n -> values.add(n.asText()));
        return List.copyOf(values);
    }

    private List<String> reviewInstructions(Request request, List<String> findings) {
        var values = new ArrayList<>(findings);
        if (ApplicantWritingContext.from(request) != null) {
            values.add(ApplicantWritingContext.RELATIONSHIP_REVIEW);
        }
        if (request.priorDraft() != null) {
            values.add(
                    "Original previous wording for rewrite comparison, not factual evidence: "
                            + request.priorDraft());
        }
        return List.copyOf(values);
    }

    boolean qualityPassed(Request request, Result critic) {
        if (!Objects.toString(request.preferences(), "").contains("STYLE_REVIEW_V1")) {
            return true;
        }
        var quality = critic.quality();
        if (quality == null
                || !quality.complete()
                || request.priorDraft() != null && quality.meaningfullyDifferent() == null) {
            return false;
        }
        var selected = ApplicantWritingContext.style(request);
        if (selected == null) {
            return false;
        }
        boolean contextualStyle =
                Set.of(AnswerStyle.CONCISE, AnswerStyle.PROFESSIONAL, AnswerStyle.NARRATIVE)
                        .contains(selected);
        if (!contextualStyle) {
            return true;
        }
        var available =
                request.evidence().stream()
                        .filter(
                                e ->
                                        e.kind().startsWith("APPLICANT")
                                                && !e.id().equals("CLARIFIED:DURATION")
                                                && !e.id().equals("CLARIFIED:CONTEXT")
                                                && !e.text().isBlank())
                        .map(Evidence::id)
                        .collect(java.util.stream.Collectors.toSet());
        Set<String> required =
                request.evidence().stream()
                        .filter(
                                e ->
                                        Set.of("CLARIFIED:DURATION", "CLARIFIED:CONTEXT")
                                                .contains(e.id()))
                        .map(Evidence::id)
                        .collect(java.util.stream.Collectors.toSet());
        if (FactFirstAnswer.current(request)) {
            var brief = FactFirstAnswer.prepare(request);
            required =
                    brief.required().stream()
                            .map(FactFirstAnswer.Fact::evidenceId)
                            .collect(java.util.stream.Collectors.toSet());
            available =
                    brief.supporting().stream()
                            .map(FactFirstAnswer.Fact::evidenceId)
                            .collect(java.util.stream.Collectors.toSet());
            if (FactFirstAnswer.check(brief, critic.text()).hardFailure()) {
                return false;
            }
        }
        var assessed = quality.contextEvidenceIds();
        var authorized = new HashSet<>(available);
        authorized.addAll(required);
        if (assessed == null || !authorized.containsAll(assessed)) {
            return false;
        }
        var supporting = new HashSet<>(assessed);
        supporting.retainAll(available);
        boolean bare =
                request.evidence().stream()
                        .filter(e -> e.id().equals("CLARIFIED:DURATION"))
                        .anyMatch(
                                e ->
                                        critic.text().strip().equalsIgnoreCase(e.text().strip())
                                                || critic.text()
                                                        .strip()
                                                        .equalsIgnoreCase(
                                                                "I have " + e.text().strip()));
        if ("INCLUDED".equals(quality.contextAssessment())) {
            return !bare
                    && !supporting.isEmpty()
                    && critic.claims() != null
                    && critic.claims().stream()
                            .anyMatch(
                                    c ->
                                            supporting.contains(c.evidenceId())
                                                    && c.text() != null
                                                    && critic.text().contains(c.text()));
        }
        // Relevance is assessed by the existing semantic critic. Validate its explicit
        // exception and evidence coverage, rather than interpreting arbitrary prose here.
        return Set.of("NO_SUITABLE_CONTEXT", "EMPLOYER_CONSTRAINT")
                        .contains(Objects.toString(quality.contextAssessment(), ""))
                && assessed.containsAll(available)
                && substantiveLimitation(quality.limitation());
    }

    private static boolean substantiveLimitation(String text) {
        if (text == null) {
            return false;
        }
        String normalized =
                java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFKC)
                        .strip()
                        .toLowerCase(Locale.ROOT)
                        .replaceAll("[\\p{P}\\p{Z}\\s]", "");
        return !Set.of("", "none", "na", "notapplicable", "nolimitations", "null", "nil", "nothing")
                .contains(normalized);
    }

    private Draft verifiedAnswer(Long app, Request current, WritingIntelligenceProvider provider) {
        String latest = latestAnswerInvocation(app, current.question());
        for (var row :
                jdbc.queryForList(
                        "select id,evidence_packet_json,outcome_json from writing_intelligence_runs where application_id=? and capability='ANSWER_WRITER' and provider=? and model=? and status='DRAFT_REQUIRES_USER_REVIEW' order by id desc limit 20",
                        app,
                        provider.id(),
                        provider.model())) {
            var saved = json.readValue((String) row.get("evidence_packet_json"), Request.class);
            if (!sameAnswerScope(saved, current)
                    || FactFirstAnswer.applies(current)
                            && !Objects.equals(
                                    FactFirstAnswer.contract(saved),
                                    FactFirstAnswer.contract(current))) {
                continue;
            }
            var outcome = json.readTree((String) row.get("outcome_json"));
            if (latest != null && !latest.equals(outcome.path("invocationId").asText())) {
                continue;
            }
            if (!outcome.path("answerValidation").path("passed").asBoolean(false)) {
                continue;
            }
            if (ApplicantWritingContext.from(current) != null
                    && !ApplicantWritingContext.RELATIONSHIP_REVIEW_VERSION.equals(
                            outcome.path("relationshipReviewVersion").asText())) {
                continue;
            }
            var first = json.treeToValue(outcome.path("firstDraft"), Result.class);
            var critic = json.treeToValue(outcome.path("critic"), Result.class);
            var revision =
                    outcome.path("revision").has("text")
                            ? json.treeToValue(outcome.path("revision"), Result.class)
                            : null;
            var facts =
                    json.treeToValue(
                            outcome.path("factuality"), WritingEvidenceVerifier.Outcome.class);
            if (facts.passed() && outcome.path("recommended").asBoolean(false)) {
                return new Draft(
                        ((Number) row.get("id")).longValue(),
                        outcome.path("presentedText")
                                .asText(revision == null ? first.text() : revision.text()),
                        provider.id(),
                        provider.model(),
                        saved,
                        first,
                        critic,
                        revision,
                        facts,
                        revision != null,
                        true,
                        new WritingInstructionClassifier()
                                .classify(current.question() + " " + current.preferences())
                                .policy()
                                .name(),
                        savedLimitations(outcome));
            }
        }
        return null;
    }

    /** Keeps the original model output/factuality and records the additional answer-format verdict. */
    public void clarifiedValidation(Long app, Draft draft, String category) {
        var rows =
                jdbc.queryForList(
                        "select outcome_json from writing_intelligence_runs where id=? and application_id=?",
                        draft.runId(),
                        app);
        if (rows.size() != 1) {
            throw new Failure(
                    "INTELLIGENCE_PERSISTENCE_FAILED", "Writing validation could not be saved.");
        }
        if (category.equals(
                json.readTree((String) rows.getFirst().get("outcome_json"))
                        .path("answerValidation")
                        .path("category")
                        .asText())) {
            return;
        }
        var outcome = json.readValue((String) rows.getFirst().get("outcome_json"), Map.class);
        outcome.put(
                "answerValidation",
                Map.of("passed", category.equals("ACCEPTED"), "category", category));
        jdbc.update(
                "update writing_intelligence_runs set outcome_json=?,status=? where id=? and application_id=?",
                json.writeValueAsString(outcome),
                category.equals("ACCEPTED")
                        ? "DRAFT_REQUIRES_USER_REVIEW"
                        : "FACTUALITY_REVIEW_REQUIRED",
                draft.runId(),
                app);
        if (steps != null
                && draft.recommended()
                && outcome.get("invocationId") instanceof String id) {
            Runnable terminal =
                    () ->
                            steps.record(
                                    app,
                                    UUID.fromString(id),
                                    category.equals("ACCEPTED")
                                            ? "READY_FOR_USER_REVIEW"
                                            : "VERIFICATION_REJECTED",
                                    provider(),
                                    draft.evidencePacket(),
                                    draft.revision() == null
                                            ? draft.firstDraft()
                                            : draft.revision(),
                                    category);
            if (org.springframework.transaction.support.TransactionSynchronizationManager
                    .isSynchronizationActive()) {
                org.springframework.transaction.support.TransactionSynchronizationManager
                        .registerSynchronization(
                                new org.springframework.transaction.support
                                        .TransactionSynchronization() {
                                    @Override
                                    public void afterCommit() {
                                        terminal.run();
                                    }
                                });
            } else {
                terminal.run();
            }
        }
    }

    public record DraftFinding(
            String type,
            String explanation,
            String quote,
            List<String> evidenceIds,
            Integer start,
            Integer end,
            String suggestion,
            boolean locallyProposed) {}

    public record DraftReview(
            String text, List<String> issues, String correction, List<DraftFinding> findings) {
        DraftReview(String text, List<String> issues, String correction) {
            this(text, issues, correction, List.of());
        }
    }

    private record SavedReview(
            Long id,
            String provider,
            String model,
            Request request,
            Result candidate,
            Result critic,
            tools.jackson.databind.JsonNode outcome) {}

    private Optional<SavedReview> savedReview(Long app, UUID invocation) {
        var rows =
                jdbc.queryForList(
                        "select id,evidence_packet_json,outcome_json,provider,model from writing_intelligence_runs where application_id=? and capability='ANSWER_WRITER' and outcome_json::jsonb->>'invocationId'=? order by id desc limit 1",
                        app,
                        invocation.toString());
        if (rows.isEmpty()) {
            return Optional.empty();
        }
        var row = rows.getFirst();
        var outcome = json.readTree((String) row.get("outcome_json"));
        boolean revised = outcome.path("revision").has("text");
        var candidate = outcome.path(revised ? "revision" : "firstDraft");
        if (!candidate.has("text")) {
            return Optional.empty();
        }
        var critic = outcome.path(revised ? "revisionCritic" : "critic");
        return Optional.of(
                new SavedReview(
                        ((Number) row.get("id")).longValue(),
                        (String) row.get("provider"),
                        (String) row.get("model"),
                        json.readValue((String) row.get("evidence_packet_json"), Request.class),
                        json.treeToValue(candidate, Result.class),
                        critic.has("text") ? json.treeToValue(critic, Result.class) : null,
                        outcome));
    }

    private Optional<Result> checkedLabelCorrection(SavedReview saved) {
        if (saved.critic() == null) {
            return Optional.empty();
        }
        return checkedLabelCorrection(saved.request(), saved.candidate(), saved.critic());
    }

    private Optional<Result> checkedLabelCorrection(
            Request request, Result candidate, Result critic) {
        return verifier.restoreEmployerLabel(request, candidate, critic)
                .filter(
                        corrected ->
                                verifier.reviewed(request, corrected, corrected).passed()
                                        && qualityPassed(request, corrected));
    }

    public Optional<DraftReview> rejectedDraftReview(
            Long app, UUID invocation, boolean offerCorrection) {
        var review = savedReview(app, invocation);
        if (review.isEmpty()) {
            var drafts =
                    jdbc.queryForList(
                            "select output_json from writing_intelligence_steps where application_id=? and invocation_id=? and provider<>'CAREEROS' and purpose in ('FIRST_DRAFT','SINGLE_REVISION') and outcome='GENERATED_REQUIRES_VALIDATION' and output_json is not null order by id desc limit 1",
                            app,
                            invocation);
            return drafts.stream()
                    .map(
                            row ->
                                    json.readTree((String) row.get("output_json"))
                                            .path("text")
                                            .asText())
                    .filter(text -> !text.isBlank())
                    .map(
                            text ->
                                    new DraftReview(
                                            text,
                                            List.of(
                                                    "CareerOS has a saved draft and still needs to finish checking it."),
                                            null))
                    .findFirst();
        }
        var saved = review.get();
        var correction = checkedLabelCorrection(saved);
        var issues = new LinkedHashSet<String>();
        if (correction.isPresent()) {
            String subject =
                    com.chengukargbo.careeros.preparation.ExperienceQuestion.requestedSubject(
                            saved.request().question());
            issues.add(
                    "The draft says “"
                            + subject.replace("/", " or ")
                            + ".” The employer’s label is “"
                            + subject
                            + ".” Your confirmed duration is still zero.");
        } else {
            var changedDuration = changedProfessionalDuration(saved);
            saved.outcome()
                    .path("factuality")
                    .path("findings")
                    .forEach(
                            finding -> {
                                String code = finding.asText();
                                if (changedDuration.isPresent()
                                        && code.equals("PROTECTED_FACT_CHANGED_OR_MISSING")) {
                                    issues.add(changedDuration.get());
                                } else {
                                    issues.add(explainDraftFinding(code));
                                }
                            });
            changedDuration.ifPresent(issues::add);
            if (issues.isEmpty()
                    && saved.critic() != null
                    && !qualityPassed(saved.request(), saved.critic())) {
                issues.add(
                        "The draft needs more relevant supporting experience for the selected style.");
            }
            if (issues.isEmpty()
                    && saved.critic() != null
                    && saved.critic().revisionRecommended()) {
                issues.add(
                        "The review flagged claims or wording that need revision. Check the draft against your confirmed experience.");
            }
            if (issues.isEmpty()
                    && !saved.outcome().path("answerValidation").path("passed").asBoolean()) {
                issues.add(
                        "CareerOS could not confirm that this draft meets the question’s answer requirements.");
            }
        }
        return Optional.of(
                new DraftReview(
                        saved.candidate().text(),
                        List.copyOf(issues),
                        offerCorrection ? correction.map(Result::text).orElse(null) : null,
                        criticDraftFindings(saved)));
    }

    private List<DraftFinding> criticDraftFindings(SavedReview saved) {
        String original = saved.candidate().text();
        String reviewed = saved.critic() == null ? null : saved.critic().text();
        var findings = new ArrayList<DraftFinding>();
        for (String explanation :
                saved.critic() == null ? List.<String>of() : saved.critic().criticFindings()) {
            if (explanation.equals("PROTECTED_FACT_CHANGED_OR_MISSING")
                    && java.util.stream.StreamSupport.stream(
                                    saved.outcome()
                                            .path("factuality")
                                            .path("findings")
                                            .spliterator(),
                                    false)
                            .anyMatch(finding -> explanation.equals(finding.asText()))) {
                continue;
            }
            var quotation =
                    java.util.regex.Pattern.compile("[\"“]([^\"”]+)[\"”]").matcher(explanation);
            String quote = quotation.find() ? quotation.group(1) : null;
            int start = quote == null ? -1 : original.indexOf(quote);
            boolean unique = start >= 0 && original.indexOf(quote, start + 1) < 0;
            var references =
                    saved.critic().claims().stream()
                            .filter(claim -> quote != null && quote.equals(claim.text()))
                            .map(WritingIntelligenceProvider.Claim::evidenceId)
                            .filter(Objects::nonNull)
                            .distinct()
                            .toList();
            String suggestion = null;
            if (unique
                    && FactFirstAnswer.current(saved.request())
                    && "TEXT".equals(saved.request().controlType())
                    && explanation.contains("unsupported")
                    && quote.matches("While I have not held a paid role[^,]+,")
                    && start > 1
                    && original.substring(0, start).endsWith(". ")) {
                String tail = original.substring(start + quote.length()).stripLeading();
                String candidate = original.substring(0, start) + tail;
                if (!tail.isBlank()
                        && candidate.equals(reviewed)
                        && !FactFirstAnswer.check(
                                        FactFirstAnswer.prepare(saved.request()), candidate)
                                .hardFailure()
                        // A pass here is only a veto for local defects. This critic changed its
                        // input,
                        // so the suggested wording still needs independent review.
                        && verifier.reviewed(saved.request(), saved.critic(), saved.critic())
                                .passed()) {
                    suggestion = candidate;
                }
            }
            findings.add(
                    new DraftFinding(
                            explanation.contains("unsupported")
                                    ? "FACTUAL_SUPPORT"
                                    : "SEMANTIC_REVIEW",
                            explanation,
                            quote,
                            references,
                            unique ? start : null,
                            unique ? start + quote.length() : null,
                            suggestion,
                            suggestion != null));
        }
        for (var claim : saved.outcome().path("factuality").path("claims")) {
            String type = claim.path("status").asText();
            if (!Set.of("CLAIM_UNSUPPORTED", "CLAIM_REFERENCE_INVALID").contains(type)) {
                continue;
            }
            String quote = claim.path("text").asText();
            if (quote.isBlank()
                    || findings.stream().anyMatch(finding -> quote.equals(finding.quote()))) {
                continue;
            }
            int start = original.indexOf(quote);
            boolean unique = start >= 0 && original.indexOf(quote, start + 1) < 0;
            String evidence = claim.path("evidenceId").asText("");
            findings.add(
                    new DraftFinding(
                            type.equals("CLAIM_UNSUPPORTED")
                                    ? "FACTUAL_SUPPORT"
                                    : "SOURCE_REFERENCE",
                            claim.path("explanation").asText(),
                            quote,
                            evidence.isBlank() ? List.of() : List.of(evidence),
                            unique ? start : null,
                            unique ? start + quote.length() : null,
                            null,
                            false));
        }
        return List.copyOf(findings);
    }

    private Optional<String> changedProfessionalDuration(SavedReview saved) {
        if (!FactFirstAnswer.applies(saved.request())) {
            return Optional.empty();
        }
        var duration =
                java.util.regex.Pattern.compile(
                        "(?i)^(?:I have )?([0-9]+(?:\\.[0-9]+)?) (years?|months?) of professional experience");
        var actual = duration.matcher(saved.candidate().text());
        if (!actual.find()) {
            return Optional.empty();
        }
        for (var fact : FactFirstAnswer.prepare(saved.request()).required()) {
            if (!"CLARIFIED:DURATION".equals(fact.evidenceId())) {
                continue;
            }
            var expected = duration.matcher(fact.quote());
            if (expected.find()
                    && actual.group(2)
                            .replaceAll("s$", "")
                            .equalsIgnoreCase(expected.group(2).replaceAll("s$", ""))
                    && new java.math.BigDecimal(actual.group(1))
                                    .compareTo(new java.math.BigDecimal(expected.group(1)))
                            != 0) {
                return Optional.of(
                        "The draft changed your confirmed professional duration from "
                                + expected.group(1)
                                + " "
                                + expected.group(2)
                                + " to "
                                + actual.group(1)
                                + " "
                                + actual.group(2)
                                + ".");
            }
        }
        return Optional.empty();
    }

    private String explainDraftFinding(String finding) {
        if (finding.startsWith("CRITIC_CHANGED_DRAFT")) {
            return "The reviewer changed the draft while checking it. The original draft was kept for review.";
        }
        if (finding.startsWith("Professional duration differs")) {
            return "The draft gives a different professional duration (“"
                    + finding.substring(finding.lastIndexOf(':') + 1).strip()
                    + "”) from the duration you confirmed.";
        }
        if (finding.contains("PROTECTED_FACT_CHANGED_OR_MISSING")
                || finding.startsWith("Professional duration requires")) {
            return "CareerOS could not verify the required duration, experience category, and employer technology in the draft.";
        }
        if (finding.contains("Named platform/service is absent")) {
            return "The draft names a technology absent from the facts supplied for that claim (“"
                    + finding.substring(finding.lastIndexOf(':') + 1).strip()
                    + "”).";
        }
        if (finding.contains("Project testimony")) {
            return "The draft presents project or training experience as professional work.";
        }
        if (finding.contains("CLAIM_REFERENCE_INVALID")
                || finding.startsWith("Selected evidence")) {
            return "CareerOS could not connect a claim in the draft to its cited applicant evidence.";
        }
        if (finding.contains("FIELD_LENGTH")) {
            return "The draft exceeds the employer’s field length limit.";
        }
        if (finding.contains("STYLE_CONTEXT_MISSING")) {
            return "The draft needs relevant supporting experience for the selected style.";
        }
        if (finding.startsWith("Unsupported quantitative applicant claim")) {
            return "The draft includes a quantity that the supplied experience does not support (“"
                    + finding.substring(finding.lastIndexOf(':') + 1).strip()
                    + "”).";
        }
        return "A claim in the draft needs review against your confirmed information.";
    }

    /** Explicit local recheck preserves the historical run and makes no provider invocation. */
    public Draft recheckSavedAnswer(Long app, UUID invocation, List<Evidence> currentEvidence) {
        var saved =
                savedReview(app, invocation)
                        .orElseThrow(
                                () ->
                                        new Failure(
                                                "WRITING_RECHECK_UNAVAILABLE",
                                                "No complete saved writing result is available for local review."));
        var request = saved.request();
        var current =
                new Request(
                        request.capability(),
                        request.question(),
                        request.controlType(),
                        currentEvidence,
                        request.styleReferences(),
                        request.preferences(),
                        request.priorDraft(),
                        request.revisionInstructions());
        if (!FactFirstAnswer.current(request) || !sameAnswerScope(request, current)) {
            throw new Failure(
                    "WRITING_CONTEXT_CHANGED",
                    "Saved wording uses different facts. Review it before explicitly requesting new writing.");
        }
        if (saved.critic() == null) {
            throw new Failure(
                    "WRITING_RECHECK_UNAVAILABLE",
                    "The saved draft does not have a completed semantic review. No new AI call was made.");
        }
        var correction = checkedLabelCorrection(saved);
        var candidate = correction.orElse(saved.candidate());
        var critic = correction.orElse(saved.critic());
        var facts = verifier.reviewed(request, candidate, critic);
        boolean accepted =
                facts.passed() && !critic.revisionRecommended() && qualityPassed(request, critic);
        var savedProvider =
                providers.stream()
                        .filter(
                                p ->
                                        p.id().equals(saved.provider())
                                                && p.model().equals(saved.model()))
                        .findFirst()
                        .orElseThrow(
                                () ->
                                        new Failure(
                                                "WRITING_RECHECK_UNAVAILABLE",
                                                "The saved provider identity is unavailable for local audit. No AI request was made."));
        if (steps != null) {
            steps.record(
                    app,
                    invocation,
                    accepted
                            ? (correction.isPresent()
                                    ? "LOCAL_LABEL_CORRECTION_ACCEPTED"
                                    : "LOCAL_RECHECK_ACCEPTED")
                            : "LOCAL_RECHECK_REJECTED",
                    savedProvider,
                    request,
                    candidate,
                    accepted ? "CHECKED_PENDING_APPLICANT_REVIEW" : "CURRENT_POLICY_REJECTED");
        }
        return new Draft(
                saved.id(),
                candidate.text(),
                saved.provider(),
                saved.model(),
                request,
                candidate,
                critic,
                null,
                facts,
                false,
                accepted,
                "EXISTING_SAVED_REVIEW",
                List.of(
                        "Explicit local recheck; historical model outputs and rejection records remain unchanged"));
    }

    public Result suggest(Long app, UUID invocation, Request request) {
        return infer(app, invocation, "SEMANTIC_SUGGESTIONS", provider(), request);
    }

    private Draft finish(
            Long app,
            UUID invocation,
            WritingIntelligenceProvider provider,
            Request request,
            Result first,
            Result savedCritic,
            Result savedRevision,
            WritingContent.AiPolicy policy) {
        return finish(
                app,
                invocation,
                provider,
                request,
                first,
                savedCritic,
                savedRevision,
                policy,
                null);
    }

    private Draft finish(
            Long app,
            UUID invocation,
            WritingIntelligenceProvider provider,
            Request request,
            Result first,
            Result savedCritic,
            Result savedRevision,
            WritingContent.AiPolicy policy,
            Result savedRevisionCritic) {
        if (FactFirstAnswer.applies(request) && savedCritic == null && savedRevision == null) {
            var check = checkFactFirst(app, invocation, provider, request, first.text());
            if (check.passed()
                    || check.hardFailure()
                            && verifier.employerLabelCorrection(request, first.text()).isEmpty()) {
                return factFirstResult(app, invocation, provider, request, first, policy, check);
            }
            if (steps != null) {
                steps.record(
                        app,
                        invocation,
                        "SEMANTIC_REVIEW_REQUIRED",
                        provider,
                        request,
                        null,
                        check.reason());
            }
        }
        boolean answer =
                request.capability() == Capability.ANSWER_WRITER
                        && request.preferences().contains(ANSWER_POLICY);
        var facts = verifier.verify(request, first);
        String question = request.question(), type = request.controlType();
        Capability capability = request.capability();
        Request critique =
                new Request(
                        Capability.WRITING_CRITIC,
                        question,
                        type,
                        request.evidence(),
                        request.styleReferences(),
                        request.preferences(),
                        first.text(),
                        reviewInstructions(request, facts.findings()),
                        request.prepared());
        Result
                critic =
                        savedCritic == null
                                ? infer(app, invocation, "FIRST_CRITIC", provider, critique)
                                : savedCritic,
                revision = savedRevision;
        boolean revised = savedRevision != null;
        boolean changedByCritic = !first.text().equals(critic.text());
        if (changedByCritic && !FactFirstAnswer.current(request)) {
            throw new Failure(
                    "INTELLIGENCE_CRITIC_INVALID",
                    "The critic changed the preserved draft instead of reviewing it. Saved outputs remain available; no revision was attempted.");
        }
        if (answer) {
            facts = verifier.reviewed(request, first, critic);
        }
        List<String> flags = new ArrayList<>(facts.findings());
        flags.addAll(critic.criticFindings());
        if (answer
                && ApplicantWritingContext.from(request) != null
                && (!facts.passed() || critic.revisionRecommended())) {
            flags.add(ApplicantWritingContext.RELATIONSHIP_REPAIR);
        }
        boolean localCorrection =
                answer && checkedLabelCorrection(request, first, critic).isPresent();
        if (!changedByCritic
                && !localCorrection
                && (!facts.passed()
                        || critic.revisionRecommended()
                        || !qualityPassed(request, critic))) {
            if (!qualityPassed(request, critic)) {
                flags.add(ApplicantWritingContext.revisionFeedback(request, critic));
                flags.add(
                        "STYLE_INCOMPLETE: The selected contextual style needs meaningful relevant experience, not repetition of the duration. Use supplied applicant-context evidence and preserve exact factual values and personal-project/employment classifications. If omission is genuinely necessary, the critic must return an explicit semantic context assessment, all considered context evidence IDs and a substantive explanation; completeness alone or a placeholder is insufficient. Keep within employer field requirements.");
            }
            if (revision == null) {
                revision =
                        infer(
                                app,
                                invocation,
                                "SINGLE_REVISION",
                                provider,
                                new Request(
                                        capability,
                                        question,
                                        type,
                                        request.evidence(),
                                        request.styleReferences(),
                                        request.preferences(),
                                        first.text(),
                                        List.copyOf(new LinkedHashSet<>(flags)),
                                        request.prepared()));
            }
            revised = true;
            facts = verifier.verify(request, revision);
            // One revision only. Remaining critic concerns stay visible, not recursively
            // re-evaluated.
        }
        Result finalDraft = revision == null ? first : revision;
        Result revisionCritic = null;
        if (answer && revision != null) {
            var verification =
                    new Request(
                            Capability.WRITING_CRITIC,
                            question,
                            type,
                            request.evidence(),
                            request.styleReferences(),
                            request.preferences(),
                            revision.text(),
                            reviewInstructions(
                                    request, verifier.verify(request, revision).findings()),
                            request.prepared());
            revisionCritic =
                    savedRevisionCritic == null
                            ? infer(app, invocation, "REVISION_CRITIC", provider, verification)
                            : savedRevisionCritic;
            facts = verifier.reviewed(request, revision, revisionCritic);
        }

        List<String> limitations = new ArrayList<>();
        var finalReview = revisionCritic == null ? critic : revisionCritic;
        if (answer
                && request.priorDraft() != null
                && finalReview.quality() != null
                && Boolean.FALSE.equals(finalReview.quality().meaningfullyDifferent())) {
            limitations.add("UNCHANGED_REWRITE");
        }
        if (answer
                && finalReview.quality() != null
                && substantiveLimitation(finalReview.quality().limitation())) {
            limitations.add("STYLE_LIMITATION: " + finalReview.quality().limitation());
        }
        limitations.add(
                "Citation matching is not semantic proof or exhaustive claim detection; applicant factual review remains required");
        if (revised && !answer) {
            limitations.add(
                    "Critic findings describe the first draft. The single revision received deterministic validation only; no second critic or recursive revision was requested");
        }
        if (request.styleReferences().isEmpty()) {
            limitations.add(
                    "No explicitly selected eligible writing-style source was available; applicant preferences only");
        }
        if (policy == WritingContent.AiPolicy.AI_POLICY_UNKNOWN) {
            limitations.add(
                    "Employer AI policy is not explicit; generation does not establish provider permission");
        }
        boolean recommended =
                answer
                        ? facts.passed()
                                && !finalReview.revisionRecommended()
                                && qualityPassed(request, finalReview)
                        : facts.passed()
                                && !critic.revisionRecommended()
                                && critic.criticFindings().isEmpty();
        String presented =
                recommended
                        ? presentation(app, invocation, provider, request, finalDraft)
                        : finalDraft.text();
        Map<String, Object> outcome = new LinkedHashMap<>();
        outcome.put("presentedText", presented);
        outcome.put("invocationId", invocation.toString());
        if (answer && ApplicantWritingContext.from(request) != null) {
            outcome.put(
                    "relationshipReviewVersion",
                    ApplicantWritingContext.RELATIONSHIP_REVIEW_VERSION);
        }
        outcome.put("firstDraft", first);
        outcome.put("critic", critic);
        outcome.put("revision", revision == null ? Map.of() : revision);
        outcome.put("revisionCritic", revisionCritic == null ? Map.of() : revisionCritic);
        outcome.put("factuality", facts);
        outcome.put(
                "quality",
                (revisionCritic == null ? critic : revisionCritic).quality() == null
                        ? Map.of()
                        : (revisionCritic == null ? critic : revisionCritic).quality());
        if (FactFirstAnswer.applies(request)) {
            outcome.put(
                    "factFirst",
                    factFirstMeasurements(
                            app,
                            invocation,
                            request,
                            true,
                            "Non-equivalent editorial wording requires semantic review",
                            revised ? 1 : 0));
        }
        outcome.put("automaticRevision", revised);
        outcome.put("recommended", recommended);
        outcome.put("limitations", limitations);
        Long run =
                jdbc.queryForObject(
                        "INSERT INTO writing_intelligence_runs(application_id,capability,provider,model,status,evidence_packet_json,outcome_json) VALUES (?,?,?,?,?,?,?) RETURNING id",
                        Long.class,
                        app,
                        capability.name(),
                        provider.id(),
                        provider.model(),
                        recommended ? "DRAFT_REQUIRES_USER_REVIEW" : "FACTUALITY_REVIEW_REQUIRED",
                        json.writeValueAsString(request),
                        json.writeValueAsString(outcome));
        if (steps != null) {
            Runnable complete =
                    () ->
                            steps.record(
                                    app,
                                    invocation,
                                    answer
                                            ? (recommended
                                                    ? "VERIFIED_PENDING_FORMAT"
                                                    : "VERIFICATION_REJECTED")
                                            : "READY_FOR_USER_REVIEW",
                                    provider,
                                    request,
                                    finalDraft,
                                    answer
                                            ? (recommended
                                                    ? "VERIFIED_PENDING_FORMAT"
                                                    : "VERIFICATION_REJECTED")
                                            : "READY_FOR_USER_REVIEW");
            if (org.springframework.transaction.support.TransactionSynchronizationManager
                    .isSynchronizationActive()) {
                org.springframework.transaction.support.TransactionSynchronizationManager
                        .registerSynchronization(
                                new org.springframework.transaction.support
                                        .TransactionSynchronization() {
                                    @Override
                                    public void afterCommit() {
                                        complete.run();
                                    }
                                });
            } else {
                complete.run();
            }
        }
        return new Draft(
                run,
                presented,
                provider.id(),
                provider.model(),
                request,
                first,
                critic,
                revision,
                facts,
                revised,
                recommended,
                policy.name(),
                List.copyOf(limitations));
    }

    private String presentation(
            Long app,
            UUID invocation,
            WritingIntelligenceProvider provider,
            Request request,
            Result candidate) {
        if (!FactFirstAnswer.current(request) || request.capability() != Capability.ANSWER_WRITER) {
            return candidate.text();
        }
        String corrected =
                FactFirstAnswer.durationSpelling(
                        FactFirstAnswer.prepare(request), candidate.text(), true);
        if (!corrected.equals(candidate.text())
                && !FactFirstAnswer.check(FactFirstAnswer.prepare(request), corrected)
                        .hardFailure()) {
            if (steps != null) {
                steps.record(
                        app,
                        invocation,
                        "TECHNOLOGY_DISPLAY_CORRECTION",
                        provider,
                        request,
                        new Result(
                                corrected,
                                "Canonical technology spelling",
                                List.of(),
                                List.of(),
                                List.of(),
                                false),
                        "PRESENTATION_ONLY");
            }
            return corrected;
        }
        return candidate.text();
    }

    private FactFirstAnswer.Check checkFactFirst(
            Long app,
            UUID id,
            WritingIntelligenceProvider provider,
            Request request,
            String candidate) {
        if (steps != null) {
            steps.record(app, id, "FACTUAL_CHECK", provider, request, null, "LOCAL_CHECK_STARTED");
        }
        return FactFirstAnswer.check(FactFirstAnswer.prepare(request), candidate);
    }

    private String factFirstContract(Long app, UUID id) {
        if (id == null) {
            return factFirstEnabled ? FactFirstAnswer.VERSION : null;
        }
        var rows =
                jdbc.queryForList(
                        "select provider_request_metadata_json::jsonb->>'writingContract' as contract from writing_intelligence_steps where application_id=? and invocation_id=? and purpose like 'CONTINUATION_%' order by id desc limit 1",
                        app, id);
        if (rows.isEmpty()) {
            return null;
        }
        String version = (String) rows.getFirst().get("contract");
        return FactFirstAnswer.supportedContract(version) ? version : null;
    }

    private Result localFact(FactFirstAnswer.Brief brief) {
        var claims =
                brief.required().stream()
                        .map(f -> new Claim(f.quote(), f.evidenceId(), f.quote()))
                        .toList();
        return new Result(
                brief.factualAnswer(),
                "CareerOS factual construction",
                brief.required().stream().map(FactFirstAnswer.Fact::evidenceId).toList(),
                claims,
                List.of(),
                false);
    }

    private Map<String, Object> factFirstMeasurements(
            Long app, UUID id, Request request, boolean semantic, String reason, int revisions) {
        var result = new LinkedHashMap<String, Object>();
        var brief = FactFirstAnswer.prepare(request);
        result.put("version", brief.version());
        if (FactFirstAnswer.current(request)) {
            result.put("evidenceSelection", FactFirstAnswer.selection(request));
        }
        result.put("route", brief.route().name());
        result.put("reason", reason);
        result.put("semanticReviewRequired", semantic);
        result.put("revisionCount", revisions);
        result.put(
                "providerCalls",
                jdbc.queryForObject(
                        "select count(*) from writing_intelligence_steps where application_id=? and invocation_id=? and outcome='REQUEST_STARTED' and purpose in ('FIRST_DRAFT','FIRST_CRITIC','SINGLE_REVISION','REVISION_CRITIC')",
                        Integer.class,
                        app,
                        id));
        var duration =
                jdbc.queryForObject(
                        "select coalesce(extract(epoch from (clock_timestamp()-min(created_at)))*1000,0)::bigint from writing_intelligence_steps where application_id=? and invocation_id=?",
                        Long.class,
                        app,
                        id);
        result.put("elapsedMilliseconds", duration == null ? 0 : duration);
        return result;
    }

    private Draft factFirstResult(
            Long app,
            UUID invocation,
            WritingIntelligenceProvider provider,
            Request request,
            Result first,
            WritingContent.AiPolicy policy,
            FactFirstAnswer.Check check) {
        var brief = FactFirstAnswer.prepare(request);
        var claims = new ArrayList<WritingEvidenceVerifier.ClaimCheck>();
        String protectedText = FactFirstAnswer.durationSpelling(brief, first.text(), false);
        for (var fact :
                java.util.stream.Stream.concat(
                                brief.required().stream(), brief.supporting().stream())
                        .toList()) {
            if (fact.realizations().stream().anyMatch(protectedText::contains)) {
                claims.add(
                        new WritingEvidenceVerifier.ClaimCheck(
                                fact.quote(),
                                fact.evidenceId(),
                                WritingEvidenceVerifier.ClaimStatus.CLAIM_SUPPORTED,
                                "Complete clause retained with canonical provenance and a closed first-person grammatical transformation"));
            }
        }
        var facts =
                new WritingEvidenceVerifier.Outcome(
                        check.passed(),
                        check.passed() ? List.of() : List.of(check.reason()),
                        List.copyOf(claims));
        var quality =
                new QualityReview(
                        check.passed(),
                        check.passed(),
                        "",
                        request.priorDraft() == null
                                ? null
                                : !first.text().equals(request.priorDraft()),
                        brief.supporting().isEmpty() ? "NO_SUITABLE_CONTEXT" : "INCLUDED",
                        brief.supporting().stream()
                                .map(FactFirstAnswer.Fact::evidenceId)
                                .distinct()
                                .toList());
        var localReview =
                new Result(
                        first.text(),
                        "CareerOS whole-text fact composition check; no semantic inference",
                        first.selectedEvidenceIds(),
                        first.claims(),
                        facts.findings(),
                        !check.passed(),
                        null,
                        quality);
        String presented =
                check.passed() && brief.route() != FactFirstAnswer.Route.FACTUAL
                        ? presentation(app, invocation, provider, request, first)
                        : first.text();
        var outcome = new LinkedHashMap<String, Object>();
        outcome.put("presentedText", presented);
        outcome.put("invocationId", invocation.toString());
        outcome.put(
                "relationshipReviewVersion", ApplicantWritingContext.RELATIONSHIP_REVIEW_VERSION);
        outcome.put(
                "factFirst",
                factFirstMeasurements(app, invocation, request, false, check.reason(), 0));
        outcome.put("answerBrief", brief);
        outcome.put("firstDraft", first);
        outcome.put("critic", localReview);
        outcome.put("revision", Map.of());
        outcome.put("revisionCritic", Map.of());
        outcome.put("factuality", facts);
        outcome.put("quality", quality);
        outcome.put("automaticRevision", false);
        outcome.put("recommended", check.passed());
        outcome.put(
                "limitations",
                List.of(
                        "Whole-text closed fact composition is not a general paraphrase entailment test; other wording requires semantic review. Applicant approval remains required."));
        Long run =
                jdbc.queryForObject(
                        "insert into writing_intelligence_runs(application_id,capability,provider,model,status,evidence_packet_json,outcome_json) values(?,?,?,?,?,?,?) returning id",
                        Long.class,
                        app,
                        request.capability().name(),
                        provider.id(),
                        provider.model(),
                        check.passed()
                                ? "DRAFT_REQUIRES_USER_REVIEW"
                                : "FACTUALITY_REVIEW_REQUIRED",
                        json.writeValueAsString(request),
                        json.writeValueAsString(outcome));
        if (steps != null) {
            steps.record(
                    app,
                    invocation,
                    check.passed() ? "VERIFIED_PENDING_FORMAT" : "VERIFICATION_REJECTED",
                    provider,
                    request,
                    first,
                    check.passed() ? "CLOSED_FACT_COMPOSITION" : check.reason());
        }
        return new Draft(
                run,
                presented,
                provider.id(),
                provider.model(),
                request,
                first,
                localReview,
                null,
                facts,
                false,
                check.passed(),
                policy.name(),
                List.of());
    }
}

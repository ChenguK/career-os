package com.chengukargbo.careeros.intelligence;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

@Service
public class WritingIntelligenceStepService {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final java.time.Clock clock;

    public WritingIntelligenceStepService(JdbcTemplate jdbc, ObjectMapper json) {
        this(jdbc, json, java.time.Clock.systemUTC());
    }

    @org.springframework.beans.factory.annotation.Autowired
    public WritingIntelligenceStepService(
            JdbcTemplate jdbc, ObjectMapper json, java.time.Clock clock) {
        this.jdbc = jdbc;
        this.json = json;
        this.clock = clock;
    }

    public record Saved(
            UUID invocation,
            String provider,
            String model,
            WritingIntelligenceProvider.Request request,
            WritingIntelligenceProvider.Result first,
            WritingIntelligenceProvider.Result critic,
            WritingIntelligenceProvider.Result revision,
            WritingIntelligenceProvider.Result revisionCritic) {
        public Saved(
                UUID invocation,
                String provider,
                String model,
                WritingIntelligenceProvider.Request request,
                WritingIntelligenceProvider.Result first,
                WritingIntelligenceProvider.Result critic,
                WritingIntelligenceProvider.Result revision) {
            this(invocation, provider, model, request, first, critic, revision, null);
        }
    }

    public enum Stage {
        DRAFT_GENERATED,
        CRITIC_PENDING,
        CRITIC_COMPLETED,
        REVISION_PENDING,
        REVISION_COMPLETED,
        READY_FOR_USER_REVIEW
    }

    public Saved pending(Long app, WritingIntelligenceProvider.Capability capability) {
        var rows =
                jdbc.queryForList(
                        "SELECT s.* FROM writing_intelligence_steps s WHERE application_id=? AND purpose='FIRST_DRAFT' AND output_json IS NOT NULL AND NOT EXISTS (SELECT 1 FROM writing_intelligence_steps done WHERE done.invocation_id=s.invocation_id AND done.purpose='READY_FOR_USER_REVIEW') ORDER BY id DESC",
                        app);
        for (var row : rows) {
            var request =
                    json.readValue(
                            (String) row.get("request_json"),
                            WritingIntelligenceProvider.Request.class);
            if (request.capability() != capability) {
                continue;
            }
            UUID invocation = (UUID) row.get("invocation_id");
            return new Saved(
                    invocation,
                    (String) row.get("provider"),
                    (String) row.get("model"),
                    request,
                    json.readValue(
                            (String) row.get("output_json"),
                            WritingIntelligenceProvider.Result.class),
                    completed(invocation, "FIRST_CRITIC"),
                    completed(invocation, "SINGLE_REVISION"),
                    completed(invocation, "REVISION_CRITIC"));
        }
        return null;
    }

    /** A completed newer answer must not resurrect an older interrupted attempt. */
    public Saved pendingAnswer(Long app, String question) {
        var rows =
                jdbc.queryForList(
                        "select * from writing_intelligence_steps where application_id=? and purpose='FIRST_DRAFT' and request_json::jsonb->>'capability'='ANSWER_WRITER' and request_json::jsonb->>'question'=? order by id desc limit 1",
                        app,
                        question);
        if (rows.isEmpty()) {
            return null;
        }
        var row = rows.getFirst();
        UUID invocation = (UUID) row.get("invocation_id");
        if (Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "select exists(select 1 from writing_intelligence_steps where invocation_id=? and purpose in ('VERIFICATION_REJECTED','SUPERSEDED_EVIDENCE_CHANGED'))",
                        Boolean.class,
                        invocation))) {
            return null;
        }
        var request =
                json.readValue(
                        (String) row.get("request_json"),
                        WritingIntelligenceProvider.Request.class);
        var revision = completed(invocation, "SINGLE_REVISION");
        var finalReview =
                completedCurrentAnswerReview(
                        invocation, revision == null ? "FIRST_CRITIC" : "REVISION_CRITIC", request);
        boolean ready =
                Boolean.TRUE.equals(
                        jdbc.queryForObject(
                                "select exists(select 1 from writing_intelligence_steps where invocation_id=? and purpose='READY_FOR_USER_REVIEW')",
                                Boolean.class,
                                invocation));
        if (ready
                && (FactFirstAnswer.applies(request)
                        || ApplicantWritingContext.from(request) == null
                        || finalReview != null)) {
            return null;
        }
        // A saved revision needs only its final current-policy review; never repeat its writer.
        return new Saved(
                invocation,
                (String) row.get("provider"),
                (String) row.get("model"),
                request,
                completed(invocation, "FIRST_DRAFT"),
                revision == null ? finalReview : completed(invocation, "FIRST_CRITIC"),
                revision,
                revision == null ? null : finalReview);
    }

    /** Trusted continuation identity; an interrupted initial writer remains the same operation. */
    public Saved answerInvocation(Long app, UUID invocation) {
        var rows =
                jdbc.queryForList(
                        "select * from writing_intelligence_steps where application_id=? and invocation_id=? and purpose='FIRST_DRAFT' order by id desc limit 1",
                        app,
                        invocation);
        if (rows.isEmpty()) {
            return null;
        }
        var row = rows.getFirst();
        var request =
                json.readValue(
                        (String) row.get("request_json"),
                        WritingIntelligenceProvider.Request.class);
        var revision = completed(invocation, "SINGLE_REVISION");
        return new Saved(
                invocation,
                (String) row.get("provider"),
                (String) row.get("model"),
                request,
                completed(invocation, "FIRST_DRAFT"),
                revision == null
                        ? completedCurrentAnswerReview(invocation, "FIRST_CRITIC", request)
                        : completed(invocation, "FIRST_CRITIC"),
                revision,
                completedCurrentAnswerReview(invocation, "REVISION_CRITIC", request));
    }

    /** Provider-wide cooldown survives backend restart and applies to every explicit retry. */
    public java.time.OffsetDateTime retryAt(String provider, String model) {
        return jdbc.queryForObject(
                "select max(coalesce((provider_request_metadata_json::jsonb->>'retryNotBefore')::timestamptz,created_at+interval '60 seconds')) from writing_intelligence_steps where provider=? and model=? and outcome in ('INTELLIGENCE_RATE_LIMITED','INTELLIGENCE_TIMEOUT','INTELLIGENCE_CONNECTION_FAILED','INTELLIGENCE_PROVIDER_UNAVAILABLE','PROVIDER_UNAVAILABLE')",
                java.time.OffsetDateTime.class,
                provider,
                model);
    }

    public void requireRetryAllowed(WritingIntelligenceProvider provider) {
        var at = retryAt(provider.id(), provider.model());
        if (at != null && at.isAfter(java.time.OffsetDateTime.now(clock))) {
            throw new WritingIntelligenceProvider.Failure(
                    "INTELLIGENCE_RATE_LIMITED",
                    "The writing service needs more time before another request.",
                    null,
                    null,
                    at);
        }
    }

    public void supersede(Long app, Saved saved) {
        jdbc.update(
                "insert into writing_intelligence_steps(application_id,invocation_id,purpose,provider,model,evidence_fingerprint,request_json,outcome) select application_id,invocation_id,'SUPERSEDED_EVIDENCE_CHANGED',provider,model,evidence_fingerprint,request_json,'SUPERSEDED_EVIDENCE_CHANGED' from writing_intelligence_steps where application_id=? and invocation_id=? and purpose='FIRST_DRAFT' order by id desc limit 1",
                app,
                saved.invocation());
    }

    public record AnswerProgress(String state, String message, java.time.OffsetDateTime retryAt) {}

    public AnswerProgress answerProgress(Long app, WritingIntelligenceProvider.Request current) {
        var rows =
                jdbc.queryForList(
                        "select * from writing_intelligence_steps where application_id=? and invocation_id in(select invocation_id from writing_intelligence_steps where application_id=? and purpose='FIRST_DRAFT' and request_json::jsonb->>'capability'='ANSWER_WRITER' and request_json::jsonb->>'question'=?) and purpose not like 'CONTINUATION_%' order by id desc limit 1",
                        app, app, current.question());
        if (rows.isEmpty()) {
            return null;
        }
        var row = rows.getFirst();
        var request =
                json.readValue(
                        (String) row.get("request_json"),
                        WritingIntelligenceProvider.Request.class);
        // Critic requests carry the preserved draft; the writing scope is otherwise identical.
        if (!WritingIntelligenceService.sameAnswerScope(request, current)) {
            return new AnswerProgress(
                    "SUPERSEDED",
                    "Your saved writing used earlier information. Write a new answer to use your current details.",
                    null);
        }
        String purpose = (String) row.get("purpose"), outcome = (String) row.get("outcome");
        if (purpose.equals("VERIFICATION_REJECTED")) {
            return new AnswerProgress(
                    "REJECTED",
                    "CareerOS could not confirm part of this answer using your saved experience. Your answer was not changed.",
                    null);
        }
        if (purpose.equals("READY_FOR_USER_REVIEW")) {
            return new AnswerProgress("VERIFIED", "Your checked answer is ready for review.", null);
        }
        boolean pending =
                jdbc.queryForObject(
                        "select exists(select 1 from writing_intelligence_steps where invocation_id=? and purpose='FIRST_DRAFT' and output_json is not null)",
                        Boolean.class,
                        row.get("invocation_id"));
        var at = retryAt((String) row.get("provider"), (String) row.get("model"));
        if (at != null && !at.isAfter(java.time.OffsetDateTime.now(clock))) {
            at = null;
        }
        return new AnswerProgress(
                pending ? "VERIFICATION_PENDING" : "GENERATION_FAILED",
                answerMessage(purpose, outcome),
                at);
    }

    public static String answerMessage(String stage, String outcome) {
        if ("SINGLE_REVISION".equals(stage)) {
            return ("INTELLIGENCE_RATE_LIMITED".equals(outcome)
                            ? "AI writing is temporarily busy while revising your answer."
                            : "AI writing could not finish revising your answer.")
                    + " Your current answer and saved progress were kept. Try again later.";
        }
        if ("REVISION_CRITIC".equals(stage)) {
            return "Your revised answer is saved, but CareerOS could not finish checking it. Your current answer was kept. Try again later.";
        }
        if ("FIRST_CRITIC".equals(stage)) {
            return "Your answer was written, but CareerOS could not finish checking it. Your current answer was kept. Try again later.";
        }
        return "INTELLIGENCE_RATE_LIMITED".equals(outcome)
                ? "AI writing is temporarily busy. Your current answer was kept. Try again later."
                : "AI writing could not finish. Your current answer was kept. Try again later.";
    }

    private WritingIntelligenceProvider.Result completed(UUID invocation, String purpose) {
        var rows =
                jdbc.queryForList(
                        "SELECT output_json FROM writing_intelligence_steps WHERE invocation_id=? AND purpose=? AND output_json IS NOT NULL ORDER BY id DESC LIMIT 1",
                        invocation,
                        purpose);
        return rows.isEmpty()
                ? null
                : json.readValue(
                        (String) rows.getFirst().get("output_json"),
                        WritingIntelligenceProvider.Result.class);
    }

    /** Recheck only a semantic review whose policy dependency changed; preserve its old row. */
    private WritingIntelligenceProvider.Result completedCurrentAnswerReview(
            UUID invocation, String purpose, WritingIntelligenceProvider.Request expected) {
        var rows =
                jdbc.queryForList(
                        "select request_json,output_json from writing_intelligence_steps where invocation_id=? and purpose=? and output_json is not null order by id desc limit 1",
                        invocation,
                        purpose);
        if (rows.isEmpty()) {
            return null;
        }
        var row = rows.getFirst();
        var request =
                json.readValue(
                        (String) row.get("request_json"),
                        WritingIntelligenceProvider.Request.class);
        if (ApplicantWritingContext.from(expected) != null
                && (!WritingIntelligenceService.sameAnswerScope(request, expected)
                        || request.revisionInstructions().stream()
                                .noneMatch(
                                        v ->
                                                v.startsWith(
                                                        ApplicantWritingContext
                                                                        .RELATIONSHIP_REVIEW_VERSION
                                                                + ":")))) {
            return null;
        }
        return json.readValue(
                (String) row.get("output_json"), WritingIntelligenceProvider.Result.class);
    }

    public static Stage stage(Saved saved) {
        if (saved.revision() != null) {
            return Stage.REVISION_COMPLETED;
        }
        if (saved.critic() == null) {
            return Stage.CRITIC_PENDING;
        }
        return saved.critic().revisionRecommended()
                        || !new WritingEvidenceVerifier()
                                .verify(saved.request(), saved.first())
                                .passed()
                ? Stage.REVISION_PENDING
                : Stage.CRITIC_COMPLETED;
    }

    public Map<String, Object> progress(Long app) {
        var saved = pending(app, WritingIntelligenceProvider.Capability.COVER_LETTER_WRITER);
        if (saved == null) {
            var ready =
                    jdbc.queryForList(
                            "SELECT id FROM writing_intelligence_steps WHERE application_id=? AND purpose='READY_FOR_USER_REVIEW' ORDER BY id DESC LIMIT 1",
                            app);
            return Map.of("state", ready.isEmpty() ? "NONE" : Stage.READY_FOR_USER_REVIEW.name());
        }
        var last =
                jdbc.queryForList(
                                "SELECT purpose,outcome FROM writing_intelligence_steps WHERE invocation_id=? ORDER BY id DESC LIMIT 1",
                                saved.invocation())
                        .getFirst();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("state", stage(saved).name());
        result.put("invocationId", saved.invocation());
        result.put("provider", saved.provider());
        result.put("model", saved.model());
        result.put("firstDraft", saved.first());
        result.put("critic", saved.critic());
        result.put("revision", saved.revision());
        result.put("outcome", last.get("outcome"));
        result.put("paused", !"GENERATED_REQUIRES_VALIDATION".equals(last.get("outcome")));
        if ("INTELLIGENCE_RATE_LIMITED".equals(last.get("outcome"))) {
            result.put(
                    "message",
                    "Your first draft was saved, but the writing service reached its rate limit during review. No automatic retry was made. Review the saved draft or resume later.");
        }
        return result;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(
            Long app,
            UUID invocation,
            String purpose,
            WritingIntelligenceProvider provider,
            WritingIntelligenceProvider.Request request,
            WritingIntelligenceProvider.Result output,
            String outcome) {
        insert(app, invocation, purpose, provider, request, output, outcome, null);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordFailure(
            Long app,
            UUID invocation,
            String purpose,
            WritingIntelligenceProvider provider,
            WritingIntelligenceProvider.Request request,
            WritingIntelligenceProvider.Failure failure) {
        insert(
                app,
                invocation,
                purpose,
                provider,
                request,
                null,
                failure.code(),
                failure.diagnostics());
    }

    private void insert(
            Long app,
            UUID invocation,
            String purpose,
            WritingIntelligenceProvider provider,
            WritingIntelligenceProvider.Request request,
            WritingIntelligenceProvider.Result output,
            String outcome,
            ProviderFailureDiagnostics diagnostic) {
        String packet = json.writeValueAsString(request);
        try {
            String digest =
                    HexFormat.of()
                            .formatHex(
                                    MessageDigest.getInstance("SHA-256")
                                            .digest(packet.getBytes(StandardCharsets.UTF_8)));
            Map<String, Object> metadata;
            try {
                metadata = new LinkedHashMap<>(provider.requestMetadata(request));
                if (output != null
                        && output.tokenUsage() != null
                        && !output.tokenUsage().isEmpty()) {
                    metadata.put("tokenUsage", output.tokenUsage());
                }
            } catch (Exception local) {
                metadata = Map.of("metadataUnavailable", true);
            }
            jdbc.update(
                    "INSERT INTO writing_intelligence_steps(application_id,invocation_id,purpose,provider,model,evidence_fingerprint,request_json,output_json,outcome,failure_diagnostics_json,provider_request_metadata_json) VALUES (?,?,?,?,?,?,?,?,?,?,?)",
                    app,
                    invocation,
                    purpose,
                    provider.id(),
                    provider.model(),
                    digest,
                    packet,
                    output == null ? null : json.writeValueAsString(output),
                    outcome,
                    diagnostic == null ? null : json.writeValueAsString(diagnostic),
                    json.writeValueAsString(
                            failureMetadata(
                                    app, invocation, purpose, outcome, diagnostic, metadata)));
        } catch (Exception e) {
            throw new WritingIntelligenceProvider.Failure(
                    "INTELLIGENCE_PERSISTENCE_FAILED",
                    "Writing provenance could not be preserved safely");
        }
    }

    private Map<String, Object> failureMetadata(
            Long app,
            UUID invocation,
            String purpose,
            String outcome,
            ProviderFailureDiagnostics diagnostic,
            Map<String, Object> original) {
        var metadata = new LinkedHashMap<String, Object>(original == null ? Map.of() : original);
        if (Set.of(
                        "INTELLIGENCE_RATE_LIMITED",
                        "INTELLIGENCE_TIMEOUT",
                        "INTELLIGENCE_CONNECTION_FAILED",
                        "INTELLIGENCE_PROVIDER_UNAVAILABLE",
                        "PROVIDER_UNAVAILABLE")
                .contains(outcome)) {
            int count =
                    jdbc.queryForObject(
                            "select count(*) from writing_intelligence_steps where application_id=? and invocation_id=? and purpose=? and outcome=?",
                            Integer.class,
                            app,
                            invocation,
                            purpose,
                            outcome);
            long delay =
                    diagnostic != null && diagnostic.retryAfterSeconds() != null
                            ? diagnostic.retryAfterSeconds()
                            : Math.min(900, 60L << Math.min(count, 4));
            metadata.put("retryDelaySeconds", delay);
            metadata.put(
                    "retryNotBefore",
                    java.time.OffsetDateTime.now(clock).plusSeconds(delay).toString());
        }
        return metadata;
    }
}

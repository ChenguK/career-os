package com.chengukargbo.careeros.preparation;

import static com.chengukargbo.careeros.intelligence.WritingIntelligenceProvider.*;

import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.intelligence.*;

import jakarta.annotation.PreDestroy;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;

/** Opt-in continuation of the existing writing journal. No employer/approval execution. */
@Service
public class WritingContinuationService implements AutoCloseable {
    public static final String VERSION = "WRITING_CONTINUATION_V1";

    public record Start(String kind, JsonNode input, String answerAtStart) {}

    public record Status(
            UUID id,
            String state,
            String stage,
            String message,
            Instant retryAt,
            String style,
            String answerAtStart,
            ApplicantClarificationService.Suggested result,
            String factualAnswer,
            WritingIntelligenceService.DraftReview draftReview,
            boolean staleEvidence,
            boolean targetChanged) {}

    record Control(
            String version,
            Long app,
            UUID id,
            String externalId,
            String fingerprint,
            String question,
            String provider,
            String model,
            String style,
            Start command,
            String state,
            int attempts,
            long waitedMillis,
            Instant nextAt,
            String reason,
            String writingContract,
            String answerVersion) {}

    private record AnswerVersion(String value, boolean approved) {}

    private static final Set<String> ACTIVE = Set.of("QUEUED", "RUNNING", "WAITING");
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final ApplicantClarificationService clarification;
    private final WritingIntelligenceService writing;
    private final WritingIntelligenceStepService steps;
    private final Clock clock;
    private final boolean enabled;
    private final int maxAttempts, workers;
    private final long maxWaitMillis;
    private final ExecutorService executor;
    private final Set<UUID> inFlight = ConcurrentHashMap.newKeySet();
    private volatile boolean closed;

    public WritingContinuationService(
            JdbcTemplate jdbc,
            ObjectMapper json,
            ApplicantClarificationService clarification,
            WritingIntelligenceService writing,
            WritingIntelligenceStepService steps,
            Clock clock,
            @Value("${careeros.writing.continuation.enabled:true}") boolean enabled,
            @Value("${careeros.writing.continuation.max-attempts:8}") int maxAttempts,
            @Value("${careeros.writing.continuation.max-wait-seconds:1800}") long maxWaitSeconds,
            @Value("${careeros.writing.continuation.workers:1}") int workers) {
        this.jdbc = jdbc;
        this.json = json;
        this.clarification = clarification;
        this.writing = writing;
        this.steps = steps;
        this.clock = clock;
        this.enabled = enabled;
        if (maxAttempts < 1 || maxWaitSeconds < 1 || workers < 1 || workers > 8) {
            throw new IllegalArgumentException(
                    "Invalid bounded writing continuation configuration");
        }
        this.maxAttempts = maxAttempts;
        this.maxWaitMillis = Math.multiplyExact(maxWaitSeconds, 1000);
        this.workers = workers;
        executor =
                Executors.newFixedThreadPool(
                        workers, Thread.ofVirtual().name("writing-continuation-", 0).factory());
    }

    @Transactional
    public Status start(Long app, Start command) {
        if (command == null
                || !Set.of("GENERAL", "EXPERIENCE", "CONTEXTUAL")
                        .contains(Objects.toString(command.kind(), ""))
                || command.input() == null) {
            throw new BusinessValidationException("Choose the existing question writing action.");
        }
        if (json.writeValueAsString(command.input()).length() > 40000) {
            throw new BusinessValidationException(
                    "Keep the writing request within the existing answer and factual-note limits.");
        }
        String external = command.input().path("externalId").asText(),
                fingerprint = command.input().path("expectedFingerprint").asText();
        if (!Set.of("SAVED", "PREPARING")
                .contains(
                        jdbc.queryForObject(
                                "select status from applications where id=?", String.class, app))) {
            throw new BusinessValidationException("Historical application answers are preserved.");
        }
        var decision = clarification.get(app, external, fingerprint);
        if (!decision.aiAllowed() || !decision.writingAvailable()) {
            throw new BusinessValidationException(
                    "AI writing is unavailable for this question. Your existing answer is safe.");
        }
        if (command.answerAtStart() != null && command.answerAtStart().length() > 20000) {
            throw new BusinessValidationException("Keep the answer within its existing limit.");
        }
        String style =
                command.input().path("style").asText(decision.handling().recommendedStyle().name());
        if (style.equals("DIRECT")
                || !decision.handling().answerStyles().stream()
                        .map(Enum::name)
                        .toList()
                        .contains(style)) {
            throw new BusinessValidationException(
                    "Use the existing factual control for this answer.");
        }
        var existing = latest(app, external);
        if (existing != null && ACTIVE.contains(existing.state())) {
            if (!existing.fingerprint().equals(fingerprint)) {
                throw new BusinessValidationException(
                        "The question changed while earlier writing was saved. Review the refreshed question before continuing.");
            }
            return status(existing);
        }
        if (!Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "select pg_try_advisory_xact_lock(?)",
                        Boolean.class,
                        key(app, external)))) {
            throw new BusinessValidationException(
                    "This answer is already being processed. Check its current progress.");
        }
        existing = latest(app, external);
        if (existing != null && ACTIVE.contains(existing.state())) {
            if (!existing.fingerprint().equals(fingerprint)) {
                throw new BusinessValidationException(
                        "The question changed while earlier writing was saved. Review the refreshed question before continuing.");
            }
            return status(existing);
        }
        boolean fresh =
                command.input().path("fresh").asBoolean()
                        || command.input().path("rewrite").asBoolean();
        var identity = writing.providerIdentity();
        UUID id;
        if (existing != null && existing.state().equals("PAUSED") && !fresh) {
            id = existing.id();
        } else {
            var pending =
                    !fresh ? steps.pendingAnswer(app, question(app, external, fingerprint)) : null;
            id = pending == null ? UUID.randomUUID() : pending.invocation();
        }
        if (existing != null && !existing.id().equals(id) && existing.state().equals("PAUSED")) {
            record(
                    copy(
                            existing,
                            "SUPERSEDED",
                            existing.attempts(),
                            existing.waitedMillis(),
                            null,
                            "A new explicit writing request replaced this paused continuation."),
                    null);
        }
        boolean resuming = existing != null && existing.id().equals(id);
        var control =
                new Control(
                        VERSION,
                        app,
                        id,
                        external,
                        fingerprint,
                        question(app, external, fingerprint),
                        identity.provider(),
                        identity.model(),
                        style,
                        command,
                        "QUEUED",
                        0,
                        0,
                        null,
                        null,
                        resuming ? existing.writingContract() : writing.answerContract(),
                        resuming
                                ? existing.answerVersion()
                                : answerVersion(app, external, fingerprint).value());
        record(control, null);
        return status(control);
    }

    /** Read-only: observing progress never enrolls, retries or generates writing. */
    @Transactional(readOnly = true)
    public Status get(Long app, String external, String fingerprint) {
        clarification.get(app, external, fingerprint);
        var control = latest(app, external);
        if (control == null || !control.fingerprint().equals(fingerprint)) {
            return null;
        }
        return status(control);
    }

    @Transactional
    public Status recheck(Long app, String external, String fingerprint) {
        return recheck(app, external, fingerprint, null);
    }

    @Transactional
    public Status recheck(Long app, String external, String fingerprint, UUID expectedOperation) {
        var control = latest(app, external);
        if (control == null
                || expectedOperation != null && !expectedOperation.equals(control.id())
                || !control.state().equals("REJECTED")
                || !control.fingerprint().equals(fingerprint)
                || !control.command().kind().equals("GENERAL")) {
            throw new BusinessValidationException(
                    "A complete rejected writing result for this question is required for local recheck.");
        }
        if (!Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "select pg_try_advisory_xact_lock(?)",
                        Boolean.class,
                        key(app, external)))) {
            throw new BusinessValidationException("This answer is already being checked.");
        }
        var locked = latest(app, external);
        if (locked == null
                || !locked.id().equals(control.id())
                || !locked.state().equals("REJECTED")) {
            throw new BusinessValidationException(
                    "Writing changed before recheck. Review its current status.");
        }
        var prior = status(control).result();
        var result =
                clarification.recheckGeneral(
                        app,
                        control.id(),
                        json.treeToValue(
                                control.command().input(),
                                ApplicantClarificationService.GeneralInput.class),
                        prior == null ? null : prior.knowledgeId());
        record(
                copy(
                        control,
                        result.generated() ? "COMPLETED" : "REJECTED",
                        control.attempts(),
                        control.waitedMillis(),
                        null,
                        result.message()),
                result);
        return status(byId(app, control.id()));
    }

    private String question(Long app, String external, String fingerprint) {
        return jdbc.queryForObject(
                "select q.question_text from observed_questions q join form_observation_snapshots s on s.id=q.snapshot_id join application_form_targets t on t.id=s.form_target_id where t.application_id=? and q.external_question_id=? and q.question_fingerprint=? order by q.id desc limit 1",
                String.class,
                app,
                external,
                fingerprint);
    }

    @Scheduled(fixedDelayString = "${careeros.writing.continuation.scan-ms:2000}")
    public void dispatch() {
        if (!enabled || closed || inFlight.size() >= workers) {
            return;
        }
        for (var row :
                jdbc.queryForList(
                        "select distinct on(invocation_id) provider_request_metadata_json from writing_intelligence_steps where purpose like 'CONTINUATION_%' order by invocation_id,id desc")) {
            var control = decode(row);
            if (control == null || !due(control) || inFlight.size() >= workers) {
                continue;
            }
            if (inFlight.add(control.id())) {
                executor.submit(
                        () -> {
                            try {
                                runOnce(control.app(), control.id());
                            } finally {
                                inFlight.remove(control.id());
                            }
                        });
            }
        }
    }

    /** Same dispatcher entry across instances/restarts; the PostgreSQL lock outlives no process. */
    public void runOnce(Long app, UUID id) {
        var initial = byId(app, id);
        if (initial == null || !due(initial)) {
            return;
        }
        var dataSource = Objects.requireNonNull(jdbc.getDataSource());
        Connection connection =
                org.springframework.jdbc.datasource.DataSourceUtils.getConnection(dataSource);
        try {
            long lock = key(app, initial.externalId());
            try (var statement = connection.prepareStatement("select pg_try_advisory_lock(?)")) {
                statement.setLong(1, lock);
                try (var result = statement.executeQuery()) {
                    if (!result.next() || !result.getBoolean(1)) {
                        return;
                    }
                }
            }
            try {
                var control = byId(app, id);
                if (control == null || !due(control)) {
                    return;
                }
                if (control.attempts() >= maxAttempts) {
                    record(
                            copy(
                                    control,
                                    "PAUSED",
                                    control.attempts(),
                                    control.waitedMillis(),
                                    null,
                                    "CareerOS paused AI writing after repeated delays. Your work is saved. Resume when you are ready."),
                            null);
                    return;
                }
                WritingIntelligenceService.ProviderIdentity current;
                try {
                    current = writing.providerIdentity();
                } catch (BusinessValidationException unavailable) {
                    record(
                            copy(
                                    control,
                                    "PAUSED",
                                    control.attempts(),
                                    control.waitedMillis(),
                                    null,
                                    "AI writing needs a settings check. Your work is saved; review the configuration before resuming."),
                            null);
                    return;
                }
                if (!current.provider().equals(control.provider())
                        || !current.model().equals(control.model())) {
                    record(
                            copy(
                                    control,
                                    "PAUSED",
                                    control.attempts(),
                                    control.waitedMillis(),
                                    null,
                                    "AI writing settings changed. Your saved work is safe; review the settings before resuming."),
                            null);
                    return;
                }
                var cooldown = steps.retryAt(control.provider(), control.model());
                if (cooldown != null && cooldown.toInstant().isAfter(clock.instant())) {
                    waitForProvider(
                            control,
                            new ApplicantClarificationService.Suggested(
                                    null,
                                    "",
                                    "Waiting for the provider's saved retry time.",
                                    false,
                                    null,
                                    null,
                                    false,
                                    "INTELLIGENCE_RATE_LIMITED",
                                    true,
                                    "VERIFICATION_PENDING",
                                    cooldown));
                    return;
                }
                control =
                        copy(
                                control,
                                "RUNNING",
                                control.attempts() + 1,
                                control.waitedMillis(),
                                null,
                                null);
                record(control, null);
                try {
                    var input = control.command().input();
                    var outcome =
                            switch (control.command().kind()) {
                                case "GENERAL" ->
                                        clarification.generalDraft(
                                                app,
                                                json.treeToValue(
                                                        input,
                                                        ApplicantClarificationService.GeneralInput
                                                                .class),
                                                id);
                                case "EXPERIENCE" ->
                                        clarification.suggest(
                                                app,
                                                json.treeToValue(
                                                        input,
                                                        ApplicantClarificationService.Input.class),
                                                id);
                                case "CONTEXTUAL" ->
                                        clarification.contextualDraft(
                                                app,
                                                json.treeToValue(
                                                        input,
                                                        ApplicantClarificationService.ContextDraft
                                                                .class),
                                                id);
                                default ->
                                        throw new BusinessValidationException(
                                                "The saved writing action is unavailable.");
                            };
                    if (closed || Thread.currentThread().isInterrupted()) {
                        return;
                    }
                    if (outcome.generated() || "UNCHANGED".equals(outcome.writingState())) {
                        record(
                                copy(
                                        control,
                                        "COMPLETED",
                                        control.attempts(),
                                        control.waitedMillis(),
                                        null,
                                        null),
                                outcome);
                    } else if (outcome.retryable()
                            || "WRITING_IN_PROGRESS".equals(outcome.failureCategory())) {
                        waitForProvider(control, outcome);
                    } else {
                        record(
                                copy(
                                        control,
                                        "REJECTED".equals(outcome.writingState())
                                                ? "REJECTED"
                                                : "PAUSED",
                                        control.attempts(),
                                        control.waitedMillis(),
                                        null,
                                        outcome.message()),
                                outcome);
                    }
                } catch (BusinessValidationException invalid) {
                    if (closed || Thread.currentThread().isInterrupted()) {
                        return;
                    }
                    record(
                            copy(
                                    control,
                                    "PAUSED",
                                    control.attempts(),
                                    control.waitedMillis(),
                                    null,
                                    "Your question, saved information or writing requirements need review. Your current answer was kept."),
                            null);
                } catch (Exception unavailable) {
                    if (closed || Thread.currentThread().isInterrupted()) {
                        return;
                    }
                    record(
                            copy(
                                    control,
                                    "PAUSED",
                                    control.attempts(),
                                    control.waitedMillis(),
                                    null,
                                    "CareerOS paused writing because it could not safely finish this step. Your work is saved; check progress before resuming."),
                            null);
                }
            } finally {
                boolean interrupted = Thread.interrupted();
                try (var unlock = connection.prepareStatement("select pg_advisory_unlock(?)")) {
                    unlock.setLong(1, lock);
                    unlock.execute();
                } finally {
                    if (interrupted) {
                        Thread.currentThread().interrupt();
                    }
                }
            }
        } catch (java.sql.SQLException unavailable) {
            /* No claim acquired, or process interrupted: durable work remains discoverable. */
        } finally {
            org.springframework.jdbc.datasource.DataSourceUtils.releaseConnection(
                    connection, dataSource);
        }
    }

    private void waitForProvider(Control control, ApplicantClarificationService.Suggested outcome) {
        long backoff = Math.min(300, 15L << Math.min(Math.max(0, control.attempts() - 1), 5));
        Instant next = clock.instant().plusSeconds(backoff);
        if (outcome.retryAt() != null && outcome.retryAt().toInstant().isAfter(next)) {
            next = outcome.retryAt().toInstant();
        }
        long wait = Math.max(0, Duration.between(clock.instant(), next).toMillis());
        if (control.attempts() >= maxAttempts || control.waitedMillis() + wait > maxWaitMillis) {
            record(
                    copy(
                            control,
                            "PAUSED",
                            control.attempts(),
                            control.waitedMillis(),
                            null,
                            "CareerOS paused AI writing after repeated delays. Your work is saved. Resume when you are ready."),
                    outcome);
        } else {
            record(
                    copy(
                            control,
                            "WAITING",
                            control.attempts(),
                            control.waitedMillis() + wait,
                            next,
                            null),
                    null);
        }
    }

    private boolean due(Control control) {
        return ACTIVE.contains(control.state())
                && (control.nextAt() == null || !control.nextAt().isAfter(clock.instant()));
    }

    private Control latest(Long app, String external) {
        var rows =
                jdbc.queryForList(
                        "select provider_request_metadata_json from writing_intelligence_steps where application_id=? and purpose like 'CONTINUATION_%' and provider_request_metadata_json::jsonb->>'externalId'=? order by id desc limit 1",
                        app, external);
        return rows.isEmpty() ? null : decode(rows.getFirst());
    }

    private Control byId(Long app, UUID id) {
        var rows =
                jdbc.queryForList(
                        "select provider_request_metadata_json from writing_intelligence_steps where application_id=? and invocation_id=? and purpose like 'CONTINUATION_%' order by id desc limit 1",
                        app, id);
        return rows.isEmpty() ? null : decode(rows.getFirst());
    }

    private Control decode(Map<String, Object> row) {
        try {
            var control =
                    json.readValue(
                            (String) row.get("provider_request_metadata_json"), Control.class);
            return VERSION.equals(control.version()) ? control : null;
        } catch (Exception invalid) {
            return null;
        }
    }

    private Control copy(
            Control c, String state, int attempts, long waited, Instant next, String reason) {
        return new Control(
                VERSION,
                c.app(),
                c.id(),
                c.externalId(),
                c.fingerprint(),
                c.question(),
                c.provider(),
                c.model(),
                c.style(),
                c.command(),
                state,
                attempts,
                waited,
                next,
                reason,
                c.writingContract(),
                c.answerVersion());
    }

    private void record(Control control, ApplicantClarificationService.Suggested result) {
        var request =
                new Request(
                        Capability.ANSWER_WRITER,
                        control.question(),
                        "TEXT",
                        List.of(),
                        List.of(),
                        VERSION,
                        null,
                        List.of());
        String packet = json.writeValueAsString(request);
        try {
            String fingerprint =
                    HexFormat.of()
                            .formatHex(
                                    MessageDigest.getInstance("SHA-256")
                                            .digest(packet.getBytes(StandardCharsets.UTF_8)));
            jdbc.update(
                    "insert into writing_intelligence_steps(application_id,invocation_id,purpose,provider,model,evidence_fingerprint,request_json,output_json,outcome,provider_request_metadata_json) values(?,?,?,?,?,?,?,?,?,?)",
                    control.app(),
                    control.id(),
                    "CONTINUATION_" + control.state(),
                    control.provider(),
                    control.model(),
                    fingerprint,
                    packet,
                    result == null ? null : json.writeValueAsString(result),
                    control.state(),
                    json.writeValueAsString(control));
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private Status status(Control control) {
        String state = control.state(),
                stage = "PREPARING",
                message = "Reviewing your saved experience…";
        ApplicantClarificationService.Suggested result = null;
        if (state.equals("RUNNING")) {
            var rows =
                    jdbc.queryForList(
                            "select purpose,outcome,request_json from writing_intelligence_steps where application_id=? and invocation_id=? and purpose not like 'CONTINUATION_%' order by id desc limit 1",
                            control.app(), control.id());
            if (!rows.isEmpty()
                    && Set.of("REQUEST_STARTED", "LOCAL_CHECK_STARTED")
                            .contains(rows.getFirst().get("outcome"))) {
                stage = Objects.toString(rows.getFirst().get("purpose"));
                message =
                        switch (stage) {
                            case "FACTUAL_CHECK" ->
                                    "Checking factual accuracy against the prepared facts…";
                            case "FIRST_DRAFT" -> "Writing your answer…";
                            case "FIRST_CRITIC" ->
                                    "Checking your answer against your verified experience…";
                            case "SINGLE_REVISION" ->
                                    "Improving the wording using your verified experience…";
                            case "REVISION_CRITIC" -> "Checking the revised answer…";
                            default -> "Preparing the next writing step…";
                        };
                var packet =
                        json.readValue((String) rows.getFirst().get("request_json"), Request.class);
                if (FactFirstAnswer.applies(packet) && stage.equals("FIRST_DRAFT")) {
                    stage = "FACT_FIRST_EDITOR";
                    message = "Polishing your wording from the prepared facts…";
                }
            } else {
                message = "Preparing your answer from verified information…";
            }
        } else if (state.equals("WAITING")) {
            stage = "WAITING";
            message = "AI writing is temporarily busy. CareerOS will continue automatically.";
        } else if (Set.of("COMPLETED", "REJECTED", "PAUSED", "FAILED", "SUPERSEDED")
                .contains(state)) {
            stage = state;
            message =
                    control.reason() != null
                            ? control.reason()
                            : state.equals("COMPLETED")
                                    ? "Your answer is ready to review."
                                    : "Your current answer was kept.";
            var rows =
                    jdbc.queryForList(
                            "select output_json from writing_intelligence_steps where application_id=? and invocation_id=? and purpose like 'CONTINUATION_%' order by id desc limit 1",
                            control.app(), control.id());
            if (!rows.isEmpty() && rows.getFirst().get("output_json") != null) {
                result =
                        json.readValue(
                                (String) rows.getFirst().get("output_json"),
                                ApplicantClarificationService.Suggested.class);
            }
            if (state.equals("COMPLETED")
                    && result != null
                    && "UNCHANGED".equals(result.writingState())) {
                message = result.message();
            }
        }
        String factual = null;
        if (FactFirstAnswer.supportedContract(control.writingContract())) {
            var briefs =
                    jdbc.queryForList(
                            "select request_json from writing_intelligence_steps where application_id=? and invocation_id=? and purpose='ANSWER_BRIEF' order by id desc limit 1",
                            control.app(),
                            control.id());
            if (!briefs.isEmpty()) {
                var brief =
                        FactFirstAnswer.prepare(
                                json.readValue(
                                        (String) briefs.getFirst().get("request_json"),
                                        Request.class));
                if (brief.route() != FactFirstAnswer.Route.NEEDS_INFORMATION
                        && !brief.required().isEmpty()
                        && brief.factualAnswer() != null
                        && (brief.field() == null
                                || brief.field().maxLength() == null
                                || brief.factualAnswer().length() <= brief.field().maxLength())) {
                    factual = brief.factualAnswer();
                }
            }
        }
        boolean stale = false;
        WritingIntelligenceService.DraftReview review = null;
        if (Set.of("COMPLETED", "REJECTED", "PAUSED", "FAILED", "SUPERSEDED").contains(state)) {
            var snapshots =
                    jdbc.queryForList(
                            "select request_json from writing_intelligence_steps where application_id=? and invocation_id=? and purpose='FIRST_DRAFT' order by id limit 1",
                            control.app(),
                            control.id());
            if (!snapshots.isEmpty()) {
                var packet =
                        json.readValue(
                                (String) snapshots.getFirst().get("request_json"), Request.class);
                stale =
                        clarification.applicantEvidenceChanged(
                                control.app(),
                                control.externalId(),
                                control.fingerprint(),
                                control.id(),
                                packet.evidence());
            }
            if (stale) {
                message =
                        "This draft used earlier experience. Rewrite with AI to use your current information.";
            }
            if (stale || !state.equals("COMPLETED")) {
                review =
                        writing.rejectedDraftReview(
                                        control.app(),
                                        control.id(),
                                        !stale && control.command().kind().equals("GENERAL"))
                                .orElse(null);
            }
        }
        boolean targetChanged = false;
        if (state.equals("COMPLETED") && result != null && result.generated()) {
            var current = answerVersion(control.app(), control.externalId(), control.fingerprint());
            targetChanged =
                    current.approved()
                            || control.answerVersion() != null
                                    && !control.answerVersion().equals(current.value());
        }
        return new Status(
                control.id(),
                state,
                stage,
                message,
                state.equals("WAITING") ? control.nextAt() : null,
                control.style(),
                control.command().answerAtStart(),
                result,
                factual,
                review,
                stale,
                targetChanged);
    }

    private AnswerVersion answerVersion(Long app, String external, String fingerprint) {
        var rows =
                jdbc.query(
                        "select id,updated_at,status from application_questions where application_id=? and external_question_key=? and observed_fingerprint=? order by id desc limit 1",
                        (row, index) ->
                                new AnswerVersion(
                                        row.getLong("id")
                                                + "@"
                                                + row.getTimestamp("updated_at").toInstant(),
                                        "APPROVED".equals(row.getString("status"))),
                        app,
                        external,
                        fingerprint);
        return rows.isEmpty() ? new AnswerVersion("", false) : rows.getFirst();
    }

    private static long key(Long app, String external) {
        return UUID.nameUUIDFromBytes(
                        ("careeros:writing-continuation:" + app + ":" + external)
                                .getBytes(StandardCharsets.UTF_8))
                .getMostSignificantBits();
    }

    @Override
    @PreDestroy
    public void close() {
        closed = true;
        executor.shutdownNow();
    }
}

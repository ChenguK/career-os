package com.chengukargbo.careeros.humanreview;

import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.common.url.ApplicationUrlService;
import com.chengukargbo.careeros.jobs.intake.*;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.*;

import tools.jackson.databind.ObjectMapper;

import java.security.*;
import java.util.*;

/** Intake ownership extends the existing supervised lifecycle; no canonical application or mutation grant. */
@Service
@Transactional
public class JobIntakeSessionService {
    public record Status(
            String sessionId,
            String state,
            String url,
            String command,
            long commandVersion,
            boolean active,
            boolean controllerPresent,
            boolean launchClaimed,
            String message,
            JobUrlIntakeService.Result result) {}

    private final SupervisedBrowserSessionRepository sessions;
    private final OwnedSupervisedWorkerRegistry workers;
    private final BrowserJobReader reader;
    private final JobUrlIntakeService intake;
    private final ApplicationUrlService urls;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final TransactionTemplate transaction;

    public JobIntakeSessionService(
            SupervisedBrowserSessionRepository sessions,
            OwnedSupervisedWorkerRegistry workers,
            BrowserJobReader reader,
            @org.springframework.context.annotation.Lazy JobUrlIntakeService intake,
            ApplicationUrlService urls,
            JdbcTemplate jdbc,
            ObjectMapper json,
            org.springframework.transaction.PlatformTransactionManager manager) {
        this.sessions = sessions;
        this.workers = workers;
        this.reader = reader;
        this.intake = intake;
        this.urls = urls;
        this.jdbc = jdbc;
        this.json = json;
        transaction = new TransactionTemplate(manager);
    }

    /** Durable official capture in the existing intake journal; no browser or application is created. */
    public Status collected(String url, JobUrlIntakeService.Result result) {
        var token = new byte[32];
        new SecureRandom().nextBytes(token);
        var session = SupervisedBrowserSession.intake(url, hash(HexFormat.of().formatHex(token)));
        session.intakeResult(json.writeValueAsString(JobUrlIntakeService.deferred(result)));
        session.terminal(
                SupervisedBrowserSession.State.ENDED,
                "INTAKE_OBSERVED",
                "Official posting read; local application save is pending.");
        return view(sessions.saveAndFlush(session));
    }

    public Status start(String input) {
        return start(input, false);
    }

    public Status start(String input, boolean collectOnly) {
        String url = urls.normalize(input);
        if (url == null || !url.startsWith("https:")) {
            throw new BusinessValidationException("A public HTTPS posting link is required");
        }
        jdbc.execute("select pg_advisory_xact_lock(202,1)");
        var existing =
                jdbc.queryForList(
                        "select opaque_id from supervised_browser_sessions where intake_url=? and ended_at is null order by id desc limit 1",
                        String.class,
                        url);
        if (!existing.isEmpty()) {
            var retained = require(existing.getFirst());
            if (collectOnly) {
                var previous = view(retained).result();
                if (previous == null) {
                    previous =
                            new JobUrlIntakeService.Result(
                                    "READING",
                                    "Reading application details…",
                                    null,
                                    null,
                                    null,
                                    url,
                                    url,
                                    null,
                                    List.of(),
                                    null);
                }
                retained.intakeResult(
                        json.writeValueAsString(JobUrlIntakeService.deferred(previous)));
            }
            return view(retained);
        }
        long retained = sessions.countRetainedInspections();
        if (retained >= 3) {
            throw new BusinessValidationException(
                    "Three inspections are already active. Complete or save one for later first.");
        }
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        String token = HexFormat.of().formatHex(bytes);
        var session = sessions.saveAndFlush(SupervisedBrowserSession.intake(url, hash(token)));
        if (collectOnly) {
            session.intakeResult(
                    json.writeValueAsString(
                            JobUrlIntakeService.deferred(
                                    new JobUrlIntakeService.Result(
                                            "READING",
                                            "Reading application details…",
                                            null,
                                            null,
                                            null,
                                            url,
                                            url,
                                            null,
                                            List.of(),
                                            null))));
        }
        String id = session.getOpaqueId();
        Long key = session.getId();
        TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        try {
                            var process = reader.launch(id, token);
                            workers.registerIntake(
                                    key,
                                    process,
                                    () ->
                                            transaction.execute(
                                                    status -> {
                                                        exited(id);
                                                        return null;
                                                    }));
                        } catch (RuntimeException failure) {
                            transaction.execute(
                                    status -> {
                                        var s = require(id);
                                        s.terminal(
                                                SupervisedBrowserSession.State.FAILED,
                                                "WORKER_START_FAILED",
                                                "The intake browser could not start. Retry your link; no application was authorized.");
                                        return null;
                                    });
                        }
                    }
                });
        return view(session);
    }

    public Status get(String id) {
        return view(require(id));
    }

    public Status presence(String id) {
        var s = require(id);
        if (s.getEndedAt() != null) {
            return view(s);
        }
        s.intakePresence();
        return view(s);
    }

    public Status claim(String id, String token) {
        var s = worker(id, token);
        try {
            s.claimIntakeLaunch();
        } catch (IllegalStateException invalid) {
            throw new BusinessValidationException(invalid.getMessage());
        }
        return view(s);
    }

    public Status heartbeat(String id, String token) {
        var s = worker(id, token);
        s.heartbeat();
        return view(s);
    }

    public Status acknowledge(String id, String token, long version) {
        var s = worker(id, token);
        s.acknowledge(version);
        return view(s);
    }

    public Status command(String id, String command) {
        var s = require(id);
        if (!Set.of("FOCUS", "HAND_BACK", "CANCEL").contains(command)) {
            throw new BusinessValidationException("Unsupported intake command");
        }
        if (!command.equals("CANCEL")
                && (!s.intakeLaunchClaimed()
                        || !s.intakePresent()
                        || s.getState() != SupervisedBrowserSession.State.WAITING_FOR_HUMAN)) {
            throw new BusinessValidationException(
                    "Keep the companion open while the employer browser becomes available");
        }
        if (s.getCommand() != SupervisedBrowserSession.Command.NONE && !command.equals("CANCEL")) {
            throw new BusinessValidationException("A command is already pending");
        }
        s.command(SupervisedBrowserSession.Command.valueOf(command));
        if (command.equals("CANCEL")) {
            s.terminal(
                    SupervisedBrowserSession.State.CANCELLED,
                    "INTAKE_DEFERRED",
                    "Job intake saved for later; nothing was authorized");
            workers.stopIntake(s.getId());
        }
        return view(s);
    }

    public Status visible(String id, String token) {
        var s = worker(id, token);
        if (!s.intakeLaunchClaimed() || !s.intakePresent()) {
            throw new BusinessValidationException("A connected companion is required");
        }
        s.state(SupervisedBrowserSession.State.WAITING_FOR_HUMAN);
        return view(s);
    }

    public Status observation(String id, String token, BrowserJobReader.Observation observation) {
        var s = worker(id, token);
        validate(observation);
        if (!observation.sourceUrl().equals(s.getIntakeUrl())) {
            throw new BusinessValidationException("Intake source identity changed");
        }
        observation = retainPartial(view(s).result(), observation);
        observation =
                new BrowserJobReader.Observation(
                        observation.state(),
                        observation.sourceUrl(),
                        observation.postingUrl(),
                        observation.title(),
                        observation.company(),
                        observation.text(),
                        observation.location(),
                        observation.method(),
                        observation.missing(),
                        safeDiagnostic(observation.diagnostic()));
        boolean assistance =
                Set.of(
                                "VERIFICATION_REQUIRED",
                                "POSSIBLE_VERIFICATION",
                                "SIGN_IN_REQUIRED",
                                "PAGE_INACCESSIBLE")
                        .contains(observation.state());
        org.slf4j.LoggerFactory.getLogger(getClass())
                .info(
                        "JOB_INTAKE_OBSERVATION session={} state={} diagnostic={}",
                        id,
                        observation.state(),
                        observation.diagnostic());
        var previous = view(s).result();
        boolean deferred =
                previous != null
                        && previous.diagnostic() != null
                        && Boolean.TRUE.equals(previous.diagnostic().get("localSaveDeferred"));
        var result =
                intake.completeObservation(
                        s.getIntakeUrl(), observation, !deferred && !s.intakeLaunchClaimed());
        if (deferred) {
            result = JobUrlIntakeService.deferred(result);
        }
        s.intakeResult(json.writeValueAsString(result));
        if (assistance) {
            s.state(
                    s.intakeLaunchClaimed()
                            ? SupervisedBrowserSession.State.WAITING_FOR_HUMAN
                            : SupervisedBrowserSession.State.INITIALIZED);
        } else {
            s.terminal(
                    SupervisedBrowserSession.State.ENDED,
                    "INTAKE_OBSERVED",
                    "Read-only job discovery completed; no application execution authorized");
        }
        return view(s);
    }

    public Status approve(String id, JobUrlIntakeService.Approval approval) {
        var s = require(id);
        var previous = view(s).result();
        if (previous == null || previous.preview().isEmpty()) {
            throw new BusinessValidationException(
                    "No captured job details are available for approval");
        }
        if (previous.job() != null) {
            return view(s);
        }
        var saved = intake.approveCaptured(s.getIntakeUrl(), approval, previous);
        s.intakeResult(
                json.writeValueAsString(
                        new JobUrlIntakeService.Result(
                                saved.state(),
                                saved.message(),
                                saved.job(),
                                saved.applicationId(),
                                saved.provider(),
                                saved.postingUrl(),
                                saved.sourceUrl(),
                                saved.observedAt(),
                                saved.missing(),
                                saved.eligibility(),
                                previous.preview(),
                                previous.diagnostic(),
                                saved.candidates(),
                                previous.officialPosting())));
        if (saved.job() == null) {
            return view(s);
        }
        s.terminal(
                SupervisedBrowserSession.State.ENDED,
                "INTAKE_APPROVED",
                "Applicant-approved job saved; no application execution authorized");
        workers.stopIntake(s.getId());
        return view(s);
    }

    /** Keep previously observed facts only within the identical posting scope. Never combine different listings. */
    private BrowserJobReader.Observation retainPartial(
            JobUrlIntakeService.Result previous, BrowserJobReader.Observation current) {
        if (previous == null || !Objects.equals(previous.postingUrl(), current.postingUrl())) {
            return current;
        }
        var p = previous.preview();
        if (p == null) {
            p = Map.of();
        }
        return new BrowserJobReader.Observation(
                current.state(),
                current.sourceUrl(),
                current.postingUrl(),
                present(current.title(), p.get("Job title")),
                present(current.company(), p.get("Employer")),
                present(current.text(), p.get("Description")),
                present(current.location(), p.get("Location")),
                current.method(),
                current.missing(),
                current.diagnostic() == null || current.diagnostic().isEmpty()
                        ? previous.diagnostic()
                        : current.diagnostic());
    }

    private String present(String observed, String previous) {
        return observed == null || observed.isBlank() ? previous : observed;
    }

    private Map<String, Object> safeDiagnostic(Map<String, Object> input) {
        if (input == null) {
            return Map.of();
        }
        var safe = new LinkedHashMap<String, Object>();
        for (String key :
                List.of(
                        "stage",
                        "category",
                        "code",
                        "urlIdentity",
                        "lastBlockedReason",
                        "lastBlockedResource",
                        "lastBlockedMethod",
                        "lastFailedResource",
                        "lastResourceFailure",
                        "lastHttpRejectedResource",
                        "lastScriptError")) {
            Object value = input.get(key);
            if (value instanceof String text
                    && text.matches(
                            key.equals("urlIdentity") ? "[a-f0-9]{64}" : "[A-Z0-9_]{1,64}")) {
                safe.put(key, text);
            }
        }
        for (String key :
                List.of(
                        "blockedRequestCount",
                        "failedResourceCount",
                        "httpRejectedCount",
                        "lastHttpRejectedStatus",
                        "scriptRequestCount",
                        "scriptErrorCount",
                        "challengeFrameCount",
                        "scriptElementCount")) {
            Object value = input.get(key);
            if (value instanceof Number n && n.intValue() >= 0 && n.intValue() <= 100000) {
                safe.put(key, n.intValue());
            }
        }
        Object origin = input.get("lastBlockedOrigin");
        if (origin instanceof String value && value.matches("https://[a-zA-Z0-9.-]{1,253}")) {
            safe.put("lastBlockedOrigin", value);
        }
        Object status = input.get("httpStatus");
        if (status instanceof Number n && n.intValue() >= 100 && n.intValue() <= 599) {
            safe.put("httpStatus", n.intValue());
        }
        return safe;
    }

    private void validate(BrowserJobReader.Observation o) {
        if (o == null
                || o.state() == null
                || o.state().length() > 64
                || o.sourceUrl() == null
                || o.sourceUrl().length() > 1000
                || o.title() != null && o.title().length() > 200
                || o.company() != null && o.company().length() > 200
                || o.text() != null && o.text().length() > 200000
                || o.location() != null && o.location().length() > 200
                || o.postingUrl() != null && o.postingUrl().length() > 1000
                || o.missing() != null && o.missing().size() > 20) {
            throw new BusinessValidationException(
                    "The observed job evidence exceeds supported limits");
        }
        if (o.postingUrl() != null) {
            urls.normalize(o.postingUrl());
        }
    }

    private SupervisedBrowserSession worker(String id, String token) {
        var s = require(id);
        if (token == null
                || !MessageDigest.isEqual(
                        hash(token).getBytes(java.nio.charset.StandardCharsets.US_ASCII),
                        s.getIntakeWorkerHash()
                                .getBytes(java.nio.charset.StandardCharsets.US_ASCII))
                || s.getEndedAt() != null) {
            throw new BusinessValidationException("This worker does not own an active intake");
        }
        return s;
    }

    private SupervisedBrowserSession require(String id) {
        var s =
                sessions.findByOpaqueIdForUpdate(id)
                        .orElseThrow(
                                () ->
                                        new BusinessValidationException(
                                                "Job intake session not found"));
        if (!s.isIntake() || s.getApplicationId() != null || s.getPreparationSessionId() != null) {
            throw new BusinessValidationException("This session does not own job intake");
        }
        return s;
    }

    private Status view(SupervisedBrowserSession s) {
        JobUrlIntakeService.Result result =
                s.getIntakeResultJson() == null
                        ? null
                        : json.readValue(s.getIntakeResultJson(), JobUrlIntakeService.Result.class);
        return new Status(
                s.getOpaqueId(),
                s.getState().name(),
                s.getIntakeUrl(),
                s.getCommand().name(),
                s.getCommandVersion(),
                s.getEndedAt() == null,
                s.intakePresent(),
                s.intakeLaunchClaimed(),
                s.getTerminalMessage(),
                result);
    }

    private void exited(String id) {
        var s = require(id);
        if (s.getEndedAt() == null) {
            s.terminal(
                    SupervisedBrowserSession.State.FAILED,
                    "INTAKE_BROWSER_UNAVAILABLE",
                    "The intake browser ended. Reopen the link; saved job details remain available.");
        }
    }

    @org.springframework.scheduling.annotation.Scheduled(fixedDelay = 60000)
    public void expire() {
        for (String id :
                jdbc.queryForList(
                        "select opaque_id from supervised_browser_sessions where intake_url is not null and ended_at is null and (last_seen_at<now()-interval '2 minutes' or created_at<now()-interval '30 minutes')",
                        String.class)) {
            var s = require(id);
            s.terminal(
                    SupervisedBrowserSession.State.FAILED,
                    "INTAKE_EXPIRED",
                    "This intake browser expired. Reopen your link to continue.");
            workers.stopIntake(s.getId());
        }
    }

    @org.springframework.context.event.EventListener(
            org.springframework.boot.context.event.ApplicationReadyEvent.class)
    public void restart() {
        for (String id :
                jdbc.queryForList(
                        "select opaque_id from supervised_browser_sessions where intake_url is not null and ended_at is null",
                        String.class)) {
            exited(id);
        }
    }

    private static String hash(String token) {
        try {
            return HexFormat.of()
                    .formatHex(
                            MessageDigest.getInstance("SHA-256")
                                    .digest(
                                            token.getBytes(
                                                    java.nio.charset.StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}

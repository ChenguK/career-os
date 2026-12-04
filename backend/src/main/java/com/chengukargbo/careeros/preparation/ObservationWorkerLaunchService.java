package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.applications.lock.ApplicationLockGuard;
import com.chengukargbo.careeros.automation.ApplicationAutomationService;
import com.chengukargbo.careeros.automation.AutomationEnums.State;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.humanreview.OwnedSupervisedWorkerRegistry;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import tools.jackson.databind.ObjectMapper;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

@Service
public class ObservationWorkerLaunchService {
    private static final String PREFIX = "CAREEROS_OBSERVATION_FAILURE:";
    private final ObservationDiagnosticService diagnostics;
    private final ApplicationLockGuard locks;
    private final ApplicationAutomationService automation;
    private final OwnedSupervisedWorkerRegistry registry;
    private final String node;
    private final Path directory;

    @org.springframework.beans.factory.annotation.Autowired
    @org.springframework.context.annotation.Lazy
    private com.chengukargbo.careeros.humanreview.SupervisedBrowserSessionService lifecycles;

    @org.springframework.beans.factory.annotation.Autowired
    @org.springframework.context.annotation.Lazy
    private com.chengukargbo.careeros.batch.LocalAnswerBatchContinuationService
            observationContinuation;

    private ObservationFailureSpool spool;

    @org.springframework.beans.factory.annotation.Autowired
    void setSpool(ObservationFailureSpool spool) {
        this.spool = spool;
    }

    public ObservationWorkerLaunchService(
            ObservationDiagnosticService diagnostics,
            ApplicationLockGuard locks,
            ApplicationAutomationService automation,
            OwnedSupervisedWorkerRegistry registry,
            @Value("${careeros.worker.node:${CAREEROS_WORKER_NODE:node}}") String node,
            @Value("${careeros.worker.directory:../careeros-worker}") String directory) {
        this.diagnostics = diagnostics;
        this.locks = locks;
        this.automation = automation;
        this.registry = registry;
        this.node = node;
        this.directory = Path.of(directory).toAbsolutePath().normalize();
    }

    public synchronized void launch(Long app, Long session) {
        locks.requireLiveInteraction(app);
        var state = automation.get(app).state();
        if (state == State.NOT_APPROVED || state == State.BLOCKED) {
            throw new BusinessValidationException("Application is not approved for observation");
        }
        if (registry.hasLiveWorker(app)) {
            if (diagnostics.hasOwnedLaunch(app, session)) {
                return;
            }
            throw new BusinessValidationException("Another browser worker owns this application");
        }
        runtimeVersion();
        diagnostics.claim(app, session);
        try {
            ProcessBuilder builder =
                    new ProcessBuilder(node, "dist/index.js")
                            .directory(directory.toFile())
                            .redirectErrorStream(true);
            builder.environment().keySet().removeIf(key -> key.startsWith("CAREEROS_"));
            builder.environment().put("CAREEROS_API_URL", "http://127.0.0.1:8080");
            builder.environment().put("CAREEROS_APPLICATION_ID", app.toString());
            builder.environment().put("CAREEROS_OBSERVATION_SESSION_ID", session.toString());
            Process process = builder.start();
            registry.register(app, process, () -> workerProcessExited(app, session));
            Thread.ofVirtual().start(() -> supervise(app, session, process));
        } catch (IOException failure) {
            diagnostics.workerStartFailed(app, session);
            throw new BusinessValidationException(
                    "Observation worker could not start; no retry performed");
        }
    }

    public boolean running(Long app, Long session) {
        return diagnostics.hasOwnedLaunch(app, session) && registry.hasLiveWorker(app);
    }

    void workerProcessExited(Long app, Long session) {
        try {
            lifecycles.failObservationAssistance(
                    app, session, "INSPECTION_WORKER_EXITED", "The inspection worker ended");
            if (lifecycles.observationAssistanceCompleted(app, session)) {
                observationContinuation.resumeForApplication(app, java.util.List.of());
            }
        } catch (RuntimeException failure) {
            org.slf4j.LoggerFactory.getLogger(getClass())
                    .warn(
                            "Observation completion reconciliation failed application={} session={} category={}",
                            app,
                            session,
                            failure.getClass().getSimpleName());
        }
    }

    /** Same worker/runtime, restricted context-only mode. No observation replacement or mutation authority. */
    public void captureContext(Long app, Long session) {
        if (registry.hasLiveWorker(app)) {
            throw new BusinessValidationException(
                    "This application already has an active browser worker");
        }
        runtimeVersion();
        try {
            var builder =
                    new ProcessBuilder(node, "dist/index.js")
                            .directory(directory.toFile())
                            .redirectErrorStream(true)
                            .redirectOutput(ProcessBuilder.Redirect.DISCARD);
            builder.environment().keySet().removeIf(key -> key.startsWith("CAREEROS_"));
            builder.environment().put("CAREEROS_API_URL", "http://127.0.0.1:8080");
            builder.environment().put("CAREEROS_APPLICATION_ID", app.toString());
            builder.environment().put("CAREEROS_JOB_CONTEXT_SESSION_ID", session.toString());
            var process = builder.start();
            registry.register(app, process);
            if (!process.waitFor(45, java.util.concurrent.TimeUnit.SECONDS)) {
                registry.stop(app);
                throw new BusinessValidationException(
                        "Employer job details could not be read in time");
            }
            if (process.exitValue() != 0) {
                throw new BusinessValidationException(
                        "CareerOS could not verify the employer job details");
            }
        } catch (IOException failure) {
            throw new BusinessValidationException("The job-details reader could not start");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new BusinessValidationException("Job-details capture was interrupted");
        }
    }

    /** Public inspection reuses the existing worker and process registry; no execution credentials. */
    public ObservationDtos.SnapshotInput reinspect(Long app, String url) {
        return reinspect(app, url, false);
    }

    public ObservationDtos.SnapshotInput reinspect(Long app, String url, boolean automatic) {
        runtimeVersion();
        Process process = null;
        try {
            var builder =
                    new ProcessBuilder(node, "dist/index.js")
                            .directory(directory.toFile())
                            .redirectError(ProcessBuilder.Redirect.DISCARD);
            builder.environment().keySet().removeIf(key -> key.startsWith("CAREEROS_"));
            builder.environment().put("CAREEROS_PUBLIC_FORM_REINSPECTION_URL", url);
            if (automatic) {
                builder.environment().put("CAREEROS_AUTOMATIC_FORM_REINSPECTION", "true");
            }
            synchronized (registry) {
                if (registry.hasLiveWorker(app)) {
                    throw new BusinessValidationException(
                            "Wait for this application's active browser before refreshing its questions.");
                }
                process = builder.start();
                registry.register(app, process);
            }
            final Process owned = process;
            var output =
                    java.util.concurrent.CompletableFuture.supplyAsync(
                            () -> {
                                try {
                                    return new String(
                                            owned.getInputStream().readNBytes(262145),
                                            StandardCharsets.UTF_8);
                                } catch (IOException failure) {
                                    throw new java.io.UncheckedIOException(failure);
                                }
                            });
            if (!process.waitFor(45, java.util.concurrent.TimeUnit.SECONDS)) {
                throw new BusinessValidationException(
                        "The employer form could not be refreshed in time. Your saved work is unchanged; try again later.");
            }
            String text = output.get(2, java.util.concurrent.TimeUnit.SECONDS);
            if (process.exitValue() != 0 || text.length() > 262144) {
                throw new BusinessValidationException(
                        "The employer form could not be verified. Your saved work is unchanged; try refreshing again later.");
            }
            String prefix = "CAREEROS_PUBLIC_FORM_OBSERVATION:";
            String payload =
                    text.lines()
                            .filter(line -> line.startsWith(prefix))
                            .map(line -> line.substring(prefix.length()))
                            .findFirst()
                            .orElseThrow();
            return new ObjectMapper().readValue(payload, ObservationDtos.SnapshotInput.class);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new BusinessValidationException(
                    "Form refresh interrupted. Your saved work is unchanged.");
        } catch (BusinessValidationException safe) {
            throw safe;
        } catch (Exception failure) {
            throw new BusinessValidationException(
                    "CareerOS could not read the employer questions. Your saved work is unchanged.");
        } finally {
            if (process != null && process.isAlive()) {
                process.descendants().forEach(ProcessHandle::destroy);
                process.destroyForcibly();
            }
        }
    }

    void supervise(Long app, Long session, Process process) {
        ObservationDiagnosticDtos.Evidence captured = null;
        ObservationDiagnosticDtos.Evidence progress = null;
        try {
            var output = readOutput(process.getInputStream());
            captured = output.failure();
            progress = output.progress();
            process.waitFor();
        } catch (IOException ignored) {
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } finally {
            if (spool == null) {
                diagnostics.workerExited(app, session, captured);
            } else {
                if (captured == null) {
                    captured = fallback(progress);
                }
                spool.persist(app, session, captured);
            }
        }
    }

    static ObservationDiagnosticDtos.Evidence readFailure(InputStream stream) throws IOException {
        return readOutput(stream).failure();
    }

    record Output(
            ObservationDiagnosticDtos.Evidence failure,
            ObservationDiagnosticDtos.Evidence progress) {}

    static Output readOutput(InputStream stream) throws IOException {
        var json = new ObjectMapper();
        ObservationDiagnosticDtos.Evidence captured = null;
        StringBuilder line = new StringBuilder();
        boolean overflow = false;
        int ch;
        ObservationDiagnosticDtos.Evidence progress = null;
        while ((ch = stream.read()) != -1) {
            if (ch == '\n') {
                if (!overflow && line.toString().startsWith(PREFIX)) {
                    try {
                        var e =
                                json.readValue(
                                        line.substring(PREFIX.length()),
                                        ObservationDiagnosticDtos.Evidence.class);
                        ObservationDiagnosticService.validate(e);
                        captured = merge(captured, e);
                    } catch (RuntimeException ignored) {
                    }
                }
                if (!overflow && line.toString().startsWith("CAREEROS_OBSERVATION_PROGRESS:")) {
                    try {
                        var e =
                                json.readValue(
                                        line.substring("CAREEROS_OBSERVATION_PROGRESS:".length()),
                                        ObservationDiagnosticDtos.Evidence.class);
                        ObservationDiagnosticService.validate(e);
                        if (e.category() == null) {
                            progress = e;
                        }
                    } catch (RuntimeException ignored) {
                    }
                }
                line.setLength(0);
                overflow = false;
            } else if (!overflow) {
                if (line.length() < 8192) {
                    line.append((char) ch);
                } else {
                    line.setLength(0);
                    overflow = true;
                }
            }
        }
        if (!overflow && line.toString().startsWith(PREFIX)) {
            try {
                var e =
                        json.readValue(
                                line.substring(PREFIX.length()),
                                ObservationDiagnosticDtos.Evidence.class);
                ObservationDiagnosticService.validate(e);
                captured = merge(captured, e);
            } catch (RuntimeException ignored) {
            }
        }
        return new Output(captured, progress);
    }

    private static ObservationDiagnosticDtos.Evidence merge(
            ObservationDiagnosticDtos.Evidence first, ObservationDiagnosticDtos.Evidence next) {
        if (next.category() == null) {
            return first;
        }
        if (first == null) {
            return next;
        }
        if (next.category() != first.category()
                || next.phase() != first.phase()
                || !next.reportingFailed()) {
            return first;
        }
        return new ObservationDiagnosticDtos.Evidence(
                first.provider(),
                first.phase(),
                first.operation(),
                first.formDiscovered(),
                first.collectionBegan(),
                first.controlCount(),
                first.normalizationBegan(),
                first.persistenceBegan(),
                first.persistenceCompleted(),
                first.providerMutated(),
                first.observedAt(),
                first.category(),
                first.exceptionType(),
                first.httpStatus(),
                true,
                first.reason(),
                next.reportingHttpStatus());
    }

    static ObservationDiagnosticDtos.Evidence fallback(ObservationDiagnosticDtos.Evidence last) {
        if (last == null) {
            return new ObservationDiagnosticDtos.Evidence(
                    ObservationDiagnosticDtos.Provider.UNKNOWN,
                    ObservationDiagnosticDtos.Phase.FORM_DISCOVERY,
                    ObservationDiagnosticDtos.Phase.FORM_DISCOVERY,
                    false,
                    false,
                    null,
                    false,
                    false,
                    false,
                    false,
                    java.time.OffsetDateTime.now(),
                    ObservationDiagnosticDtos.Category.WORKER_EXITED,
                    ObservationDiagnosticDtos.ExceptionType.Unknown,
                    null,
                    false);
        }
        return new ObservationDiagnosticDtos.Evidence(
                last.provider(),
                last.phase(),
                last.operation(),
                last.formDiscovered(),
                last.collectionBegan(),
                last.controlCount(),
                last.normalizationBegan(),
                last.persistenceBegan(),
                false,
                false,
                java.time.OffsetDateTime.now(),
                ObservationDiagnosticDtos.Category.WORKER_EXITED,
                ObservationDiagnosticDtos.ExceptionType.Unknown,
                null,
                false);
    }

    public String runtimeVersion() {
        try {
            var process = new ProcessBuilder(node, "--version").redirectErrorStream(true).start();
            String version =
                    new String(process.getInputStream().readNBytes(100), StandardCharsets.UTF_8)
                            .trim();
            if (process.waitFor() != 0
                    || !version.matches("v[0-9]+\\..*")
                    || Integer.parseInt(version.substring(1, version.indexOf('.'))) < 20) {
                throw new BusinessValidationException("Observation requires Node 20 or newer");
            }
            return version;
        } catch (IOException failure) {
            throw new BusinessValidationException("Configured observation runtime is unavailable");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new BusinessValidationException("Observation runtime check interrupted");
        }
    }
}

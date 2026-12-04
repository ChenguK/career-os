package com.chengukargbo.careeros.preparation;

import static com.chengukargbo.careeros.preparation.ProviderFormSafetyService.error;

import com.chengukargbo.careeros.humanreview.OwnedSupervisedWorkerRegistry;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import java.nio.file.*;
import java.util.concurrent.TimeUnit;

@Service
public class ProviderFormInspectionLauncher {
    private final String node;
    private final Path directory;
    private final OwnedSupervisedWorkerRegistry workers;
    private final ProviderFormInspectionService inspections;

    ProviderFormInspectionLauncher(
            @Value("${careeros.worker.node:${CAREEROS_WORKER_NODE:node}}") String node,
            @Value("${careeros.worker.directory:../careeros-worker}") String directory,
            OwnedSupervisedWorkerRegistry workers,
            @Lazy ProviderFormInspectionService inspections) {
        this.node = node;
        this.directory = Path.of(directory).toAbsolutePath().normalize();
        this.workers = workers;
        this.inspections = inspections;
    }

    public void requireRuntime() {
        try {
            if (!Files.readString(directory.resolve("dist/index.js"))
                            .contains("CAREEROS_FORM_INSPECTION_OPERATION_ID")
                    || !Files.readString(directory.resolve("dist/providerFormInspectionWorker.js"))
                            .contains("NON_APPLICATION_CHANGING_OBSERVATION_V1")
                    || !Files.readString(directory.resolve("dist/providerFormInspectionWorker.js"))
                            .contains("retainProviderInspectionReview")) {
                throw error("The bounded form-inspection worker build is unavailable.");
            }
            var process = new ProcessBuilder(node, "--version").redirectErrorStream(true).start();
            if (!process.waitFor(3, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw error("The inspection runtime check timed out.");
            }
            var version =
                    new String(
                                    process.getInputStream().readNBytes(100),
                                    java.nio.charset.StandardCharsets.UTF_8)
                            .trim();
            if (process.exitValue() != 0
                    || !version.matches("v[0-9]+\\..*")
                    || Integer.parseInt(version.substring(1, version.indexOf('.'))) < 20) {
                throw error("Form inspection requires Node 20 or newer.");
            }
        } catch (java.io.IOException failure) {
            throw error("The bounded form-inspection worker runtime is unavailable.");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw error("The inspection runtime check was interrupted.");
        }
    }

    public synchronized void launch(Long app, java.util.UUID inspection, String claimToken) {
        if (workers.hasLiveWorker(app)) {
            throw error("Another worker owns this application.");
        }
        try {
            var builder = new ProcessBuilder(node, "dist/index.js").directory(directory.toFile());
            builder.environment().keySet().removeIf(k -> k.startsWith("CAREEROS_"));
            builder.environment().put("CAREEROS_API_URL", "http://127.0.0.1:8080");
            builder.environment().put("CAREEROS_APPLICATION_ID", app.toString());
            builder.environment()
                    .put("CAREEROS_FORM_INSPECTION_OPERATION_ID", inspection.toString());
            builder.environment().put("CAREEROS_FORM_INSPECTION_CLAIM_TOKEN", claimToken);
            // Only typed results reach Core. Raw worker output is neither persisted nor returned to
            // applicants.
            builder.redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD);
            var process = builder.start();
            workers.register(app, process);
            Thread.ofVirtual()
                    .start(
                            () -> {
                                try {
                                    while (!process.waitFor(75, TimeUnit.SECONDS)) {
                                        if (inspections.reviewAlive(app, inspection)) {
                                            continue;
                                        }
                                        process.descendants().forEach(ProcessHandle::destroy);
                                        process.destroy();
                                        if (!process.waitFor(2, TimeUnit.SECONDS)) {
                                            process.destroyForcibly();
                                        }
                                        break;
                                    }
                                } catch (InterruptedException interrupted) {
                                    Thread.currentThread().interrupt();
                                    process.destroyForcibly();
                                } finally {
                                    inspections.workerExited(app, inspection);
                                }
                            });
        } catch (java.io.IOException failure) {
            throw error("The read-only form inspection could not start.");
        }
    }
}

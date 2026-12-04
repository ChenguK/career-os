package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.common.exception.BusinessValidationException;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class SupervisedSubmissionLaunchService {
    private com.chengukargbo.careeros.humanreview.OwnedSupervisedWorkerRegistry workers;

    @org.springframework.beans.factory.annotation.Autowired
    void setWorkers(com.chengukargbo.careeros.humanreview.OwnedSupervisedWorkerRegistry value) {
        workers = value;
    }

    private final Set<Long> launching = ConcurrentHashMap.newKeySet();
    private final Set<Long> launchedAuthorizations = ConcurrentHashMap.newKeySet();
    private final Path workerDirectory;
    private final String nodeExecutable;

    SupervisedSubmissionLaunchService(
            @Value("${careeros.worker.directory:../careeros-worker}") String workerDirectory,
            @Value("${careeros.worker.node:${CAREEROS_WORKER_NODE:node}}") String nodeExecutable) {
        this.workerDirectory = Path.of(workerDirectory).toAbsolutePath().normalize();
        this.nodeExecutable = nodeExecutable;
    }

    public synchronized void launch(Long applicationId, Long authorizationId) {
        if (!launchedAuthorizations.add(authorizationId) || !launching.add(applicationId)) {
            return;
        }
        try {
            verifyRuntime();
        } catch (RuntimeException failure) {
            launching.remove(applicationId);
            launchedAuthorizations.remove(authorizationId);
            throw failure;
        }
        try {
            var builder =
                    new ProcessBuilder(nodeExecutable, "dist/index.js")
                            .directory(workerDirectory.toFile())
                            .inheritIO();
            var env = builder.environment();
            env.put("CAREEROS_API_URL", "http://127.0.0.1:8080");
            env.put("CAREEROS_APPLICATION_ID", applicationId.toString());
            env.put("CAREEROS_SUBMISSION_AUTHORIZATION_ID", authorizationId.toString());
            Process process = builder.start();
            if (workers != null) {
                workers.register(applicationId, process);
            }
            Thread.ofVirtual()
                    .start(
                            () -> {
                                try {
                                    process.waitFor();
                                } catch (InterruptedException e) {
                                    Thread.currentThread().interrupt();
                                } finally {
                                    launching.remove(applicationId);
                                }
                            });
        } catch (IOException failure) {
            launching.remove(applicationId);
            launchedAuthorizations.remove(authorizationId);
            throw new BusinessValidationException(
                    "CareerOS could not start the supervised submission worker: "
                            + failure.getMessage());
        }
    }

    private void verifyRuntime() {
        try {
            Process process =
                    new ProcessBuilder(nodeExecutable, "--version")
                            .redirectErrorStream(true)
                            .start();
            String version =
                    new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8)
                            .trim();
            int exit = process.waitFor();
            int major =
                    version.matches("v[0-9]+\\..*")
                            ? Integer.parseInt(version.substring(1, version.indexOf('.')))
                            : -1;
            if (exit != 0 || major < 20) {
                throw new BusinessValidationException(
                        "CareerOS supervised submission requires Node.js 20 or newer");
            }
        } catch (IOException e) {
            throw new BusinessValidationException(
                    "CareerOS could not start the configured worker runtime: " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BusinessValidationException(
                    "CareerOS worker runtime validation was interrupted");
        }
    }
}

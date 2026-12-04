package com.chengukargbo.careeros.batch;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

@Service
public class ApplicationBatchProcessorService {
    enum LaunchResult {
        ACCEPTED_OR_INACTIVE,
        ACCEPTANCE_UNKNOWN,
        FAILED_BEFORE_START
    }

    @Autowired private ApplicationBatchService batches;

    interface Launcher {
        Process start(
                List<String> command, Path directory, Map<String, String> environment, File log)
                throws IOException;
    }

    private final JdbcTemplate jdbc;
    private final String node;
    private final Path workerDirectory;
    private final Launcher launcher;
    private final ConcurrentMap<Long, Process> owned = new ConcurrentHashMap<>();

    @Autowired
    ApplicationBatchProcessorService(
            JdbcTemplate jdbc,
            @Value("${careeros.worker.node:${CAREEROS_WORKER_NODE:node}}") String node,
            @Value("${careeros.worker.directory:../careeros-worker}") String workerDirectory) {
        this(
                jdbc,
                node,
                Path.of(workerDirectory).toAbsolutePath().normalize(),
                ApplicationBatchProcessorService::startProcess);
    }

    ApplicationBatchProcessorService(
            JdbcTemplate jdbc, String node, Path workerDirectory, Launcher launcher) {
        this.jdbc = jdbc;
        this.node = node;
        this.workerDirectory = workerDirectory;
        this.launcher = launcher;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void resumeRunning() {
        jdbc.queryForList(
                        "select id from automation_batches where status='RUNNING' order by id",
                        Long.class)
                .forEach(this::launch);
    }

    public synchronized LaunchResult launch(Long batchId) {
        if (owned.containsKey(batchId)) {
            return LaunchResult.ACCEPTED_OR_INACTIVE;
        }
        Boolean running =
                jdbc.queryForObject(
                        "select exists(select 1 from automation_batches where id=? and status='RUNNING')",
                        Boolean.class,
                        batchId);
        if (!Boolean.TRUE.equals(running)) {
            return LaunchResult.ACCEPTED_OR_INACTIVE;
        }
        Boolean pending =
                jdbc.queryForObject(
                        "select exists(select 1 from application_batch_processor_runs where batch_id=? and state in ('STARTING','RUNNING'))",
                        Boolean.class,
                        batchId);
        if (Boolean.TRUE.equals(pending)) {
            return LaunchResult.ACCEPTANCE_UNKNOWN;
        }
        Long runId =
                jdbc.queryForObject(
                        "insert into application_batch_processor_runs(batch_id,state) values(?,'STARTING') returning id",
                        Long.class,
                        batchId);
        try {
            Map<String, String> environment = new HashMap<>();
            environment.put("CAREEROS_API_URL", "http://127.0.0.1:8080");
            environment.put("CAREEROS_BATCH_ID", batchId.toString());
            File log = Path.of("/tmp", "careeros-batch-" + batchId + "-" + runId + ".log").toFile();
            Process process =
                    launcher.start(
                            List.of(node, "dist/index.js"), workerDirectory, environment, log);
            owned.put(batchId, process);
            try {
                jdbc.update(
                        "update application_batch_processor_runs set state='RUNNING',worker_pid=?,started_at=now(),updated_at=now() where id=?",
                        process.pid(),
                        runId);
            } finally {
                Thread.ofVirtual().start(() -> finish(batchId, runId, process));
            }
        } catch (IOException failure) {
            jdbc.update(
                    "update application_batch_processor_runs set state='FAILED',finished_at=now(),safe_failure=?,updated_at=now() where id=?",
                    "PROCESSOR_LAUNCH_FAILED",
                    runId);
            batches.recordProcessorLaunchFailure(batchId, runId);
            return LaunchResult.FAILED_BEFORE_START;
        }
        return LaunchResult.ACCEPTED_OR_INACTIVE;
    }

    private void finish(Long batchId, Long runId, Process process) {
        try {
            int exit = process.waitFor();
            jdbc.update(
                    "update application_batch_processor_runs set state=?,finished_at=now(),exit_code=?,safe_failure=?,updated_at=now() where id=?",
                    exit == 0 ? "COMPLETED" : "FAILED",
                    exit,
                    exit == 0 ? null : "PROCESSOR_EXITED_NONZERO",
                    runId);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            jdbc.update(
                    "update application_batch_processor_runs set state='FAILED',finished_at=now(),safe_failure='PROCESSOR_WAIT_INTERRUPTED',updated_at=now() where id=?",
                    runId);
        } finally {
            owned.remove(batchId, process);
        }
    }

    private static Process startProcess(
            List<String> command, Path directory, Map<String, String> environment, File log)
            throws IOException {
        ProcessBuilder builder =
                new ProcessBuilder(command)
                        .directory(directory.toFile())
                        .redirectErrorStream(true)
                        .redirectOutput(ProcessBuilder.Redirect.appendTo(log));
        builder.environment().keySet().removeIf(key -> key.startsWith("CAREEROS_"));
        builder.environment().putAll(environment);
        return builder.start();
    }
}

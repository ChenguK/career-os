package com.chengukargbo.careeros.humanreview;

import com.chengukargbo.careeros.common.exception.BusinessValidationException;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;

@Service
public class HumanInterventionRecoveryOrchestrator {
    private final HumanInterventionRecoveryDispatchService dispatches;
    private final HumanInterventionRecoveryService operations;
    private final SupervisedBrowserSessionService lifecycles;
    private final OwnedSupervisedWorkerRegistry workers;
    private final JdbcTemplate jdbc;
    private final String node;
    private final Path workerDirectory;

    public HumanInterventionRecoveryOrchestrator(
            HumanInterventionRecoveryDispatchService dispatches,
            HumanInterventionRecoveryService operations,
            SupervisedBrowserSessionService lifecycles,
            OwnedSupervisedWorkerRegistry workers,
            JdbcTemplate jdbc,
            @Value("${careeros.worker.node:${CAREEROS_WORKER_NODE:node}}") String node,
            @Value("${careeros.worker.directory:../careeros-worker}") String directory) {
        this.dispatches = dispatches;
        this.operations = operations;
        this.lifecycles = lifecycles;
        this.workers = workers;
        this.jdbc = jdbc;
        this.node = node;
        workerDirectory = Path.of(directory).toAbsolutePath().normalize();
    }

    @Transactional
    public HumanInterventionRecoveryDispatchService.View dispatch(
            Long applicationId, Long taskId, Long operationId) {
        verifyWorkerRuntime();
        var claimed = dispatches.claim(operationId, "CAREEROS_BACKEND");
        if (claimed.lifecycleId() != null) {
            return claimed;
        }
        var op = operations.get(applicationId, taskId, operationId);
        var lifecycle =
                lifecycles.createRecovery(
                        applicationId,
                        lineage(operationId, "preparation_session_id"),
                        operationId,
                        claimed.attemptId());
        var bound = dispatches.bindLifecycle(claimed.dispatchId(), lifecycle.id());
        operations.markInProgress(applicationId, taskId, operationId);
        var contract = contract(operationId, claimed.dispatchId(), lifecycle.opaqueId());
        TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        launch(contract);
                    }
                });
        return bound;
    }

    private record Contract(
            Long applicationId,
            Long sessionId,
            Long snapshotId,
            Long approvalId,
            Long executionAuthorizationId,
            Long planId,
            String planHash,
            String materials,
            UUID dispatchId,
            String lifecycleId,
            String workerId) {}

    private Contract contract(Long operationId, UUID dispatch, String lifecycle) {
        var row =
                jdbc.queryForMap(
                        "select o.application_id,o.preparation_session_id,o.snapshot_id,o.preparation_approval_id,o.approved_field_plan_id,o.approved_plan_hash,(select e.id from preparation_execution_authorizations e where e.session_id=o.preparation_session_id and e.result='AUTHORIZED' order by e.occurred_at desc,e.id desc limit 1) execution_authorization_id from human_intervention_recovery_operations o where o.id=?",
                        operationId);
        var materials =
                jdbc
                        .queryForList(
                                "select material_id,material_type,external_id from preparation_approval_items where approval_id=? and item_kind='UPLOAD' and readiness_state='READY' order by display_order,id",
                                row.get("preparation_approval_id"))
                        .stream()
                        .map(
                                r ->
                                        r.get("material_id")
                                                + "|"
                                                + r.get("material_type")
                                                + "|"
                                                + r.get("external_id"))
                        .toList();
        if (materials.isEmpty() || row.get("execution_authorization_id") == null) {
            throw new BusinessValidationException("Recovery worker contract is incomplete");
        }
        return new Contract(
                n(row, "application_id"),
                n(row, "preparation_session_id"),
                n(row, "snapshot_id"),
                n(row, "preparation_approval_id"),
                n(row, "execution_authorization_id"),
                n(row, "approved_field_plan_id"),
                (String) row.get("approved_plan_hash"),
                String.join(";", materials),
                dispatch,
                lifecycle,
                "recovery-" + dispatch);
    }

    private Long lineage(Long operation, String column) {
        return jdbc.queryForObject(
                "select " + column + " from human_intervention_recovery_operations where id=?",
                Long.class,
                operation);
    }

    private static Long n(Map<String, Object> r, String k) {
        return ((Number) r.get(k)).longValue();
    }

    private void verifyWorkerRuntime() {
        try {
            var process = new ProcessBuilder(node, "--version").redirectErrorStream(true).start();
            var version =
                    new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8)
                            .trim();
            int exit = process.waitFor();
            int major =
                    version.matches("v[0-9]+\\..*")
                            ? Integer.parseInt(version.substring(1, version.indexOf('.')))
                            : -1;
            if (exit != 0 || major < 20) {
                throw new BusinessValidationException(
                        "CareerOS recovery requires Node.js 20 or newer; configured runtime reported "
                                + (version.isBlank() ? "no version" : version));
            }
        } catch (IOException e) {
            throw new BusinessValidationException(
                    "CareerOS could not start the configured recovery runtime: " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BusinessValidationException(
                    "CareerOS recovery runtime validation was interrupted");
        }
    }

    private void launch(Contract c) {
        try {
            var b =
                    new ProcessBuilder(node, "dist/index.js")
                            .directory(workerDirectory.toFile())
                            .redirectErrorStream(true)
                            .redirectOutput(
                                    ProcessBuilder.Redirect.appendTo(
                                            Path.of(
                                                            "/tmp",
                                                            "careeros-recovery-"
                                                                    + c.dispatchId()
                                                                    + ".log")
                                                    .toFile()));
            var e = b.environment();
            e.keySet().removeIf(k -> k.startsWith("CAREEROS_"));
            e.put(
                    "CAREEROS_API_URL",
                    com.chengukargbo.careeros.preparation.SupervisedPreparationContinuationService
                            .DEFAULT_WORKER_API_ORIGIN);
            e.put("CAREEROS_APPLICATION_ID", c.applicationId().toString());
            e.put("CAREEROS_SUPERVISED_CONTINUATION", "true");
            e.put("CAREEROS_COMPLETED_REVIEW_CONTINUATION", "true");
            e.put("CAREEROS_SESSION_ID", c.sessionId().toString());
            e.put("CAREEROS_SNAPSHOT_ID", c.snapshotId().toString());
            e.put("CAREEROS_PREPARATION_APPROVAL_ID", c.approvalId().toString());
            e.put("CAREEROS_EXECUTION_AUTHORIZATION_ID", c.executionAuthorizationId().toString());
            e.put("CAREEROS_APPROVED_FIELD_PLAN_ID", c.planId().toString());
            e.put("CAREEROS_APPROVED_PLAN_HASH", c.planHash());
            e.put("CAREEROS_MATERIAL_UPLOADS", c.materials());
            e.put("CAREEROS_RECOVERY_DISPATCH_ID", c.dispatchId().toString());
            e.put("CAREEROS_RECOVERY_LIFECYCLE_ID", c.lifecycleId());
            e.put("CAREEROS_RECOVERY_WORKER_ID", c.workerId());
            var process = b.start();
            workers.register(
                    c.applicationId(),
                    process,
                    () -> dispatches.workerExited(c.dispatchId(), process.exitValue()));
        } catch (IOException ex) {
            dispatches.workerLaunchFailed(c.dispatchId());
        }
    }
}

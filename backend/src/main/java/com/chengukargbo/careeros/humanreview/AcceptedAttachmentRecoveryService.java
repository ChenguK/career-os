package com.chengukargbo.careeros.humanreview;

import com.chengukargbo.careeros.common.exception.BusinessValidationException;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.*;

@Service
@Transactional
public class AcceptedAttachmentRecoveryService {
    public record Qualification(
            boolean eligible,
            boolean freshStartRequired,
            String classification,
            Long predecessorOperationId,
            Long predecessorDispatchId,
            Long historicalLifecycleId,
            Long materialId,
            Long materialAuthorizationId,
            Long uploadResultId,
            Long providerVerificationId,
            boolean submissionAuthorized) {}

    public record Reconciliation(
            Long operationId, String state, String failureClassification, boolean changed) {}

    private final HumanInterventionRecoveryOperationRepository operations;
    private final HumanInterventionRecoveryDispatchAttemptRepository dispatches;
    private final HumanInterventionRecoveryLineageResolver lineage;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    @org.springframework.beans.factory.annotation.Autowired
    public AcceptedAttachmentRecoveryService(
            HumanInterventionRecoveryOperationRepository operations,
            HumanInterventionRecoveryDispatchAttemptRepository dispatches,
            HumanInterventionRecoveryLineageResolver lineage,
            JdbcTemplate jdbc) {
        this(operations, dispatches, lineage, jdbc, Clock.systemUTC());
    }

    AcceptedAttachmentRecoveryService(
            HumanInterventionRecoveryOperationRepository operations,
            HumanInterventionRecoveryDispatchAttemptRepository dispatches,
            HumanInterventionRecoveryLineageResolver lineage,
            JdbcTemplate jdbc,
            Clock clock) {
        this.operations = operations;
        this.dispatches = dispatches;
        this.lineage = lineage;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Qualification qualify(Long applicationId, Long taskId) {
        var l = lineage.resolve(applicationId, taskId);
        if (!lineage.executionStateValid(l)) {
            throw invalid("Current application state does not permit accepted-attachment recovery");
        }
        var e = lineage.acceptedAttachmentEvidence(l);
        return new Qualification(
                true,
                true,
                HumanInterventionRecoveryOperation.ACCEPTED_ATTACHMENT_BROWSER_LOSS,
                e.predecessorOperationId(),
                e.predecessorDispatchId(),
                l.lifecycleId(),
                e.materialId(),
                e.materialAuthorizationId(),
                e.uploadResultId(),
                e.providerVerificationId(),
                false);
    }

    public Reconciliation reconcileExpiredUnused(
            Long applicationId, Long taskId, Long operationId) {
        var op =
                operations
                        .findForUpdate(operationId)
                        .orElseThrow(() -> invalid("Recovery operation not found"));
        if (!op.getApplicationId().equals(applicationId)
                || !op.getSourceHumanReviewTaskId().equals(taskId)) {
            throw invalid("Recovery operation lineage does not match");
        }
        if (op.getState() == HumanInterventionRecoveryOperation.State.CANCELLED
                && "AUTHORIZATION_EXPIRED_UNUSED_BEFORE_DISPATCH"
                        .equals(op.getFailureClassification())) {
            return projection(op, false);
        }
        if (op.getState() != HumanInterventionRecoveryOperation.State.STARTING
                || op.getAuthorizationExpiresAt() == null
                || op.getAuthorizationExpiresAt().isAfter(OffsetDateTime.now(clock))) {
            throw invalid("Recovery authorization is not expired and unused");
        }
        if (!dispatches.findByRecoveryOperationIdOrderByAttemptOrdinalAsc(operationId).isEmpty()) {
            throw invalid("Recovery operation has dispatch history");
        }
        Integer downstream =
                jdbc.queryForObject(
                        """
            select (select count(*) from supervised_browser_sessions where human_intervention_recovery_operation_id=?)+
                   (select count(*) from text_restoration_authorizations where human_intervention_recovery_operation_id=?)+
                   (select count(*) from material_upload_authorizations where human_intervention_recovery_operation_id=?)+
                   (select count(*) from material_upload_byte_capabilities where human_intervention_recovery_operation_id=?)+
                   (select count(*) from application_human_review_tasks where human_intervention_recovery_operation_id=? and id<>?)
            """,
                        Integer.class,
                        operationId,
                        operationId,
                        operationId,
                        operationId,
                        operationId,
                        taskId);
        if (downstream == null || downstream != 0) {
            throw invalid("Recovery operation has downstream execution evidence");
        }
        op.expireUnusedBeforeDispatch();
        return projection(op, true);
    }

    private static Reconciliation projection(
            HumanInterventionRecoveryOperation op, boolean changed) {
        return new Reconciliation(
                op.getId(), op.getState().name(), op.getFailureClassification(), changed);
    }

    private static BusinessValidationException invalid(String message) {
        return new BusinessValidationException(message);
    }
}

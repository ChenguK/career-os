package com.chengukargbo.careeros.humanreview;

import com.chengukargbo.careeros.common.exception.BusinessValidationException;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/** Validates that a downstream authority request belongs to the currently acknowledged recovery owner. */
@Service
@Transactional(readOnly = true)
public class HumanInterventionRecoveryAuthority {
    public enum Phase {
        TEXT_RESTORATION,
        MATERIAL_RECONSTRUCTION
    }

    public record Owner(Long operationId, Long dispatchAttemptId) {}

    private final HumanInterventionRecoveryDispatchAttemptRepository dispatches;
    private final HumanInterventionRecoveryOperationRepository operations;
    private final SupervisedBrowserSessionRepository lifecycles;
    private final HumanInterventionRecoveryLineageResolver lineage;
    private final JdbcTemplate jdbc;

    HumanInterventionRecoveryAuthority(
            HumanInterventionRecoveryDispatchAttemptRepository dispatches,
            HumanInterventionRecoveryOperationRepository operations,
            SupervisedBrowserSessionRepository lifecycles,
            HumanInterventionRecoveryLineageResolver lineage,
            JdbcTemplate jdbc) {
        this.dispatches = dispatches;
        this.operations = operations;
        this.lifecycles = lifecycles;
        this.lineage = lineage;
        this.jdbc = jdbc;
    }

    public Owner requireAcknowledgedOwner(
            UUID dispatchId,
            Long applicationId,
            Long sessionId,
            Long snapshotId,
            Long approvalId,
            Long planId,
            Phase phase) {
        if (dispatchId == null) {
            throw error("Recovery dispatch identity is required");
        }
        var dispatch =
                dispatches
                        .findByDispatchId(dispatchId)
                        .orElseThrow(() -> error("Recovery dispatch not found"));
        boolean stateOk =
                phase == Phase.TEXT_RESTORATION
                        ? dispatch.getState()
                                == HumanInterventionRecoveryDispatchAttempt.State
                                        .WORKER_ACKNOWLEDGED
                        : dispatch.getState()
                                == HumanInterventionRecoveryDispatchAttempt.State
                                        .PROVIDER_INTERACTION_STARTED;
        if (!stateOk
                || dispatch.getWorkerId() == null
                || dispatch.getSupervisedBrowserSessionId() == null) {
            throw error("Recovery dispatch does not own the requested phase");
        }
        var operation =
                operations
                        .findById(dispatch.getRecoveryOperationId())
                        .orElseThrow(() -> error("Recovery operation not found"));
        if (operation.getState() != HumanInterventionRecoveryOperation.State.IN_PROGRESS
                || operation.isSubmissionAuthorized()
                || !operation.isRestoreApprovedText()
                || !operation.isReconstructApprovedMaterial()
                || !Objects.equals(operation.getApplicationId(), applicationId)
                || !Objects.equals(operation.getPreparationSessionId(), sessionId)
                || !Objects.equals(operation.getSnapshotId(), snapshotId)
                || !Objects.equals(operation.getPreparationApprovalId(), approvalId)
                || !Objects.equals(operation.getApprovedFieldPlanId(), planId)) {
            throw error("Recovery authority lineage does not match");
        }
        var lifecycle =
                lifecycles
                        .findById(dispatch.getSupervisedBrowserSessionId())
                        .orElseThrow(() -> error("Recovery lifecycle not found"));
        if (lifecycle.getEndedAt() != null
                || !Objects.equals(
                        lifecycle.getHumanInterventionRecoveryOperationId(), operation.getId())
                || !Objects.equals(
                        lifecycle.getHumanInterventionRecoveryDispatchAttemptId(),
                        dispatch.getId())) {
            throw error("Recovery lifecycle ownership does not match");
        }
        var current = lineage.resolve(applicationId, operation.getSourceHumanReviewTaskId());
        String currentScope =
                HumanInterventionRecoveryOperation.COMPLETED_REVIEW_RECONSTRUCTION.equals(
                                operation.getRecoveryClassification())
                        ? HumanInterventionRecoveryService.completedReviewScope(current)
                        : operation.getRecoveryClassification() == null
                                ? HumanInterventionRecoveryService.scope(current)
                                : HumanInterventionRecoveryService.scope(
                                        current,
                                        lineage.acceptedAttachmentEvidenceForDispatch(
                                                current, operation.getId()));
        if (!currentScope.equals(operation.getRecoveryScopeHash())
                || !(HumanInterventionRecoveryOperation.COMPLETED_REVIEW_RECONSTRUCTION.equals(
                                operation.getRecoveryClassification())
                        ? lineage.completedReviewStateValid(current, operation.getId())
                        : lineage.executionStateValidForDispatch(current, operation.getId()))) {
            throw error("Recovery authority no longer matches current authoritative state");
        }
        if (phase == Phase.MATERIAL_RECONSTRUCTION) {
            Integer restored =
                    jdbc.queryForObject(
                            "select count(*) from text_restoration_results r join text_restoration_authorizations a on a.id=r.authorization_id where a.human_intervention_recovery_dispatch_attempt_id=? and a.consumed_at is not null and r.outcome='RESTORED'",
                            Integer.class,
                            dispatch.getId());
            Integer expected =
                    jdbc.queryForObject(
                            "select coalesce(max(expected_field_count),0) from text_restoration_authorizations where human_intervention_recovery_dispatch_attempt_id=?",
                            Integer.class,
                            dispatch.getId());
            Integer material =
                    jdbc.queryForObject(
                            "select count(*) from material_upload_authorizations where human_intervention_recovery_dispatch_attempt_id=?",
                            Integer.class,
                            dispatch.getId());
            if (expected == null
                    || expected == 0
                    || !expected.equals(restored)
                    || material == null
                    || material != 0) {
                throw error(
                        "Recovery restoration is incomplete or material reconstruction already began");
            }
        }
        return new Owner(operation.getId(), dispatch.getId());
    }

    private static BusinessValidationException error(String message) {
        return new BusinessValidationException(message);
    }
}

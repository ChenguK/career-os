package com.chengukargbo.careeros.humanreview;

import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;

/** Validates that a downstream authority request belongs to the currently acknowledged recovery owner. */
@Service @Transactional(readOnly=true)
public class HumanInterventionRecoveryAuthority {
    private final HumanInterventionRecoveryDispatchAttemptRepository dispatches;
    private final HumanInterventionRecoveryOperationRepository operations;
    private final SupervisedBrowserSessionRepository lifecycles;
    private final HumanInterventionRecoveryLineageResolver lineage;
    HumanInterventionRecoveryAuthority(HumanInterventionRecoveryDispatchAttemptRepository dispatches,
        HumanInterventionRecoveryOperationRepository operations,SupervisedBrowserSessionRepository lifecycles,
        HumanInterventionRecoveryLineageResolver lineage){this.dispatches=dispatches;this.operations=operations;this.lifecycles=lifecycles;this.lineage=lineage;}

    public Long requireAcknowledgedOwner(UUID dispatchId,Long applicationId,Long sessionId,Long snapshotId,Long approvalId,Long planId){
        if(dispatchId==null)throw error("Recovery dispatch identity is required");
        var dispatch=dispatches.findByDispatchId(dispatchId).orElseThrow(()->error("Recovery dispatch not found"));
        if(dispatch.getState()!=HumanInterventionRecoveryDispatchAttempt.State.WORKER_ACKNOWLEDGED||dispatch.getWorkerId()==null
            ||dispatch.getSupervisedBrowserSessionId()==null||dispatch.crossedProviderBoundary())throw error("Recovery dispatch is not an acknowledged pre-interaction owner");
        var operation=operations.findById(dispatch.getRecoveryOperationId()).orElseThrow(()->error("Recovery operation not found"));
        if(operation.getState()!=HumanInterventionRecoveryOperation.State.IN_PROGRESS||operation.isSubmissionAuthorized()
            ||!operation.isRestoreApprovedText()||!operation.isReconstructApprovedMaterial()
            ||!Objects.equals(operation.getApplicationId(),applicationId)||!Objects.equals(operation.getPreparationSessionId(),sessionId)
            ||!Objects.equals(operation.getSnapshotId(),snapshotId)||!Objects.equals(operation.getPreparationApprovalId(),approvalId)
            ||!Objects.equals(operation.getApprovedFieldPlanId(),planId))throw error("Recovery authority lineage does not match");
        var lifecycle=lifecycles.findById(dispatch.getSupervisedBrowserSessionId()).orElseThrow(()->error("Recovery lifecycle not found"));
        if(lifecycle.getEndedAt()!=null||!Objects.equals(lifecycle.getHumanInterventionRecoveryOperationId(),operation.getId())
            ||!Objects.equals(lifecycle.getHumanInterventionRecoveryDispatchAttemptId(),dispatch.getId()))throw error("Recovery lifecycle ownership does not match");
        var current=lineage.resolve(applicationId,operation.getSourceHumanReviewTaskId());
        if(!HumanInterventionRecoveryService.scope(current).equals(operation.getRecoveryScopeHash())
            ||!lineage.executionStateValidForDispatch(current,operation.getId()))throw error("Recovery authority no longer matches current authoritative state");
        return operation.getId();
    }
    private static BusinessValidationException error(String message){return new BusinessValidationException(message);}
}

package com.chengukargbo.careeros.preparation;

/** Derived policy only: provider evidence remains immutable and independently auditable. */
final class RequiredMaterialSatisfactionPolicy {
    enum State {
        NOT_SATISFIED,
        PROVISIONALLY_SATISFIED_FOR_SUBMISSION,
        VERIFIED_ATTACHED
    }

    private RequiredMaterialSatisfactionPolicy() {}

    static State evaluate(
            boolean required,
            MaterialUploadResult result,
            MaterialUploadProviderVerification verification) {
        if (result == null || verification == null) {
            return State.NOT_SATISFIED;
        }
        if (verification.getOutcome()
                == MaterialUploadProviderVerification.Outcome.PROVIDER_ACCEPTED) {
            return State.VERIFIED_ATTACHED;
        }
        if (!required
                || verification.getOutcome()
                        != MaterialUploadProviderVerification.Outcome
                                .PROVIDER_STATE_INDETERMINATE) {
            return State.NOT_SATISFIED;
        }
        MaterialUploadAuthorization authorization = result.getAuthorization();
        if (authorization == null) {
            return State.NOT_SATISFIED;
        }
        boolean exactAuthorizedInteraction =
                result.getStatus()
                                == MaterialUploadResult.Status
                                        .INTERACTION_COMPLETED_PENDING_PROVIDER_VERIFICATION
                        && result.getInteractionCount() == 1
                        && authorization.getConsumedAt() != null
                        && authorization.getRevokedAt() == null
                        && authorization.isUploadAuthorized()
                        && !authorization.isRefillAuthorized()
                        && !authorization.isContextualAnswerAuthorized()
                        && !authorization.isSubmissionAuthorized()
                        && authorization.getMaximumUploadInteractions() == 1
                        && result.getApplicationId().equals(authorization.getApplicationId())
                        && result.getSessionId().equals(authorization.getSessionId())
                        && result.getSnapshotId().equals(authorization.getSnapshotId())
                        && result.getMaterialId().equals(authorization.getMaterialId())
                        && result.getExternalId().equals(authorization.getExternalId());
        boolean safeProviderPipeline =
                verification.getCandidateCount() == 1
                        && verification.isUploadHandleCreated()
                        && verification.isUploadTargetPresent()
                        && verification.isDirectTransferAttempted()
                        && verification.isDirectTransferSucceeded()
                        && !verification.isDirectTransferFailed()
                        && verification.isFileAssociationRecognized()
                        && verification.isTargetFieldCorrelated()
                        && !verification.isProviderErrorsPresent()
                        && !verification.isErrorState()
                        && verification.getFailedRequestCount() == 0
                        && verification.getPendingRequestCount() == 0
                        && !verification.isTimedOut()
                        && verification.getRelevantRequestCount() > 0
                        && verification.getCompletedRequestCount()
                                == verification.getRelevantRequestCount();
        return exactAuthorizedInteraction && safeProviderPipeline
                ? State.PROVISIONALLY_SATISFIED_FOR_SUBMISSION
                : State.NOT_SATISFIED;
    }
}

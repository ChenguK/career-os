package com.chengukargbo.careeros.preparation;

import jakarta.validation.constraints.*;

import java.time.OffsetDateTime;
import java.util.List;

public final class PreparationWorkflowDtos {
    private PreparationWorkflowDtos() {}

    public enum WorkflowState {
        PREPARATION_NOT_STARTED,
        PREPARING,
        WAITING_FOR_USER_INPUT,
        WAITING_FOR_MATERIAL,
        WAITING_FOR_PROVIDER_VERIFICATION,
        READY_FOR_REVIEW,
        READY_FOR_SUBMISSION,
        BLOCKED_UNSUPPORTED,
        BLOCKED_PROVIDER_STATE,
        PREPARATION_STALE
    }

    public enum NextAction {
        NONE,
        TEXT_RESTORATION_AUTHORIZATION_REQUIRED,
        MATERIAL_UPLOAD_AUTHORIZATION_REQUIRED,
        MANUAL_REVIEW_REQUIRED,
        SUBMISSION_AUTHORIZATION_REQUIRED
    }

    public record HumanRequest(
            String requirementId,
            String category,
            String question,
            String expectedAnswerType,
            boolean required,
            String reason,
            boolean reusableAllowed) {}

    public record HumanResponse(
            Long id,
            String requirementId,
            String category,
            String expectedAnswerType,
            String answerScope,
            String status,
            boolean userConfirmed,
            OffsetDateTime createdAt,
            OffsetDateTime approvedAt,
            OffsetDateTime revokedAt) {}

    public record RunView(
            Long applicationId,
            String company,
            String role,
            WorkflowState state,
            int totalRequirements,
            int readyCount,
            int completedCount,
            int needsInputCount,
            int waitingMaterialCount,
            int waitingVerificationCount,
            List<String> blockers,
            boolean manualReviewComplete,
            boolean readyForSubmission,
            NextAction nextAction,
            List<HumanRequest> humanRequests,
            List<HumanRequest> optionalRequests,
            List<HumanResponse> responses,
            Advanced advanced) {}

    public record Recovery(
            Long assessmentId,
            String evidenceDurability,
            String recoveryDisposition,
            String reasonCode) {}

    public record Advanced(
            Long sessionId,
            Long snapshotId,
            String snapshotFingerprint,
            Long preparationApprovalId,
            Recovery recovery) {
        public Advanced(
                Long sessionId,
                Long snapshotId,
                String snapshotFingerprint,
                Long preparationApprovalId) {
            this(sessionId, snapshotId, snapshotFingerprint, preparationApprovalId, null);
        }
    }

    public record SaveResponseRequest(
            @NotBlank @Size(max = 500) String requirementId,
            @NotBlank String answer,
            @NotNull PreparationHumanResponse.Scope answerScope,
            @AssertTrue(message = "Explicit confirmation is required") boolean userConfirmed) {}
}

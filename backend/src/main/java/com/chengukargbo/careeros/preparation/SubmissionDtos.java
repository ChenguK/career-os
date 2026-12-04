package com.chengukargbo.careeros.preparation;

import jakarta.validation.constraints.*;

import java.time.OffsetDateTime;

public final class SubmissionDtos {
    private SubmissionDtos() {}

    public record Readiness(
            boolean eligible,
            String reasonCode,
            String reason,
            Long applicationId,
            Long sessionId,
            Long snapshotId,
            String snapshotFingerprint,
            Long preparationApprovalId,
            Long executionAuthorizationId,
            Long approvedFieldPlanId,
            String planHash,
            String provider,
            boolean providerSupportsSubmission,
            int plannedFieldCount,
            int preparedFieldCount,
            long unresolvedRequiredQuestions,
            int requiredMaterialCount,
            int acceptedRequiredMaterialCount,
            Long activeAuthorizationId,
            boolean priorVerifiedSubmission,
            String automationState,
            String submissionMode,
            String lockState) {}

    public record AuthorizeRequest(
            @NotNull Long sessionId,
            @NotNull Long snapshotId,
            @NotNull Long preparationApprovalId,
            @NotNull Long executionAuthorizationId,
            @NotNull Long approvedFieldPlanId,
            @NotBlank @Pattern(regexp = "^[0-9a-f]{64}$") String planHash,
            @AssertTrue boolean userAcknowledgedFinalSubmission) {}

    public record AuthorizationResponse(
            Long authorizationId,
            String status,
            Long applicationId,
            Long sessionId,
            Long snapshotId,
            String snapshotFingerprint,
            Long preparationApprovalId,
            Long executionAuthorizationId,
            Long approvedFieldPlanId,
            String planHash,
            Long formTargetId,
            String provider,
            String capability,
            String providerActionIdentity,
            int maximumSubmissionInteractions,
            boolean submissionAuthorized,
            boolean fieldPreparationAuthorized,
            boolean materialUploadAuthorized,
            boolean contextualAnswerAuthorized,
            OffsetDateTime issuedAt,
            OffsetDateTime expiresAt,
            OffsetDateTime consumedAt) {}

    public record ExecutionMaterial(Long materialId, String materialType, String externalId) {}

    public record ExpectedForm(
            String formId, String classification, String disposition, boolean required) {}

    public record ExecutionContract(
            Long authorizationId,
            Long applicationId,
            Long sessionId,
            Long snapshotId,
            String snapshotFingerprint,
            Long preparationApprovalId,
            Long executionAuthorizationId,
            Long approvedFieldPlanId,
            String planHash,
            Long formTargetId,
            String normalizedFormUrl,
            String provider,
            String capability,
            String providerActionIdentity,
            int maximumSubmissionInteractions,
            boolean submissionAuthorized,
            boolean fieldPreparationAuthorized,
            boolean materialUploadAuthorized,
            boolean contextualAnswerAuthorized,
            OffsetDateTime expiresAt,
            java.util.List<ExecutionMaterial> materials,
            java.util.List<String> optionalExternalIds,
            java.util.List<ExpectedForm> expectedForms) {
        public ExecutionContract(
                Long authorizationId,
                Long applicationId,
                Long sessionId,
                Long snapshotId,
                String snapshotFingerprint,
                Long preparationApprovalId,
                Long executionAuthorizationId,
                Long approvedFieldPlanId,
                String planHash,
                Long formTargetId,
                String normalizedFormUrl,
                String provider,
                String capability,
                String providerActionIdentity,
                int maximumSubmissionInteractions,
                boolean submissionAuthorized,
                boolean fieldPreparationAuthorized,
                boolean materialUploadAuthorized,
                boolean contextualAnswerAuthorized,
                OffsetDateTime expiresAt,
                java.util.List<ExecutionMaterial> materials,
                java.util.List<String> optionalExternalIds) {
            this(
                    authorizationId,
                    applicationId,
                    sessionId,
                    snapshotId,
                    snapshotFingerprint,
                    preparationApprovalId,
                    executionAuthorizationId,
                    approvedFieldPlanId,
                    planHash,
                    formTargetId,
                    normalizedFormUrl,
                    provider,
                    capability,
                    providerActionIdentity,
                    maximumSubmissionInteractions,
                    submissionAuthorized,
                    fieldPreparationAuthorized,
                    materialUploadAuthorized,
                    contextualAnswerAuthorized,
                    expiresAt,
                    materials,
                    optionalExternalIds,
                    java.util.List.of());
        }
    }

    public record InteractionRequest(@NotNull Long sessionId) {}

    public record RevokeRequest(@NotNull Long sessionId) {}

    public record ResultRequest(
            @NotBlank
                    @Pattern(
                            regexp =
                                    "SUBMISSION_INTERACTION_COMPLETED_PENDING_VERIFICATION|SUBMISSION_REFUSED_BEFORE_INTERACTION")
                    String status,
            boolean interactionAttempted,
            @Size(max = 500) String safeMessage) {}

    public record ResultResponse(
            Long resultId,
            Long authorizationId,
            String status,
            int interactionCount,
            String safeMessage,
            OffsetDateTime occurredAt,
            boolean authorizationConsumed,
            boolean authorizationRevoked) {}

    public record VerificationRequest(
            @NotBlank @Pattern(regexp = "^[0-9a-f]{64}$") String verificationKey,
            @NotBlank @Pattern(regexp = "ACCEPTED|REJECTED|PROCESSING_TIMEOUT|INDETERMINATE")
                    String outcome,
            @Pattern(regexp = "^[0-9a-f]{64}$") String providerSubmissionReferenceHash,
            boolean confirmationStatePresent,
            @NotNull OffsetDateTime observedAt) {}

    public record VerificationResponse(
            Long verificationId,
            Long resultId,
            String outcome,
            boolean lifecycleTransitioned,
            String applicationStatus,
            String lockState,
            OffsetDateTime observedAt) {}
}

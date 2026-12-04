package com.chengukargbo.careeros.preparation;

import jakarta.validation.constraints.*;

import java.time.OffsetDateTime;
import java.util.UUID;

public final class ResumeUploadAuthorizationDtos {
    private ResumeUploadAuthorizationDtos() {}

    public record AuthorizeRequest(
            @NotNull Long sessionId,
            @NotNull Long snapshotId,
            @NotNull Long preparationApprovalId,
            @NotNull Long executionAuthorizationId,
            @NotNull Long approvedFieldPlanId,
            @NotNull Long careerMaterialId,
            @NotBlank @Pattern(regexp = "[0-9a-f]{64}") String expectedPlanHash,
            @AssertTrue(
                            message =
                                    "Explicit resume-upload authorization acknowledgement is required")
                    boolean acknowledged,
            UUID recoveryDispatchId,
            UUID providerUploadOperationId) {
        public AuthorizeRequest(
                Long sessionId,
                Long snapshotId,
                Long preparationApprovalId,
                Long executionAuthorizationId,
                Long approvedFieldPlanId,
                Long careerMaterialId,
                String expectedPlanHash,
                boolean acknowledged,
                UUID recoveryDispatchId) {
            this(
                    sessionId,
                    snapshotId,
                    preparationApprovalId,
                    executionAuthorizationId,
                    approvedFieldPlanId,
                    careerMaterialId,
                    expectedPlanHash,
                    acknowledged,
                    recoveryDispatchId,
                    null);
        }

        public AuthorizeRequest(
                Long sessionId,
                Long snapshotId,
                Long preparationApprovalId,
                Long executionAuthorizationId,
                Long approvedFieldPlanId,
                Long careerMaterialId,
                String expectedPlanHash,
                boolean acknowledged) {
            this(
                    sessionId,
                    snapshotId,
                    preparationApprovalId,
                    executionAuthorizationId,
                    approvedFieldPlanId,
                    careerMaterialId,
                    expectedPlanHash,
                    acknowledged,
                    null,
                    null);
        }
    }

    public record Eligibility(
            boolean eligible,
            String reasonCode,
            String reason,
            Long applicationId,
            Long sessionId,
            String sessionState,
            Long snapshotId,
            String snapshotFingerprint,
            Long preparationApprovalId,
            Long executionAuthorizationId,
            Long approvedFieldPlanId,
            Long materialId,
            String materialType,
            boolean digestVerified,
            String provider,
            boolean providerIdentityAvailable,
            String externalId,
            String expectedControlType,
            Long activeAuthorizationId,
            String activeAuthorizationStatus,
            OffsetDateTime activeAuthorizationExpiresAt,
            String submissionMode) {}

    public record AuthorizationResponse(
            Long authorizationId,
            String operation,
            String status,
            Long applicationId,
            Long sessionId,
            Long snapshotId,
            String snapshotFingerprint,
            Long preparationApprovalId,
            int approvalVersion,
            String approvedPlanHash,
            Long executionAuthorizationId,
            Long approvedFieldPlanId,
            Long materialId,
            String materialType,
            Long formTargetId,
            String provider,
            String externalId,
            String expectedControlType,
            int maximumUploadInteractions,
            OffsetDateTime issuedAt,
            OffsetDateTime expiresAt,
            OffsetDateTime consumedAt,
            boolean uploadAuthorized,
            boolean refillAuthorized,
            boolean contextualAnswerAuthorized,
            boolean submissionAuthorized) {}
}

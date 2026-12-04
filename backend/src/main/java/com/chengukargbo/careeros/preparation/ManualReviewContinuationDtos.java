package com.chengukargbo.careeros.preparation;

import jakarta.validation.constraints.*;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public final class ManualReviewContinuationDtos {
    private ManualReviewContinuationDtos() {}

    public record AuthorizeTextRestorationRequest(
            @NotNull Long sessionId,
            @NotNull Long preparationApprovalId,
            @NotNull Long approvedFieldPlanId,
            @AssertTrue(message = "Explicit restoration acknowledgement is required")
                    boolean acknowledged,
            UUID recoveryDispatchId) {
        public AuthorizeTextRestorationRequest(
                Long sessionId,
                Long preparationApprovalId,
                Long approvedFieldPlanId,
                boolean acknowledged) {
            this(sessionId, preparationApprovalId, approvedFieldPlanId, acknowledged, null);
        }
    }

    public record RestorationItem(
            String externalId, String canonicalKey, String inputType, String valueFormat) {}

    public record RestorationExecutionItem(
            String externalId,
            String canonicalKey,
            String inputType,
            String approvedValue,
            String valueFormat,
            SelectionExecutionBinding selectionBinding) {
        public RestorationExecutionItem(
                String externalId,
                String canonicalKey,
                String inputType,
                String approvedValue,
                String valueFormat) {
            this(externalId, canonicalKey, inputType, approvedValue, valueFormat, null);
        }
    }

    public record RestorationExecutionContract(
            Long authorizationId,
            Long applicationId,
            Long sessionId,
            String normalizedFormUrl,
            int expectedFieldCount,
            String status,
            boolean refillAuthorized,
            boolean uploadAuthorized,
            boolean contextualAnswerAuthorized,
            boolean submissionAuthorized,
            List<RestorationExecutionItem> items) {}

    public record BeginRestorationRequest(@NotNull Long sessionId) {}

    public record RestorationResultRequest(
            @NotBlank String externalId,
            @NotBlank String canonicalKey,
            @NotBlank String outcome,
            String safeReason) {}

    public record RecordRestorationResultsRequest(
            @NotNull Long sessionId,
            @NotNull @Size(min = 1) List<RestorationResultRequest> results) {}

    public record RestorationProgressRequest(
            @NotNull Long sessionId,
            String externalId,
            String controlType,
            String externalOptionId,
            @NotBlank String phase,
            @NotBlank String state,
            @NotBlank String operation,
            String failureCategory,
            @Size(max = 500) String safeMessage,
            boolean interactionBegan,
            boolean controlChanged) {}

    public record TextRestorationResponse(
            Long id,
            Long applicationId,
            Long sessionId,
            Long snapshotId,
            String snapshotFingerprint,
            Long preparationApprovalId,
            int approvalVersion,
            String approvedPlanHash,
            Long approvedFieldPlanId,
            int expectedFieldCount,
            String status,
            String operation,
            OffsetDateTime issuedAt,
            OffsetDateTime expiresAt,
            boolean refillAuthorized,
            boolean uploadAuthorized,
            boolean contextualAnswerAuthorized,
            boolean submissionAuthorized,
            List<RestorationItem> items) {}
}

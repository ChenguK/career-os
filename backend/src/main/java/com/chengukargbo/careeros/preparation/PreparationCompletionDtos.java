package com.chengukargbo.careeros.preparation;

import jakarta.validation.constraints.*;

import java.time.OffsetDateTime;
import java.util.List;

public final class PreparationCompletionDtos {
    private PreparationCompletionDtos() {}

    public record CompleteRequest(
            @NotNull Long sessionId,
            @NotNull Long preparationApprovalId,
            @NotNull Long executionAuthorizationId,
            @NotNull Long approvedFieldPlanId,
            @NotBlank @Pattern(regexp = "^[0-9a-f]{64}$") String planHash,
            @Min(0) int expectedExecutableFieldCount,
            boolean uploadAuthorized,
            @NotBlank String submissionMode) {}

    public record Field(
            String externalId,
            String canonicalKey,
            String answerType,
            String outcome,
            String safeMessage,
            OffsetDateTime preparedAt) {}

    public record Material(
            String externalId,
            boolean required,
            Long materialId,
            String materialType,
            String readinessState) {}

    public record Response(
            Long applicationId,
            Long sessionId,
            Long preparationApprovalId,
            int approvalVersion,
            Long executionAuthorizationId,
            Long approvedFieldPlanId,
            String planHash,
            Long snapshotId,
            String snapshotFingerprint,
            OffsetDateTime completedAt,
            int plannedCount,
            int preparedCount,
            int failedCount,
            int skippedCount,
            List<Field> fields,
            int intentionallyUnmappedCount,
            List<Material> materials,
            boolean uploadAuthorized,
            String submissionMode,
            String state) {}

    public record Eligibility(
            boolean eligible,
            boolean alreadyCompleted,
            String reasonCode,
            String reason,
            Long applicationId,
            Long sessionId,
            Long preparationApprovalId,
            Long executionAuthorizationId,
            Long approvedFieldPlanId,
            int plannedCount,
            int preparedCount,
            int failedCount,
            int skippedCount,
            int intentionallyUnmappedCount,
            int materialCount,
            boolean uploadAuthorized,
            String submissionMode,
            String state) {}
}

package com.chengukargbo.careeros.preparation;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.time.OffsetDateTime;
import java.util.List;

public final class PreparationExecutionDtos {
    private PreparationExecutionDtos() {}

    public enum AuthorizationStatus {
        CURRENT,
        EXPIRED,
        CONSUMED,
        REVOKED,
        DRIFTED,
        INACTIVE
    }

    public record ResumeRequest(
            @NotNull Long sessionId,
            @NotNull Long preparationApprovalId,
            @NotBlank @Pattern(regexp = "^[0-9a-f]{64}$") String planHash) {}

    public record Contract(
            Long applicationId,
            Long sessionId,
            Long preparationApprovalId,
            Long executionAuthorizationId,
            Long approvedFieldPlanId,
            int approvalVersion,
            String schemaVersion,
            String planHash,
            Long snapshotId,
            String snapshotFingerprint,
            String normalizedFormUrl,
            OffsetDateTime authorizedAt,
            OffsetDateTime expiresAt,
            AuthorizationStatus authorizationStatus,
            int expectedExecutableFieldCount,
            List<FieldPreparationDtos.PlanItemResponse> fields,
            List<String> intentionallyUnmappedOptionalIds,
            List<FrozenMaterial> materials,
            boolean uploadAuthorized,
            String submissionMode) {}

    public record BeginRequest(
            @NotNull Long sessionId,
            @NotNull Long preparationApprovalId,
            @NotBlank @Pattern(regexp = "^[0-9a-f]{64}$") String planHash) {}

    public record AuthorizationResponse(
            Long authorizationId,
            Long applicationId,
            Long sessionId,
            Long snapshotId,
            Long preparationApprovalId,
            String planHash,
            OffsetDateTime issuedAt,
            OffsetDateTime expiresAt,
            OffsetDateTime begunAt,
            AuthorizationStatus status,
            boolean executable,
            boolean uploadAuthorized,
            boolean contextualAnswerAuthorized,
            boolean submissionAuthorized,
            String submissionMode) {}

    public record FrozenMaterial(
            String externalId,
            boolean required,
            Long materialId,
            String materialType,
            Long fileSize,
            OffsetDateTime materialUpdatedAt) {}
}

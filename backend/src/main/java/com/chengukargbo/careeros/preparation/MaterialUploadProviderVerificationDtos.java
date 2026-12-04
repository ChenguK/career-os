package com.chengukargbo.careeros.preparation;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.time.OffsetDateTime;

public final class MaterialUploadProviderVerificationDtos {
    private MaterialUploadProviderVerificationDtos() {}

    public record Widget(
            @Min(0) @Max(20) int candidateCount,
            boolean attachmentPresent,
            boolean removeControlPresent,
            boolean replaceControlPresent,
            boolean statusRolePresent,
            boolean progressPresent,
            boolean successState,
            boolean errorState,
            boolean additionalActionPresent) {}

    public record Evidence(
            @Min(0) @Max(20) int relevantRequestCount,
            @Min(0) @Max(20) int pendingRequestCount,
            @Min(0) @Max(20) int completedRequestCount,
            @Min(0) @Max(20) int failedRequestCount,
            boolean timedOut,
            @Min(0) @Max(60000) int observationDurationMs,
            @NotNull @Valid Widget widget,
            boolean uploadHandleCreated,
            boolean uploadTargetPresent,
            boolean directTransferAttempted,
            boolean directTransferSucceeded,
            boolean directTransferFailed,
            @Min(0) @Max(60000) int directTransferDurationMs,
            boolean fileAssociationRecognized,
            boolean targetFieldCorrelated,
            boolean fileValueAttached,
            boolean providerErrorsPresent) {}

    public record FileObservation(
            @NotBlank @Size(max = 255) String filename,
            @PositiveOrZero long size,
            @NotBlank @Size(max = 120) String mimeType,
            @NotBlank @Size(max = 200) String providerFieldId,
            Boolean displayedFilenameMatch) {}

    public record Request(
            @NotBlank @Pattern(regexp = "^[0-9a-f]{64}$") String verificationKey,
            @NotBlank String outcome,
            @NotNull OffsetDateTime observedAt,
            @NotNull @Valid Evidence evidence,
            @Valid FileObservation fileObservation) {
        public Request(
                String verificationKey,
                String outcome,
                OffsetDateTime observedAt,
                Evidence evidence) {
            this(verificationKey, outcome, observedAt, evidence, null);
        }
    }

    public record Response(
            Long id,
            Long resultId,
            Long authorizationId,
            Long applicationId,
            Long sessionId,
            Long snapshotId,
            Long materialId,
            String provider,
            String externalId,
            String outcome,
            String verificationKey,
            OffsetDateTime observedAt,
            Evidence evidence,
            FileObservation fileObservation,
            OffsetDateTime createdAt) {}

    public record Status(
            Long resultId,
            String interactionStatus,
            boolean interactionAttempted,
            Long verificationId,
            String providerOutcome,
            String materialSatisfaction,
            String summary,
            OffsetDateTime observedAt) {}
}

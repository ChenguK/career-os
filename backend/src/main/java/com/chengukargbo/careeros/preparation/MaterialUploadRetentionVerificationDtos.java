package com.chengukargbo.careeros.preparation;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.time.OffsetDateTime;

public final class MaterialUploadRetentionVerificationDtos {
    private MaterialUploadRetentionVerificationDtos() {}

    public record Evidence(
            @Min(0) @Max(20) int candidateCount,
            boolean controlConnected,
            boolean controlEnabled,
            boolean rawControlNonEmpty,
            boolean attachmentIndicatorPresent,
            boolean removeIndicatorPresent,
            boolean replaceIndicatorPresent,
            boolean statusIndicatorPresent,
            boolean typedFileStatePresent,
            boolean requirementSatisfied,
            @Min(0) @Max(60000) int observationDurationMs) {}

    public record Request(
            @NotBlank @Pattern(regexp = "^[0-9a-f]{64}$") String verificationKey,
            @NotBlank String outcome,
            @NotNull OffsetDateTime observedAt,
            @NotNull @Valid Evidence evidence) {}

    public record Response(
            Long id,
            Long resultId,
            Long authorizationId,
            Long providerVerificationId,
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
            OffsetDateTime createdAt) {}

    public record Status(
            Long resultId,
            Long retentionVerificationId,
            String outcome,
            boolean currentlySatisfied,
            OffsetDateTime observedAt,
            String summary) {}

    public record Contract(
            Long applicationId,
            Long sessionId,
            Long snapshotId,
            Long resultId,
            Long authorizationId,
            Long providerVerificationId,
            Long materialId,
            String provider,
            String normalizedFormUrl,
            String externalId,
            String expectedControlType,
            boolean readOnly,
            boolean materialFetchAuthorized,
            boolean uploadAuthorized,
            boolean textMutationAuthorized,
            boolean contextualAnswerAuthorized,
            boolean submissionAuthorized) {}
}

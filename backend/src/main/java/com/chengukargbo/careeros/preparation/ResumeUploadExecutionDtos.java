package com.chengukargbo.careeros.preparation;

import jakarta.validation.constraints.*;

import java.time.OffsetDateTime;

public final class ResumeUploadExecutionDtos {
    private ResumeUploadExecutionDtos() {}

    public record ContractRequest(@NotNull Long sessionId) {}

    public record Contract(
            Long applicationId,
            Long sessionId,
            Long authorizationId,
            Long snapshotId,
            String snapshotFingerprint,
            String provider,
            String normalizedFormUrl,
            String externalId,
            String expectedControlType,
            Long materialId,
            String materialType,
            long materialSize,
            String materialMimeType,
            String materialFilename,
            String byteCapability,
            OffsetDateTime expiresAt,
            int maximumUploadInteractions,
            boolean uploadAuthorized,
            boolean refillAuthorized,
            boolean contextualAnswerAuthorized,
            boolean submissionAuthorized,
            String submissionMode) {}

    public record ResultRequest(
            @NotBlank String status,
            boolean interactionAttempted,
            @Size(max = 500) String safeMessage,
            @Size(max = 36) String supervisedBrowserSessionId) {
        public ResultRequest(String status, boolean interactionAttempted, String safeMessage) {
            this(status, interactionAttempted, safeMessage, null);
        }
    }

    public record ResultResponse(
            Long resultId,
            Long authorizationId,
            String status,
            int interactionCount,
            String safeMessage,
            OffsetDateTime occurredAt,
            boolean authorizationConsumed,
            boolean authorizationRevoked) {}
}

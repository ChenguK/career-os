package com.chengukargbo.careeros.preparation;

import jakarta.validation.constraints.*;

import java.time.OffsetDateTime;

public final class MaterialVerificationRecoveryDtos {
    private MaterialVerificationRecoveryDtos() {}

    public record ReconcileRequest(
            @NotNull Long sessionId,
            @NotNull Long uploadResultId,
            @NotNull Long providerVerificationId,
            @NotNull Long supervisedBrowserSessionId,
            @NotBlank String evidenceDurability,
            @NotBlank @Size(max = 80) String reasonCode,
            @Size(max = 200) String durableProviderReference) {}

    public record Response(
            Long assessmentId,
            Long applicationId,
            Long sessionId,
            Long uploadResultId,
            Long providerVerificationId,
            Long supervisedBrowserSessionId,
            String evidenceDurability,
            String recoveryDisposition,
            String reasonCode,
            String durableProviderReference,
            OffsetDateTime assessedAt) {}
}

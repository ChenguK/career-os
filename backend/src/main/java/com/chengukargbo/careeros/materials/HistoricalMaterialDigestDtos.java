package com.chengukargbo.careeros.materials;

import com.chengukargbo.careeros.materials.CareerMaterial.MaterialType;

import jakarta.validation.constraints.*;

import java.time.OffsetDateTime;

public final class HistoricalMaterialDigestDtos {
    private HistoricalMaterialDigestDtos() {}

    public record VerifyRequest(
            @NotNull MaterialType expectedMaterialType,
            @NotBlank @Pattern(regexp = "[0-9a-f]{64}") String expectedVersionIdentity,
            @NotNull @Positive Long expectedFileSize,
            @NotNull OffsetDateTime expectedUpdatedAt) {}

    public enum VerificationResult {
        BACKFILLED,
        VERIFIED_UNCHANGED
    }

    public record VerifyResponse(
            Long materialId,
            MaterialType materialType,
            VerificationResult result,
            String algorithm,
            String contentSha256,
            long fileSize,
            OffsetDateTime materialUpdatedAt) {}

    public record StatusResponse(
            Long materialId,
            MaterialType materialType,
            long fileSize,
            OffsetDateTime materialUpdatedAt,
            String versionIdentity,
            MaterialContentVerificationService.Status status) {}
}

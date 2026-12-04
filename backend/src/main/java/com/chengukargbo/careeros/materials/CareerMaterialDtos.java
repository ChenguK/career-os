package com.chengukargbo.careeros.materials;

import com.chengukargbo.careeros.materials.CareerMaterial.MaterialType;

import java.time.OffsetDateTime;
import java.util.List;

public final class CareerMaterialDtos {
    private CareerMaterialDtos() {}

    public record RoutingSummary(
            String primaryFamily,
            List<String> additionalFamilies,
            List<String> specialties,
            List<String> titles,
            boolean current) {}

    public record Response(
            Long id,
            Long applicantProfileId,
            MaterialType materialType,
            String displayName,
            String originalFilename,
            String mimeType,
            long fileSize,
            boolean active,
            String notes,
            String targetJobFamily,
            String targetSeniority,
            String versionLabel,
            boolean profileDefault,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt,
            RoutingSummary routing,
            boolean fileAvailable) {}
}

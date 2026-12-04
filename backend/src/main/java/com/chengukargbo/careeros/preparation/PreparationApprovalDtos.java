package com.chengukargbo.careeros.preparation;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

import java.time.OffsetDateTime;
import java.util.List;

public final class PreparationApprovalDtos {
    private PreparationApprovalDtos() {}

    public enum Status {
        NONE,
        CURRENT,
        EXECUTED,
        INACTIVE,
        STALE,
        REVOKED
    }

    public enum Integrity {
        MATCHING,
        DRIFTED
    }

    public record ApproveRequest(
            @NotBlank @Pattern(regexp = "^[0-9a-f]{64}$") String planHash,
            @AssertTrue(message = "Explicit approval acknowledgement is required")
                    boolean acknowledged) {}

    public record FrozenItem(
            String kind,
            String externalId,
            boolean required,
            String inputType,
            String mappingState,
            String canonicalKey,
            String authoritySource,
            String readinessState,
            boolean blocking,
            Long materialId,
            String materialType) {}

    public record Response(
            Long applicationId,
            String schemaVersion,
            String currentPlanHash,
            Status status,
            Integrity integrity,
            boolean executable,
            Long approvalId,
            Integer version,
            Long sessionId,
            Long snapshotId,
            String snapshotFingerprint,
            String approvedPlanHash,
            String approvalSource,
            OffsetDateTime approvedAt,
            OffsetDateTime revokedAt,
            List<FrozenItem> items) {}
}

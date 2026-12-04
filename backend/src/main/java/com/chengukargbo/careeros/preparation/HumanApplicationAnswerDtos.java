package com.chengukargbo.careeros.preparation;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.time.OffsetDateTime;
import java.util.List;

public final class HumanApplicationAnswerDtos {
    private HumanApplicationAnswerDtos() {}

    public record CaptureRequest(
            @NotNull Long preparationSessionId,
            @NotNull Long snapshotId,
            @NotNull Long preparationApprovalId,
            @NotBlank String supervisedBrowserSessionId,
            @NotBlank @Size(max = 40) String provider,
            @NotBlank @Size(max = 200) String formExternalKey,
            @NotNull OffsetDateTime capturedAt,
            @NotEmpty List<@Valid ValueInput> values) {}

    public record ValueInput(
            @NotBlank @Size(max = 200) String externalFieldId,
            @NotBlank @Pattern(regexp = "^[0-9a-f]{64}$") String questionFingerprint,
            @Size(max = 80) String canonicalKey,
            @NotBlank String controlType,
            @NotNull String valueJson,
            @NotBlank String provenance) {}

    public record CaptureResponse(
            Long captureId,
            Long applicationId,
            Long snapshotId,
            Long preparationApprovalId,
            Long humanReviewTaskId,
            String supervisedBrowserSessionId,
            OffsetDateTime capturedAt,
            int valueCount,
            List<Value> values) {}

    public record Value(
            String externalFieldId,
            String questionFingerprint,
            String canonicalKey,
            String controlType,
            String valueJson,
            String provenance,
            boolean required,
            boolean applicationScoped) {}
}

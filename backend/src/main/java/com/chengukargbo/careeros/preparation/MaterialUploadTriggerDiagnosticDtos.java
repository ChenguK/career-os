package com.chengukargbo.careeros.preparation;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.time.OffsetDateTime;
import java.util.List;

public final class MaterialUploadTriggerDiagnosticDtos {
    private MaterialUploadTriggerDiagnosticDtos() {}

    private static final String PHASE =
            "BEFORE_INPUT|INPUT_TO_CHANGE|CHANGE_TO_RESOLVED|AFTER_RESOLVED";

    public record Sample(
            @Min(1) @Max(64) int sequence,
            @NotBlank
                    @Pattern(
                            regexp =
                                    "BEFORE_FILE_INTERACTION|INPUT_EVENT|CHANGE_EVENT|SET_INPUT_FILES_RESOLVED|OBSERVATION_ENDED")
                    String phase,
            @Min(0) @Max(20) int exactCandidateCount,
            boolean originalConnected,
            Boolean eventTargetIsOriginal,
            boolean currentExactIsOriginal,
            boolean replacementDetected,
            boolean ambiguityDetected) {}

    public record Event(
            @Min(1) @Max(64) int sequence,
            @NotBlank
                    @Pattern(
                            regexp =
                                    "BEFORE_FILE_INTERACTION|INPUT_EVENT|CHANGE_EVENT|SET_INPUT_FILES_RESOLVED|ORIGINAL_CONTROL_DISCONNECTED|EXACT_CONTROL_REPLACED|CLASSIFIED_UPLOAD_REQUEST_STARTED|UNCLASSIFIED_ASHBY_MUTATION_STARTED|UNCLASSIFIED_PROVIDER_MUTATION_STARTED|REQUEST_COMPLETED|REQUEST_FAILED|OBSERVATION_ENDED")
                    String type,
            @NotBlank @Pattern(regexp = PHASE) String interactionPhase) {}

    public record MutationCandidate(
            @Min(1) @Max(20) int sequence,
            @NotBlank @Pattern(regexp = "POST|PUT|PATCH") String method,
            @NotBlank @Size(max = 100) String host,
            @NotBlank @Size(max = 120) @Pattern(regexp = "^/[A-Za-z0-9._:/-]*$") String pathname,
            @NotBlank @Pattern(regexp = "fetch|xhr") String resourceType,
            @NotBlank @Pattern(regexp = "STARTED|COMPLETED|FAILED") String state,
            @Min(100) @Max(599) Integer status,
            @Min(0) @Max(60000) int durationMs,
            @NotBlank @Pattern(regexp = PHASE) String interactionPhase) {}

    public record Request(
            @NotBlank @Pattern(regexp = "^[0-9a-f]{64}$") String diagnosticKey,
            @NotNull OffsetDateTime observedAt,
            @NotBlank
                    @Pattern(
                            regexp =
                                    "CONTROL_STABLE|CONTROL_REPLACED|CONTROL_DISCONNECTED_NO_REPLACEMENT|CONTROL_BECAME_AMBIGUOUS|CONTROL_STATE_INDETERMINATE")
                    String controlTransition,
            @NotNull @Size(min = 1, max = 64) List<@Valid Sample> samples,
            @NotNull @Size(min = 1, max = 64) List<@Valid Event> events,
            @NotNull @Size(max = 20) List<@Valid MutationCandidate> mutationCandidates) {}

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
            String diagnosticKey,
            OffsetDateTime observedAt,
            String controlTransition,
            List<Sample> samples,
            List<Event> events,
            List<MutationCandidate> mutationCandidates,
            OffsetDateTime createdAt) {}

    public record Summary(
            Long diagnosticId,
            Long resultId,
            String controlTransition,
            int sampleCount,
            int eventCount,
            int mutationCandidateCount,
            long completedMutationCount,
            long failedMutationCount,
            long pendingMutationCount,
            OffsetDateTime observedAt) {}
}

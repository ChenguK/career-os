package com.chengukargbo.careeros.preparation;

import jakarta.validation.constraints.*;

import java.time.OffsetDateTime;
import java.util.List;

public final class PreparationExecutionAttemptDtos {
    private PreparationExecutionAttemptDtos() {}

    public enum Stage {
        BROWSER_STARTED,
        PROVIDER_CONTACT_STARTED,
        PROVIDER_MUTATION_STARTED,
        FIELD_INTERACTION_STARTED,
        FIELD_PREPARATION_COMPLETED,
        MATERIAL_INTERACTION_STARTED,
        MATERIAL_INTERACTION_COMPLETED,
        PROVIDER_VERIFICATION_COMPLETED
    }

    public enum LocalStage {
        AUTHORIZATION_VALIDATION,
        EXECUTION_CONTRACT_VALIDATION,
        ADAPTER_RESOLUTION,
        CAPABILITY_RESOLUTION,
        BROWSER_LAUNCH,
        BROWSER_CONTEXT_CREATION,
        PAGE_CREATION,
        NAVIGATION_SETUP,
        NAVIGATION_REQUEST,
        PROVIDER_CONTACT,
        FIELD_EXECUTION,
        MATERIAL_UPLOAD,
        PROVIDER_VERIFICATION,
        EXECUTION_COMPLETION
    }

    public enum TerminalStatus {
        COMPLETED,
        FAILED_LOCAL,
        FAILED_AFTER_CONTACT,
        FAILED_AFTER_MUTATION,
        /** Historical compatibility values. */
        FAILED_BEFORE_PROVIDER,
        FAILED_AFTER_PROVIDER
    }

    public enum RecoveryEligibility {
        NOT_RECOVERABLE_LEGACY_UNKNOWN,
        RECOVERABLE_NO_WORKER_ATTEMPT,
        RECOVERABLE_FAILED_BEFORE_PROVIDER,
        REQUIRES_RECONCILIATION_PROVIDER_CONTACT_NO_MUTATION,
        NOT_RECOVERABLE_PROVIDER_MUTATION_STARTED,
        NOT_RECOVERABLE_WORKER_IN_PROGRESS,
        NOT_RECOVERABLE_PROVIDER_INTERACTION_STARTED,
        NOT_RECOVERABLE_COMPLETED,
        NOT_RECOVERABLE_NOT_CONSUMED
    }

    public record StartRequest(
            @NotNull Long sessionId,
            @NotNull Long snapshotId,
            @NotNull Long preparationApprovalId,
            @NotNull Long fieldPlanId,
            @NotBlank @Pattern(regexp = "^[0-9a-f]{64}$") String planHash) {}

    public record LocalFailureRequest(
            @NotNull LocalStage stage,
            @NotBlank @Size(max = 80) @Pattern(regexp = "^[A-Z][A-Z0-9_]{0,79}$")
                    String sanitizedErrorCode) {}

    public record TerminalRequest(
            @NotNull TerminalStatus status,
            @Size(max = 80) @Pattern(regexp = "^[A-Z][A-Z0-9_]{0,79}$")
                    String safeFailureClassification,
            LocalStage failedStage,
            @Size(max = 80) @Pattern(regexp = "^[A-Z][A-Z0-9_]{0,79}$") String sanitizedErrorCode) {
        public TerminalRequest(TerminalStatus status, String safeFailureClassification) {
            this(status, safeFailureClassification, null, null);
        }
    }

    public record Event(
            String type,
            OffsetDateTime occurredAt,
            String safeFailureClassification,
            LocalStage executionStage,
            String sanitizedErrorCode) {}

    public record Response(
            Long attemptId,
            Long applicationId,
            Long sessionId,
            Long snapshotId,
            Long preparationApprovalId,
            Long executionAuthorizationId,
            Long fieldPlanId,
            String planHash,
            OffsetDateTime workerStartedAt,
            OffsetDateTime browserStartedAt,
            OffsetDateTime providerContactStartedAt,
            OffsetDateTime providerMutationStartedAt,
            OffsetDateTime fieldInteractionStartedAt,
            OffsetDateTime providerInteractionStartedAt,
            OffsetDateTime terminalAt,
            TerminalStatus terminalStatus,
            String safeFailureClassification,
            RecoveryEligibility recoveryEligibility,
            List<Event> events) {}

    public record EvidenceResponse(
            Long authorizationId,
            boolean consumed,
            boolean historicalEvidenceIncomplete,
            Long attemptId,
            RecoveryEligibility recoveryEligibility,
            Response attempt) {}
}

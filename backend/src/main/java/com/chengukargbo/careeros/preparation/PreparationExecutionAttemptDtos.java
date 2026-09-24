package com.chengukargbo.careeros.preparation;

import java.time.OffsetDateTime;
import java.util.List;
import jakarta.validation.constraints.*;

public final class PreparationExecutionAttemptDtos {
    private PreparationExecutionAttemptDtos(){}
    public enum Stage { BROWSER_STARTED, PROVIDER_CONTACT_STARTED, PROVIDER_MUTATION_STARTED, FIELD_INTERACTION_STARTED }
    public enum TerminalStatus {
        COMPLETED, FAILED_LOCAL, FAILED_AFTER_CONTACT, FAILED_AFTER_MUTATION,
        /** Historical compatibility values. */ FAILED_BEFORE_PROVIDER, FAILED_AFTER_PROVIDER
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
    public record StartRequest(@NotNull Long sessionId,@NotNull Long snapshotId,
        @NotNull Long preparationApprovalId,@NotNull Long fieldPlanId,
        @NotBlank @Pattern(regexp="^[0-9a-f]{64}$") String planHash){}
    public record TerminalRequest(@NotNull TerminalStatus status,
        @Size(max=80) @Pattern(regexp="^[A-Z][A-Z0-9_]{0,79}$") String safeFailureClassification){}
    public record Event(String type,OffsetDateTime occurredAt,String safeFailureClassification){}
    public record Response(Long attemptId,Long applicationId,Long sessionId,Long snapshotId,
        Long preparationApprovalId,Long executionAuthorizationId,Long fieldPlanId,String planHash,
        OffsetDateTime workerStartedAt,OffsetDateTime browserStartedAt,OffsetDateTime providerContactStartedAt,
        OffsetDateTime providerMutationStartedAt,OffsetDateTime fieldInteractionStartedAt,
        OffsetDateTime providerInteractionStartedAt,
        OffsetDateTime terminalAt,TerminalStatus terminalStatus,String safeFailureClassification,
        RecoveryEligibility recoveryEligibility,List<Event> events){}
    public record EvidenceResponse(Long authorizationId,boolean consumed,boolean historicalEvidenceIncomplete,
        Long attemptId,RecoveryEligibility recoveryEligibility,Response attempt){}
}

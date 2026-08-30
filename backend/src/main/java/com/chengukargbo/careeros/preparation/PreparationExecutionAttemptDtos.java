package com.chengukargbo.careeros.preparation;

import java.time.OffsetDateTime;
import java.util.List;
import jakarta.validation.constraints.*;

public final class PreparationExecutionAttemptDtos {
    private PreparationExecutionAttemptDtos(){}
    public enum TerminalStatus { COMPLETED, FAILED_BEFORE_PROVIDER, FAILED_AFTER_PROVIDER }
    public enum RecoveryEligibility {
        NOT_RECOVERABLE_LEGACY_UNKNOWN,
        RECOVERABLE_NO_WORKER_ATTEMPT,
        RECOVERABLE_FAILED_BEFORE_PROVIDER,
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
        OffsetDateTime workerStartedAt,OffsetDateTime providerInteractionStartedAt,
        OffsetDateTime terminalAt,TerminalStatus terminalStatus,String safeFailureClassification,
        RecoveryEligibility recoveryEligibility,List<Event> events){}
    public record EvidenceResponse(Long authorizationId,boolean consumed,boolean historicalEvidenceIncomplete,
        Long attemptId,RecoveryEligibility recoveryEligibility,Response attempt){}
}

package com.chengukargbo.careeros.humanreview;

import jakarta.persistence.*;

import java.time.OffsetDateTime;
import java.util.UUID;

@Entity
@Table(name = "human_intervention_recovery_dispatch_attempts")
public class HumanInterventionRecoveryDispatchAttempt {
    public enum State {
        CREATED,
        CLAIMED,
        WORKER_ACKNOWLEDGED,
        PROVIDER_INTERACTION_STARTED,
        WAITING_FOR_HUMAN,
        COMPLETED,
        FAILED,
        ABANDONED
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "recovery_operation_id", nullable = false)
    private Long recoveryOperationId;

    @Column(name = "dispatch_id", nullable = false, unique = true)
    private UUID dispatchId;

    @Column(name = "attempt_ordinal", nullable = false)
    private int attemptOrdinal;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 40)
    private State state;

    @Column(name = "claimant_id", length = 200)
    private String claimantId;

    @Column(name = "worker_id", length = 200)
    private String workerId;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    @Column(name = "claimed_at")
    private OffsetDateTime claimedAt;

    @Column(name = "lease_expires_at")
    private OffsetDateTime leaseExpiresAt;

    @Column(name = "heartbeat_at")
    private OffsetDateTime heartbeatAt;

    @Column(name = "worker_acknowledged_at")
    private OffsetDateTime workerAcknowledgedAt;

    @Column(name = "provider_interaction_started_at")
    private OffsetDateTime providerInteractionStartedAt;

    @Column(name = "supervised_browser_session_id")
    private Long supervisedBrowserSessionId;

    @Column(name = "terminal_at")
    private OffsetDateTime terminalAt;

    @Column(name = "safe_classification", length = 100)
    private String safeClassification;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @Column(name = "reconstruction_phase", nullable = false, length = 48)
    private String reconstructionPhase = "DISPATCH_ACQUIRED";

    protected HumanInterventionRecoveryDispatchAttempt() {}

    HumanInterventionRecoveryDispatchAttempt(Long operationId, int ordinal, OffsetDateTime now) {
        recoveryOperationId = operationId;
        attemptOrdinal = ordinal;
        dispatchId = UUID.randomUUID();
        state = State.CREATED;
        createdAt = updatedAt = now;
    }

    void claim(String claimant, OffsetDateTime now, OffsetDateTime expiry) {
        if (state != State.CREATED) {
            throw invalid();
        }
        if (claimant == null || claimant.isBlank()) {
            throw new IllegalArgumentException("Dispatch claimant is required");
        }
        state = State.CLAIMED;
        claimantId = claimant;
        claimedAt = heartbeatAt = updatedAt = now;
        leaseExpiresAt = expiry;
    }

    void acknowledge(String worker, OffsetDateTime now) {
        if (state == State.WORKER_ACKNOWLEDGED && java.util.Objects.equals(worker, workerId)) {
            return;
        }
        if (state != State.CLAIMED
                || leaseExpiresAt == null
                || !leaseExpiresAt.isAfter(now)
                || worker == null
                || worker.isBlank()) {
            throw invalid();
        }
        workerId = worker;
        workerAcknowledgedAt = heartbeatAt = updatedAt = now;
        state = State.WORKER_ACKNOWLEDGED;
    }

    void heartbeat(String worker, OffsetDateTime now, OffsetDateTime expiry) {
        if (state != State.WORKER_ACKNOWLEDGED
                || !java.util.Objects.equals(worker, workerId)
                || crossedProviderBoundary()) {
            throw invalid();
        }
        heartbeatAt = updatedAt = now;
        leaseExpiresAt = expiry;
    }

    void bindLifecycle(Long lifecycle) {
        if (supervisedBrowserSessionId != null && !supervisedBrowserSessionId.equals(lifecycle)) {
            throw new IllegalStateException("Recovery dispatch lifecycle ownership is immutable");
        }
        supervisedBrowserSessionId = lifecycle;
        updatedAt = OffsetDateTime.now();
    }

    void providerInteractionStarted(OffsetDateTime now) {
        if (state == State.PROVIDER_INTERACTION_STARTED) {
            return;
        }
        if (state != State.WORKER_ACKNOWLEDGED
                || supervisedBrowserSessionId == null
                || leaseExpiresAt == null
                || !leaseExpiresAt.isAfter(now)) {
            throw invalid();
        }
        state = State.PROVIDER_INTERACTION_STARTED;
        providerInteractionStartedAt = updatedAt = now;
    }

    void waitingForHuman(OffsetDateTime now) {
        if (state != State.PROVIDER_INTERACTION_STARTED) {
            throw invalid();
        }
        state = State.WAITING_FOR_HUMAN;
        updatedAt = now;
    }

    void phase(String value) {
        reconstructionPhase = value;
        updatedAt = OffsetDateTime.now();
    }

    void complete(OffsetDateTime now) {
        if (state != State.WAITING_FOR_HUMAN && state != State.PROVIDER_INTERACTION_STARTED) {
            throw invalid();
        }
        state = State.COMPLETED;
        terminalAt = updatedAt = now;
    }

    void reconcileSuccessfulCompletion(OffsetDateTime now) {
        if (state == State.COMPLETED) {
            return;
        }
        if (state != State.FAILED
                || !"WORKER_PROCESS_EXITED_AFTER_PROVIDER_BOUNDARY".equals(safeClassification)
                || !"HUMAN_BOUNDARY_REACHED".equals(reconstructionPhase)) {
            throw invalid();
        }
        state = State.COMPLETED;
        safeClassification = null;
        terminalAt = updatedAt = now;
    }

    void fail(String c, OffsetDateTime now) {
        if (terminal()) {
            throw invalid();
        }
        state = State.FAILED;
        safeClassification = c;
        terminalAt = updatedAt = now;
    }

    void abandonBeforeInteraction(String c, OffsetDateTime now) {
        if (crossedProviderBoundary() || terminal()) {
            throw invalid();
        }
        state = State.ABANDONED;
        safeClassification = c;
        terminalAt = updatedAt = now;
    }

    boolean terminal() {
        return state == State.COMPLETED || state == State.FAILED || state == State.ABANDONED;
    }

    boolean crossedProviderBoundary() {
        return providerInteractionStartedAt != null
                || state == State.PROVIDER_INTERACTION_STARTED
                || state == State.WAITING_FOR_HUMAN
                || state == State.COMPLETED;
    }

    private static IllegalStateException invalid() {
        return new IllegalStateException("Invalid recovery dispatch transition");
    }

    public Long getId() {
        return id;
    }

    public Long getRecoveryOperationId() {
        return recoveryOperationId;
    }

    public UUID getDispatchId() {
        return dispatchId;
    }

    public int getAttemptOrdinal() {
        return attemptOrdinal;
    }

    public State getState() {
        return state;
    }

    public String getClaimantId() {
        return claimantId;
    }

    public String getWorkerId() {
        return workerId;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public OffsetDateTime getClaimedAt() {
        return claimedAt;
    }

    public OffsetDateTime getLeaseExpiresAt() {
        return leaseExpiresAt;
    }

    public OffsetDateTime getHeartbeatAt() {
        return heartbeatAt;
    }

    public OffsetDateTime getWorkerAcknowledgedAt() {
        return workerAcknowledgedAt;
    }

    public OffsetDateTime getProviderInteractionStartedAt() {
        return providerInteractionStartedAt;
    }

    public Long getSupervisedBrowserSessionId() {
        return supervisedBrowserSessionId;
    }

    public OffsetDateTime getTerminalAt() {
        return terminalAt;
    }

    public String getSafeClassification() {
        return safeClassification;
    }

    public String getReconstructionPhase() {
        return reconstructionPhase;
    }
}

package com.chengukargbo.careeros.humanreview;

import jakarta.persistence.*;

import java.time.OffsetDateTime;
import java.util.UUID;

@Entity
@Table(name = "supervised_browser_sessions")
public class SupervisedBrowserSession {
    public enum State {
        INITIALIZED,
        ACTIVE,
        WAITING_FOR_HUMAN,
        REVALIDATING,
        ENDED,
        FAILED,
        CANCELLED
    }

    public enum Command {
        NONE,
        FOCUS,
        HAND_BACK,
        CANCEL
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "opaque_id", nullable = false, unique = true, length = 36)
    private String opaqueId;

    @Column(name = "application_id")
    private Long applicationId;

    @Column(name = "preparation_session_id")
    private Long preparationSessionId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 24)
    private State state;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private Command command = Command.NONE;

    @Column(name = "command_version", nullable = false)
    private long commandVersion;

    @Column(name = "last_seen_at", nullable = false)
    private OffsetDateTime lastSeenAt;

    @Column(name = "finalization_state", length = 20)
    private String finalizationState;

    @Column(name = "ended_at")
    private OffsetDateTime endedAt;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    @Column(name = "human_intervention_recovery_operation_id")
    private Long humanInterventionRecoveryOperationId;

    @Column(name = "human_intervention_recovery_dispatch_attempt_id")
    private Long humanInterventionRecoveryDispatchAttemptId;

    @Column(name = "terminal_classification", length = 64)
    private String terminalClassification;

    @Column(name = "terminal_message", length = 240)
    private String terminalMessage;

    @Column(name = "terminal_observed_at")
    private OffsetDateTime terminalObservedAt;

    @Column(name = "intake_url", length = 1000)
    private String intakeUrl;

    @Column(name = "intake_result_json", columnDefinition = "text")
    private String intakeResultJson;

    @Column(name = "intake_worker_hash", length = 64)
    private String intakeWorkerHash;

    @Column(name = "intake_controller_seen_at")
    private OffsetDateTime intakeControllerSeenAt;

    @Column(name = "intake_launch_claimed", nullable = false)
    private boolean intakeLaunchClaimed;

    public boolean isIntake() {
        return intakeUrl != null;
    }

    public String getIntakeUrl() {
        return intakeUrl;
    }

    public String getIntakeResultJson() {
        return intakeResultJson;
    }

    public String getIntakeWorkerHash() {
        return intakeWorkerHash;
    }

    void intakeResult(String value) {
        intakeResultJson = value;
    }

    static SupervisedBrowserSession intake(String url, String workerHash) {
        var s = new SupervisedBrowserSession(null, null);
        s.intakeUrl = url;
        s.intakeWorkerHash = workerHash;
        return s;
    }

    void intakePresence() {
        intakeControllerSeenAt = OffsetDateTime.now();
    }

    boolean intakePresent() {
        return intakeControllerSeenAt != null
                && intakeControllerSeenAt.isAfter(OffsetDateTime.now().minusSeconds(10));
    }

    void claimIntakeLaunch() {
        if (!intakePresent() || intakeLaunchClaimed || endedAt != null) {
            throw new IllegalStateException(
                    "A ready companion and an unused launch claim are required");
        }
        intakeLaunchClaimed = true;
    }

    boolean intakeLaunchClaimed() {
        return intakeLaunchClaimed;
    }

    protected SupervisedBrowserSession() {}

    SupervisedBrowserSession(Long applicationId, Long preparationSessionId) {
        opaqueId = UUID.randomUUID().toString();
        this.applicationId = applicationId;
        this.preparationSessionId = preparationSessionId;
        state = State.INITIALIZED;
        createdAt = lastSeenAt = OffsetDateTime.now();
    }

    void state(State value) {
        if (value == State.ENDED) {
            terminal(value, "COMPLETED", "Supervised lifecycle completed");
        } else if (value == State.CANCELLED) {
            terminal(value, "EXPLICIT_CANCELLATION", "Supervised lifecycle was cancelled");
        } else if (value == State.FAILED) {
            terminal(
                    value,
                    "UNKNOWN_TERMINAL_FAILURE",
                    "Supervised lifecycle failed without a reported classification");
        } else {
            state = value;
            lastSeenAt = OffsetDateTime.now();
        }
    }

    void heartbeat() {
        if (endedAt != null) {
            throw new IllegalStateException("Supervised browser session has ended");
        }
        lastSeenAt = OffsetDateTime.now();
    }

    void terminal(State value, String classification, String message) {
        if (value != State.ENDED && value != State.FAILED && value != State.CANCELLED) {
            throw new IllegalArgumentException("Terminal state is required");
        }
        if (endedAt != null) {
            return;
        }
        state = value;
        lastSeenAt = endedAt = terminalObservedAt = OffsetDateTime.now();
        terminalClassification = classification;
        terminalMessage = message;
    }

    void command(Command value) {
        if (endedAt != null) {
            throw new IllegalStateException("Supervised browser session has ended");
        }
        command = value;
        commandVersion++;
        lastSeenAt = OffsetDateTime.now();
    }

    void acknowledge(long version) {
        if (version == commandVersion) {
            command = Command.NONE;
        }
        lastSeenAt = OffsetDateTime.now();
    }

    void finalizationState(String value) {
        if (!java.util.Set.of(
                        "READY", "BLOCKED", "DISABLED", "MISSING", "AMBIGUOUS", "INDETERMINATE")
                .contains(value)) {
            throw new IllegalArgumentException("Unsupported finalization state");
        }
        finalizationState = value;
        lastSeenAt = OffsetDateTime.now();
    }

    void bindRecoveryOperation(Long value) {
        if (humanInterventionRecoveryOperationId != null
                && !humanInterventionRecoveryOperationId.equals(value)) {
            throw new IllegalStateException("Recovery ownership is immutable");
        }
        humanInterventionRecoveryOperationId = value;
    }

    void bindRecoveryDispatch(Long operationId, Long attemptId) {
        bindRecoveryOperation(operationId);
        if (humanInterventionRecoveryDispatchAttemptId != null
                && !humanInterventionRecoveryDispatchAttemptId.equals(attemptId)) {
            throw new IllegalStateException("Recovery dispatch ownership is immutable");
        }
        humanInterventionRecoveryDispatchAttemptId = attemptId;
    }

    public Long getId() {
        return id;
    }

    public String getOpaqueId() {
        return opaqueId;
    }

    public Long getApplicationId() {
        return applicationId;
    }

    public Long getPreparationSessionId() {
        return preparationSessionId;
    }

    public State getState() {
        return state;
    }

    public Command getCommand() {
        return command;
    }

    public long getCommandVersion() {
        return commandVersion;
    }

    public String getFinalizationState() {
        return finalizationState;
    }

    public OffsetDateTime getLastSeenAt() {
        return lastSeenAt;
    }

    public OffsetDateTime getEndedAt() {
        return endedAt;
    }

    public Long getHumanInterventionRecoveryOperationId() {
        return humanInterventionRecoveryOperationId;
    }

    public Long getHumanInterventionRecoveryDispatchAttemptId() {
        return humanInterventionRecoveryDispatchAttemptId;
    }

    public String getTerminalClassification() {
        return terminalClassification;
    }

    public String getTerminalMessage() {
        return terminalMessage;
    }

    public OffsetDateTime getTerminalObservedAt() {
        return terminalObservedAt;
    }
}

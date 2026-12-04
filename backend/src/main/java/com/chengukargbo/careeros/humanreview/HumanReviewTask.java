package com.chengukargbo.careeros.humanreview;

import com.chengukargbo.careeros.handoff.HumanActionRequest.Category;

import jakarta.persistence.*;

import java.time.OffsetDateTime;

@Entity
@Table(name = "application_human_review_tasks")
public class HumanReviewTask {
    public enum CompactStatus {
        CAPTCHA,
        QUESTION,
        REVIEW,
        MANUAL
    }

    public enum State {
        PENDING,
        IN_PROGRESS,
        RESOLVED
    }

    public enum InterventionState {
        PENDING_USER,
        USER_IN_CONTROL,
        HAND_BACK_REQUESTED,
        RESUMING,
        COMPLETED,
        RECOVERY_REQUIRED,
        CANCELLED,
        FAILED
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "owner_key", nullable = false)
    private String ownerKey = "PRIMARY";

    @Column(name = "application_id", nullable = false)
    private Long applicationId;

    @Column(name = "batch_id")
    private Long batchId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Category category;

    @Enumerated(EnumType.STRING)
    @Column(name = "compact_status", nullable = false)
    private CompactStatus compactStatus;

    @Column(nullable = false, columnDefinition = "text")
    private String explanation;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private State state = State.PENDING;

    @Column(name = "external_control_id")
    private String externalControlId;

    @Column(name = "preparation_session_id")
    private Long preparationSessionId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "supervised_browser_session_id")
    private SupervisedBrowserSession supervisedBrowserSession;

    @Enumerated(EnumType.STRING)
    @Column(name = "intervention_state", length = 32)
    private InterventionState interventionState;

    @Column(name = "boundary_key", length = 96)
    private String boundaryKey;

    @Column(name = "hand_back_requested_at")
    private OffsetDateTime handBackRequestedAt;

    @Column(name = "recovery_required_at")
    private OffsetDateTime recoveryRequiredAt;

    @Column(name = "recovery_reason_code", length = 100)
    private String recoveryReasonCode;

    @Column(name = "terminal_failure_classification", length = 100)
    private String terminalFailureClassification;

    @Column(name = "human_intervention_recovery_operation_id")
    private Long humanInterventionRecoveryOperationId;

    @Column(name = "human_intervention_recovery_dispatch_attempt_id")
    private Long humanInterventionRecoveryDispatchAttemptId;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt = OffsetDateTime.now();

    @Column(name = "resolved_at")
    private OffsetDateTime resolvedAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt = OffsetDateTime.now();

    protected HumanReviewTask() {}

    public HumanReviewTask(
            Long applicationId,
            Long batchId,
            Category category,
            String explanation,
            String externalControlId,
            Long preparationSessionId) {
        this.applicationId = applicationId;
        this.batchId = batchId;
        this.category = category;
        this.compactStatus = compact(category);
        this.explanation = explanation;
        this.externalControlId = externalControlId;
        this.preparationSessionId = preparationSessionId;
    }

    static CompactStatus compact(Category category) {
        return switch (category) {
            case COMPLETE_HUMAN_CHALLENGE -> CompactStatus.CAPTCHA;
            case REVIEW_GENERATED_WRITTEN_RESPONSE, HUMAN_PROVIDER_INPUT_REQUIRED ->
                    CompactStatus.QUESTION;
            case FINAL_APPLICATION_REVIEW,
                            REVIEW_REQUIRED_FIELDS,
                            VERIFY_REQUIRED_MATERIAL,
                            VERIFY_OPTIONAL_MATERIAL ->
                    CompactStatus.REVIEW;
            case PROVIDER_MANUAL_ACTION -> CompactStatus.MANUAL;
        };
    }

    public Long getId() {
        return id;
    }

    public Long getApplicationId() {
        return applicationId;
    }

    public Long getBatchId() {
        return batchId;
    }

    public Category getCategory() {
        return category;
    }

    public CompactStatus getCompactStatus() {
        return compactStatus;
    }

    public String getExplanation() {
        return explanation;
    }

    public State getState() {
        return state;
    }

    public String getExternalControlId() {
        return externalControlId;
    }

    public Long getPreparationSessionId() {
        return preparationSessionId;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public SupervisedBrowserSession getSupervisedBrowserSession() {
        return supervisedBrowserSession;
    }

    public InterventionState getInterventionState() {
        return interventionState;
    }

    public String getBoundaryKey() {
        return boundaryKey;
    }

    public OffsetDateTime getHandBackRequestedAt() {
        return handBackRequestedAt;
    }

    public OffsetDateTime getRecoveryRequiredAt() {
        return recoveryRequiredAt;
    }

    public String getRecoveryReasonCode() {
        return recoveryReasonCode;
    }

    public String getTerminalFailureClassification() {
        return terminalFailureClassification;
    }

    void reviewInspectionControl(String controlId, String explanation) {
        if (state == State.RESOLVED
                || externalControlId == null
                || !externalControlId.startsWith(
                        "CAREEROS_READ_ONLY_INSPECTION:INITIAL_OBSERVATION_")) {
            throw new IllegalStateException(
                    "Only an active initial inspection task can be refreshed");
        }
        category = Category.REVIEW_REQUIRED_FIELDS;
        compactStatus = compact(category);
        externalControlId = "CAREEROS_READ_ONLY_INSPECTION:" + controlId;
        boundaryKey = "READ_ONLY_INSPECTION:" + controlId;
        this.explanation = explanation;
        updatedAt = OffsetDateTime.now();
    }

    void establishIntervention(SupervisedBrowserSession session, String boundary) {
        if (supervisedBrowserSession != null
                && !supervisedBrowserSession.getId().equals(session.getId())) {
            throw new IllegalStateException("Human intervention ownership is immutable");
        }
        supervisedBrowserSession = session;
        boundaryKey = boundary;
        if (interventionState == null) {
            interventionState = InterventionState.PENDING_USER;
        }
        updatedAt = OffsetDateTime.now();
    }

    void interventionState(InterventionState value, String reason) {
        interventionState = value;
        updatedAt = OffsetDateTime.now();
        if (value == InterventionState.HAND_BACK_REQUESTED) {
            handBackRequestedAt = updatedAt;
        }
        if (value == InterventionState.RECOVERY_REQUIRED) {
            recoveryRequiredAt = updatedAt;
            recoveryReasonCode = reason;
        }
    }

    void terminalFailureClassification(String value) {
        terminalFailureClassification = value;
    }

    void bindRecoveryOperation(Long value) {
        if (humanInterventionRecoveryOperationId != null
                && !humanInterventionRecoveryOperationId.equals(value)) {
            throw new IllegalStateException("Recovery ownership is immutable");
        }
        humanInterventionRecoveryOperationId = value;
    }

    void bindRecoveryDispatch(Long value) {
        if (humanInterventionRecoveryDispatchAttemptId != null
                && !humanInterventionRecoveryDispatchAttemptId.equals(value)) {
            throw new IllegalStateException("Recovery dispatch ownership is immutable");
        }
        humanInterventionRecoveryDispatchAttemptId = value;
    }

    public void start() {
        state = State.IN_PROGRESS;
        updatedAt = OffsetDateTime.now();
    }

    public void queue() {
        state = State.PENDING;
        updatedAt = OffsetDateTime.now();
    }

    public void resolve() {
        state = State.RESOLVED;
        resolvedAt = updatedAt = OffsetDateTime.now();
    }

    public Long getHumanInterventionRecoveryOperationId() {
        return humanInterventionRecoveryOperationId;
    }

    public Long getHumanInterventionRecoveryDispatchAttemptId() {
        return humanInterventionRecoveryDispatchAttemptId;
    }
}

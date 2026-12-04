package com.chengukargbo.careeros.preparation;

import jakarta.persistence.*;

import org.hibernate.annotations.Immutable;

import java.time.OffsetDateTime;

@Entity
@Immutable
@Table(name = "text_restoration_progress_events")
public class TextRestorationProgressEvent {
    public enum Phase {
        LOCATING,
        INTERACTING,
        READBACK,
        COMPLETE
    }

    public enum State {
        NOT_ATTEMPTED,
        INTERACTION_STARTED,
        RESTORED,
        VERIFIED,
        FAILED
    }

    public enum FailureCategory {
        FIELD_NOT_FOUND,
        FIELD_IDENTITY_AMBIGUOUS,
        FIELD_TYPE_CHANGED,
        OPTION_NOT_FOUND,
        OPTION_IDENTITY_AMBIGUOUS,
        CONTROL_DISABLED,
        CONTROL_NOT_INTERACTABLE,
        VALUE_REJECTED,
        READBACK_MISMATCH,
        PROVIDER_VALIDATION_ERROR,
        SEARCHABLE_SELECT_RESTORATION_FAILED,
        STALE_PROVIDER_STRUCTURE,
        TIMEOUT,
        UNKNOWN_RESTORATION_FAILURE
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "authorization_id")
    private TextRestorationAuthorization authorization;

    @Column(name = "application_id", nullable = false)
    private Long applicationId;

    @Column(name = "session_id", nullable = false)
    private Long sessionId;

    @Column(name = "snapshot_id", nullable = false)
    private Long snapshotId;

    @Column(name = "capture_id")
    private Long captureId;

    @Column(nullable = false, length = 40)
    private String provider;

    @Column(name = "form_target_id", nullable = false)
    private Long formTargetId;

    @Column(name = "external_id", length = 200)
    private String externalId;

    @Column(name = "control_type", length = 40)
    private String controlType;

    @Column(name = "external_option_id", length = 300)
    private String externalOptionId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 40)
    private Phase phase;

    @Enumerated(EnumType.STRING)
    @Column(name = "progress_state", nullable = false, length = 40)
    private State state;

    @Column(nullable = false, length = 80)
    private String operation;

    @Enumerated(EnumType.STRING)
    @Column(name = "failure_category", length = 60)
    private FailureCategory failureCategory;

    @Column(name = "safe_message", length = 500)
    private String safeMessage;

    @Column(name = "interaction_began", nullable = false)
    private boolean interactionBegan;

    @Column(name = "control_changed", nullable = false)
    private boolean controlChanged;

    @Column(name = "occurred_at", nullable = false)
    private OffsetDateTime occurredAt;

    protected TextRestorationProgressEvent() {}

    TextRestorationProgressEvent(
            TextRestorationAuthorization authorization,
            String externalId,
            String controlType,
            String externalOptionId,
            Phase phase,
            State state,
            String operation,
            FailureCategory failureCategory,
            String safeMessage,
            boolean interactionBegan,
            boolean controlChanged) {
        this.authorization = authorization;
        applicationId = authorization.getApplicationId();
        sessionId = authorization.getSessionId();
        snapshotId = authorization.getSnapshotId();
        captureId = authorization.getCapturedAnswerSetId();
        provider = authorization.getProvider();
        formTargetId = authorization.getFormTargetId();
        this.externalId = externalId;
        this.controlType = controlType;
        this.externalOptionId = externalOptionId;
        this.phase = phase;
        this.state = state;
        this.operation = operation;
        this.failureCategory = failureCategory;
        this.safeMessage = safeMessage;
        this.interactionBegan = interactionBegan;
        this.controlChanged = controlChanged;
        occurredAt = OffsetDateTime.now();
    }

    public State getState() {
        return state;
    }

    public String getExternalId() {
        return externalId;
    }

    public FailureCategory getFailureCategory() {
        return failureCategory;
    }

    public String getSafeMessage() {
        return safeMessage;
    }
}

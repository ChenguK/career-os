package com.chengukargbo.careeros.preparation;

import jakarta.persistence.*;

import java.time.OffsetDateTime;

@Entity
@Table(name = "preparation_execution_attempt_events")
class PreparationExecutionAttemptEvent {
    enum Type {
        EXECUTION_STARTED,
        LOCAL_STAGE_ENTERED,
        LOCAL_STAGE_FAILED,
        BROWSER_STARTED,
        PROVIDER_CONTACT_STARTED,
        PROVIDER_MUTATION_STARTED,
        FIELD_INTERACTION_STARTED,
        FIELD_PREPARATION_COMPLETED,
        MATERIAL_INTERACTION_STARTED,
        MATERIAL_INTERACTION_COMPLETED,
        PROVIDER_VERIFICATION_COMPLETED,
        /** Historical pre-V68 marker: intent to enter provider code, not proof of contact. */
        PROVIDER_INTERACTION_STARTED,
        COMPLETED,
        FAILED_LOCAL,
        FAILED_AFTER_CONTACT,
        FAILED_AFTER_MUTATION,
        FAILED_BEFORE_PROVIDER,
        FAILED_AFTER_PROVIDER
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "attempt_id", nullable = false, updatable = false)
    private PreparationExecutionAttempt attempt;

    @Enumerated(EnumType.STRING)
    @Column(name = "event_type", nullable = false, updatable = false, length = 40)
    private Type eventType;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private OffsetDateTime occurredAt;

    @Column(name = "safe_failure_classification", updatable = false, length = 80)
    private String safeFailureClassification;

    @Enumerated(EnumType.STRING)
    @Column(name = "execution_stage", updatable = false, length = 50)
    private PreparationExecutionAttemptDtos.LocalStage executionStage;

    @Column(name = "sanitized_error_code", updatable = false, length = 80)
    private String sanitizedErrorCode;

    protected PreparationExecutionAttemptEvent() {}

    PreparationExecutionAttemptEvent(
            PreparationExecutionAttempt attempt,
            Type eventType,
            OffsetDateTime occurredAt,
            String safeFailureClassification) {
        this.attempt = attempt;
        this.eventType = eventType;
        this.occurredAt = occurredAt;
        this.safeFailureClassification = safeFailureClassification;
    }

    PreparationExecutionAttemptEvent(
            PreparationExecutionAttempt attempt,
            Type eventType,
            OffsetDateTime occurredAt,
            PreparationExecutionAttemptDtos.LocalStage executionStage,
            String sanitizedErrorCode) {
        this.attempt = attempt;
        this.eventType = eventType;
        this.occurredAt = occurredAt;
        this.executionStage = executionStage;
        this.sanitizedErrorCode = sanitizedErrorCode;
    }

    Long getId() {
        return id;
    }

    PreparationExecutionAttempt getAttempt() {
        return attempt;
    }

    Type getEventType() {
        return eventType;
    }

    OffsetDateTime getOccurredAt() {
        return occurredAt;
    }

    String getSafeFailureClassification() {
        return safeFailureClassification;
    }

    PreparationExecutionAttemptDtos.LocalStage getExecutionStage() {
        return executionStage;
    }

    String getSanitizedErrorCode() {
        return sanitizedErrorCode;
    }
}

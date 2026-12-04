package com.chengukargbo.careeros.humanreview;

import jakarta.persistence.*;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.OffsetDateTime;

@Entity
@Table(name = "human_intervention_events")
public class HumanInterventionEvent {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "human_review_task_id", nullable = false, updatable = false)
    private Long taskId;

    @Column(name = "supervised_browser_session_id", updatable = false)
    private Long supervisedBrowserSessionId;

    @Column(name = "event_type", nullable = false, updatable = false, length = 50)
    private String eventType;

    @Enumerated(EnumType.STRING)
    @Column(name = "previous_intervention_state", updatable = false, length = 32)
    private HumanReviewTask.InterventionState previousState;

    @Enumerated(EnumType.STRING)
    @Column(name = "resulting_intervention_state", nullable = false, updatable = false, length = 32)
    private HumanReviewTask.InterventionState resultingState;

    @Column(name = "reason_code", updatable = false, length = 100)
    private String reasonCode;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "safe_metadata_json", updatable = false, columnDefinition = "jsonb")
    private String safeMetadataJson;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt = OffsetDateTime.now();

    protected HumanInterventionEvent() {}

    HumanInterventionEvent(
            Long taskId,
            Long lifecycleId,
            String type,
            HumanReviewTask.InterventionState previous,
            HumanReviewTask.InterventionState resulting,
            String reason,
            String metadata) {
        this.taskId = taskId;
        supervisedBrowserSessionId = lifecycleId;
        eventType = type;
        previousState = previous;
        resultingState = resulting;
        reasonCode = reason;
        safeMetadataJson = metadata;
    }

    public Long getId() {
        return id;
    }

    public Long getTaskId() {
        return taskId;
    }

    public Long getSupervisedBrowserSessionId() {
        return supervisedBrowserSessionId;
    }

    public String getEventType() {
        return eventType;
    }

    public HumanReviewTask.InterventionState getPreviousState() {
        return previousState;
    }

    public HumanReviewTask.InterventionState getResultingState() {
        return resultingState;
    }

    public String getReasonCode() {
        return reasonCode;
    }

    public String getSafeMetadataJson() {
        return safeMetadataJson;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }
}

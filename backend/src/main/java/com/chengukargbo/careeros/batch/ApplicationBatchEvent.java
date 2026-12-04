package com.chengukargbo.careeros.batch;

import jakarta.persistence.*;

import java.time.OffsetDateTime;

@Entity
@Table(name = "application_batch_events")
public class ApplicationBatchEvent {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "batch_id", nullable = false)
    private Long batchId;

    @Column(name = "batch_item_id")
    private Long batchItemId;

    @Column(name = "event_type", nullable = false)
    private String eventType;

    @Column(name = "safe_message", columnDefinition = "text")
    private String safeMessage;

    @Column(name = "occurred_at", nullable = false)
    private OffsetDateTime occurredAt = OffsetDateTime.now();

    protected ApplicationBatchEvent() {}

    public ApplicationBatchEvent(Long batchId, Long itemId, String type, String message) {
        this.batchId = batchId;
        batchItemId = itemId;
        eventType = type;
        safeMessage = message;
    }

    public Long getId() {
        return id;
    }

    public Long getBatchId() {
        return batchId;
    }

    public Long getBatchItemId() {
        return batchItemId;
    }

    public String getEventType() {
        return eventType;
    }

    public String getSafeMessage() {
        return safeMessage;
    }

    public OffsetDateTime getOccurredAt() {
        return occurredAt;
    }
}

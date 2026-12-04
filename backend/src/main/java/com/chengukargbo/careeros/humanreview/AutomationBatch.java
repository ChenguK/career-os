package com.chengukargbo.careeros.humanreview;

import jakarta.persistence.*;

import java.time.OffsetDateTime;

@Entity
@Table(name = "automation_batches")
public class AutomationBatch {
    public enum Status {
        CREATED,
        RUNNING,
        PAUSED,
        COMPLETED,
        CANCELLED,
        FAILED
    }

    public enum HumanAvailabilityMode {
        ASK_EACH_TIME,
        DEFER_HUMAN_TASKS
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "owner_key", nullable = false)
    private String ownerKey = "PRIMARY";

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status = Status.CREATED;

    @Enumerated(EnumType.STRING)
    @Column(name = "human_availability_mode", nullable = false)
    private HumanAvailabilityMode humanAvailabilityMode = HumanAvailabilityMode.ASK_EACH_TIME;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt = OffsetDateTime.now();

    @Column(name = "completed_at")
    private OffsetDateTime completedAt;

    @Column(name = "started_at")
    private OffsetDateTime startedAt;

    @Column(name = "cancelled_at")
    private OffsetDateTime cancelledAt;

    @Column(name = "pause_requested", nullable = false)
    private boolean pauseRequested;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt = OffsetDateTime.now();

    public AutomationBatch() {}

    public Long getId() {
        return id;
    }

    public String getOwnerKey() {
        return ownerKey;
    }

    public Status getStatus() {
        return status;
    }

    public HumanAvailabilityMode getHumanAvailabilityMode() {
        return humanAvailabilityMode;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public OffsetDateTime getCompletedAt() {
        return completedAt;
    }

    public OffsetDateTime getStartedAt() {
        return startedAt;
    }

    public OffsetDateTime getCancelledAt() {
        return cancelledAt;
    }

    public boolean isPauseRequested() {
        return pauseRequested;
    }

    public void deferHumanTasks() {
        humanAvailabilityMode = HumanAvailabilityMode.DEFER_HUMAN_TASKS;
        updatedAt = OffsetDateTime.now();
    }

    public void start() {
        if (status != Status.CREATED && status != Status.PAUSED) {
            throw new IllegalStateException("Batch cannot start from " + status);
        }
        status = Status.RUNNING;
        humanAvailabilityMode = HumanAvailabilityMode.ASK_EACH_TIME;
        pauseRequested = false;
        if (startedAt == null) {
            startedAt = OffsetDateTime.now();
        }
        updatedAt = OffsetDateTime.now();
    }

    public void requestPause() {
        if (status == Status.RUNNING) {
            pauseRequested = true;
            updatedAt = OffsetDateTime.now();
        }
    }

    public void pause() {
        if (status == Status.RUNNING) {
            status = Status.PAUSED;
            updatedAt = OffsetDateTime.now();
        }
    }

    public void reopenLocalPreparation() {
        if (status != Status.COMPLETED && status != Status.PAUSED) {
            throw new IllegalStateException("Only completed local preparation can reopen");
        }
        status = Status.PAUSED;
        completedAt = null;
        updatedAt = OffsetDateTime.now();
    }

    public void complete() {
        status = Status.COMPLETED;
        completedAt = updatedAt = OffsetDateTime.now();
    }

    public void cancel() {
        status = Status.CANCELLED;
        cancelledAt = updatedAt = OffsetDateTime.now();
        pauseRequested = false;
    }

    public void fail() {
        status = Status.FAILED;
        updatedAt = OffsetDateTime.now();
    }
}

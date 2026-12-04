package com.chengukargbo.careeros.preparation;

import jakarta.persistence.*;

import org.hibernate.annotations.Immutable;

import java.time.OffsetDateTime;

@Entity
@Immutable
@Table(name = "local_preparation_plans")
public class LocalPreparationPlan {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "application_id", nullable = false, updatable = false)
    private Long applicationId;

    @Column(name = "snapshot_id", nullable = false, updatable = false)
    private Long snapshotId;

    @Column(name = "plan_fingerprint", nullable = false, updatable = false, length = 64)
    private String fingerprint;

    @Column(name = "plan_json", nullable = false, updatable = false, columnDefinition = "text")
    private String json;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    protected LocalPreparationPlan() {}

    LocalPreparationPlan(Long application, Long snapshot, String fingerprint, String json) {
        this.applicationId = application;
        this.snapshotId = snapshot;
        this.fingerprint = fingerprint;
        this.json = json;
        createdAt = OffsetDateTime.now();
    }

    public Long getId() {
        return id;
    }

    public Long getSnapshotId() {
        return snapshotId;
    }

    public String getJson() {
        return json;
    }

    public String getFingerprint() {
        return fingerprint;
    }
}

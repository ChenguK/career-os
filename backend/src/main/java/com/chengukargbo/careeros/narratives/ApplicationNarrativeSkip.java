package com.chengukargbo.careeros.narratives;

import com.chengukargbo.careeros.applications.Application;

import jakarta.persistence.*;

import java.time.OffsetDateTime;

@Entity
@Table(name = "application_narrative_skips")
public class ApplicationNarrativeSkip {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "application_id", nullable = false)
    private Application application;

    @Column(name = "external_control_id", nullable = false, length = 500)
    private String externalControlId;

    @Column(length = 500)
    private String reason;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    protected ApplicationNarrativeSkip() {}

    ApplicationNarrativeSkip(Application application, String externalControlId, String reason) {
        this.application = application;
        this.externalControlId = externalControlId;
        this.reason = reason;
        this.createdAt = OffsetDateTime.now();
    }

    public Long getId() {
        return id;
    }

    public String getExternalControlId() {
        return externalControlId;
    }

    public String getReason() {
        return reason;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }
}

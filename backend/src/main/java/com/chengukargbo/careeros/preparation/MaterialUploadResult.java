package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.humanreview.SupervisedBrowserSession;

import jakarta.persistence.*;

import java.time.OffsetDateTime;

@Entity
@Table(name = "material_upload_results")
class MaterialUploadResult {
    enum Status {
        INTERACTION_COMPLETED_PENDING_PROVIDER_VERIFICATION,
        FAILED_MISSING,
        FAILED_AMBIGUOUS,
        FAILED_EXISTING_FILE,
        FAILED_PROVIDER,
        FAILED_AUTHORIZATION
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "authorization_id")
    private MaterialUploadAuthorization authorization;

    @Column(name = "application_id", nullable = false)
    private Long applicationId;

    @Column(name = "session_id", nullable = false)
    private Long sessionId;

    @Column(name = "snapshot_id", nullable = false)
    private Long snapshotId;

    @Column(name = "career_material_id", nullable = false)
    private Long materialId;

    @Column(nullable = false, length = 30)
    private String provider;

    @Column(name = "external_id", nullable = false, length = 200)
    private String externalId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 60)
    private Status status;

    @Column(name = "interaction_count", nullable = false)
    private int interactionCount;

    @Column(name = "safe_message", length = 500)
    private String safeMessage;

    @Column(name = "occurred_at", nullable = false)
    private OffsetDateTime occurredAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "supervised_browser_session_id")
    private SupervisedBrowserSession browserSession;

    protected MaterialUploadResult() {}

    MaterialUploadResult(
            MaterialUploadAuthorization authorization,
            Status status,
            int interactionCount,
            String safeMessage,
            OffsetDateTime occurredAt) {
        this(authorization, status, interactionCount, safeMessage, occurredAt, null);
    }

    MaterialUploadResult(
            MaterialUploadAuthorization authorization,
            Status status,
            int interactionCount,
            String safeMessage,
            OffsetDateTime occurredAt,
            SupervisedBrowserSession browserSession) {
        this.authorization = authorization;
        applicationId = authorization.getApplicationId();
        sessionId = authorization.getSessionId();
        snapshotId = authorization.getSnapshotId();
        materialId = authorization.getMaterialId();
        provider = authorization.getProvider();
        externalId = authorization.getExternalId();
        this.status = status;
        this.interactionCount = interactionCount;
        this.safeMessage = safeMessage;
        this.occurredAt = occurredAt;
        this.browserSession = browserSession;
    }

    Long getId() {
        return id;
    }

    Status getStatus() {
        return status;
    }

    int getInteractionCount() {
        return interactionCount;
    }

    String getSafeMessage() {
        return safeMessage;
    }

    OffsetDateTime getOccurredAt() {
        return occurredAt;
    }

    Long getBrowserSessionId() {
        return browserSession == null ? null : browserSession.getId();
    }

    MaterialUploadAuthorization getAuthorization() {
        return authorization;
    }

    Long getApplicationId() {
        return applicationId;
    }

    Long getSessionId() {
        return sessionId;
    }

    Long getSnapshotId() {
        return snapshotId;
    }

    Long getMaterialId() {
        return materialId;
    }

    String getProvider() {
        return provider;
    }

    String getExternalId() {
        return externalId;
    }
}

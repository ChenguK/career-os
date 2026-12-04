package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.humanreview.SupervisedBrowserSession;

import jakarta.persistence.*;

import java.time.OffsetDateTime;

@Entity
@Table(name = "material_verification_recovery_assessments")
class MaterialVerificationRecoveryAssessment {
    enum Durability {
        EPHEMERAL_BROWSER,
        DURABLE_PROVIDER,
        UNKNOWN
    }

    enum Disposition {
        FRESH_AUTHORITY_REQUIRED,
        VERIFICATION_CONTINUABLE,
        UNDETERMINED
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "application_id", nullable = false)
    private Long applicationId;

    @Column(name = "preparation_session_id", nullable = false)
    private Long sessionId;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "upload_result_id")
    private MaterialUploadResult uploadResult;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "provider_verification_id")
    private MaterialUploadProviderVerification verification;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "supervised_browser_session_id")
    private SupervisedBrowserSession browserSession;

    @Enumerated(EnumType.STRING)
    @Column(name = "evidence_durability", nullable = false, length = 24)
    private Durability durability;

    @Enumerated(EnumType.STRING)
    @Column(name = "recovery_disposition", nullable = false, length = 32)
    private Disposition disposition;

    @Column(name = "reason_code", nullable = false, length = 80)
    private String reasonCode;

    @Column(name = "durable_provider_reference", length = 200)
    private String durableProviderReference;

    @Column(name = "assessed_at", nullable = false, updatable = false)
    private OffsetDateTime assessedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    protected MaterialVerificationRecoveryAssessment() {}

    MaterialVerificationRecoveryAssessment(
            MaterialUploadResult result,
            MaterialUploadProviderVerification verification,
            SupervisedBrowserSession browser,
            Durability durability,
            Disposition disposition,
            String reason,
            String reference) {
        applicationId = result.getApplicationId();
        sessionId = result.getSessionId();
        uploadResult = result;
        this.verification = verification;
        browserSession = browser;
        this.durability = durability;
        this.disposition = disposition;
        reasonCode = reason;
        durableProviderReference = reference;
        assessedAt = createdAt = OffsetDateTime.now();
    }

    Long getId() {
        return id;
    }

    Long getApplicationId() {
        return applicationId;
    }

    Long getSessionId() {
        return sessionId;
    }

    Long getResultId() {
        return uploadResult.getId();
    }

    Long getVerificationId() {
        return verification.getId();
    }

    Long getBrowserSessionId() {
        return browserSession.getId();
    }

    Durability getDurability() {
        return durability;
    }

    Disposition getDisposition() {
        return disposition;
    }

    String getReasonCode() {
        return reasonCode;
    }

    String getDurableProviderReference() {
        return durableProviderReference;
    }

    OffsetDateTime getAssessedAt() {
        return assessedAt;
    }
}

package com.chengukargbo.careeros.preparation;

import jakarta.persistence.*;

import java.time.OffsetDateTime;

@Entity
@Table(name = "material_upload_retention_verifications")
class MaterialUploadRetentionVerification {
    enum Outcome {
        ATTACHED_VERIFIED,
        NOT_RETAINED,
        INDETERMINATE,
        MISSING,
        AMBIGUOUS
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "upload_result_id")
    private MaterialUploadResult uploadResult;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "upload_authorization_id")
    private MaterialUploadAuthorization authorization;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "provider_verification_id")
    private MaterialUploadProviderVerification providerVerification;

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
    @Column(nullable = false, length = 40)
    private Outcome outcome;

    @Column(name = "verification_key", nullable = false, length = 64, updatable = false)
    private String verificationKey;

    @Column(name = "observed_at", nullable = false, updatable = false)
    private OffsetDateTime observedAt;

    @Column(name = "candidate_count", nullable = false)
    private int candidateCount;

    @Column(name = "control_connected", nullable = false)
    private boolean controlConnected;

    @Column(name = "control_enabled", nullable = false)
    private boolean controlEnabled;

    @Column(name = "raw_control_non_empty", nullable = false)
    private boolean rawControlNonEmpty;

    @Column(name = "attachment_indicator_present", nullable = false)
    private boolean attachmentIndicatorPresent;

    @Column(name = "remove_indicator_present", nullable = false)
    private boolean removeIndicatorPresent;

    @Column(name = "replace_indicator_present", nullable = false)
    private boolean replaceIndicatorPresent;

    @Column(name = "status_indicator_present", nullable = false)
    private boolean statusIndicatorPresent;

    @Column(name = "typed_file_state_present", nullable = false)
    private boolean typedFileStatePresent;

    @Column(name = "requirement_satisfied", nullable = false)
    private boolean requirementSatisfied;

    @Column(name = "observation_duration_ms", nullable = false)
    private int observationDurationMs;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    protected MaterialUploadRetentionVerification() {}

    MaterialUploadRetentionVerification(
            MaterialUploadResult result,
            MaterialUploadAuthorization authorization,
            MaterialUploadProviderVerification verification,
            Outcome outcome,
            String key,
            OffsetDateTime observedAt,
            MaterialUploadRetentionVerificationDtos.Evidence e) {
        uploadResult = result;
        this.authorization = authorization;
        providerVerification = verification;
        applicationId = result.getApplicationId();
        sessionId = result.getSessionId();
        snapshotId = result.getSnapshotId();
        materialId = result.getMaterialId();
        provider = result.getProvider();
        externalId = result.getExternalId();
        this.outcome = outcome;
        verificationKey = key;
        this.observedAt = observedAt;
        candidateCount = e.candidateCount();
        controlConnected = e.controlConnected();
        controlEnabled = e.controlEnabled();
        rawControlNonEmpty = e.rawControlNonEmpty();
        attachmentIndicatorPresent = e.attachmentIndicatorPresent();
        removeIndicatorPresent = e.removeIndicatorPresent();
        replaceIndicatorPresent = e.replaceIndicatorPresent();
        statusIndicatorPresent = e.statusIndicatorPresent();
        typedFileStatePresent = e.typedFileStatePresent();
        requirementSatisfied = e.requirementSatisfied();
        observationDurationMs = e.observationDurationMs();
        createdAt = OffsetDateTime.now();
    }

    Long getId() {
        return id;
    }

    Long getResultId() {
        return uploadResult.getId();
    }

    Long getAuthorizationId() {
        return authorization.getId();
    }

    Long getProviderVerificationId() {
        return providerVerification.getId();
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

    Outcome getOutcome() {
        return outcome;
    }

    String getVerificationKey() {
        return verificationKey;
    }

    OffsetDateTime getObservedAt() {
        return observedAt;
    }

    int getCandidateCount() {
        return candidateCount;
    }

    boolean isControlConnected() {
        return controlConnected;
    }

    boolean isControlEnabled() {
        return controlEnabled;
    }

    boolean isRawControlNonEmpty() {
        return rawControlNonEmpty;
    }

    boolean isAttachmentIndicatorPresent() {
        return attachmentIndicatorPresent;
    }

    boolean isRemoveIndicatorPresent() {
        return removeIndicatorPresent;
    }

    boolean isReplaceIndicatorPresent() {
        return replaceIndicatorPresent;
    }

    boolean isStatusIndicatorPresent() {
        return statusIndicatorPresent;
    }

    boolean isTypedFileStatePresent() {
        return typedFileStatePresent;
    }

    boolean isRequirementSatisfied() {
        return requirementSatisfied;
    }

    int getObservationDurationMs() {
        return observationDurationMs;
    }

    OffsetDateTime getCreatedAt() {
        return createdAt;
    }
}

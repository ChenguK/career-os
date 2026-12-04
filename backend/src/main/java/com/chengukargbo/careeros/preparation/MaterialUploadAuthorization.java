package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.applications.Application;
import com.chengukargbo.careeros.materials.CareerMaterial;

import jakarta.persistence.*;

import java.time.OffsetDateTime;

@Entity
@Table(name = "material_upload_authorizations")
public class MaterialUploadAuthorization {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "application_id")
    private Application application;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "session_id")
    private ApplicationPreparationSession session;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "snapshot_id")
    private FormObservationSnapshot snapshot;

    @Column(name = "snapshot_fingerprint", nullable = false, length = 64)
    private String snapshotFingerprint;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "preparation_approval_id")
    private PreparationApproval preparationApproval;

    @Column(name = "approval_version", nullable = false)
    private int approvalVersion;

    @Column(name = "approved_plan_hash", nullable = false, length = 64)
    private String approvedPlanHash;

    @Column(name = "approval_item_id", nullable = false)
    private Long approvalItemId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "execution_authorization_id")
    private PreparationExecutionAuthorization executionAuthorization;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "approved_field_plan_id")
    private ApprovedFieldPlan approvedFieldPlan;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "form_target_id")
    private ApplicationFormTarget formTarget;

    @Column(name = "form_normalized_url", nullable = false, length = 1000)
    private String formNormalizedUrl;

    @Column(name = "form_external_key", nullable = false, length = 500)
    private String formExternalKey;

    @Column(nullable = false, length = 30)
    private String provider;

    @Column(name = "external_id", nullable = false, length = 200)
    private String externalId;

    @Column(name = "expected_control_type", nullable = false, length = 20)
    private String expectedControlType;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "career_material_id")
    private CareerMaterial material;

    @Column(name = "material_type", nullable = false, length = 30)
    private String materialType;

    @Column(name = "material_storage_key", nullable = false, length = 255)
    private String materialStorageKey;

    @Column(name = "material_file_size", nullable = false)
    private long materialFileSize;

    @Column(name = "material_updated_at", nullable = false)
    private OffsetDateTime materialUpdatedAt;

    @Column(name = "material_sha256", nullable = false, length = 64)
    private String materialSha256;

    @Column(name = "material_original_filename", nullable = false, length = 255)
    private String materialOriginalFilename;

    @Column(name = "maximum_upload_interactions", nullable = false)
    private int maximumUploadInteractions;

    @Column(name = "authorization_source", nullable = false, length = 20)
    private String authorizationSource;

    @Column(nullable = false, length = 40)
    private String operation;

    @Column(name = "issued_at", nullable = false)
    private OffsetDateTime issuedAt;

    @Column(name = "expires_at", nullable = false)
    private OffsetDateTime expiresAt;

    @Column(name = "revoked_at")
    private OffsetDateTime revokedAt;

    @Column(name = "consumed_at")
    private OffsetDateTime consumedAt;

    @Column(name = "upload_authorized", nullable = false)
    private boolean uploadAuthorized;

    @Column(name = "refill_authorized", nullable = false)
    private boolean refillAuthorized;

    @Column(name = "contextual_answer_authorized", nullable = false)
    private boolean contextualAnswerAuthorized;

    @Column(name = "submission_authorized", nullable = false)
    private boolean submissionAuthorized;

    @Column(name = "human_intervention_recovery_operation_id")
    private Long humanInterventionRecoveryOperationId;

    @Column(name = "human_intervention_recovery_dispatch_attempt_id")
    private Long humanInterventionRecoveryDispatchAttemptId;

    @Column(name = "provider_upload_operation_id")
    private java.util.UUID providerUploadOperationId;

    void bindProviderUploadOperation(java.util.UUID id) {
        providerUploadOperationId = id;
    }

    public java.util.UUID getProviderUploadOperationId() {
        return providerUploadOperationId;
    }

    protected MaterialUploadAuthorization() {}

    // Only the invariant-validating service may construct this immutable capability.
    MaterialUploadAuthorization(
            Application application,
            ApplicationPreparationSession session,
            FormObservationSnapshot snapshot,
            PreparationApproval approval,
            Long approvalItemId,
            PreparationExecutionAuthorization executionAuthorization,
            ApprovedFieldPlan approvedFieldPlan,
            ApplicationFormTarget target,
            String provider,
            String operation,
            String externalId,
            String expectedControlType,
            int maximumInteractions,
            CareerMaterial material,
            OffsetDateTime issuedAt,
            OffsetDateTime expiresAt) {
        if (material.getContentSha256() == null) {
            throw new IllegalArgumentException("Verified material digest is required");
        }
        this.application = application;
        this.session = session;
        this.snapshot = snapshot;
        snapshotFingerprint = snapshot.getSnapshotFingerprint();
        preparationApproval = approval;
        approvalVersion = approval.getVersionNumber();
        approvedPlanHash = approval.getPlanHash();
        this.approvalItemId = approvalItemId;
        this.executionAuthorization = executionAuthorization;
        this.approvedFieldPlan = approvedFieldPlan;
        formTarget = target;
        formNormalizedUrl = target.getNormalizedFormUrl();
        formExternalKey = target.getExternalFormKey();
        this.provider = provider;
        this.externalId = externalId;
        this.expectedControlType = expectedControlType;
        this.material = material;
        materialType = material.getMaterialType().name();
        materialStorageKey = material.getStorageKey();
        materialFileSize = material.getFileSize();
        materialUpdatedAt = material.getUpdatedAt();
        materialSha256 = material.getContentSha256();
        materialOriginalFilename = material.getOriginalFilename();
        maximumUploadInteractions = maximumInteractions;
        authorizationSource = "USER";
        this.operation = operation;
        this.issuedAt = issuedAt;
        this.expiresAt = expiresAt;
        uploadAuthorized = true;
        refillAuthorized = false;
        contextualAnswerAuthorized = false;
        submissionAuthorized = false;
    }

    void revoke() {
        if (revokedAt == null) {
            revokedAt = OffsetDateTime.now();
        }
    }

    void consume() {
        if (consumedAt != null) {
            throw new IllegalStateException("Resume upload authorization is already consumed");
        }
        consumedAt = OffsetDateTime.now();
    }

    void bindRecoveryOperation(Long value) {
        if (humanInterventionRecoveryOperationId != null
                && !humanInterventionRecoveryOperationId.equals(value)) {
            throw new IllegalStateException("Recovery ownership is immutable");
        }
        humanInterventionRecoveryOperationId = value;
    }

    void bindRecoveryDispatch(Long value) {
        if (humanInterventionRecoveryDispatchAttemptId != null
                && !humanInterventionRecoveryDispatchAttemptId.equals(value)) {
            throw new IllegalStateException("Recovery dispatch ownership is immutable");
        }
        humanInterventionRecoveryDispatchAttemptId = value;
    }

    public Long getId() {
        return id;
    }

    public boolean isUploadAuthorized() {
        return uploadAuthorized;
    }

    public boolean isRefillAuthorized() {
        return refillAuthorized;
    }

    public boolean isContextualAnswerAuthorized() {
        return contextualAnswerAuthorized;
    }

    public boolean isSubmissionAuthorized() {
        return submissionAuthorized;
    }

    public String getExternalId() {
        return externalId;
    }

    public String getMaterialSha256() {
        return materialSha256;
    }

    public int getMaximumUploadInteractions() {
        return maximumUploadInteractions;
    }

    public Long getApplicationId() {
        return application.getId();
    }

    public Long getSessionId() {
        return session.getId();
    }

    public Long getSnapshotId() {
        return snapshot.getId();
    }

    public String getSnapshotFingerprint() {
        return snapshotFingerprint;
    }

    public Long getPreparationApprovalId() {
        return preparationApproval.getId();
    }

    public int getApprovalVersion() {
        return approvalVersion;
    }

    PreparationApproval getPreparationApproval() {
        return preparationApproval;
    }

    public String getApprovedPlanHash() {
        return approvedPlanHash;
    }

    public Long getApprovalItemId() {
        return approvalItemId;
    }

    public Long getExecutionAuthorizationId() {
        return executionAuthorization.getId();
    }

    public Long getApprovedFieldPlanId() {
        return approvedFieldPlan.getId();
    }

    public Long getFormTargetId() {
        return formTarget.getId();
    }

    public String getFormNormalizedUrl() {
        return formNormalizedUrl;
    }

    public String getFormExternalKey() {
        return formExternalKey;
    }

    public String getProvider() {
        return provider;
    }

    public String getExpectedControlType() {
        return expectedControlType;
    }

    public Long getMaterialId() {
        return material.getId();
    }

    String getMaterialStorageKey() {
        return materialStorageKey;
    }

    public String getMaterialMimeType() {
        return material.getMimeType();
    }

    public String getMaterialOriginalFilename() {
        return materialOriginalFilename;
    }

    public String getMaterialType() {
        return materialType;
    }

    public long getMaterialFileSize() {
        return materialFileSize;
    }

    public OffsetDateTime getMaterialUpdatedAt() {
        return materialUpdatedAt;
    }

    public String getOperation() {
        return operation;
    }

    public OffsetDateTime getIssuedAt() {
        return issuedAt;
    }

    public OffsetDateTime getExpiresAt() {
        return expiresAt;
    }

    public OffsetDateTime getRevokedAt() {
        return revokedAt;
    }

    public OffsetDateTime getConsumedAt() {
        return consumedAt;
    }

    public Long getHumanInterventionRecoveryOperationId() {
        return humanInterventionRecoveryOperationId;
    }

    public Long getHumanInterventionRecoveryDispatchAttemptId() {
        return humanInterventionRecoveryDispatchAttemptId;
    }
}

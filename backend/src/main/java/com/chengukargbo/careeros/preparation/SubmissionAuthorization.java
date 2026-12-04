package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.applications.Application;

import jakarta.persistence.*;

import java.time.OffsetDateTime;

@Entity
@Table(name = "submission_authorizations")
public class SubmissionAuthorization {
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
    private PreparationApproval approval;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "execution_authorization_id")
    private PreparationExecutionAuthorization execution;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "approved_field_plan_id")
    private ApprovedFieldPlan plan;

    @Column(name = "approved_plan_hash", nullable = false, length = 64)
    private String approvedPlanHash;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "form_target_id")
    private ApplicationFormTarget formTarget;

    @Column(name = "form_normalized_url", nullable = false, length = 1000)
    private String formNormalizedUrl;

    @Column(name = "form_external_key", nullable = false, length = 500)
    private String formExternalKey;

    @Column(nullable = false, length = 30)
    private String provider;

    @Column(nullable = false, length = 40)
    private String capability;

    @Column(name = "provider_action_identity", nullable = false, length = 200)
    private String providerActionIdentity;

    @Column(name = "maximum_submission_interactions", nullable = false)
    private int maximumSubmissionInteractions;

    @Column(name = "submission_authorized", nullable = false)
    private boolean submissionAuthorized;

    @Column(name = "field_preparation_authorized", nullable = false)
    private boolean fieldPreparationAuthorized;

    @Column(name = "material_upload_authorized", nullable = false)
    private boolean materialUploadAuthorized;

    @Column(name = "contextual_answer_authorized", nullable = false)
    private boolean contextualAnswerAuthorized;

    @Column(name = "authorization_source", nullable = false, length = 20)
    private String authorizationSource;

    @Column(name = "issued_at", nullable = false)
    private OffsetDateTime issuedAt;

    @Column(name = "expires_at", nullable = false)
    private OffsetDateTime expiresAt;

    @Column(name = "revoked_at")
    private OffsetDateTime revokedAt;

    @Column(name = "consumed_at")
    private OffsetDateTime consumedAt;

    @Column(name = "application_execution_operation_id")
    private java.util.UUID applicationExecutionOperationId;

    void bindApplicationExecution(java.util.UUID id) {
        applicationExecutionOperationId = id;
    }

    public java.util.UUID getApplicationExecutionOperationId() {
        return applicationExecutionOperationId;
    }

    protected SubmissionAuthorization() {}

    SubmissionAuthorization(
            Application application,
            ApplicationPreparationSession session,
            PreparationApproval approval,
            PreparationExecutionAuthorization execution,
            ApprovedFieldPlan plan,
            SubmissionProviderPolicy.Descriptor provider,
            OffsetDateTime issuedAt,
            OffsetDateTime expiresAt) {
        this.application = application;
        this.session = session;
        snapshot = approval.getSnapshot();
        snapshotFingerprint = approval.getSnapshotFingerprint();
        this.approval = approval;
        this.execution = execution;
        this.plan = plan;
        approvedPlanHash = approval.getPlanHash();
        formTarget = session.getFormTarget();
        formNormalizedUrl = formTarget.getNormalizedFormUrl();
        formExternalKey = formTarget.getExternalFormKey();
        this.provider = provider.provider();
        capability = provider.capability();
        providerActionIdentity = provider.providerActionIdentity();
        maximumSubmissionInteractions = provider.maximumInteractions();
        submissionAuthorized = true;
        fieldPreparationAuthorized = false;
        materialUploadAuthorized = false;
        contextualAnswerAuthorized = false;
        authorizationSource = "USER";
        this.issuedAt = issuedAt;
        this.expiresAt = expiresAt;
    }

    void revoke() {
        if (revokedAt == null) {
            revokedAt = OffsetDateTime.now();
        }
    }

    void consume() {
        if (consumedAt != null) {
            throw new IllegalStateException("Submission authorization is already consumed");
        }
        consumedAt = OffsetDateTime.now();
    }

    public Long getId() {
        return id;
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

    public Long getApprovalId() {
        return approval.getId();
    }

    public Long getExecutionId() {
        return execution.getId();
    }

    public Long getPlanId() {
        return plan.getId();
    }

    public String getApprovedPlanHash() {
        return approvedPlanHash;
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

    public String getCapability() {
        return capability;
    }

    public String getProviderActionIdentity() {
        return providerActionIdentity;
    }

    public int getMaximumSubmissionInteractions() {
        return maximumSubmissionInteractions;
    }

    public boolean isSubmissionAuthorized() {
        return submissionAuthorized;
    }

    public boolean isFieldPreparationAuthorized() {
        return fieldPreparationAuthorized;
    }

    public boolean isMaterialUploadAuthorized() {
        return materialUploadAuthorized;
    }

    public boolean isContextualAnswerAuthorized() {
        return contextualAnswerAuthorized;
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
}

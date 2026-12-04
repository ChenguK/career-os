package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.applications.Application;

import jakarta.persistence.*;

import org.hibernate.annotations.Immutable;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "text_restoration_authorizations")
public class TextRestorationAuthorization {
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

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "approved_field_plan_id")
    private ApprovedFieldPlan approvedFieldPlan;

    @Column(name = "expected_field_count", nullable = false)
    private int expectedFieldCount;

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

    @Column(name = "refill_authorized", nullable = false)
    private boolean refillAuthorized;

    @Column(name = "upload_authorized", nullable = false)
    private boolean uploadAuthorized;

    @Column(name = "contextual_answer_authorized", nullable = false)
    private boolean contextualAnswerAuthorized;

    @Column(name = "submission_authorized", nullable = false)
    private boolean submissionAuthorized;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "captured_answer_set_id")
    private HumanApplicationAnswerCapture capturedAnswerSet;

    @Column(name = "human_intervention_recovery_operation_id")
    private Long humanInterventionRecoveryOperationId;

    @Column(name = "human_intervention_recovery_dispatch_attempt_id")
    private Long humanInterventionRecoveryDispatchAttemptId;

    @OneToMany(mappedBy = "authorization", cascade = CascadeType.ALL)
    @OrderBy("displayOrder ASC,id ASC")
    private List<TextRestorationAuthorizationItem> items = new ArrayList<>();

    protected TextRestorationAuthorization() {}

    TextRestorationAuthorization(
            Application application,
            ApplicationPreparationSession session,
            FormObservationSnapshot snapshot,
            PreparationApproval approval,
            ApprovedFieldPlan plan,
            OffsetDateTime issuedAt,
            OffsetDateTime expiresAt) {
        this.application = application;
        this.session = session;
        this.snapshot = snapshot;
        snapshotFingerprint = snapshot.getSnapshotFingerprint();
        preparationApproval = approval;
        approvalVersion = approval.getVersionNumber();
        approvedPlanHash = approval.getPlanHash();
        approvedFieldPlan = plan;
        authorizationSource = "USER";
        operation = "TEXT_RESTORATION_ONLY";
        this.issuedAt = issuedAt;
        this.expiresAt = expiresAt;
        refillAuthorized = true;
        uploadAuthorized = false;
        contextualAnswerAuthorized = false;
        submissionAuthorized = false;
    }

    void add(ApprovedFieldPlanItem item) {
        items.add(new TextRestorationAuthorizationItem(this, item, items.size()));
        expectedFieldCount = items.size();
    }

    void add(PreparationApprovalItem item) {
        items.add(new TextRestorationAuthorizationItem(this, item, items.size()));
        expectedFieldCount = items.size();
    }

    void bind(HumanApplicationAnswerCapture capture) {
        capturedAnswerSet = capture;
    }

    void add(HumanApplicationAnswerValue item) {
        items.removeIf(existing -> existing.getExternalId().equals(item.getExternalFieldId()));
        items.add(new TextRestorationAuthorizationItem(this, item, items.size()));
        expectedFieldCount = items.size();
    }

    void revoke() {
        if (revokedAt == null) {
            revokedAt = OffsetDateTime.now();
        }
    }

    void consume() {
        if (consumedAt != null) {
            throw new IllegalStateException("Restoration authorization is already consumed");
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

    PreparationApproval selectionApproval() {
        return preparationApproval;
    }

    public SelectionExecutionBinding selectionBinding(String externalId) {
        return preparationApproval.getItems().stream()
                .filter(i -> i.getExternalId().equals(externalId))
                .map(PreparationApprovalItem::getSelectionBinding)
                .filter(java.util.Objects::nonNull)
                .findFirst()
                .orElse(null);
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

    public Long getPreparationApprovalId() {
        return preparationApproval.getId();
    }

    public int getApprovalVersion() {
        return approvalVersion;
    }

    public String getApprovedPlanHash() {
        return approvedPlanHash;
    }

    public Long getApprovedFieldPlanId() {
        return approvedFieldPlan.getId();
    }

    public int getExpectedFieldCount() {
        return expectedFieldCount;
    }

    public String getAuthorizationSource() {
        return authorizationSource;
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

    public boolean isRefillAuthorized() {
        return refillAuthorized;
    }

    public boolean isUploadAuthorized() {
        return uploadAuthorized;
    }

    public boolean isContextualAnswerAuthorized() {
        return contextualAnswerAuthorized;
    }

    public boolean isSubmissionAuthorized() {
        return submissionAuthorized;
    }

    public Long getCapturedAnswerSetId() {
        return capturedAnswerSet == null ? null : capturedAnswerSet.getId();
    }

    public Long getHumanInterventionRecoveryOperationId() {
        return humanInterventionRecoveryOperationId;
    }

    public Long getHumanInterventionRecoveryDispatchAttemptId() {
        return humanInterventionRecoveryDispatchAttemptId;
    }

    public List<TextRestorationAuthorizationItem> getItems() {
        return List.copyOf(items);
    }

    public String getNormalizedFormUrl() {
        return session.getFormTarget().getNormalizedFormUrl();
    }

    public Long getFormTargetId() {
        return session.getFormTarget().getId();
    }

    public String getProvider() {
        return capturedAnswerSet == null ? "UNKNOWN" : capturedAnswerSet.getProvider();
    }
}

@Entity
@Immutable
@Table(name = "text_restoration_authorization_items")
class TextRestorationAuthorizationItem {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "authorization_id")
    private TextRestorationAuthorization authorization;

    @Column(name = "external_id", nullable = false, length = 200)
    private String externalId;

    @Column(name = "canonical_key", length = 80)
    private String canonicalKey;

    @Column(name = "input_type", nullable = false, length = 40)
    private String inputType;

    @Column(name = "approved_value", nullable = false, columnDefinition = "TEXT")
    private String approvedValue;

    @Column(name = "display_order", nullable = false)
    private int displayOrder;

    @Column(name = "value_format", nullable = false, length = 20)
    private String valueFormat = "RAW_TEXT";

    protected TextRestorationAuthorizationItem() {}

    TextRestorationAuthorizationItem(
            TextRestorationAuthorization authorization, ApprovedFieldPlanItem item, int order) {
        this.authorization = authorization;
        externalId = item.getExternalId();
        canonicalKey = item.getCanonicalKey();
        inputType = item.getAnswerType().name();
        approvedValue =
                switch (item.getAnswerType()) {
                    case TEXT, SINGLE_SELECT -> item.getTextValue();
                    case BOOLEAN ->
                            item.getBooleanValue() == null
                                    ? null
                                    : item.getBooleanValue().toString();
                    case NUMBER ->
                            item.getNumberValue() == null
                                    ? null
                                    : item.getNumberValue().toPlainString();
                    default -> null;
                };
        displayOrder = order;
        if (externalId == null || externalId.isBlank() || approvedValue == null) {
            throw new IllegalArgumentException("Restoration item is incomplete");
        }
    }

    TextRestorationAuthorizationItem(
            TextRestorationAuthorization authorization, PreparationApprovalItem item, int order) {
        this.authorization = authorization;
        externalId = item.getExternalId();
        canonicalKey = item.getCanonicalKey();
        inputType = item.getInputType();
        approvedValue = item.getApprovedValue();
        displayOrder = order;
        if (externalId == null
                || externalId.isBlank()
                || !PreparationExecutableItemPolicy.isExecutableQuestion(item)
                || approvedValue == null) {
            throw new IllegalArgumentException("Restoration item is incomplete");
        }
    }

    TextRestorationAuthorizationItem(
            TextRestorationAuthorization authorization,
            HumanApplicationAnswerValue item,
            int order) {
        this.authorization = authorization;
        externalId = item.getExternalFieldId();
        canonicalKey = item.getCanonicalKey();
        inputType = item.getControlType();
        approvedValue = item.getValueJson();
        valueFormat = "JSON";
        displayOrder = order;
        if (externalId == null || externalId.isBlank() || approvedValue == null) {
            throw new IllegalArgumentException("Restoration item is incomplete");
        }
    }

    public String getExternalId() {
        return externalId;
    }

    public String getCanonicalKey() {
        return canonicalKey;
    }

    public String getInputType() {
        return inputType;
    }

    String getApprovedValue() {
        return approvedValue;
    }

    public String getValueFormat() {
        return valueFormat;
    }
}

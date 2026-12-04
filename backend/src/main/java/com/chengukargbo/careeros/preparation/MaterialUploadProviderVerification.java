package com.chengukargbo.careeros.preparation;

import jakarta.persistence.*;

import java.time.OffsetDateTime;

@Entity
@Table(name = "material_upload_provider_verifications")
class MaterialUploadProviderVerification {
    enum Outcome {
        PROVIDER_ACCEPTED,
        PROVIDER_REJECTED,
        PROVIDER_PROCESSING_TIMEOUT,
        PROVIDER_STATE_INDETERMINATE
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "upload_result_id")
    private MaterialUploadResult uploadResult;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "upload_authorization_id")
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
    @Column(nullable = false, length = 50)
    private Outcome outcome;

    @Column(name = "verification_key", nullable = false, length = 64, updatable = false)
    private String verificationKey;

    @Column(name = "observed_at", nullable = false, updatable = false)
    private OffsetDateTime observedAt;

    @Column(name = "relevant_request_count", nullable = false)
    private int relevantRequestCount;

    @Column(name = "pending_request_count", nullable = false)
    private int pendingRequestCount;

    @Column(name = "completed_request_count", nullable = false)
    private int completedRequestCount;

    @Column(name = "failed_request_count", nullable = false)
    private int failedRequestCount;

    @Column(name = "timed_out", nullable = false)
    private boolean timedOut;

    @Column(name = "observation_duration_ms", nullable = false)
    private int observationDurationMs;

    @Column(name = "candidate_count", nullable = false)
    private int candidateCount;

    @Column(name = "attachment_present", nullable = false)
    private boolean attachmentPresent;

    @Column(name = "remove_control_present", nullable = false)
    private boolean removeControlPresent;

    @Column(name = "replace_control_present", nullable = false)
    private boolean replaceControlPresent;

    @Column(name = "status_role_present", nullable = false)
    private boolean statusRolePresent;

    @Column(name = "progress_present", nullable = false)
    private boolean progressPresent;

    @Column(name = "success_state", nullable = false)
    private boolean successState;

    @Column(name = "error_state", nullable = false)
    private boolean errorState;

    @Column(name = "additional_action_present", nullable = false)
    private boolean additionalActionPresent;

    @Column(name = "upload_handle_created", nullable = false)
    private boolean uploadHandleCreated;

    @Column(name = "file_value_attached", nullable = false)
    private boolean fileValueAttached;

    @Column(name = "upload_target_present", nullable = false)
    private boolean uploadTargetPresent;

    @Column(name = "direct_transfer_attempted", nullable = false)
    private boolean directTransferAttempted;

    @Column(name = "direct_transfer_succeeded", nullable = false)
    private boolean directTransferSucceeded;

    @Column(name = "direct_transfer_failed", nullable = false)
    private boolean directTransferFailed;

    @Column(name = "direct_transfer_duration_ms", nullable = false)
    private int directTransferDurationMs;

    @Column(name = "file_association_recognized", nullable = false)
    private boolean fileAssociationRecognized;

    @Column(name = "target_field_correlated", nullable = false)
    private boolean targetFieldCorrelated;

    @Column(name = "provider_errors_present", nullable = false)
    private boolean providerErrorsPresent;

    @Column(name = "human_intervention_recovery_operation_id")
    private Long humanInterventionRecoveryOperationId;

    @Column(name = "observed_filename", length = 255)
    private String observedFilename;

    @Column(name = "observed_file_size")
    private Long observedFileSize;

    @Column(name = "observed_mime_type", length = 120)
    private String observedMimeType;

    @Column(name = "observed_provider_field_id", length = 200)
    private String observedProviderFieldId;

    @Column(name = "displayed_filename_match")
    private Boolean displayedFilenameMatch;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    protected MaterialUploadProviderVerification() {}

    MaterialUploadProviderVerification(
            MaterialUploadResult result,
            MaterialUploadAuthorization authorization,
            Outcome outcome,
            String key,
            OffsetDateTime observedAt,
            MaterialUploadProviderVerificationDtos.Evidence evidence) {
        this(result, authorization, outcome, key, observedAt, evidence, null);
    }

    MaterialUploadProviderVerification(
            MaterialUploadResult result,
            MaterialUploadAuthorization authorization,
            Outcome outcome,
            String key,
            OffsetDateTime observedAt,
            MaterialUploadProviderVerificationDtos.Evidence evidence,
            MaterialUploadProviderVerificationDtos.FileObservation file) {
        uploadResult = result;
        this.authorization = authorization;
        applicationId = result.getApplicationId();
        sessionId = result.getSessionId();
        snapshotId = result.getSnapshotId();
        materialId = result.getMaterialId();
        provider = result.getProvider();
        externalId = result.getExternalId();
        this.outcome = outcome;
        verificationKey = key;
        this.observedAt = observedAt;
        relevantRequestCount = evidence.relevantRequestCount();
        pendingRequestCount = evidence.pendingRequestCount();
        completedRequestCount = evidence.completedRequestCount();
        failedRequestCount = evidence.failedRequestCount();
        timedOut = evidence.timedOut();
        observationDurationMs = evidence.observationDurationMs();
        var widget = evidence.widget();
        candidateCount = widget.candidateCount();
        attachmentPresent = widget.attachmentPresent();
        removeControlPresent = widget.removeControlPresent();
        replaceControlPresent = widget.replaceControlPresent();
        statusRolePresent = widget.statusRolePresent();
        progressPresent = widget.progressPresent();
        successState = widget.successState();
        errorState = widget.errorState();
        additionalActionPresent = widget.additionalActionPresent();
        uploadHandleCreated = evidence.uploadHandleCreated();
        uploadTargetPresent = evidence.uploadTargetPresent();
        directTransferAttempted = evidence.directTransferAttempted();
        directTransferSucceeded = evidence.directTransferSucceeded();
        directTransferFailed = evidence.directTransferFailed();
        directTransferDurationMs = evidence.directTransferDurationMs();
        fileAssociationRecognized = evidence.fileAssociationRecognized();
        targetFieldCorrelated = evidence.targetFieldCorrelated();
        fileValueAttached = evidence.fileValueAttached();
        providerErrorsPresent = evidence.providerErrorsPresent();
        if (file != null) {
            observedFilename = file.filename();
            observedFileSize = file.size();
            observedMimeType = file.mimeType();
            observedProviderFieldId = file.providerFieldId();
            displayedFilenameMatch = file.displayedFilenameMatch();
        }
        humanInterventionRecoveryOperationId =
                authorization.getHumanInterventionRecoveryOperationId();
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

    int getRelevantRequestCount() {
        return relevantRequestCount;
    }

    int getPendingRequestCount() {
        return pendingRequestCount;
    }

    int getCompletedRequestCount() {
        return completedRequestCount;
    }

    int getFailedRequestCount() {
        return failedRequestCount;
    }

    boolean isTimedOut() {
        return timedOut;
    }

    int getObservationDurationMs() {
        return observationDurationMs;
    }

    int getCandidateCount() {
        return candidateCount;
    }

    boolean isAttachmentPresent() {
        return attachmentPresent;
    }

    boolean isRemoveControlPresent() {
        return removeControlPresent;
    }

    boolean isReplaceControlPresent() {
        return replaceControlPresent;
    }

    boolean isStatusRolePresent() {
        return statusRolePresent;
    }

    boolean isProgressPresent() {
        return progressPresent;
    }

    boolean isSuccessState() {
        return successState;
    }

    boolean isErrorState() {
        return errorState;
    }

    boolean isAdditionalActionPresent() {
        return additionalActionPresent;
    }

    OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    boolean isUploadHandleCreated() {
        return uploadHandleCreated;
    }

    boolean isFileValueAttached() {
        return fileValueAttached;
    }

    boolean isUploadTargetPresent() {
        return uploadTargetPresent;
    }

    boolean isDirectTransferAttempted() {
        return directTransferAttempted;
    }

    boolean isDirectTransferSucceeded() {
        return directTransferSucceeded;
    }

    boolean isDirectTransferFailed() {
        return directTransferFailed;
    }

    int getDirectTransferDurationMs() {
        return directTransferDurationMs;
    }

    boolean isFileAssociationRecognized() {
        return fileAssociationRecognized;
    }

    boolean isTargetFieldCorrelated() {
        return targetFieldCorrelated;
    }

    boolean isProviderErrorsPresent() {
        return providerErrorsPresent;
    }

    Long getHumanInterventionRecoveryOperationId() {
        return humanInterventionRecoveryOperationId;
    }

    String getObservedFilename() {
        return observedFilename;
    }

    Long getObservedFileSize() {
        return observedFileSize;
    }

    String getObservedMimeType() {
        return observedMimeType;
    }

    String getObservedProviderFieldId() {
        return observedProviderFieldId;
    }

    Boolean getDisplayedFilenameMatch() {
        return displayedFilenameMatch;
    }
}

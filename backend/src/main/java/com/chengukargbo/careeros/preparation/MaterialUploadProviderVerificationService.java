package com.chengukargbo.careeros.preparation;

import static com.chengukargbo.careeros.preparation.MaterialUploadProviderVerificationDtos.*;

import com.chengukargbo.careeros.common.exception.BusinessValidationException;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;

@Service
@Transactional
public class MaterialUploadProviderVerificationService {
    private final MaterialUploadResultRepository results;
    private final MaterialUploadAuthorizationRepository authorizations;
    private final MaterialUploadProviderVerificationRepository verifications;
    private final MaterialUploadProviderPolicyRegistry providerPolicies;
    private ProviderUploadOperationService uploadOperations;

    @org.springframework.beans.factory.annotation.Autowired
    void uploadOperations(
            @org.springframework.context.annotation.Lazy ProviderUploadOperationService value) {
        uploadOperations = value;
    }

    public MaterialUploadProviderVerificationService(
            MaterialUploadResultRepository results,
            MaterialUploadAuthorizationRepository authorizations,
            MaterialUploadProviderVerificationRepository verifications,
            MaterialUploadProviderPolicyRegistry providerPolicies) {
        this.results = results;
        this.authorizations = authorizations;
        this.verifications = verifications;
        this.providerPolicies = providerPolicies;
    }

    public Response record(Long applicationId, Long resultId, Request request) {
        MaterialUploadResult result =
                results.findById(resultId)
                        .orElseThrow(() -> error("Resume upload result not found"));
        MaterialUploadAuthorization authorization =
                authorizations
                        .findById(result.getAuthorization().getId())
                        .orElseThrow(() -> error("Resume upload authorization not found"));
        providerPolicies.require(authorization.getProvider());
        validateLineage(applicationId, result, authorization);
        validateEvidence(request, authorization);
        MaterialUploadProviderVerification byKey =
                verifications.findByVerificationKey(request.verificationKey()).orElse(null);
        if (byKey != null) {
            if (!same(byKey, resultId, request)) {
                throw error("Provider verification idempotency conflict");
            }
            return response(byKey);
        }
        MaterialUploadProviderVerification existing =
                verifications.findByUploadResultId(resultId).orElse(null);
        if (existing != null) {
            throw error("Resume upload result already has provider verification evidence");
        }
        var outcome = parse(request.outcome());
        return response(
                verifications.saveAndFlush(
                        new MaterialUploadProviderVerification(
                                result,
                                authorization,
                                outcome,
                                request.verificationKey(),
                                request.observedAt(),
                                request.evidence(),
                                request.fileObservation())));
    }

    @Transactional(readOnly = true)
    public Status status(Long applicationId) {
        MaterialUploadResult result =
                results.findByApplicationIdOrderByOccurredAtDescIdDesc(applicationId).stream()
                        .findFirst()
                        .orElse(null);
        if (result == null) {
            return new Status(
                    null,
                    null,
                    false,
                    null,
                    null,
                    "NOT_SATISFIED",
                    "No resume upload interaction has been recorded.",
                    null);
        }
        var verification = verifications.findByUploadResultId(result.getId()).orElse(null);
        var satisfaction =
                verification == null
                        ? RequiredMaterialSatisfactionPolicy.State.NOT_SATISFIED
                        : RequiredMaterialSatisfactionPolicy.evaluate(
                                required(result), result, verification);
        return new Status(
                result.getId(),
                result.getStatus().name(),
                result.getInteractionCount() == 1,
                verification == null ? null : verification.getId(),
                verification == null ? null : verification.getOutcome().name(),
                satisfaction.name(),
                verification == null
                        ? "Resume interaction completed; provider verification has not been recorded."
                        : summary(verification.getOutcome(), satisfaction),
                verification == null ? null : verification.getObservedAt());
    }

    private boolean required(MaterialUploadResult result) {
        var authorization = result.getAuthorization();
        if (authorization == null || authorization.getPreparationApproval() == null) {
            return false;
        }
        return authorization.getPreparationApproval().getItems().stream()
                .anyMatch(
                        item ->
                                "UPLOAD".equals(item.getItemKind())
                                        && item.isRequired()
                                        && Objects.equals(
                                                item.getExternalId(), result.getExternalId())
                                        && Objects.equals(
                                                item.getMaterialId(), result.getMaterialId()));
    }

    private void validateLineage(
            Long applicationId,
            MaterialUploadResult result,
            MaterialUploadAuthorization authorization) {
        if (!Objects.equals(result.getApplicationId(), applicationId)
                || !Objects.equals(authorization.getApplicationId(), applicationId)
                || !Objects.equals(result.getAuthorization().getId(), authorization.getId())
                || !Objects.equals(result.getSessionId(), authorization.getSessionId())
                || !Objects.equals(result.getSnapshotId(), authorization.getSnapshotId())
                || !Objects.equals(result.getMaterialId(), authorization.getMaterialId())
                || !Objects.equals(result.getProvider(), authorization.getProvider())
                || !Objects.equals(result.getExternalId(), authorization.getExternalId())) {
            throw error("Resume upload result lineage does not match");
        }
        if (result.getStatus()
                        != MaterialUploadResult.Status
                                .INTERACTION_COMPLETED_PENDING_PROVIDER_VERIFICATION
                || result.getInteractionCount() != 1
                || authorization.getConsumedAt() == null
                || !authorization.isUploadAuthorized()
                || authorization.isRefillAuthorized()
                || authorization.isContextualAnswerAuthorized()
                || authorization.isSubmissionAuthorized()
                || authorization.getMaximumUploadInteractions() != 1) {
            throw error("Resume upload result is not eligible for provider verification");
        }
    }

    private void validateEvidence(Request request, MaterialUploadAuthorization authorization) {
        Evidence e = request.evidence();
        int total = e.pendingRequestCount() + e.completedRequestCount() + e.failedRequestCount();
        if (e.relevantRequestCount() != total) {
            throw error("Provider verification request counts are inconsistent");
        }
        var outcome = parse(request.outcome());
        if (outcome == MaterialUploadProviderVerification.Outcome.PROVIDER_PROCESSING_TIMEOUT
                && (!e.timedOut() || e.pendingRequestCount() == 0)) {
            throw error("Provider timeout evidence is inconsistent");
        }
        boolean contractAccepted =
                e.uploadHandleCreated()
                        && e.uploadTargetPresent()
                        && e.directTransferAttempted()
                        && e.directTransferSucceeded()
                        && !e.directTransferFailed()
                        && e.fileAssociationRecognized()
                        && e.targetFieldCorrelated()
                        && e.fileValueAttached()
                        && !e.providerErrorsPresent();
        if (outcome == MaterialUploadProviderVerification.Outcome.PROVIDER_ACCEPTED
                && !e.widget().successState()
                && !contractAccepted) {
            throw error("Provider acceptance evidence is inconsistent");
        }
        if (outcome == MaterialUploadProviderVerification.Outcome.PROVIDER_REJECTED
                && !e.widget().errorState()
                && e.failedRequestCount() == 0
                && !e.directTransferFailed()
                && !e.providerErrorsPresent()) {
            throw error("Provider rejection evidence is inconsistent");
        }
        var f = request.fileObservation();
        if (f != null
                && (!e.targetFieldCorrelated()
                        || !e.fileValueAttached()
                        || !Objects.equals(f.providerFieldId(), authorization.getExternalId())
                        || !Objects.equals(
                                f.filename(),
                                authorization.getProviderUploadOperationId() == null
                                        ? authorization.getMaterialOriginalFilename()
                                        : uploadOperations.deliveryFilename(
                                                authorization.getApplicationId(),
                                                authorization.getProviderUploadOperationId(),
                                                authorization.getMaterialId()))
                        || f.size() != authorization.getMaterialFileSize()
                        || !Objects.equals(f.mimeType(), authorization.getMaterialMimeType()))) {
            throw error("Observed file identity does not match the authorized material");
        }
    }

    private MaterialUploadProviderVerification.Outcome parse(String value) {
        try {
            return MaterialUploadProviderVerification.Outcome.valueOf(value);
        } catch (IllegalArgumentException exception) {
            throw error("Unsupported provider verification outcome");
        }
    }

    private boolean same(MaterialUploadProviderVerification value, Long resultId, Request request) {
        Evidence e = request.evidence();
        var w = e.widget();
        return Objects.equals(value.getResultId(), resultId)
                && Objects.equals(value.getVerificationKey(), request.verificationKey())
                && value.getOutcome().name().equals(request.outcome())
                && value.getObservedAt().isEqual(request.observedAt())
                && value.getRelevantRequestCount() == e.relevantRequestCount()
                && value.getPendingRequestCount() == e.pendingRequestCount()
                && value.getCompletedRequestCount() == e.completedRequestCount()
                && value.getFailedRequestCount() == e.failedRequestCount()
                && value.isTimedOut() == e.timedOut()
                && value.getObservationDurationMs() == e.observationDurationMs()
                && value.getCandidateCount() == w.candidateCount()
                && value.isAttachmentPresent() == w.attachmentPresent()
                && value.isRemoveControlPresent() == w.removeControlPresent()
                && value.isReplaceControlPresent() == w.replaceControlPresent()
                && value.isStatusRolePresent() == w.statusRolePresent()
                && value.isProgressPresent() == w.progressPresent()
                && value.isSuccessState() == w.successState()
                && value.isErrorState() == w.errorState()
                && value.isAdditionalActionPresent() == w.additionalActionPresent()
                && value.isUploadHandleCreated() == e.uploadHandleCreated()
                && value.isUploadTargetPresent() == e.uploadTargetPresent()
                && value.isDirectTransferAttempted() == e.directTransferAttempted()
                && value.isDirectTransferSucceeded() == e.directTransferSucceeded()
                && value.isDirectTransferFailed() == e.directTransferFailed()
                && value.getDirectTransferDurationMs() == e.directTransferDurationMs()
                && value.isFileAssociationRecognized() == e.fileAssociationRecognized()
                && value.isTargetFieldCorrelated() == e.targetFieldCorrelated()
                && value.isFileValueAttached() == e.fileValueAttached()
                && value.isProviderErrorsPresent() == e.providerErrorsPresent()
                && sameFile(value, request.fileObservation());
    }

    private boolean sameFile(MaterialUploadProviderVerification value, FileObservation f) {
        return f == null
                ? value.getObservedFilename() == null
                : Objects.equals(value.getObservedFilename(), f.filename())
                        && Objects.equals(value.getObservedFileSize(), f.size())
                        && Objects.equals(value.getObservedMimeType(), f.mimeType())
                        && Objects.equals(value.getObservedProviderFieldId(), f.providerFieldId())
                        && Objects.equals(
                                value.getDisplayedFilenameMatch(), f.displayedFilenameMatch());
    }

    private Response response(MaterialUploadProviderVerification v) {
        var evidence =
                new Evidence(
                        v.getRelevantRequestCount(),
                        v.getPendingRequestCount(),
                        v.getCompletedRequestCount(),
                        v.getFailedRequestCount(),
                        v.isTimedOut(),
                        v.getObservationDurationMs(),
                        new Widget(
                                v.getCandidateCount(),
                                v.isAttachmentPresent(),
                                v.isRemoveControlPresent(),
                                v.isReplaceControlPresent(),
                                v.isStatusRolePresent(),
                                v.isProgressPresent(),
                                v.isSuccessState(),
                                v.isErrorState(),
                                v.isAdditionalActionPresent()),
                        v.isUploadHandleCreated(),
                        v.isUploadTargetPresent(),
                        v.isDirectTransferAttempted(),
                        v.isDirectTransferSucceeded(),
                        v.isDirectTransferFailed(),
                        v.getDirectTransferDurationMs(),
                        v.isFileAssociationRecognized(),
                        v.isTargetFieldCorrelated(),
                        v.isFileValueAttached(),
                        v.isProviderErrorsPresent());
        return new Response(
                v.getId(),
                v.getResultId(),
                v.getAuthorizationId(),
                v.getApplicationId(),
                v.getSessionId(),
                v.getSnapshotId(),
                v.getMaterialId(),
                v.getProvider(),
                v.getExternalId(),
                v.getOutcome().name(),
                v.getVerificationKey(),
                v.getObservedAt(),
                evidence,
                v.getObservedFilename() == null
                        ? null
                        : new FileObservation(
                                v.getObservedFilename(),
                                v.getObservedFileSize(),
                                v.getObservedMimeType(),
                                v.getObservedProviderFieldId(),
                                v.getDisplayedFilenameMatch()),
                v.getCreatedAt());
    }

    private String summary(
            MaterialUploadProviderVerification.Outcome outcome,
            RequiredMaterialSatisfactionPolicy.State satisfaction) {
        if (satisfaction
                == RequiredMaterialSatisfactionPolicy.State
                        .PROVISIONALLY_SATISFIED_FOR_SUBMISSION) {
            return "Resume upload completed. The provider will validate this required file when the application is submitted.";
        }
        return switch (outcome) {
            case PROVIDER_ACCEPTED -> "Resume upload verified by the application provider.";
            case PROVIDER_REJECTED ->
                    "The application provider reported that the resume upload did not complete.";
            case PROVIDER_PROCESSING_TIMEOUT ->
                    "CareerOS could not confirm completion before the verification window ended.";
            case PROVIDER_STATE_INDETERMINATE ->
                    "CareerOS could not determine whether the provider retained the resume.";
        };
    }

    private static BusinessValidationException error(String message) {
        return new BusinessValidationException(message);
    }
}

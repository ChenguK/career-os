package com.chengukargbo.careeros.preparation;

import static com.chengukargbo.careeros.preparation.MaterialVerificationRecoveryDtos.*;

import com.chengukargbo.careeros.applications.*;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.humanreview.*;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;

@Service
@Transactional
public class MaterialVerificationRecoveryAssessmentService {
    private final ApplicationRepository applications;
    private final ApplicationPreparationSessionRepository sessions;
    private final MaterialUploadResultRepository results;
    private final MaterialUploadProviderVerificationRepository verifications;
    private final MaterialVerificationRecoveryAssessmentRepository assessments;
    private final SupervisedBrowserSessionRepository browsers;
    private final SubmissionAuthorizationRepository submissionAuthorizations;
    private final SubmissionAttemptResultRepository submissionResults;

    MaterialVerificationRecoveryAssessmentService(
            ApplicationRepository applications,
            ApplicationPreparationSessionRepository sessions,
            MaterialUploadResultRepository results,
            MaterialUploadProviderVerificationRepository verifications,
            MaterialVerificationRecoveryAssessmentRepository assessments,
            SupervisedBrowserSessionRepository browsers,
            SubmissionAuthorizationRepository submissionAuthorizations,
            SubmissionAttemptResultRepository submissionResults) {
        this.applications = applications;
        this.sessions = sessions;
        this.results = results;
        this.verifications = verifications;
        this.assessments = assessments;
        this.browsers = browsers;
        this.submissionAuthorizations = submissionAuthorizations;
        this.submissionResults = submissionResults;
    }

    public Response reconcile(Long applicationId, ReconcileRequest request) {
        var existing = assessments.findByVerification_Id(request.providerVerificationId());
        if (existing.isPresent()) {
            var value = existing.get();
            String reference = clean(request.durableProviderReference());
            if (!Objects.equals(value.getApplicationId(), applicationId)
                    || !Objects.equals(value.getSessionId(), request.sessionId())
                    || !Objects.equals(value.getResultId(), request.uploadResultId())
                    || !Objects.equals(
                            value.getBrowserSessionId(), request.supervisedBrowserSessionId())
                    || value.getDurability() != parse(request.evidenceDurability())
                    || !Objects.equals(value.getReasonCode(), request.reasonCode().trim())
                    || !Objects.equals(value.getDurableProviderReference(), reference)) {
                throw error("Recovery reconciliation idempotency conflict");
            }
            return response(value);
        }
        Application app =
                applications
                        .findById(applicationId)
                        .orElseThrow(() -> error("Application not found"));
        if (app.getStatus() != ApplicationStatus.SAVED
                || app.getApplicationDate() != null
                || !submissionAuthorizations
                        .findByApplication_IdOrderByIssuedAtDescIdDesc(applicationId)
                        .isEmpty()
                || submissionResults.existsByApplicationIdAndStatus(
                        applicationId, SubmissionAttemptResult.Status.SUBMISSION_VERIFIED)) {
            throw error("Application lifecycle does not permit material recovery reconciliation");
        }
        var session =
                sessions.findByIdAndApplicationId(request.sessionId(), applicationId)
                        .orElseThrow(() -> error("Preparation session lineage does not match"));
        var result =
                results.findById(request.uploadResultId())
                        .orElseThrow(() -> error("Upload result not found"));
        var verification =
                verifications
                        .findById(request.providerVerificationId())
                        .orElseThrow(() -> error("Provider verification not found"));
        var browser =
                browsers.findById(request.supervisedBrowserSessionId())
                        .orElseThrow(() -> error("Supervised browser lifecycle not found"));
        if (!Objects.equals(result.getApplicationId(), applicationId)
                || !Objects.equals(result.getSessionId(), session.getId())
                || !Objects.equals(verification.getApplicationId(), applicationId)
                || !Objects.equals(verification.getSessionId(), session.getId())
                || !Objects.equals(verification.getResultId(), result.getId())
                || !Objects.equals(browser.getApplicationId(), applicationId)
                || !Objects.equals(browser.getPreparationSessionId(), session.getId())) {
            throw error("Recovery evidence lineage does not match");
        }
        if (result.getStatus()
                        != MaterialUploadResult.Status
                                .INTERACTION_COMPLETED_PENDING_PROVIDER_VERIFICATION
                || result.getInteractionCount() != 1
                || verification.getOutcome()
                        != MaterialUploadProviderVerification.Outcome
                                .PROVIDER_STATE_INDETERMINATE) {
            throw error("Only an indeterminate completed interaction may be reconciled");
        }
        MaterialVerificationRecoveryAssessment.Durability durability =
                parse(request.evidenceDurability());
        MaterialVerificationRecoveryAssessment.Disposition disposition;
        String reference = clean(request.durableProviderReference());
        if (durability == MaterialVerificationRecoveryAssessment.Durability.EPHEMERAL_BROWSER) {
            if (browser.getEndedAt() == null
                    || verification.isUploadHandleCreated()
                    || reference != null) {
                throw error("Ephemeral recovery evidence is inconsistent");
            }
            disposition =
                    MaterialVerificationRecoveryAssessment.Disposition.FRESH_AUTHORITY_REQUIRED;
        } else if (durability
                == MaterialVerificationRecoveryAssessment.Durability.DURABLE_PROVIDER) {
            if (reference == null) {
                throw error("Durable provider recovery requires a safe reference");
            }
            disposition =
                    MaterialVerificationRecoveryAssessment.Disposition.VERIFICATION_CONTINUABLE;
        } else {
            if (reference != null) {
                throw error("Unknown recovery evidence cannot carry a provider reference");
            }
            disposition = MaterialVerificationRecoveryAssessment.Disposition.UNDETERMINED;
        }
        return response(
                assessments.saveAndFlush(
                        new MaterialVerificationRecoveryAssessment(
                                result,
                                verification,
                                browser,
                                durability,
                                disposition,
                                request.reasonCode().trim(),
                                reference)));
    }

    private MaterialVerificationRecoveryAssessment.Durability parse(String value) {
        try {
            return MaterialVerificationRecoveryAssessment.Durability.valueOf(value);
        } catch (Exception e) {
            throw error("Unsupported recovery evidence durability");
        }
    }

    private String clean(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String out = value.trim();
        if (out.contains("/") || out.contains("\\") || out.contains("\n") || out.contains("\r")) {
            throw error("Unsafe durable provider reference");
        }
        return out;
    }

    private Response response(MaterialVerificationRecoveryAssessment v) {
        return new Response(
                v.getId(),
                v.getApplicationId(),
                v.getSessionId(),
                v.getResultId(),
                v.getVerificationId(),
                v.getBrowserSessionId(),
                v.getDurability().name(),
                v.getDisposition().name(),
                v.getReasonCode(),
                v.getDurableProviderReference(),
                v.getAssessedAt());
    }

    private static BusinessValidationException error(String message) {
        return new BusinessValidationException(message);
    }
}

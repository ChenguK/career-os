package com.chengukargbo.careeros.preparation;

import static com.chengukargbo.careeros.preparation.MaterialUploadRetentionVerificationDtos.*;

import com.chengukargbo.careeros.common.exception.BusinessValidationException;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;

@Service
@Transactional
public class MaterialUploadRetentionVerificationService {
    @org.springframework.beans.factory.annotation.Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbc;

    @org.springframework.beans.factory.annotation.Autowired
    private com.chengukargbo.careeros.humanreview.HumanInterventionService interventions;

    @org.springframework.beans.factory.annotation.Autowired
    @org.springframework.context.annotation.Lazy
    private ApplicationExecutionOperationService executions;

    private final MaterialUploadResultRepository results;
    private final MaterialUploadAuthorizationRepository authorizations;
    private final MaterialUploadProviderVerificationRepository providerVerifications;
    private final MaterialUploadRetentionVerificationRepository retentions;
    private final MaterialUploadProviderPolicyRegistry providerPolicies;
    private final ApplicationFormTargetRepository formTargets;

    MaterialUploadRetentionVerificationService(
            MaterialUploadResultRepository results,
            MaterialUploadAuthorizationRepository authorizations,
            MaterialUploadProviderVerificationRepository providerVerifications,
            MaterialUploadRetentionVerificationRepository retentions,
            MaterialUploadProviderPolicyRegistry providerPolicies,
            ApplicationFormTargetRepository formTargets) {
        this.results = results;
        this.authorizations = authorizations;
        this.providerVerifications = providerVerifications;
        this.retentions = retentions;
        this.providerPolicies = providerPolicies;
        this.formTargets = formTargets;
    }

    @Transactional(readOnly = true)
    public Contract contract(Long applicationId, Long resultId) {
        MaterialUploadResult result =
                results.findById(resultId)
                        .orElseThrow(() -> error("Material upload result not found"));
        MaterialUploadAuthorization authorization =
                authorizations
                        .findById(result.getAuthorization().getId())
                        .orElseThrow(() -> error("Material upload authorization not found"));
        MaterialUploadProviderVerification original =
                providerVerifications
                        .findByUploadResultId(resultId)
                        .orElseThrow(() -> error("Original provider verification is required"));
        validateLineage(applicationId, result, authorization, original);
        var target =
                formTargets
                        .findByApplicationId(applicationId)
                        .orElseThrow(() -> error("Application form target not found"));
        return new Contract(
                applicationId,
                result.getSessionId(),
                result.getSnapshotId(),
                resultId,
                authorization.getId(),
                original.getId(),
                result.getMaterialId(),
                result.getProvider(),
                target.getNormalizedFormUrl(),
                result.getExternalId(),
                "FILE",
                true,
                false,
                false,
                false,
                false,
                false);
    }

    public Response record(Long applicationId, Long resultId, Request request) {
        MaterialUploadResult result =
                results.findById(resultId)
                        .orElseThrow(() -> error("Material upload result not found"));
        MaterialUploadAuthorization authorization =
                authorizations
                        .findById(result.getAuthorization().getId())
                        .orElseThrow(() -> error("Material upload authorization not found"));
        MaterialUploadProviderVerification original =
                providerVerifications
                        .findByUploadResultId(resultId)
                        .orElseThrow(() -> error("Original provider verification is required"));
        providerPolicies.require(result.getProvider());
        validateLineage(applicationId, result, authorization, original);
        var existing = retentions.findByVerificationKey(request.verificationKey()).orElse(null);
        if (existing != null) {
            if (!same(existing, resultId, request)) {
                throw error("Retention verification idempotency conflict");
            }
            return response(existing);
        }
        var outcome = parse(request.outcome());
        validateEvidence(outcome, request.evidence());
        var saved =
                retentions.saveAndFlush(
                        new MaterialUploadRetentionVerification(
                                result,
                                authorization,
                                original,
                                outcome,
                                request.verificationKey(),
                                request.observedAt(),
                                request.evidence()));
        if (outcome == MaterialUploadRetentionVerification.Outcome.ATTACHED_VERIFIED
                && jdbc != null
                && authorization.getProviderUploadOperationId() != null) {
            var pending =
                    jdbc.queryForList(
                            "select t.id,x.id as root_id from application_human_review_tasks t join supervised_browser_sessions b on b.id=t.supervised_browser_session_id join provider_upload_operations o on o.id=? join application_execution_operations x on x.id=o.application_execution_operation_id where t.application_id=? and t.preparation_session_id=? and t.external_control_id=? and t.boundary_key='FINAL_REVIEW:RETAINED_BROWSER' and t.intervention_state='HAND_BACK_REQUESTED' and t.state<>'RESOLVED' and b.ended_at is null and x.state='UPLOADING_DOCUMENTS' and exists(select 1 from application_execution_events e where e.operation_id=x.id and e.stage='RECOVERY_STARTED')",
                            authorization.getProviderUploadOperationId(),
                            applicationId,
                            result.getSessionId(),
                            "CAREEROS_ATTACHMENT_CHECK:" + result.getExternalId());
            for (var task : pending) {
                executions.requireCurrent(applicationId, (java.util.UUID) task.get("root_id"));
                interventions.completeAfterProviderVerification(
                        applicationId, ((Number) task.get("id")).longValue());
            }
        }
        return response(saved);
    }

    @Transactional(readOnly = true)
    public Status status(Long applicationId, Long resultId) {
        MaterialUploadResult result =
                results.findById(resultId)
                        .orElseThrow(() -> error("Material upload result not found"));
        if (!Objects.equals(result.getApplicationId(), applicationId)) {
            throw error("Material upload result lineage does not match");
        }
        var latest =
                retentions
                        .findFirstByUploadResultIdOrderByObservedAtDescIdDesc(resultId)
                        .orElse(null);
        if (latest == null) {
            return new Status(
                    resultId,
                    null,
                    null,
                    false,
                    null,
                    "Attachment retention has not been verified.");
        }
        boolean satisfied =
                latest.getOutcome()
                        == MaterialUploadRetentionVerification.Outcome.ATTACHED_VERIFIED;
        return new Status(
                resultId,
                latest.getId(),
                latest.getOutcome().name(),
                satisfied,
                latest.getObservedAt(),
                summary(latest.getOutcome()));
    }

    boolean currentlySatisfied(Long resultId) {
        return retentions
                .findFirstByUploadResultIdOrderByObservedAtDescIdDesc(resultId)
                .map(
                        v ->
                                v.getOutcome()
                                        == MaterialUploadRetentionVerification.Outcome
                                                .ATTACHED_VERIFIED)
                .orElse(false);
    }

    private void validateLineage(
            Long applicationId,
            MaterialUploadResult result,
            MaterialUploadAuthorization authorization,
            MaterialUploadProviderVerification original) {
        if (!Objects.equals(result.getApplicationId(), applicationId)
                || !Objects.equals(authorization.getApplicationId(), applicationId)
                || !Objects.equals(original.getApplicationId(), applicationId)
                || !Objects.equals(result.getAuthorization().getId(), authorization.getId())
                || !Objects.equals(original.getResultId(), result.getId())
                || !Objects.equals(original.getAuthorizationId(), authorization.getId())
                || !Objects.equals(result.getSessionId(), original.getSessionId())
                || !Objects.equals(result.getSnapshotId(), original.getSnapshotId())
                || !Objects.equals(result.getMaterialId(), original.getMaterialId())
                || !Objects.equals(result.getProvider(), original.getProvider())
                || !Objects.equals(result.getExternalId(), original.getExternalId())) {
            throw error("Material retention lineage does not match");
        }
        if (result.getStatus()
                        != MaterialUploadResult.Status
                                .INTERACTION_COMPLETED_PENDING_PROVIDER_VERIFICATION
                || result.getInteractionCount() != 1
                || authorization.getConsumedAt() == null) {
            throw error("Material upload result is not eligible for retention verification");
        }
    }

    private void validateEvidence(MaterialUploadRetentionVerification.Outcome outcome, Evidence e) {
        switch (outcome) {
            case ATTACHED_VERIFIED -> {
                if (e.candidateCount() != 1
                        || !e.controlConnected()
                        || !e.controlEnabled()
                        || !e.requirementSatisfied()
                        || !(e.rawControlNonEmpty()
                                || e.attachmentIndicatorPresent()
                                || e.removeIndicatorPresent()
                                || e.replaceIndicatorPresent()
                                || e.typedFileStatePresent())) {
                    throw error("Attached retention evidence is insufficient");
                }
            }
            case NOT_RETAINED -> {
                if (e.candidateCount() != 1
                        || !e.controlConnected()
                        || e.rawControlNonEmpty()
                        || e.attachmentIndicatorPresent()
                        || e.removeIndicatorPresent()
                        || e.replaceIndicatorPresent()
                        || e.typedFileStatePresent()
                        || e.requirementSatisfied()) {
                    throw error("Not-retained evidence is inconsistent");
                }
            }
            case MISSING -> {
                if (e.candidateCount() != 0) {
                    throw error("Missing-control evidence is inconsistent");
                }
            }
            case AMBIGUOUS -> {
                if (e.candidateCount() < 2) {
                    throw error("Ambiguous-control evidence is inconsistent");
                }
            }
            case INDETERMINATE -> {}
        }
    }

    private MaterialUploadRetentionVerification.Outcome parse(String value) {
        try {
            return MaterialUploadRetentionVerification.Outcome.valueOf(value);
        } catch (IllegalArgumentException ex) {
            throw error("Unsupported retention verification outcome");
        }
    }

    private boolean same(MaterialUploadRetentionVerification v, Long resultId, Request r) {
        Evidence e = r.evidence();
        return Objects.equals(v.getResultId(), resultId)
                && v.getVerificationKey().equals(r.verificationKey())
                && v.getOutcome().name().equals(r.outcome())
                && v.getObservedAt().isEqual(r.observedAt())
                && v.getCandidateCount() == e.candidateCount()
                && v.isControlConnected() == e.controlConnected()
                && v.isControlEnabled() == e.controlEnabled()
                && v.isRawControlNonEmpty() == e.rawControlNonEmpty()
                && v.isAttachmentIndicatorPresent() == e.attachmentIndicatorPresent()
                && v.isRemoveIndicatorPresent() == e.removeIndicatorPresent()
                && v.isReplaceIndicatorPresent() == e.replaceIndicatorPresent()
                && v.isStatusIndicatorPresent() == e.statusIndicatorPresent()
                && v.isTypedFileStatePresent() == e.typedFileStatePresent()
                && v.isRequirementSatisfied() == e.requirementSatisfied()
                && v.getObservationDurationMs() == e.observationDurationMs();
    }

    private Response response(MaterialUploadRetentionVerification v) {
        return new Response(
                v.getId(),
                v.getResultId(),
                v.getAuthorizationId(),
                v.getProviderVerificationId(),
                v.getApplicationId(),
                v.getSessionId(),
                v.getSnapshotId(),
                v.getMaterialId(),
                v.getProvider(),
                v.getExternalId(),
                v.getOutcome().name(),
                v.getVerificationKey(),
                v.getObservedAt(),
                new Evidence(
                        v.getCandidateCount(),
                        v.isControlConnected(),
                        v.isControlEnabled(),
                        v.isRawControlNonEmpty(),
                        v.isAttachmentIndicatorPresent(),
                        v.isRemoveIndicatorPresent(),
                        v.isReplaceIndicatorPresent(),
                        v.isStatusIndicatorPresent(),
                        v.isTypedFileStatePresent(),
                        v.isRequirementSatisfied(),
                        v.getObservationDurationMs()),
                v.getCreatedAt());
    }

    private String summary(MaterialUploadRetentionVerification.Outcome value) {
        return switch (value) {
            case ATTACHED_VERIFIED -> "Attachment is currently verified.";
            case NOT_RETAINED -> "The provider currently shows no retained attachment.";
            case INDETERMINATE -> "Attachment retention is indeterminate.";
            case MISSING -> "The expected material control is unavailable.";
            case AMBIGUOUS -> "Multiple material controls prevent verification.";
        };
    }

    private static BusinessValidationException error(String message) {
        return new BusinessValidationException(message);
    }
}

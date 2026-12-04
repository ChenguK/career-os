package com.chengukargbo.careeros.preparation;

import static com.chengukargbo.careeros.preparation.MaterialUploadTriggerDiagnosticDtos.*;

import com.chengukargbo.careeros.common.exception.BusinessValidationException;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@Service
@Transactional
public class MaterialUploadTriggerDiagnosticService {
    private static final java.util.regex.Pattern SENSITIVE_FILENAME =
            java.util.regex.Pattern.compile(
                    "(?:^|/)(?!\\.)(?:[^/]+)\\.(?:pdf|docx?|txt|rtf|odt|jpe?g|png|gif|webp|heic|zip|tar|gz|tgz|rar|7z|csv|xlsx?)(?:$|/)",
                    java.util.regex.Pattern.CASE_INSENSITIVE);
    private final MaterialUploadResultRepository results;
    private final MaterialUploadAuthorizationRepository authorizations;
    private final MaterialUploadProviderVerificationRepository verifications;
    private final MaterialUploadTriggerDiagnosticRepository diagnostics;
    private final MaterialUploadProviderPolicyRegistry providerPolicies;

    public MaterialUploadTriggerDiagnosticService(
            MaterialUploadResultRepository results,
            MaterialUploadAuthorizationRepository authorizations,
            MaterialUploadProviderVerificationRepository verifications,
            MaterialUploadTriggerDiagnosticRepository diagnostics,
            MaterialUploadProviderPolicyRegistry providerPolicies) {
        this.results = results;
        this.authorizations = authorizations;
        this.verifications = verifications;
        this.diagnostics = diagnostics;
        this.providerPolicies = providerPolicies;
    }

    public Response record(Long applicationId, Long resultId, Request request) {
        var result =
                results.findById(resultId)
                        .orElseThrow(() -> error("Resume upload result not found"));
        var authorization =
                authorizations
                        .findById(result.getAuthorization().getId())
                        .orElseThrow(() -> error("Resume upload authorization not found"));
        var verification =
                verifications
                        .findByUploadResultId(resultId)
                        .orElseThrow(
                                () ->
                                        error(
                                                "Provider verification must exist before trigger diagnostics"));
        validateLineage(applicationId, result, authorization, verification);
        validateEvidence(authorization, request);
        var byKey = diagnostics.findByDiagnosticKey(request.diagnosticKey()).orElse(null);
        if (byKey != null) {
            if (!same(byKey, resultId, request)) {
                throw error("Trigger diagnostic idempotency conflict");
            }
            return response(byKey);
        }
        if (diagnostics.findByUploadResultId(resultId).isPresent()) {
            throw error("Resume upload result already has trigger diagnostics");
        }
        var transition = parse(request.controlTransition());
        return response(
                diagnostics.saveAndFlush(
                        new MaterialUploadTriggerDiagnostic(
                                result,
                                authorization,
                                verification,
                                request.diagnosticKey(),
                                request.observedAt(),
                                transition,
                                request.samples(),
                                request.events(),
                                request.mutationCandidates())));
    }

    @Transactional(readOnly = true)
    public Response get(Long applicationId, Long resultId) {
        var value =
                diagnostics
                        .findByUploadResultId(resultId)
                        .orElseThrow(() -> error("Resume upload trigger diagnostic not found"));
        if (!Objects.equals(value.getApplicationId(), applicationId)) {
            throw error("Trigger diagnostic application does not match");
        }
        return response(value);
    }

    @Transactional(readOnly = true)
    public Summary summary(Long applicationId, Long resultId) {
        var value = get(applicationId, resultId);
        long completed =
                value.mutationCandidates().stream()
                        .filter(item -> item.state().equals("COMPLETED"))
                        .count();
        long failed =
                value.mutationCandidates().stream()
                        .filter(item -> item.state().equals("FAILED"))
                        .count();
        long pending =
                value.mutationCandidates().stream()
                        .filter(item -> item.state().equals("STARTED"))
                        .count();
        return new Summary(
                value.id(),
                value.resultId(),
                value.controlTransition(),
                value.samples().size(),
                value.events().size(),
                value.mutationCandidates().size(),
                completed,
                failed,
                pending,
                value.observedAt());
    }

    private void validateLineage(
            Long applicationId,
            MaterialUploadResult result,
            MaterialUploadAuthorization authorization,
            MaterialUploadProviderVerification verification) {
        if (!Objects.equals(result.getApplicationId(), applicationId)
                || !Objects.equals(authorization.getApplicationId(), applicationId)
                || !Objects.equals(result.getAuthorization().getId(), authorization.getId())
                || !Objects.equals(result.getSessionId(), authorization.getSessionId())
                || !Objects.equals(result.getSnapshotId(), authorization.getSnapshotId())
                || !Objects.equals(result.getMaterialId(), authorization.getMaterialId())
                || !Objects.equals(result.getProvider(), authorization.getProvider())
                || !Objects.equals(result.getExternalId(), authorization.getExternalId())
                || !Objects.equals(verification.getResultId(), result.getId())
                || !Objects.equals(verification.getAuthorizationId(), authorization.getId())
                || !Objects.equals(verification.getApplicationId(), applicationId)
                || !Objects.equals(verification.getSessionId(), result.getSessionId())
                || !Objects.equals(verification.getSnapshotId(), result.getSnapshotId())
                || !Objects.equals(verification.getMaterialId(), result.getMaterialId())
                || !Objects.equals(verification.getProvider(), result.getProvider())
                || !Objects.equals(verification.getExternalId(), result.getExternalId())) {
            throw error("Resume upload trigger diagnostic lineage does not match");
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
            throw error("Resume upload result is not eligible for trigger diagnostics");
        }
    }

    private void validateEvidence(MaterialUploadAuthorization authorization, Request request) {
        ordered(request.samples().stream().map(Sample::sequence).toList(), "sample");
        ordered(request.events().stream().map(Event::sequence).toList(), "event");
        ordered(
                request.mutationCandidates().stream().map(MutationCandidate::sequence).toList(),
                "mutation candidate");
        for (var sample : request.samples()) {
            if (sample.replacementDetected()
                    != (sample.exactCandidateCount() == 1 && !sample.currentExactIsOriginal())) {
                throw error("Trigger diagnostic replacement evidence is inconsistent");
            }
            if (sample.ambiguityDetected() != (sample.exactCandidateCount() > 1)) {
                throw error("Trigger diagnostic ambiguity evidence is inconsistent");
            }
        }
        var transition = parse(request.controlTransition());
        boolean replaced = request.samples().stream().anyMatch(Sample::replacementDetected);
        boolean ambiguous = request.samples().stream().anyMatch(Sample::ambiguityDetected);
        var last = request.samples().get(request.samples().size() - 1);
        if (transition == MaterialUploadTriggerDiagnostic.Transition.CONTROL_STABLE
                && request.samples().stream()
                        .anyMatch(
                                sample ->
                                        !sample.originalConnected()
                                                || sample.exactCandidateCount() != 1
                                                || !sample.currentExactIsOriginal())) {
            throw error("Stable control evidence is inconsistent");
        }
        if (transition == MaterialUploadTriggerDiagnostic.Transition.CONTROL_REPLACED
                && !replaced) {
            throw error("Replacement evidence is missing");
        }
        if (transition == MaterialUploadTriggerDiagnostic.Transition.CONTROL_BECAME_AMBIGUOUS
                && !ambiguous) {
            throw error("Ambiguity evidence is missing");
        }
        if (transition
                        == MaterialUploadTriggerDiagnostic.Transition
                                .CONTROL_DISCONNECTED_NO_REPLACEMENT
                && (last.originalConnected() || last.exactCandidateCount() != 0)) {
            throw error("Disconnected control evidence is inconsistent");
        }
        var policy = providerPolicies.require(authorization.getProvider());
        for (var candidate : request.mutationCandidates()) {
            String host = candidate.host().toLowerCase(Locale.ROOT);
            if (candidate.pathname().contains("?")
                    || SENSITIVE_FILENAME.matcher(candidate.pathname()).find()) {
                throw error("Mutation candidate is outside the bounded privacy contract");
            }
            policy.validateMutationObservation(authorization, host, candidate.pathname());
            if (candidate.state().equals("STARTED") && candidate.status() != null) {
                throw error("Pending mutation candidate cannot have status");
            }
        }
    }

    private void ordered(List<Integer> values, String label) {
        for (int index = 0; index < values.size(); index++) {
            if (values.get(index) != index + 1) {
                throw error("Trigger diagnostic " + label + " sequence is invalid");
            }
        }
    }

    private MaterialUploadTriggerDiagnostic.Transition parse(String value) {
        try {
            return MaterialUploadTriggerDiagnostic.Transition.valueOf(value);
        } catch (IllegalArgumentException exception) {
            throw error("Unsupported control transition");
        }
    }

    private boolean same(MaterialUploadTriggerDiagnostic value, Long resultId, Request request) {
        return value.getResultId().equals(resultId)
                && value.getDiagnosticKey().equals(request.diagnosticKey())
                && value.getObservedAt().isEqual(request.observedAt())
                && value.getControlTransition().name().equals(request.controlTransition())
                && value.getSamples().stream()
                        .map(MaterialUploadTriggerSample::dto)
                        .toList()
                        .equals(request.samples())
                && value.getEvents().stream()
                        .map(MaterialUploadTriggerEvent::dto)
                        .toList()
                        .equals(request.events())
                && value.getMutationCandidates().stream()
                        .map(MaterialUploadMutationCandidate::dto)
                        .toList()
                        .equals(request.mutationCandidates());
    }

    private Response response(MaterialUploadTriggerDiagnostic value) {
        return new Response(
                value.getId(),
                value.getResultId(),
                value.getAuthorizationId(),
                value.getVerificationId(),
                value.getApplicationId(),
                value.getSessionId(),
                value.getSnapshotId(),
                value.getMaterialId(),
                value.getProvider(),
                value.getExternalId(),
                value.getDiagnosticKey(),
                value.getObservedAt(),
                value.getControlTransition().name(),
                value.getSamples().stream().map(MaterialUploadTriggerSample::dto).toList(),
                value.getEvents().stream().map(MaterialUploadTriggerEvent::dto).toList(),
                value.getMutationCandidates().stream()
                        .map(MaterialUploadMutationCandidate::dto)
                        .toList(),
                value.getCreatedAt());
    }

    private static BusinessValidationException error(String message) {
        return new BusinessValidationException(message);
    }
}

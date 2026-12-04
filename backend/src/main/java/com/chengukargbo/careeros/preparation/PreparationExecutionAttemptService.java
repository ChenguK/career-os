package com.chengukargbo.careeros.preparation;

import static com.chengukargbo.careeros.preparation.PreparationExecutionAttemptDtos.*;

import com.chengukargbo.careeros.preparation.PreparationApprovalService.ExecutionGateException;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.*;

@Service
@Transactional
public class PreparationExecutionAttemptService {
    private final PreparationExecutionAuthorizationRepository authorizations;
    private final PreparationExecutionAttemptRepository attempts;
    private final PreparationExecutionAttemptEventRepository events;
    private final PreparationApprovalRepository approvals;
    private final ApprovedFieldPlanRepository plans;

    PreparationExecutionAttemptService(
            PreparationExecutionAuthorizationRepository authorizations,
            PreparationExecutionAttemptRepository attempts,
            PreparationExecutionAttemptEventRepository events,
            PreparationApprovalRepository approvals,
            ApprovedFieldPlanRepository plans) {
        this.authorizations = authorizations;
        this.attempts = attempts;
        this.events = events;
        this.approvals = approvals;
        this.plans = plans;
    }

    public Response start(Long applicationId, Long authorizationId, StartRequest request) {
        PreparationExecutionAuthorization authorization =
                authorizations
                        .findForAttempt(authorizationId)
                        .orElseThrow(() -> error("EXECUTION_AUTHORIZATION_NOT_FOUND"));
        validateAuthorization(applicationId, authorization, request);
        PreparationExecutionAttempt existing =
                attempts.findByExecutionAuthorizationId(authorizationId).orElse(null);
        if (existing != null) {
            validateAttempt(existing, request);
            return response(existing);
        }
        PreparationApproval approval =
                approvals
                        .findById(request.preparationApprovalId())
                        .orElseThrow(() -> error("PREPARATION_APPROVAL_NOT_FOUND"));
        ApprovedFieldPlan plan =
                plans.findById(request.fieldPlanId())
                        .orElseThrow(() -> error("FIELD_PLAN_NOT_FOUND"));
        if (!approval.getApplication().getId().equals(applicationId)
                || !approval.getSession().getId().equals(request.sessionId())
                || !approval.getSnapshot().getId().equals(request.snapshotId())
                || !approval.getPlanHash().equals(request.planHash())
                || !plan.getSession().getId().equals(request.sessionId())) {
            throw error("EXECUTION_ATTEMPT_LINEAGE_MISMATCH");
        }
        PreparationExecutionAttempt attempt =
                attempts.saveAndFlush(
                        new PreparationExecutionAttempt(
                                applicationId,
                                request.sessionId(),
                                request.snapshotId(),
                                request.preparationApprovalId(),
                                authorizationId,
                                request.fieldPlanId(),
                                request.planHash(),
                                OffsetDateTime.now()));
        events.saveAndFlush(
                new PreparationExecutionAttemptEvent(
                        attempt,
                        PreparationExecutionAttemptEvent.Type.EXECUTION_STARTED,
                        OffsetDateTime.now(),
                        null));
        return response(attempt);
    }

    public Response stage(Long applicationId, Long authorizationId, Long attemptId, Stage stage) {
        PreparationExecutionAttempt attempt =
                requireAttempt(applicationId, authorizationId, attemptId);
        if (terminal(attempt) != null) {
            throw error("EXECUTION_ATTEMPT_TERMINAL");
        }
        PreparationExecutionAttemptEvent.Type type =
                PreparationExecutionAttemptEvent.Type.valueOf(stage.name());
        validateStageOrder(attempt, type);
        if (events.findByAttemptIdAndEventType(attemptId, type).isEmpty()) {
            events.saveAndFlush(
                    new PreparationExecutionAttemptEvent(
                            attempt, type, OffsetDateTime.now(), null));
        }
        return response(attempt);
    }

    public Response localStage(
            Long applicationId, Long authorizationId, Long attemptId, LocalStage stage) {
        PreparationExecutionAttempt attempt =
                requireAttempt(applicationId, authorizationId, attemptId);
        if (terminal(attempt) != null) {
            throw error("EXECUTION_ATTEMPT_TERMINAL");
        }
        boolean exists =
                events.findByAttemptIdOrderByOccurredAtAscIdAsc(attemptId).stream()
                        .anyMatch(
                                e ->
                                        e.getEventType()
                                                        == PreparationExecutionAttemptEvent.Type
                                                                .LOCAL_STAGE_ENTERED
                                                && e.getExecutionStage() == stage);
        if (!exists) {
            events.saveAndFlush(
                    new PreparationExecutionAttemptEvent(
                            attempt,
                            PreparationExecutionAttemptEvent.Type.LOCAL_STAGE_ENTERED,
                            OffsetDateTime.now(),
                            stage,
                            null));
        }
        return response(attempt);
    }

    public Response providerStarted(Long applicationId, Long authorizationId, Long attemptId) {
        PreparationExecutionAttempt attempt =
                requireAttempt(applicationId, authorizationId, attemptId);
        if (terminal(attempt) != null) {
            throw error("EXECUTION_ATTEMPT_TERMINAL");
        }
        var existing =
                events.findByAttemptIdAndEventType(
                                attemptId,
                                PreparationExecutionAttemptEvent.Type.PROVIDER_INTERACTION_STARTED)
                        .orElse(null);
        if (existing == null) {
            events.saveAndFlush(
                    new PreparationExecutionAttemptEvent(
                            attempt,
                            PreparationExecutionAttemptEvent.Type.PROVIDER_INTERACTION_STARTED,
                            OffsetDateTime.now(),
                            null));
        }
        return response(attempt);
    }

    public Response terminal(
            Long applicationId, Long authorizationId, Long attemptId, TerminalRequest request) {
        PreparationExecutionAttempt attempt =
                requireAttempt(applicationId, authorizationId, attemptId);
        boolean provider = providerEvent(attempt) != null;
        boolean contact =
                event(attempt, PreparationExecutionAttemptEvent.Type.PROVIDER_CONTACT_STARTED)
                        != null;
        boolean mutation =
                event(attempt, PreparationExecutionAttemptEvent.Type.PROVIDER_MUTATION_STARTED)
                        != null;
        if (request.status() == TerminalStatus.FAILED_LOCAL && (contact || mutation)) {
            throw error("PROVIDER_CONTACT_ALREADY_STARTED");
        }
        if (request.status() == TerminalStatus.FAILED_AFTER_CONTACT && (!contact || mutation)) {
            throw error("PROVIDER_CONTACT_EVIDENCE_INCONSISTENT");
        }
        if (request.status() == TerminalStatus.FAILED_AFTER_MUTATION && !mutation) {
            throw error("PROVIDER_MUTATION_NOT_STARTED");
        }
        if (request.status() == TerminalStatus.COMPLETED && !provider && !mutation) {
            throw error("PROVIDER_MUTATION_NOT_STARTED");
        }
        if (request.status() == TerminalStatus.FAILED_BEFORE_PROVIDER && provider) {
            throw error("PROVIDER_INTERACTION_ALREADY_STARTED");
        }
        if (request.status() == TerminalStatus.FAILED_AFTER_PROVIDER && !provider) {
            throw error("PROVIDER_INTERACTION_NOT_STARTED");
        }
        String classification = normalize(request.safeFailureClassification());
        if (classification != null && !classification.matches("^[A-Z][A-Z0-9_]{0,79}$")) {
            throw error("FAILURE_CLASSIFICATION_INVALID");
        }
        if (request.status() != TerminalStatus.COMPLETED && classification == null) {
            throw error("FAILURE_CLASSIFICATION_REQUIRED");
        }
        if (request.status() == TerminalStatus.COMPLETED && classification != null) {
            throw error("COMPLETED_ATTEMPT_CANNOT_HAVE_FAILURE");
        }
        PreparationExecutionAttemptEvent existing = terminal(attempt);
        if (existing != null) {
            if (!existing.getEventType().name().equals(request.status().name())
                    || !Objects.equals(existing.getSafeFailureClassification(), classification)) {
                throw error("EXECUTION_ATTEMPT_ALREADY_TERMINAL");
            }
            return response(attempt);
        }
        if (request.status() == TerminalStatus.FAILED_LOCAL
                || request.status() == TerminalStatus.FAILED_AFTER_CONTACT
                || request.status() == TerminalStatus.FAILED_AFTER_MUTATION) {
            String code = normalize(request.sanitizedErrorCode());
            if (request.failedStage() == null || code == null) {
                throw error("LOCAL_FAILURE_EVIDENCE_REQUIRED");
            }
            if (!code.matches("^[A-Z][A-Z0-9_]{0,79}$")) {
                throw error("INVALID_SANITIZED_ERROR_CODE");
            }
            events.saveAndFlush(
                    new PreparationExecutionAttemptEvent(
                            attempt,
                            PreparationExecutionAttemptEvent.Type.LOCAL_STAGE_FAILED,
                            OffsetDateTime.now(),
                            request.failedStage(),
                            code));
        } else if (request.failedStage() != null || request.sanitizedErrorCode() != null) {
            throw error("COMPLETED_LOCAL_FAILURE_FORBIDDEN");
        }
        events.saveAndFlush(
                new PreparationExecutionAttemptEvent(
                        attempt,
                        PreparationExecutionAttemptEvent.Type.valueOf(request.status().name()),
                        OffsetDateTime.now(),
                        classification));
        return response(attempt);
    }

    @Transactional(readOnly = true)
    public EvidenceResponse evidence(Long applicationId, Long authorizationId) {
        PreparationExecutionAuthorization authorization =
                authorizations
                        .findById(authorizationId)
                        .orElseThrow(() -> error("EXECUTION_AUTHORIZATION_NOT_FOUND"));
        if (!authorization.getApplicationId().equals(applicationId)) {
            throw error("EXECUTION_AUTHORIZATION_IDENTITY_MISMATCH");
        }
        PreparationExecutionAttempt attempt =
                attempts.findByExecutionAuthorizationId(authorizationId).orElse(null);
        boolean consumed = authorization.getBegunAt() != null;
        RecoveryEligibility eligibility;
        if (authorization.isLegacyExecutionEvidence() || authorization.isLegacyAuthorization()) {
            eligibility = RecoveryEligibility.NOT_RECOVERABLE_LEGACY_UNKNOWN;
        } else if (!consumed) {
            eligibility = RecoveryEligibility.NOT_RECOVERABLE_NOT_CONSUMED;
        } else if (attempt == null) {
            eligibility = RecoveryEligibility.RECOVERABLE_NO_WORKER_ATTEMPT;
        } else {
            eligibility = eligibility(attempt);
        }
        return new EvidenceResponse(
                authorizationId,
                consumed,
                authorization.isLegacyExecutionEvidence() || authorization.isLegacyAuthorization(),
                attempt == null ? null : attempt.getId(),
                eligibility,
                attempt == null ? null : response(attempt));
    }

    private void validateAuthorization(
            Long applicationId,
            PreparationExecutionAuthorization authorization,
            StartRequest request) {
        if (authorization.getResult() != PreparationExecutionAuthorization.Result.AUTHORIZED
                || authorization.getBegunAt() == null
                || authorization.isLegacyExecutionEvidence()
                || !authorization.getApplicationId().equals(applicationId)
                || !authorization.getSessionId().equals(request.sessionId())
                || !Objects.equals(
                        authorization.getAuthorizedApprovalId(), request.preparationApprovalId())
                || !authorization.getRequestedPlanHash().equals(request.planHash())) {
            throw error("EXECUTION_AUTHORIZATION_NOT_CONSUMED_CURRENT_CONTRACT");
        }
    }

    private void validateAttempt(PreparationExecutionAttempt attempt, StartRequest request) {
        if (!attempt.getSessionId().equals(request.sessionId())
                || !attempt.getSnapshotId().equals(request.snapshotId())
                || !attempt.getPreparationApprovalId().equals(request.preparationApprovalId())
                || !attempt.getFieldPlanId().equals(request.fieldPlanId())
                || !attempt.getPlanHash().equals(request.planHash())) {
            throw error("EXECUTION_ATTEMPT_LINEAGE_MISMATCH");
        }
    }

    private PreparationExecutionAttempt requireAttempt(
            Long app, Long authorization, Long attemptId) {
        PreparationExecutionAttempt attempt =
                attempts.findForUpdate(attemptId)
                        .orElseThrow(() -> error("EXECUTION_ATTEMPT_NOT_FOUND"));
        if (!attempt.getApplicationId().equals(app)
                || !attempt.getExecutionAuthorizationId().equals(authorization)) {
            throw error("EXECUTION_ATTEMPT_LINEAGE_MISMATCH");
        }
        return attempt;
    }

    private PreparationExecutionAttemptEvent providerEvent(PreparationExecutionAttempt attempt) {
        return events.findByAttemptIdAndEventType(
                        attempt.getId(),
                        PreparationExecutionAttemptEvent.Type.PROVIDER_INTERACTION_STARTED)
                .orElse(null);
    }

    private PreparationExecutionAttemptEvent event(
            PreparationExecutionAttempt attempt, PreparationExecutionAttemptEvent.Type type) {
        return events.findByAttemptIdAndEventType(attempt.getId(), type).orElse(null);
    }

    private void validateStageOrder(
            PreparationExecutionAttempt attempt, PreparationExecutionAttemptEvent.Type type) {
        if (type == PreparationExecutionAttemptEvent.Type.PROVIDER_CONTACT_STARTED
                && event(attempt, PreparationExecutionAttemptEvent.Type.BROWSER_STARTED) == null) {
            throw error("BROWSER_NOT_STARTED");
        }
        if ((type == PreparationExecutionAttemptEvent.Type.PROVIDER_MUTATION_STARTED
                        || type == PreparationExecutionAttemptEvent.Type.FIELD_INTERACTION_STARTED)
                && event(attempt, PreparationExecutionAttemptEvent.Type.PROVIDER_CONTACT_STARTED)
                        == null) {
            throw error("PROVIDER_CONTACT_NOT_STARTED");
        }
        if (type == PreparationExecutionAttemptEvent.Type.FIELD_PREPARATION_COMPLETED
                && event(attempt, PreparationExecutionAttemptEvent.Type.FIELD_INTERACTION_STARTED)
                        == null) {
            throw error("FIELD_INTERACTION_NOT_STARTED");
        }
        if (type == PreparationExecutionAttemptEvent.Type.MATERIAL_INTERACTION_STARTED
                && event(attempt, PreparationExecutionAttemptEvent.Type.FIELD_PREPARATION_COMPLETED)
                        == null) {
            throw error("FIELD_PREPARATION_NOT_COMPLETED");
        }
        if ((type == PreparationExecutionAttemptEvent.Type.MATERIAL_INTERACTION_COMPLETED
                        || type
                                == PreparationExecutionAttemptEvent.Type
                                        .PROVIDER_VERIFICATION_COMPLETED)
                && event(
                                attempt,
                                PreparationExecutionAttemptEvent.Type.MATERIAL_INTERACTION_STARTED)
                        == null) {
            throw error("MATERIAL_INTERACTION_NOT_STARTED");
        }
    }

    private PreparationExecutionAttemptEvent terminal(PreparationExecutionAttempt attempt) {
        return events.findByAttemptIdOrderByOccurredAtAscIdAsc(attempt.getId()).stream()
                .filter(
                        e ->
                                switch (e.getEventType()) {
                                    case EXECUTION_STARTED,
                                                    LOCAL_STAGE_ENTERED,
                                                    LOCAL_STAGE_FAILED,
                                                    BROWSER_STARTED,
                                                    PROVIDER_CONTACT_STARTED,
                                                    PROVIDER_MUTATION_STARTED,
                                                    FIELD_INTERACTION_STARTED,
                                                    FIELD_PREPARATION_COMPLETED,
                                                    MATERIAL_INTERACTION_STARTED,
                                                    MATERIAL_INTERACTION_COMPLETED,
                                                    PROVIDER_VERIFICATION_COMPLETED,
                                                    PROVIDER_INTERACTION_STARTED ->
                                            false;
                                    default -> true;
                                })
                .findFirst()
                .orElse(null);
    }

    private RecoveryEligibility eligibility(PreparationExecutionAttempt attempt) {
        var terminal = terminal(attempt);
        if (terminal != null) {
            return switch (terminal.getEventType()) {
                case FAILED_LOCAL, FAILED_BEFORE_PROVIDER ->
                        RecoveryEligibility.RECOVERABLE_FAILED_BEFORE_PROVIDER;
                case FAILED_AFTER_CONTACT ->
                        RecoveryEligibility.REQUIRES_RECONCILIATION_PROVIDER_CONTACT_NO_MUTATION;
                case FAILED_AFTER_MUTATION ->
                        RecoveryEligibility.NOT_RECOVERABLE_PROVIDER_MUTATION_STARTED;
                case COMPLETED -> RecoveryEligibility.NOT_RECOVERABLE_COMPLETED;
                case FAILED_AFTER_PROVIDER ->
                        RecoveryEligibility.NOT_RECOVERABLE_PROVIDER_INTERACTION_STARTED;
                default -> throw new IllegalStateException("Unexpected execution attempt event");
            };
        }
        if (event(attempt, PreparationExecutionAttemptEvent.Type.PROVIDER_MUTATION_STARTED)
                != null) {
            return RecoveryEligibility.NOT_RECOVERABLE_PROVIDER_MUTATION_STARTED;
        }
        if (event(attempt, PreparationExecutionAttemptEvent.Type.PROVIDER_CONTACT_STARTED)
                != null) {
            return RecoveryEligibility.REQUIRES_RECONCILIATION_PROVIDER_CONTACT_NO_MUTATION;
        }
        return providerEvent(attempt) != null
                ? RecoveryEligibility.NOT_RECOVERABLE_PROVIDER_INTERACTION_STARTED
                : RecoveryEligibility.NOT_RECOVERABLE_WORKER_IN_PROGRESS;
    }

    private Response response(PreparationExecutionAttempt attempt) {
        List<PreparationExecutionAttemptEvent> values =
                events.findByAttemptIdOrderByOccurredAtAscIdAsc(attempt.getId());
        var provider =
                values.stream()
                        .filter(
                                e ->
                                        e.getEventType()
                                                == PreparationExecutionAttemptEvent.Type
                                                        .PROVIDER_INTERACTION_STARTED)
                        .findFirst()
                        .orElse(null);
        Set<PreparationExecutionAttemptEvent.Type> stages =
                Set.of(
                        PreparationExecutionAttemptEvent.Type.EXECUTION_STARTED,
                        PreparationExecutionAttemptEvent.Type.BROWSER_STARTED,
                        PreparationExecutionAttemptEvent.Type.PROVIDER_CONTACT_STARTED,
                        PreparationExecutionAttemptEvent.Type.PROVIDER_MUTATION_STARTED,
                        PreparationExecutionAttemptEvent.Type.FIELD_INTERACTION_STARTED,
                        PreparationExecutionAttemptEvent.Type.FIELD_PREPARATION_COMPLETED,
                        PreparationExecutionAttemptEvent.Type.MATERIAL_INTERACTION_STARTED,
                        PreparationExecutionAttemptEvent.Type.MATERIAL_INTERACTION_COMPLETED,
                        PreparationExecutionAttemptEvent.Type.PROVIDER_VERIFICATION_COMPLETED,
                        PreparationExecutionAttemptEvent.Type.PROVIDER_INTERACTION_STARTED,
                        PreparationExecutionAttemptEvent.Type.LOCAL_STAGE_ENTERED,
                        PreparationExecutionAttemptEvent.Type.LOCAL_STAGE_FAILED);
        var terminal =
                values.stream()
                        .filter(e -> !stages.contains(e.getEventType()))
                        .findFirst()
                        .orElse(null);
        return new Response(
                attempt.getId(),
                attempt.getApplicationId(),
                attempt.getSessionId(),
                attempt.getSnapshotId(),
                attempt.getPreparationApprovalId(),
                attempt.getExecutionAuthorizationId(),
                attempt.getFieldPlanId(),
                attempt.getPlanHash(),
                attempt.getStartedAt(),
                time(values, PreparationExecutionAttemptEvent.Type.BROWSER_STARTED),
                time(values, PreparationExecutionAttemptEvent.Type.PROVIDER_CONTACT_STARTED),
                time(values, PreparationExecutionAttemptEvent.Type.PROVIDER_MUTATION_STARTED),
                time(values, PreparationExecutionAttemptEvent.Type.FIELD_INTERACTION_STARTED),
                provider == null ? null : provider.getOccurredAt(),
                terminal == null ? null : terminal.getOccurredAt(),
                terminal == null ? null : TerminalStatus.valueOf(terminal.getEventType().name()),
                terminal == null ? null : terminal.getSafeFailureClassification(),
                eligibility(attempt),
                values.stream()
                        .map(
                                e ->
                                        new Event(
                                                e.getEventType().name(),
                                                e.getOccurredAt(),
                                                e.getSafeFailureClassification(),
                                                e.getExecutionStage(),
                                                e.getSanitizedErrorCode()))
                        .toList());
    }

    private OffsetDateTime time(
            List<PreparationExecutionAttemptEvent> values,
            PreparationExecutionAttemptEvent.Type type) {
        return values.stream()
                .filter(e -> e.getEventType() == type)
                .map(PreparationExecutionAttemptEvent::getOccurredAt)
                .findFirst()
                .orElse(null);
    }

    private String normalize(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    private ExecutionGateException error(String reason) {
        return new ExecutionGateException(
                reason, "Preparation execution attempt evidence is unavailable or inconsistent");
    }
}

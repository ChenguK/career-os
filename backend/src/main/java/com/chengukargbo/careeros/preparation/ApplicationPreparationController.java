package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.preparation.PreparationDtos.*;

import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/applications/{applicationId}/preparation")
public class ApplicationPreparationController {
    private final ApplicationPreparationService service;
    private final PreparationExecutionService execution;
    private final PreparationExecutionAttemptService attempts;
    private final LegacyPreparationExecutionReconciliationService legacyReconciliations;
    private final HistoricalPreparationContinuationService historicalContinuation;

    public ApplicationPreparationController(
            ApplicationPreparationService service,
            PreparationExecutionService execution,
            PreparationExecutionAttemptService attempts,
            LegacyPreparationExecutionReconciliationService legacyReconciliations,
            HistoricalPreparationContinuationService historicalContinuation) {
        this.service = service;
        this.execution = execution;
        this.attempts = attempts;
        this.legacyReconciliations = legacyReconciliations;
        this.historicalContinuation = historicalContinuation;
    }

    @PostMapping("/initialize")
    Response initialize(@PathVariable Long applicationId) {
        return service.initialize(applicationId);
    }

    @PostMapping("/cancel")
    Response cancel(@PathVariable Long applicationId) {
        return service.cancel(applicationId);
    }

    @PostMapping("/retry")
    Response retry(
            @PathVariable Long applicationId,
            @RequestParam(defaultValue = "false") boolean observationOnly) {
        return observationOnly
                ? service.retryObservation(applicationId)
                : service.retry(applicationId);
    }

    @PostMapping("/resume")
    PreparationExecutionDtos.Contract resume(
            @PathVariable Long applicationId,
            @jakarta.validation.Valid @RequestBody PreparationExecutionDtos.ResumeRequest request) {
        return execution.authorize(applicationId, request);
    }

    @PostMapping("/execution-authorizations/{authorizationId}/begin")
    PreparationExecutionDtos.AuthorizationResponse begin(
            @PathVariable Long applicationId,
            @PathVariable Long authorizationId,
            @jakarta.validation.Valid @RequestBody PreparationExecutionDtos.BeginRequest request) {
        return execution.begin(applicationId, authorizationId, request);
    }

    @GetMapping("/execution-authorizations/{authorizationId}")
    PreparationExecutionDtos.AuthorizationResponse authorization(
            @PathVariable Long applicationId, @PathVariable Long authorizationId) {
        return execution.status(applicationId, authorizationId);
    }

    /** Worker-internal boundary. User-facing orchestration grants the bounded run; the worker owns these calls. */
    @PostMapping("/execution-authorizations/{authorizationId}/attempts")
    PreparationExecutionAttemptDtos.Response startAttempt(
            @PathVariable Long applicationId,
            @PathVariable Long authorizationId,
            @jakarta.validation.Valid @RequestBody
                    PreparationExecutionAttemptDtos.StartRequest request) {
        return attempts.start(applicationId, authorizationId, request);
    }

    @PostMapping("/execution-authorizations/{authorizationId}/attempts/{attemptId}/provider-start")
    PreparationExecutionAttemptDtos.Response providerStart(
            @PathVariable Long applicationId,
            @PathVariable Long authorizationId,
            @PathVariable Long attemptId) {
        return attempts.providerStarted(applicationId, authorizationId, attemptId);
    }

    @PostMapping("/execution-authorizations/{authorizationId}/attempts/{attemptId}/stages/{stage}")
    PreparationExecutionAttemptDtos.Response executionStage(
            @PathVariable Long applicationId,
            @PathVariable Long authorizationId,
            @PathVariable Long attemptId,
            @PathVariable PreparationExecutionAttemptDtos.Stage stage) {
        return attempts.stage(applicationId, authorizationId, attemptId, stage);
    }

    @PostMapping(
            "/execution-authorizations/{authorizationId}/attempts/{attemptId}/local-stages/{stage}")
    PreparationExecutionAttemptDtos.Response localStage(
            @PathVariable Long applicationId,
            @PathVariable Long authorizationId,
            @PathVariable Long attemptId,
            @PathVariable PreparationExecutionAttemptDtos.LocalStage stage) {
        return attempts.localStage(applicationId, authorizationId, attemptId, stage);
    }

    @PostMapping("/execution-authorizations/{authorizationId}/attempts/{attemptId}/terminal")
    PreparationExecutionAttemptDtos.Response terminalAttempt(
            @PathVariable Long applicationId,
            @PathVariable Long authorizationId,
            @PathVariable Long attemptId,
            @jakarta.validation.Valid @RequestBody
                    PreparationExecutionAttemptDtos.TerminalRequest request) {
        return attempts.terminal(applicationId, authorizationId, attemptId, request);
    }

    @GetMapping("/execution-authorizations/{authorizationId}/evidence")
    PreparationExecutionAttemptDtos.EvidenceResponse executionEvidence(
            @PathVariable Long applicationId, @PathVariable Long authorizationId) {
        return attempts.evidence(applicationId, authorizationId);
    }

    @GetMapping("/execution-authorizations/{authorizationId}/continuation-eligibility")
    HistoricalPreparationContinuationService.Response continuationEligibility(
            @PathVariable Long applicationId,
            @PathVariable Long authorizationId,
            @RequestParam HistoricalPreparationContinuationService.Operation operation) {
        return historicalContinuation.evaluate(applicationId, authorizationId, operation);
    }

    @PostMapping("/execution-authorizations/{authorizationId}/legacy-reconciliation")
    LegacyPreparationExecutionReconciliationDtos.Response reconcileLegacyExecution(
            @PathVariable Long applicationId,
            @PathVariable Long authorizationId,
            @jakarta.validation.Valid @RequestBody
                    LegacyPreparationExecutionReconciliationDtos.Request request) {
        return legacyReconciliations.reconcile(applicationId, authorizationId, request);
    }

    @GetMapping("/execution-authorizations/{authorizationId}/legacy-reconciliation")
    LegacyPreparationExecutionReconciliationDtos.Response legacyReconciliation(
            @PathVariable Long applicationId, @PathVariable Long authorizationId) {
        return legacyReconciliations.get(applicationId, authorizationId);
    }

    @GetMapping
    Response get(@PathVariable Long applicationId) {
        return service.get(applicationId);
    }

    @GetMapping("/events")
    List<Event> events(@PathVariable Long applicationId) {
        return service.events(applicationId);
    }
}

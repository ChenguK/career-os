package com.chengukargbo.careeros.humanreview;

import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/applications/{applicationId}/human-review/{taskId}/recovery")
public class HumanInterventionRecoveryController {
    public record Request(String idempotencyKey) {}

    public record Authorization(String authorizedBy) {}

    public record StartRequest(String idempotencyKey, String authorizedBy) {}

    private final HumanInterventionRecoveryService service;
    private final HumanInterventionRecoveryOrchestrator orchestrator;
    private final AcceptedAttachmentRecoveryService accepted;

    public HumanInterventionRecoveryController(
            HumanInterventionRecoveryService service,
            HumanInterventionRecoveryOrchestrator orchestrator,
            AcceptedAttachmentRecoveryService accepted) {
        this.service = service;
        this.orchestrator = orchestrator;
        this.accepted = accepted;
    }

    @PostMapping
    public HumanInterventionRecoveryService.Projection request(
            @PathVariable Long applicationId,
            @PathVariable Long taskId,
            @RequestBody(required = false) Request request) {
        return service.request(
                applicationId, taskId, request == null ? null : request.idempotencyKey());
    }

    @GetMapping("/{operationId}")
    public HumanInterventionRecoveryService.Projection get(
            @PathVariable Long applicationId,
            @PathVariable Long taskId,
            @PathVariable Long operationId) {
        return service.get(applicationId, taskId, operationId);
    }

    @PostMapping("/{operationId}/authorize")
    public HumanInterventionRecoveryService.Projection authorize(
            @PathVariable Long applicationId,
            @PathVariable Long taskId,
            @PathVariable Long operationId,
            @RequestBody Authorization request) {
        return service.authorize(applicationId, taskId, operationId, request.authorizedBy());
    }

    @PostMapping("/{operationId}/start")
    public HumanInterventionRecoveryService.Projection start(
            @PathVariable Long applicationId,
            @PathVariable Long taskId,
            @PathVariable Long operationId) {
        return service.start(applicationId, taskId, operationId);
    }

    @PostMapping("/start")
    public HumanInterventionRecoveryService.Projection startFromUserGesture(
            @PathVariable Long applicationId,
            @PathVariable Long taskId,
            @RequestBody StartRequest request) {
        var operation =
                service.startFromUserGesture(
                        applicationId, taskId, request.idempotencyKey(), request.authorizedBy());
        orchestrator.dispatch(applicationId, taskId, operation.operationId());
        return service.get(applicationId, taskId, operation.operationId());
    }

    @GetMapping("/qualification")
    public AcceptedAttachmentRecoveryService.Qualification qualification(
            @PathVariable Long applicationId, @PathVariable Long taskId) {
        return accepted.qualify(applicationId, taskId);
    }

    @PostMapping("/{operationId}/reconcile-expired-unused")
    public AcceptedAttachmentRecoveryService.Reconciliation reconcileExpiredUnused(
            @PathVariable Long applicationId,
            @PathVariable Long taskId,
            @PathVariable Long operationId) {
        return accepted.reconcileExpiredUnused(applicationId, taskId, operationId);
    }
}

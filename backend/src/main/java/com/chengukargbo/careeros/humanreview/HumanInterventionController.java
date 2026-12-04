package com.chengukargbo.careeros.humanreview;

import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/applications/{applicationId}/human-review/{taskId}/intervention")
public class HumanInterventionController {
    private final HumanInterventionService service;

    public HumanInterventionController(HumanInterventionService service) {
        this.service = service;
    }

    @GetMapping
    public HumanInterventionService.Decision decision(
            @PathVariable Long applicationId, @PathVariable Long taskId) {
        return service.decision(applicationId, taskId);
    }

    @PostMapping("/observed-browser")
    public HumanInterventionService.Decision observedBrowser(
            @PathVariable Long applicationId,
            @PathVariable Long taskId,
            @jakarta.validation.Valid @RequestBody HumanInterventionService.BrowserResult result) {
        return service.observedBrowser(applicationId, taskId, result);
    }

    @PostMapping("/start")
    public HumanInterventionService.Decision start(
            @PathVariable Long applicationId, @PathVariable Long taskId) {
        return service.start(applicationId, taskId);
    }

    @PostMapping("/return-channel-ready")
    public HumanInterventionService.Decision returnChannelReady(
            @PathVariable Long applicationId, @PathVariable Long taskId) {
        return service.returnChannelReady(applicationId, taskId);
    }

    @PostMapping("/continue")
    public HumanInterventionService.Decision continueControl(
            @PathVariable Long applicationId, @PathVariable Long taskId) {
        return service.continueControl(applicationId, taskId);
    }

    @PostMapping("/hand-back")
    public HumanInterventionService.Decision handBack(
            @PathVariable Long applicationId, @PathVariable Long taskId) {
        return service.handBack(applicationId, taskId);
    }

    @PostMapping("/recover")
    public HumanInterventionService.Decision recover(
            @PathVariable Long applicationId, @PathVariable Long taskId) {
        return service.recover(applicationId, taskId);
    }

    @PostMapping("/lifecycle-lost")
    public HumanInterventionService.Decision lifecycleLost(
            @PathVariable Long applicationId, @PathVariable Long taskId) {
        return service.lifecycleLost(applicationId, taskId, "OWNED_WORKER_EXITED");
    }

    @PostMapping("/reconcile-history")
    public HumanInterventionService.ReconciliationResult reconcile(
            @PathVariable Long applicationId,
            @PathVariable Long taskId,
            @RequestBody HumanInterventionService.ReconciliationRequest request) {
        if (!applicationId.equals(request.applicationId()) || !taskId.equals(request.taskId())) {
            throw new com.chengukargbo.careeros.common.exception.BusinessValidationException(
                    "Reconciliation path identity does not match request");
        }
        return service.reconcile(request);
    }
}

package com.chengukargbo.careeros.humanreview;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/human-intervention-recovery-dispatches")
class HumanInterventionRecoveryDispatchController {
    private final HumanInterventionRecoveryDispatchService service;

    HumanInterventionRecoveryDispatchController(HumanInterventionRecoveryDispatchService service) {
        this.service = service;
    }

    record Actor(String identity) {}

    record Acknowledge(String identity, String workerProtocolVersion) {}

    record Authority(Long restorationAuthorizationId, Long materialAuthorizationId) {}

    record Phase(String phase) {}

    record Evidence(Long resultId, Long verificationId, Long taskId) {}

    record Reconciliation(String reviewedBy, String evidenceSummary) {}

    record SuccessfulCompletion(
            Long dispatchAttemptId, Long lifecycleId, Long taskId, String reviewedBy) {}

    @GetMapping("/operations/{operationId}/decision")
    HumanInterventionRecoveryDispatchService.View decision(@PathVariable Long operationId) {
        return service.decide(operationId);
    }

    @PostMapping("/{dispatchId}/acknowledge")
    HumanInterventionRecoveryDispatchService.View acknowledge(
            @PathVariable UUID dispatchId, @RequestBody Acknowledge body) {
        return service.acknowledge(dispatchId, body.identity(), body.workerProtocolVersion());
    }

    @PostMapping("/{dispatchId}/heartbeat")
    HumanInterventionRecoveryDispatchService.View heartbeat(
            @PathVariable UUID dispatchId, @RequestBody Actor body) {
        return service.heartbeat(dispatchId, body.identity());
    }

    @PostMapping("/{dispatchId}/provider-interaction")
    HumanInterventionRecoveryDispatchService.View interaction(
            @PathVariable UUID dispatchId, @RequestBody Actor body) {
        return service.providerInteractionStarted(dispatchId, body.identity());
    }

    @PostMapping("/{dispatchId}/waiting-for-human")
    HumanInterventionRecoveryDispatchService.View waiting(
            @PathVariable UUID dispatchId, @RequestBody Actor body) {
        return service.waitingForHuman(dispatchId, body.identity());
    }

    @PostMapping("/{dispatchId}/complete")
    HumanInterventionRecoveryDispatchService.View complete(
            @PathVariable UUID dispatchId, @RequestBody Actor body) {
        return service.completeSuccessful(dispatchId, body.identity());
    }

    @PostMapping("/{dispatchId}/phase")
    HumanInterventionRecoveryDispatchService.View phase(
            @PathVariable UUID dispatchId, @RequestParam String identity, @RequestBody Phase body) {
        return service.phase(dispatchId, identity, body.phase());
    }

    @PostMapping("/{dispatchId}/authority-ownership")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void authority(@PathVariable UUID dispatchId, @RequestBody Authority body) {
        service.bindDownstreamAuthority(
                dispatchId, body.restorationAuthorizationId(), body.materialAuthorizationId());
    }

    @PostMapping("/{dispatchId}/evidence-ownership")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void evidence(@PathVariable UUID dispatchId, @RequestBody Evidence body) {
        service.bindPhaseEvidence(
                dispatchId, body.resultId(), body.verificationId(), body.taskId());
    }

    @PostMapping("/{dispatchId}/abandon-expired-pre-interaction")
    HumanInterventionRecoveryDispatchService.View abandon(
            @PathVariable UUID dispatchId, @RequestBody Reconciliation body) {
        return service.abandonExpiredBeforeInteraction(dispatchId, body.evidenceSummary());
    }

    @PostMapping("/operations/{operationId}/pre-schema75-reconciliation")
    void reconcile(@PathVariable Long operationId, @RequestBody Reconciliation body) {
        service.reconcilePreSchema75NoDispatch(
                operationId, body.reviewedBy(), body.evidenceSummary());
    }

    @PostMapping("/operations/{operationId}/successful-completion-reconciliation")
    HumanInterventionRecoveryDispatchService.View reconcileSuccess(
            @PathVariable Long operationId, @RequestBody SuccessfulCompletion body) {
        return service.reconcileSuccessfulCompletion(
                operationId,
                body.dispatchAttemptId(),
                body.lifecycleId(),
                body.taskId(),
                body.reviewedBy());
    }
}

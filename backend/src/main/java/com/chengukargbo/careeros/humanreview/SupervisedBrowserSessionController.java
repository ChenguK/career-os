package com.chengukargbo.careeros.humanreview;

import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class SupervisedBrowserSessionController {
    record Create(Long preparationSessionId) {}

    record State(String state) {}

    record Terminal(String state, String classification, String message) {}

    record Finalization(String state) {}

    record Command(Long applicationId, Long taskId) {}

    record Acknowledge(long commandVersion) {}

    private final SupervisedBrowserSessionService service;

    public SupervisedBrowserSessionController(SupervisedBrowserSessionService service) {
        this.service = service;
    }

    record ObservationAssistance(String kind, String interruption) {}

    @PostMapping(
            "/applications/{applicationId}/preparation/sessions/{preparationId}/inspection-assistance")
    public SupervisedBrowserSessionService.InspectionReview retainObservation(
            @PathVariable Long applicationId,
            @PathVariable Long preparationId,
            @RequestBody ObservationAssistance body) {
        return service.retainObservation(
                applicationId, preparationId, body.kind(), body.interruption());
    }

    @PostMapping(
            "/applications/{applicationId}/preparation/sessions/{preparationId}/inspection-assistance/{id}/complete")
    public SupervisedBrowserSessionService.View completeObservation(
            @PathVariable Long applicationId,
            @PathVariable Long preparationId,
            @PathVariable String id) {
        return service.completeObservation(id, applicationId, preparationId);
    }

    @PostMapping("/applications/{applicationId}/supervised-browser-sessions")
    @ResponseStatus(HttpStatus.CREATED)
    public SupervisedBrowserSessionService.View create(
            @PathVariable Long applicationId, @RequestBody Create body) {
        return service.create(applicationId, body.preparationSessionId());
    }

    @GetMapping("/applications/{applicationId}/supervised-browser-session")
    public ResponseEntity<SupervisedBrowserSessionService.View> active(
            @PathVariable Long applicationId) {
        var value = service.active(applicationId);
        return value == null ? ResponseEntity.noContent().build() : ResponseEntity.ok(value);
    }

    @GetMapping("/applications/{applicationId}/supervised-browser-session/latest")
    public ResponseEntity<SupervisedBrowserSessionService.View> latest(
            @PathVariable Long applicationId) {
        var value = service.latest(applicationId);
        return value == null ? ResponseEntity.noContent().build() : ResponseEntity.ok(value);
    }

    @GetMapping("/supervised-browser-sessions/{id}")
    public SupervisedBrowserSessionService.View get(@PathVariable String id) {
        return service.get(id);
    }

    record ControllerDecision(Long applicationId, boolean accepted) {}

    @PostMapping("/supervised-browser-sessions/{id}/controller/readiness")
    public SupervisedBrowserSessionService.ControllerReadiness readiness(
            @PathVariable String id, @RequestBody Command body) {
        return service.requireController(id, body.applicationId());
    }

    @PostMapping("/supervised-browser-sessions/{id}/controller/presence")
    public SupervisedBrowserSessionService.ControllerReadiness presence(
            @PathVariable String id, @RequestBody Command body) {
        return service.controllerPresence(id, body.applicationId());
    }

    @PostMapping("/supervised-browser-sessions/{id}/controller/absence")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void absence(@PathVariable String id, @RequestBody Command body) {
        service.controllerAbsent(id, body.applicationId());
    }

    @PostMapping("/supervised-browser-sessions/{id}/controller/decision")
    public SupervisedBrowserSessionService.ControllerReadiness decision(
            @PathVariable String id, @RequestBody ControllerDecision body) {
        return service.controllerDecision(id, body.applicationId(), body.accepted());
    }

    @GetMapping("/supervised-browser-sessions/{id}/controller")
    public SupervisedBrowserSessionService.ControllerReadiness controller(
            @PathVariable String id, @RequestParam Long applicationId) {
        return service.controllerStatus(id, applicationId);
    }

    @PostMapping("/supervised-browser-sessions/{id}/controller/claim")
    public SupervisedBrowserSessionService.ControllerReadiness claim(
            @PathVariable String id, @RequestBody Command body) {
        return service.claimControllerLaunch(id, body.applicationId());
    }

    @PostMapping("/supervised-browser-sessions/{id}/state")
    public SupervisedBrowserSessionService.View state(
            @PathVariable String id, @RequestBody State body) {
        return service.state(id, body.state());
    }

    @PostMapping("/supervised-browser-sessions/{id}/heartbeat")
    public SupervisedBrowserSessionService.View heartbeat(@PathVariable String id) {
        return service.heartbeat(id);
    }

    @PostMapping("/supervised-browser-sessions/{id}/terminal")
    public SupervisedBrowserSessionService.View terminal(
            @PathVariable String id, @RequestBody Terminal body) {
        return service.terminal(id, body.state(), body.classification(), body.message());
    }

    @PostMapping("/supervised-browser-sessions/{id}/finalization")
    public SupervisedBrowserSessionService.View finalization(
            @PathVariable String id, @RequestBody Finalization body) {
        return service.finalization(id, body.state());
    }

    @PostMapping("/supervised-browser-sessions/{id}/finalization-evidence")
    @ResponseStatus(HttpStatus.CREATED)
    public ProviderFinalizationObservation finalizationEvidence(
            @PathVariable String id,
            @RequestBody SupervisedBrowserSessionService.FinalizationEvidence body) {
        return service.finalizationEvidence(id, body);
    }

    @PostMapping("/supervised-browser-sessions/{id}/commands/{command}")
    public SupervisedBrowserSessionService.View command(
            @PathVariable String id, @PathVariable String command, @RequestBody Command body) {
        return service.command(
                id, command.toUpperCase().replace('-', '_'), body.applicationId(), body.taskId());
    }

    @PostMapping("/supervised-browser-sessions/{id}/acknowledge")
    public SupervisedBrowserSessionService.View acknowledge(
            @PathVariable String id, @RequestBody Acknowledge body) {
        return service.acknowledge(id, body.commandVersion());
    }
}

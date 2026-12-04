package com.chengukargbo.careeros.humanreview;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/applications/{applicationId}/human-finalization")
class HumanFinalizationController {
    private final HumanFinalizationService service;

    HumanFinalizationController(HumanFinalizationService service) {
        this.service = service;
    }

    record Outcome(String outcome, String comment) {}

    record Feedback(String comment) {}

    @PostMapping("/{id}/feedback")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void feedback(
            @PathVariable Long applicationId, @PathVariable Long id, @RequestBody Feedback body) {
        service.feedback(applicationId, id, body.comment());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    HumanFinalizationService.View create(
            @PathVariable Long applicationId,
            @RequestBody HumanFinalizationService.Request request) {
        return service.create(applicationId, request);
    }

    @GetMapping("/latest")
    HumanFinalizationService.View latest(@PathVariable Long applicationId) {
        return service.latest(applicationId);
    }

    @GetMapping("/applicant-entry")
    HumanFinalizationService.ApplicantEntry entry(@PathVariable Long applicationId) {
        return service.applicantEntry(applicationId);
    }

    @PostMapping("/applicant-entry")
    HumanFinalizationService.ApplicantContract start(
            @PathVariable Long applicationId, @RequestBody Consent body) {
        return service.startApplicantLed(applicationId, body.acknowledged());
    }

    @GetMapping("/applicant-entry/{sessionId}")
    HumanFinalizationService.ApplicantContract contract(
            @PathVariable Long applicationId, @PathVariable String sessionId) {
        return service.applicantContract(applicationId, sessionId);
    }

    @PostMapping("/{id}/observation")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void observation(
            @PathVariable Long applicationId,
            @PathVariable Long id,
            @RequestBody HumanFinalizationService.ManualObservation body) {
        service.applicantObservation(applicationId, id, body);
    }

    record HoldRequest(int hours) {}

    @GetMapping("/{id}/hold")
    HumanFinalizationService.Hold hold(@PathVariable Long applicationId, @PathVariable Long id) {
        return service.currentHold(applicationId, id);
    }

    @PostMapping("/{id}/hold")
    HumanFinalizationService.Hold hold(
            @PathVariable Long applicationId,
            @PathVariable Long id,
            @RequestBody HoldRequest request) {
        return service.hold(applicationId, id, request.hours());
    }

    @PostMapping("/{id}/prepare-retry")
    HumanFinalizationService.ApplicantContract retry(
            @PathVariable Long applicationId, @PathVariable Long id, @RequestBody Consent body) {
        return service.prepareRetry(applicationId, id, body.acknowledged());
    }

    record Consent(boolean acknowledged) {}

    @PostMapping("/{id}/consent")
    HumanFinalizationService.View consent(
            @PathVariable Long applicationId, @PathVariable Long id, @RequestBody Consent body) {
        return service.consent(applicationId, id, body.acknowledged());
    }

    @PostMapping("/{id}/outcome")
    HumanFinalizationService.View outcome(
            @PathVariable Long applicationId, @PathVariable Long id, @RequestBody Outcome body) {
        return service.outcome(applicationId, id, body.outcome(), body.comment());
    }

    @PostMapping("/{id}/browser-lost")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void lost(@PathVariable Long applicationId, @PathVariable Long id) {
        service.browserLost(applicationId, id);
    }
}

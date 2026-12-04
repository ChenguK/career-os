package com.chengukargbo.careeros.humanreview;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/applications/{applicationId}/human-provider-input")
public class HumanProviderInputController {
    public record CompleteRequest(String validationOutcome, String completionDisposition) {}

    public record HandBackIntent(String completionDisposition) {}

    public record ContinuationRequest(String state, String classification, String nextBoundary) {}

    private final HumanProviderInputService service;

    HumanProviderInputController(HumanProviderInputService service) {
        this.service = service;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    HumanProviderInputService.View create(
            @PathVariable Long applicationId,
            @RequestBody HumanProviderInputService.Request request) {
        return service.create(applicationId, request);
    }

    @PostMapping("/{id}/return-channel-ready")
    HumanProviderInputService.View ready(@PathVariable Long applicationId, @PathVariable Long id) {
        return service.returnChannelReady(applicationId, id);
    }

    @PostMapping("/{id}/hand-back-intent")
    HumanProviderInputService.View intent(
            @PathVariable Long applicationId,
            @PathVariable Long id,
            @RequestBody HandBackIntent request) {
        return service.handBackIntent(applicationId, id, request.completionDisposition());
    }

    @PostMapping("/tasks/{taskId}/hand-back-intent")
    HumanProviderInputService.View taskIntent(
            @PathVariable Long applicationId,
            @PathVariable Long taskId,
            @RequestBody HandBackIntent request) {
        return service.handBackIntentForTask(
                applicationId, taskId, request.completionDisposition());
    }

    @PostMapping("/{id}/complete")
    HumanProviderInputService.View complete(
            @PathVariable Long applicationId,
            @PathVariable Long id,
            @RequestBody CompleteRequest request) {
        return service.complete(
                applicationId, id, request.validationOutcome(), request.completionDisposition());
    }

    @PostMapping("/{id}/continuation")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void continuation(
            @PathVariable Long applicationId,
            @PathVariable Long id,
            @RequestBody ContinuationRequest request) {
        service.continuation(
                applicationId,
                id,
                request.state(),
                request.classification(),
                request.nextBoundary());
    }
}

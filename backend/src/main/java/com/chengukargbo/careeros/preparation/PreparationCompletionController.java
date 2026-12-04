package com.chengukargbo.careeros.preparation;

import jakarta.validation.Valid;

import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping(
        "/api/applications/{applicationId}/preparation/sessions/{sessionId}/field-plan/{planId}/completion")
public class PreparationCompletionController {
    private final PreparationCompletionService service;

    public PreparationCompletionController(PreparationCompletionService service) {
        this.service = service;
    }

    @PostMapping
    PreparationCompletionDtos.Response complete(
            @PathVariable Long applicationId,
            @PathVariable Long sessionId,
            @PathVariable Long planId,
            @Valid @RequestBody PreparationCompletionDtos.CompleteRequest request) {
        return service.complete(applicationId, sessionId, planId, request);
    }

    @GetMapping
    PreparationCompletionDtos.Response get(
            @PathVariable Long applicationId,
            @PathVariable Long sessionId,
            @PathVariable Long planId) {
        return service.get(applicationId, sessionId, planId);
    }
}

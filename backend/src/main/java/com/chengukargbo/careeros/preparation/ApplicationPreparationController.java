package com.chengukargbo.careeros.preparation;

import java.util.List;

import org.springframework.web.bind.annotation.*;

import com.chengukargbo.careeros.preparation.PreparationDtos.*;

@RestController
@RequestMapping("/api/applications/{applicationId}/preparation")
public class ApplicationPreparationController {
    private final ApplicationPreparationService service;
    private final PreparationExecutionService execution;

    public ApplicationPreparationController(ApplicationPreparationService service,PreparationExecutionService execution) {
        this.service = service;
        this.execution=execution;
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
    Response retry(@PathVariable Long applicationId) {
        return service.retry(applicationId);
    }

    @PostMapping("/resume")
    PreparationExecutionDtos.Contract resume(@PathVariable Long applicationId,
        @jakarta.validation.Valid @RequestBody PreparationExecutionDtos.ResumeRequest request) {
        return execution.authorize(applicationId,request);
    }

    @PostMapping("/execution-authorizations/{authorizationId}/begin")
    PreparationExecutionDtos.AuthorizationResponse begin(@PathVariable Long applicationId,
        @PathVariable Long authorizationId,
        @jakarta.validation.Valid @RequestBody PreparationExecutionDtos.BeginRequest request) {
        return execution.begin(applicationId, authorizationId, request);
    }

    @GetMapping("/execution-authorizations/{authorizationId}")
    PreparationExecutionDtos.AuthorizationResponse authorization(@PathVariable Long applicationId,
        @PathVariable Long authorizationId) {
        return execution.status(applicationId, authorizationId);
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

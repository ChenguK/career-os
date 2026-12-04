package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.applications.lock.ApplicationLockGuard;

import jakarta.validation.Valid;

import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping(
        "/api/applications/{applicationId}/preparation/sessions/{sessionId}/observation-diagnostics")
public class ObservationDiagnosticController {
    private final ObservationDiagnosticService service;
    private final ApplicationLockGuard locks;

    public ObservationDiagnosticController(
            ObservationDiagnosticService service, ApplicationLockGuard locks) {
        this.service = service;
        this.locks = locks;
    }

    @PostMapping("/progress")
    @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
    void progress(
            @PathVariable Long applicationId,
            @PathVariable Long sessionId,
            @Valid @RequestBody ObservationDiagnosticDtos.Request request) {
        locks.requireLiveInteraction(applicationId);
        service.progress(applicationId, sessionId, request.evidence());
    }

    @PostMapping("/failure")
    @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
    void failure(
            @PathVariable Long applicationId,
            @PathVariable Long sessionId,
            @Valid @RequestBody ObservationDiagnosticDtos.Request request) {
        service.failure(applicationId, sessionId, request.evidence());
    }

    @GetMapping
    List<Map<String, Object>> read(@PathVariable Long applicationId, @PathVariable Long sessionId) {
        return service.read(applicationId, sessionId);
    }
}

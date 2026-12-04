package com.chengukargbo.careeros.preparation;

import jakarta.validation.Valid;

import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping(
        "/api/applications/{applicationId}/manual-review/resume-upload-results/{resultId}/trigger-diagnostic")
public class MaterialUploadTriggerDiagnosticController {
    private final MaterialUploadTriggerDiagnosticService service;

    public MaterialUploadTriggerDiagnosticController(
            MaterialUploadTriggerDiagnosticService service) {
        this.service = service;
    }

    @PostMapping
    MaterialUploadTriggerDiagnosticDtos.Response record(
            @PathVariable Long applicationId,
            @PathVariable Long resultId,
            @Valid @RequestBody MaterialUploadTriggerDiagnosticDtos.Request request) {
        return service.record(applicationId, resultId, request);
    }

    @GetMapping
    MaterialUploadTriggerDiagnosticDtos.Response get(
            @PathVariable Long applicationId, @PathVariable Long resultId) {
        return service.get(applicationId, resultId);
    }

    @GetMapping("/summary")
    MaterialUploadTriggerDiagnosticDtos.Summary summary(
            @PathVariable Long applicationId, @PathVariable Long resultId) {
        return service.summary(applicationId, resultId);
    }
}

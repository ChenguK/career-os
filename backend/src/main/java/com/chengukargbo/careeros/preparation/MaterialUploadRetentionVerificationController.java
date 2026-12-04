package com.chengukargbo.careeros.preparation;

import jakarta.validation.Valid;

import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping(
        "/api/applications/{applicationId}/manual-review/material-upload-results/{resultId}")
public class MaterialUploadRetentionVerificationController {
    private final MaterialUploadRetentionVerificationService service;

    MaterialUploadRetentionVerificationController(
            MaterialUploadRetentionVerificationService service) {
        this.service = service;
    }

    @PostMapping("/retention-verifications")
    MaterialUploadRetentionVerificationDtos.Response record(
            @PathVariable Long applicationId,
            @PathVariable Long resultId,
            @Valid @RequestBody MaterialUploadRetentionVerificationDtos.Request request) {
        return service.record(applicationId, resultId, request);
    }

    @GetMapping("/retention-status")
    MaterialUploadRetentionVerificationDtos.Status status(
            @PathVariable Long applicationId, @PathVariable Long resultId) {
        return service.status(applicationId, resultId);
    }

    @GetMapping("/retention-contract")
    MaterialUploadRetentionVerificationDtos.Contract contract(
            @PathVariable Long applicationId, @PathVariable Long resultId) {
        return service.contract(applicationId, resultId);
    }
}

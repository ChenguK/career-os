package com.chengukargbo.careeros.preparation;

import jakarta.validation.Valid;

import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping({
    "/api/applications/{applicationId}/manual-review/resume-upload-authorizations/{authorizationId}",
    "/api/applications/{applicationId}/manual-review/material-upload-authorizations/{authorizationId}"
})
public class ResumeUploadExecutionController {
    private final ResumeUploadExecutionService service;

    public ResumeUploadExecutionController(ResumeUploadExecutionService service) {
        this.service = service;
    }

    @PostMapping("/execution-contract")
    ResumeUploadExecutionDtos.Contract contract(
            @PathVariable Long applicationId,
            @PathVariable Long authorizationId,
            @Valid @RequestBody ResumeUploadExecutionDtos.ContractRequest request) {
        return service.contract(applicationId, authorizationId, request);
    }

    @GetMapping("/material")
    ResponseEntity<byte[]> material(
            @PathVariable Long applicationId,
            @PathVariable Long authorizationId,
            @RequestHeader("X-CareerOS-Material-Capability") String capability) {
        var value = service.bytes(applicationId, authorizationId, capability);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(value.contentType()))
                .header(
                        HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"" + value.filename() + "\"")
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(value.bytes());
    }

    @PostMapping("/interaction")
    ResponseEntity<Void> begin(
            @PathVariable Long applicationId,
            @PathVariable Long authorizationId,
            @Valid @RequestBody ResumeUploadExecutionDtos.ContractRequest request) {
        service.beginInteraction(applicationId, authorizationId, request);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/result")
    ResumeUploadExecutionDtos.ResultResponse result(
            @PathVariable Long applicationId,
            @PathVariable Long authorizationId,
            @Valid @RequestBody ResumeUploadExecutionDtos.ResultRequest request) {
        return service.record(applicationId, authorizationId, request);
    }
}

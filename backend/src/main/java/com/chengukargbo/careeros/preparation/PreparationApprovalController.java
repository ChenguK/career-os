package com.chengukargbo.careeros.preparation;

import jakarta.validation.Valid;

import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/applications/{applicationId}/automation/preparation-approval")
public class PreparationApprovalController {
    private final PreparationApprovalService service;

    public PreparationApprovalController(PreparationApprovalService service) {
        this.service = service;
    }

    @GetMapping
    PreparationApprovalDtos.Response get(@PathVariable Long applicationId) {
        return service.status(applicationId);
    }

    @PostMapping
    PreparationApprovalDtos.Response approve(
            @PathVariable Long applicationId,
            @Valid @RequestBody PreparationApprovalDtos.ApproveRequest request) {
        return service.approve(applicationId, request);
    }

    @PostMapping("/revoke")
    PreparationApprovalDtos.Response revoke(@PathVariable Long applicationId) {
        return service.revoke(applicationId);
    }
}

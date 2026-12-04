package com.chengukargbo.careeros.preparation;

import jakarta.validation.Valid;

import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/applications/{applicationId}/material-verification-recovery-assessments")
class MaterialVerificationRecoveryController {
    private final MaterialVerificationRecoveryAssessmentService service;

    MaterialVerificationRecoveryController(MaterialVerificationRecoveryAssessmentService service) {
        this.service = service;
    }

    @PostMapping("/reconcile")
    MaterialVerificationRecoveryDtos.Response reconcile(
            @PathVariable Long applicationId,
            @Valid @RequestBody MaterialVerificationRecoveryDtos.ReconcileRequest request) {
        return service.reconcile(applicationId, request);
    }
}

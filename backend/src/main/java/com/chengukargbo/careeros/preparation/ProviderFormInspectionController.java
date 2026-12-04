package com.chengukargbo.careeros.preparation;

import static com.chengukargbo.careeros.preparation.ProviderFormDtos.*;

import jakarta.validation.Valid;

import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping("/api/applications/{applicationId}/provider-form")
public class ProviderFormInspectionController {
    private final ProviderFormInspectionService inspections;
    private final ProviderFormSafetyService safety;

    ProviderFormInspectionController(
            ProviderFormInspectionService inspections, ProviderFormSafetyService safety) {
        this.inspections = inspections;
        this.safety = safety;
    }

    @GetMapping("/operations/{operationId}")
    View view(@PathVariable Long applicationId, @PathVariable UUID operationId) {
        return inspections.view(applicationId, operationId);
    }

    @PostMapping("/operations/{operationId}/inspections")
    View authorize(
            @PathVariable Long applicationId,
            @PathVariable UUID operationId,
            @Valid @RequestBody Consent consent) {
        return inspections.authorize(applicationId, operationId, consent);
    }

    @PostMapping("/inspections/{inspectionId}/claim")
    Contract claim(
            @PathVariable Long applicationId,
            @PathVariable UUID inspectionId,
            @Valid @RequestBody Claim request) {
        return inspections.claim(applicationId, inspectionId, request);
    }

    @PostMapping("/inspections/{inspectionId}/retained-review")
    com.chengukargbo.careeros.humanreview.SupervisedBrowserSessionService.InspectionReview retain(
            @PathVariable Long applicationId,
            @PathVariable UUID inspectionId,
            @Valid @RequestBody Claim request) {
        return inspections.retainReview(applicationId, inspectionId, request);
    }

    @PostMapping("/inspections/{inspectionId}/result")
    View result(
            @PathVariable Long applicationId,
            @PathVariable UUID inspectionId,
            @Valid @RequestBody Result request) {
        return inspections.complete(applicationId, inspectionId, request);
    }

    @PostMapping("/operations/{operationId}/recovery")
    View recover(
            @PathVariable Long applicationId,
            @PathVariable UUID operationId,
            @Valid @RequestBody Acknowledge request) {
        return inspections.acknowledgeRecovery(applicationId, operationId, request);
    }

    @PostMapping("/operations/{operationId}/review-changes")
    View review(
            @PathVariable Long applicationId,
            @PathVariable UUID operationId,
            @Valid @RequestBody Acknowledge request) {
        return inspections.reviewChanges(applicationId, operationId, request);
    }

    @PostMapping("/operations/{operationId}/safety-declaration")
    @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
    void declare(
            @PathVariable Long applicationId,
            @PathVariable UUID operationId,
            @Valid @RequestBody SafetyDeclaration request) {
        safety.declare(applicationId, operationId, request);
    }

    @PostMapping("/operations/{operationId}/diagnostics")
    @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
    void record(
            @PathVariable Long applicationId,
            @PathVariable UUID operationId,
            @Valid @RequestBody ExecutionDiagnostic request) {
        safety.recordExecution(applicationId, operationId, request);
    }

    /** Developer evidence, deliberately absent from the normal controller payload. */
    @GetMapping("/operations/{operationId}/diagnostics")
    List<Map<String, Object>> diagnostics(
            @PathVariable Long applicationId, @PathVariable UUID operationId) {
        return safety.diagnostics(applicationId, operationId);
    }
}

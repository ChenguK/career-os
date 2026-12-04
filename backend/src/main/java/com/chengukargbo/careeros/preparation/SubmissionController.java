package com.chengukargbo.careeros.preparation;

import static com.chengukargbo.careeros.preparation.SubmissionDtos.*;

import jakarta.validation.Valid;

import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/applications/{applicationId}/submission")
public class SubmissionController {
    private final SubmissionService service;
    private final SupervisedSubmissionLaunchService launcher;

    public SubmissionController(
            SubmissionService service, SupervisedSubmissionLaunchService launcher) {
        this.service = service;
        this.launcher = launcher;
    }

    @GetMapping("/readiness")
    Readiness readiness(@PathVariable Long applicationId) {
        return service.readiness(applicationId);
    }

    @PostMapping("/authorizations")
    AuthorizationResponse authorize(
            @PathVariable Long applicationId, @Valid @RequestBody AuthorizeRequest request) {
        var value = service.authorize(applicationId, request);
        try {
            launcher.launch(applicationId, value.authorizationId());
            return value;
        } catch (RuntimeException failure) {
            service.revoke(
                    applicationId, value.authorizationId(), new RevokeRequest(value.sessionId()));
            throw failure;
        }
    }

    @PostMapping("/authorizations/{authorizationId}/execution-contract")
    ExecutionContract contract(
            @PathVariable Long applicationId, @PathVariable Long authorizationId) {
        return service.contract(applicationId, authorizationId);
    }

    @PostMapping("/authorizations/{authorizationId}/begin")
    void begin(
            @PathVariable Long applicationId,
            @PathVariable Long authorizationId,
            @Valid @RequestBody InteractionRequest request) {
        service.beginInteraction(applicationId, authorizationId, request);
    }

    @PostMapping("/authorizations/{authorizationId}/revoke")
    AuthorizationResponse revoke(
            @PathVariable Long applicationId,
            @PathVariable Long authorizationId,
            @Valid @RequestBody RevokeRequest request) {
        return service.revoke(applicationId, authorizationId, request);
    }

    @PostMapping("/authorizations/{authorizationId}/result")
    ResultResponse result(
            @PathVariable Long applicationId,
            @PathVariable Long authorizationId,
            @Valid @RequestBody ResultRequest request) {
        return service.record(applicationId, authorizationId, request);
    }

    @PostMapping("/results/{resultId}/verification")
    VerificationResponse verify(
            @PathVariable Long applicationId,
            @PathVariable Long resultId,
            @Valid @RequestBody VerificationRequest request) {
        return service.verify(applicationId, resultId, request);
    }
}

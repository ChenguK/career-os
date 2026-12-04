package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.applications.lock.ApplicationLockGuard;
import com.chengukargbo.careeros.preparation.ProviderDiscoveryDtos.*;

import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/applications/{applicationId}/provider-discovery-authorizations")
class ProviderDiscoveryAuthorityController {
    private final ProviderDiscoveryAuthorityService service;
    private final ApplicationLockGuard locks;

    ProviderDiscoveryAuthorityController(
            ProviderDiscoveryAuthorityService service, ApplicationLockGuard locks) {
        this.service = service;
        this.locks = locks;
    }

    @PostMapping
    View authorize(@PathVariable Long applicationId, @RequestBody AuthorizeRequest body) {
        locks.requireLiveInteraction(applicationId);
        return service.authorize(applicationId, body);
    }

    @PostMapping("/{id}/begin")
    View begin(@PathVariable Long applicationId, @PathVariable Long id) {
        locks.requireLiveInteraction(applicationId);
        var view = service.get(id);
        if (!view.applicationId().equals(applicationId)) {
            throw new com.chengukargbo.careeros.common.exception.BusinessValidationException(
                    "Discovery authority does not belong to this application");
        }
        return service.begin(id);
    }

    @PostMapping("/{id}/complete")
    View complete(
            @PathVariable Long applicationId,
            @PathVariable Long id,
            @RequestBody CompleteRequest body) {
        locks.requireLiveInteraction(applicationId);
        var view = service.get(id);
        if (!view.applicationId().equals(applicationId)) {
            throw new com.chengukargbo.careeros.common.exception.BusinessValidationException(
                    "Discovery authority does not belong to this application");
        }
        return service.complete(id, body);
    }

    @PostMapping("/{id}/fail")
    View fail(
            @PathVariable Long applicationId,
            @PathVariable Long id,
            @RequestBody FailRequest body) {
        locks.requireLiveInteraction(applicationId);
        var view = service.get(id);
        if (!view.applicationId().equals(applicationId)) {
            throw new com.chengukargbo.careeros.common.exception.BusinessValidationException(
                    "Discovery authority does not belong to this application");
        }
        return service.fail(
                id,
                body.failureCode(),
                body.structuralEvidenceJson(),
                body.structuralMutationRetained());
    }

    @GetMapping("/{id}")
    View get(@PathVariable Long applicationId, @PathVariable Long id) {
        var view = service.get(id);
        if (!view.applicationId().equals(applicationId)) {
            throw new com.chengukargbo.careeros.common.exception.BusinessValidationException(
                    "Discovery authority does not belong to this application");
        }
        return view;
    }
}

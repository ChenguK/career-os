package com.chengukargbo.careeros.preparation;

import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/applications/{applicationId}/preparation/applicant-facts")
public class ApplicantFactResolutionController {
    private final ApplicantFactResolutionService service;

    public ApplicantFactResolutionController(ApplicantFactResolutionService service) {
        this.service = service;
    }

    @PostMapping("/reconcile")
    public List<ApplicantFactResolutionService.Resolution> reconcile(
            @PathVariable Long applicationId) {
        service.reconcile(applicationId);
        return service.get(applicationId);
    }

    @GetMapping
    public List<ApplicantFactResolutionService.Resolution> get(@PathVariable Long applicationId) {
        return service.get(applicationId);
    }
}

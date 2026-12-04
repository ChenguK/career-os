package com.chengukargbo.careeros.preparation;

import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/applications/{applicationId}/resume-selection")
public class ApplicationResumeSelectionController {
    private final ApplicationResumeSelectionService service;

    public ApplicationResumeSelectionController(ApplicationResumeSelectionService service) {
        this.service = service;
    }

    @GetMapping
    public ApplicationResumeSelectionService.Packet current(@PathVariable Long applicationId) {
        return service.current(applicationId);
    }

    @PostMapping("/resolve")
    public ApplicationResumeSelectionService.Packet resolve(@PathVariable Long applicationId) {
        return service.resolve(applicationId);
    }

    @PostMapping
    public ApplicationResumeSelectionService.Packet select(
            @PathVariable Long applicationId,
            @RequestBody ApplicationResumeSelectionService.Select request) {
        return service.select(applicationId, request);
    }
}

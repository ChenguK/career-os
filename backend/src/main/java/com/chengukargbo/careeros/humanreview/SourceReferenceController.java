package com.chengukargbo.careeros.humanreview;

import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/applications/{applicationId}/human-review/{taskId}/source-references")
public class SourceReferenceController {
    private final SourceReferenceService service;

    public SourceReferenceController(SourceReferenceService service) {
        this.service = service;
    }

    @GetMapping
    public SourceReferenceService.Packet get(
            @PathVariable Long applicationId, @PathVariable Long taskId) {
        return service.get(applicationId, taskId);
    }
}

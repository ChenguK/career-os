package com.chengukargbo.careeros.applications.timeline;

import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/applications/{applicationId}/timeline")
public class ApplicationHistoryProjectionController {
    private final ApplicationHistoryProjectionService service;

    public ApplicationHistoryProjectionController(ApplicationHistoryProjectionService service) {
        this.service = service;
    }

    @GetMapping
    public List<ApplicationHistoryItem> get(@PathVariable Long applicationId) {
        return service.project(applicationId);
    }
}

package com.chengukargbo.careeros.preparation;

import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/applications/{applicationId}/preparation/local-plan")
public class LocalPreparationPlanningController {
    private final LocalPreparationPlanningService service;

    public LocalPreparationPlanningController(LocalPreparationPlanningService s) {
        service = s;
    }

    @PostMapping
    public LocalPreparationPlanningService.Result build(
            @PathVariable Long applicationId,
            @RequestBody LocalPreparationPlanningService.Request request) {
        return service.build(applicationId, request);
    }
}

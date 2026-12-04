package com.chengukargbo.careeros.preparation;

import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/applications/{applicationId}/automation/preparation-plan")
public class AtsPreparationPlanController {
    private final AtsPreparationPlanService service;

    public AtsPreparationPlanController(AtsPreparationPlanService service) {
        this.service = service;
    }

    @GetMapping
    AtsPreparationPlanDtos.Response get(@PathVariable Long applicationId) {
        return service.get(applicationId);
    }
}

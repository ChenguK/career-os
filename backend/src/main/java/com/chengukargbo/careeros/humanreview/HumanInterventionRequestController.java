package com.chengukargbo.careeros.humanreview;

import com.chengukargbo.careeros.handoff.HumanActionRequest.Category;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/applications/{applicationId}/human-interventions")
public class HumanInterventionRequestController {
    public record Request(
            Long preparationSessionId,
            String supervisedBrowserSessionId,
            String category,
            String explanation,
            String externalControlId,
            String boundaryKey,
            java.util.UUID recoveryDispatchId) {}

    private final HumanInterventionService service;
    private final HumanInterventionRecoveryDispatchService dispatches;

    public HumanInterventionRequestController(
            HumanInterventionService service, HumanInterventionRecoveryDispatchService dispatches) {
        this.service = service;
        this.dispatches = dispatches;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public HumanReviewTask request(@PathVariable Long applicationId, @RequestBody Request body) {
        var task =
                service.request(
                        applicationId,
                        body.preparationSessionId(),
                        body.supervisedBrowserSessionId(),
                        Category.valueOf(body.category()),
                        body.explanation(),
                        body.externalControlId(),
                        body.boundaryKey());
        if (body.recoveryDispatchId() != null) {
            dispatches.bindReplacementHumanTask(body.recoveryDispatchId(), task.getId());
        }
        return task;
    }
}

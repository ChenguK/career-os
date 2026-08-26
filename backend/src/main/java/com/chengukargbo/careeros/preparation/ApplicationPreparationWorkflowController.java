package com.chengukargbo.careeros.preparation;

import org.springframework.web.bind.annotation.*;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/applications/{applicationId}/preparation/workflow")
public class ApplicationPreparationWorkflowController {
    private final ApplicationPreparationWorkflowService service;
    ApplicationPreparationWorkflowController(ApplicationPreparationWorkflowService service){this.service=service;}
    @GetMapping PreparationWorkflowDtos.RunView get(@PathVariable Long applicationId){return service.get(applicationId);}
    @PostMapping("/resume") PreparationWorkflowDtos.RunView resume(@PathVariable Long applicationId){return service.resume(applicationId);}
    @PostMapping("/responses") PreparationWorkflowDtos.RunView save(@PathVariable Long applicationId,
        @Valid @RequestBody PreparationWorkflowDtos.SaveResponseRequest request){return service.save(applicationId,request);}
    @PostMapping("/responses/{responseId}/approve") PreparationWorkflowDtos.RunView approve(@PathVariable Long applicationId,@PathVariable Long responseId){return service.approve(applicationId,responseId);}
    @PostMapping("/responses/{responseId}/revoke") PreparationWorkflowDtos.RunView revoke(@PathVariable Long applicationId,@PathVariable Long responseId){return service.revoke(applicationId,responseId);}
    @PostMapping("/review/complete") PreparationWorkflowDtos.RunView completeReview(@PathVariable Long applicationId){return service.completeReview(applicationId);}
}

package com.chengukargbo.careeros.humanreview;
import org.springframework.web.bind.annotation.*;

@RestController @RequestMapping("/api/applications/{applicationId}/human-review/{taskId}/intervention")
public class HumanInterventionController {
    private final HumanInterventionService service;public HumanInterventionController(HumanInterventionService service){this.service=service;}
    @GetMapping public HumanInterventionService.Decision decision(@PathVariable Long applicationId,@PathVariable Long taskId){return service.decision(applicationId,taskId);}
    @PostMapping("/reconcile-history") public HumanInterventionService.ReconciliationResult reconcile(@PathVariable Long applicationId,@PathVariable Long taskId,@RequestBody HumanInterventionService.ReconciliationRequest request){if(!applicationId.equals(request.applicationId())||!taskId.equals(request.taskId()))throw new com.chengukargbo.careeros.common.exception.BusinessValidationException("Reconciliation path identity does not match request");return service.reconcile(request);}
}

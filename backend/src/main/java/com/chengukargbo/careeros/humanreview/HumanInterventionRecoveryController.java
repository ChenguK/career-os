package com.chengukargbo.careeros.humanreview;
import org.springframework.web.bind.annotation.*;

@RestController @RequestMapping("/api/applications/{applicationId}/human-review/{taskId}/recovery")
public class HumanInterventionRecoveryController {
    public record Request(String idempotencyKey){} public record Authorization(String authorizedBy){} public record StartRequest(String idempotencyKey,String authorizedBy){}
    private final HumanInterventionRecoveryService service;private final HumanInterventionRecoveryOrchestrator orchestrator;public HumanInterventionRecoveryController(HumanInterventionRecoveryService service,HumanInterventionRecoveryOrchestrator orchestrator){this.service=service;this.orchestrator=orchestrator;}
    @PostMapping public HumanInterventionRecoveryService.Projection request(@PathVariable Long applicationId,@PathVariable Long taskId,@RequestBody(required=false) Request request){return service.request(applicationId,taskId,request==null?null:request.idempotencyKey());}
    @GetMapping("/{operationId}") public HumanInterventionRecoveryService.Projection get(@PathVariable Long applicationId,@PathVariable Long taskId,@PathVariable Long operationId){return service.get(applicationId,taskId,operationId);}
    @PostMapping("/{operationId}/authorize") public HumanInterventionRecoveryService.Projection authorize(@PathVariable Long applicationId,@PathVariable Long taskId,@PathVariable Long operationId,@RequestBody Authorization request){return service.authorize(applicationId,taskId,operationId,request.authorizedBy());}
    @PostMapping("/{operationId}/start") public HumanInterventionRecoveryService.Projection start(@PathVariable Long applicationId,@PathVariable Long taskId,@PathVariable Long operationId){return service.start(applicationId,taskId,operationId);}
    @PostMapping("/start") public HumanInterventionRecoveryService.Projection startFromUserGesture(@PathVariable Long applicationId,@PathVariable Long taskId,@RequestBody StartRequest request){var operation=service.startFromUserGesture(applicationId,taskId,request.idempotencyKey(),request.authorizedBy());orchestrator.dispatch(applicationId,taskId,operation.operationId());return service.get(applicationId,taskId,operation.operationId());}
}

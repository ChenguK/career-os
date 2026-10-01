package com.chengukargbo.careeros.humanreview;
import org.springframework.http.HttpStatus;import org.springframework.web.bind.annotation.*;
@RestController @RequestMapping("/api/applications/{applicationId}/human-finalization") class HumanFinalizationController{
 private final HumanFinalizationService service;HumanFinalizationController(HumanFinalizationService service){this.service=service;}record Outcome(String outcome){}
 @PostMapping @ResponseStatus(HttpStatus.CREATED) HumanFinalizationService.View create(@PathVariable Long applicationId,@RequestBody HumanFinalizationService.Request request){return service.create(applicationId,request);}
 @GetMapping("/latest") HumanFinalizationService.View latest(@PathVariable Long applicationId){return service.latest(applicationId);}
 @PostMapping("/{id}/outcome") HumanFinalizationService.View outcome(@PathVariable Long applicationId,@PathVariable Long id,@RequestBody Outcome body){return service.outcome(applicationId,id,body.outcome());}
 @PostMapping("/{id}/browser-lost") @ResponseStatus(HttpStatus.NO_CONTENT) void lost(@PathVariable Long applicationId,@PathVariable Long id){service.browserLost(applicationId,id);}
}

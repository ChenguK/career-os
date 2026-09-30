package com.chengukargbo.careeros.humanreview;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController @RequestMapping("/api/applications/{applicationId}/human-provider-input")
public class HumanProviderInputController {
    public record CompleteRequest(String validationOutcome) {}
    private final HumanProviderInputService service;HumanProviderInputController(HumanProviderInputService service){this.service=service;}
    @PostMapping @ResponseStatus(HttpStatus.CREATED) HumanProviderInputService.View create(@PathVariable Long applicationId,@RequestBody HumanProviderInputService.Request request){return service.create(applicationId,request);}
    @PostMapping("/{id}/complete") HumanProviderInputService.View complete(@PathVariable Long applicationId,@PathVariable Long id,@RequestBody CompleteRequest request){return service.complete(applicationId,id,request.validationOutcome());}
}

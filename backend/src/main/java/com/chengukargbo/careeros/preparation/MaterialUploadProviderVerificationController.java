package com.chengukargbo.careeros.preparation;

import org.springframework.web.bind.annotation.*;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/applications/{applicationId}/manual-review")
public class MaterialUploadProviderVerificationController {
    private final MaterialUploadProviderVerificationService service;
    public MaterialUploadProviderVerificationController(MaterialUploadProviderVerificationService service){this.service=service;}
    @PostMapping("/resume-upload-results/{resultId}/provider-verification")
    MaterialUploadProviderVerificationDtos.Response record(@PathVariable Long applicationId,@PathVariable Long resultId,
        @Valid @RequestBody MaterialUploadProviderVerificationDtos.Request request){return service.record(applicationId,resultId,request);}
    @GetMapping("/resume-upload-status") MaterialUploadProviderVerificationDtos.Status status(@PathVariable Long applicationId){
        return service.status(applicationId);}
}

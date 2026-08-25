package com.chengukargbo.careeros.preparation;

import static com.chengukargbo.careeros.preparation.SubmissionDtos.*;
import org.springframework.web.bind.annotation.*;
import jakarta.validation.Valid;

@RestController @RequestMapping("/api/applications/{applicationId}/submission")
public class SubmissionController {
    private final SubmissionService service;
    public SubmissionController(SubmissionService service){this.service=service;}
    @GetMapping("/readiness") Readiness readiness(@PathVariable Long applicationId){return service.readiness(applicationId);}
    @PostMapping("/authorizations") AuthorizationResponse authorize(@PathVariable Long applicationId,
        @Valid @RequestBody AuthorizeRequest request){return service.authorize(applicationId,request);}
    @PostMapping("/authorizations/{authorizationId}/begin") void begin(@PathVariable Long applicationId,
        @PathVariable Long authorizationId,@Valid @RequestBody InteractionRequest request){service.beginInteraction(applicationId,authorizationId,request);}
    @PostMapping("/authorizations/{authorizationId}/revoke") AuthorizationResponse revoke(@PathVariable Long applicationId,
        @PathVariable Long authorizationId,@Valid @RequestBody RevokeRequest request){return service.revoke(applicationId,authorizationId,request);}
    @PostMapping("/authorizations/{authorizationId}/result") ResultResponse result(@PathVariable Long applicationId,
        @PathVariable Long authorizationId,@Valid @RequestBody ResultRequest request){return service.record(applicationId,authorizationId,request);}
    @PostMapping("/results/{resultId}/verification") VerificationResponse verify(@PathVariable Long applicationId,
        @PathVariable Long resultId,@Valid @RequestBody VerificationRequest request){return service.verify(applicationId,resultId,request);}
}

package com.chengukargbo.careeros.preparation;

import org.springframework.web.bind.annotation.*;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/applications/{applicationId}/manual-review")
public class ManualReviewContinuationController {
    private final TextRestorationAuthorizationService restorations;
    public ManualReviewContinuationController(TextRestorationAuthorizationService restorations){this.restorations=restorations;}
    @PostMapping("/text-restoration-authorizations")
    ManualReviewContinuationDtos.TextRestorationResponse authorize(@PathVariable Long applicationId,
        @Valid @RequestBody ManualReviewContinuationDtos.AuthorizeTextRestorationRequest request){
        return restorations.authorize(applicationId,request);
    }
}

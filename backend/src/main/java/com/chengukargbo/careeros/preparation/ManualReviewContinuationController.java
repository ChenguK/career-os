package com.chengukargbo.careeros.preparation;

import jakarta.validation.Valid;

import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/applications/{applicationId}/manual-review")
public class ManualReviewContinuationController {
    private final TextRestorationAuthorizationService restorations;
    private final MaterialUploadAuthorizationService uploads;

    public ManualReviewContinuationController(
            TextRestorationAuthorizationService restorations,
            MaterialUploadAuthorizationService uploads) {
        this.restorations = restorations;
        this.uploads = uploads;
    }

    @PostMapping("/text-restoration-authorizations")
    ManualReviewContinuationDtos.TextRestorationResponse authorize(
            @PathVariable Long applicationId,
            @Valid @RequestBody
                    ManualReviewContinuationDtos.AuthorizeTextRestorationRequest request) {
        return restorations.authorize(applicationId, request);
    }

    @GetMapping("/resume-upload-authorization/eligibility")
    ResumeUploadAuthorizationDtos.Eligibility resumeUploadEligibility(
            @PathVariable Long applicationId) {
        return uploads.eligibility(applicationId);
    }

    @PostMapping("/resume-upload-authorizations")
    ResumeUploadAuthorizationDtos.AuthorizationResponse authorizeResumeUpload(
            @PathVariable Long applicationId,
            @Valid @RequestBody ResumeUploadAuthorizationDtos.AuthorizeRequest request) {
        return uploads.authorize(applicationId, request);
    }

    @PostMapping("/material-upload-authorizations")
    ResumeUploadAuthorizationDtos.AuthorizationResponse authorizeMaterialUpload(
            @PathVariable Long applicationId,
            @Valid @RequestBody ResumeUploadAuthorizationDtos.AuthorizeRequest request) {
        return uploads.authorize(applicationId, request);
    }
}

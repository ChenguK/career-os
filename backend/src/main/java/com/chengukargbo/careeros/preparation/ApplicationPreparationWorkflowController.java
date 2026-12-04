package com.chengukargbo.careeros.preparation;

import jakarta.validation.Valid;

import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/applications/{applicationId}/preparation/workflow")
public class ApplicationPreparationWorkflowController {
    private final ApplicationPreparationWorkflowService service;
    private final SupervisedPreparationContinuationService continuation;

    ApplicationPreparationWorkflowController(
            ApplicationPreparationWorkflowService service,
            SupervisedPreparationContinuationService continuation) {
        this.service = service;
        this.continuation = continuation;
    }

    @GetMapping
    PreparationWorkflowDtos.RunView get(@PathVariable Long applicationId) {
        return service.get(applicationId);
    }

    @PostMapping("/resume")
    PreparationWorkflowDtos.RunView resume(@PathVariable Long applicationId) {
        return service.resume(applicationId);
    }

    @PostMapping("/retry-review")
    SupervisedPreparationContinuationService.Result retryReview(@PathVariable Long applicationId) {
        return continuation.restoreLocalReview(applicationId);
    }

    @PostMapping("/continue-answers")
    SupervisedPreparationContinuationService.Result continueAnswers(
            @PathVariable Long applicationId,
            @Valid @RequestBody
                    SupervisedPreparationContinuationService.ContinueFieldsRequest request) {
        return continuation.continueApprovedFields(applicationId, request);
    }

    @PostMapping("/continue")
    SupervisedPreparationContinuationService.Result continuePreparation(
            @PathVariable Long applicationId) {
        return continuation.continueReady(applicationId);
    }

    @PostMapping("/responses")
    PreparationWorkflowDtos.RunView save(
            @PathVariable Long applicationId,
            @Valid @RequestBody PreparationWorkflowDtos.SaveResponseRequest request) {
        return service.save(applicationId, request);
    }

    @PostMapping("/responses/{responseId}/approve")
    PreparationWorkflowDtos.RunView approve(
            @PathVariable Long applicationId, @PathVariable Long responseId) {
        return service.approve(applicationId, responseId);
    }

    @PostMapping("/responses/{responseId}/revoke")
    PreparationWorkflowDtos.RunView revoke(
            @PathVariable Long applicationId, @PathVariable Long responseId) {
        return service.revoke(applicationId, responseId);
    }

    @PostMapping("/review/complete")
    PreparationWorkflowDtos.RunView completeReview(@PathVariable Long applicationId) {
        return service.completeReview(applicationId);
    }

    @PostMapping("/review/prepare")
    PreparationReviewDtos.Response prepareReview(@PathVariable Long applicationId) {
        return service.prepareReview(applicationId);
    }

    @GetMapping("/review")
    PreparationReviewDtos.Response review(@PathVariable Long applicationId) {
        return service.review(applicationId);
    }
}

package com.chengukargbo.careeros.preparation;

import static com.chengukargbo.careeros.preparation.ManualReviewContinuationDtos.*;

import jakarta.validation.Valid;

import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping(
        "/api/applications/{applicationId}/manual-review/text-restoration-authorizations/{authorizationId}")
public class TextRestorationExecutionController {
    private final TextRestorationExecutionService service;

    TextRestorationExecutionController(TextRestorationExecutionService service) {
        this.service = service;
    }

    @PostMapping("/execution-contract")
    RestorationExecutionContract contract(
            @PathVariable Long applicationId,
            @PathVariable Long authorizationId,
            @Valid @RequestBody BeginRestorationRequest request) {
        return service.contract(applicationId, authorizationId, request.sessionId());
    }

    @PostMapping("/interaction")
    RestorationExecutionContract begin(
            @PathVariable Long applicationId,
            @PathVariable Long authorizationId,
            @Valid @RequestBody BeginRestorationRequest request) {
        return service.begin(applicationId, authorizationId, request);
    }

    @PostMapping("/results")
    List<RestorationResultRequest> results(
            @PathVariable Long applicationId,
            @PathVariable Long authorizationId,
            @Valid @RequestBody RecordRestorationResultsRequest request) {
        return service.record(applicationId, authorizationId, request);
    }

    @PostMapping("/progress")
    RestorationProgressRequest progress(
            @PathVariable Long applicationId,
            @PathVariable Long authorizationId,
            @Valid @RequestBody RestorationProgressRequest request) {
        service.progress(applicationId, authorizationId, request);
        return request;
    }
}

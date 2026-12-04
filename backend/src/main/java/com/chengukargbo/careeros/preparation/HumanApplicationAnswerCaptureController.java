package com.chengukargbo.careeros.preparation;

import static com.chengukargbo.careeros.preparation.HumanApplicationAnswerDtos.*;

import jakarta.validation.Valid;

import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/applications/{applicationId}/human-application-answers")
public class HumanApplicationAnswerCaptureController {
    private final HumanApplicationAnswerCaptureService service;

    public HumanApplicationAnswerCaptureController(HumanApplicationAnswerCaptureService service) {
        this.service = service;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    CaptureResponse capture(
            @PathVariable Long applicationId, @Valid @RequestBody CaptureRequest request) {
        return service.capture(applicationId, request);
    }

    @GetMapping("/latest")
    ResponseEntity<CaptureResponse> latest(@PathVariable Long applicationId) {
        var value = service.latest(applicationId);
        return value == null ? ResponseEntity.noContent().build() : ResponseEntity.ok(value);
    }
}

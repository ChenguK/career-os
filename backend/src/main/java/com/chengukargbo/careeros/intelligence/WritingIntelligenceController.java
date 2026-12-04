package com.chengukargbo.careeros.intelligence;

import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/applications/{applicationId}/writing-intelligence")
public class WritingIntelligenceController {
    private final WritingIntelligenceService service;

    public WritingIntelligenceController(WritingIntelligenceService service) {
        this.service = service;
    }

    public record Options(String style) {}

    @GetMapping("/availability")
    public Map<String, Boolean> availability() {
        return Map.of("available", service.available());
    }

    @GetMapping("/status")
    public Map<String, Object> status() {
        return service.status();
    }

    @GetMapping("/progress")
    public Map<String, Object> progress(@PathVariable Long applicationId) {
        return service.progress(applicationId);
    }

    @PostMapping("/questions/{questionId}/suggestion")
    public WritingIntelligenceService.Draft suggest(
            @PathVariable Long applicationId,
            @PathVariable Long questionId,
            @RequestBody(required = false) Options options) {
        return service.answer(applicationId, questionId, options == null ? null : options.style());
    }
}

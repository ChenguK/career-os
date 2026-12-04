package com.chengukargbo.careeros.narratives;

import com.chengukargbo.careeros.narratives.NarrativeDtos.*;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/applications/{applicationId}/narratives")
public class ApplicationNarrativeController {
    private final ApplicationNarrativeService service;

    public ApplicationNarrativeController(ApplicationNarrativeService service) {
        this.service = service;
    }

    @PostMapping("/classify")
    public ClassificationResponse classify(@RequestBody ClassificationRequest request) {
        return service.classify(request);
    }

    @GetMapping("/generation-assessment")
    public GenerationAssessment assessment(@PathVariable Long applicationId) {
        return service.assessGeneration(applicationId);
    }

    @GetMapping
    public List<ResponseView> list(@PathVariable Long applicationId) {
        return service.list(applicationId);
    }

    @PostMapping
    public ResponseView generate(
            @PathVariable Long applicationId, @RequestBody GenerateRequest request) {
        return service.generate(applicationId, request);
    }

    @PutMapping("/{id}")
    public ResponseView edit(
            @PathVariable Long applicationId,
            @PathVariable Long id,
            @RequestBody EditRequest request) {
        return service.edit(applicationId, id, request);
    }

    @PostMapping("/{id}/approve")
    public ResponseView approve(@PathVariable Long applicationId, @PathVariable Long id) {
        return service.approve(applicationId, id);
    }

    @PostMapping("/{id}/reject")
    public ResponseView reject(@PathVariable Long applicationId, @PathVariable Long id) {
        return service.reject(applicationId, id);
    }

    @PostMapping("/skip")
    public ResponseEntity<Void> skip(
            @PathVariable Long applicationId, @RequestBody SkipRequest request) {
        service.skip(applicationId, request);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/readiness")
    public Readiness readiness(@PathVariable Long applicationId) {
        return service.readiness(applicationId);
    }
}

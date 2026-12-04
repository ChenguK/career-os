package com.chengukargbo.careeros.resume;

import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/applicant-profile/materials/{materialId}/resume-intelligence")
public class ResumeExtractionController {
    private final ResumeExtractionService service;

    public ResumeExtractionController(ResumeExtractionService s) {
        service = s;
    }

    @PostMapping
    public ResumeExtractionService.View extract(@PathVariable Long materialId) {
        return service.extract(materialId);
    }

    @GetMapping
    public ResumeExtractionService.View current(@PathVariable Long materialId) {
        return service.current(materialId);
    }
}

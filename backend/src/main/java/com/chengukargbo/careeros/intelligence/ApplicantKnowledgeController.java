package com.chengukargbo.careeros.intelligence;

import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/applicant-knowledge")
public class ApplicantKnowledgeController {
    private final ApplicantKnowledgeService service;

    public ApplicantKnowledgeController(ApplicantKnowledgeService service) {
        this.service = service;
    }

    @GetMapping
    public List<ApplicantKnowledgeService.View> history() {
        return service.history();
    }

    @PostMapping
    public ApplicantKnowledgeService.View save(@RequestBody ApplicantKnowledgeService.Input input) {
        return service.save(input);
    }
}

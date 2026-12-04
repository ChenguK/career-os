package com.chengukargbo.careeros.resume;

import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/applicant-profile/materials/{id}/resume-routing")
public class ResumeRoutingController {
    private final ResumeRoutingService routing;

    public ResumeRoutingController(ResumeRoutingService routing) {
        this.routing = routing;
    }

    @PostMapping("/analyze")
    public ResumeRoutingService.Review analyze(@PathVariable Long id) {
        return routing.analyze(id);
    }

    @PostMapping("/strong-matches")
    public ResumeRoutingService.StrongResult addStrong(@PathVariable Long id) {
        return routing.addStrong(id);
    }

    @PutMapping
    public ResumeRouting.Profile save(
            @PathVariable Long id, @RequestBody ResumeRouting.Profile request) {
        return routing.save(id, request);
    }
}

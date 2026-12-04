package com.chengukargbo.careeros.generation;

import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/applications/{applicationId}/source-context/company")
public class CompanySourceReferenceController {
    private final CompanySourceReferenceService service;

    public CompanySourceReferenceController(CompanySourceReferenceService service) {
        this.service = service;
    }

    @PostMapping
    public List<CompanySourceReference> capture(
            @PathVariable Long applicationId,
            @RequestBody CompanySourceReferenceService.Capture request) {
        return service.capture(applicationId, request);
    }
}

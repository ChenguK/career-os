package com.chengukargbo.careeros.generation;

import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/applications/{applicationId}/generation-context")
public class ApplicationGenerationContextController {
    public record Request(String ephemeralJobDescription, String targetQuestion) {}

    private final ApplicationGenerationContextService service;

    public ApplicationGenerationContextController(ApplicationGenerationContextService s) {
        service = s;
    }

    @PostMapping
    public ApplicationGenerationContext build(
            @PathVariable Long applicationId, @RequestBody Request request) {
        return service.build(
                applicationId, request.ephemeralJobDescription(), request.targetQuestion());
    }
}

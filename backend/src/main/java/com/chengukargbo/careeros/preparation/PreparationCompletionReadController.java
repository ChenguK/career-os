package com.chengukargbo.careeros.preparation;

import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/applications/{applicationId}/preparation/sessions/{sessionId}/completion")
public class PreparationCompletionReadController {
    private final PreparationCompletionService service;
    public PreparationCompletionReadController(PreparationCompletionService service){this.service=service;}
    @GetMapping PreparationCompletionDtos.Response get(@PathVariable Long applicationId,@PathVariable Long sessionId){
        return service.getForSession(applicationId,sessionId);
    }
}

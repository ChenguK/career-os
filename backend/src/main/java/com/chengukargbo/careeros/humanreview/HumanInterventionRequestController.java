package com.chengukargbo.careeros.humanreview;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import com.chengukargbo.careeros.handoff.HumanActionRequest.Category;

@RestController
@RequestMapping("/api/applications/{applicationId}/human-interventions")
public class HumanInterventionRequestController {
    public record Request(Long preparationSessionId,String supervisedBrowserSessionId,String category,String explanation,String externalControlId,String boundaryKey){}
    private final HumanInterventionService service;
    public HumanInterventionRequestController(HumanInterventionService service){this.service=service;}
    @PostMapping @ResponseStatus(HttpStatus.CREATED)
    public HumanReviewTask request(@PathVariable Long applicationId,@RequestBody Request body){
        return service.request(applicationId,body.preparationSessionId(),body.supervisedBrowserSessionId(),Category.valueOf(body.category()),body.explanation(),body.externalControlId(),body.boundaryKey());
    }
}

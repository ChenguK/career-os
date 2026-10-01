package com.chengukargbo.careeros.preparation;
import java.util.List;
import org.springframework.web.bind.annotation.*;
@RestController @RequestMapping("/api/applications/{applicationId}/preparation/applicant-facts")
public class ApplicantFactResolutionController {
 private final ApplicantFactResolutionService service;
 public ApplicantFactResolutionController(ApplicantFactResolutionService service){this.service=service;}
 @GetMapping public List<ApplicantFactResolutionService.Resolution> get(@PathVariable Long applicationId){return service.get(applicationId);}
}

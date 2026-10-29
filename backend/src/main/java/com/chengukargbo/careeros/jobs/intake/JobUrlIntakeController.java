package com.chengukargbo.careeros.jobs.intake;
import org.springframework.web.bind.annotation.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
@RestController
@RequestMapping("/api/jobs/url-intake")
public class JobUrlIntakeController {
 public record Request(@NotBlank @Size(max=1000) String url){}
 private final JobUrlIntakeService service;
 public JobUrlIntakeController(JobUrlIntakeService service){this.service=service;}
 @PostMapping public JobUrlIntakeService.Result add(@Valid @RequestBody Request request){return service.add(request.url());}
}

package com.chengukargbo.careeros.jobs.intake;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/jobs/url-intake")
public class JobUrlIntakeController {
    public record Request(@NotBlank @Size(max = 1000) String url, Boolean collectOnly) {
        public Request(String url) {
            this(url, false);
        }
    }

    private final JobUrlIntakeService service;

    public JobUrlIntakeController(JobUrlIntakeService service) {
        this.service = service;
    }

    @PostMapping
    public Object add(@Valid @RequestBody Request request) {
        return Boolean.TRUE.equals(request.collectOnly())
                ? service.collect(request.url())
                : service.start(request.url());
    }

    @PostMapping("/details")
    public JobUrlIntakeService.Result details(
            @Valid @RequestBody JobUrlIntakeService.DetailsRequest request) {
        return service.saveDetails(request);
    }
}

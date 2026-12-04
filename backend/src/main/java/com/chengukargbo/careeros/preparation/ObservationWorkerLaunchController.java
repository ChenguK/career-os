package com.chengukargbo.careeros.preparation;

import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/applications/{applicationId}/preparation")
public class ObservationWorkerLaunchController {
    private final ObservationWorkerLaunchService service;

    public ObservationWorkerLaunchController(ObservationWorkerLaunchService service) {
        this.service = service;
    }

    @PostMapping("/sessions/{sessionId}/observation-worker")
    @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
    void launch(@PathVariable Long applicationId, @PathVariable Long sessionId) {
        service.launch(applicationId, sessionId);
    }

    @GetMapping("/sessions/{sessionId}/observation-worker")
    boolean running(@PathVariable Long applicationId, @PathVariable Long sessionId) {
        return service.running(applicationId, sessionId);
    }

    @GetMapping("/observation-runtime")
    String runtime() {
        return service.runtimeVersion();
    }
}

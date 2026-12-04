package com.chengukargbo.careeros.jobs.intake;

import com.chengukargbo.careeros.humanreview.JobIntakeSessionService;

import jakarta.validation.Valid;

import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/jobs/url-intake/sessions")
public class JobIntakeSessionController {
    private final JobIntakeSessionService sessions;

    public JobIntakeSessionController(JobIntakeSessionService sessions) {
        this.sessions = sessions;
    }

    @GetMapping("/{id}")
    public JobIntakeSessionService.Status get(@PathVariable String id) {
        return sessions.get(id);
    }

    @PostMapping("/{id}/presence")
    public JobIntakeSessionService.Status presence(@PathVariable String id) {
        return sessions.presence(id);
    }

    @PostMapping("/{id}/commands/{command}")
    public JobIntakeSessionService.Status command(
            @PathVariable String id, @PathVariable String command) {
        return sessions.command(id, command.toUpperCase().replace('-', '_'));
    }

    @PostMapping("/{id}/approve")
    public JobIntakeSessionService.Status approve(
            @PathVariable String id, @Valid @RequestBody JobUrlIntakeService.Approval approval) {
        return sessions.approve(id, approval);
    }

    record WorkerBody(Long commandVersion, BrowserJobReader.Observation observation) {}

    @PostMapping("/{id}/worker/{action}")
    public JobIntakeSessionService.Status worker(
            @PathVariable String id,
            @PathVariable String action,
            @RequestHeader("X-CareerOS-Intake-Token") String token,
            @RequestBody(required = false) WorkerBody body) {
        return switch (action) {
            case "heartbeat" -> sessions.heartbeat(id, token);
            case "claim" -> sessions.claim(id, token);
            case "visible" -> sessions.visible(id, token);
            case "acknowledge" -> sessions.acknowledge(id, token, body.commandVersion());
            case "observation" -> sessions.observation(id, token, body.observation());
            default -> throw new IllegalArgumentException("Unsupported intake worker action");
        };
    }
}

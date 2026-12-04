package com.chengukargbo.careeros.humanreview;

import com.chengukargbo.careeros.handoff.HumanActionRequest.Category;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api")
public class HumanReviewController {
    record Availability(String decision) {}

    record QueueTask(
            Long batchId,
            Category category,
            String explanation,
            String externalControlId,
            Long preparationSessionId) {}

    record HandBack(boolean conditionSatisfied, boolean finalReviewAcknowledged) {}

    private final HumanReviewService service;
    private final QuestionAssistanceService assistance;
    private final SupervisedBrowserSessionService browsers;

    public HumanReviewController(
            HumanReviewService service,
            QuestionAssistanceService assistance,
            SupervisedBrowserSessionService browsers) {
        this.service = service;
        this.assistance = assistance;
        this.browsers = browsers;
    }

    @PostMapping("/automation-batches")
    @ResponseStatus(HttpStatus.CREATED)
    public AutomationBatch createBatch() {
        return service.createBatch();
    }

    @PostMapping("/automation-batches/{id}/availability")
    public AutomationBatch availability(@PathVariable Long id, @RequestBody Availability body) {
        return service.availability(id, body.decision());
    }

    @GetMapping("/applications/{applicationId}/human-review")
    public List<HumanReviewService.TaskView> details(@PathVariable Long applicationId) {
        return service.details(applicationId);
    }

    @PostMapping("/applications/{applicationId}/human-review/reconcile")
    public HumanReviewService.TaskView reconcileQueue(@PathVariable Long applicationId) {
        return service.reconcileQueue(applicationId);
    }

    @PostMapping("/applications/{applicationId}/human-review")
    @ResponseStatus(HttpStatus.CREATED)
    public HumanReviewService.TaskView queue(
            @PathVariable Long applicationId, @RequestBody QueueTask body) {
        return service.queue(
                applicationId,
                body.batchId(),
                body.category(),
                body.explanation(),
                body.externalControlId(),
                body.preparationSessionId());
    }

    @PostMapping("/applications/{applicationId}/human-review/{taskId}/start")
    public HumanReviewService.TaskView start(
            @PathVariable Long applicationId, @PathVariable Long taskId) {
        return service.start(applicationId, taskId);
    }

    @GetMapping("/applications/{applicationId}/human-review/{taskId}/assistance")
    public QuestionAssistanceService.Packet assistance(
            @PathVariable Long applicationId, @PathVariable Long taskId) {
        return assistance.get(applicationId, taskId);
    }

    @GetMapping("/applications/{applicationId}/human-review/{taskId}/completion")
    public HumanReviewService.CompletionReceipt completion(
            @PathVariable Long applicationId, @PathVariable Long taskId) {
        return service.completion(applicationId, taskId);
    }

    record Feedback(String comment) {}

    @PostMapping("/applications/{applicationId}/human-review/{taskId}/feedback")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void feedback(
            @PathVariable Long applicationId,
            @PathVariable Long taskId,
            @RequestBody Feedback body) {
        service.feedback(applicationId, taskId, body.comment());
    }

    @PostMapping("/applications/{applicationId}/human-review/{taskId}/save-for-later")
    public HumanReviewService.TaskView save(
            @PathVariable Long applicationId, @PathVariable Long taskId) {
        return service.saveForLater(applicationId, taskId);
    }

    @PostMapping("/applications/{applicationId}/human-review/{taskId}/technical-failure")
    public HumanReviewService.TaskView failure(
            @PathVariable Long applicationId, @PathVariable Long taskId) {
        return service.technicalFailure(applicationId, taskId);
    }

    @PostMapping("/applications/{applicationId}/human-review/{taskId}/hand-back")
    public HumanReviewService.Transition handBack(
            @PathVariable Long applicationId,
            @PathVariable Long taskId,
            @RequestBody HandBack body) {
        return service.handBack(
                applicationId, taskId, body.conditionSatisfied(), body.finalReviewAcknowledged());
    }

    @PostMapping(
            "/applications/{applicationId}/human-review/{taskId}/reconcile-completed-hand-back")
    public HumanReviewService.Transition reconcile(
            @PathVariable Long applicationId, @PathVariable Long taskId) {
        return service.handBack(
                applicationId, taskId, browsers.completedHandBack(applicationId, taskId), false);
    }
}

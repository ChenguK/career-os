package com.chengukargbo.careeros.batch;

import com.chengukargbo.careeros.batch.ApplicationBatchDtos.*;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping("/api/application-batches")
public class ApplicationBatchController {
    private final ApplicationBatchService service;
    private final ApplicationBatchProcessorService processors;

    public ApplicationBatchController(
            ApplicationBatchService s, ApplicationBatchProcessorService p) {
        service = s;
        processors = p;
    }

    @PostMapping("/preview")
    public Preview preview(@RequestBody CreateRequest r) {
        return service.preview(r.applicationIds());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Batch create(@RequestBody CreateRequest r) {
        if (Boolean.TRUE.equals(r.retryPreparation())) {
            return service.create(
                    r.applicationIds(),
                    r.preparationAuthorized(),
                    r.submissionAuthorized(),
                    r.writingAuthorized(),
                    true);
        }
        return service.create(
                r.applicationIds(),
                r.preparationAuthorized(),
                r.submissionAuthorized(),
                r.writingAuthorized());
    }

    @GetMapping
    public List<Batch> list() {
        return service.list();
    }

    @GetMapping("/{id}")
    public Batch get(@PathVariable Long id) {
        return service.get(id);
    }

    public record PreparationScope(
            boolean preparationAuthorized,
            boolean submissionAuthorized,
            boolean writingAuthorized) {
        public PreparationScope(boolean preparation) {
            this(preparation, false, false);
        }

        public PreparationScope(boolean preparation, boolean submission) {
            this(preparation, submission, false);
        }
    }

    public Batch start(Long id) {
        return start(id, null);
    }

    @PostMapping("/{id}/start")
    public Batch start(
            @PathVariable Long id, @RequestBody(required = false) PreparationScope scope) {
        if (scope != null && scope.submissionAuthorized()) {
            service.acceptSubmissionScope(id, scope.writingAuthorized());
        } else if (scope != null && scope.preparationAuthorized()) {
            service.acceptPreparationScope(id);
        }
        Batch batch = service.start(id);
        return processors.launch(id)
                        == ApplicationBatchProcessorService.LaunchResult.FAILED_BEFORE_START
                ? service.get(id)
                : batch;
    }

    @PostMapping("/{id}/pause")
    public Batch pause(@PathVariable Long id) {
        return service.pause(id);
    }

    public Batch resume(Long id) {
        return resume(id, null);
    }

    @PostMapping("/{id}/resume")
    public Batch resume(
            @PathVariable Long id, @RequestBody(required = false) PreparationScope scope) {
        if (scope != null && scope.submissionAuthorized()) {
            service.acceptSubmissionScope(id, scope.writingAuthorized());
        } else if (scope != null && scope.preparationAuthorized()) {
            service.acceptPreparationScope(id);
        }
        Batch batch = service.resume(id);
        return processors.launch(id)
                        == ApplicationBatchProcessorService.LaunchResult.FAILED_BEFORE_START
                ? service.get(id)
                : batch;
    }

    @PostMapping("/{id}/cancel")
    public Batch cancel(@PathVariable Long id) {
        return service.cancel(id);
    }

    @PostMapping("/{id}/reconcile")
    public Batch reconcile(@PathVariable Long id) {
        return service.reconcile(id);
    }

    @PostMapping("/{id}/claim-next")
    public Claim claim(@PathVariable Long id) {
        return service.claimNext(id);
    }

    @PostMapping("/{id}/items/{itemId}/approved-fields")
    public ApplicationBatchService.FieldAuthority fields(
            @PathVariable Long id,
            @PathVariable Long itemId,
            @RequestBody ApplicationBatchService.FieldAuthorityRequest request) {
        return service.approvedFields(id, itemId, request);
    }

    @PostMapping("/{id}/items/{itemId}/writing")
    public com.chengukargbo.careeros.preparation.PreparationNextBoundaryService.Boundary writing(
            @PathVariable Long id,
            @PathVariable Long itemId,
            @RequestBody ApplicationBatchService.FieldAuthorityRequest request) {
        return service.prepareOwnedWriting(id, itemId, request);
    }

    @PostMapping("/{id}/items/{itemId}/execution")
    public ApplicationBatchService.ExecutionDispatch execution(
            @PathVariable Long id,
            @PathVariable Long itemId,
            @RequestBody ApplicationBatchService.FieldAuthorityRequest request) {
        return service.executeApproved(id, itemId, request);
    }

    @PostMapping("/{id}/items/{itemId}/result")
    public Batch report(
            @PathVariable Long id, @PathVariable Long itemId, @RequestBody ReportRequest request) {
        return service.report(id, itemId, request);
    }
}

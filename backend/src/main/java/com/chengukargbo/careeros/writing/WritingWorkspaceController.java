package com.chengukargbo.careeros.writing;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/applications/{applicationId}/writing")
public class WritingWorkspaceController {
    private final WritingWorkspaceService service;

    public WritingWorkspaceController(WritingWorkspaceService service) {
        this.service = service;
    }

    @org.springframework.beans.factory.annotation.Autowired
    ApplicationCoverLetterSelectionService selections;

    @GetMapping("/cover-letter-selection")
    public ApplicationCoverLetterSelectionService.Selection selection(
            @PathVariable Long applicationId) {
        return selections.current(
                applicationId,
                "application/pdf,application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                20_000_000);
    }

    @PostMapping("/tasks/{taskId}")
    public WritingWorkspaceService.Workspace open(
            @PathVariable Long applicationId, @PathVariable Long taskId) {
        return service.open(applicationId, taskId);
    }

    @GetMapping("/{contentId}")
    public WritingWorkspaceService.Workspace get(
            @PathVariable Long applicationId, @PathVariable Long contentId) {
        return service.get(applicationId, contentId);
    }

    @PutMapping("/{contentId}")
    public WritingWorkspaceService.Workspace save(
            @PathVariable Long applicationId,
            @PathVariable Long contentId,
            @RequestBody WritingWorkspaceService.Save body) {
        return service.saveVersioned(applicationId, contentId, body.content(), body.revisionId());
    }

    @PostMapping("/{contentId}/samples/{sampleId}")
    public WritingWorkspaceService.Workspace useSample(
            @PathVariable Long applicationId,
            @PathVariable Long contentId,
            @PathVariable Long sampleId) {
        return service.useSample(applicationId, contentId, sampleId);
    }

    @PostMapping("/{contentId}/draft")
    public WritingWorkspaceService.Workspace draft(
            @PathVariable Long applicationId, @PathVariable Long contentId) {
        return service.generateDraft(applicationId, contentId);
    }

    @PostMapping("/{contentId}/basic-draft")
    public WritingWorkspaceService.Workspace basicDraft(
            @PathVariable Long applicationId, @PathVariable Long contentId) {
        return service.basicDraft(applicationId, contentId);
    }

    @PostMapping("/{contentId}/fresh-draft")
    public WritingWorkspaceService.Workspace freshDraft(
            @PathVariable Long applicationId,
            @PathVariable Long contentId,
            @RequestBody FreshDraft body) {
        if (!body.confirmNewInference()) {
            throw new com.chengukargbo.careeros.common.exception.BusinessValidationException(
                    "Confirm a new assisted inference invocation");
        }
        return service.freshDraft(applicationId, contentId);
    }

    public record FreshDraft(boolean confirmNewInference) {}

    @PostMapping("/{contentId}/samples")
    public WritingWorkspaceService.Workspace approveSample(
            @PathVariable Long applicationId,
            @PathVariable Long contentId,
            @RequestBody WritingWorkspaceService.SampleRequest body) {
        return service.approveSample(applicationId, contentId, body);
    }

    @PostMapping("/{contentId}/check")
    public WritingWorkspaceService.Workspace check(
            @PathVariable Long applicationId, @PathVariable Long contentId) {
        return service.check(applicationId, contentId);
    }

    @PostMapping("/{contentId}/approve")
    public WritingWorkspaceService.Workspace approve(
            @PathVariable Long applicationId,
            @PathVariable Long contentId,
            @RequestBody Approval body) {
        return service.approve(applicationId, contentId, body.revisionId());
    }

    public record Approval(Long revisionId) {}

    @PostMapping("/{contentId}/applicant-draft")
    public WritingWorkspaceService.Workspace applicantDraft(
            @PathVariable Long applicationId,
            @PathVariable Long contentId,
            @RequestBody Approval body) {
        return service.applicantDraft(applicationId, contentId, body.revisionId());
    }

    @PostMapping("/{contentId}/artifacts")
    public WritingWorkspaceService.Workspace generate(
            @PathVariable Long applicationId,
            @PathVariable Long contentId,
            @RequestBody WritingWorkspaceService.Generate body) {
        return service.generate(
                applicationId, contentId, WritingArtifact.Format.valueOf(body.format()));
    }

    @PostMapping("/{contentId}/artifacts/{artifactId}/select")
    public WritingWorkspaceService.Workspace select(
            @PathVariable Long applicationId,
            @PathVariable Long contentId,
            @PathVariable Long artifactId,
            @RequestBody(required = false) SelectionRequest request) {
        return service.select(
                applicationId,
                contentId,
                artifactId,
                request == null ? null : request.replaceMaterialId(),
                request != null && request.confirmReplacement());
    }

    public record SelectionRequest(Long replaceMaterialId, boolean confirmReplacement) {}

    @GetMapping("/artifacts/{artifactId}/download")
    public ResponseEntity<byte[]> download(
            @PathVariable Long applicationId, @PathVariable Long artifactId) {
        return service.download(applicationId, artifactId);
    }

    @GetMapping("/{contentId}/artifacts/{artifactId}/download")
    public ResponseEntity<byte[]> downloadOwned(
            @PathVariable Long applicationId,
            @PathVariable Long contentId,
            @PathVariable Long artifactId) {
        return service.download(applicationId, contentId, artifactId);
    }
}

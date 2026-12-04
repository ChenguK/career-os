package com.chengukargbo.careeros.writing;

import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/applications/{app}/writing/{content}/review")
public class WritingReviewController {
    private final WritingReviewService service;
    private final SemanticWritingReviewService semantic;
    private final CurrentWritingEvidenceService current;
    private WritingPassageService passages;

    @org.springframework.beans.factory.annotation.Autowired
    public void setPassages(WritingPassageService value) {
        passages = value;
    }

    @GetMapping("/passage/facts")
    public WritingPassageService.Facts passageFacts(
            @PathVariable Long app, @PathVariable Long content, @RequestParam String passage) {
        return passages.facts(app, content, passage);
    }

    @PostMapping("/passage")
    public WritingWorkspaceService.Workspace passageEdit(
            @PathVariable Long app,
            @PathVariable Long content,
            @RequestBody WritingPassageService.Edit body) {
        return passages.edit(app, content, body);
    }

    public WritingReviewController(
            WritingReviewService service,
            SemanticWritingReviewService semantic,
            CurrentWritingEvidenceService current) {
        this.service = service;
        this.semantic = semantic;
        this.current = current;
    }

    @GetMapping
    public List<WritingReviewService.Suggestion> get(
            @PathVariable Long app, @PathVariable Long content) {
        return service.get(app, content);
    }

    @GetMapping("/history")
    public List<WritingReviewService.Suggestion> history(
            @PathVariable Long app, @PathVariable Long content) {
        return service.history(app, content);
    }

    @GetMapping("/draft-history")
    public List<CurrentWritingEvidenceService.HistoricalDraft> draftHistory(
            @PathVariable Long app, @PathVariable Long content) {
        return current.history(app, content);
    }

    @PostMapping
    public List<WritingReviewService.Suggestion> inspect(
            @PathVariable Long app, @PathVariable Long content) {
        return service.inspect(app, content);
    }

    @PostMapping("/semantic")
    public List<WritingReviewService.Suggestion> semantic(
            @PathVariable Long app,
            @PathVariable Long content,
            @RequestBody SemanticWritingReviewService.Generate body) {
        return semantic.generate(app, content, body);
    }

    @PostMapping("/targeted")
    public List<WritingReviewService.Suggestion> targeted(
            @PathVariable Long app,
            @PathVariable Long content,
            @RequestBody SemanticWritingReviewService.TargetedGenerate body) {
        return semantic.targeted(app, content, body);
    }

    @GetMapping("/semantic")
    public List<java.util.Map<String, Object>> semanticStatus(
            @PathVariable Long app, @PathVariable Long content) {
        return semantic.status(app, content);
    }

    @GetMapping("/semantic/preview")
    public SemanticWritingReviewService.Preview preview(
            @PathVariable Long app, @PathVariable Long content) {
        return semantic.preview(app, content);
    }

    @GetMapping("/current-evidence")
    public CurrentWritingEvidenceService.Review current(
            @PathVariable Long app, @PathVariable Long content) {
        return current.get(app, content);
    }

    @PostMapping("/revalidate-saved")
    public CurrentWritingEvidenceService.Review recover(
            @PathVariable Long app, @PathVariable Long content) {
        return current.recover(app, content);
    }

    @PostMapping("/{suggestion}/decision")
    public WritingWorkspaceService.Workspace decide(
            @PathVariable Long app,
            @PathVariable Long content,
            @PathVariable Long suggestion,
            @RequestBody WritingReviewService.Decision body) {
        return service.decide(app, content, suggestion, body);
    }
}

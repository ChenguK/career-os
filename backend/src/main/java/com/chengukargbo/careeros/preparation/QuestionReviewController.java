package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.questions.QuestionDtos;

import jakarta.validation.Valid;

import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/applications/{applicationId}/question-review")
public class QuestionReviewController {
    private final QuestionReviewService service;
    private ApplicantClarificationService clarification;

    @org.springframework.beans.factory.annotation.Autowired
    void clarification(ApplicantClarificationService value) {
        clarification = value;
    }

    private WritingContinuationService writingContinuation;

    @org.springframework.beans.factory.annotation.Autowired
    void writingContinuation(WritingContinuationService value) {
        writingContinuation = value;
    }

    @PostMapping("/clarification/writing")
    public WritingContinuationService.Status startWriting(
            @PathVariable Long applicationId, @RequestBody WritingContinuationService.Start input) {
        return writingContinuation.start(applicationId, input);
    }

    @PostMapping("/clarification/writing/recheck")
    public WritingContinuationService.Status recheck(
            @PathVariable Long applicationId,
            @RequestParam(required = false) java.util.UUID operationId,
            @RequestBody ApplicantClarificationService.ContextDraft input) {
        return writingContinuation.recheck(
                applicationId, input.externalId(), input.expectedFingerprint(), operationId);
    }

    @GetMapping("/clarification/writing")
    public WritingContinuationService.Status writingStatus(
            @PathVariable Long applicationId,
            @RequestParam String externalId,
            @RequestParam String expectedFingerprint) {
        return writingContinuation.get(applicationId, externalId, expectedFingerprint);
    }

    @GetMapping("/clarification")
    public ApplicantClarificationService.Decision clarification(
            @PathVariable Long applicationId,
            @RequestParam String externalId,
            @RequestParam String expectedFingerprint) {
        return clarification.get(applicationId, externalId, expectedFingerprint);
    }

    @PostMapping("/clarification/experience")
    public com.chengukargbo.careeros.intelligence.ApplicantKnowledgeService.View testimony(
            @PathVariable Long applicationId,
            @RequestBody ApplicantClarificationService.TestimonyInput input) {
        return clarification.confirmTestimony(applicationId, input);
    }

    @PostMapping("/clarification/draft")
    public ApplicantClarificationService.Suggested draft(
            @PathVariable Long applicationId,
            @RequestBody ApplicantClarificationService.Input input) {
        return clarification.suggest(applicationId, input);
    }

    @PostMapping("/clarification/contextual-draft")
    public ApplicantClarificationService.Suggested contextualDraft(
            @PathVariable Long applicationId,
            @RequestBody ApplicantClarificationService.ContextDraft input) {
        return clarification.contextualDraft(applicationId, input);
    }

    @PostMapping("/clarification/general-draft")
    public ApplicantClarificationService.Suggested generalDraft(
            @PathVariable Long applicationId,
            @RequestBody ApplicantClarificationService.GeneralInput input) {
        return clarification.generalDraft(applicationId, input);
    }

    @PostMapping("/clarification/confirm")
    public QuestionReviewService.Packet confirm(
            @PathVariable Long applicationId,
            @RequestBody ApplicantClarificationService.Confirmation input) {
        return clarification.confirm(applicationId, input);
    }

    public QuestionReviewController(QuestionReviewService service) {
        this.service = service;
    }

    @GetMapping
    public QuestionReviewService.Packet get(@PathVariable Long applicationId) {
        return service.get(applicationId);
    }

    @PutMapping("/answer")
    public QuestionDtos.QuestionResponse save(
            @PathVariable Long applicationId,
            @Valid @RequestBody QuestionReviewService.Write request) {
        return service.save(applicationId, request);
    }

    @PostMapping("/approve")
    public QuestionDtos.QuestionResponse approve(
            @PathVariable Long applicationId,
            @Valid @RequestBody QuestionReviewService.Write request) {
        return service.approve(applicationId, request);
    }

    @PostMapping("/skip")
    public QuestionReviewService.Packet skip(
            @PathVariable Long applicationId,
            @Valid @RequestBody QuestionReviewService.Write request) {
        return service.skip(applicationId, request);
    }
}

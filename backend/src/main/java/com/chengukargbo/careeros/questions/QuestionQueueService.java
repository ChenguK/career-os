package com.chengukargbo.careeros.questions;

import com.chengukargbo.careeros.answers.*;
import com.chengukargbo.careeros.answers.dto.ApprovedAnswerResponse;
import com.chengukargbo.careeros.applications.*;
import com.chengukargbo.careeros.automation.PreparationReadinessChanged;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.preparation.ObservedQuestion;
import com.chengukargbo.careeros.questions.QuestionDtos.*;
import com.chengukargbo.careeros.questions.QuestionEnums.*;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@Service
@Transactional
public class QuestionQueueService {
    private QuestionAnswerHistoryService answerHistory;

    @org.springframework.beans.factory.annotation.Autowired
    void setAnswerHistory(QuestionAnswerHistoryService value) {
        answerHistory = value;
    }

    private void preserve(ApplicationQuestion question) {
        if (answerHistory != null) {
            answerHistory.capture(question);
        }
    }

    private final QuestionTemplateRepository templates;
    private final ApplicationQuestionRepository questions;
    private final ApplicationRepository applications;
    private final ApprovedAnswerRepository answers;
    private final ApprovedAnswerService answerService;
    private final ApplicationEventPublisher events;
    private final ApplicationQuestionEffectiveStateService effectiveState;

    public QuestionQueueService(
            QuestionTemplateRepository t,
            ApplicationQuestionRepository q,
            ApplicationRepository a,
            ApprovedAnswerRepository ar,
            ApprovedAnswerService as,
            ApplicationEventPublisher events,
            ApplicationQuestionEffectiveStateService effectiveState) {
        templates = t;
        questions = q;
        applications = a;
        answers = ar;
        answerService = as;
        this.events = events;
        this.effectiveState = effectiveState;
    }

    @Transactional(readOnly = true)
    public List<TemplateResponse> templates(JobFamily family, Seniority seniority) {
        return templates.findByJobFamilyAndActiveTrueOrderByCanonicalQuestionKeyAsc(family).stream()
                .filter(t -> t.getSeniority() == null || t.getSeniority() == seniority)
                .map(TemplateResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<QuestionResponse> all(Long applicationId) {
        return (applicationId == null
                        ? questions.findAllByOrderByApplicationIdAscIdAsc()
                        : questions.findByApplicationIdOrderByIdAsc(applicationId))
                .stream().map(this::response).toList();
    }

    public QuestionResponse manual(ManualRequest r) {
        Application a = application(r.applicationId());
        ApplicationQuestion q =
                new ApplicationQuestion(
                        a,
                        null,
                        normalize(r.canonicalQuestionKey()),
                        r.questionText().trim(),
                        r.answerType(),
                        r.required(),
                        r.classification(),
                        Source.MANUAL);
        QuestionResponse response = response(questions.saveAndFlush(q));
        changed(a.getId());
        return response;
    }

    public List<QuestionResponse> addTemplates(AddTemplatesRequest r) {
        Application a = application(r.applicationId());
        List<QuestionResponse> out = new ArrayList<>();
        for (Long id : r.templateIds()) {
            QuestionTemplate t =
                    templates
                            .findById(id)
                            .orElseThrow(
                                    () ->
                                            new BusinessValidationException(
                                                    "Question template not found: " + id));
            if (questions.existsByApplicationIdAndTemplateId(a.getId(), id)) {
                continue;
            }
            ApplicationQuestion q =
                    new ApplicationQuestion(
                            a,
                            t,
                            t.getCanonicalQuestionKey(),
                            t.getRepresentativeQuestion(),
                            t.getAnswerType(),
                            t.isRequiredByDefault(),
                            t.getClassification(),
                            Source.TEMPLATE);
            suggestExact(q);
            out.add(response(questions.saveAndFlush(q)));
        }
        changed(a.getId());
        return out;
    }

    public QuestionResponse answer(Long id, String value) {
        return answer(id, value, null);
    }

    public QuestionResponse answer(Long id, String value, String expectedFingerprint) {
        ApplicationQuestion q = find(id);
        requireSurveyVersion(q, expectedFingerprint);
        validateSurveyAnswer(q, value);
        if (value == null || value.isBlank()) {
            throw new BusinessValidationException("Answer is required");
        }
        preserve(q);
        q.answer(value.trim());
        QuestionResponse response = response(questions.saveAndFlush(q));
        preserve(q);
        changed(q.getApplication().getId());
        return response;
    }

    public QuestionResponse answerObserved(
            Long applicationId, String externalId, String value, boolean approve) {
        ApplicationQuestion q =
                questions
                        .findByApplicationIdAndExternalQuestionKey(applicationId, externalId)
                        .orElseThrow(
                                () ->
                                        new BusinessValidationException(
                                                "Observed application question is not available"));
        if (q.getQuestionContext() != null && q.getQuestionContext().survey()) {
            throw new BusinessValidationException(
                    "Survey answers require versioned applicant review");
        }
        if (value == null || value.isBlank()) {
            throw new BusinessValidationException("Answer is required");
        }
        preserve(q);
        q.answer(value.trim());
        if (approve) {
            q.approve();
        }
        QuestionResponse response = response(questions.saveAndFlush(q));
        preserve(q);
        changed(applicationId);
        return response;
    }

    @Transactional(readOnly = true)
    public boolean reusableObserved(Long applicationId, String externalId) {
        return questions
                .findByApplicationIdAndExternalQuestionKey(applicationId, externalId)
                .map(
                        q ->
                                q.getClassification() == Classification.VERIFIED_REUSABLE
                                        && q.getCanonicalQuestionKey() != null)
                .orElse(false);
    }

    public void revokeObserved(Long applicationId, String externalId) {
        questions
                .findByApplicationIdAndExternalQuestionKey(applicationId, externalId)
                .ifPresent(
                        q -> {
                            preserve(q);
                            q.revokeApprovedAnswer();
                            questions.saveAndFlush(q);
                        });
        changed(applicationId);
    }

    public QuestionResponse approve(Long id) {
        return approve(id, null);
    }

    public QuestionResponse approve(Long id, String expectedFingerprint) {
        ApplicationQuestion q = find(id);
        requireSurveyVersion(q, expectedFingerprint);
        if (q.getStatus() == Status.APPROVED
                && Objects.equals(q.getApprovedAnswer(), q.getProposedAnswer())) {
            return response(q);
        }
        try {
            q.approve();
        } catch (IllegalStateException e) {
            throw new BusinessValidationException(e.getMessage());
        }
        QuestionResponse response = response(questions.saveAndFlush(q));
        preserve(q);
        changed(q.getApplication().getId());
        return response;
    }

    public QuestionResponse reject(Long id) {
        ApplicationQuestion q = find(id);
        preserve(q);
        q.rejectSuggestion();
        QuestionResponse response = response(questions.saveAndFlush(q));
        preserve(q);
        changed(q.getApplication().getId());
        return response;
    }

    public QuestionResponse block(Long id, boolean blocked) {
        ApplicationQuestion q = find(id);
        if (blocked) {
            q.block();
        } else {
            q.unblock();
        }
        QuestionResponse response = response(questions.saveAndFlush(q));
        changed(q.getApplication().getId());
        return response;
    }

    public QuestionResponse link(Long id, Long answerId) {
        ApplicationQuestion q = find(id);
        ApprovedAnswer a =
                answers.findById(answerId)
                        .orElseThrow(
                                () -> new BusinessValidationException("Approved answer not found"));
        if (q.getCanonicalQuestionKey() == null
                || !q.getCanonicalQuestionKey().equals(a.getCanonicalKey())) {
            throw new BusinessValidationException(
                    "Approved answer canonical key must exactly match");
        }
        ApprovedAnswerResponse linked =
                answerService.findAll().stream()
                        .filter(
                                x ->
                                        x.id().equals(answerId)
                                                && x.userApproved()
                                                && x.authorityAvailable()
                                                && x.classification()
                                                        != AnswerClassification.UNKNOWN)
                        .findFirst()
                        .orElseThrow(
                                () ->
                                        new BusinessValidationException(
                                                "Approved answer is not currently available for review"));
        q.suggest(a, display(linked));
        return response(questions.saveAndFlush(q));
    }

    public QuestionResponse reconcileObserved(
            Long applicationId,
            ObservedQuestion observed,
            String canonicalKey,
            Classification classification,
            boolean mappingTrusted) {
        if (observed.getContext() != null
                && observed.getContext().survey()
                && (canonicalKey != null || mappingTrusted)) {
            throw new BusinessValidationException(
                    "Survey answers cannot use cross-form answer authority");
        }
        Application a = application(applicationId);
        ApplicationQuestion q =
                questions
                        .findByApplicationIdAndExternalQuestionKey(
                                applicationId, observed.getExternalQuestionId())
                        .orElseGet(
                                () ->
                                        canonicalKey == null
                                                        || observed.getContext() != null
                                                                && observed.getContext().survey()
                                                ? new ApplicationQuestion(
                                                        a,
                                                        null,
                                                        null,
                                                        observed.getQuestionText(),
                                                        observed.getAnswerType(),
                                                        observed.isRequired(),
                                                        classification,
                                                        Source.ATS)
                                                : questions
                                                        .findFirstByApplicationIdAndCanonicalQuestionKeyOrderByIdAsc(
                                                                applicationId, canonicalKey)
                                                        .filter(
                                                                legacy ->
                                                                        legacy
                                                                                                .getExternalQuestionKey()
                                                                                        == null
                                                                                && legacy
                                                                                                .getApprovedAnswer()
                                                                                        == null
                                                                                && legacy
                                                                                                .getProposedAnswer()
                                                                                        == null
                                                                                && legacy
                                                                                                .getStatus()
                                                                                        != Status
                                                                                                .BLOCKED
                                                                                && legacy
                                                                                                .getClassification()
                                                                                        != Classification
                                                                                                .SENSITIVE)
                                                        .orElseGet(
                                                                () ->
                                                                        new ApplicationQuestion(
                                                                                a,
                                                                                null,
                                                                                canonicalKey,
                                                                                observed
                                                                                        .getQuestionText(),
                                                                                observed
                                                                                        .getAnswerType(),
                                                                                observed
                                                                                        .isRequired(),
                                                                                classification,
                                                                                Source.ATS)));
        List<ApplicationQuestionOption> options =
                observed.getOptions().stream()
                        .map(
                                o ->
                                        new ApplicationQuestionOption(
                                                q,
                                                o.getExternalOptionId(),
                                                o.getOptionValue(),
                                                o.getOptionLabel(),
                                                o.getDisplayOrder(),
                                                o.isActive()))
                        .toList();
        preserve(q);
        q.reconcileObserved(
                observed.getExternalQuestionId(),
                canonicalKey,
                observed.getQuestionText(),
                observed.getAnswerType(),
                observed.isRequired(),
                classification,
                options,
                mappingTrusted);
        q.observationContext(observed.getContext(), observed.getQuestionFingerprint());
        if (mappingTrusted && (observed.getContext() == null || !observed.getContext().survey())) {
            suggestExact(q);
        }
        QuestionResponse response = response(questions.saveAndFlush(q));
        preserve(q);
        changed(applicationId);
        return response;
    }

    public void mappingRevoked(Long applicationId, String externalQuestionId) {
        questions
                .findByApplicationIdAndExternalQuestionKey(applicationId, externalQuestionId)
                .ifPresent(
                        q -> {
                            preserve(q);
                            q.mappingRevoked();
                            questions.saveAndFlush(q);
                        });
        changed(applicationId);
    }

    public void retireObserved(Long app, ObservedQuestion observed) {
        questions
                .findByApplicationIdAndExternalQuestionKey(app, observed.getExternalQuestionId())
                .ifPresent(
                        q -> {
                            preserve(q);
                            q.retireObserved(observed.getQuestionFingerprint());
                            questions.saveAndFlush(q);
                        });
    }

    public boolean reviewSkipped(Long id, String fingerprint) {
        return Objects.equals(find(id).getReviewSkippedFingerprint(), fingerprint);
    }

    public void skipReview(Long id, String fingerprint) {
        var q = find(id);
        if (q.isRequired() || q.getStatus() == Status.APPROVED) {
            throw new BusinessValidationException(
                    "Only unresolved optional questions may be skipped");
        }
        if (!Objects.equals(q.getObservedFingerprint(), fingerprint)) {
            throw new BusinessValidationException("Question version changed");
        }
        q.skipReview();
        questions.saveAndFlush(q);
    }

    private void changed(Long applicationId) {
        events.publishEvent(PreparationReadinessChanged.application(applicationId));
    }

    private void requireSurveyVersion(ApplicationQuestion q, String expected) {
        if (q.getQuestionContext() != null
                && q.getQuestionContext().survey()
                && !Boolean.TRUE.equals(q.getObservedActive())) {
            throw new BusinessValidationException("This survey question is no longer active");
        }
        if (q.getQuestionContext() != null
                && q.getQuestionContext().survey()
                && (expected == null || !expected.equals(q.getObservedFingerprint()))) {
            throw new BusinessValidationException(
                    "The survey question version changed. Reload and review this question.");
        }
    }

    private void validateSurveyAnswer(ApplicationQuestion q, String value) {
        if (q.getQuestionContext() == null || !q.getQuestionContext().survey()) {
            return;
        }
        if (value == null || value.isBlank()) {
            throw new BusinessValidationException("Answer is required");
        }
        try {
            switch (q.getAnswerType()) {
                case BOOLEAN -> {
                    if (!Set.of("true", "false").contains(value)) {
                        throw new IllegalArgumentException();
                    }
                }
                case NUMBER -> new java.math.BigDecimal(value);
                case SINGLE_SELECT -> {
                    if (q.getOptions().stream()
                            .noneMatch(o -> o.isActive() && o.getValue().equals(value))) {
                        throw new IllegalArgumentException();
                    }
                }
                case MULTI_SELECT -> {
                    var values =
                            new tools.jackson.databind.ObjectMapper()
                                    .readValue(value, String[].class);
                    if (values.length == 0
                            || new HashSet<>(List.of(values)).size() != values.length
                            || Arrays.stream(values)
                                    .anyMatch(
                                            v ->
                                                    q.getOptions().stream()
                                                            .noneMatch(
                                                                    o ->
                                                                            o.isActive()
                                                                                    && o.getValue()
                                                                                            .equals(
                                                                                                    v)))) {
                        throw new IllegalArgumentException();
                    }
                }
                default -> {}
            }
        } catch (Exception failure) {
            throw new BusinessValidationException(
                    "Answer does not match the inspected survey control and choices");
        }
    }

    private void suggestExact(ApplicationQuestion q) {
        if (q.getCanonicalQuestionKey() == null) {
            return;
        }
        answerService.findAll().stream()
                .filter(
                        a ->
                                a.canonicalKey().equals(q.getCanonicalQuestionKey())
                                        && a.effectiveReusable())
                .findFirst()
                .ifPresent(
                        a ->
                                answers.findById(a.id())
                                        .ifPresent(entity -> q.suggest(entity, display(a))));
    }

    private String display(ApprovedAnswerResponse a) {
        if (a.resolvedTextValue() != null) {
            return a.resolvedTextValue();
        }
        if (a.resolvedBooleanValue() != null) {
            return a.resolvedBooleanValue() ? "Yes" : "No";
        }
        if (a.resolvedNumberValue() != null) {
            return a.resolvedNumberValue().toPlainString()
                    + (a.resolvedCurrency() == null ? "" : " " + a.resolvedCurrency());
        }
        return null;
    }

    private QuestionResponse response(ApplicationQuestion q) {
        return QuestionResponse.from(q, effectiveState.assess(q));
    }

    private Application application(Long id) {
        return applications.findById(id).orElseThrow(() -> new ApplicationNotFoundException(id));
    }

    private ApplicationQuestion find(Long id) {
        return questions
                .findById(id)
                .orElseThrow(
                        () ->
                                new BusinessValidationException(
                                        "Application question not found: " + id));
    }

    private String normalize(String s) {
        return s == null || s.isBlank() ? null : s.trim().toLowerCase(Locale.ROOT);
    }
}

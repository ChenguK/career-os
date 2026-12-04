package com.chengukargbo.careeros.generation;

import com.chengukargbo.careeros.answers.*;
import com.chengukargbo.careeros.handoff.HumanActionRequest.Category;
import com.chengukargbo.careeros.humanreview.HumanReviewService;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;

/** Provider-neutral decision boundary for application questions. */
@Service
@Transactional
public class ApplicationQuestionRoutingService {
    public enum Route {
        REUSABLE_ANSWER,
        COMPANY_SPECIFIC_GENERATION,
        QUESTION_HUMAN_REVIEW,
        HUMAN_ONLY_RESPONSE_REQUIRED
    }

    public record Decision(
            Route route, Long answerId, Long humanReviewTaskId, boolean applicationScoped) {}

    private final ApprovedAnswerRepository answers;
    private final HumanReviewService reviews;

    public ApplicationQuestionRoutingService(
            ApprovedAnswerRepository answers, HumanReviewService reviews) {
        this.answers = answers;
        this.reviews = reviews;
    }

    public Decision route(
            Long applicationId,
            String canonicalKey,
            String question,
            boolean companySpecific,
            boolean humanOnly) {
        if (humanOnly) {
            var task =
                    reviews.queue(
                            applicationId,
                            null,
                            Category.REVIEW_GENERATED_WRITTEN_RESPONSE,
                            "QUESTION: "
                                    + question
                                    + " | EMPLOYER_INSTRUCTION: Complete this without AI assistance. HUMAN_ONLY_RESPONSE_REQUIRED.",
                            canonicalKey,
                            null);
            return new Decision(Route.HUMAN_ONLY_RESPONSE_REQUIRED, null, task.id(), true);
        }
        if (companySpecific) {
            return new Decision(Route.COMPANY_SPECIFIC_GENERATION, null, null, true);
        }
        String key = canonicalKey == null ? "" : canonicalKey.trim().toLowerCase(Locale.ROOT);
        var answer =
                answers.findByCanonicalKey(key)
                        .filter(
                                a ->
                                        a.getRemovedAt() == null
                                                && a.isUserApproved()
                                                && a.isReusable()
                                                && a.getClassification()
                                                        == AnswerClassification.VERIFIED_REUSABLE);
        if (answer.isPresent()) {
            return new Decision(Route.REUSABLE_ANSWER, answer.get().getId(), null, false);
        }
        var task =
                reviews.queue(
                        applicationId,
                        null,
                        Category.REVIEW_GENERATED_WRITTEN_RESPONSE,
                        "QUESTION: " + question,
                        canonicalKey,
                        null);
        return new Decision(Route.QUESTION_HUMAN_REVIEW, null, task.id(), false);
    }
}

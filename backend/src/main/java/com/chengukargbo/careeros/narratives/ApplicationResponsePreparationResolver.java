package com.chengukargbo.careeros.narratives;

import com.chengukargbo.careeros.narratives.ApplicationWritingSemantics.AnswerProvenance;
import com.chengukargbo.careeros.narratives.ApplicationWritingSemantics.EmployerWritingPolicy;
import com.chengukargbo.careeros.narratives.ApplicationWritingSemantics.QuestionIntent;
import com.chengukargbo.careeros.narratives.ApplicationWritingSemantics.ResponseReadiness;
import com.chengukargbo.careeros.narratives.NarrativeEnums.ResponseStatus;
import com.chengukargbo.careeros.preparation.ObservedQuestion;
import com.chengukargbo.careeros.questions.QuestionEnums.AnswerType;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;

/** Resolves approved application-scoped writing into exact provider controls. */
@Service
@Transactional(readOnly = true)
public class ApplicationResponsePreparationResolver {
    public record Resolution(
            boolean available,
            String value,
            QuestionIntent intent,
            AnswerProvenance provenance,
            String reason) {
        public static Resolution unavailable(String reason) {
            return new Resolution(false, null, null, null, reason);
        }
    }

    private final GeneratedApplicationResponseRepository responses;

    public ApplicationResponsePreparationResolver(
            GeneratedApplicationResponseRepository responses) {
        this.responses = responses;
    }

    public Resolution resolve(Long applicationId, ObservedQuestion question) {
        if (applicationId == null || question == null || blank(question.getExternalQuestionId())) {
            return Resolution.unavailable("MISSING_EXACT_PROVIDER_IDENTITY");
        }
        if (question.getAnswerType() != AnswerType.TEXT) {
            return Resolution.unavailable("INCOMPATIBLE_CONTROL_TYPE");
        }
        GeneratedApplicationResponse response =
                responses
                        .findByApplicationIdAndExternalControlId(
                                applicationId, question.getExternalQuestionId())
                        .orElse(null);
        if (response == null) {
            return Resolution.unavailable("NO_APPLICATION_RESPONSE");
        }
        if (!sameQuestion(response.getPromptText(), question.getQuestionText())) {
            return Resolution.unavailable("QUESTION_MEANING_DRIFTED");
        }
        if (response.getQuestionIntent() == null
                || response.getQuestionIntent() == QuestionIntent.UNKNOWN) {
            return Resolution.unavailable("UNKNOWN_SEMANTIC_IDENTITY");
        }
        if (response.getStatus() != ResponseStatus.APPROVED
                || response.getResponseReadiness() != ResponseReadiness.APPROVED) {
            return Resolution.unavailable("RESPONSE_NOT_APPROVED");
        }
        if (!policyAllows(response.getAnswerProvenance(), response.getEmployerWritingPolicy())) {
            return Resolution.unavailable("WRITING_POLICY_MISMATCH");
        }
        if (blank(response.getGeneratedText())) {
            return Resolution.unavailable("EMPTY_APPROVED_RESPONSE");
        }
        return new Resolution(
                true,
                response.getGeneratedText(),
                response.getQuestionIntent(),
                response.getAnswerProvenance(),
                "APPROVED_APPLICATION_RESPONSE");
    }

    private boolean policyAllows(AnswerProvenance provenance, EmployerWritingPolicy policy) {
        if (provenance == null || provenance == AnswerProvenance.UNKNOWN || policy == null) {
            return false;
        }
        return switch (provenance) {
            case USER_AUTHORED, IMPORTED_USER_AUTHORED -> true;
            case AI_ASSISTED ->
                    policy == EmployerWritingPolicy.AI_ALLOWED
                            || policy == EmployerWritingPolicy.AI_ASSISTANCE_ALLOWED;
            case AI_GENERATED -> policy == EmployerWritingPolicy.AI_ALLOWED;
            case UNKNOWN -> false;
        };
    }

    private boolean sameQuestion(String approvedPrompt, String observedPrompt) {
        return normalize(approvedPrompt).equals(normalize(observedPrompt))
                && !normalize(approvedPrompt).isBlank();
    }

    private String normalize(String value) {
        return value == null
                ? ""
                : value.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").trim();
    }

    private boolean blank(String value) {
        return value == null || value.isBlank();
    }
}

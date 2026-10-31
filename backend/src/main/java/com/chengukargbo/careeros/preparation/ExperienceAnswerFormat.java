package com.chengukargbo.careeros.preparation;

import java.util.Objects;
import com.chengukargbo.careeros.questions.QuestionEnums.AnswerType;

/** Interpretation of saved employer evidence, never permission to execute a control. */
public enum ExperienceAnswerFormat {
    DURATION, EXACT_CHOICE, EXPLANATION, AMBIGUOUS;

    public static ExperienceAnswerFormat inspect(ObservedQuestion question, ExperienceQuestion meaning) {
        if (question.getAnswerType() == AnswerType.NUMBER) return DURATION;
        if (question.getAnswerType() == AnswerType.SINGLE_SELECT || question.getAnswerType() == AnswerType.BOOLEAN) return EXACT_CHOICE;
        if (question.getAnswerType() != AnswerType.TEXT) return AMBIGUOUS;
        var field = question.getFieldEvidence();
        String hints = field == null ? "" : Objects.toString(field.instructions(), "") + " " + Objects.toString(field.placeholder(), "");
        String all = (question.getQuestionText() + " " + hints).toLowerCase(java.util.Locale.ROOT);
        if (field != null && "number".equalsIgnoreCase(field.inputType()) || all.matches(".*(?:numbers? only|numeric only|digits only|enter (?:only )?(?:a )?number).*")) return DURATION;
        // A text input or textarea alone says nothing about whether prose is appropriate.
        if (meaning.narrative() || all.matches(".*(?:please (?:explain|elaborate)|(?:may|can) (?:also )?(?:include|provide|add) (?:an? )?(?:explanation|context)|explanation (?:is )?(?:permitted|welcome|optional)).*")) {
            if (field != null && field.maxLength() != null && field.maxLength() < 20) return AMBIGUOUS;
            return EXPLANATION;
        }
        if (all.matches(".*(?:years|months).*experience.*")) return DURATION;
        return AMBIGUOUS;
    }
}

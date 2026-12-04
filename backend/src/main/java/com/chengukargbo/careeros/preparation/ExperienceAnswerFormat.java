package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.questions.QuestionEnums.AnswerType;

import java.util.Objects;

/** Interpretation of saved employer evidence, never permission to execute a control. */
public enum ExperienceAnswerFormat {
    DURATION,
    EXACT_CHOICE,
    EXPLANATION,
    CONTEXTUAL_DURATION,
    AMBIGUOUS;

    public boolean permitsProse() {
        return this == EXPLANATION || this == CONTEXTUAL_DURATION;
    }

    public static boolean requestsDuration(ObservedQuestion q) {
        return requestsDuration(q.getQuestionText());
    }

    public static boolean requestsDuration(String wording) {
        return wording.toLowerCase(java.util.Locale.ROOT)
                .matches(".*\\b(years|months)\\b.*experience.*");
    }

    public static ExperienceAnswerFormat inspect(
            ObservedQuestion question, ExperienceQuestion meaning) {
        return inspect(question, meaning, true);
    }

    /** Optional local wording does not establish permission or compatibility for employer execution. */
    public static ExperienceAnswerFormat forDrafting(
            ObservedQuestion question, ExperienceQuestion meaning) {
        return inspect(question, meaning, false);
    }

    public static boolean durationAnswerExecutable(ObservedQuestion question, String answer) {
        if (!requestsDuration(question) || question.getAnswerType() != AnswerType.TEXT) {
            return true;
        }
        try {
            new java.math.BigDecimal(answer);
            return true;
        } catch (RuntimeException prose) {
            var field = question.getFieldEvidence();
            return field != null
                    && (field.maxLength() == null || answer.length() <= field.maxLength())
                    && field.constraints() != null
                    && field.constraints().observed()
                    && inspect(
                                    question,
                                    ExperienceQuestion.parse(
                                                    question.getQuestionText(),
                                                    question.getAnswerType())
                                            .orElse(null))
                            .permitsProse();
        }
    }

    private static ExperienceAnswerFormat inspect(
            ObservedQuestion question,
            ExperienceQuestion meaning,
            boolean requireCompleteContract) {
        if (question.getAnswerType() == AnswerType.NUMBER) {
            return DURATION;
        }
        if (question.getAnswerType() == AnswerType.SINGLE_SELECT
                || question.getAnswerType() == AnswerType.BOOLEAN) {
            return EXACT_CHOICE;
        }
        if (question.getAnswerType() != AnswerType.TEXT) {
            return AMBIGUOUS;
        }
        var field = question.getFieldEvidence();
        String wording = question.getQuestionText().toLowerCase(java.util.Locale.ROOT);
        if (wording.matches(".*\\byears\\b.*") && wording.matches(".*\\bmonths\\b.*")) {
            return AMBIGUOUS;
        }
        if (requestsDuration(question)
                && field != null
                && field.inputType() != null
                && !java.util.Set.of("text", "textarea", "number").contains(field.inputType())) {
            return AMBIGUOUS;
        }
        String hints =
                field == null
                        ? ""
                        : Objects.toString(field.instructions(), "")
                                + " "
                                + Objects.toString(field.placeholder(), "");
        String all = (question.getQuestionText() + " " + hints).toLowerCase(java.util.Locale.ROOT);
        if (field != null && "number".equalsIgnoreCase(field.inputType())) {
            return DURATION;
        }
        boolean numericInstructions =
                all.matches(
                        ".*(?:numbers? only|numeric only|digits only|enter (?:only )?(?:a )?number).*");
        var constraints = field == null ? null : field.constraints();
        if (constraints != null) {
            String pattern = Objects.toString(constraints.pattern(), "");
            if (!pattern.isBlank() && !java.util.Set.of(".*", "^.*$").contains(pattern)) {
                return java.util.Set.of(
                                        "[0-9]+",
                                        "[0-9]*",
                                        "\\d+",
                                        "\\d*",
                                        "[0-9]+(?:\\.[0-9]+)?",
                                        "^\\d+$",
                                        "^[0-9]+$")
                                .contains(pattern)
                        ? DURATION
                        : AMBIGUOUS;
            }
            if (constraints.customError()) {
                return AMBIGUOUS;
            }
            // inputmode is a keyboard hint, not an HTML validity restriction.
        }
        if (numericInstructions) {
            return DURATION;
        }
        // Explicit instructions take precedence over a text control. Unknown patterns are not
        // interpreted as private ATS rules.
        if (meaning != null && meaning.narrative()
                || all.matches(
                        ".*(?:please (?:explain|elaborate)|(?:may|can) (?:also )?(?:include|provide|add) (?:an? )?(?:explanation|context)|explanation (?:is )?(?:permitted|welcome|optional)).*")) {
            if (field != null && field.maxLength() != null && field.maxLength() < 20) {
                return AMBIGUOUS;
            }
            return EXPLANATION;
        }
        if (requestsDuration(question)) {
            if (field != null && Integer.valueOf(0).equals(field.maxLength())) {
                return AMBIGUOUS;
            }
            if (field != null
                    && (!requireCompleteContract || constraints != null && constraints.observed())
                    && java.util.Set.of("text", "textarea")
                            .contains(Objects.toString(field.inputType(), ""))
                    && (field.maxLength() == null || field.maxLength() >= 20)) {
                return CONTEXTUAL_DURATION;
            }
            return DURATION; // A factual number remains the conservative option for incomplete
            // legacy evidence.
        }
        return AMBIGUOUS;
    }
}

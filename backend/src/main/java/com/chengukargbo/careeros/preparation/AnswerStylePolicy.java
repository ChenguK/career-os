package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.intelligence.AnswerStyle;
import com.chengukargbo.careeros.questions.QuestionEnums.AnswerType;

import java.util.*;

/** Shared local drafting policy; does not grant employer-field execution permission. */
final class AnswerStylePolicy {
    record Options(List<AnswerStyle> available, AnswerStyle recommended) {}

    static Options options(ObservedQuestion q, String format, boolean ai, boolean context) {
        var direct = new Options(List.of(AnswerStyle.DIRECT), AnswerStyle.DIRECT);
        if (!ai
                || q.getAnswerType() != AnswerType.TEXT
                || !Set.of("NARRATIVE", "CONTEXTUAL_DURATION").contains(format)) {
            return direct;
        }
        var f = q.getFieldEvidence();
        if (f == null
                || !Set.of("text", "textarea").contains(Objects.toString(f.inputType(), ""))) {
            return direct;
        }
        String all =
                (q.getQuestionText()
                                + " "
                                + Objects.toString(f.instructions(), "")
                                + " "
                                + Objects.toString(f.placeholder(), ""))
                        .toLowerCase(Locale.ROOT);
        if (all.matches("(?s).*(?:digits only|numbers? only|numeric only).*")
                || Set.of("number", "date", "email", "url", "tel")
                        .contains(Objects.toString(f.inputType(), ""))) {
            return direct;
        }
        var c = f.constraints();
        if (c != null
                && (c.customError()
                        || c.pattern() != null
                                && !Set.of("", ".*", "^.*$").contains(c.pattern()))) {
            return direct;
        }
        var available = new ArrayList<>(List.of(AnswerStyle.DIRECT, AnswerStyle.FACTUAL));
        Integer max = f.maxLength();
        if (max == null || max >= 80) {
            available.add(AnswerStyle.CONCISE);
            available.add(AnswerStyle.PROFESSIONAL);
        }
        boolean developed =
                all.matches(
                        "(?s).*(?:explain|describe|motivation|why |accomplishment|challenge|tell us|detail|background).*");
        if (developed && (max == null || max >= 300)) {
            available.add(AnswerStyle.NARRATIVE);
        }
        AnswerStyle recommended =
                available.contains(AnswerStyle.PROFESSIONAL)
                        ? (developed
                                        && all.contains("detail")
                                        && available.contains(AnswerStyle.NARRATIVE)
                                ? AnswerStyle.NARRATIVE
                                : context || format.equals("NARRATIVE")
                                        ? AnswerStyle.PROFESSIONAL
                                        : AnswerStyle.FACTUAL)
                        : AnswerStyle.FACTUAL;
        return new Options(List.copyOf(available), recommended);
    }

    static AnswerStyle select(Options options, String requested) {
        AnswerStyle style;
        try {
            style = requested == null ? options.recommended() : AnswerStyle.valueOf(requested);
        } catch (IllegalArgumentException invalid) {
            throw new com.chengukargbo.careeros.common.exception.BusinessValidationException(
                    "Choose an available answer style.");
        }
        if (!options.available().contains(style)) {
            throw new com.chengukargbo.careeros.common.exception.BusinessValidationException(
                    "This answer style is incompatible with the observed employer field. Keep your current answer or choose an available style.");
        }
        return style;
    }
}

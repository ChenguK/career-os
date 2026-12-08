package com.chengukargbo.careeros.preparation;

import tools.jackson.databind.ObjectMapper;

import java.util.*;

/** Structured values are applicant decisions, never inferred from narrative evidence. */
final class QuestionReviewValues {
    private static final ObjectMapper JSON = new ObjectMapper();

    static String valid(ObservedQuestion q, String value, boolean approvedLegacy) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return switch (q.getAnswerType()) {
                case BOOLEAN -> {
                    if (Set.of("true", "false").contains(value)) {
                        yield value;
                    }
                    if (!approvedLegacy) {
                        yield null;
                    }
                    var node = JSON.readTree(value);
                    if (!node.isObject()
                            || node.size() != 2
                            || !node.has("externalOptionId")
                            || !node.has("value")) {
                        yield null;
                    }
                    String id = node.get("externalOptionId").asString(),
                            selected = node.get("value").asString();
                    yield Set.of("true", "false").contains(id)
                                    && q.getOptions().stream()
                                            .anyMatch(
                                                    o ->
                                                            o.isActive()
                                                                    && o.getExternalOptionId()
                                                                            .equals(id)
                                                                    && o.getOptionValue()
                                                                            .equals(selected))
                            ? id
                            : null;
                }
                case NUMBER -> {
                    new java.math.BigDecimal(value);
                    yield value;
                }
                case SINGLE_SELECT ->
                        (q.getContext() == null
                                                || q.getContext().classification()
                                                        == com.chengukargbo.careeros.questions
                                                                .QuestionContext.FormClassification
                                                                .APPLICATION)
                                        && ApplicantFactSemanticResolver.ageThreshold(
                                                        q.getQuestionText())
                                                .isPresent()
                                        && Set.of("true", "false").contains(value)
                                ? value
                                : q.getOptions().stream()
                                                .anyMatch(
                                                        o ->
                                                                o.isActive()
                                                                        && o.getOptionValue()
                                                                                .equals(value))
                                        ? value
                                        : null;
                case MULTI_SELECT -> {
                    String[] values = JSON.readValue(value, String[].class);
                    yield values.length > 0
                                    && new HashSet<>(List.of(values)).size() == values.length
                                    && Arrays.stream(values)
                                            .allMatch(
                                                    v ->
                                                            q.getOptions().stream()
                                                                    .anyMatch(
                                                                            o ->
                                                                                    o.isActive()
                                                                                            && o.getOptionValue()
                                                                                                    .equals(
                                                                                                            v)))
                            ? value
                            : null;
                }
                case TEXT -> value.trim();
            };
        } catch (RuntimeException invalid) {
            return null;
        }
    }
}

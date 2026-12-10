package com.chengukargbo.careeros.preparation;

import org.springframework.stereotype.Service;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.List;

/** Converts approved semantic answers into exact provider-owned option authority before approval. */
@Service
public class ProviderOptionSelectionResolver {
    public record Selection(String externalOptionId, String value) {}

    public record Resolution(boolean available, String executableValue, String reason) {
        static Resolution unavailable(String reason) {
            return new Resolution(false, null, reason);
        }
    }

    private final ObjectMapper json;

    public ProviderOptionSelectionResolver(ObjectMapper json) {
        this.json = json;
    }

    public Resolution resolve(ObservedQuestion question, String approvedAnswer) {
        if (approvedAnswer == null || approvedAnswer.isBlank()) {
            return Resolution.unavailable("NO_APPROVED_ANSWER");
        }
        List<ObservedOption> options =
                question.getOptions().stream().filter(ObservedOption::isActive).toList();
        if (options.isEmpty()) {
            return Resolution.unavailable("NO_PROVIDER_OPTIONS");
        }
        Selection structured = parseStructured(approvedAnswer);
        if (structured != null) {
            List<ObservedOption> matches =
                    options.stream()
                            .filter(
                                    option ->
                                            option.getExternalOptionId()
                                                            .equals(structured.externalOptionId())
                                                    && option.getOptionValue()
                                                            .equals(structured.value()))
                            .toList();
            return matches.size() == 1
                    ? resolved(matches.getFirst())
                    : Resolution.unavailable("STRUCTURED_OPTION_MISMATCH");
        }
        Resolution byIdentity =
                unique(
                        options.stream()
                                .filter(o -> o.getExternalOptionId().equals(approvedAnswer))
                                .toList(),
                        "OPTION_IDENTITY_AMBIGUOUS");
        if (byIdentity != null) {
            return byIdentity;
        }
        Resolution byValue =
                unique(
                        options.stream()
                                .filter(o -> o.getOptionValue().equals(approvedAnswer))
                                .toList(),
                        "OPTION_VALUE_AMBIGUOUS");
        if (byValue != null) {
            return byValue;
        }
        if (java.util.Set.of("true", "false").contains(approvedAnswer)
                && (question.getAnswerType()
                                == com.chengukargbo.careeros.questions.QuestionEnums.AnswerType
                                        .BOOLEAN
                        || (question.getContext() == null
                                        || question.getContext().classification()
                                                == com.chengukargbo.careeros.questions
                                                        .QuestionContext.FormClassification
                                                        .APPLICATION)
                                && ApplicantFactSemanticResolver.factualBoolean(
                                        question.getQuestionText()))) {
            String label = "true".equals(approvedAnswer) ? "yes" : "no";
            var match =
                    unique(
                            options.stream()
                                    .filter(
                                            o ->
                                                    o.getOptionLabel()
                                                                    .strip()
                                                                    .equalsIgnoreCase(label)
                                                            || o.getOptionLabel()
                                                                    .strip()
                                                                    .equalsIgnoreCase(
                                                                            approvedAnswer))
                                    .toList(),
                            "BOOLEAN_OPTION_AMBIGUOUS");
            if (match != null) {
                return match;
            }
        }
        Resolution byLabel =
                unique(
                        options.stream()
                                .filter(o -> o.getOptionLabel().equals(approvedAnswer))
                                .toList(),
                        "OPTION_LABEL_AMBIGUOUS");
        return byLabel == null ? Resolution.unavailable("OPTION_NOT_FOUND") : byLabel;
    }

    private Resolution unique(List<ObservedOption> matches, String ambiguous) {
        if (matches.size() > 1) {
            return Resolution.unavailable(ambiguous);
        }
        return matches.size() == 1 ? resolved(matches.getFirst()) : null;
    }

    private Resolution resolved(ObservedOption option) {
        try {
            return new Resolution(
                    true,
                    json.writeValueAsString(
                            new Selection(option.getExternalOptionId(), option.getOptionValue())),
                    null);
        } catch (Exception failure) {
            throw new IllegalStateException(
                    "Provider option authority could not be serialized", failure);
        }
    }

    private Selection parseStructured(String value) {
        if (!value.stripLeading().startsWith("{")) {
            return null;
        }
        try {
            JsonNode node = json.readTree(value);
            String id = node.path("externalOptionId").asText("");
            JsonNode provider = node.path("value");
            if (id.isBlank() || !provider.isTextual()) {
                return new Selection("", "");
            }
            return new Selection(id, provider.asText());
        } catch (Exception failure) {
            return new Selection("", "");
        }
    }
}

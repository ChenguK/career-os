package com.chengukargbo.careeros.narratives;

import com.chengukargbo.careeros.narratives.NarrativeEnums.SemanticCategory;

import org.springframework.stereotype.Service;

import java.util.Locale;

@Service
public class NarrativeSemanticClassifier {
    public record Classification(
            SemanticCategory category, double confidence, boolean reviewRequired) {}

    private final ApplicationWritingSemantics.IntentClassifier intents;

    public NarrativeSemanticClassifier() {
        this(new ApplicationWritingSemantics.IntentClassifier());
    }

    public NarrativeSemanticClassifier(ApplicationWritingSemantics.IntentClassifier intents) {
        this.intents = intents;
    }

    public Classification classify(String label, String prompt) {
        String value =
                ((label == null ? "" : label) + " " + (prompt == null ? "" : prompt))
                        .toLowerCase(Locale.ROOT)
                        .replaceAll("[^a-z0-9]+", " ")
                        .trim();
        if (contains(value, "cover letter", "letter of interest")) {
            return high(SemanticCategory.COVER_LETTER, .98);
        }
        if (contains(
                value,
                "why this company",
                "why our company",
                "why do you want to work",
                "why join")) {
            return high(SemanticCategory.WHY_THIS_COMPANY, .91);
        }
        if (contains(
                value,
                "why this role",
                "interested in this role",
                "interested in this position",
                "motivation for this role")) {
            return high(SemanticCategory.WHY_THIS_ROLE, .91);
        }
        if (contains(
                value,
                "additional information",
                "additional comments",
                "anything else",
                "anything you d like to add",
                "anything you would like to add",
                "tell us anything else")) {
            return high(SemanticCategory.ADDITIONAL_INFORMATION, .88);
        }
        if (value.isBlank()) {
            return new Classification(SemanticCategory.CUSTOM_APPLICATION_RESPONSE, .20, true);
        }
        return new Classification(SemanticCategory.CUSTOM_APPLICATION_RESPONSE, .45, true);
    }

    public ApplicationWritingSemantics.IntentClassifier.Result intent(String label, String prompt) {
        return intents.classify(
                (label == null ? "" : label) + " " + (prompt == null ? "" : prompt));
    }

    private boolean contains(String value, String... phrases) {
        for (String phrase : phrases) {
            if (value.contains(phrase)) {
                return true;
            }
        }
        return false;
    }

    private Classification high(SemanticCategory category, double confidence) {
        return new Classification(category, confidence, false);
    }
}

package com.chengukargbo.careeros.writing;

import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.intelligence.WritingIntelligenceProvider;
import com.chengukargbo.careeros.intelligence.WritingIntelligenceService;

import java.util.*;

/** Conservative additional gate for approval without personal review. Never upgrades partial citation checks. */
final class DelegatedWritingValidation {
    private DelegatedWritingValidation() {}

    static boolean requiresPersonalReview(String preferences) {
        return Objects.toString(preferences, "")
                .toLowerCase(Locale.ROOT)
                .matches("(?s).*\\b(review|approv[a-z]*|ask)\\b.*");
    }

    static void requireSupported(
            WritingIntelligenceService.Draft draft,
            WritingIntelligenceProvider.Request current,
            String applicantName) {
        if (!Objects.equals(draft.evidencePacket().evidence(), current.evidence())
                || !Objects.equals(draft.evidencePacket().preferences(), current.preferences())) {
            reject("The writing evidence changed. Review the current draft before continuing.");
        }
        if (!draft.recommended()
                || !draft.factuality().passed()
                || draft.automaticRevision()
                || !draft.critic().criticFindings().isEmpty()) {
            reject("The draft needs factual or quality review before CareerOS can continue.");
        }
        if (current.evidence().stream().noneMatch(e -> e.kind().equals("AUTHORITATIVE_JOB_CONTEXT"))
                || current.evidence().stream().noneMatch(e -> e.kind().startsWith("APPLICANT"))) {
            reject("Verified applicant and job evidence is required.");
        }
        if (requiresPersonalReview(current.preferences())) {
            reject("Your writing instructions require personal review.");
        }
        var result = draft.revision() == null ? draft.firstDraft() : draft.revision();
        // Require entire sentences copied from authoritative applicant evidence. Matching fragments
        // cannot
        // certify connecting assertions, first-person employer claims, motivation or personal
        // judgment.
        String remainder = result.text();
        for (var claim : result.claims()) {
            var source =
                    current.evidence().stream()
                            .filter(
                                    e ->
                                            e.id().equals(claim.evidenceId())
                                                    && e.kind().startsWith("APPLICANT"))
                            .findFirst()
                            .orElse(null);
            if (source == null
                    || claim.text() == null
                    || claim.text().isBlank()
                    || !source.text().contains(claim.text())
                    || !source.text().contains(Objects.toString(claim.supportingQuote(), ""))) {
                reject("A writing claim needs personal factual review.");
            }
        }
        for (String paragraph : result.text().split("\\R+")) {
            String line = paragraph.strip();
            if (line.isEmpty()) {
                continue;
            }
            if (Set.of("Dear Hiring Manager,", "Sincerely,", "Best,", "Thank you.", applicantName)
                    .contains(line)) {
                continue;
            }
            var sentences = line.split("(?<=[.!?])\\s+");
            for (String sentence : sentences) {
                boolean supported =
                        result.claims().stream()
                                .anyMatch(
                                        c ->
                                                sentence.equals(c.text())
                                                        && current.evidence().stream()
                                                                .anyMatch(
                                                                        e ->
                                                                                e.kind()
                                                                                                .startsWith(
                                                                                                        "APPLICANT")
                                                                                        && e.id().equals(
                                                                                                        c
                                                                                                                .evidenceId())
                                                                                        && e.text()
                                                                                                .contains(
                                                                                                        sentence)));
                if (!supported) {
                    reject(
                            "The draft contains a sentence without complete verified support. Review writing to continue.");
                }
            }
        }
        if (remainder.isBlank() || !WritingReviewRules.substantiveBody(remainder)) {
            reject("A substantive document is required.");
        }
    }

    private static void reject(String message) {
        throw new BusinessValidationException(message);
    }
}

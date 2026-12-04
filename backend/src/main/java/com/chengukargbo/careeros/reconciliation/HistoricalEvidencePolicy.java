package com.chengukargbo.careeros.reconciliation;

import java.time.OffsetDateTime;
import java.util.*;

/** Deterministic policy. Applicant assertions never supply trusted verification. */
public final class HistoricalEvidencePolicy {
    private HistoricalEvidencePolicy() {}

    public enum Outcome {
        CONFIRMED_SUBMITTED,
        EXISTING_DRAFT_OR_ATTACHMENTS,
        VERIFIED_NO_APPLICATION_CHANGING_EFFECT,
        UNRESOLVED
    }

    public record Verification(
            boolean employerMatches,
            boolean jobMatches,
            boolean applicantMatches,
            boolean eventMatches,
            boolean authenticSource,
            boolean coversHistoricalRisk,
            OffsetDateTime evidenceDate,
            String method) {}

    public record Assessment(Outcome outcome, String confidence, List<String> limitations) {}

    public static Assessment assess(
            Outcome proposed, Verification v, boolean independent, boolean conflict) {
        var reasons = new ArrayList<String>();
        if (!independent) {
            reasons.add(
                    "Applicant-provided evidence requires independent verification; authenticity is not established.");
        }
        if (v == null) {
            reasons.add(
                    "Employer, requisition, applicant, event and date correlation have not been verified.");
        } else {
            if (!v.employerMatches()) {
                reasons.add("Employer identity is not verified.");
            }
            if (!v.jobMatches()) {
                reasons.add("Job or requisition identity is not verified.");
            }
            if (!v.applicantMatches()) {
                reasons.add("Applicant correlation is not verified.");
            }
            if (!v.eventMatches()) {
                reasons.add("Evidence is not correlated with the historical event.");
            }
            if (!v.authenticSource()) {
                reasons.add("Source authenticity is not verified.");
            }
            if (v.evidenceDate() == null || v.evidenceDate().isAfter(OffsetDateTime.now())) {
                reasons.add("A valid evidence date is required.");
            }
            if (v.method() == null || v.method().isBlank()) {
                reasons.add("Independent verification method is required.");
            }
            if (proposed == Outcome.VERIFIED_NO_APPLICATION_CHANGING_EFFECT
                    && !v.coversHistoricalRisk()) {
                reasons.add(
                        "Evidence does not cover answers, drafts, attachments and submission across the historical risk boundary.");
            }
        }
        if (conflict) {
            reasons.add("Conflicting evidence requires further review.");
        }
        if (proposed == Outcome.UNRESOLVED) {
            reasons.add("No conclusive historical outcome is established.");
        }
        return new Assessment(
                reasons.isEmpty() ? proposed : Outcome.UNRESOLVED,
                reasons.isEmpty() ? "INDEPENDENTLY_VERIFIED" : "REVIEW_REQUIRED",
                List.copyOf(reasons));
    }
}

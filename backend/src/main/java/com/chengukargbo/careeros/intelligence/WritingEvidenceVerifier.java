package com.chengukargbo.careeros.intelligence;

import org.springframework.stereotype.Component;

import java.util.*;
import java.util.regex.*;

@Component
public class WritingEvidenceVerifier {
    public enum ClaimStatus {
        CLAIM_REFERENCE_INVALID,
        CLAIM_UNSUPPORTED,
        CLAIM_AMBIGUOUS,
        CLAIM_SUPPORTED
    }

    public record ClaimCheck(
            String text, String evidenceId, ClaimStatus status, String explanation) {}

    public record Outcome(boolean passed, List<String> findings, List<ClaimCheck> claims) {}

    public Outcome verify(
            WritingIntelligenceProvider.Request packet, WritingIntelligenceProvider.Result draft) {
        Map<String, String> evidence = new HashMap<>();
        packet.evidence().forEach(e -> evidence.put(e.id(), e.text()));
        List<String> findings = new ArrayList<>();
        List<ClaimCheck> checks = new ArrayList<>();
        if (draft.claims().isEmpty()) {
            findings.add("Factual claim coverage has not been established");
        }
        for (var claim : draft.claims()) {
            String source = evidence.get(claim.evidenceId());
            ClaimStatus status;
            String explanation;
            if (source == null
                    || claim.supportingQuote() == null
                    || claim.supportingQuote().isBlank()
                    || !source.contains(claim.supportingQuote())) {
                status = ClaimStatus.CLAIM_REFERENCE_INVALID;
                explanation =
                        "Evidence reference cannot be resolved; this does not establish that the underlying fact is false";
            } else if (claim.text() == null
                    || claim.text().isBlank()
                    || !draft.text().contains(claim.text())) {
                status = ClaimStatus.CLAIM_REFERENCE_INVALID;
                explanation =
                        "Model supplied a paraphrase rather than an exact draft span; factual support is not decided by this formatting defect";
            } else if (source.contains(claim.text())) {
                status = ClaimStatus.CLAIM_SUPPORTED;
                explanation =
                        "Exact draft span appears in the cited source; broader implication still requires review";
            } else {
                status = ClaimStatus.CLAIM_AMBIGUOUS;
                explanation =
                        "Citation resolves but deterministic matching cannot establish semantic entailment";
            }
            checks.add(new ClaimCheck(claim.text(), claim.evidenceId(), status, explanation));
            if (status != ClaimStatus.CLAIM_SUPPORTED) {
                findings.add(status + ": " + explanation);
            }
        }
        for (String selected : draft.selectedEvidenceIds()) {
            if (!evidence.containsKey(selected)) {
                findings.add("Selected evidence is not in the supplied packet: " + selected);
            }
        }
        Matcher quantities =
                Pattern.compile(
                                "\\b\\d+(?:\\.\\d+)?\\s*(?:years?|months?|%)\\b",
                                Pattern.CASE_INSENSITIVE)
                        .matcher(draft.text());
        while (quantities.find()) {
            if (packet.evidence().stream()
                    .filter(e -> e.kind().startsWith("APPLICANT"))
                    .noneMatch(e -> e.text().contains(quantities.group()))) {
                String span = quantities.group();
                findings.add("Unsupported quantitative applicant claim: " + span);
                checks.add(
                        new ClaimCheck(
                                span,
                                null,
                                ClaimStatus.CLAIM_UNSUPPORTED,
                                "Core-extracted quantitative span has no matching applicant evidence"));
            }
        }
        String protectedText =
                FactFirstAnswer.current(packet)
                        ? FactFirstAnswer.durationSpelling(
                                FactFirstAnswer.prepare(packet), draft.text(), false)
                        : draft.text();
        if (Pattern.compile("(?i)\\b\\d+\\s+years?\\s+(?:of\\s+)?professional")
                        .matcher(draft.text())
                        .find()
                && packet.evidence().stream()
                        .noneMatch(
                                e ->
                                        e.kind().equals("APPLICANT_PROFESSIONAL_DURATION")
                                                && (protectedText.contains(e.text())
                                                        || FactFirstAnswer.current(packet)
                                                                && "CLARIFIED:DURATION"
                                                                        .equals(e.id())
                                                                && (FactFirstAnswer
                                                                                .durationClauseMatches(
                                                                                        e.text(),
                                                                                        protectedText)
                                                                        || FactFirstAnswer
                                                                                .durationClauseMatches(
                                                                                        "I have "
                                                                                                + e
                                                                                                        .text(),
                                                                                        protectedText))))) {
            findings.add("Professional duration requires separately explicit evidence");
        }
        // Nonprofessional quantities must never be promoted to professional duration.
        Matcher professional =
                Pattern.compile(
                                "(?i)\\b(\\d+(?:\\.\\d+)?)\\s+(years?|months?)\\s+(?:of\\s+)?professional")
                        .matcher(draft.text());
        while (professional.find()) {
            String quantity =
                    professional.group(1) + " " + professional.group(2).toLowerCase(Locale.ROOT);
            boolean supported =
                    packet.evidence().stream()
                            .filter(e -> e.kind().equals("APPLICANT_PROFESSIONAL_DURATION"))
                            .anyMatch(
                                    e ->
                                            e.text()
                                                            .toLowerCase(Locale.ROOT)
                                                            .contains(quantity + " of professional")
                                                    || e.text()
                                                            .toLowerCase(Locale.ROOT)
                                                            .contains(quantity + " professional")
                                                    || e.text()
                                                            .toLowerCase(Locale.ROOT)
                                                            .contains(quantity + " of paid "));
            if (!supported) {
                findings.add(
                        "Professional duration differs from the separately verified professional evidence: "
                                + quantity);
            }
        }
        return new Outcome(findings.isEmpty(), List.copyOf(findings), List.copyOf(checks));
    }

    record LabelCorrection(
            String text, String opening, String originalLabel, String employerLabel) {}

    /** Restore the employer label only within an otherwise identical zero-duration opening. */
    Optional<LabelCorrection> employerLabelCorrection(
            WritingIntelligenceProvider.Request request, String text) {
        if (!FactFirstAnswer.current(request) || !"TEXT".equals(request.controlType())) {
            return Optional.empty();
        }
        var subject =
                com.chengukargbo.careeros.preparation.ExperienceQuestion.requestedSubject(
                        request.question());
        if (subject == null || !subject.matches("[A-Za-z0-9]+/[A-Za-z0-9]+")) {
            return Optional.empty();
        }
        var parts = subject.split("/");
        var catalog = com.chengukargbo.careeros.evidence.SkillRelationshipCatalog.DEFAULT;
        if (catalog.recognize(parts[0]).size() != 1
                || catalog.recognize(parts[1]).size() != 1
                || catalog.recognize(subject).size() != 2) {
            return Optional.empty();
        }
        if (Pattern.compile("(?i)\\b(?:separately|respectively|combined|total)\\b")
                .matcher(request.question())
                .find()) {
            return Optional.empty();
        }
        var required = FactFirstAnswer.prepare(request).required();
        String exact = "0 years of professional experience with " + subject + ".";
        if (required.size() != 1
                || !required.getFirst().quote().equals(exact)
                || !"CLARIFIED:DURATION".equals(required.getFirst().evidenceId())) {
            return Optional.empty();
        }
        String variant = String.join(" or ", parts);
        String prefix = text.startsWith("I have ") ? "I have " : "";
        String opening = prefix + exact.replace(subject, variant);
        if (!text.startsWith(opening) || text.indexOf(variant, opening.length()) >= 0) {
            return Optional.empty();
        }
        return Optional.of(
                new LabelCorrection(
                        prefix + exact + text.substring(opening.length()),
                        opening,
                        variant,
                        subject));
    }

    Optional<WritingIntelligenceProvider.Result> restoreEmployerLabel(
            WritingIntelligenceProvider.Request request,
            WritingIntelligenceProvider.Result draft,
            WritingIntelligenceProvider.Result critic) {
        if (!draft.text().equals(critic.text())
                || critic.quality() == null
                || !critic.quality().grounded()
                || critic.revisionRecommended()) {
            return Optional.empty();
        }
        return employerLabelCorrection(request, draft.text())
                .map(
                        correction -> {
                            var claims =
                                    critic.claims().stream()
                                            .map(
                                                    claim -> {
                                                        if (!"CLARIFIED:DURATION"
                                                                        .equals(claim.evidenceId())
                                                                || claim.text() == null
                                                                || !correction
                                                                        .opening()
                                                                        .contains(claim.text())) {
                                                            return claim;
                                                        }
                                                        return new WritingIntelligenceProvider
                                                                .Claim(
                                                                claim.text()
                                                                        .replace(
                                                                                correction
                                                                                        .originalLabel(),
                                                                                correction
                                                                                        .employerLabel()),
                                                                claim.evidenceId(),
                                                                claim.supportingQuote());
                                                    })
                                            .toList();
                            return new WritingIntelligenceProvider.Result(
                                    correction.text(),
                                    critic.strategy(),
                                    critic.selectedEvidenceIds(),
                                    claims,
                                    critic.criticFindings(),
                                    false,
                                    null,
                                    critic.quality());
                        });
    }

    /** Semantic entailment comes from the configured critic, never from keyword overlap. */
    public Outcome reviewed(
            WritingIntelligenceProvider.Request packet,
            WritingIntelligenceProvider.Result draft,
            WritingIntelligenceProvider.Result critic) {
        if (!Objects.equals(draft.text(), critic.text())) {
            return new Outcome(
                    false,
                    List.of("CRITIC_CHANGED_DRAFT: The preserved wording was changed"),
                    List.of());
        }
        var references = verify(packet, critic);
        var findings = new ArrayList<String>();
        if (FactFirstAnswer.current(packet)) {
            var brief = FactFirstAnswer.prepare(packet);
            var allowed = new ArrayList<>(brief.required());
            allowed.addAll(brief.supporting());
            for (var claim : critic.claims()) {
                if (allowed.stream()
                        .noneMatch(
                                f ->
                                        f.evidenceId().equals(claim.evidenceId())
                                                && claim.supportingQuote() != null
                                                && (f.quote().contains(claim.supportingQuote())
                                                        || f.provenance() != null
                                                                && (Objects.equals(
                                                                                f.provenance()
                                                                                        .title(),
                                                                                claim
                                                                                        .supportingQuote())
                                                                        || String.join(
                                                                                        ", ",
                                                                                        f.provenance()
                                                                                                .technologies())
                                                                                .contains(
                                                                                        claim
                                                                                                .supportingQuote()))))) {
                    findings.add(
                            "CLAIM_REFERENCE_INVALID: This span is outside the selected applicant fact package");
                }
            }
        }

        if (FactFirstAnswer.current(packet)) {
            var brief = FactFirstAnswer.prepare(packet);
            var allowedIds = new HashSet<String>();
            brief.required().forEach(f -> allowedIds.add(f.evidenceId()));
            brief.supporting().forEach(f -> allowedIds.add(f.evidenceId()));
            if (!allowedIds.containsAll(critic.selectedEvidenceIds())) {
                findings.add(
                        "CLAIM_REFERENCE_INVALID: Selected evidence is outside the authorized answer brief");
            }
            var protectedCheck = FactFirstAnswer.check(brief, critic.text());
            if (protectedCheck.hardFailure()) {
                findings.add(protectedCheck.reason());
            }
            var catalog = com.chengukargbo.careeros.evidence.SkillRelationshipCatalog.DEFAULT;
            for (var claim : critic.claims()) {
                var source =
                        packet.evidence().stream()
                                .filter(e -> e.id().equals(claim.evidenceId()))
                                .findFirst()
                                .orElse(null);
                if (source == null) {
                    continue;
                }
                var documented =
                        catalog.recognize(
                                source.text()
                                        + " "
                                        + (source.source() == null
                                                ? ""
                                                : String.join(
                                                        " ", source.source().technologies())));
                for (String skill : catalog.recognize(claim.text())) {
                    if (catalog.data().skills().stream()
                                    .anyMatch(
                                            v ->
                                                    v.id().equals(skill)
                                                            && Set.of(
                                                                            "CLOUD_PLATFORM",
                                                                            "CLOUD_SERVICE")
                                                                    .contains(v.category()))
                            && !documented.contains(skill)) {
                        findings.add(
                                "CLAIM_UNSUPPORTED: Named platform/service is absent from this applicant source: "
                                        + skill);
                    }
                }
                String classification =
                        source.source() == null
                                ? ""
                                : Objects.toString(source.source().classification(), "");
                if (classification.matches(
                                ".*(?:PERSONAL_PROJECT|BOOTCAMP_PROJECT|TRAINING_PROJECT|TRAINING_COURSEWORK|PROJECT_PAYMENT_UNVERIFIED).*")
                        && Objects.toString(claim.text(), "")
                                .matches(
                                        "(?is).*(?:professional (?:employment|work|experience)|paid (?:employment|work)|commercial production).*")
                        && !source.text().contains(claim.text())) {
                    findings.add(
                            "CLAIM_UNSUPPORTED: Project testimony does not establish professional employment");
                }
            }
        }
        // The critic may repair citation metadata on unchanged wording. Resolved paraphrases still
        // require its explicit semantic decision; unknown references and hard contradictions cannot
        // pass.
        for (String finding : references.findings()) {
            if (!finding.startsWith("CLAIM_AMBIGUOUS:")) {
                findings.add(finding);
            }
        }
        boolean experience =
                packet.evidence().stream().anyMatch(e -> e.id().equals("CLARIFIED:DURATION"));
        for (var claim : critic.claims()) {
            var source =
                    packet.evidence().stream()
                            .filter(e -> e.id().equals(claim.evidenceId()))
                            .findFirst()
                            .orElse(null);
            if (source != null
                    && (source.kind().equals("EMPLOYER_QUESTION")
                            || experience && !source.kind().startsWith("APPLICANT"))) {
                findings.add(
                        "CLAIM_REFERENCE_INVALID: This source cannot establish applicant experience");
            }
        }
        if (critic.quality() != null && !critic.quality().grounded()) {
            findings.add("CRITIC_UNGROUNDED: The semantic review rejected factual support");
        }
        if (critic.revisionRecommended()
                && (critic.quality() == null || !critic.quality().grounded())) {
            findings.addAll(
                    critic.criticFindings().isEmpty()
                            ? List.of("CRITIC_REJECTED: A correction is required")
                            : critic.criticFindings());
        }
        var claims =
                references.claims().stream()
                        .map(
                                c ->
                                        c.status() == ClaimStatus.CLAIM_AMBIGUOUS
                                                        && (critic.quality() != null
                                                                ? critic.quality().grounded()
                                                                : !critic.revisionRecommended())
                                                ? new ClaimCheck(
                                                        c.text(),
                                                        c.evidenceId(),
                                                        ClaimStatus.CLAIM_SUPPORTED,
                                                        "Configured LLM critic confirmed semantic support; source references and quantitative checks passed")
                                                : c)
                        .toList();
        return new Outcome(findings.isEmpty(), List.copyOf(findings), claims);
    }
}

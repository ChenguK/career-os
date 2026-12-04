package com.chengukargbo.careeros.writing;

import static com.chengukargbo.careeros.intelligence.WritingIntelligenceProvider.*;

import com.chengukargbo.careeros.intelligence.CurrentClaimValidator;

import java.util.*;

/** Durable pre-inference constraints, serialized in the existing immutable request ledger. */
public record SemanticRepairContext(
        Long revisionId, List<Target> targets, String preferences, String acceptedSurroundingText) {
    public enum Mode {
        PARAPHRASE,
        FACTUAL_REPAIR,
        RELATIONSHIP_REPAIR
    }

    public record Target(
            String original,
            Mode repairMode,
            String validationStatus,
            List<Evidence> applicantEvidence,
            List<Evidence> employerEvidence,
            List<String> supportedMeanings,
            List<String> supersededMeanings,
            List<String> unsupportedRelationships,
            List<String> prohibitedTransformations) {}

    public static SemanticRepairContext build(
            Long revision,
            String draft,
            String preferences,
            List<CurrentWritingEvidenceService.DraftIssue> issues,
            List<Evidence> evidence) {
        List<Target> targets = new ArrayList<>();
        for (var issue : issues) {
            if (!draft.contains(issue.passage())
                    || targets.stream().anyMatch(t -> t.original().contains(issue.passage()))) {
                continue;
            }
            Mode mode =
                    switch (issue.status()) {
                        case "SUPPORTED" -> Mode.PARAPHRASE;
                        case "PARTIALLY_SUPPORTED" -> Mode.RELATIONSHIP_REPAIR;
                        default -> Mode.FACTUAL_REPAIR;
                    };
            var applicants =
                    evidence.stream()
                            .filter(e -> e.kind().startsWith("APPLICANT"))
                            .filter(e -> relevant(issue.passage(), e, mode))
                            .toList();
            if (applicants.isEmpty()) {
                throw new Failure(
                        "REPAIR_EVIDENCE_UNAVAILABLE",
                        "CareerOS cannot resolve current applicant facts for this passage. Edit it or restore evidence before requesting assistance.");
            }
            var jobs =
                    mode == Mode.RELATIONSHIP_REPAIR
                            ? evidence.stream()
                                    .filter(e -> e.kind().equals("AUTHORITATIVE_JOB_CONTEXT"))
                                    .toList()
                            : List.<Evidence>of();
            targets.add(
                    new Target(
                            issue.passage(),
                            mode,
                            issue.status(),
                            applicants,
                            jobs,
                            applicants.stream().map(Evidence::text).toList(),
                            mode == Mode.FACTUAL_REPAIR
                                    ? List.of(issue.passage(), issue.explanation())
                                    : List.of(),
                            mode == Mode.RELATIONSHIP_REPAIR
                                    ? List.of(issue.explanation())
                                    : List.of(),
                            List.of(
                                    "Do not preserve unsupported meaning, including equivalent paraphrases.",
                                    "Maintenance/enhancement of an existing asset does not establish construction, rebuilding or replacement.",
                                    "Employer requirements cannot establish applicant accomplishments or experience.",
                                    "Technology overlap is not exact equivalence; distinct frameworks are not interchangeable.",
                                    "Projects, training and skills do not establish professional duration.",
                                    "Do not introduce unsupported leadership, metrics, best-practice outcomes or work-style assertions.")));
        }
        String surrounding = draft;
        for (var t : targets) {
            surrounding = surrounding.replace(t.original(), "[CURRENT REPAIR TARGET]");
        }
        return new SemanticRepairContext(revision, List.copyOf(targets), preferences, surrounding);
    }

    private static boolean relevant(String passage, Evidence source, Mode mode) {
        if (mode == Mode.RELATIONSHIP_REPAIR) {
            return source.kind().equals("APPLICANT_PROJECT")
                    || source.kind().equals("APPLICANT_SUMMARY");
        }
        try {
            var tree = new tools.jackson.databind.ObjectMapper().readTree(source.text());
            String name = tree.path("employer").asText(tree.path("name").asText());
            if (!name.isBlank()) {
                return passage.toLowerCase(Locale.ROOT).contains(name.toLowerCase(Locale.ROOT));
            }
        } catch (Exception plain) {
            /* Plain knowledge is matched conservatively below. */
        }
        var overlap = new HashSet<>(CurrentClaimValidator.atoms(passage));
        overlap.retainAll(CurrentClaimValidator.atoms(source.text()));
        return overlap.size() > 4;
    }
}

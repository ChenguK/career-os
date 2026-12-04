package com.chengukargbo.careeros.intelligence;

import static com.chengukargbo.careeros.intelligence.CurrentClaimValidator.Status;
import static com.chengukargbo.careeros.intelligence.WritingIntelligenceProvider.Evidence;

import com.chengukargbo.careeros.writing.SemanticWritingReviewService.Proposal;

import org.springframework.stereotype.Component;

import java.util.*;
import java.util.regex.Pattern;

/** Deletion only. Never generates prose, substitutes predicates, or upgrades its own proof. */
@Component
public class PartialWritingSuggestionSalvage {
    public static final String VERSION = "subtract-supported-prose-2";

    public record RemovedSpan(int start, int end, String text, String reason) {}

    public record Attempt(
            String version,
            String sourceProposalKey,
            Long sourceStepId,
            Long sourceProposalId,
            String currentEvidenceFingerprint,
            String candidate,
            List<RemovedSpan> removedSpans,
            List<String> mechanicalCleanup,
            String outcome,
            String explanation,
            CompositeWritingEvidenceValidator.Support validation) {}

    private final CompositeWritingEvidenceValidator validator;

    public PartialWritingSuggestionSalvage(CompositeWritingEvidenceValidator validator) {
        this.validator = validator;
    }

    public Attempt attempt(
            Proposal source,
            CompositeWritingEvidenceValidator.Support proof,
            List<Evidence> evidence,
            String key,
            Long step,
            Long proposalId,
            String fingerprint) {
        if (proof.status() == Status.SUPPORTED
                || proof.components().stream().noneMatch(c -> c.status() == Status.SUPPORTED)) {
            return withheld(
                    key,
                    step,
                    proposalId,
                    fingerprint,
                    List.of(),
                    "There are no separable supported and unsupported components.");
        }
        List<RemovedSpan> unsupported = new ArrayList<>();
        for (var c : proof.components()) {
            if (c.status() != Status.SUPPORTED) {
                int start = source.replacement().indexOf(c.text());
                if (start < 0 || source.replacement().indexOf(c.text(), start + 1) >= 0) {
                    return withheld(
                            key,
                            step,
                            proposalId,
                            fingerprint,
                            unsupported,
                            "Unsupported meaning has no unambiguous deletion span.");
                }
                unsupported.add(
                        new RemovedSpan(
                                start, start + c.text().length(), c.text(), c.explanation()));
            }
        }
        String original = source.replacement();
        // First try dropping complete affected sentences. This cannot leave a dependent clause
        // behind.
        List<RemovedSpan> sentences = new ArrayList<>();
        int begin = 0;
        var boundaries = Pattern.compile("[.!?](?=\\s+[A-Z]|$)").matcher(original);
        while (boundaries.find()) {
            int end = boundaries.end();
            final int from = begin, to = end;
            if (unsupported.stream().anyMatch(s -> s.start() < to && s.end() > from)) {
                sentences.add(
                        new RemovedSpan(
                                from,
                                to,
                                original.substring(from, to),
                                "Sentence contains unsupported meaning."));
            }
            begin = end;
        }
        if (begin < original.length()) {
            final int from = begin;
            if (unsupported.stream().anyMatch(s -> s.end() > from)) {
                sentences.add(
                        new RemovedSpan(
                                from,
                                original.length(),
                                original.substring(from),
                                "Sentence contains unsupported meaning."));
            }
        }
        var result = validate(source, evidence, key, step, proposalId, fingerprint, sentences);
        if (result != null) {
            return result;
        }
        // Then try the exact component spans. Coherence and independent evidence must both pass.
        result = validate(source, evidence, key, step, proposalId, fingerprint, unsupported);
        return result != null
                ? result
                : withheld(
                        key,
                        step,
                        proposalId,
                        fingerprint,
                        unsupported,
                        "Deletion leaves a fragment or dependent clause, or the remaining meaning is not fully supported. New wording would be required.");
    }

    private Attempt validate(
            Proposal source,
            List<Evidence> evidence,
            String key,
            Long step,
            Long id,
            String fingerprint,
            List<RemovedSpan> removed) {
        if (removed.isEmpty()) {
            return null;
        }
        String original = source.replacement();
        StringBuilder text = new StringBuilder();
        int cursor = 0;
        for (var span :
                removed.stream().sorted(Comparator.comparingInt(RemovedSpan::start)).toList()) {
            if (span.start() < cursor) {
                continue;
            }
            text.append(original, cursor, span.start());
            cursor = span.end();
        }
        text.append(original.substring(cursor));
        String candidate =
                text.toString()
                        .trim()
                        .replaceAll("\\s+([,;.!?])", "$1")
                        .replaceAll("[,;]\\s*([.!?])", "$1")
                        .replaceAll("\\s{2,}", " ");
        if (!coherent(candidate)
                || candidate.contains("—")
                || candidate.matches(
                        "(?is).*\\b(years?|months?|weeks?|days?|hours?|duration)\\b.*")) {
            return null;
        }
        var derived =
                new Proposal(
                        source.category(),
                        source.original(),
                        candidate,
                        source.reason(),
                        source.evidenceIds(),
                        source.claims(),
                        source.repairMode());
        var proof = validator.evaluate(derived, evidence);
        if (proof.status() != Status.SUPPORTED || !boundedRelationships(proof)) {
            return null;
        }
        return new Attempt(
                VERSION,
                key,
                step,
                id,
                fingerprint,
                candidate,
                List.copyOf(removed),
                List.of("Trim whitespace and remove stranded delimiter punctuation only."),
                "SUPPORTED",
                "Unsupported meaning was removed; remaining existing prose was independently validated.",
                proof);
    }

    private boolean coherent(String text) {
        if (text.isBlank() || text.matches("(?is).*[,;]\\s*[,;].*")) {
            return false;
        }
        // Intentionally bounded independent-clause forms. No participle-to-finite-verb conversion.
        for (String sentence : text.split("(?<=[.!?])\\s+(?=[A-Z])")) {
            String n = WritingReferenceNormalization.normalize(sentence);
            if (!n.matches(
                    "(?:at [a-z0-9 '.-]+ |in (?:the )?[a-z0-9 '.-]+ project )?i (?:have|used|use|updated|maintained|built|designed|developed|created|connected)\\b.*")) {
                return false;
            }
            if (n.matches("(?s).*[,;]\\s*(?:giving|which|and)?\\s*$")) {
                return false;
            }
        }
        return true;
    }

    private boolean boundedRelationships(CompositeWritingEvidenceValidator.Support proof) {
        var relationships =
                proof.components().stream()
                        .filter(c -> c.kind().equals("TECHNOLOGY_RELATIONSHIP"))
                        .toList();
        if (relationships.isEmpty()) {
            return true;
        }
        var companies =
                proof.frames().stream()
                        .filter(f -> f.role().equals("EMPLOYER") && f.field().equals("company"))
                        .map(f -> WritingReferenceNormalization.normalize(f.text()))
                        .distinct()
                        .toList();
        if (companies.size() != 1 || proof.relationship() == null) {
            return false;
        }
        String technology =
                proof.relationship().overlap().stream()
                        .map(WritingReferenceNormalization::normalize)
                        .sorted(Comparator.comparingInt(String::length).reversed())
                        .map(Pattern::quote)
                        .reduce((a, b) -> a + "|" + b)
                        .orElse("(?!)");
        String item = "(?:" + technology + ")(?:-based services)?";
        String shape =
                "(?:i have|giving me) (?:practical |hands-on )?experience with (?:several|some) of the technologies "
                        + Pattern.quote(companies.getFirst())
                        + " (?:uses|requires) (?:such as|including) "
                        + item
                        + "(?: (?:and )?"
                        + item
                        + ")*";
        // Coverage grammar is an additional fail-closed gate, not factual proof. The frame
        // validator above remains mandatory.
        return relationships.stream()
                .allMatch(c -> WritingReferenceNormalization.normalize(c.text()).matches(shape));
    }

    private Attempt withheld(
            String key,
            Long step,
            Long id,
            String fingerprint,
            List<RemovedSpan> removed,
            String reason) {
        return new Attempt(
                VERSION,
                key,
                step,
                id,
                fingerprint,
                null,
                List.copyOf(removed),
                List.of(),
                "WITHHELD",
                reason,
                null);
    }
}

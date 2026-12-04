package com.chengukargbo.careeros.intelligence;

import static com.chengukargbo.careeros.intelligence.WritingIntelligenceProvider.*;

import org.springframework.stereotype.Component;

import tools.jackson.databind.ObjectMapper;

import java.util.*;
import java.util.regex.*;

/** Bounded, conservative fact-frame entailment, not an exhaustive semantic proof or an LLM. */
@Component
public class CurrentClaimValidator {
    public enum Status {
        SUPPORTED,
        SUPERSEDED,
        JOB_EVIDENCE_MISMATCH,
        PARTIALLY_SUPPORTED,
        UNSUPPORTED,
        UNVERIFIABLE
    }

    public record Assessment(
            String text, String kind, Status status, String evidenceId, String explanation) {}

    private final ObjectMapper json;

    public CurrentClaimValidator(ObjectMapper json) {
        this.json = json;
    }

    public Evidence currentSource(Evidence historical, List<Evidence> current) {
        if (historical == null) {
            return null;
        }
        var same = current.stream().filter(e -> e.id().equals(historical.id())).findFirst();
        if (same.isPresent()) {
            return same.get();
        }
        if (historical.id().startsWith("RESUME:")) {
            try {
                var old = json.readTree(historical.text());
                String entity = old.path("employer").asText(old.path("name").asText());
                String title = old.path("title").asText();
                if (entity.isBlank()) {
                    return current.stream()
                            .filter(e -> e.kind().equals(historical.kind()))
                            .findFirst()
                            .orElse(null);
                }
                return current.stream()
                        .filter(e -> e.kind().equals(historical.kind()))
                        .filter(
                                e -> {
                                    try {
                                        var candidate = json.readTree(e.text());
                                        return entity.equals(
                                                        candidate
                                                                .path("employer")
                                                                .asText(
                                                                        candidate
                                                                                .path("name")
                                                                                .asText()))
                                                && title.equals(candidate.path("title").asText());
                                    } catch (Exception invalid) {
                                        return false;
                                    }
                                })
                        .findFirst()
                        .orElse(null);
            } catch (Exception invalid) {
                return null;
            }
        }
        return current.stream()
                .filter(e -> e.kind().equals(historical.kind()))
                .findFirst()
                .orElse(null);
    }

    public Assessment assess(String text, Evidence old, List<Evidence> current) {
        String kind =
                jobClaim(text)
                        ? "JOB_FACT"
                        : text.matches(
                                        "(?is).*(exact stack|closely mirrors|aligns|alignment|prepares|equips|reinforced|reinforcing).*")
                                ? "RELATIONSHIP_OR_INFERENCE"
                                : "APPLICANT_FACT";
        Evidence source = currentSource(old, current);
        if (old != null
                && !old.kind().startsWith("APPLICANT")
                && !old.kind().equals("AUTHORITATIVE_JOB_CONTEXT")) {
            return new Assessment(
                    text,
                    kind,
                    Status.UNVERIFIABLE,
                    null,
                    "Style references guide expression; they cannot establish applicant facts.");
        }
        if (old != null
                && old.kind().equals("AUTHORITATIVE_JOB_CONTEXT")
                && !"JOB_FACT".equals(kind)) {
            return new Assessment(
                    text,
                    kind,
                    Status.JOB_EVIDENCE_MISMATCH,
                    source == null ? null : source.id(),
                    "This source describes what the employer wants, not evidence that you have done it.");
        }
        if (text.matches("(?is).*\\bexact\\s+(stack|match)\\b.*")) {
            return new Assessment(
                    text,
                    kind,
                    Status.PARTIALLY_SUPPORTED,
                    source == null ? null : source.id(),
                    technologyExplanation(current));
        }
        if (text.matches(
                        "(?is).*\\bprofessional\\b.*\\b(years?|months?|duration)\\b.*|.*\\b(years?|months?)\\b.*\\bprofessional\\b.*")
                && current.stream()
                        .noneMatch(
                                e ->
                                        e.kind().equals("APPLICANT_PROFESSIONAL_DURATION")
                                                && entails(text, e.text()))) {
            return new Assessment(
                    text,
                    kind,
                    Status.UNSUPPORTED,
                    null,
                    "General skills, training, projects and employment dates do not establish professional duration for a particular technology.");
        }
        if (source == null) {
            return new Assessment(
                    text,
                    kind,
                    Status.UNVERIFIABLE,
                    null,
                    "No current authoritative source can be resolved for this claim.");
        }
        String fact =
                "JOB_FACT".equals(kind)
                        ? text.replaceFirst(
                                "(?i)^(the )?(employer|company|team|role|you) (wants?|needs?|requires?)\\s+",
                                "")
                        : text;
        if (entails(fact, source.text())) {
            return new Assessment(
                    text,
                    kind,
                    Status.SUPPORTED,
                    source.id(),
                    "Supported by current authoritative "
                            + source.kind().toLowerCase(Locale.ROOT).replace('_', ' ')
                            + " evidence; paraphrasing does not require identical wording.");
        }
        Set<String> claim = atoms(text), facts = new LinkedHashSet<>();
        factFrames(source.text()).forEach(f -> facts.addAll(atoms(f)));
        if (old != null && !old.text().equals(source.text()) && entails(text, old.text())) {
            return new Assessment(
                    text,
                    kind,
                    Status.SUPERSEDED,
                    source.id(),
                    "The older source supported this wording, but the current résumé no longer does. Construction/replacement is not established by maintenance or enhancement of an existing platform.");
        }
        if (claim.contains("construct")
                && !facts.contains("construct")
                && facts.contains("maintain")) {
            return new Assessment(
                    text,
                    kind,
                    Status.SUPERSEDED,
                    source.id(),
                    "Current evidence describes maintaining or enhancing an existing asset, not creating, rebuilding or replacing it.");
        }
        Set<String> missing = new LinkedHashSet<>(claim);
        missing.removeAll(facts);
        return new Assessment(
                text,
                kind,
                claim.stream().anyMatch(facts::contains)
                        ? Status.PARTIALLY_SUPPORTED
                        : Status.UNVERIFIABLE,
                source.id(),
                "The source supports only part of this claim. Unestablished meaning: "
                        + String.join(", ", missing)
                        + ". Citation or token overlap alone is not factual proof.");
    }

    private boolean jobClaim(String text) {
        return text.matches(
                        "(?is).*(employer|company|team|role|you|your)\\b.*\\b(want|wants|require|requires|need|needs|seeking|looking).*|.*\\b(requirement|requirements)\\b.*")
                && !text.matches("(?is).*\\b(I|my|built|written|developed)\\b.*");
    }

    public static boolean entails(String claim, String source) {
        var wanted = atoms(claim);
        return !wanted.isEmpty()
                && factFrames(source).stream().anyMatch(frame -> atoms(frame).containsAll(wanted));
    }

    /** Keep unrelated employment bullets independent. Titles/dates are not evidence of accomplishments. */
    private static List<String> factFrames(String source) {
        try {
            var data = new ObjectMapper().readTree(source);
            if (data.isObject()) {
                List<String> frames = new ArrayList<>();
                String entity = data.path("employer").asText(data.path("name").asText());
                for (String field : List.of("responsibilities", "achievements")) {
                    if (data.path(field).isArray()) {
                        data.path(field).forEach(v -> frames.add(entity + " " + v.asText()));
                    }
                }
                if (data.path("description").isString()) {
                    for (String line : data.path("description").asText().split("\\n")) {
                        frames.add(entity + " " + line + " " + data.path("technologies"));
                    }
                }
                if (!frames.isEmpty()) {
                    return frames;
                }
                if (data.path("technologies").isArray()) {
                    return List.of(entity + " " + data.path("technologies").toString());
                }
            }
            if (data.isArray()) {
                return List.of(source);
            }
        } catch (Exception plain) {
            /* A digest-bound plain knowledge/source passage is already a single frame. */
        }
        return List.of(source);
    }

    public static String technologyExplanation(List<Evidence> current) {
        Set<String> job = new LinkedHashSet<>(), applicant = new LinkedHashSet<>();
        for (var e : current) {
            if (e.kind().equals("AUTHORITATIVE_JOB_CONTEXT")) {
                job.addAll(technologies(e.text()));
            }
            if (e.kind().equals("APPLICANT_PROJECT")
                    || e.kind().equals("APPLICANT_EMPLOYMENT")
                    || e.kind().equals("APPLICANT_SUMMARY")) {
                applicant.addAll(technologies(e.text()));
            }
        }
        var missing = new LinkedHashSet<>(job);
        missing.removeAll(applicant);
        return "Supported applicant technologies: "
                + String.join(", ", applicant)
                + ". Employer technologies not established by current résumé experience evidence: "
                + (missing.isEmpty()
                        ? "no missing known technology detected, but broader exact-stack implications still require review"
                        : String.join(", ", missing))
                + ". FastAPI and Django are distinct frameworks; listed skills do not establish professional duration.";
    }

    private static Set<String> technologies(String text) {
        Set<String> result = new LinkedHashSet<>();
        for (String technology :
                List.of(
                        "React",
                        "TypeScript",
                        "Python",
                        "FastAPI",
                        "Django",
                        "PostgreSQL",
                        "Vue.js",
                        "JavaScript",
                        "Node.js",
                        "Express.js",
                        "MongoDB",
                        "Java",
                        "Spring",
                        "AWS",
                        "Docker")) {
            if (Pattern.compile("(?i)(?<![a-z])" + Pattern.quote(technology) + "(?![a-z])")
                    .matcher(text)
                    .find()) {
                result.add(technology);
            }
        }
        return result;
    }

    private static final Set<String> STOP =
            Set.of(
                    "i", "my", "a", "an", "the", "and", "or", "with", "using", "use", "to", "of",
                    "for", "in", "on", "that", "which", "as", "by", "have", "has", "had", "it",
                    "its", "this", "those", "their", "they", "them", "me", "at", "also", "before",
                    "through", "into", "from", "up", "more", "was", "is", "are", "be", "been");

    public static Set<String> atoms(String value) {
        String cleaned = value.toLowerCase(Locale.ROOT).replaceAll("[‐‑‒–—]", "-");
        Set<String> result = new LinkedHashSet<>();
        var words = Pattern.compile("[a-z0-9]+(?:\\.[a-z]+)?").matcher(cleaned);
        while (words.find()) {
            String word = words.group();
            if (STOP.contains(word)) {
                continue;
            }
            word =
                    switch (word) {
                        case "built",
                                        "build",
                                        "building",
                                        "created",
                                        "creating",
                                        "create",
                                        "developed",
                                        "developing",
                                        "develop",
                                        "rebuilt",
                                        "rebuild",
                                        "replaced",
                                        "replace" ->
                                "construct";
                        case "maintained", "maintaining", "maintain", "maintenance" -> "maintain";
                        case "improved",
                                        "improving",
                                        "improve",
                                        "enhanced",
                                        "enhancing",
                                        "enhance",
                                        "improvements",
                                        "enhancement" ->
                                "improve";
                        case "partnered",
                                        "partnering",
                                        "partner",
                                        "coordinated",
                                        "coordinating",
                                        "coordinate",
                                        "coordination" ->
                                "collaborate";
                        case "automated", "automating", "automate", "automation" -> "automate";
                        case "cutting", "cut", "reduced", "reducing", "reduce" -> "reduce";
                        case "impacted", "impact", "affected", "affect" -> "affect";
                        case "acting", "acted", "serving", "served", "serve" -> "serve";
                        case "designed", "designing", "design" -> "design";
                        case "freeing", "freed", "free" -> "free";
                        case "site", "sites", "platform", "storefront", "website", "websites" ->
                                "platform";
                        case "apps", "app", "application", "applications" -> "application";
                        default -> word;
                    };
            if (word.endsWith("s")
                    && !Set.of("postgresql", "typescript", "javascript", "cross", "process")
                            .contains(word)
                    && word.length() > 4) {
                word = word.substring(0, word.length() - 1);
            }
            result.add(word);
        }
        return result;
    }
}

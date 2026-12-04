package com.chengukargbo.careeros.evidence;

import static com.chengukargbo.careeros.intelligence.WritingIntelligenceProvider.*;

import com.chengukargbo.careeros.intelligence.*;
import com.chengukargbo.careeros.preparation.*;

import java.util.*;

/** Question-aware selection over canonical source records, not a store or prose generator. */
public final class QuestionEvidenceSelection {
    public record Intent(
            String requestedPhrase,
            Set<String> requestedSkills,
            boolean professionalDuration,
            boolean comparableInvited,
            boolean learningInvited,
            boolean supportingAllowed,
            boolean broadNarrative,
            String reason) {}

    public record Relevance(
            String kind,
            int score,
            List<SkillRelationshipCatalog.Connection> connections,
            String reason) {}

    public record Selected(
            String evidenceId,
            String quote,
            String classification,
            EvidenceSource provenance,
            Relevance relevance) {}

    public record Selection(
            String catalogVersion, Intent intent, List<Selected> facts, List<String> omissions) {}

    private final SkillRelationshipCatalog catalog;

    public QuestionEvidenceSelection() {
        this(SkillRelationshipCatalog.DEFAULT);
    }

    public QuestionEvidenceSelection(SkillRelationshipCatalog catalog) {
        this.catalog = catalog;
    }

    public Intent interpret(String question, String type, AnswerField field, AnswerStyle style) {
        String text = Objects.toString(question, "").toLowerCase(Locale.ROOT);
        var requested = new LinkedHashSet<>(catalog.recognize(question));
        requested.remove("adaptability");
        String phrase = ExperienceQuestion.requestedSubject(question);
        boolean credential =
                text.matches("(?s).*(?:certification|certified|licen[cs]e|credential).*");
        var mapped =
                new ApplicantFactSemanticResolver()
                        .resolve(
                                question,
                                com.chengukargbo.careeros.questions.QuestionEnums.AnswerType.TEXT);
        boolean structured =
                !"TEXT".equals(type)
                        || mapped.identity() != null
                                && mapped.identity()
                                        != ApplicantFactSemanticResolver.Identity
                                                .EXPERIENCE_DURATION
                                && !mapped.requiresHumanConfirmation();
        boolean nativeProse =
                field != null
                        && Set.of("text", "textarea")
                                .contains(Objects.toString(field.inputType(), ""))
                        && (field.pattern() == null
                                || Set.of("", ".*", "^.*$").contains(field.pattern()))
                        && (field.maxLength() == null || field.maxLength() >= 80);
        boolean allowed =
                !structured
                        && !credential
                        && nativeProse
                        && Set.of(
                                        AnswerStyle.CONCISE,
                                        AnswerStyle.PROFESSIONAL,
                                        AnswerStyle.NARRATIVE)
                                .contains(style)
                        && !text.matches(
                                "(?s).*(?:numbers? only|digits only|only the number|exact answer only).*");
        boolean broad =
                requested.isEmpty()
                        && text.matches(
                                "(?s)(?:please )?(?:describe|summarize|explain|tell us about) (?:your )?(?:projects|experience|accomplishments|background)[?.]*");
        return new Intent(
                phrase,
                Set.copyOf(requested),
                ExperienceAnswerFormat.requestsDuration(question)
                        && ExperienceQuestion.category(question)
                                == ExperienceQuestion.Category.PROFESSIONAL,
                text.matches("(?s).*(?:comparable|related|similar|equivalent|transferable).*")
                        || allowed,
                text.matches("(?s).*(?:learn|adapt|transition).*"),
                allowed,
                broad,
                allowed
                        ? "Explanatory text and selected style permit scoped supporting facts"
                        : "Structured value, credential, field constraint or selected style excludes supporting narrative");
    }

    public Relevance assess(Intent intent, String quote, List<String> technologies) {
        var quoteSkills = catalog.recognize(quote);
        var sourceSkills = catalog.recognize(quote + " " + String.join(" ", technologies));
        var connections = new ArrayList<SkillRelationshipCatalog.Connection>();
        for (String source : sourceSkills) {
            for (String target : intent.requestedSkills()) {
                catalog.connect(source, target)
                        .filter(
                                c ->
                                        quoteSkills.contains(source)
                                                || catalog.data().skills().stream()
                                                        .filter(s -> s.id().equals(source))
                                                        .flatMap(s -> s.taskSignals().stream())
                                                        .anyMatch(
                                                                signal ->
                                                                        (" "
                                                                                        + SkillRelationshipCatalog
                                                                                                .normalize(
                                                                                                        quote)
                                                                                        + " ")
                                                                                .contains(
                                                                                        " "
                                                                                                + SkillRelationshipCatalog
                                                                                                        .normalize(
                                                                                                                signal)
                                                                                                + " ")))
                        .ifPresent(connections::add);
            }
        }
        var best =
                connections.stream()
                        .max(Comparator.comparingInt(c -> tier(c.kind()) + c.strength()));
        if (best.isPresent()) {
            var connection = best.get();
            String kind =
                    connection.kind().equals("DIRECT")
                            ? "DIRECT"
                            : connection.kind().equals("COMPARABLE")
                                    ? "COMPARABLE"
                                    : "GENERAL_SUPPORT";
            return new Relevance(
                    kind,
                    tier(connection.kind()) + connection.strength(),
                    List.of(connection),
                    "Documented source association; related capabilities never establish requested-platform use, paid employment or duration");
        }
        String target = SkillRelationshipCatalog.normalize(intent.requestedPhrase());
        String text =
                " "
                        + SkillRelationshipCatalog.normalize(
                                quote + " " + String.join(" ", technologies))
                        + " ";
        if (intent.requestedSkills().isEmpty()
                && !target.isBlank()
                && text.contains(" " + target + " ")) {
            return new Relevance(
                    "DIRECT",
                    900,
                    List.of(),
                    "Exact named source; no alias, category or professional-duration inference");
        }
        if (intent.learningInvited()
                && sourceSkills.contains("adaptability")
                && quote.strip().split("\\s+").length >= 7) {
            return new Relevance(
                    "GENERAL_SUPPORT",
                    250,
                    List.of(),
                    "Documented learning/adaptation example; not proof of the requested skill");
        }
        if (intent.broadNarrative()) {
            return new Relevance(
                    "GENERAL_SUPPORT",
                    300,
                    List.of(),
                    "Broad question; canonical contribution is context, not a requested qualification");
        }
        return new Relevance(
                "UNKNOWN",
                0,
                List.of(),
                "No documented direct or reviewed capability relationship");
    }

    private boolean repeatsProtectedDuration(
            Intent intent, String protectedDuration, String quote) {
        String subject = Objects.toString(intent.requestedPhrase(), "");
        if (subject.isBlank() || !protectedDuration.endsWith(" with " + subject + ".")) {
            return false;
        }
        String prefix =
                protectedDuration.substring(0, protectedDuration.length() - subject.length() - 1);
        String statement =
                quote.startsWith("I have ") ? quote.substring("I have ".length()) : quote;
        if (!statement.startsWith(prefix) || !statement.endsWith(".")) {
            return false;
        }
        String mentioned = statement.substring(prefix.length(), statement.length() - 1);
        return mentioned.equals(subject)
                || intent.requestedSkills().size() == 1
                        && catalog.recognize(mentioned).equals(intent.requestedSkills())
                        && catalog.data().skills().stream()
                                .filter(skill -> intent.requestedSkills().contains(skill.id()))
                                .flatMap(skill -> skill.aliases().stream())
                                .anyMatch(
                                        alias ->
                                                SkillRelationshipCatalog.normalize(alias)
                                                        .equals(
                                                                SkillRelationshipCatalog.normalize(
                                                                        mentioned)));
    }

    // A small ranking bonus within the existing relevance tiers. It never establishes a claim.
    private static final java.util.regex.Pattern CONCRETE_ACTION =
            java.util.regex.Pattern.compile(
                    "(?i)\\b(?:ran|run|built|implemented|configured|managed|automated|troubleshot|connected|tested|integrated|migrated)\\s+(?=\\p{L})");

    private static int tier(String kind) {
        return switch (kind) {
            case "DIRECT" -> 900;
            case "COMPARABLE" -> 600;
            default -> 300;
        };
    }

    public Selection select(Request request) {
        var style =
                Objects.requireNonNullElse(
                        ApplicantWritingContext.style(request), AnswerStyle.PROFESSIONAL);
        var field =
                request.evidence().stream()
                        .filter(e -> e.kind().equals("EMPLOYER_QUESTION"))
                        .map(Evidence::field)
                        .filter(Objects::nonNull)
                        .findFirst()
                        .orElse(null);
        var intent = interpret(request.question(), request.controlType(), field, style);
        var candidates = new ArrayList<Selected>();
        var omitted = new ArrayList<String>();
        if (!intent.supportingAllowed()) {
            return new Selection(
                    catalog.data().version(), intent, List.of(), List.of(intent.reason()));
        }
        var protectedDuration =
                request.evidence().stream()
                        .filter(
                                item ->
                                        "CLARIFIED:DURATION".equals(item.id())
                                                && "APPLICANT_PROFESSIONAL_DURATION"
                                                        .equals(item.kind()))
                        .map(Evidence::text)
                        .findFirst()
                        .orElse("");
        for (var evidence : request.evidence()) {
            if (evidence.kind().equals("APPLICANT_SUPPLIED_CONTEXT")
                    && evidence.id().equals("CLARIFIED:NOTES")
                    && evidence.text().matches("(?s).*\\p{L}.*")
                    && evidence.text().length() <= 1500) {
                candidates.add(
                        new Selected(
                                evidence.id(),
                                evidence.text(),
                                "DRAFT_SCOPED_APPLICANT_INPUT",
                                null,
                                new Relevance(
                                        "APPLICANT_SUPPLIED_CONTEXT",
                                        750,
                                        List.of(),
                                        "Explicit notes for this question only; existing fact confirmation remains required")));
                continue;
            }
            if (!Set.of(
                                    "APPLICANT_PROJECT",
                                    "APPLICANT_EMPLOYMENT",
                                    "APPLICANT_EXPERIENCE_CONTEXT",
                                    "APPLICANT_CONFIRMED_CONTEXT",
                                    "APPLICANT_EDUCATION")
                            .contains(evidence.kind())
                    || evidence.source() == null) {
                continue;
            }
            String source = evidence.text();
            String prefix = Objects.toString(evidence.source().title(), "") + ": ";
            if (source.startsWith(prefix)) {
                source = source.substring(prefix.length());
            }
            String suffix =
                    " Technologies: " + String.join(", ", evidence.source().technologies()) + ".";
            if (source.endsWith(suffix)) {
                source = source.substring(0, source.length() - suffix.length());
            }
            boolean relatedTestimony =
                    "APPLICANT_TESTIMONY".equals(evidence.source().sourceSection())
                            && intent.requestedSkills().contains("microservices")
                            && catalog.recognize(evidence.source().title())
                                    .contains("microservices")
                            && source.matches("(?is).*\\brelated to microservices\\b.*");
            for (String block :
                    relatedTestimony
                            ? new String[] {source}
                            : source.split("\\R+|(?<=[.!?])\\s+(?=[A-Z])")) {
                String quote = block.strip();
                if (quote.isBlank()
                        || quote.length() > (relatedTestimony ? 1500 : 700)
                        || !evidence.text().contains(quote)) {
                    continue;
                }
                if ("APPLICANT_TESTIMONY".equals(evidence.source().sourceSection())
                        && repeatsProtectedDuration(intent, protectedDuration, quote)) {
                    continue;
                }
                var relevance = assess(intent, quote, evidence.source().technologies());
                String topic = SkillRelationshipCatalog.normalize(evidence.source().title());
                if (relevance.score() == 0
                        && "APPLICANT_TESTIMONY".equals(evidence.source().sourceSection())
                        && !topic.isBlank()
                        && (topic.equals(
                                        SkillRelationshipCatalog.normalize(
                                                intent.requestedPhrase()))
                                || !intent.requestedSkills().isEmpty()
                                        && catalog.recognize(topic)
                                                .equals(intent.requestedSkills()))) {
                    relevance =
                            new Relevance(
                                    "DIRECT",
                                    900,
                                    List.of(),
                                    "Applicant confirmed this account for the exact requested topic");
                }
                if (relatedTestimony) {
                    relevance =
                            new Relevance(
                                    "RELATED",
                                    800,
                                    List.of(),
                                    "Applicant describes related architecture, without establishing direct microservices implementation");
                }
                if (relevance.score() == 0) {
                    omitted.add(evidence.id() + ": no supported relation for this contribution");
                    continue;
                }
                int reliability =
                        evidence.source().contentHash() != null
                                        && evidence.source().sourceSection() != null
                                ? 10
                                : Objects.toString(evidence.source().reference(), "")
                                                .startsWith("KNOWLEDGE:")
                                        ? 10
                                        : 2;
                int classification =
                        intent.professionalDuration()
                                        && evidence.kind().equals("APPLICANT_EMPLOYMENT")
                                ? 4
                                : 0; // Ranking only; never a paid-duration inference.
                boolean documentedContribution =
                        evidence.source().contentHash() != null
                                || "APPLICANT_TESTIMONY".equals(evidence.source().sourceSection());
                int specificity =
                        style == AnswerStyle.PROFESSIONAL
                                        && documentedContribution
                                        && CONCRETE_ACTION.matcher(quote).find()
                                ? 30
                                : 0;
                candidates.add(
                        new Selected(
                                evidence.id(),
                                quote,
                                evidence.source().classification(),
                                evidence.source(),
                                new Relevance(
                                        relevance.kind(),
                                        relevance.score()
                                                + (evidence.source().sourceSection() != null
                                                                && evidence.source()
                                                                        .sourceSection()
                                                                        .equals(
                                                                                "APPLICANT_TESTIMONY")
                                                        ? 100
                                                        : 0)
                                                + Math.min(25, quote.split("\\s+").length)
                                                + reliability
                                                + classification
                                                + specificity,
                                        relevance.connections(),
                                        relevance.reason())));
            }
        }
        candidates.sort(Comparator.comparingInt((Selected f) -> f.relevance().score()).reversed());
        int count =
                field != null && field.maxLength() != null && field.maxLength() < 180
                        ? 1
                        : field != null && field.maxLength() != null && field.maxLength() < 400
                                ? 2
                                : 3;
        var selected = new ArrayList<Selected>();
        var counts = new HashMap<String, Integer>();
        int bytes = 0;
        for (var fact : candidates) {
            if (selected.size() >= count) {
                break;
            }
            if (counts.getOrDefault(fact.evidenceId(), 0) >= 2
                    || bytes + fact.quote().length() > 1800
                    || selected.stream().anyMatch(s -> s.quote().equals(fact.quote()))) {
                continue;
            }
            selected.add(fact);
            counts.merge(fact.evidenceId(), 1, Integer::sum);
            bytes += fact.quote().length();
        }
        return new Selection(
                catalog.data().version(), intent, List.copyOf(selected), List.copyOf(omitted));
    }
}

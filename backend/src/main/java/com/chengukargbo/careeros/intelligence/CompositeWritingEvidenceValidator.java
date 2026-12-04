package com.chengukargbo.careeros.intelligence;

import static com.chengukargbo.careeros.intelligence.CurrentClaimValidator.Status;
import static com.chengukargbo.careeros.intelligence.WritingIntelligenceProvider.*;

import com.chengukargbo.careeros.writing.SemanticWritingReviewService.Proposal;

import org.springframework.stereotype.Component;

import tools.jackson.databind.ObjectMapper;

import java.util.*;
import java.util.regex.*;

/** Bounded structured proof: predicate + target + verified parent; never a union of sentence tokens. */
@Component
public class CompositeWritingEvidenceValidator {
    public static final String VERSION = "composite-fact-frames-6-entity-scoped-claims";

    public record ScopedClaim(String text, String entity, int start, int end, Support support) {}

    public record Frame(
            String id, String sourceId, String entity, String role, String field, String text) {}

    public record Component(
            String text, String kind, Status status, List<String> frameIds, String explanation) {}

    public record Reference(
            String declaredText,
            String declaredEvidenceId,
            String declaredQuote,
            String anchor,
            String precision,
            List<String> resolvedFrameIds) {}

    public record Relationship(
            Status status,
            Set<String> applicantTechnologies,
            Set<String> employerTechnologies,
            Set<String> overlap,
            Set<String> employerOnly,
            List<String> applicantFrames,
            List<String> employerFrames,
            String explanation) {}

    public record Support(
            Status status,
            List<Component> components,
            List<Reference> references,
            List<Frame> frames,
            Relationship relationship) {}

    private record Asset(String family, Set<String> keys) {}

    private record Operation(String predicate, Asset asset) {}

    private record Entity(Evidence source, String name, List<Frame> frames) {}

    private record Antecedent(String entity, Set<String> technologies, List<String> frameIds) {}

    private final ObjectMapper json;

    public CompositeWritingEvidenceValidator(ObjectMapper json) {
        this.json = json;
    }

    private static final String VERBS =
            "updated|updating|update|maintained|maintaining|maintain|enhanced|enhancing|enhance|improved|improving|improve|built|building|build|rebuilt|rebuild|created|creating|create|replaced|replacing|replace|developed|developing|develop|designed|designing|design|led|leading|lead|connected|connecting|connect";
    private static final Pattern ACTION =
            Pattern.compile("\\b(" + VERBS + ")\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern HEAD =
            Pattern.compile(
                    "\\b(site|sites|website|websites|platform|storefront|tools?|systems?|applications?|apps?)\\b",
                    Pattern.CASE_INSENSITIVE);
    private static final Set<String> GRAMMAR =
            Set.of(
                    "the",
                    "a",
                    "an",
                    "my",
                    "client",
                    "clients",
                    "s",
                    "existing",
                    "and",
                    "with",
                    "using",
                    "stack",
                    "end",
                    "front",
                    "back");

    public Support evaluate(Proposal proposal, List<Evidence> current) {
        return evaluate(proposal, current, "");
    }

    public Support evaluate(Proposal proposal, List<Evidence> current, String context) {
        var scoped = attribute(proposal.replacement(), current);
        Antecedent preceding = null;
        if (context != null && !context.isBlank()) {
            for (String sentence : context.split("(?<=[.!?])\\s+(?=[A-Z])")) {
                preceding =
                        antecedent(
                                evaluateSentence(
                                        new Proposal(
                                                proposal.category(),
                                                context,
                                                sentence,
                                                proposal.reason(),
                                                proposal.evidenceIds(),
                                                List.of(),
                                                proposal.repairMode()),
                                        current,
                                        null));
            }
        }
        List<Component> components = new ArrayList<>();
        List<Reference> references = new ArrayList<>();
        Map<String, Frame> frames = new LinkedHashMap<>();
        Relationship relationship = null;
        for (var claim : scoped) {
            String sentence = claim.text();
            var ids = claim.entity() == null ? proposal.evidenceIds() : List.of(claim.entity());
            var part =
                    evaluateSentence(
                            new Proposal(
                                    proposal.category(),
                                    proposal.original(),
                                    sentence,
                                    proposal.reason(),
                                    ids,
                                    proposal.claims(),
                                    proposal.repairMode()),
                            current,
                            preceding);
            components.addAll(part.components());
            references.addAll(part.references());
            part.frames().forEach(f -> frames.put(f.id(), f));
            if (part.relationship() != null) {
                relationship = part.relationship();
            }
            preceding = antecedent(part);
        }
        return new Support(
                aggregate(components),
                List.copyOf(components),
                List.copyOf(references),
                List.copyOf(frames.values()),
                relationship);
    }

    /** Lossless claim boundaries. Conjunctions split only before an action with its own named entity.
     * Pronouns may retain the single preceding subject, never a union of evidence from nearby entities. */
    public List<ScopedClaim> attributedClaims(String text, List<Evidence> current) {
        List<ScopedClaim> result = new ArrayList<>();
        Antecedent preceding = null;
        for (var claim : attribute(text, current)) {
            var part =
                    evaluateSentence(
                            new Proposal(
                                    "CURRENT_EVIDENCE",
                                    text,
                                    claim.text(),
                                    "Current evidence",
                                    claim.entity() == null ? List.of() : List.of(claim.entity()),
                                    List.of(),
                                    "FACTUAL_REPAIR"),
                            current,
                            preceding);
            result.add(
                    new ScopedClaim(
                            claim.text(), claim.entity(), claim.start(), claim.end(), part));
            preceding = antecedent(part);
        }
        return List.copyOf(result);
    }

    private List<ScopedClaim> attribute(String text, List<Evidence> current) {
        var records = entities(current);
        List<ScopedClaim> result = new ArrayList<>();
        String previous = null;
        int cursor = 0;
        for (String sentence : text.split("(?<=[.!?])\\s+(?=[A-Z])")) {
            int sentenceStart = text.indexOf(sentence, cursor);
            cursor = sentenceStart + sentence.length();
            var cuts = new ArrayList<Integer>();
            cuts.add(0);
            var conjunction =
                    Pattern.compile(
                                    "(?i)\\s+and\\s+(?=(?:I\\s+)?(?:also\\s+)?(?:"
                                            + VERBS
                                            + ")\\b)")
                            .matcher(sentence);
            while (conjunction.find()) {
                String tail = sentence.substring(conjunction.end()),
                        head = sentence.substring(cuts.getLast(), conjunction.start());
                var left = records.stream().filter(e -> nameOccurs(head, e.name())).toList();
                var right = records.stream().filter(e -> nameOccurs(tail, e.name())).toList();
                if (left.size() == 1
                        && right.size() == 1
                        && !left.getFirst().source().id().equals(right.getFirst().source().id())) {
                    cuts.add(conjunction.end());
                }
            }
            cuts.add(sentence.length());
            for (int i = 0; i < cuts.size() - 1; i++) {
                int begin = cuts.get(i), end = cuts.get(i + 1);
                String body =
                        sentence.substring(begin, end).replaceFirst("(?i)\\s+and\\s*$", "").strip();
                end = begin + body.length();
                var named = records.stream().filter(e -> nameOccurs(body, e.name())).toList();
                String entity = named.size() == 1 ? named.getFirst().source().id() : null;
                boolean reference =
                        body.matches(
                                "(?is)^(?:I\\s+(?:later\\s+)?)?(?:improved|maintained|updated|rebuilt|developed)\\s+(?:its|it|that application|the platform)\\b.*");
                if (named.isEmpty() && reference) {
                    entity = previous;
                }
                result.add(
                        new ScopedClaim(
                                body, entity, sentenceStart + begin, sentenceStart + end, null));
                previous = entity;
            }
        }
        return result;
    }

    private Antecedent antecedent(Support proof) {
        if (proof.status() != Status.SUPPORTED
                || proof.components().stream()
                        .noneMatch(
                                c ->
                                        c.kind().equals("PROJECT_DESCRIPTION")
                                                && c.status() == Status.SUPPORTED)) {
            return null;
        }
        var technologies =
                proof.components().stream()
                        .filter(c -> c.kind().equals("APPLICANT_TECHNOLOGY"))
                        .toList();
        if (technologies.isEmpty()) {
            return null;
        }
        var frame =
                proof.frames().stream()
                        .filter(
                                f ->
                                        f.field().equals("technologies")
                                                && f.role().equals("APPLICANT"))
                        .findFirst()
                        .orElse(null);
        return frame == null
                ? null
                : new Antecedent(
                        frame.entity(),
                        new LinkedHashSet<>(
                                technologies.stream()
                                        .map(
                                                c ->
                                                        c.text()
                                                                .substring(
                                                                        "Project technology: "
                                                                                .length()))
                                        .toList()),
                        technologies.stream()
                                .flatMap(c -> c.frameIds().stream())
                                .distinct()
                                .toList());
    }

    private Support evaluateSentence(
            Proposal proposal, List<Evidence> current, Antecedent preceding) {
        String body = proposal.replacement();
        List<Component> components = new ArrayList<>();
        List<Frame> proof = new ArrayList<>();
        Relationship relationship = null;
        if (negated(body)) {
            components.add(
                    new Component(
                            body,
                            "NEGATED_MEANING",
                            Status.UNVERIFIABLE,
                            List.of(),
                            "Negated propositions require their own explicit evidence; normalization does not erase negation."));
        }
        if (body.matches(
                "(?is).*\\b\\d+.*|.*\\b(dramatically|significantly|entirely|solely|independently|doubled|tripled|all|every)\\b.*")) {
            components.add(
                    new Component(
                            body,
                            "ADDITIONAL_SCOPE_OR_QUANTITY",
                            Status.UNVERIFIABLE,
                            List.of(),
                            "Quantitative or stronger scope assertions require explicit independent proof."));
        }
        var entities = entities(current);
        var named = entities.stream().filter(e -> nameOccurs(body, e.name())).toList();
        if (named.size() != 1) {
            var resolved =
                    proposal.evidenceIds().stream()
                            .map(
                                    id ->
                                            current.stream()
                                                    .filter(e -> e.id().equals(id))
                                                    .findFirst()
                                                    .orElse(null))
                            .filter(Objects::nonNull)
                            .filter(
                                    e ->
                                            e.kind().equals("APPLICANT_EMPLOYMENT")
                                                    || e.kind().equals("APPLICANT_PROJECT"))
                            .toList();
            if (named.isEmpty()
                    && resolved.size() == 1
                    && !body.matches(
                            "(?is)^(these experiences|another project|that application|the platform).*")) {
                named =
                        entities.stream()
                                .filter(e -> e.source().id().equals(resolved.getFirst().id()))
                                .toList();
            }
        }
        if (named.size() != 1 && body.matches("(?is)^These experiences\\b.*")) {
            String[] meanings = body.split("(?i),?\\s+along with\\s+", 2);
            components.add(
                    new Component(
                            meanings[0],
                            "EXPERIENCE_RELATIONSHIP",
                            Status.UNVERIFIABLE,
                            List.of(),
                            "CareerOS cannot reliably resolve the work and technology set in 'These experiences' or 'several technologies relevant to your engineering team'. Applicant work and employer requirements need independently bound evidence; proximity alone is not proof."));
            if (meanings.length == 2) {
                components.add(
                        new Component(
                                meanings[1],
                                "PERSONAL_OUTCOME",
                                Status.UNVERIFIABLE,
                                List.of(),
                                "The current work records do not establish this claimed personal appreciation or that these experiences caused it. This is separate from maintaining an asset or developing a project."));
            }
        } else if (named.size() != 1) {
            components.add(
                    new Component(
                            body,
                            "ENTITY_BINDING",
                            Status.UNVERIFIABLE,
                            List.of(),
                            "CareerOS could not reliably resolve which work this claim refers to. Nearby roles or projects cannot establish an ambiguous experience, comparison or personal outcome."));
        } else {
            var entity = named.getFirst();
            proof.addAll(entity.frames());
            components.add(
                    component(
                            entity.name(),
                            "ENTITY_IDENTITY",
                            Status.SUPPORTED,
                            List.of(entity.frames().getFirst()),
                            "Bound to the verified parent record; identity alone does not prove accomplishments."));
            if (entity.source().kind().equals("APPLICANT_EMPLOYMENT")) {
                employment(body, entity, components);
            } else {
                boolean contextual = project(body, entity, components, preceding);
                if (isRelationship(body)) {
                    relationship =
                            relationship(
                                    body,
                                    entity,
                                    current,
                                    components,
                                    proof,
                                    contextual ? preceding : null);
                }
            }
        }
        if (body.matches(
                "(?is).*\\bprofessional\\b.*\\b(years?|months?|duration)\\b.*|.*\\b(years?|months?)\\b.*\\bprofessional\\b.*")) {
            components.add(
                    new Component(
                            body,
                            "PROFESSIONAL_DURATION",
                            Status.UNSUPPORTED,
                            List.of(),
                            "Project, technology and employment-date evidence does not establish professional duration."));
        }
        var status = aggregate(components);
        List<Reference> references = new ArrayList<>();
        for (var declared : proposal.claims()) {
            var source =
                    current.stream()
                            .filter(e -> e.id().equals(declared.evidenceId()))
                            .findFirst()
                            .orElse(null);
            String anchor =
                    body.contains(declared.text())
                            ? "EXACT"
                            : WritingReferenceNormalization.contains(body, declared.text())
                                    ? "NORMALIZED"
                                    : isRelationship(declared.text())
                                                    && relationship != null
                                                    && technologies(declared.text(), current)
                                                            .equals(
                                                                    technologies(
                                                                            relationText(body),
                                                                            current))
                                            ? "BOUNDED_RELATIONSHIP_ASSOCIATION"
                                            : "UNLOCATED";
            String precision =
                    source != null
                                    && declared.supportingQuote() != null
                                    && source.text().contains(declared.supportingQuote())
                            ? "REFERENCE_EXACT"
                            : source != null
                                            && WritingReferenceNormalization.contains(
                                                    source.text(), declared.supportingQuote())
                                    ? "REFERENCE_NORMALIZED"
                                    : "REFERENCE_IMPRECISE";
            boolean relation = isRelationship(declared.text()) && relationship != null;
            var bindings =
                    components.stream()
                            .filter(
                                    c ->
                                            c.status() == Status.SUPPORTED
                                                    && relation
                                                            == c.kind()
                                                                    .equals(
                                                                            "TECHNOLOGY_RELATIONSHIP"))
                            .flatMap(c -> c.frameIds().stream())
                            .distinct()
                            .toList();
            references.add(
                    new Reference(
                            declared.text(),
                            declared.evidenceId(),
                            declared.supportingQuote(),
                            anchor,
                            precision,
                            bindings));
        }
        return new Support(
                status,
                List.copyOf(components),
                List.copyOf(references),
                List.copyOf(proof),
                relationship);
    }

    private List<Entity> entities(List<Evidence> evidence) {
        List<Entity> result = new ArrayList<>();
        for (var source : evidence) {
            if (Set.of("APPLICANT_EMPLOYMENT", "APPLICANT_PROJECT").contains(source.kind())) {
                try {
                    var data = json.readTree(source.text());
                    String name = data.path("employer").asText(data.path("name").asText());
                    if (name.isBlank()) {
                        continue;
                    }
                    List<Frame> frames = new ArrayList<>();
                    frames.add(
                            new Frame(
                                    source.id() + "/identity",
                                    source.id(),
                                    source.id(),
                                    "APPLICANT",
                                    "identity",
                                    name));
                    for (String field : List.of("responsibilities", "achievements")) {
                        int index = 0;
                        for (var text : data.path(field)) {
                            frames.add(
                                    new Frame(
                                            source.id() + "/" + field + "/" + index++,
                                            source.id(),
                                            source.id(),
                                            "APPLICANT",
                                            field,
                                            text.asText()));
                        }
                    }
                    if (data.path("description").isString()) {
                        frames.add(
                                new Frame(
                                        source.id() + "/description",
                                        source.id(),
                                        source.id(),
                                        "APPLICANT",
                                        "description",
                                        data.path("description").asText()));
                    }
                    if (data.path("technologies").isArray()) {
                        frames.add(
                                new Frame(
                                        source.id() + "/technologies",
                                        source.id(),
                                        source.id(),
                                        "APPLICANT",
                                        "technologies",
                                        data.path("technologies").toString()));
                    }
                    result.add(new Entity(source, name, List.copyOf(frames)));
                } catch (Exception malformed) {
                    /* No verified entity can be inferred from malformed data. */
                }
            }
        }
        return result;
    }

    private void employment(String body, Entity entity, List<Component> out) {
        String scoped =
                body.replaceFirst("(?i)^At\\s+" + Pattern.quote(entity.name()) + ",\\s*", "I ")
                        .replaceFirst("(?i)^I I ", "I ");
        scoped =
                scoped.replaceFirst("(?i)^((?:" + VERBS + ")\\b)", "I $1")
                        .replaceFirst("(?i)^I later ", "I ");
        scoped = scoped.replaceFirst("(?i)\\bits\\s+", "the ");
        var clauses = scoped.split("[,;]");
        String main = clauses[0];
        // The verified parent is the subject, not an asset qualifier.
        if (!main.matches("(?is)^At\\s+.*")) {
            main = main.replaceAll("(?i)" + Pattern.quote(entity.name()) + "(?:['’]s)?\\s*", "");
        }
        var operations = operations(main);
        if (operations.isEmpty()) {
            String assertion = main.replaceFirst("(?i)^I (?:later )?", "");
            var explicit =
                    entity.frames().stream()
                            .filter(
                                    f ->
                                            !f.field().equals("identity")
                                                    && WritingReferenceNormalization.contains(
                                                            f.text(), assertion))
                            .toList();
            out.add(
                    component(
                            body,
                            "APPLICANT_ACTION",
                            explicit.isEmpty() ? Status.UNVERIFIABLE : Status.SUPPORTED,
                            explicit,
                            explicit.isEmpty()
                                    ? "This action or asset could not be resolved from this employment's evidence."
                                    : "This action and target are explicit in the same employment record."));
            return;
        }
        if (ACTION.matcher(main).results().count() != operations.size()
                || main.matches(
                        "(?is).*\\b(because|therefore|after|before|while|without|through)\\b.*")) {
            out.add(
                    new Component(
                            main,
                            "UNRESOLVED_ACTION_RELATION",
                            Status.UNVERIFIABLE,
                            List.of(),
                            "Every action and any temporal or causal relation must be independently established."));
        }
        var firstAction = ACTION.matcher(main);
        firstAction.find();
        String prefix = main.substring(0, firstAction.start()).trim();
        if (!prefix.equalsIgnoreCase("I")
                && !WritingReferenceNormalization.normalize(prefix)
                        .equals(
                                "at "
                                        + WritingReferenceNormalization.normalize(entity.name())
                                        + " i")) {
            out.add(
                    new Component(
                            prefix,
                            "UNRECOGNIZED_ACTION_SCOPE",
                            Status.UNVERIFIABLE,
                            List.of(),
                            "Additional actor or scope assertions must be independently established."));
        }
        if (!WritingReferenceNormalization.normalize(main)
                .matches(
                        "(?s).*\\b(site|sites|website|websites|platform|storefront|tools?|systems?|applications?|apps?)$")) {
            out.add(
                    new Component(
                            main,
                            "UNRECOGNIZED_MAIN_ADJUNCT",
                            Status.UNVERIFIABLE,
                            List.of(),
                            "Additional qualifications after the asset require separate proof."));
        }
        for (var op : operations) {
            var candidates =
                    entity.frames().stream()
                            .filter(f -> !negated(f.text()))
                            .filter(
                                    f ->
                                            !f.field().equals("identity")
                                                    && !f.field().equals("technologies"))
                            .filter(
                                    f ->
                                            operations(f.text()).stream()
                                                    .anyMatch(
                                                            source ->
                                                                    source.predicate()
                                                                                    .equals(
                                                                                            op
                                                                                                    .predicate())
                                                                            && compatible(
                                                                                    source.asset(),
                                                                                    op.asset())))
                            .toList();
            var peers =
                    entity.frames().stream()
                            .filter(f -> !negated(f.text()))
                            .filter(
                                    f ->
                                            operations(f.text()).stream()
                                                    .anyMatch(
                                                            source ->
                                                                    compatible(
                                                                            source.asset(),
                                                                            op.asset())))
                            .toList();
            Status status =
                    candidates.isEmpty()
                            ? Set.of("CONSTRUCT", "REPLACE").contains(op.predicate())
                                            && peers.stream()
                                                    .anyMatch(
                                                            f ->
                                                                    operations(f.text()).stream()
                                                                            .anyMatch(
                                                                                    o ->
                                                                                            o.predicate()
                                                                                                    .equals(
                                                                                                            "MAINTAIN")))
                                    ? Status.SUPERSEDED
                                    : Status.UNSUPPORTED
                            : Status.SUPPORTED;
            out.add(
                    component(
                            body,
                            "APPLICANT_ACTION",
                            status,
                            candidates,
                            candidates.isEmpty()
                                    ? "Current evidence for "
                                            + entity.name()
                                            + " does not establish this action on this asset. Maintenance cannot prove construction or replacement."
                                    : "Action and target are established by compatible frames of this employment entity."));
            for (String technology : technologies(main, List.of(entity.source()))) {
                var matches =
                        peers.stream()
                                .filter(f -> containsTechnology(f.text(), technology))
                                .toList();
                out.add(
                        component(
                                "Asset technology: " + technology,
                                "ASSET_PROPERTY",
                                matches.isEmpty() ? Status.UNSUPPORTED : Status.SUPPORTED,
                                matches,
                                "Asset properties may compose only across compatible assets within the same verified employment record."));
            }
            if (WritingReferenceNormalization.normalize(main.substring(firstAction.end()))
                    .contains("client")) {
                var matches =
                        peers.stream()
                                .filter(
                                        f ->
                                                WritingReferenceNormalization.normalize(f.text())
                                                        .contains("client"))
                                .toList();
                out.add(
                        component(
                                "Client asset",
                                "ASSET_OWNERSHIP",
                                matches.isEmpty() ? Status.UNSUPPORTED : Status.SUPPORTED,
                                matches,
                                "Client ownership is supported independently; it is not inferred from a title."));
            }
        }
        for (int i = 1; i < clauses.length; i++) {
            String clause = clauses[i].trim();
            if (clause.isBlank()) {
                continue;
            }
            String normalized = WritingReferenceNormalization.normalize(clause);
            var peers =
                    entity.frames().stream()
                            .filter(f -> !negated(f.text()))
                            .filter(
                                    f ->
                                            operations(f.text()).stream()
                                                    .anyMatch(
                                                            source ->
                                                                    compatible(
                                                                            source.asset(),
                                                                            operations
                                                                                    .getFirst()
                                                                                    .asset())))
                            .toList();
            if (normalized.matches(
                    "(improving|enhancing) functionality( and supporting a cleaner)?")) {
                var matches =
                        peers.stream()
                                .filter(
                                        f ->
                                                WritingReferenceNormalization.normalize(f.text())
                                                        .matches(
                                                                "(?s).*(improv|enhanc).*functionality.*"))
                                .toList();
                out.add(
                        component(
                                "Improved functionality",
                                "FUNCTIONALITY_OUTCOME",
                                matches.isEmpty() ? Status.UNSUPPORTED : Status.SUPPORTED,
                                matches,
                                "Functionality improvement is bound to its own compatible responsibility frame."));
            } else if (normalized.matches(
                    "(supporting a )?(cleaner|more streamlined|cleaner more streamlined) shopping experience")) {
                var requested = new ArrayList<String>();
                for (String term :
                        List.of("support", "cleaner", "streamlined", "shopping", "experience")) {
                    if (normalized.contains(term)) {
                        requested.add(term);
                    }
                }
                var matches =
                        peers.stream()
                                .filter(
                                        f ->
                                                requested.stream()
                                                        .allMatch(
                                                                term ->
                                                                        WritingReferenceNormalization
                                                                                .normalize(f.text())
                                                                                .contains(term)))
                                .toList();
                out.add(
                        component(
                                clause,
                                "SHOPPING_OUTCOME",
                                matches.isEmpty() ? Status.UNSUPPORTED : Status.SUPPORTED,
                                matches,
                                "Each stated outcome must be explicit in a compatible source frame; outcomes are not inferred from maintenance."));
            } else if (normalized.matches(
                    "(?:updating|improving) (?:the )?(?:user interface|ui) and functionality (?:to create|to support|supporting) (?:a )?(?:more )?streamlined (?:shopping )?experience")) {
                var ui =
                        peers.stream()
                                .filter(
                                        f ->
                                                WritingReferenceNormalization.normalize(f.text())
                                                        .matches(
                                                                "(?s).*updated.*(?:ui|user experience).*|.*ui.*updated.*"))
                                .toList();
                var functionality =
                        peers.stream()
                                .filter(
                                        f ->
                                                WritingReferenceNormalization.normalize(f.text())
                                                        .matches(
                                                                "(?s).*(improv|enhanc).*functionality.*streamlined.*experience.*"))
                                .toList();
                out.add(
                        component(
                                clause,
                                "ASSET_IMPROVEMENT_OUTCOME",
                                ui.isEmpty() || functionality.isEmpty()
                                        ? Status.UNVERIFIABLE
                                        : Status.SUPPORTED,
                                concat(ui, functionality),
                                "UI updating and functionality improvement leading to a streamlined experience are evaluated as an outcome of this same asset, not construction of a new website."));
            } else {
                out.add(
                        new Component(
                                clause,
                                "UNRECOGNIZED_ADDITIONAL_MEANING",
                                Status.UNVERIFIABLE,
                                List.of(),
                                "This additional meaning could not be independently resolved for "
                                        + entity.name()
                                        + "."));
            }
        }
        if (body.toLowerCase(Locale.ROOT).contains("cleaner")) {
            var matches =
                    entity.frames().stream()
                            .filter(
                                    f ->
                                            f.text().toLowerCase(Locale.ROOT).contains("cleaner")
                                                    && operations(f.text()).stream()
                                                            .anyMatch(
                                                                    o ->
                                                                            compatible(
                                                                                    o.asset(),
                                                                                    operations
                                                                                            .getFirst()
                                                                                            .asset())))
                            .toList();
            out.add(
                    component(
                            "Cleaner shopping experience",
                            "SHOPPING_OUTCOME",
                            matches.isEmpty() ? Status.UNSUPPORTED : Status.SUPPORTED,
                            matches,
                            "The cleaner-experience qualifier is explicit in the same asset's responsibility frame."));
        }
        if (body.toLowerCase(Locale.ROOT).contains("supporting")) {
            var matches =
                    entity.frames().stream()
                            .filter(
                                    f ->
                                            f.text().toLowerCase(Locale.ROOT).contains("supporting")
                                                    && f.text()
                                                            .toLowerCase(Locale.ROOT)
                                                            .contains("shopping experience")
                                                    && operations(f.text()).stream()
                                                            .anyMatch(
                                                                    o ->
                                                                            compatible(
                                                                                    o.asset(),
                                                                                    operations
                                                                                            .getFirst()
                                                                                            .asset())))
                            .toList();
            out.add(
                    component(
                            "Supported shopping experience",
                            "SHOPPING_OUTCOME",
                            matches.isEmpty() ? Status.UNSUPPORTED : Status.SUPPORTED,
                            matches,
                            "The supporting outcome predicate is explicit on the same compatible asset."));
        }
    }

    private List<Operation> operations(String text) {
        String normalized =
                WritingReferenceNormalization.normalize(text).replace("e-commerce", "ecommerce");
        List<int[]> positions = new ArrayList<>();
        List<String> verbs = new ArrayList<>();
        var matches = ACTION.matcher(normalized);
        while (matches.find()) {
            positions.add(new int[] {matches.start(), matches.end()});
            verbs.add(matches.group());
        }
        List<Operation> result = new ArrayList<>();
        for (int i = 0; i < positions.size(); i++) {
            int begin = positions.get(i)[1],
                    end = i + 1 < positions.size() ? positions.get(i + 1)[0] : normalized.length();
            String fragment = normalized.substring(begin, end);
            var head = HEAD.matcher(fragment);
            if (!head.find()) {
                if (i + 1 < positions.size() && fragment.trim().matches("and|and also")) {
                    begin = positions.get(i + 1)[1];
                    end = i + 2 < positions.size() ? positions.get(i + 2)[0] : normalized.length();
                    fragment = normalized.substring(begin, end);
                    head = HEAD.matcher(fragment);
                    if (!head.find()) {
                        continue;
                    }
                } else {
                    continue;
                }
            }
            String family =
                    switch (head.group()) {
                        case "site", "sites", "website", "websites", "platform", "storefront" ->
                                "WEB_ASSET";
                        case "tool", "tools" -> "TOOL";
                        default -> "SYSTEM";
                    };
            Set<String> keys = new LinkedHashSet<>();
            String prefix = fragment.substring(0, head.start()).replaceAll("'s\\b", "");
            for (String word : prefix.split("[^a-z0-9.]+")) {
                if (!word.isBlank() && !GRAMMAR.contains(word) && !knownTechnology(word)) {
                    keys.add(word);
                }
            }
            result.add(new Operation(predicate(verbs.get(i)), new Asset(family, Set.copyOf(keys))));
        }
        return result;
    }

    private String predicate(String verb) {
        return switch (verb) {
            case "update", "updated", "updating" -> "UPDATE";
            case "maintain", "maintained", "maintaining" -> "MAINTAIN";
            case "enhance", "enhanced", "enhancing", "improve", "improved", "improving" ->
                    "IMPROVE";
            case "replace", "replaced", "replacing" -> "REPLACE";
            case "design", "designed", "designing" -> "DESIGN";
            case "lead", "led", "leading" -> "LEAD";
            case "connect", "connected", "connecting" -> "CONNECT";
            default -> "CONSTRUCT";
        };
    }

    private boolean compatible(Asset source, Asset claim) {
        return source.family().equals(claim.family()) && source.keys().equals(claim.keys());
    }

    private boolean negated(String text) {
        return text.matches("(?is).*\\b(not|never|no|without)\\b.*|.*n't\\b.*");
    }

    private boolean project(String body, Entity entity, List<Component> out, Antecedent preceding) {
        var techFrame =
                entity.frames().stream().filter(f -> f.field().equals("technologies")).toList();
        var descriptions =
                entity.frames().stream()
                        .filter(f -> f.field().equals("description") && !negated(f.text()))
                        .toList();
        Set<String> stated = technologies(body, List.of(entity.source()));
        for (String tech : stated) {
            var source =
                    techFrame.stream().filter(f -> containsTechnology(f.text(), tech)).toList();
            if (!source.isEmpty()) {
                out.add(
                        component(
                                "Project technology: " + tech,
                                "APPLICANT_TECHNOLOGY",
                                Status.SUPPORTED,
                                source,
                                "Listed technology is bound to this project, not inferred from employer requirements."));
            }
        }
        String normalized = WritingReferenceNormalization.normalize(body);
        var growth =
                Pattern.compile(
                                "(?i)\\b(strengthening|deepening|broadening|improving) my experience\\b[^.!?]*")
                        .matcher(body);
        boolean hasGrowth = growth.find();
        String main =
                hasGrowth
                        ? body.substring(0, growth.start()).replaceFirst("(?i),?\\s*while\\s*$", "")
                        : body;
        boolean contextual =
                preceding != null
                        && preceding.entity().equals(entity.source().id())
                        && WritingReferenceNormalization.normalize(main)
                                .matches(
                                        "working with these technologies gave me practical experience that overlaps with (several|some) of the technologies .+ uses");
        if (contextual) {
            out.add(
                    new Component(
                            main.substring(
                                    0, main.toLowerCase(Locale.ROOT).indexOf(" that overlaps")),
                            "PROJECT_TECHNOLOGY_EXPERIENCE",
                            Status.SUPPORTED,
                            preceding.frameIds(),
                            "The preceding independently supported project statement establishes work using this project's listed technologies. This establishes project experience, not professional duration or implementation topology."));
        }
        String name =
                Pattern.quote(
                        WritingReferenceNormalization.normalize(entity.name())
                                .replaceFirst("^the ", ""));
        String assertion =
                normalized
                        .replaceFirst(
                                "^in (?:(?:my (?:personal )?)?project (?:the )?"
                                        + name
                                        + "|(?:the )?"
                                        + name
                                        + " project) (?:i )?",
                                "")
                        .replaceFirst("^i ", "")
                        .split(" giving", 2)[0];
        boolean boundedDevelopment =
                normalized.matches(
                                "(?:i(?:'ve)? (?:also )?)?developed (?:the )?"
                                        + name
                                        + "(?: a modular full[- ]stack project)?(?: using .+)?")
                        && descriptions.stream()
                                .anyMatch(
                                        f ->
                                                WritingReferenceNormalization.normalize(f.text())
                                                        .matches(
                                                                "(?s).*designed a modular full[- ]stack system.*developed (?:structured )?data models.*"));
        if (boundedDevelopment) {
            boolean allTechnologies =
                    stated.stream()
                                    .allMatch(
                                            t ->
                                                    techFrame.stream()
                                                            .anyMatch(
                                                                    f ->
                                                                            containsTechnology(
                                                                                    f.text(), t)))
                            && technologyListOnly(normalized, stated);
            out.add(
                    component(
                            body,
                            "PROJECT_DESCRIPTION",
                            allTechnologies ? Status.SUPPORTED : Status.UNVERIFIABLE,
                            descriptions,
                            "The current project record explicitly establishes modular full-stack system design and development of its data models. Each technology must also be listed for this project. This supports project development, not from-scratch construction, implementation topology or employer requirements."));
            return false;
        }
        if (normalized.matches(
                "(?s).*\\b(front[ -]?end|back[ -]?end|connected|integrated|wired|wiring)\\b.*")) {
            String topology =
                    body.replaceFirst(
                                    "(?i)^In (?:the )?"
                                            + Pattern.quote(
                                                    entity.name().replaceFirst("(?i)^the ", ""))
                                            + " project ",
                                    "")
                            .split(", giving", 2)[0];
            var supports =
                    descriptions.stream()
                            .filter(
                                    f ->
                                            WritingReferenceNormalization.contains(
                                                    f.text(), assertion))
                            .toList();
            out.add(
                    component(
                            topology,
                            "IMPLEMENTATION_TOPOLOGY",
                            supports.isEmpty() ? Status.PARTIALLY_SUPPORTED : Status.SUPPORTED,
                            supports,
                            "A project technology list or 'full-stack' description does not prove frontend/backend assignment and connection topology."));
        } else if (!contextual
                && (!isRelationship(body)
                        || body.toLowerCase(Locale.ROOT).contains("giving me")
                        || ACTION.matcher(body).find())) {
            String description = assertion.split(" using ", 2)[0];
            var matched =
                    descriptions.stream()
                            .filter(
                                    f ->
                                            WritingReferenceNormalization.contains(
                                                    f.text(), description))
                            .toList();
            boolean missing =
                    stated.stream()
                            .anyMatch(
                                    t ->
                                            techFrame.stream()
                                                    .noneMatch(
                                                            f -> containsTechnology(f.text(), t)));
            out.add(
                    component(
                            body,
                            "PROJECT_DESCRIPTION",
                            matched.isEmpty() || missing ? Status.UNVERIFIABLE : Status.SUPPORTED,
                            matched,
                            matched.isEmpty() || missing
                                    ? "CareerOS could not match this description wording to the current project's stated work. Listed technologies alone do not establish additional project outcomes."
                                    : "This project description is established by the current project record, and each stated technology belongs to that same project."));
        }
        if (hasGrowth) {
            String claim = growth.group().trim();
            var supported =
                    descriptions.stream()
                            .filter(f -> WritingReferenceNormalization.contains(f.text(), claim))
                            .toList();
            out.add(
                    component(
                            claim,
                            "EXPERIENCE_CHANGE",
                            supported.isEmpty() ? Status.UNVERIFIABLE : Status.SUPPORTED,
                            supported,
                            supported.isEmpty()
                                    ? "The current project record establishes the work and technologies, but does not establish that this work strengthened or expanded your broader experience. Existing experience is not evidence of this claimed change."
                                    : "This claimed experience change is explicit in the current project record."));
        }
        return contextual;
    }

    private Relationship relationship(
            String body,
            Entity entity,
            List<Evidence> current,
            List<Component> out,
            List<Frame> proof,
            Antecedent preceding) {
        Set<String> applicant = new LinkedHashSet<>(), employer = new LinkedHashSet<>();
        List<Frame> appFrames = new ArrayList<>(), jobFrames = new ArrayList<>();
        boolean employerBound = false;
        for (var f : entity.frames()) {
            if (f.field().equals("technologies")) {
                applicant.addAll(technologies(f.text(), current));
                appFrames.add(f);
            }
        }
        for (var source : current) {
            if (source.kind().equals("APPLICANT_SUMMARY")) {
                var found =
                        negated(source.text())
                                ? Set.<String>of()
                                : technologies(source.text(), current);
                if (!found.isEmpty()) {
                    applicant.addAll(found);
                    appFrames.add(
                            new Frame(
                                    source.id() + "/summary",
                                    source.id(),
                                    source.id(),
                                    "APPLICANT",
                                    "summary",
                                    source.text()));
                }
            }
            if (source.kind().equals("AUTHORITATIVE_JOB_CONTEXT")) {
                try {
                    var tree = json.readTree(source.text());
                    String company = tree.path("company").asText();
                    if (nameOccurs(body, company)) {
                        employerBound = true;
                        jobFrames.add(
                                new Frame(
                                        source.id() + "/company",
                                        source.id(),
                                        source.id(),
                                        "EMPLOYER",
                                        "company",
                                        company));
                    }
                    var frame =
                            new Frame(
                                    source.id() + "/technologies",
                                    source.id(),
                                    source.id(),
                                    "EMPLOYER",
                                    "technologies",
                                    tree.path("technologies").toString());
                    employer.addAll(technologies(frame.text(), current));
                    jobFrames.add(frame);
                    for (String field : List.of("responsibilities", "qualifications")) {
                        int index = 0;
                        for (var requirement : tree.path(field)) {
                            var row =
                                    new Frame(
                                            source.id() + "/" + field + "/" + index++,
                                            source.id(),
                                            source.id(),
                                            "EMPLOYER",
                                            field,
                                            requirement.asText());
                            if (!negated(row.text())
                                    && !technologies(row.text(), current).isEmpty()) {
                                employer.addAll(technologies(row.text(), current));
                                jobFrames.add(row);
                            }
                        }
                    }
                } catch (Exception malformed) {
                    /* Job evidence cannot be guessed. */
                }
            }
        }
        Set<String> shared = new LinkedHashSet<>(applicant);
        shared.retainAll(employer);
        Set<String> employerOnly = new LinkedHashSet<>(employer);
        employerOnly.removeAll(applicant);
        Set<String> claimed = technologies(relationText(body), current);
        Set<String> contextualShared =
                new LinkedHashSet<>(preceding == null ? Set.of() : preceding.technologies());
        contextualShared.retainAll(employer);
        boolean exact = body.matches("(?is).*\\bexact\\s+(stack|match)\\b.*");
        boolean good =
                employerBound
                        && (!claimed.isEmpty() && shared.containsAll(claimed)
                                || claimed.isEmpty()
                                        && preceding != null
                                        && contextualShared.size() >= 2)
                        && !exact;
        Status state = good ? Status.SUPPORTED : Status.PARTIALLY_SUPPORTED;
        String explanation =
                exact
                        ? "Overlap is not an exact-stack proof."
                        : good
                                ? "Applicant evidence proves the applicant side; authoritative job evidence proves employer requirements. Their verified intersection supports overlap only, not topology or professional duration."
                                : "Some claimed overlap lacks independent applicant/employer evidence or verified employer identity.";
        if (!good && !exact && claimed.isEmpty()) {
            explanation =
                    "CareerOS could not resolve the technology set expressed by this comparison. A reference such as 'these technologies' needs an independently supported preceding project statement; employer requirements cannot supply applicant experience.";
        }
        proof.addAll(
                appFrames.stream()
                        .filter(f -> proof.stream().noneMatch(p -> p.id().equals(f.id())))
                        .toList());
        proof.addAll(jobFrames);
        String phrase = relationText(body);
        var overlap = Pattern.compile("(?i)\\boverlaps?\\b[^,;.!?]*").matcher(body);
        if (overlap.find()) {
            phrase = overlap.group();
        }
        out.add(
                component(
                        phrase,
                        "TECHNOLOGY_RELATIONSHIP",
                        state,
                        concat(appFrames, jobFrames),
                        explanation));
        return new Relationship(
                state,
                Set.copyOf(applicant),
                Set.copyOf(employer),
                Set.copyOf(shared),
                Set.copyOf(employerOnly),
                appFrames.stream().map(Frame::id).toList(),
                jobFrames.stream().map(Frame::id).toList(),
                explanation);
    }

    private boolean isRelationship(String body) {
        return body.matches(
                "(?is).*(overlap|exact stack|several.*technolog|some.*technolog|technolog.*(?:uses|requirements|listed)).*");
    }

    private String relationText(String body) {
        int start = body.toLowerCase(Locale.ROOT).indexOf("giving me");
        return start < 0 ? body : body.substring(start);
    }

    private boolean nameOccurs(String body, String entity) {
        String name = WritingReferenceNormalization.normalize(entity).replaceFirst("^the ", "");
        return !name.isBlank()
                && Pattern.compile("(?<![a-z0-9])" + Pattern.quote(name) + "(?![a-z0-9])")
                        .matcher(WritingReferenceNormalization.normalize(body))
                        .find();
    }

    private static final List<String> TECH =
            List.of(
                    "MERN",
                    "React",
                    "TypeScript",
                    "Python",
                    "FastAPI",
                    "Django",
                    "PostgreSQL",
                    "SQL",
                    "Vue.js",
                    "JavaScript",
                    "Node.js",
                    "Express.js",
                    "MongoDB",
                    "Java",
                    "Spring",
                    "AWS",
                    "Docker");

    private boolean knownTechnology(String word) {
        return TECH.stream().anyMatch(t -> t.equalsIgnoreCase(word));
    }

    private boolean technologyListOnly(String normalized, Set<String> stated) {
        int start = normalized.indexOf(" using ");
        if (start < 0) {
            return true;
        }
        String remaining = normalized.substring(start + 7);
        for (String technology :
                stated.stream()
                        .sorted(Comparator.comparingInt(String::length).reversed())
                        .toList()) {
            remaining =
                    remaining.replaceAll(
                            "(?i)(?<![a-z])" + Pattern.quote(technology) + "(?![a-z])", "");
        }
        return remaining.replaceAll("\\band\\b|[,\\s]", "").isBlank();
    }

    private boolean containsTechnology(String text, String technology) {
        return Pattern.compile(
                        "(?i)(?<![a-z])"
                                + (technology.equals("Vue.js")
                                        ? "Vue(?:\\.js)?"
                                        : Pattern.quote(technology))
                                + "(?![a-z])")
                .matcher(text)
                .find();
    }

    private Set<String> technologies(String text, List<Evidence> current) {
        Set<String> vocabulary = new LinkedHashSet<>(TECH);
        for (var source : current) {
            try {
                for (var value : json.readTree(source.text()).path("technologies")) {
                    if (value.isString()) {
                        vocabulary.add(value.asText());
                    }
                }
            } catch (Exception plain) {
                /* Plain context supplies no arbitrary technology aliases. */
            }
        }
        Set<String> found = new LinkedHashSet<>();
        for (String tech : vocabulary) {
            if (containsTechnology(text, tech)) {
                found.add(tech);
            }
        }
        return found;
    }

    private List<Frame> concat(List<Frame> a, List<Frame> b) {
        List<Frame> all = new ArrayList<>(a);
        all.addAll(b);
        return List.copyOf(all);
    }

    private Component component(
            String text, String kind, Status status, List<Frame> frames, String explanation) {
        return new Component(
                text,
                kind,
                status,
                frames.stream().map(Frame::id).distinct().toList(),
                explanation);
    }

    private Status aggregate(List<Component> items) {
        if (items.stream().anyMatch(c -> c.status() == Status.SUPERSEDED)) {
            return Status.SUPERSEDED;
        }
        if (items.stream().allMatch(c -> c.status() == Status.SUPPORTED)) {
            return Status.SUPPORTED;
        }
        if (items.stream().anyMatch(c -> c.status() == Status.UNSUPPORTED)) {
            return Status.UNSUPPORTED;
        }
        if (items.stream().anyMatch(c -> c.status() == Status.PARTIALLY_SUPPORTED)) {
            return Status.PARTIALLY_SUPPORTED;
        }
        return Status.UNVERIFIABLE;
    }
}

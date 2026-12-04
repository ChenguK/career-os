package com.chengukargbo.careeros.evidence;

import tools.jackson.databind.ObjectMapper;

import java.time.*;
import java.util.*;
import java.util.regex.*;

/** Public capability knowledge only. Never applicant evidence or an equivalence graph. */
public final class SkillRelationshipCatalog {
    public record Source(
            String id,
            String title,
            String url,
            LocalDate retrievedAt,
            LocalDate reviewedAt,
            LocalDate reviewAfter,
            String status) {}

    public record Skill(
            String id,
            List<String> aliases,
            String category,
            List<String> capabilities,
            List<String> taskSignals,
            List<String> sourceIds,
            String displayName) {
        public Skill(
                String id,
                List<String> aliases,
                String category,
                List<String> capabilities,
                List<String> taskSignals,
                List<String> sourceIds) {
            this(id, aliases, category, capabilities, taskSignals, sourceIds, null);
        }
    }

    public record Relationship(
            String fromId,
            String toId,
            String type,
            String direction,
            List<String> sharedCapabilities,
            List<String> differences,
            int strength,
            List<String> sourceIds,
            String reviewStatus,
            LocalDate reviewedAt,
            LocalDate reviewAfter) {}

    public record Catalog(
            String version,
            List<Source> sources,
            List<Skill> skills,
            List<Relationship> relationships) {}

    public record Connection(
            String requested,
            String documented,
            String kind,
            List<String> capabilities,
            List<String> limitations,
            int strength,
            List<Source> references) {}

    private final Catalog data;
    private final Clock clock;
    public static final SkillRelationshipCatalog DEFAULT = load(Clock.systemUTC());

    public SkillRelationshipCatalog(Catalog data, Clock clock) {
        this.data = data;
        this.clock = clock;
        validate();
    }

    public static SkillRelationshipCatalog load(Clock clock) {
        try (var in =
                SkillRelationshipCatalog.class.getResourceAsStream(
                        "/evidence/skill-relationships-v1.json")) {
            return new SkillRelationshipCatalog(
                    new ObjectMapper().readValue(in, Catalog.class), clock);
        } catch (Exception invalid) {
            throw new IllegalStateException(
                    "The reviewed relationship catalog could not be loaded", invalid);
        }
    }

    public Catalog data() {
        return data;
    }

    private void validate() {
        Set<String> ids = new HashSet<>();
        for (var s : data.skills()) {
            if (!ids.add(s.id())) {
                throw new IllegalArgumentException("Duplicate canonical skill");
            }
        }
        for (var r : data.relationships()) {
            if (!ids.contains(r.fromId())
                    || !ids.contains(r.toId())
                    || r.sourceIds().stream()
                            .anyMatch(
                                    id ->
                                            data.sources().stream()
                                                    .noneMatch(s -> s.id().equals(id)))) {
                throw new IllegalArgumentException("Unresolved relationship provenance");
            }
        }
    }

    public Set<String> recognize(String value) {
        record Hit(int start, int end, String id) {}
        var hits = new ArrayList<Hit>();
        String text = normalize(value);
        for (var skill : data.skills()) {
            for (String alias : skill.aliases()) {
                var m =
                        Pattern.compile(
                                        "(?<![a-z0-9])"
                                                + Pattern.quote(normalize(alias))
                                                + "(?:s)?(?![a-z0-9])")
                                .matcher(text);
                while (m.find()) {
                    hits.add(new Hit(m.start(), m.end(), skill.id()));
                }
            }
        }
        hits.sort(Comparator.comparingInt((Hit h) -> h.end() - h.start()).reversed());
        var accepted = new ArrayList<Hit>();
        var ids = new LinkedHashSet<String>();
        for (var hit : hits) {
            if (accepted.stream().noneMatch(h -> hit.start() < h.end() && hit.end() > h.start())) {
                accepted.add(hit);
                ids.add(hit.id());
            }
        }
        return ids;
    }

    public Optional<Connection> connect(String documented, String requested) {
        if (documented.equals(requested)
                && data.skills().stream().anyMatch(s -> s.id().equals(requested))) {
            return Optional.of(
                    new Connection(
                            requested,
                            documented,
                            "DIRECT",
                            List.of(),
                            List.of(
                                    "Direct record mention is not proof of duration, paid employment or proficiency."),
                            100,
                            List.of()));
        }
        return data.relationships().stream()
                .filter(
                        r ->
                                r.fromId().equals(documented) && r.toId().equals(requested)
                                        || r.direction().equals("BOTH")
                                                && r.toId().equals(documented)
                                                && r.fromId().equals(requested))
                .filter(this::current)
                .findFirst()
                .map(
                        r ->
                                new Connection(
                                        requested,
                                        documented,
                                        r.type(),
                                        r.sharedCapabilities(),
                                        r.differences(),
                                        r.strength(),
                                        r.sourceIds().stream()
                                                .map(
                                                        id ->
                                                                data.sources().stream()
                                                                        .filter(
                                                                                s ->
                                                                                        s.id().equals(
                                                                                                        id))
                                                                        .findFirst()
                                                                        .orElseThrow())
                                                .toList()));
    }

    private boolean current(Relationship r) {
        var today = LocalDate.now(clock);
        return r.reviewStatus().equals("CURATED_COMPARISON")
                && !today.isAfter(r.reviewAfter())
                && r.sourceIds().stream()
                        .allMatch(
                                id ->
                                        data.sources().stream()
                                                .anyMatch(
                                                        s ->
                                                                s.id().equals(id)
                                                                        && !today.isAfter(
                                                                                s.reviewAfter())));
    }

    /** Match a complete registered spelling without dropping punctuation or expanding relationships. */
    public Optional<Skill> exactSpelling(String label) {
        if (!label.matches("[A-Za-z0-9./+ #_-]+")) {
            return Optional.empty();
        }
        var matches =
                data.skills().stream()
                        .filter(
                                skill ->
                                        skill.displayName() != null
                                                        && skill.displayName()
                                                                .equalsIgnoreCase(label)
                                                || skill.aliases().stream()
                                                        .anyMatch(
                                                                alias ->
                                                                        alias.equalsIgnoreCase(
                                                                                label)))
                        .toList();
        return matches.size() == 1 ? Optional.of(matches.getFirst()) : Optional.empty();
    }

    public static String normalize(String text) {
        return Objects.toString(text, "")
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", " ")
                .strip();
    }
}

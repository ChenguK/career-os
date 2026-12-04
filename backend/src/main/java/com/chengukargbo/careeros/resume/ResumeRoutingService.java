package com.chengukargbo.careeros.resume;

import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.materials.*;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.ObjectMapper;

import java.util.*;

@Service
public class ResumeRoutingService {
    private final JdbcTemplate jdbc;
    private final CareerMaterialService materials;
    private final ResumeExtractionService extraction;
    private final ObjectMapper json;

    public ResumeRoutingService(
            JdbcTemplate jdbc,
            CareerMaterialService materials,
            ResumeExtractionService extraction,
            ObjectMapper json) {
        this.jdbc = jdbc;
        this.materials = materials;
        this.extraction = extraction;
        this.json = json;
    }

    public record Review(
            ResumeRouting.Profile approved, ResumeRouting.Suggestion suggested, String notice) {}

    @Transactional(readOnly = true)
    public ResumeRouting.Profile approved(CareerMaterial material) {
        return jdbc.query(
                "select profile_json from resume_routing_profiles where material_id=? and material_digest is not distinct from ?",
                rows ->
                        rows.next()
                                ? json.readValue(rows.getString(1), ResumeRouting.Profile.class)
                                : null,
                material.getId(),
                material.getContentSha256());
    }

    public boolean hasProfile(Long id) {
        return Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "select exists(select 1 from resume_routing_profiles where material_id=?)",
                        Boolean.class,
                        id));
    }

    private ResumeRouting.Profile savedProfile(Long id) {
        return jdbc.query(
                "select profile_json from resume_routing_profiles where material_id=?",
                rows ->
                        rows.next()
                                ? json.readValue(rows.getString(1), ResumeRouting.Profile.class)
                                : null,
                id);
    }

    public Review analyze(Long id) {
        var material = materials.requireOwnedActive(id);
        try {
            var current = extraction.extract(id);
            var resume = json.readValue(current.structuredJson(), StructuredResume.class);
            var suggested = ResumeRouting.suggest(resume);
            return new Review(
                    savedProfile(material.getId()),
                    suggested,
                    suggested.evidence().isEmpty()
                            ? "CareerOS found limited evidence. You can set job families and titles manually."
                            : null);
        } catch (BusinessValidationException unavailable) {
            return new Review(
                    savedProfile(material.getId()),
                    null,
                    "CareerOS could not read this résumé reliably. You can set job families and titles manually.");
        }
    }

    @Transactional
    public ResumeRouting.Profile save(Long id, ResumeRouting.Profile request) {
        var material = materials.lockOwnedActiveResume(id);
        var profile =
                new ResumeRouting.Profile(
                        clean(request.primaryFamily()),
                        clean(request.additionalFamilies()),
                        clean(request.specialties()),
                        clean(request.titles()));
        persist(material, profile);
        return profile;
    }

    public record StrongResult(ResumeRouting.Profile profile, boolean added) {}

    @Transactional
    public StrongResult addStrong(Long id) {
        var material = materials.lockOwnedActiveResume(id);
        var previous = savedProfile(id);
        var base =
                previous == null
                        ? new ResumeRouting.Profile("", List.of(), List.of(), List.of())
                        : previous;
        var extracted = extraction.extract(id);
        var strong =
                ResumeRouting.suggest(
                                json.readValue(extracted.structuredJson(), StructuredResume.class))
                        .recommendations()
                        .stream()
                        .filter(match -> match.strength() == ResumeRouting.Strength.STRONG)
                        .toList();
        if (strong.isEmpty()) {
            return new StrongResult(base, false);
        }
        String primary =
                base.primaryFamily().isBlank() ? strong.getFirst().family() : base.primaryFamily();
        var updated =
                new ResumeRouting.Profile(
                        primary,
                        union(
                                base.additionalFamilies(),
                                strong.stream()
                                        .map(ResumeRouting.Recommendation::family)
                                        .filter(family -> !family.equalsIgnoreCase(primary))
                                        .toList()),
                        union(
                                base.specialties(),
                                strong.stream()
                                        .map(ResumeRouting.Recommendation::specialty)
                                        .toList()),
                        union(
                                base.titles(),
                                strong.stream()
                                        .flatMap(match -> match.titles().stream())
                                        .toList()));
        if (updated.equals(base) && approved(material) != null) {
            return new StrongResult(base, false);
        }
        // Do not make a stale replacement profile current by approving only a subset.
        if (previous != null && approved(material) == null) {
            throw new BusinessValidationException(
                    "Review and save the replacement résumé routing first.");
        }
        persist(material, updated);
        return new StrongResult(updated, true);
    }

    private static List<String> union(List<String> existing, List<String> additions) {
        var merged = new ArrayList<>(existing);
        for (String value : additions) {
            if (merged.stream().noneMatch(value::equalsIgnoreCase)) {
                merged.add(value);
            }
        }
        return clean(merged);
    }

    private void persist(CareerMaterial material, ResumeRouting.Profile profile) {
        jdbc.update(
                """
            insert into resume_routing_profiles(material_id,profile_json,material_digest) values (?,?,?)
            on conflict (material_id) do update set profile_json=excluded.profile_json,material_digest=excluded.material_digest
            """,
                material.getId(),
                json.writeValueAsString(profile),
                material.getContentSha256());
    }

    private static List<String> clean(List<String> values) {
        if (values == null || values.size() > 30) {
            throw new BusinessValidationException("Enter up to 30 associations per group");
        }
        return values.stream()
                .map(ResumeRoutingService::clean)
                .filter(value -> !value.isEmpty())
                .distinct()
                .toList();
    }

    private static String clean(String value) {
        if (value == null || value.length() > 160) {
            throw new BusinessValidationException(
                    "Each association must be at most 160 characters");
        }
        return value.strip();
    }
}

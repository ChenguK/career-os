package com.chengukargbo.careeros.resume;

import java.util.*;
import com.chengukargbo.careeros.materials.*;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@Service
public class ResumeRoutingService {
    private final JdbcTemplate jdbc;
    private final CareerMaterialService materials;
    private final ResumeExtractionService extraction;
    private final ObjectMapper json;

    public ResumeRoutingService(JdbcTemplate jdbc, CareerMaterialService materials,
                                ResumeExtractionService extraction, ObjectMapper json) {
        this.jdbc = jdbc;
        this.materials = materials;
        this.extraction = extraction;
        this.json = json;
    }

    public record Review(ResumeRouting.Profile approved, ResumeRouting.Suggestion suggested, String notice) {}

    @Transactional(readOnly = true)
    public ResumeRouting.Profile approved(CareerMaterial material) {
        return jdbc.query("select profile_json from resume_routing_profiles where material_id=? and material_digest is not distinct from ?",
            rows -> rows.next() ? json.readValue(rows.getString(1), ResumeRouting.Profile.class) : null,
            material.getId(), material.getContentSha256());
    }

    public boolean hasProfile(Long id) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
            "select exists(select 1 from resume_routing_profiles where material_id=?)", Boolean.class, id));
    }

    private ResumeRouting.Profile savedProfile(Long id) {
        return jdbc.query("select profile_json from resume_routing_profiles where material_id=?",
            rows -> rows.next() ? json.readValue(rows.getString(1), ResumeRouting.Profile.class) : null,
            id);
    }

    public Review analyze(Long id) {
        var material = materials.requireOwnedActive(id);
        try {
            var current = extraction.extract(id);
            var resume = json.readValue(current.structuredJson(), StructuredResume.class);
            var suggested = ResumeRouting.suggest(resume);
            return new Review(savedProfile(material.getId()), suggested, suggested.evidence().isEmpty()
                ? "CareerOS found limited evidence. You can set job families and titles manually." : null);
        } catch (BusinessValidationException unavailable) {
            return new Review(savedProfile(material.getId()), null, "CareerOS could not read this résumé reliably. You can set job families and titles manually.");
        }
    }

    @Transactional
    public ResumeRouting.Profile save(Long id, ResumeRouting.Profile request) {
        var material = materials.lockOwnedActiveResume(id);
        var profile = new ResumeRouting.Profile(clean(request.primaryFamily()), clean(request.additionalFamilies()),
            clean(request.specialties()), clean(request.titles()));
        jdbc.update("""
            insert into resume_routing_profiles(material_id,profile_json,material_digest) values (?,?,?)
            on conflict (material_id) do update set profile_json=excluded.profile_json,material_digest=excluded.material_digest
            """, id, json.writeValueAsString(profile), material.getContentSha256());
        return profile;
    }

    private static List<String> clean(List<String> values) {
        if (values == null || values.size() > 30) throw new BusinessValidationException("Enter up to 30 associations per group");
        return values.stream().map(ResumeRoutingService::clean).filter(value -> !value.isEmpty()).distinct().toList();
    }

    private static String clean(String value) {
        if (value == null || value.length() > 160) throw new BusinessValidationException("Each association must be at most 160 characters");
        return value.strip();
    }
}

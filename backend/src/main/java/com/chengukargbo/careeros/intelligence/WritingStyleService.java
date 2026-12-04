package com.chengukargbo.careeros.intelligence;

import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.profile.*;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/** A view over existing sources, not another repository of copied writing. */
@Service
public class WritingStyleService {
    public enum Disposition {
        USE,
        DO_NOT_USE,
        UNDECIDED
    }

    public record Source(
            String sourceKind,
            Long sourceId,
            Long applicationId,
            String title,
            String text,
            String authorship,
            boolean applicationApproved,
            String disposition,
            String archetype,
            String limitation) {
        public boolean eligible() {
            return "USE".equals(disposition)
                    && "USER_AUTHORED".equals(authorship)
                    && text != null
                    && !text.isBlank()
                    && limitation == null;
        }
    }

    public record Choice(Disposition disposition, String archetype) {}

    private final JdbcTemplate jdbc;
    private final ApplicantProfileRepository profiles;

    public WritingStyleService(JdbcTemplate jdbc, ApplicantProfileRepository profiles) {
        this.jdbc = jdbc;
        this.profiles = profiles;
    }

    private Long profile() {
        return profiles.findByProfileKey(ApplicantProfile.PRIMARY_PROFILE_KEY)
                .orElseThrow(() -> new BusinessValidationException("Applicant Profile is required"))
                .getId();
    }

    @Transactional(readOnly = true)
    public List<Source> inventory() {
        Long p = profile();
        List<Source> result = new ArrayList<>();
        result.addAll(
                jdbc.query(
                        """
   SELECT r.id,c.application_id,c.title,r.content,r.authorship,r.status,r.generation_evidence_json,
   coalesce(d.disposition,'UNDECIDED') disposition,coalesce(d.archetype,'TRADITIONAL') archetype
   FROM writing_revisions r JOIN writing_contents c ON c.id=r.writing_content_id
   LEFT JOIN writing_style_dispositions d ON d.source_kind='REVISION' AND d.source_id=r.id AND d.applicant_profile_id=?
   ORDER BY r.id
   """,
                        (r, n) ->
                                new Source(
                                        "REVISION",
                                        r.getLong("id"),
                                        r.getLong("application_id"),
                                        r.getString("title"),
                                        r.getString("content"),
                                        provenance(
                                                r.getString("authorship"),
                                                r.getString("generation_evidence_json")),
                                        "APPROVED".equals(r.getString("status")),
                                        r.getString("disposition"),
                                        r.getString("archetype"),
                                        "USER".equals(r.getString("authorship"))
                                                ? "Legacy USER label does not establish exact original authorship"
                                                : null),
                        p));
        result.addAll(
                jdbc.query(
                        """
   SELECT m.id,m.application_id,m.display_name,m.generated_text,m.artifact_scope,m.deleted_at,
   coalesce(d.disposition,'UNDECIDED') disposition,coalesce(d.archetype,'TRADITIONAL') archetype
   FROM career_materials m LEFT JOIN writing_style_dispositions d ON d.source_kind='MATERIAL' AND d.source_id=m.id AND d.applicant_profile_id=?
   WHERE m.applicant_profile_id=? AND m.material_type='COVER_LETTER'
   AND NOT EXISTS (SELECT 1 FROM writing_artifacts a WHERE a.career_material_id=m.id)
   ORDER BY m.id
   """,
                        (r, n) ->
                                new Source(
                                        "MATERIAL",
                                        r.getLong("id"),
                                        r.getObject("application_id", Long.class),
                                        r.getString("display_name"),
                                        r.getString("generated_text"),
                                        "APPLICATION_GENERATED"
                                                        .equals(r.getString("artifact_scope"))
                                                ? "AI_GENERATED"
                                                : "LEGACY_UNKNOWN",
                                        false,
                                        r.getString("disposition"),
                                        r.getString("archetype"),
                                        r.getString("generated_text") == null
                                                ? (r.getObject("deleted_at") != null
                                                        ? "Artifact was cleaned up; text is not durably available"
                                                        : "Artifact text has not been recovered and authorship is unestablished")
                                                : null),
                        p,
                        p));
        return List.copyOf(result);
    }

    public static String provenance(String value) {
        return switch (value) {
            case "AI_ASSISTED" -> "AI_ASSISTED";
            case "AI_GENERATED" -> "AI_GENERATED";
            case "AI_GENERATED_USER_EDITED" -> "AI_GENERATED_USER_EDITED";
            case "USER_AUTHORED" -> "USER_AUTHORED";
            case "USER_EDITED" -> "USER_EDITED";
            case "IMPORTED" -> "IMPORTED";
            default -> "LEGACY_UNKNOWN";
        };
    }

    public static String provenance(String value, String evidence) {
        if (evidence != null) {
            try {
                var root = new tools.jackson.databind.ObjectMapper().readTree(evidence);
                if (root.path("writingSource")
                        .asText()
                        .startsWith("CareerOS deterministic cover-letter composer")) {
                    return "DETERMINISTIC_GENERATED";
                }
            } catch (RuntimeException ignored) {
                return "AUTHORSHIP_UNCERTAIN";
            }
        }
        return provenance(value);
    }

    @Transactional
    public List<Source> choose(String kind, Long id, Choice choice) {
        var source =
                inventory().stream()
                        .filter(v -> v.sourceKind().equals(kind) && v.sourceId().equals(id))
                        .findFirst()
                        .orElseThrow(
                                () ->
                                        new BusinessValidationException(
                                                "Writing source is unavailable"));
        if (choice == null || choice.disposition() == null) {
            throw new BusinessValidationException("Choose a style-reuse disposition");
        }
        if (choice.disposition() == Disposition.USE
                && (source.text() == null
                        || source.limitation() != null
                        || !"USER_AUTHORED".equals(source.authorship()))) {
            throw new BusinessValidationException(
                    "This source cannot be used until text and provenance are available");
        }
        String style = Objects.requireNonNullElse(choice.archetype(), "TRADITIONAL");
        if (!Set.of(
                        "TRADITIONAL",
                        "CONCISE",
                        "TECHNICAL",
                        "PROJECT_FOCUSED",
                        "PERSONAL_NARRATIVE",
                        "COMPANY_VALUES")
                .contains(style)) {
            throw new BusinessValidationException("Unknown writing style");
        }
        jdbc.update(
                "INSERT INTO writing_style_dispositions(source_kind,source_id,applicant_profile_id,disposition,archetype) VALUES (?,?,?,?,?) ON CONFLICT(source_kind,source_id,applicant_profile_id) DO UPDATE SET disposition=excluded.disposition,archetype=excluded.archetype,recorded_at=now()",
                kind,
                id,
                profile(),
                choice.disposition().name(),
                style);
        return inventory();
    }

    public List<WritingIntelligenceProvider.Evidence> selected(String archetype) {
        return inventory().stream()
                .filter(Source::eligible)
                .filter(v -> archetype == null || archetype.equals(v.archetype()))
                .limit(3)
                .map(
                        v ->
                                new WritingIntelligenceProvider.Evidence(
                                        "STYLE:" + v.sourceKind() + ":" + v.sourceId(),
                                        v.authorship(),
                                        v.text()))
                .toList();
    }
}

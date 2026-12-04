package com.chengukargbo.careeros.intelligence;

import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.profile.*;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.ObjectMapper;

import java.util.*;

/** Originals and interpretations are separate, append-only, applicant-scoped records. */
@Service
public class ApplicantKnowledgeService {
    public enum Kind {
        SKILL,
        CAREER_STORY
    }

    public enum Disposition {
        PROPOSED,
        APPROVED,
        SKIPPED
    }

    public enum ExperienceContext {
        PROFESSIONAL_UNSPECIFIED,
        UNSPECIFIED_EXPERIENCE,
        PAID_EMPLOYMENT,
        PAID_FREELANCE_CONTRACT,
        UNPAID_PROFESSIONAL,
        PERSONAL_PROJECT,
        OPEN_SOURCE,
        BOOTCAMP_PROJECT,
        INDEPENDENT_LEARNING,
        HANDS_ON_TOTAL,
        COMMERCIAL_PRODUCTION,
        TRAINING_COURSEWORK,
        VOLUNTEER,
        UNVERIFIED_RESUME_INFERENCE
    }

    public record Experience(
            java.math.BigDecimal duration,
            String unit,
            boolean approximate,
            ExperienceContext context,
            String organization,
            String workDescription,
            java.time.LocalDate startDate,
            java.time.LocalDate endDate,
            String scope,
            Long engagementRevisionId,
            String evidenceSource,
            String verificationStatus,
            String verifiedAt,
            Long applicationId,
            String externalQuestionId,
            String questionFingerprint,
            String approvedAnswerHash) {
        public java.math.BigDecimal durationIn(String requestedUnit) {
            if (unit.equals(requestedUnit)) {
                return duration;
            }
            if (unit.equals("YEARS") && requestedUnit.equals("MONTHS")) {
                return duration.multiply(new java.math.BigDecimal("12"));
            }
            if (unit.equals("MONTHS") && requestedUnit.equals("YEARS")) {
                try {
                    return duration.divide(new java.math.BigDecimal("12"));
                } catch (ArithmeticException nonterminating) {
                    return null;
                }
            }
            return null;
        }

        public boolean professional() {
            return context == ExperienceContext.PROFESSIONAL_UNSPECIFIED
                    || context == ExperienceContext.PAID_EMPLOYMENT
                    || context == ExperienceContext.PAID_FREELANCE_CONTRACT
                    || context == ExperienceContext.UNPAID_PROFESSIONAL;
        }
    }

    public record Meaning(
            String firstUseTimeframe,
            String approximateDuration,
            String professionalDuration,
            String frequency,
            String recency,
            List<String> usageContexts,
            List<String> supportingProjects,
            List<String> supportingEmployment,
            String training,
            List<String> interpretations,
            Experience experience) {
        public Meaning(
                String first,
                String approximate,
                String professional,
                String frequency,
                String recency,
                List<String> contexts,
                List<String> projects,
                List<String> employment,
                String training,
                List<String> interpretations) {
            this(
                    first,
                    approximate,
                    professional,
                    frequency,
                    recency,
                    contexts,
                    projects,
                    employment,
                    training,
                    interpretations,
                    null);
        }

        public Meaning {
            usageContexts = copy(usageContexts);
            supportingProjects = copy(supportingProjects);
            supportingEmployment = copy(supportingEmployment);
            interpretations = copy(interpretations);
        }

        private static List<String> copy(List<String> v) {
            return v == null ? List.of() : List.copyOf(v);
        }
    }

    public record Input(
            String topic,
            Kind kind,
            String originalLanguage,
            Meaning meaning,
            Disposition disposition,
            Long parentRevisionId,
            Long sourceQuestionId) {}

    public record View(
            Long id,
            String topic,
            String kind,
            String originalLanguage,
            Meaning meaning,
            String disposition,
            Long parentRevisionId,
            Long sourceApplicationId,
            Long sourceQuestionId,
            String sourceQuestionText,
            String sourceExecutableAnswer,
            String interpretationProvenance) {}

    private final JdbcTemplate jdbc;
    private final ApplicantProfileRepository profiles;
    private final ObjectMapper json;

    public ApplicantKnowledgeService(
            JdbcTemplate jdbc, ApplicantProfileRepository profiles, ObjectMapper json) {
        this.jdbc = jdbc;
        this.profiles = profiles;
        this.json = json;
    }

    private Long profile() {
        return profiles.findByProfileKey(ApplicantProfile.PRIMARY_PROFILE_KEY)
                .orElseThrow(() -> new BusinessValidationException("Applicant Profile is required"))
                .getId();
    }

    @Transactional(readOnly = true)
    public List<View> history() {
        return history(profile());
    }

    private List<View> history(Long profile) {
        return jdbc.query(
                "SELECT * FROM applicant_knowledge_revisions WHERE applicant_profile_id=? ORDER BY id",
                (r, n) ->
                        new View(
                                r.getLong("id"),
                                r.getString("topic"),
                                r.getString("knowledge_kind"),
                                r.getString("original_language"),
                                json.readValue(
                                        r.getString("structured_meaning_json"), Meaning.class),
                                r.getString("disposition"),
                                r.getObject("parent_revision_id", Long.class),
                                r.getObject("source_application_id", Long.class),
                                r.getObject("source_question_id", Long.class),
                                r.getString("source_question_text"),
                                r.getString("source_executable_answer"),
                                r.getString("interpretation_provenance")),
                profile);
    }

    public List<View> approvedFor(String topic) {
        List<View> all = history();
        Set<Long> superseded = new HashSet<>();
        for (var v : all) {
            if (!v.disposition().equals("PROPOSED")) {
                Long parent = v.parentRevisionId();
                while (parent != null && superseded.add(parent)) {
                    Long id = parent;
                    parent =
                            all.stream()
                                    .filter(a -> a.id().equals(id))
                                    .map(View::parentRevisionId)
                                    .filter(Objects::nonNull)
                                    .findFirst()
                                    .orElse(null);
                }
            }
        }
        return all.stream()
                .filter(
                        v ->
                                v.disposition().equals("APPROVED")
                                        && !superseded.contains(v.id())
                                        && v.topic().equalsIgnoreCase(topic))
                .toList();
    }

    @Transactional
    public View save(Input input) {
        if (input == null
                || input.topic() == null
                || input.topic().isBlank()
                || input.kind() == null
                || input.disposition() == null) {
            throw new BusinessValidationException(
                    "Knowledge topic, kind and disposition are required");
        }
        String original = Objects.requireNonNullElse(input.originalLanguage(), "");
        if (original.length() > 20000
                || input.disposition() != Disposition.SKIPPED && original.isBlank()) {
            throw new BusinessValidationException(
                    "Preserve your original description, or skip this optional question");
        }
        Long profile = profile(), app = null, sourceQuestion = input.sourceQuestionId();
        String question = null, scalar = null;
        boolean bindingProposal = false;
        if (input.parentRevisionId() != null) {
            var prior =
                    history(profile).stream()
                            .filter(v -> v.id().equals(input.parentRevisionId()))
                            .findFirst()
                            .orElseThrow(
                                    () ->
                                            new BusinessValidationException(
                                                    "Knowledge source is unavailable"));
            if (!prior.topic().equalsIgnoreCase(input.topic())
                    || !prior.kind().equals(input.kind().name())) {
                throw new BusinessValidationException(
                        "A correction must retain the original topic and kind");
            }
            bindingProposal =
                    sourceQuestion != null
                            && prior.sourceQuestionId() == null
                            && prior.disposition().equals("PROPOSED")
                            && input.disposition() == Disposition.APPROVED
                            && prior.meaning().usageContexts().stream()
                                    .anyMatch(v -> v.startsWith("QUESTION:"));
            if (sourceQuestion != null
                    && !bindingProposal
                    && !Objects.equals(sourceQuestion, prior.sourceQuestionId())) {
                throw new BusinessValidationException(
                        "A correction cannot replace its historical employer-question source");
            }
            if (!bindingProposal) {
                sourceQuestion = prior.sourceQuestionId();
            }
            app = prior.sourceApplicationId();
            question = prior.sourceQuestionText();
            scalar = prior.sourceExecutableAnswer();
        }
        if (sourceQuestion != null && (input.parentRevisionId() == null || bindingProposal)) {
            var rows =
                    jdbc.queryForList(
                            "SELECT q.application_id,q.question_text,q.approved_answer,q.observed_fingerprint FROM application_questions q JOIN applications a ON a.id=q.application_id WHERE q.id=? AND q.status='APPROVED'",
                            sourceQuestion);
            if (rows.size() != 1) {
                throw new BusinessValidationException(
                        "An approved application answer is required for retention");
            }
            var row = rows.getFirst();
            if (bindingProposal) {
                var prior =
                        history(profile).stream()
                                .filter(v -> v.id().equals(input.parentRevisionId()))
                                .findFirst()
                                .orElseThrow();
                if (!prior.meaning()
                                .usageContexts()
                                .contains("APPLICATION:" + row.get("application_id"))
                        || !prior.meaning()
                                .usageContexts()
                                .contains("QUESTION:" + row.get("observed_fingerprint"))) {
                    throw new BusinessValidationException(
                            "The confirmed source does not match this application clarification.");
                }
            }
            app = ((Number) row.get("application_id")).longValue();
            question = (String) row.get("question_text");
            scalar = (String) row.get("approved_answer");
        }
        Meaning meaning =
                input.meaning() == null
                        ? new Meaning(null, null, null, null, null, null, null, null, null, null)
                        : input.meaning();
        if (input.disposition() == Disposition.SKIPPED && meaning.experience() != null) {
            meaning =
                    new Meaning(
                            meaning.firstUseTimeframe(),
                            meaning.approximateDuration(),
                            meaning.professionalDuration(),
                            meaning.frequency(),
                            meaning.recency(),
                            meaning.usageContexts(),
                            meaning.supportingProjects(),
                            meaning.supportingEmployment(),
                            meaning.training(),
                            meaning.interpretations(),
                            null);
        }
        if (meaning.experience() != null) {
            Experience e = meaning.experience();
            if (e.duration() == null
                    || e.duration().signum() < 0
                    || e.duration()
                                    .compareTo(
                                            new java.math.BigDecimal(
                                                    "MONTHS".equals(e.unit()) ? "1440" : "120"))
                            > 0
                    || !Set.of("YEARS", "MONTHS").contains(Objects.toString(e.unit(), ""))
                    || e.context() == null) {
                throw new BusinessValidationException(
                        "Supply a nonnegative duration, years or months, and the actual experience context.");
            }
            if (e.startDate() != null
                    && e.endDate() != null
                    && e.startDate().isAfter(e.endDate())) {
                throw new BusinessValidationException(
                        "The verified end date cannot precede the start date.");
            }
            if (e.engagementRevisionId() != null
                    && history(profile).stream()
                            .noneMatch(
                                    v ->
                                            v.id().equals(e.engagementRevisionId())
                                                    && v.kind().equals("CAREER_STORY")
                                                    && v.disposition().equals("APPROVED"))) {
                throw new BusinessValidationException(
                        "Choose an approved professional engagement from your own saved information.");
            }
            if (e.scope() == null
                    || e.scope().isBlank()
                    || e.scope().length() > 200
                    || Objects.toString(e.workDescription(), "").length() > 3000
                    || Objects.toString(e.organization(), "").length() > 200) {
                throw new BusinessValidationException(
                        "Bounded experience scope and description are required.");
            }
            boolean confirmed =
                    input.disposition() == Disposition.APPROVED
                            && e.context() != ExperienceContext.UNVERIFIED_RESUME_INFERENCE;
            var stamped =
                    new Experience(
                            e.duration(),
                            e.unit(),
                            e.approximate(),
                            e.context(),
                            e.organization(),
                            e.workDescription(),
                            e.startDate(),
                            e.endDate(),
                            e.scope(),
                            e.engagementRevisionId(),
                            "APPLICANT_SUPPLIED_FIELDS",
                            confirmed ? "APPLICANT_CONFIRMED" : "UNVERIFIED",
                            confirmed ? java.time.OffsetDateTime.now().toString() : null,
                            e.applicationId(),
                            e.externalQuestionId(),
                            e.questionFingerprint(),
                            e.approvedAnswerHash());
            meaning =
                    new Meaning(
                            meaning.firstUseTimeframe(),
                            meaning.approximateDuration(),
                            meaning.professionalDuration(),
                            meaning.frequency(),
                            meaning.recency(),
                            meaning.usageContexts(),
                            meaning.supportingProjects(),
                            meaning.supportingEmployment(),
                            meaning.training(),
                            meaning.interpretations(),
                            stamped);
        }
        Long id =
                jdbc.queryForObject(
                        "INSERT INTO applicant_knowledge_revisions(applicant_profile_id,parent_revision_id,topic,knowledge_kind,original_language,structured_meaning_json,interpretation_provenance,disposition,source_application_id,source_question_id,source_question_text,source_executable_answer) VALUES (?,?,?,?,?,?,?,?,?,?,?,?) RETURNING id",
                        Long.class,
                        profile,
                        input.parentRevisionId(),
                        input.topic().trim(),
                        input.kind().name(),
                        original,
                        json.writeValueAsString(meaning),
                        "APPLICANT_SUPPLIED_FIELDS",
                        input.disposition().name(),
                        app,
                        sourceQuestion,
                        question,
                        scalar);
        return history(profile).stream().filter(v -> v.id().equals(id)).findFirst().orElseThrow();
    }
}

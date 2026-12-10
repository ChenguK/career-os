package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.answers.ApprovedAnswerService;
import com.chengukargbo.careeros.profile.*;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@Service
@Transactional(readOnly = true)
public class PreparationAuthorityService {
    public enum Source {
        VERIFIED_APPLICANT_PROFILE,
        DERIVED_VERIFIED_VALUE,
        APPROVED_ANSWER,
        APPLICATION_APPROVED_ANSWER,
        VERIFIED_RESUME,
        VERIFIED_APPLICANT_KNOWLEDGE,
        NO_TRUSTED_ANSWER,
        CONFLICTING_VERIFIED_VALUES
    }

    public record FactComponent(
            String canonicalKey, String value, String authoritySource, String profileVersion) {}

    public record Authority(
            Source source, boolean available, String safeValue, List<FactComponent> components) {
        public Authority(Source source, boolean available, String value) {
            this(source, available, value, List.of());
        }
    }

    private com.chengukargbo.careeros.intelligence.ApplicantKnowledgeService knowledge;

    @org.springframework.beans.factory.annotation.Autowired
    void knowledge(com.chengukargbo.careeros.intelligence.ApplicantKnowledgeService value) {
        knowledge = value;
    }

    public Authority experience(
            String wording, com.chengukargbo.careeros.questions.QuestionEnums.AnswerType type) {
        var parsed = ExperienceQuestion.parse(wording, type);
        if (parsed.isEmpty() || parsed.get().narrative()) {
            return none();
        }
        var question = parsed.get();
        var values =
                (knowledge == null
                                ? java.util.List
                                        .<com.chengukargbo.careeros.intelligence
                                                        .ApplicantKnowledgeService.View>
                                                of()
                                : knowledge.approvedFor(
                                        ExperienceQuestion.topicKey(question.topic())))
                        .stream()
                                .filter(v -> v.meaning().experience() != null)
                                .filter(
                                        v -> {
                                            var e = v.meaning().experience();
                                            return "APPLICANT_CONFIRMED"
                                                            .equals(e.verificationStatus())
                                                    && "GLOBAL".equals(e.scope())
                                                    && (ExperienceQuestion.compatible(wording, e)
                                                            || confirmedZeroProfessionalAnswer(
                                                                    question, e))
                                                    && (question.usage()
                                                            || e.durationIn(question.unit())
                                                                    != null);
                                        })
                                .toList();
        if (values.isEmpty()) {
            var legacy = conditionalKey(wording, type);
            if (legacy.isPresent()) {
                return answers.findAll().stream()
                        .filter(
                                a ->
                                        a.effectiveReusable()
                                                && legacy.get().equals(a.canonicalKey())
                                                && a.answerType()
                                                        == com.chengukargbo.careeros.answers
                                                                .AnswerType.NUMBER
                                                && a.resolvedNumberValue() != null
                                                && a.resolvedNumberValue().signum() >= 0
                                                && ApplicantFactSemanticResolver.normalize(
                                                                a.representativeQuestion())
                                                        .equals(
                                                                ApplicantFactSemanticResolver
                                                                        .normalize(wording)))
                        .map(
                                a ->
                                        new Authority(
                                                Source.APPROVED_ANSWER,
                                                true,
                                                a.resolvedNumberValue()
                                                        .stripTrailingZeros()
                                                        .toPlainString()))
                        .findFirst()
                        .orElseGet(this::none);
            }
            return none();
        }
        if (values.size() != 1) {
            return new Authority(Source.CONFLICTING_VERIFIED_VALUES, false, null);
        }
        var record = values.getFirst();
        String duration =
                question.usage()
                        ? Boolean.toString(record.meaning().experience().duration().signum() > 0)
                        : record.meaning()
                                .experience()
                                .durationIn(question.unit())
                                .stripTrailingZeros()
                                .toPlainString();
        return new Authority(
                Source.VERIFIED_APPLICANT_KNOWLEDGE,
                true,
                duration,
                List.of(
                        new FactComponent(
                                "experience_duration",
                                duration,
                                Source.VERIFIED_APPLICANT_KNOWLEDGE.name(),
                                "KNOWLEDGE:" + record.id())));
    }

    /** Compatibility for an earlier zero answer whose supporting context was stored as personal.
     * The approved employer answer proves zero professional years; the personal context is not reclassified.
     */
    private boolean confirmedZeroProfessionalAnswer(
            ExperienceQuestion question,
            com.chengukargbo.careeros.intelligence.ApplicantKnowledgeService.Experience
                    experience) {
        if (jdbc == null
                || question.usage()
                || question.category() != ExperienceQuestion.Category.PROFESSIONAL
                || experience.duration().signum() != 0
                || experience.applicationId() == null
                || experience.externalQuestionId() == null
                || !answerHash("0").equals(experience.approvedAnswerHash())) {
            return false;
        }
        var source =
                jdbc.queryForList(
                        "select question_text,approved_answer from application_questions where application_id=? and external_question_key=? and status='APPROVED' and observed_fingerprint=?",
                        experience.applicationId(),
                        experience.externalQuestionId(),
                        experience.questionFingerprint());
        if (source.size() != 1 || !"0".equals(source.getFirst().get("approved_answer"))) {
            return false;
        }
        return ExperienceQuestion.parse(
                        (String) source.getFirst().get("question_text"),
                        com.chengukargbo.careeros.questions.QuestionEnums.AnswerType.TEXT)
                .map(
                        original ->
                                original.category() == ExperienceQuestion.Category.PROFESSIONAL
                                        && ExperienceQuestion.topicKey(original.topic())
                                                .equals(
                                                        ExperienceQuestion.topicKey(
                                                                question.topic())))
                .orElse(false);
    }

    public static String answerHash(String answer) {
        try {
            return HexFormat.of()
                    .formatHex(
                            java.security.MessageDigest.getInstance("SHA-256")
                                    .digest(
                                            Objects.toString(answer, "")
                                                    .strip()
                                                    .getBytes(
                                                            java.nio.charset.StandardCharsets
                                                                    .UTF_8)));
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    public boolean staleExperienceAnswer(Long app, String external, String wording, String answer) {
        if (knowledge == null || answer == null) {
            return false;
        }
        if (applications != null
                && applications
                        .findById(app)
                        .map(a -> !Set.of("SAVED", "PREPARING").contains(a.getStatus().name()))
                        .orElse(true)) {
            return false;
        }
        var parsed =
                ExperienceQuestion.parse(
                        wording, com.chengukargbo.careeros.questions.QuestionEnums.AnswerType.TEXT);
        if (parsed.isEmpty()) {
            return false;
        }
        String topic = ExperienceQuestion.topicKey(parsed.get().topic());
        var current = knowledge.approvedFor(topic);
        Set<Long> bound = new HashSet<>();
        if (jdbc != null) {
            for (String provenance :
                    jdbc.queryForList(
                            "select h.provenance from application_question_answer_history h join application_questions q on q.id=h.application_question_id where q.application_id=? and q.external_question_key=? and h.answer_status='APPROVED' and h.provenance like '{%'",
                            String.class, app, external)) {
                try {
                    var binding = json.readTree(provenance);
                    if ("APPLICANT_KNOWLEDGE_BINDING".equals(binding.path("kind").asText())
                            && answerHash(answer).equals(binding.path("answerHash").asText())) {
                        bound.add(binding.path("knowledgeRevisionId").asLong());
                    }
                } catch (Exception malformed) {
                    /* Historical free-form provenance is not answer authority. */
                }
            }
        }
        return knowledge.history().stream()
                .filter(
                        v ->
                                v.topic().equals(topic)
                                        && v.disposition().equals("APPROVED")
                                        && v.meaning().experience() != null)
                .filter(
                        v -> {
                            var e = v.meaning().experience();
                            return bound.contains(v.id())
                                    || Objects.equals(e.applicationId(), app)
                                            && Objects.equals(e.externalQuestionId(), external)
                                            && Objects.equals(
                                                    e.approvedAnswerHash(), answerHash(answer));
                        })
                .anyMatch(
                        v ->
                                current.stream()
                                        .noneMatch(
                                                c ->
                                                        c.meaning().experience() != null
                                                                && Objects.equals(
                                                                        c.meaning()
                                                                                .experience()
                                                                                .duration(),
                                                                        v.meaning()
                                                                                .experience()
                                                                                .duration())
                                                                && Objects.equals(
                                                                        c.meaning()
                                                                                .experience()
                                                                                .context(),
                                                                        v.meaning()
                                                                                .experience()
                                                                                .context())
                                                                && Objects.equals(
                                                                        c.meaning()
                                                                                .experience()
                                                                                .workDescription(),
                                                                        v.meaning()
                                                                                .experience()
                                                                                .workDescription())
                                                                && Objects.equals(
                                                                        c.meaning()
                                                                                .experience()
                                                                                .unit(),
                                                                        v.meaning()
                                                                                .experience()
                                                                                .unit())
                                                                && Objects.equals(
                                                                        c.meaning()
                                                                                .experience()
                                                                                .organization(),
                                                                        v.meaning()
                                                                                .experience()
                                                                                .organization())
                                                                && Objects.equals(
                                                                        c.meaning()
                                                                                .experience()
                                                                                .scope(),
                                                                        v.meaning()
                                                                                .experience()
                                                                                .scope())));
    }

    private final ApplicantProfileRepository profiles;
    private final ApprovedAnswerService answers;

    public PreparationAuthorityService(
            ApplicantProfileRepository profiles, ApprovedAnswerService answers) {
        this.profiles = profiles;
        this.answers = answers;
    }

    public static final String REMOTE_CONSTRAINT = "APPLICANT_CONSTRAINT_DECISION";

    public record Constraint(
            boolean blocked,
            String message,
            String state,
            String version,
            List<String> requirements) {
        public Constraint(boolean blocked, String message) {
            this(blocked, message, blocked ? "CONFLICT" : "NO_KNOWN_CONFLICT", null, List.of());
        }
    }

    public static final class EligibilityConflict
            extends com.chengukargbo.careeros.common.exception.BusinessValidationException {
        public EligibilityConflict(String message) {
            super(message);
        }
    }

    private org.springframework.jdbc.core.JdbcTemplate jdbc;
    private com.chengukargbo.careeros.applications.ApplicationRepository applications;
    private com.chengukargbo.careeros.humanreview.HumanReviewTaskRepository tasks;
    private com.chengukargbo.careeros.applications.lock.ApplicationLockService locks;
    private com.chengukargbo.careeros.generation.ApplicationGenerationContextService contexts;
    private com.chengukargbo.careeros.generation.JobContextObservationRepository observations;
    private final tools.jackson.databind.ObjectMapper json =
            new tools.jackson.databind.ObjectMapper();

    private record Cached(String version, Constraint value) {}

    private final java.util.concurrent.ConcurrentMap<Long, Cached> eligibilityCache =
            new java.util.concurrent.ConcurrentHashMap<>();

    @org.springframework.beans.factory.annotation.Autowired
    void constraintPersistence(
            org.springframework.jdbc.core.JdbcTemplate jdbc,
            com.chengukargbo.careeros.applications.ApplicationRepository applications,
            com.chengukargbo.careeros.humanreview.HumanReviewTaskRepository tasks,
            @org.springframework.context.annotation.Lazy
                    com.chengukargbo.careeros.applications.lock.ApplicationLockService locks) {
        this.jdbc = jdbc;
        this.applications = applications;
        this.tasks = tasks;
        this.locks = locks;
    }

    @org.springframework.beans.factory.annotation.Autowired
    void eligibilityContext(
            @org.springframework.context.annotation.Lazy
                    com.chengukargbo.careeros.generation.ApplicationGenerationContextService
                            contexts,
            com.chengukargbo.careeros.generation.JobContextObservationRepository observations) {
        this.contexts = contexts;
        this.observations = observations;
    }

    private List<Map<String, Object>> decisions(Long app) {
        return jdbc == null
                ? List.of()
                : jdbc.queryForList(
                        "select e.id,e.reason_code,e.human_review_task_id,t.application_id as source_application_id,e.safe_metadata_json::text as metadata from human_intervention_events e join application_human_review_tasks t on t.id=e.human_review_task_id where (t.application_id=? or e.safe_metadata_json->>'scope'='JOB_SEARCH') and e.event_type=? and e.safe_metadata_json->>'constraint'='REMOTE_ONLY' order by e.id desc",
                        app,
                        REMOTE_CONSTRAINT);
    }

    /** Pure local projection: never acquires a posting, creates tasks, or spends inference quota. */
    public Constraint constraint(Long app) {
        return constraint(app, false);
    }

    private Constraint constraint(Long app, boolean forceReview) {
        var decisions = decisions(app);
        var confirmed =
                decisions.stream()
                        .filter(d -> "REMOTE_ONLY_CONFIRMED".equals(d.get("reason_code")))
                        .findFirst();
        if (confirmed.isEmpty()) {
            return new Constraint(false, null, "NO_ESTABLISHED_HARD_CONSTRAINT", null, List.of());
        }
        if (contexts == null) {
            return new Constraint(true, "Review your remote-only requirement before continuing.");
        }
        var application = applications.findWithJobOpportunityById(app).orElseThrow();
        var job = application.getJobOpportunity();
        String fingerprint = contexts.currentJobFingerprint(app), text = job.getJobDescription();
        if ((text == null || text.isBlank()) && fingerprint != null) {
            text =
                    observations
                            .findFirstByApplicationIdOrderByObservedAtDesc(app)
                            .filter(o -> fingerprint.equals(o.getSourceFingerprint()))
                            .map(
                                    com.chengukargbo.careeros.generation.JobContextObservation
                                            ::getFullText)
                            .orElse(null);
        }
        String contextVersion = jobContextVersion(app);
        var latest =
                decisions.stream()
                        .filter(
                                d ->
                                        app.equals(
                                                        ((Number) d.get("source_application_id"))
                                                                .longValue())
                                                && !"REMOTE_ONLY_CONFIRMED"
                                                        .equals(d.get("reason_code")))
                        .findFirst()
                        .orElse(decisions.getFirst());
        String version = contextVersion + ":" + confirmed.get().get("id") + ":" + latest.get("id");
        var cached = eligibilityCache.get(app);
        if (!forceReview && cached != null && cached.version().equals(version)) {
            return cached.value();
        }
        // A persisted conflict is reusable across restarts only for this exact context and decision
        // version.
        var recorded =
                jdbc.queryForList(
                        "select e.safe_metadata_json::text as metadata from human_intervention_events e join application_human_review_tasks t on t.id=e.human_review_task_id where t.application_id=? and e.event_type='JOB_ELIGIBILITY_EVALUATED' and e.safe_metadata_json->>'version'=? order by e.id desc limit 1",
                        app,
                        version);
        Constraint value = null;
        if (!forceReview && !recorded.isEmpty()) {
            try {
                value =
                        json.treeToValue(
                                json.readTree(recorded.getFirst().get("metadata").toString())
                                        .get("assessment"),
                                Constraint.class);
            } catch (Exception ignored) {
                /* Recompute from authoritative local records, never trust malformed cache evidence. */
            }
        }
        if (value == null) {
            var requirements = officeRequirements(text, job.getRemoteType());
            boolean overridden = false;
            if ("OVERRIDE_THIS_APPLICATION".equals(latest.get("reason_code"))) {
                try {
                    var metadata = json.readTree(latest.get("metadata").toString());
                    overridden =
                            contextVersion.equals(metadata.path("jobContextVersion").asText())
                                    && decisions.stream()
                                            .anyMatch(
                                                    d ->
                                                            "REMOTE_ONLY_CONFIRMED"
                                                                            .equals(
                                                                                    d.get(
                                                                                            "reason_code"))
                                                                    && d.get("id")
                                                                            .toString()
                                                                            .equals(
                                                                                    metadata.path(
                                                                                                    "constraintEventId")
                                                                                            .asText()));
                } catch (Exception ignored) {
                }
            }
            boolean unknown = fingerprint == null && requirements.isEmpty();
            boolean conflict = !requirements.isEmpty() && !overridden;
            String message =
                    conflict
                            ? String.join(" ", requirements)
                                    + " Your confirmed job requirement is remote work."
                            : unknown
                                    ? "CareerOS needs verified job requirements before it can prepare this application."
                                    : null;
            value =
                    new Constraint(
                            conflict,
                            message,
                            unknown
                                    ? "REQUIREMENTS_UNAVAILABLE"
                                    : overridden
                                            ? "APPLICATION_EXCEPTION"
                                            : conflict ? "CONFLICT" : "NO_KNOWN_CONFLICT",
                            version,
                            requirements);
        }
        if (eligibilityCache.size() > 256) {
            eligibilityCache.clear();
        }
        eligibilityCache.put(app, new Cached(version, value));
        return value;
    }

    private String jobContextVersion(Long app) {
        var job = applications.findWithJobOpportunityById(app).orElseThrow().getJobOpportunity();
        String identity =
                "ELIGIBILITY_V1|"
                        + Objects.toString(contexts.currentJobFingerprint(app), "NO_CONTEXT")
                        + "|"
                        + job.getId()
                        + "|"
                        + job.getRemoteType()
                        + "|"
                        + job.getApplicationUrl()
                        + "|"
                        + job.getPositionTitle();
        try {
            return HexFormat.of()
                    .formatHex(
                            java.security.MessageDigest.getInstance("SHA-256")
                                    .digest(
                                            identity.getBytes(
                                                    java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    static List<String> officeRequirements(
            String text, com.chengukargbo.careeros.jobs.RemoteType arrangement) {
        var result = new ArrayList<String>();
        if (text != null) {
            for (String line : text.split("\\R")) {
                String v = line.strip();
                if (v.length() > 1000
                        || v.matches(
                                "(?i).*(preferred|optional|benefits?|reimbursement|headquartered|not required|no office attendance).*")) {
                    continue;
                }
                if (v.matches("(?i).*(experience|background|previous|prior|familiarity).*")
                        && !v.matches(
                                "(?i).*(in[- ]office availability|office attendance|(?:5|five) days|must (?:work|be|attend)|required to (?:work|be|attend)).*")) {
                    continue;
                }
                boolean
                        office =
                                v.matches(
                                        "(?i).*(in[- ]office|on[- ]?site|office attendance|hybrid).*"),
                        required =
                                v.matches(
                                        "(?i).*(required|must|mandatory|in[- ]office availability|(?:5|five) days[ /]*(?:a |per |/)?week).*");
                if (office && required) {
                    result.add(v);
                }
                if (result.size() == 5) {
                    break;
                }
            }
        }
        if (result.isEmpty()
                && (arrangement == com.chengukargbo.careeros.jobs.RemoteType.ONSITE
                        || arrangement == com.chengukargbo.careeros.jobs.RemoteType.HYBRID)) {
            result.add(
                    "The job is listed as "
                            + (arrangement == com.chengukargbo.careeros.jobs.RemoteType.ONSITE
                                    ? "onsite."
                                    : "hybrid, requiring office attendance."));
        }
        return List.copyOf(result);
    }

    /** Record only a genuine applicant decision boundary, using the existing task/event journal. */
    @Transactional
    public Constraint evaluate(Long app) {
        applications.lockForMaterialSelectionById(app);
        var value = constraint(app);
        if (value.version() == null || "REQUIREMENTS_UNAVAILABLE".equals(value.state())) {
            return value;
        }
        var fact =
                decisions(app).stream()
                        .filter(d -> "REMOTE_ONLY_CONFIRMED".equals(d.get("reason_code")))
                        .findFirst()
                        .orElseThrow();
        var pending =
                tasks
                        .findByApplicationIdAndStateNotOrderByCreatedAtAsc(
                                app,
                                com.chengukargbo.careeros.humanreview.HumanReviewTask.State
                                        .RESOLVED)
                        .stream()
                        .filter(t -> "CAREEROS_JOB_ELIGIBILITY".equals(t.getExternalControlId()))
                        .toList();
        var source =
                tasks.findById(((Number) fact.get("human_review_task_id")).longValue())
                        .filter(t -> app.equals(t.getApplicationId()))
                        .orElse(null);
        if (source == null) {
            if (!pending.isEmpty()) {
                source = pending.getFirst();
            } else if (value.blocked()) {
                source =
                        tasks.saveAndFlush(
                                new com.chengukargbo.careeros.humanreview.HumanReviewTask(
                                        app,
                                        null,
                                        com.chengukargbo.careeros.handoff.HumanActionRequest
                                                .Category.REVIEW_REQUIRED_FIELDS,
                                        value.message(),
                                        "CAREEROS_JOB_ELIGIBILITY",
                                        null));
            } else {
                return value;
            }
        }
        Long assessmentTask = source.getId();
        if (value.blocked()) {
            if ("CAREEROS_JOB_ELIGIBILITY".equals(source.getExternalControlId())) {
                if (source.getState()
                        == com.chengukargbo.careeros.humanreview.HumanReviewTask.State.RESOLVED) {
                    source.queue();
                    tasks.save(source);
                }
            } else if (source.getState()
                            == com.chengukargbo.careeros.humanreview.HumanReviewTask.State.RESOLVED
                    && pending.isEmpty()) {
                tasks.save(
                        new com.chengukargbo.careeros.humanreview.HumanReviewTask(
                                app,
                                null,
                                com.chengukargbo.careeros.handoff.HumanActionRequest.Category
                                        .REVIEW_REQUIRED_FIELDS,
                                value.message(),
                                "CAREEROS_JOB_ELIGIBILITY",
                                null));
            }
        } else {
            pending.forEach(
                    t -> {
                        t.resolve();
                        tasks.save(t);
                    });
        }
        if (!Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "select exists(select 1 from human_intervention_events where human_review_task_id=? and event_type='JOB_ELIGIBILITY_EVALUATED' and safe_metadata_json->>'version'=?)",
                        Boolean.class,
                        assessmentTask,
                        value.version()))) {
            jdbc.update(
                    "insert into human_intervention_events(human_review_task_id,event_type,resulting_intervention_state,reason_code,safe_metadata_json) values(?,'JOB_ELIGIBILITY_EVALUATED',?,?,cast(? as jsonb))",
                    assessmentTask,
                    value.blocked() ? "PENDING_USER" : "COMPLETED",
                    value.blocked() ? "JOB_ELIGIBILITY_CONFLICT" : "JOB_ELIGIBILITY_NO_CONFLICT",
                    json.writeValueAsString(
                            Map.of("version", value.version(), "assessment", value)));
        }
        return value;
    }

    @Transactional
    public Constraint reviewConstraint(Long app) {
        eligibilityCache.remove(app);
        constraint(app, true);
        return evaluate(app);
    }

    public void requireEligible(Long app) {
        if (jdbc != null
                && Boolean.TRUE.equals(
                        jdbc.queryForObject(
                                "select exists(select 1 from application_locks where application_id=? and lock_state='ARCHIVED')",
                                Boolean.class,
                                app))) {
            throw new EligibilityConflict(
                    "This application is archived. Restore it before requesting further processing.");
        }
        var value = constraint(app);
        if (value.blocked() || "REQUIREMENTS_UNAVAILABLE".equals(value.state())) {
            throw new EligibilityConflict(value.message());
        }
    }

    @Transactional
    public Constraint confirmRemoteConstraint(Long app) {
        applications.lockForMaterialSelectionById(app).orElseThrow();
        if (decisions(app).stream()
                .anyMatch(d -> "REMOTE_ONLY_CONFIRMED".equals(d.get("reason_code")))) {
            return constraint(app);
        }
        var task =
                tasks
                        .findByApplicationIdAndStateNotOrderByCreatedAtAsc(
                                app,
                                com.chengukargbo.careeros.humanreview.HumanReviewTask.State
                                        .RESOLVED)
                        .stream()
                        .filter(
                                t ->
                                        com.chengukargbo.careeros.humanreview.HumanReviewService
                                                .COVER_LETTER_WRITING_CONTROL
                                                .equals(t.getExternalControlId()))
                        .findFirst()
                        .orElseGet(
                                () -> {
                                    var record =
                                            new com.chengukargbo.careeros.humanreview
                                                    .HumanReviewTask(
                                                    app,
                                                    null,
                                                    com.chengukargbo.careeros.handoff
                                                            .HumanActionRequest.Category
                                                            .REVIEW_REQUIRED_FIELDS,
                                                    "Review this job’s requirements against your confirmed remote-only constraint.",
                                                    "CAREEROS_JOB_ELIGIBILITY",
                                                    null);
                                    record.resolve();
                                    return tasks.saveAndFlush(record);
                                });
        constraintEvent(task.getId(), "REMOTE_ONLY_CONFIRMED");
        return evaluate(app);
    }

    @Transactional
    public Constraint confirmRemoteForJobSearch(Long sourceApp) {
        applications.lockForMaterialSelectionById(sourceApp).orElseThrow();
        if (jdbc.queryForObject(
                "select exists(select 1 from human_intervention_events where event_type=? and reason_code='REMOTE_ONLY_CONFIRMED' and safe_metadata_json->>'scope'='JOB_SEARCH' and safe_metadata_json->>'constraint'='REMOTE_ONLY')",
                Boolean.class,
                REMOTE_CONSTRAINT)) {
            return evaluate(sourceApp);
        }
        confirmRemoteConstraint(sourceApp);
        var source =
                decisions(sourceApp).stream()
                        .filter(d -> "REMOTE_ONLY_CONFIRMED".equals(d.get("reason_code")))
                        .findFirst()
                        .orElseThrow();
        jdbc.update(
                "insert into human_intervention_events(human_review_task_id,event_type,resulting_intervention_state,reason_code,safe_metadata_json) values(?,'APPLICANT_CONSTRAINT_DECISION','COMPLETED','REMOTE_ONLY_CONFIRMED',cast(? as jsonb))",
                source.get("human_review_task_id"),
                json.writeValueAsString(
                        Map.of(
                                "constraint",
                                "REMOTE_ONLY",
                                "scope",
                                "JOB_SEARCH",
                                "source",
                                "APPLICANT",
                                "basis",
                                "Explicit search-wide remote-work requirement")));
        return evaluate(sourceApp);
    }

    @Transactional
    public Constraint decideConstraint(Long app, String decision) {
        return decideConstraint(app, decision, constraint(app).version());
    }

    @Transactional
    public Constraint decideConstraint(Long app, String decision, String expectedVersion) {
        applications.lockForMaterialSelectionById(app).orElseThrow();
        if (!Set.of("SKIP", "OVERRIDE_THIS_APPLICATION").contains(decision)) {
            throw new com.chengukargbo.careeros.common.exception.BusinessValidationException(
                    "Choose Skip or an explicit exception for this application.");
        }
        if (!constraint(app).blocked()) {
            throw new com.chengukargbo.careeros.common.exception.BusinessValidationException(
                    "No unresolved constraint decision is available for this application.");
        }
        var assessment = constraint(app);
        if (decision.equals("OVERRIDE_THIS_APPLICATION")
                && !Objects.equals(expectedVersion, assessment.version())) {
            throw new EligibilityConflict(
                    "The job requirements changed. Review them before making an exception.");
        }
        Long task =
                tasks
                        .findByApplicationIdAndStateNotOrderByCreatedAtAsc(
                                app,
                                com.chengukargbo.careeros.humanreview.HumanReviewTask.State
                                        .RESOLVED)
                        .stream()
                        .filter(
                                t ->
                                        "CAREEROS_JOB_ELIGIBILITY".equals(t.getExternalControlId())
                                                || com.chengukargbo.careeros.humanreview
                                                        .HumanReviewService
                                                        .COVER_LETTER_WRITING_CONTROL
                                                        .equals(t.getExternalControlId()))
                        .map(com.chengukargbo.careeros.humanreview.HumanReviewTask::getId)
                        .findFirst()
                        .orElseGet(
                                () -> {
                                    evaluate(app);
                                    return tasks
                                            .findByApplicationIdAndStateNotOrderByCreatedAtAsc(
                                                    app,
                                                    com.chengukargbo.careeros.humanreview
                                                            .HumanReviewTask.State.RESOLVED)
                                            .stream()
                                            .filter(
                                                    t ->
                                                            "CAREEROS_JOB_ELIGIBILITY"
                                                                    .equals(
                                                                            t
                                                                                    .getExternalControlId()))
                                            .map(
                                                    com.chengukargbo.careeros.humanreview
                                                                    .HumanReviewTask
                                                            ::getId)
                                            .findFirst()
                                            .orElseThrow();
                                });
        if (decision.equals("SKIP")) {
            locks.archive(
                    app,
                    "Applicant skipped an office-based role because remote work is a hard constraint.");
            tasks.findById(task)
                    .ifPresent(
                            value -> {
                                value.resolve();
                                tasks.save(value);
                            });
        }
        constraintEvent(task, decision);
        if (decision.equals("OVERRIDE_THIS_APPLICATION")) {
            return evaluate(app);
        }
        return constraint(app);
    }

    private void constraintEvent(Long task, String decision) {
        var metadata = new LinkedHashMap<String, Object>();
        metadata.put("constraint", "REMOTE_ONLY");
        metadata.put("scope", "THIS_APPLICATION");
        metadata.put("source", "APPLICANT");
        if ("OVERRIDE_THIS_APPLICATION".equals(decision)) {
            Long app =
                    jdbc.queryForObject(
                            "select application_id from application_human_review_tasks where id=?",
                            Long.class,
                            task);
            var prior =
                    decisions(app).stream()
                            .filter(d -> "REMOTE_ONLY_CONFIRMED".equals(d.get("reason_code")))
                            .findFirst()
                            .orElseThrow();
            metadata.put("jobContextVersion", jobContextVersion(app));
            metadata.put("constraintEventId", prior.get("id").toString());
        }
        jdbc.update(
                "insert into human_intervention_events(human_review_task_id,event_type,resulting_intervention_state,reason_code,safe_metadata_json) values(?,'APPLICANT_CONSTRAINT_DECISION',?,?,cast(? as jsonb))",
                task,
                decision.equals("REMOTE_ONLY_CONFIRMED") ? "PENDING_USER" : "COMPLETED",
                decision,
                json.writeValueAsString(metadata));
    }

    public Authority resolve(String key) {
        if (key == null) {
            return none();
        }
        if (Set.of("city_state", "city_state_abbreviation", "city_state_country").contains(key)) {
            return compositeLocation(key);
        }
        List<Authority> candidates = new ArrayList<>();
        ApplicantProfile p =
                profiles.findByProfileKey(ApplicantProfile.PRIMARY_PROFILE_KEY).orElse(null);
        if (p != null && p.isVerified()) {
            String value = profileValue(p, key);
            if (value != null) {
                candidates.add(
                        new Authority(
                                key.equals("full_name")
                                        ? Source.DERIVED_VERIFIED_VALUE
                                        : Source.VERIFIED_APPLICANT_PROFILE,
                                true,
                                bounded(value)));
            }
        }
        answers.findAll().stream()
                .filter(a -> a.canonicalKey().equals(key) && a.effectiveReusable())
                .map(
                        a ->
                                new Authority(
                                        Source.APPROVED_ANSWER,
                                        true,
                                        bounded(
                                                display(
                                                        a.resolvedTextValue(),
                                                        a.resolvedBooleanValue(),
                                                        a.resolvedNumberValue(),
                                                        a.resolvedCurrency()))))
                .filter(a -> a.safeValue() != null)
                .forEach(candidates::add);
        if (candidates.stream().map(a -> comparable(key, a.safeValue())).distinct().count() > 1) {
            return new Authority(Source.CONFLICTING_VERIFIED_VALUES, false, null);
        }
        var chosen = candidates.stream().findFirst().orElseGet(this::none);
        if (key.equals("full_name") && chosen.source() == Source.DERIVED_VERIFIED_VALUE) {
            var first = resolve("first_name");
            var last = resolve("last_name");
            if (!first.available() || !last.available()) {
                return first.source() == Source.CONFLICTING_VERIFIED_VALUES
                                || last.source() == Source.CONFLICTING_VERIFIED_VALUES
                        ? new Authority(Source.CONFLICTING_VERIFIED_VALUES, false, null)
                        : none();
            }
            return new Authority(
                    chosen.source(),
                    true,
                    chosen.safeValue(),
                    List.of(
                            new FactComponent(
                                    "first_name",
                                    first.safeValue(),
                                    first.source().name(),
                                    profileVersion()),
                            new FactComponent(
                                    "last_name",
                                    last.safeValue(),
                                    last.source().name(),
                                    profileVersion())));
        }
        return chosen;
    }

    /** Conditional answers require full question equivalence, not just a reusable key. */
    private java.time.Clock decisionClock = java.time.Clock.systemUTC();

    @org.springframework.beans.factory.annotation.Autowired
    void decisionClock(java.time.Clock clock) {
        decisionClock = clock;
    }

    public Authority ageAnswer(String wording, java.time.LocalDate date) {
        var parsed = ApplicantFactSemanticResolver.ageThreshold(wording);
        if (parsed.isEmpty()) {
            return none();
        }
        var profile = profiles.findByProfileKey(ApplicantProfile.PRIMARY_PROFILE_KEY).orElse(null);
        if (profile == null
                || !profile.isVerified()
                || profile.getLastVerifiedAt() == null
                || profile.getDateOfBirth() == null
                || profile.getDateOfBirth().isAfter(date)) {
            return none();
        }
        String answer = Boolean.toString(parsed.get().answer(profile.getDateOfBirth(), date));
        boolean conflict =
                answers.findAll().stream()
                        .filter(
                                a ->
                                        a.effectiveReusable()
                                                && a.canonicalKey()
                                                        .equals(parsed.get().canonicalKey()))
                        .anyMatch(
                                a ->
                                        !Objects.equals(
                                                answer,
                                                a.resolvedBooleanValue() == null
                                                        ? Objects.toString(
                                                                        a.resolvedTextValue(), "")
                                                                .toLowerCase(Locale.ROOT)
                                                                .replace("yes", "true")
                                                                .replace("no", "false")
                                                        : a.resolvedBooleanValue().toString()));
        if (conflict) {
            return new Authority(Source.CONFLICTING_VERIFIED_VALUES, false, null);
        }
        return new Authority(
                Source.DERIVED_VERIFIED_VALUE,
                true,
                answer,
                List.of(
                        new FactComponent(
                                parsed.get().canonicalKey(),
                                answer,
                                Source.DERIVED_VERIFIED_VALUE.name(),
                                profileVersion() + ":decision:" + date)));
    }

    public Authority resolve(String key, String questionText) {
        if (key != null && key.startsWith("age_")) {
            return ageAnswer(questionText, java.time.LocalDate.now(decisionClock));
        }
        if (key == null) {
            return none();
        }
        if (key.equals("experience_duration")) {
            return experience(
                    questionText,
                    com.chengukargbo.careeros.questions.QuestionEnums.AnswerType.TEXT);
        }
        var words =
                new HashSet<>(
                        Arrays.asList(
                                ApplicantFactSemanticResolver.normalize(questionText).split(" ")));
        if (Set.of(
                        "consent",
                        "agree",
                        "agreement",
                        "certify",
                        "certification",
                        "attest",
                        "attestation",
                        "acknowledge",
                        "acknowledgment",
                        "acknowledgement",
                        "declare",
                        "declaration")
                .stream()
                .anyMatch(words::contains)) {
            return none();
        }
        if (UNIVERSAL.contains(key)
                || Set.of("city_state", "city_state_abbreviation", "city_state_country")
                        .contains(key)) {
            return resolve(key);
        }
        var intent =
                new com.chengukargbo.careeros.narratives.ApplicationWritingSemantics
                                .IntentClassifier()
                        .classify(questionText)
                        .intent();
        switch (intent) {
            case EMPLOYER_INTEREST,
                    ROLE_INTEREST,
                    QUALIFICATION,
                    EXPERIENCE_EXAMPLE,
                    TECHNICAL_EXPLANATION,
                    VALUES_ALIGNMENT,
                    CAREER_MOTIVATION,
                    OTHER_NARRATIVE,
                    DEMOGRAPHIC_OR_VOLUNTARY_DISCLOSURE -> {
                return none();
            }
            default -> {
                /* Conditional factual answers still require exact saved wording below. */
            }
        }
        var matching =
                answers.findAll().stream()
                        .filter(a -> key.equals(a.canonicalKey()) && a.effectiveReusable())
                        .filter(
                                a ->
                                        ApplicantFactSemanticResolver.conditionalWording(
                                                        a.representativeQuestion())
                                                .equals(
                                                        ApplicantFactSemanticResolver
                                                                .conditionalWording(questionText)))
                        .map(
                                a ->
                                        display(
                                                a.resolvedTextValue(),
                                                a.resolvedBooleanValue(),
                                                a.resolvedNumberValue(),
                                                a.resolvedCurrency()))
                        .filter(Objects::nonNull)
                        .distinct()
                        .toList();
        return matching.size() > 1
                ? new Authority(Source.CONFLICTING_VERIFIED_VALUES, false, null)
                : matching.size() == 1
                        ? new Authority(Source.APPROVED_ANSWER, true, matching.getFirst())
                        : none();
    }

    /** Only exact, explicitly reusable conditional facts; never prose-derived duration or fresh consent. */
    public Optional<String> conditionalKey(
            String wording, com.chengukargbo.careeros.questions.QuestionEnums.AnswerType type) {
        String normalized = ApplicantFactSemanticResolver.normalize(wording);
        if (normalized.matches(
                ".*(criminal|convict|disability|veteran|gender|ethnic|consent|agree|certify|salary|relocat).*")) {
            return Optional.empty();
        }
        boolean duration =
                normalized.matches(
                        ".*(?:years|months).*(?:experience|worked|working|used|using).*");
        boolean jurisdiction =
                normalized.matches(".*(?:united states|canada|united kingdom|usa|u s|uk).*");
        var keys =
                answers.findAll().stream()
                        .filter(
                                a ->
                                        a.effectiveReusable()
                                                && ApplicantFactSemanticResolver.normalize(
                                                                a.representativeQuestion())
                                                        .equals(normalized))
                        .filter(
                                a ->
                                        a.answerType() != null
                                                && (a.answerType().name().equals(type.name())
                                                        || type
                                                                        == com.chengukargbo.careeros
                                                                                .questions
                                                                                .QuestionEnums
                                                                                .AnswerType.TEXT
                                                                && a.answerType()
                                                                        == com.chengukargbo.careeros
                                                                                .answers.AnswerType
                                                                                .NUMBER))
                        .filter(
                                a ->
                                        duration
                                                        && a.answerType()
                                                                == com.chengukargbo.careeros.answers
                                                                        .AnswerType.NUMBER
                                                        && a.resolvedNumberValue() != null
                                                        && a.resolvedNumberValue().signum() >= 0
                                                        && (type
                                                                        == com.chengukargbo.careeros
                                                                                .questions
                                                                                .QuestionEnums
                                                                                .AnswerType.TEXT
                                                                || type
                                                                        == com.chengukargbo.careeros
                                                                                .questions
                                                                                .QuestionEnums
                                                                                .AnswerType.NUMBER)
                                                || jurisdiction
                                                        && Set.of(
                                                                        "work_authorization",
                                                                        "sponsorship_required")
                                                                .contains(a.canonicalKey())
                                                        && Set.of(
                                                                        com.chengukargbo.careeros
                                                                                .questions
                                                                                .QuestionEnums
                                                                                .AnswerType.BOOLEAN,
                                                                        com.chengukargbo.careeros
                                                                                .questions
                                                                                .QuestionEnums
                                                                                .AnswerType
                                                                                .SINGLE_SELECT,
                                                                        com.chengukargbo.careeros
                                                                                .questions
                                                                                .QuestionEnums
                                                                                .AnswerType.TEXT)
                                                                .contains(type))
                        .map(
                                com.chengukargbo.careeros.answers.dto.ApprovedAnswerResponse
                                        ::canonicalKey)
                        .distinct()
                        .toList();
        return keys.size() == 1 ? Optional.of(keys.getFirst()) : Optional.empty();
    }

    private Authority compositeLocation(String key) {
        var city = resolve("city");
        var state = resolve("state_region");
        var required = new LinkedHashMap<String, Authority>();
        required.put("city", city);
        required.put("state_region", state);
        var country = resolve("country");
        if (key.equals("city_state_country")) {
            required.put("country", country);
        }
        if (required.values().stream()
                .anyMatch(a -> a.source() == Source.CONFLICTING_VERIFIED_VALUES)) {
            return new Authority(Source.CONFLICTING_VERIFIED_VALUES, false, null);
        }
        if (required.values().stream().anyMatch(a -> !a.available())) {
            return none();
        }
        String region = state.safeValue().strip();
        boolean us =
                country.available()
                        && Set.of("united states", "united states of america", "us", "usa")
                                .contains(
                                        ApplicantFactSemanticResolver.normalize(
                                                country.safeValue()));
        if (us) {
            String code =
                    US_REGIONS.entrySet().stream()
                            .filter(
                                    e ->
                                            e.getKey().equalsIgnoreCase(state.safeValue().strip())
                                                    || e.getValue()
                                                            .equalsIgnoreCase(
                                                                    state.safeValue().strip()))
                            .map(Map.Entry::getKey)
                            .findFirst()
                            .orElse(null);
            if (code == null && key.equals("city_state_abbreviation")) {
                return none();
            }
            if (code != null) {
                region = key.equals("city_state_abbreviation") ? code : US_REGIONS.get(code);
                required.put("country", country);
            }
        } else if (key.equals("city_state_abbreviation")) {
            return none();
        }
        String value =
                city.safeValue().strip()
                        + ", "
                        + region
                        + (key.equals("city_state_country")
                                ? ", " + country.safeValue().strip()
                                : "");
        var components =
                required.entrySet().stream()
                        .map(
                                e ->
                                        new FactComponent(
                                                e.getKey(),
                                                e.getValue().safeValue(),
                                                e.getValue().source().name(),
                                                profileVersion()))
                        .toList();
        return new Authority(Source.DERIVED_VERIFIED_VALUE, true, value, components);
    }

    // Deterministic jurisdiction-bound formatting, never a source of applicant residence.
    private static final Map<String, String> US_REGIONS = usRegions();

    private static Map<String, String> usRegions() {
        var out = new LinkedHashMap<String, String>();
        for (String row :
                ("AL:Alabama|AK:Alaska|AZ:Arizona|AR:Arkansas|CA:California|CO:Colorado|CT:Connecticut|DE:Delaware|DC:District of Columbia|FL:Florida|GA:Georgia|HI:Hawaii|ID:Idaho|IL:Illinois|IN:Indiana|IA:Iowa|KS:Kansas|KY:Kentucky|LA:Louisiana|ME:Maine|MD:Maryland|MA:Massachusetts|MI:Michigan|MN:Minnesota|MS:Mississippi|MO:Missouri|MT:Montana|NE:Nebraska|NV:Nevada|NH:New Hampshire|NJ:New Jersey|NM:New Mexico|NY:New York|NC:North Carolina|ND:North Dakota|OH:Ohio|OK:Oklahoma|OR:Oregon|PA:Pennsylvania|RI:Rhode Island|SC:South Carolina|SD:South Dakota|TN:Tennessee|TX:Texas|UT:Utah|VT:Vermont|VA:Virginia|WA:Washington|WV:West Virginia|WI:Wisconsin|WY:Wyoming")
                        .split("\\|")) {
            String[] pair = row.split(":", 2);
            out.put(pair[0], pair[1]);
        }
        return Map.copyOf(out);
    }

    private static final Set<String> UNIVERSAL =
            Set.of(
                    "first_name",
                    "last_name",
                    "full_name",
                    "preferred_name",
                    "email",
                    "phone",
                    "city",
                    "state_region",
                    "country",
                    "postal_code",
                    "portfolio_url",
                    "github_url",
                    "linkedin_url");

    public String profileVersion() {
        return profiles.findByProfileKey(ApplicantProfile.PRIMARY_PROFILE_KEY)
                .filter(ApplicantProfile::isVerified)
                .map(p -> p.getId() + ":" + p.getLastVerifiedAt())
                .orElse(null);
    }

    private String comparable(String key, String value) {
        if ("phone".equals(key)) {
            String digits = value.replaceAll("[^0-9]", "");
            return digits.length() == 11 && digits.startsWith("1") ? digits.substring(1) : digits;
        }
        return value.trim().replaceAll("/$", "");
    }

    public Authority applicationApproved(String value) {
        return value == null || value.isBlank()
                ? none()
                : new Authority(Source.APPLICATION_APPROVED_ANSWER, true, value);
    }

    /** Reuse only the same ordinary eligibility fact, retaining every source approval and scope. */
    public Authority savedEligibility(String key, String wording) {
        if (jdbc == null
                || !Set.of("work_authorization", "sponsorship_required")
                        .contains(Objects.toString(key, ""))) {
            return none();
        }
        String scope = eligibilityWording(wording);
        var identity =
                new ApplicantFactSemanticResolver()
                        .resolve(
                                scope,
                                com.chengukargbo.careeros.questions.QuestionEnums.AnswerType
                                        .BOOLEAN);
        if (!Objects.equals(key, identity.canonicalKey()) || identity.requiresHumanConfirmation()) {
            return none();
        }
        var rows =
                jdbc.queryForList(
                        "select id,question_text,approved_answer,observed_fingerprint from application_questions where status='APPROVED' and reviewed_at is not null and observed_active and observed_fingerprint is not null and classification='CONTEXTUAL' and answer_type in ('BOOLEAN','SINGLE_SELECT','TEXT')");
        var components = new ArrayList<FactComponent>();
        var values = new HashSet<String>();
        for (var row : rows) {
            if (!scope.equals(eligibilityWording((String) row.get("question_text")))) {
                continue;
            }
            String raw =
                    Objects.toString(row.get("approved_answer"), "")
                            .strip()
                            .toLowerCase(Locale.ROOT);
            String answer =
                    switch (raw) {
                        case "true", "yes" -> "true";
                        case "false", "no" -> "false";
                        default -> null;
                    };
            if (answer == null) {
                continue;
            }
            values.add(answer);
            components.add(
                    new FactComponent(
                            key,
                            answer,
                            "APPLICATION_APPROVED_ANSWER:" + row.get("id"),
                            Objects.toString(row.get("observed_fingerprint"))));
        }
        if (values.size() > 1) {
            return new Authority(Source.CONFLICTING_VERIFIED_VALUES, false, null, components);
        }
        return values.size() == 1
                ? new Authority(Source.APPROVED_ANSWER, true, values.iterator().next(), components)
                : none();
    }

    private static String eligibilityWording(String text) {
        return ApplicantFactSemanticResolver.conditionalWording(text)
                .replaceFirst(
                        "^will you now or in the future require sponsorship for an employment visa$",
                        "will you now or in the future require visa sponsorship");
    }

    private Authority none() {
        return new Authority(Source.NO_TRUSTED_ANSWER, false, null);
    }

    private String profileValue(ApplicantProfile p, String key) {
        return switch (key) {
            case "full_name" ->
                    ApplicantProfileNameResolver.fullName(p.getFirstName(), p.getLastName());
            case "first_name" -> text(p.getFirstName());
            case "last_name" -> text(p.getLastName());
            case "preferred_name" -> text(p.getPreferredName());
            case "email" -> text(p.getEmail());
            case "phone" -> text(p.getPhone());
            case "city" -> text(p.getCity());
            case "state_region" -> text(p.getStateRegion());
            case "country" -> text(p.getCountry());
            case "postal_code" -> text(p.getPostalCode());
            case "portfolio_url" -> text(p.getPortfolioUrl());
            case "github_url" -> text(p.getGithubUrl());
            case "linkedin_url" -> text(p.getLinkedinUrl());
            case "willing_to_relocate" ->
                    p.getWillingToRelocate() == null
                            ? null
                            : p.getWillingToRelocate() ? "Yes" : "No";
            case "willing_to_travel" ->
                    p.getWillingToTravel() == null ? null : p.getWillingToTravel() ? "Yes" : "No";
            case "salary_expectation" ->
                    p.getMinimumSalary() == null
                            ? null
                            : p.getMinimumSalary().toPlainString()
                                    + (p.getSalaryCurrency() == null
                                            ? ""
                                            : " " + p.getSalaryCurrency());
            default -> null;
        };
    }

    private String text(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private String display(
            String text, Boolean bool, java.math.BigDecimal number, String currency) {
        if (text != null) {
            return text;
        }
        if (bool != null) {
            return bool ? "Yes" : "No";
        }
        return number == null
                ? null
                : number.toPlainString() + (currency == null ? "" : " " + currency);
    }

    private String bounded(String value) {
        return value == null ? null : value.length() <= 10000 ? value : null;
    }
}

@org.springframework.web.bind.annotation.RestController
@org.springframework.web.bind.annotation.RequestMapping(
        "/api/applications/{app}/preparation/constraint")
class PreparationConstraintController {
    private final PreparationAuthorityService authority;

    PreparationConstraintController(PreparationAuthorityService authority) {
        this.authority = authority;
    }

    record Decision(String decision, String expectedVersion) {}

    @org.springframework.web.bind.annotation.GetMapping
    PreparationAuthorityService.Constraint get(
            @org.springframework.web.bind.annotation.PathVariable Long app) {
        return authority.constraint(app);
    }

    @org.springframework.web.bind.annotation.PostMapping("/remote-only/search")
    PreparationAuthorityService.Constraint confirmSearch(
            @org.springframework.web.bind.annotation.PathVariable Long app) {
        return authority.confirmRemoteForJobSearch(app);
    }

    @org.springframework.web.bind.annotation.PostMapping("/review")
    PreparationAuthorityService.Constraint review(
            @org.springframework.web.bind.annotation.PathVariable Long app) {
        return authority.reviewConstraint(app);
    }

    @org.springframework.web.bind.annotation.PostMapping("/remote-only")
    PreparationAuthorityService.Constraint confirm(
            @org.springframework.web.bind.annotation.PathVariable Long app) {
        return authority.confirmRemoteConstraint(app);
    }

    @org.springframework.web.bind.annotation.PostMapping
    PreparationAuthorityService.Constraint decide(
            @org.springframework.web.bind.annotation.PathVariable Long app,
            @org.springframework.web.bind.annotation.RequestBody Decision body) {
        return authority.decideConstraint(app, body.decision(), body.expectedVersion());
    }
}

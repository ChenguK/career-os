package com.chengukargbo.careeros.humanreview;

import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.generation.*;
import com.chengukargbo.careeros.handoff.HumanActionRequest.Category;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@Service
@Transactional
public class QuestionAssistanceService {
    public enum Mode {
        FULL_AI_ASSISTANCE,
        LIMITED_HUMAN_AUTHORSHIP_ASSISTANCE,
        HUMAN_ONLY_NO_AI_ASSISTANCE
    }

    public record Packet(
            Long taskId,
            String employerQuestion,
            Mode mode,
            String employerInstruction,
            String savedAnswer,
            String suggestion,
            List<String> relevantFacts,
            List<String> jobContext,
            List<String> ideaPrompts,
            String disclosureReminder,
            boolean insufficientContext,
            List<String> missingFacts,
            String writingSource,
            Long draftId) {
        public Packet(
                Long id,
                String question,
                Mode mode,
                String instruction,
                String saved,
                String suggestion,
                List<String> facts,
                List<String> job,
                List<String> prompts,
                String disclosure,
                boolean insufficient) {
            this(
                    id,
                    question,
                    mode,
                    instruction,
                    saved,
                    suggestion,
                    facts,
                    job,
                    prompts,
                    disclosure,
                    insufficient,
                    List.of(),
                    "CareerOS deterministic assistance; no prior style sample selected",
                    null);
        }

        public Packet provenance(List<String> missing, String source, Long id) {
            return new Packet(
                    taskId,
                    employerQuestion,
                    mode,
                    employerInstruction,
                    savedAnswer,
                    suggestion,
                    relevantFacts,
                    jobContext,
                    ideaPrompts,
                    disclosureReminder,
                    insufficientContext,
                    missing,
                    source,
                    id);
        }
    }

    private QuestionAssistanceDraftService drafts;
    private com.chengukargbo.careeros.preparation.ApplicantFactResolutionService facts;

    @org.springframework.beans.factory.annotation.Autowired
    void setFacts(com.chengukargbo.careeros.preparation.ApplicantFactResolutionService value) {
        facts = value;
    }

    private com.chengukargbo.careeros.questions.ApplicationQuestionPlanSource savedQuestions;

    @org.springframework.beans.factory.annotation.Autowired
    void setSavedQuestions(
            com.chengukargbo.careeros.questions.ApplicationQuestionPlanSource value) {
        savedQuestions = value;
    }

    private com.chengukargbo.careeros.preparation.PreparationAuthorityService authorities;

    @org.springframework.beans.factory.annotation.Autowired
    void setAuthorities(com.chengukargbo.careeros.preparation.PreparationAuthorityService value) {
        authorities = value;
    }

    @org.springframework.beans.factory.annotation.Autowired
    void setDrafts(QuestionAssistanceDraftService value) {
        drafts = value;
    }

    private final HumanReviewTaskRepository tasks;
    private final ApplicationGenerationContextService contexts;

    public QuestionAssistanceService(
            HumanReviewTaskRepository tasks, ApplicationGenerationContextService contexts) {
        this.tasks = tasks;
        this.contexts = contexts;
    }

    public Packet get(Long applicationId, Long taskId) {
        Packet packet = compute(applicationId, taskId);
        return drafts == null
                        || packet.writingSource() != null
                                && packet.writingSource().startsWith("Canonical applicant-fact")
                ? packet
                : drafts.preserve(applicationId, packet);
    }

    private Packet compute(Long applicationId, Long taskId) {
        var task =
                tasks.findById(taskId)
                        .orElseThrow(
                                () ->
                                        new BusinessValidationException(
                                                "Human review task not found"));
        if (!task.getApplicationId().equals(applicationId)) {
            throw new BusinessValidationException(
                    "Human review task belongs to another application");
        }
        if (task.getCategory() != Category.REVIEW_GENERATED_WRITTEN_RESPONSE) {
            throw new BusinessValidationException(
                    "Question assistance is available only for question review tasks");
        }
        String raw = task.getExplanation(), question = question(raw);
        var current =
                facts == null
                        ? null
                        : facts.currentQuestion(applicationId, task.getExternalControlId())
                                .orElse(null);
        if (current != null) {
            question = current.getQuestionText();
        }
        Mode mode = classify(raw + " " + question);
        String instruction = restriction(raw, mode);
        String disclosure =
                disclosure(raw)
                        ? "The employer asks applicants to disclose AI assistance. If you use this preparation help, review their instruction and decide how you want to address it in your final response."
                        : null;
        if (mode == Mode.HUMAN_ONLY_NO_AI_ASSISTANCE) {
            return new Packet(
                    taskId,
                    question,
                    mode,
                    instruction,
                    null,
                    null,
                    List.of(),
                    List.of(),
                    List.of(),
                    disclosure,
                    false);
        }
        String normalized = normalize(question);
        var mapping =
                new com.chengukargbo.careeros.preparation.ApplicantFactSemanticResolver()
                        .resolve(
                                question,
                                com.chengukargbo.careeros.questions.QuestionEnums.AnswerType.TEXT);
        if (current != null) {
            mapping = facts.identify(current);
        }
        if (mapping.requiresHumanConfirmation()
                && ApplicantEvidenceRetriever.factualOrOpaque(question)) {
            return new Packet(
                            taskId,
                            question,
                            mode,
                            instruction,
                            null,
                            null,
                            List.of(),
                            List.of(),
                            List.of(),
                            disclosure,
                            true)
                    .provenance(
                            List.of(
                                    "The employer question needs a verified label and control description before CareerOS can supply relevant help."),
                            "Canonical applicant-fact identity unavailable; no unrelated résumé evidence",
                            null);
        }
        if (!mapping.requiresHumanConfirmation()) {
            var authority =
                    authorities == null
                            ? null
                            : authorities.resolve(
                                    mapping.canonicalKey(),
                                    current == null ? question : current.getQuestionText());
            String value =
                    authority != null && authority.available() ? authority.safeValue() : null;
            boolean structured =
                    current != null
                            && current.getFieldEvidence() != null
                            && current.getFieldEvidence().requiresStructuredSelection();
            List<String> relevant =
                    value == null
                            ? List.of()
                            : authority.components().isEmpty()
                                    ? List.of(
                                            authority.source()
                                                    + " "
                                                    + mapping.identity()
                                                    + ": "
                                                    + value)
                                    : authority.components().stream()
                                            .map(
                                                    component ->
                                                            component.canonicalKey()
                                                                    + ": "
                                                                    + component.value()
                                                                    + " ("
                                                                    + component.authoritySource()
                                                                    + ")")
                                            .toList();
            String currentWording = question;
            String preserved =
                    savedQuestions == null
                            ? null
                            : savedQuestions.forApplication(applicationId).stream()
                                    .filter(
                                            saved ->
                                                    Objects.equals(
                                                                    saved.externalId(),
                                                                    task.getExternalControlId())
                                                            && Objects.equals(
                                                                    saved.wording(), currentWording)
                                                            && saved.status()
                                                                    == com.chengukargbo.careeros
                                                                            .questions.QuestionEnums
                                                                            .Status.APPROVED
                                                            && (current == null
                                                                    || Objects.equals(
                                                                            saved
                                                                                    .observedFingerprint(),
                                                                            current
                                                                                    .getQuestionFingerprint())))
                                    .map(
                                            com.chengukargbo.careeros.questions
                                                            .ApplicationQuestionPlanSource.Item
                                                    ::approvedAnswer)
                                    .filter(Objects::nonNull)
                                    .findFirst()
                                    .orElse(null);
            return new Packet(
                            taskId,
                            question,
                            mode,
                            instruction,
                            preserved,
                            structured ? null : value,
                            relevant,
                            List.of(),
                            List.of(),
                            disclosure,
                            value == null || structured)
                    .provenance(
                            structured
                                    ? List.of(
                                            "This employer control requires selecting and verifying a location option. Typing your saved location alone is not sufficient.")
                                    : value == null
                                            ? List.of(
                                                    "CareerOS has no unambiguous current verified value for "
                                                            + mapping.identity()
                                                            + "; missing or conflicting authority requires your answer.")
                                            : List.of(),
                            "Canonical applicant-fact authority; no style sample; unsupported experience inference rejected",
                            null);
        }
        if (SourceReferenceService.applicantAvailabilityQuestion(question)) {
            String preserved =
                    savedQuestions == null
                            ? null
                            : savedQuestions.forApplication(applicationId).stream()
                                    .filter(
                                            value ->
                                                    Objects.equals(
                                                            value.externalId(),
                                                            task.getExternalControlId()))
                                    .map(
                                            com.chengukargbo.careeros.questions
                                                            .ApplicationQuestionPlanSource.Item
                                                    ::approvedAnswer)
                                    .filter(Objects::nonNull)
                                    .findFirst()
                                    .orElse(null);
            return new Packet(
                            taskId,
                            question,
                            mode,
                            instruction,
                            preserved,
                            null,
                            List.of(),
                            List.of(),
                            List.of(),
                            disclosure,
                            preserved == null)
                    .provenance(
                            preserved == null
                                    ? List.of(
                                            "Confirm your actual availability. CareerOS cannot infer it from your résumé or the job description.")
                                    : List.of(),
                            "Applicant availability decision; no generated answer",
                            null);
        }
        if (normalized.contains("how many years") || normalized.contains("years of experience")) {
            String preserved =
                    savedQuestions == null
                            ? null
                            : savedQuestions.forApplication(applicationId).stream()
                                    .filter(
                                            value ->
                                                    Objects.equals(
                                                            value.externalId(),
                                                            task.getExternalControlId()))
                                    .map(
                                            com.chengukargbo.careeros.questions
                                                            .ApplicationQuestionPlanSource.Item
                                                    ::approvedAnswer)
                                    .filter(Objects::nonNull)
                                    .findFirst()
                                    .orElse(null);
            return new Packet(
                            taskId,
                            question,
                            mode,
                            instruction,
                            preserved,
                            null,
                            List.of(),
                            List.of(),
                            List.of(),
                            disclosure,
                            true)
                    .provenance(
                            List.of(
                                    "CareerOS has no explicitly verified duration for this skill. Project technology mentions do not establish years of professional experience; please enter the truthful number."),
                            "No generation: unsupported duration inference rejected",
                            null);
        }
        if (contexts.currentJobFingerprint(applicationId) == null) {
            return new Packet(
                            taskId,
                            question,
                            mode,
                            instruction,
                            null,
                            null,
                            List.of(),
                            List.of(),
                            mode == Mode.LIMITED_HUMAN_AUTHORSHIP_ASSISTANCE
                                    ? prompts(question)
                                    : List.of(),
                            disclosure,
                            true)
                    .provenance(
                            List.of(
                                    "The authoritative job description is not yet available. CareerOS cannot ground a job-specific draft without it."),
                            "No generation: authoritative job context missing",
                            null);
        }
        try {
            var c = contexts.build(applicationId, null, question);
            List<String> facts = facts(c, question);
            List<String> job = job(c);
            if (mode == Mode.LIMITED_HUMAN_AUTHORSHIP_ASSISTANCE) {
                return new Packet(
                        taskId,
                        question,
                        mode,
                        instruction,
                        null,
                        null,
                        facts,
                        job,
                        prompts(question),
                        disclosure,
                        facts.isEmpty());
            }
            if (normalized.contains("frontend frameworks")) {
                return frameworks(taskId, question, mode, instruction, disclosure, c, job);
            }
            String saved = savedAnswer(c, task.getExternalControlId());
            String suggestion = saved != null ? saved : suggestion(c, facts, job);
            return new Packet(
                    taskId,
                    question,
                    mode,
                    instruction,
                    saved,
                    suggestion,
                    facts,
                    job,
                    List.of(),
                    disclosure,
                    suggestion == null);
        } catch (RuntimeException unavailable) {
            return new Packet(
                    taskId,
                    question,
                    mode,
                    instruction,
                    null,
                    null,
                    List.of(),
                    List.of(),
                    mode == Mode.LIMITED_HUMAN_AUTHORSHIP_ASSISTANCE
                            ? prompts(question)
                            : List.of(),
                    disclosure,
                    true);
        }
    }

    private Packet frameworks(
            Long id,
            String question,
            Mode mode,
            String instruction,
            String disclosure,
            ApplicationGenerationContext c,
            List<String> job) {
        Set<String> known =
                Set.of(
                        "react", "angular", "vue", "vue.js", "svelte", "next.js", "nuxt", "ember",
                        "jquery");
        LinkedHashSet<String> evidence = new LinkedHashSet<>();
        c.resume().skills().stream()
                .map(com.chengukargbo.careeros.resume.StructuredResume.Skill::name)
                .filter(name -> known.contains(name.toLowerCase(Locale.ROOT)))
                .forEach(evidence::add);
        c.resume().projects().stream()
                .flatMap(project -> project.technologies().stream())
                .filter(name -> known.contains(name.toLowerCase(Locale.ROOT)))
                .forEach(evidence::add);
        String text =
                evidence.isEmpty()
                        ? null
                        : "My verified experience includes " + String.join(", ", evidence) + ".";
        return new Packet(
                        id,
                        question,
                        mode,
                        instruction,
                        null,
                        text,
                        evidence.stream()
                                .map(name -> "Resume explicitly lists frontend framework: " + name)
                                .toList(),
                        job,
                        List.of(),
                        disclosure,
                        text == null)
                .provenance(
                        List.of(
                                evidence.isEmpty()
                                        ? "Your trusted resume does not explicitly identify a frontend framework. Please supply your experience."
                                        : "CareerOS can verify the listed frameworks, but cannot infer which you have the most experience with. Review or replace this factual starting point."),
                        "CareerOS deterministic framework-evidence template; no style sample selected; experience ranking inference rejected",
                        null);
    }

    public static Mode classify(String instruction) {
        String v = normalize(instruction);
        if (v.matches(".*(without|no) ai assistance.*")
                || v.contains("do not use ai")
                || v.contains("don t use ai")
                || v.contains("dont use ai")
                || v.contains("any ai use is prohibited")
                || v.contains("resonate with you most")) {
            return Mode.HUMAN_ONLY_NO_AI_ASSISTANCE;
        }
        if (v.contains("own words")
                || v.contains("human authored")
                || v.contains("ai written")
                || v.contains("ai generated answer")
                || v.contains("ai generated response")) {
            return Mode.LIMITED_HUMAN_AUTHORSHIP_ASSISTANCE;
        }
        return Mode.FULL_AI_ASSISTANCE;
    }

    private static boolean disclosure(String v) {
        String n = normalize(v);
        return n.contains("disclose")
                && (n.contains("ai") || n.contains("artificial intelligence"));
    }

    private static String restriction(String raw, Mode mode) {
        return mode == Mode.FULL_AI_ASSISTANCE
                ? null
                : mode == Mode.LIMITED_HUMAN_AUTHORSHIP_ASSISTANCE
                        ? "The employer asks for a human-authored response."
                        : "The employer has asked you to write this response yourself without AI assistance. CareerOS cannot write, rewrite, or create a personalized outline for this response. Please consult the employer's original instructions and your own source documents, then write your answer yourself.";
    }

    private static String question(String raw) {
        if (raw == null || raw.isBlank()) {
            return "Employer question";
        }
        int marker = raw.indexOf("QUESTION: ");
        String v = marker >= 0 ? raw.substring(marker + 10) : raw;
        int instruction = v.indexOf(" | EMPLOYER_INSTRUCTION:");
        if (instruction >= 0) {
            v = v.substring(0, instruction);
        }
        return v.trim();
    }

    private static List<String> facts(ApplicationGenerationContext c, String question) {
        return new ApplicantEvidenceRetriever()
                .retrieve(question, c.resume()).stream()
                        .map(match -> match.kind() + ": " + match.title())
                        .toList();
    }

    private static List<String> job(ApplicationGenerationContext c) {
        var j = c.jobContext();
        List<String> out = new ArrayList<>();
        if (j.role() != null) {
            out.add("Role: " + j.role());
        }
        if (j.company() != null) {
            out.add("Company: " + j.company());
        }
        j.technologies().stream().limit(3).forEach(t -> out.add("Job technology: " + t));
        j.responsibilities().stream().limit(2).forEach(x -> out.add("Role responsibility: " + x));
        return List.copyOf(out);
    }

    private static List<String> prompts(String q) {
        return List.of(
                "Which verified experience best answers what the employer is asking?",
                "What specific detail would make this response personal to you?",
                "What do you want the employer to remember after reading your response?");
    }

    private static String savedAnswer(ApplicationGenerationContext c, String canonicalKey) {
        if (c.companySpecific() || canonicalKey == null || canonicalKey.isBlank()) {
            return null;
        }
        return c.approvedAnswers().stream()
                .filter(a -> canonicalKey.equalsIgnoreCase(a.canonicalKey()))
                .map(ApplicationGenerationContext.ReusableAnswer::answer)
                .filter(a -> a != null && !a.isBlank())
                .findFirst()
                .orElse(null);
    }

    private static String suggestion(
            ApplicationGenerationContext c, List<String> facts, List<String> job) {
        if (facts.isEmpty()) {
            return null;
        }
        String fact = facts.getFirst().replaceFirst("^[^:]+:\\s*", "");
        String focus =
                job.stream()
                        .filter(
                                x ->
                                        x.startsWith("Job technology:")
                                                || x.startsWith("Role responsibility:"))
                        .findFirst()
                        .map(x -> x.replaceFirst("^[^:]+:\\s*", ""))
                        .orElse(null);
        return "My verified background includes "
                + fact
                + (focus == null
                        ? "."
                        : ". That experience is relevant to the role's focus on " + focus + ".")
                + " I would use that foundation to contribute while learning the team's specific context.";
    }

    private static String normalize(String v) {
        return Objects.toString(v, "")
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", " ")
                .trim();
    }
}

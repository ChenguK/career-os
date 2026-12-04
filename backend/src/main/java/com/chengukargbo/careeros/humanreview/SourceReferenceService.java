package com.chengukargbo.careeros.humanreview;

import com.chengukargbo.careeros.applications.ApplicationRepository;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.generation.ApplicantResumeContextResolver;
import com.chengukargbo.careeros.generation.ApplicationGenerationContextService;
import com.chengukargbo.careeros.generation.CompanySourceReferenceRepository;
import com.chengukargbo.careeros.preparation.LocalPreparationPlanRepository;
import com.chengukargbo.careeros.resume.*;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.ObjectMapper;

import java.util.*;

/** Original source excerpts only: not a writer, recommender or interest classifier. */
@Service
@Transactional(readOnly = true)
public class SourceReferenceService {
    public record Reference(
            String kind,
            String title,
            String text,
            String sourceIdentity,
            Long materialId,
            String digest,
            Long extractionId,
            String schemaVersion,
            Integer startLine,
            Integer endLine) {}

    public record Packet(
            Long applicationId,
            Long taskId,
            String employerInstruction,
            boolean allAiAssistanceProhibited,
            List<Reference> references) {}

    private com.chengukargbo.careeros.preparation.ApplicantFactResolutionService facts;
    private com.chengukargbo.careeros.preparation.PreparationAuthorityService authority;

    @org.springframework.beans.factory.annotation.Autowired
    void factualEvidence(
            com.chengukargbo.careeros.preparation.ApplicantFactResolutionService f,
            com.chengukargbo.careeros.preparation.PreparationAuthorityService a) {
        facts = f;
        authority = a;
    }

    private final HumanReviewTaskRepository tasks;
    private final ApplicationRepository applications;
    private final ApplicantResumeContextResolver resolver;
    private final ResumeExtractionService extractions;
    private final ResumeExtractionRepository repository;
    private final ObjectMapper json;
    private final ApplicationGenerationContextService generationContexts;
    private final CompanySourceReferenceRepository companyReferences;
    private final LocalPreparationPlanRepository localPlans;

    @org.springframework.beans.factory.annotation.Autowired
    public SourceReferenceService(
            HumanReviewTaskRepository tasks,
            ApplicationRepository applications,
            ApplicantResumeContextResolver resolver,
            ResumeExtractionService extractions,
            ResumeExtractionRepository repository,
            ObjectMapper json,
            ApplicationGenerationContextService generationContexts,
            CompanySourceReferenceRepository companyReferences,
            LocalPreparationPlanRepository localPlans) {
        this.tasks = tasks;
        this.applications = applications;
        this.resolver = resolver;
        this.extractions = extractions;
        this.repository = repository;
        this.json = json;
        this.generationContexts = generationContexts;
        this.companyReferences = companyReferences;
        this.localPlans = localPlans;
    }

    public SourceReferenceService(
            HumanReviewTaskRepository tasks,
            ApplicationRepository applications,
            ApplicantResumeContextResolver resolver,
            ResumeExtractionService extractions,
            ResumeExtractionRepository repository,
            ObjectMapper json) {
        this(tasks, applications, resolver, extractions, repository, json, null, null, null);
    }

    public Packet get(Long applicationId, Long taskId) {
        var task =
                tasks.findById(taskId)
                        .filter(t -> Objects.equals(t.getApplicationId(), applicationId))
                        .orElseThrow(
                                () ->
                                        new BusinessValidationException(
                                                "Needs You task does not belong to this application"));
        String instruction = Objects.toString(task.getExplanation(), "");
        boolean allAiAssistanceProhibited = prohibitsAllAssistance(instruction);
        String question =
                instruction.contains("QUESTION: ")
                        ? instruction.substring(instruction.indexOf("QUESTION: ") + 10)
                                .split(" \\| EMPLOYER_INSTRUCTION:", 2)[0]
                        : instruction;
        var observed =
                facts == null
                        ? null
                        : facts.currentQuestion(applicationId, task.getExternalControlId())
                                .orElse(null);
        if (observed != null) {
            question = observed.getQuestionText();
        }
        if (applicantAvailabilityQuestion(question)) {
            return new Packet(
                    applicationId, taskId, question, allAiAssistanceProhibited, List.of());
        }
        var meaning =
                observed == null
                        ? new com.chengukargbo.careeros.preparation.ApplicantFactSemanticResolver()
                                .resolve(
                                        question,
                                        com.chengukargbo.careeros.questions.QuestionEnums.AnswerType
                                                .TEXT)
                        : facts.identify(observed);
        if (!meaning.requiresHumanConfirmation()
                || ApplicantEvidenceRetriever.factualOrOpaque(question)) {
            List<Reference> factual = new ArrayList<>();
            if (!allAiAssistanceProhibited && authority != null && meaning.canonicalKey() != null) {
                var value =
                        authority.resolve(
                                meaning.canonicalKey(),
                                observed == null ? question : observed.getQuestionText());
                if (value.available()) {
                    if (value.components().isEmpty()) {
                        factual.add(
                                new Reference(
                                        "APPLICANT_FACT",
                                        meaning.identity().name(),
                                        value.safeValue(),
                                        value.source() + "; profile " + authority.profileVersion(),
                                        null,
                                        null,
                                        null,
                                        null,
                                        null,
                                        null));
                    } else {
                        for (var component : value.components()) {
                            factual.add(
                                    new Reference(
                                            "APPLICANT_FACT",
                                            component.canonicalKey(),
                                            component.value(),
                                            component.authoritySource()
                                                    + "; profile "
                                                    + component.profileVersion(),
                                            null,
                                            null,
                                            null,
                                            null,
                                            null,
                                            null));
                        }
                    }
                }
            }
            return new Packet(
                    applicationId,
                    taskId,
                    question.matches("(?:name|id):.*")
                            ? "Question text could not be identified."
                            : question,
                    allAiAssistanceProhibited,
                    List.copyOf(factual));
        }
        var app =
                applications
                        .findById(applicationId)
                        .orElseThrow(
                                () -> new BusinessValidationException("Application not found"));
        var material = resolver.resolve(app);
        var extraction = extractions.current(material.getId());
        var stored =
                repository
                        .findById(extraction.id())
                        .orElseThrow(
                                () ->
                                        new BusinessValidationException(
                                                "Reference source is unavailable"));
        StructuredResume structure;
        try {
            structure = json.readValue(extraction.structuredJson(), StructuredResume.class);
        } catch (Exception invalid) {
            throw new BusinessValidationException("Reference provenance is invalid");
        }
        List<Reference> references = new ArrayList<>();
        String normalized = (question + " " + instruction).toLowerCase(Locale.ROOT);
        if (companyReferences != null
                && (normalized.contains("principle")
                        || normalized.contains("value")
                        || normalized.contains("cover letter"))) {
            for (var ref :
                    normalized.contains("cover letter")
                            ? companyReferences.findByApplicationIdOrderByIdAsc(applicationId)
                            : companyReferences.findByApplicationIdAndCategoryOrderByIdAsc(
                                    applicationId, "COMPANY_PRINCIPLE")) {
                references.add(
                        new Reference(
                                ref.getCategory(),
                                ref.getTitle(),
                                ref.getFactualText(),
                                ref.getSourceIdentity(),
                                null,
                                ref.getSourceFingerprint(),
                                null,
                                null,
                                null,
                                null));
            }
        }
        if (generationContexts != null
                && (normalized.contains("essential")
                        || normalized.contains("schedule")
                        || normalized.contains("hours")
                        || normalized.contains("cover letter"))) {
            var context = generationContexts.build(applicationId, null, instruction);
            String source = jobSource(applicationId, app.getJobOpportunity().getApplicationUrl());
            for (String fact : context.jobContext().responsibilities()) {
                references.add(
                        new Reference(
                                "JOB_FUNCTION",
                                "Verified core job function",
                                fact,
                                source,
                                null,
                                context.jobContextFingerprint(),
                                null,
                                null,
                                null,
                                null));
            }
            for (String fact : context.jobContext().qualifications()) {
                references.add(
                        new Reference(
                                "JOB_QUALIFICATION",
                                "Verified job qualification",
                                fact,
                                source,
                                null,
                                context.jobContextFingerprint(),
                                null,
                                null,
                                null,
                                null));
            }
        }
        boolean employerContextQuestion = requiresEmployerContext(question);
        // Fixed source order, no personalized argument selection. Principles may show original
        // applicant evidence separately without asserting a match.
        if (normalized.contains("principle")
                || normalized.contains("value")
                || normalized.contains("cover letter")) {
            for (var role : structure.employment()) {
                add(
                        references,
                        "RESUME_EMPLOYMENT",
                        "Original résumé employment entry",
                        role.provenance(),
                        stored,
                        extraction);
            }
            for (var project : structure.projects()) {
                add(
                        references,
                        "RESUME_PROJECT",
                        "Original résumé project",
                        project.provenance(),
                        stored,
                        extraction);
            }
        } else if (!employerContextQuestion) {
            for (var match : new ApplicantEvidenceRetriever().retrieve(question, structure)) {
                add(
                        references,
                        match.kind(),
                        match.title(),
                        match.provenance(),
                        stored,
                        extraction);
            }
        }
        return new Packet(
                applicationId,
                taskId,
                observed == null ? instruction : question,
                allAiAssistanceProhibited,
                List.copyOf(references));
    }

    private String jobSource(Long applicationId, String fallback) {
        if (localPlans == null) {
            return fallback;
        }
        return localPlans
                .findFirstByApplicationIdOrderByIdDesc(applicationId)
                .map(
                        plan -> {
                            try {
                                String source =
                                        json.readTree(plan.getJson())
                                                .path("jobSourceIdentity")
                                                .asText("");
                                return source.isBlank() ? fallback : source;
                            } catch (Exception ignored) {
                                return fallback;
                            }
                        })
                .orElse(fallback);
    }

    private void add(
            List<Reference> out,
            String kind,
            String title,
            StructuredResume.Provenance provenance,
            ResumeExtraction stored,
            ResumeExtractionService.View view) {
        if (provenance == null) {
            return;
        }
        var lines = stored.getExtractedText().split("\\R", -1);
        int start = provenance.startLine(), end = provenance.endLine();
        if (start < 1 || end < start || end > lines.length) {
            throw new BusinessValidationException("Reference provenance is out of bounds");
        }
        String original = String.join("\n", Arrays.copyOfRange(lines, start - 1, end));
        out.add(
                new Reference(
                        kind,
                        title,
                        original,
                        "Career Material " + view.careerMaterialId(),
                        view.careerMaterialId(),
                        view.materialDigest(),
                        view.id(),
                        view.schemaVersion(),
                        start,
                        end));
    }

    /** Availability is an applicant decision, not a fact inferred from employer or résumé evidence. */
    public static boolean applicantAvailabilityQuestion(String question) {
        String text =
                com.chengukargbo.careeros.preparation.ApplicantFactSemanticResolver.normalize(
                        question);
        Set<String> words = new HashSet<>(Arrays.asList(text.split(" ")));
        if (Set.of("essential", "principle", "principles", "value", "values").stream()
                .anyMatch(words::contains)) {
            return false;
        }
        boolean schedule =
                Set.of(
                                "hours",
                                "schedule",
                                "shift",
                                "shifts",
                                "weekend",
                                "weekends",
                                "weekday",
                                "weekdays",
                                "evening",
                                "evenings",
                                "night",
                                "nights",
                                "days")
                        .stream()
                        .anyMatch(words::contains);
        return schedule
                && (text.matches(
                                "(?:are you|will you be|would you be) (?:available|willing) (?:to work|for) .*")
                        || text.matches("can you work .*"));
    }

    static boolean requiresEmployerContext(String question) {
        if (applicantAvailabilityQuestion(question)) {
            return false;
        }
        String text = Objects.toString(question, "").toLowerCase(Locale.ROOT);
        return text.contains("principle")
                || text.contains("value")
                || text.contains("essential")
                || text.contains("schedule")
                || text.contains("hours");
    }

    static boolean prohibitsAllAssistance(String text) {
        String value =
                Objects.toString(text, "").toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ");
        return value.contains("all ai assistance")
                || value.contains("any ai use is prohibited")
                || value.contains("no ai assistance of any kind")
                || value.contains("without any ai assistance");
    }
}

package com.chengukargbo.careeros.generation;

import com.chengukargbo.careeros.answers.*;
import com.chengukargbo.careeros.applications.*;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.profile.*;
import com.chengukargbo.careeros.resume.*;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.regex.*;

@Service
@Transactional
public class ApplicationGenerationContextService {
    private com.chengukargbo.careeros.preparation.PreparationAuthorityService eligibility;

    @org.springframework.beans.factory.annotation.Autowired
    void eligibility(
            @org.springframework.context.annotation.Lazy
                    com.chengukargbo.careeros.preparation.PreparationAuthorityService value) {
        eligibility = value;
    }

    public JobContextObservation recordOfficial(
            Long applicationId, OfficialJobPostingSource.Posting source) {
        return recordOfficial(applicationId, source, true);
    }

    public JobContextObservation recordOfficial(
            Long applicationId,
            OfficialJobPostingSource.Posting source,
            boolean evaluateEligibility) {
        return recordOfficial(applicationId, source, evaluateEligibility, null);
    }

    public JobContextObservation recordOfficial(
            Long applicationId,
            OfficialJobPostingSource.Posting source,
            boolean evaluateEligibility,
            java.time.OffsetDateTime capturedAt) {
        var app =
                applications
                        .findById(applicationId)
                        .orElseThrow(() -> new ApplicationNotFoundException(applicationId));
        try {
            String fingerprint = hash(source.text());
            var prior = observations.findFirstByApplicationIdOrderByObservedAtDesc(applicationId);
            if (prior.isPresent()
                    && fingerprint.equals(prior.get().getSourceFingerprint())
                    && source.postingUrl().equals(prior.get().getPostingUrl())) {
                return prior.get();
            }
            var value =
                    new JobContextObservation(
                            applicationId,
                            fingerprint,
                            "1.1",
                            json.writeValueAsString(bounded(app, source.text())),
                            capturedAt);
            value.officialSource(source);
            var saved = observations.saveAndFlush(value);
            if (evaluateEligibility && eligibility != null) {
                eligibility.evaluate(applicationId);
            }
            return saved;
        } catch (BusinessValidationException failure) {
            throw failure;
        } catch (Exception failure) {
            throw new IllegalStateException("Official job context could not be persisted", failure);
        }
    }

    private final ApplicationRepository applications;
    private final ApplicantProfileRepository profiles;
    private final ApprovedAnswerRepository answers;
    private final ResumeExtractionService resumes;
    private final GenerationWritingPolicy policy;
    private final JobContextObservationRepository observations;
    private final ObjectMapper json;
    private final ApplicantResumeContextResolver resumeContexts;

    @org.springframework.beans.factory.annotation.Autowired
    public ApplicationGenerationContextService(
            ApplicationRepository a,
            ApplicantProfileRepository p,
            ApprovedAnswerRepository ans,
            ResumeExtractionService r,
            GenerationWritingPolicy w,
            JobContextObservationRepository o,
            ObjectMapper j,
            ApplicantResumeContextResolver rc) {
        applications = a;
        profiles = p;
        answers = ans;
        resumes = r;
        policy = w;
        observations = o;
        json = j;
        resumeContexts = rc;
    }

    ApplicationGenerationContextService(
            ApplicationRepository a,
            ApplicantProfileRepository p,
            ApprovedAnswerRepository ans,
            ResumeExtractionService r,
            GenerationWritingPolicy w,
            JobContextObservationRepository o,
            ObjectMapper j) {
        this(a, p, ans, r, w, o, j, new ApplicantResumeContextResolver(p));
    }

    public ApplicationGenerationContext build(
            Long applicationId, String ephemeralJobDescription, String targetQuestion) {
        Application app =
                applications
                        .findById(applicationId)
                        .orElseThrow(() -> new ApplicationNotFoundException(applicationId));
        ApplicantProfile profile =
                profiles.findByProfileKey(ApplicantProfile.PRIMARY_PROFILE_KEY)
                        .filter(ApplicantProfile::isVerified)
                        .orElseThrow(
                                () ->
                                        new BusinessValidationException(
                                                "A verified Applicant Profile is required"));
        var resumeMaterial = resumeContexts.resolve(app);
        var resume = canonicalContact(resumes.requireStructure(resumeMaterial.getId()));
        String raw = ephemeralJobDescription;
        if (raw == null || raw.isBlank()) {
            raw = app.getJobOpportunity().getJobDescription();
        }
        String fingerprint;
        ApplicationGenerationContext.BoundedJobContext bounded;
        if (raw == null || raw.isBlank()) {
            var saved =
                    observations
                            .findFirstByApplicationIdOrderByObservedAtDesc(applicationId)
                            .orElseThrow(
                                    () ->
                                            new BusinessValidationException(
                                                    "Current job context is required"));
            fingerprint = saved.getSourceFingerprint();
            try {
                bounded =
                        saved.getFullText() != null && !saved.getFullText().isBlank()
                                ? bounded(app, saved.getFullText())
                                : json.readValue(
                                        saved.getBoundedContextJson(),
                                        ApplicationGenerationContext.BoundedJobContext.class);
                if (!validCached(app, saved) || !compatible(app, bounded)) {
                    throw new BusinessValidationException("Stored job context is stale");
                }
            } catch (Exception e) {
                throw new BusinessValidationException("Stored job context is invalid");
            }
        } else {
            fingerprint = hash(raw);
            bounded = bounded(app, raw);
            try {
                String boundedJson = json.writeValueAsString(bounded);
                var last =
                        observations.findFirstByApplicationIdOrderByObservedAtDesc(applicationId);
                if (!org.springframework.transaction.support.TransactionSynchronizationManager
                                .isCurrentTransactionReadOnly()
                        && (last.isEmpty()
                                || !last.get().getSourceFingerprint().equals(fingerprint))) {
                    observations.save(
                            new JobContextObservation(
                                    applicationId, fingerprint, "1.0", boundedJson));
                }
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }
        List<ApplicationGenerationContext.ReusableAnswer> reusable =
                answers.findAllByOrderByCanonicalKeyAsc().stream()
                        .filter(
                                x ->
                                        x.isUserApproved()
                                                && x.isReusable()
                                                && x.getClassification()
                                                        == AnswerClassification.VERIFIED_REUSABLE
                                                && x.getAnswerSource() == AnswerSource.MANUAL)
                        .map(
                                x ->
                                        new ApplicationGenerationContext.ReusableAnswer(
                                                x.getCanonicalKey(),
                                                x.getRepresentativeQuestion(),
                                                value(x)))
                        .toList();
        boolean companySpecific = isCompanySpecific(targetQuestion, bounded.company());
        return new ApplicationGenerationContext(
                applicationId,
                profile.getId(),
                profile.getLastVerifiedAt(),
                resumeMaterial.getId(),
                resumeMaterial.getContentSha256(),
                resume,
                reusable,
                fingerprint,
                bounded,
                profile.getCoverLetterInstructions(),
                policy.instructions(profile.getCoverLetterInstructions()),
                targetQuestion,
                companySpecific,
                companySpecific);
    }

    /** Current verified contact authority takes precedence over older resume contact text in new writing. */
    StructuredResume canonicalContact(StructuredResume resume) {
        if (eligibility == null) {
            return resume;
        }
        java.util.function.Function<String, String> fact =
                key -> {
                    var value = eligibility.resolve(key);
                    if (value.source()
                            == com.chengukargbo.careeros.preparation.PreparationAuthorityService
                                    .Source.CONFLICTING_VERIFIED_VALUES) {
                        throw new BusinessValidationException(
                                "Conflicting verified applicant contact information requires correction");
                    }
                    return value.available() ? value.safeValue() : null;
                };
        var urls =
                java.util.stream.Stream.of("linkedin_url", "github_url", "portfolio_url")
                        .map(fact)
                        .filter(Objects::nonNull)
                        .toList();
        var location =
                java.util.stream.Stream.of("city", "state_region", "country")
                        .map(fact)
                        .filter(Objects::nonNull)
                        .collect(java.util.stream.Collectors.joining(", "));
        return new StructuredResume(
                new StructuredResume.Contact(
                        fact.apply("full_name"),
                        fact.apply("email"),
                        fact.apply("phone"),
                        location,
                        urls,
                        null),
                resume.summary(),
                resume.skills(),
                resume.employment(),
                resume.education(),
                resume.projects(),
                resume.certifications());
    }

    @Transactional(readOnly = true)
    public String currentJobFingerprint(Long applicationId) {
        var app = applications.findById(applicationId).orElse(null);
        if (app == null) {
            return null;
        }
        String raw = app.getJobOpportunity().getJobDescription();
        return raw != null && !raw.isBlank()
                ? hash(raw)
                : observations
                        .findFirstByApplicationIdOrderByObservedAtDesc(applicationId)
                        .filter(o -> validCached(app, o))
                        .map(JobContextObservation::getSourceFingerprint)
                        .orElse(null);
    }

    private boolean compatible(
            Application app, ApplicationGenerationContext.BoundedJobContext context) {
        var job = app.getJobOpportunity();
        return Objects.equals(job.getId(), context.jobId())
                && Objects.equals(job.getPositionTitle(), context.role())
                && Objects.equals(
                        job.getCompany() == null ? null : job.getCompany().getName(),
                        context.company());
    }

    private boolean validCached(Application app, JobContextObservation observation) {
        try {
            return compatible(
                            app,
                            json.readValue(
                                    observation.getBoundedContextJson(),
                                    ApplicationGenerationContext.BoundedJobContext.class))
                    && (observation.getPostingUrl() == null
                            || postingIdentity(observation.getPostingUrl())
                                    .equals(
                                            postingIdentity(
                                                    app.getJobOpportunity().getApplicationUrl())));
        } catch (Exception invalid) {
            return false;
        }
    }

    private String postingIdentity(String url) {
        return Objects.toString(url, "").replaceAll("/(application/?)?$", "");
    }

    @Transactional(readOnly = true)
    public String contextResumeVersion(Long applicationId) {
        return resumeContexts
                .resolve(
                        applications
                                .findById(applicationId)
                                .orElseThrow(() -> new ApplicationNotFoundException(applicationId)))
                .getVersionLabel();
    }

    @Transactional(readOnly = true)
    public Optional<ResumeExtractionService.View> currentExtraction(Long materialId) {
        return resumes.currentIfValid(materialId);
    }

    @Transactional(readOnly = true)
    public ResumeExtractionService.View trustedExtraction(Long materialId) {
        return resumes.current(materialId);
    }

    @Transactional(readOnly = true)
    public boolean trustedResumeAvailable(Long materialId, String digest) {
        return resumes.currentIfValid(materialId)
                .filter(v -> Objects.equals(v.materialDigest(), digest))
                .isPresent();
    }

    private ApplicationGenerationContext.BoundedJobContext bounded(Application app, String raw) {
        List<String> responsibilities = lines(raw, "responsib|what you.ll do|role");
        List<String> qualifications = lines(raw, "qualif|requirements|what you bring");
        Set<String> known =
                new LinkedHashSet<>(
                        List.of(
                                "Java",
                                "Spring",
                                "React",
                                "TypeScript",
                                "JavaScript",
                                "Python",
                                "PostgreSQL",
                                "AWS",
                                "Docker",
                                "Kubernetes",
                                "SQL"));
        List<String> technologies =
                known.stream()
                        .filter(
                                k ->
                                        Pattern.compile(
                                                        "\\b" + Pattern.quote(k) + "\\b",
                                                        Pattern.CASE_INSENSITIVE)
                                                .matcher(raw)
                                                .find())
                        .toList();
        String company =
                app.getJobOpportunity().getCompany() == null
                        ? null
                        : app.getJobOpportunity().getCompany().getName();
        return new ApplicationGenerationContext.BoundedJobContext(
                company,
                app.getJobOpportunity().getPositionTitle(),
                responsibilities,
                qualifications,
                technologies,
                List.of(),
                app.getJobOpportunity().getId());
    }

    private List<String> lines(String raw, String marker) {
        List<String> result = new ArrayList<>();
        boolean selected = false;
        Boolean bulleted = null;
        for (String line : raw.split("\\R")) {
            String v = line.trim().replaceFirst(":$", "");
            if (v.matches(
                    "(?i)^(responsibilities|requirements|qualifications|benefits|overview|wage|why work here|nice to have|what you.ll get|compensation and benefits|quality over quantity|about .+|the traction|how we work|what you.ll do|what you bring)$")) {
                selected = v.matches("(?i).*(" + marker + ").*");
                bulleted = null;
                continue;
            }
            if (selected && !v.isBlank() && v.length() <= 1000) {
                boolean bullet = v.matches("^[•*\\-]\\s+.*");
                if (bulleted == null) {
                    bulleted = bullet;
                }
                if (!bulleted || bullet) {
                    result.add(v.replaceFirst("^[•*\\-]\\s*", ""));
                }
            }
            if (result.size() == 12) {
                break;
            }
        }
        return List.copyOf(result);
    }

    private boolean isCompanySpecific(String q, String company) {
        if (q == null) {
            return false;
        }
        String v = q.toLowerCase(Locale.ROOT);
        return (company != null && v.contains(company.toLowerCase(Locale.ROOT)))
                || v.contains("our company")
                || v.contains("this role")
                || v.contains("our product")
                || v.startsWith("why do you want");
    }

    private String value(ApprovedAnswer a) {
        return a.getTextValue() != null
                ? a.getTextValue()
                : a.getBooleanValue() != null
                        ? String.valueOf(a.getBooleanValue())
                        : String.valueOf(a.getNumberValue());
    }

    private String hash(String v) {
        try {
            return HexFormat.of()
                    .formatHex(
                            MessageDigest.getInstance("SHA-256")
                                    .digest(v.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}

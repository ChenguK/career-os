package com.chengukargbo.careeros.jobs.intake;

import com.chengukargbo.careeros.applications.*;
import com.chengukargbo.careeros.applications.dto.ApplicationRequest;
import com.chengukargbo.careeros.common.url.ApplicationUrlService;
import com.chengukargbo.careeros.companies.*;
import com.chengukargbo.careeros.generation.*;
import com.chengukargbo.careeros.jobs.*;
import com.chengukargbo.careeros.jobs.dto.*;
import com.chengukargbo.careeros.preparation.PreparationAuthorityService;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.net.URI;
import java.time.OffsetDateTime;
import java.util.*;

/** URL intake only: no execution, preparation, material or submission authority dependencies. */
@Service
public class JobUrlIntakeService {
    public record Candidate(JobOpportunityResponse job, Long applicationId, String status) {}

    public record Result(
            String state,
            String message,
            JobOpportunityResponse job,
            Long applicationId,
            String provider,
            String postingUrl,
            String sourceUrl,
            OffsetDateTime observedAt,
            List<String> missing,
            PreparationAuthorityService.Constraint eligibility,
            Map<String, String> preview,
            Map<String, Object> diagnostic,
            List<Candidate> candidates,
            OfficialJobPostingSource.Posting officialPosting) {
        public Result {
            candidates = candidates == null ? List.of() : List.copyOf(candidates);
        }

        public Result(
                String state,
                String message,
                JobOpportunityResponse job,
                Long applicationId,
                String provider,
                String postingUrl,
                String sourceUrl,
                OffsetDateTime observedAt,
                List<String> missing,
                PreparationAuthorityService.Constraint eligibility,
                Map<String, String> preview,
                Map<String, Object> diagnostic,
                List<Candidate> candidates) {
            this(
                    state,
                    message,
                    job,
                    applicationId,
                    provider,
                    postingUrl,
                    sourceUrl,
                    observedAt,
                    missing,
                    eligibility,
                    preview,
                    diagnostic,
                    candidates,
                    null);
        }

        public Result(
                String state,
                String message,
                JobOpportunityResponse job,
                Long applicationId,
                String provider,
                String postingUrl,
                String sourceUrl,
                OffsetDateTime observedAt,
                List<String> missing,
                PreparationAuthorityService.Constraint eligibility,
                Map<String, String> preview,
                Map<String, Object> diagnostic) {
            this(
                    state,
                    message,
                    job,
                    applicationId,
                    provider,
                    postingUrl,
                    sourceUrl,
                    observedAt,
                    missing,
                    eligibility,
                    preview,
                    diagnostic,
                    List.of());
        }

        public Result(
                String state,
                String message,
                JobOpportunityResponse job,
                Long applicationId,
                String provider,
                String postingUrl,
                String sourceUrl,
                OffsetDateTime observedAt,
                List<String> missing,
                PreparationAuthorityService.Constraint eligibility,
                Map<String, String> preview) {
            this(
                    state,
                    message,
                    job,
                    applicationId,
                    provider,
                    postingUrl,
                    sourceUrl,
                    observedAt,
                    missing,
                    eligibility,
                    preview,
                    Map.of());
        }

        public Result(
                String state,
                String message,
                JobOpportunityResponse job,
                Long applicationId,
                String provider,
                String postingUrl,
                String sourceUrl,
                OffsetDateTime observedAt,
                List<String> missing,
                PreparationAuthorityService.Constraint eligibility) {
            this(
                    state,
                    message,
                    job,
                    applicationId,
                    provider,
                    postingUrl,
                    sourceUrl,
                    observedAt,
                    missing,
                    eligibility,
                    Map.of());
        }
    }

    @org.springframework.beans.factory.annotation.Autowired
    @org.springframework.context.annotation.Lazy
    private com.chengukargbo.careeros.humanreview.JobIntakeSessionService intakeSessions;

    public Object collect(String input) {
        URI uri = URI.create(urls.normalize(input));
        if (!"https".equals(uri.getScheme()) || uri.getPort() != -1) {
            return failure("UNSAFE_URL", "Enter a public HTTPS job link.");
        }
        var stable = browserIdentity(uri.toString());
        var matches =
                jobs.findAll().stream()
                        .filter(
                                j -> {
                                    try {
                                        return stable.equals(
                                                browserIdentity(j.getApplicationUrl()));
                                    } catch (RuntimeException invalid) {
                                        return false;
                                    }
                                })
                        .toList();
        if (matches.size() == 1) {
            var app = applications.findByJobOpportunityId(matches.getFirst().getId()).orElse(null);
            if (app != null) {
                return new Result(
                        "EXISTING_JOB_FOUND",
                        "Already in Tracker.",
                        jobService.findById(matches.getFirst().getId()),
                        app.getId(),
                        HostedPostingIdentity.from(uri)
                                .map(HostedPostingIdentity::provider)
                                .orElse("GENERIC_HTML"),
                        matches.getFirst().getApplicationUrl(),
                        uri.toString(),
                        null,
                        List.of(),
                        eligibility.constraint(app.getId()));
            }
        }
        if (matches.size() > 1) {
            return ambiguous(matches);
        }
        var identity = HostedPostingIdentity.from(uri).orElse(null);
        var source = sources.stream().filter(v -> v.supports(uri)).findFirst().orElse(null);
        if (identity == null || source == null) {
            return intakeSessions.start(input, true);
        }
        try {
            var posting = source.discover(uri);
            validate(identity, posting);
            var d = posting.details();
            Map<String, String> preview = new LinkedHashMap<>();
            preview.put("Job title", posting.title());
            preview.put("Description", posting.text());
            preview.put("Application URL", d.applicationUrl());
            if (d.company() != null) {
                preview.put("Employer", d.company());
            }
            if (d.location() != null) {
                preview.put("Location", d.location());
            }
            if (d.arrangement() != null) {
                preview.put("Work arrangement", d.arrangement().name());
            }
            if (d.employmentType() != null) {
                preview.put("Employment type", d.employmentType());
            }
            if (d.salaryMin() != null || d.salaryMax() != null) {
                preview.put(
                        "Salary",
                        Objects.toString(d.currency(), "")
                                + " "
                                + Objects.toString(
                                        d.salaryMin(), Objects.toString(d.salaryMax(), ""))
                                + " – "
                                + Objects.toString(
                                        d.salaryMax(), Objects.toString(d.salaryMin(), ""))
                                + " "
                                + Objects.toString(d.salaryNotes(), ""));
                if (d.salaryMin() != null) {
                    preview.put("Salary min", d.salaryMin().toPlainString());
                }
                if (d.salaryMax() != null) {
                    preview.put("Salary max", d.salaryMax().toPlainString());
                }
                if (d.currency() != null) {
                    preview.put("Currency", d.currency());
                }
                preview.put("Salary notes", Objects.toString(d.salaryNotes(), ""));
            }
            var result =
                    new Result(
                            "REVIEW_REQUIRED",
                            "Application details extracted.",
                            null,
                            null,
                            identity.provider(),
                            posting.postingUrl(),
                            posting.sourceUrl(),
                            OffsetDateTime.now(),
                            List.of(),
                            null,
                            Map.copyOf(preview),
                            Map.of(),
                            List.of(),
                            posting);
            return intakeSessions.collected(uri.toString(), result);
        } catch (PublicPostingHttp.PostingUnavailable absent) {
            return failure("POSTING_UNAVAILABLE", "This posting is no longer publicly available.");
        } catch (RuntimeException unavailable) {
            return failure(
                    "INFORMATION_INCOMPLETE",
                    "We couldn't read this page. You can paste the job description instead. Your original link is saved.");
        }
    }

    public static Result deferred(Result result) {
        Map<String, Object> diagnostic =
                new LinkedHashMap<>(result.diagnostic() == null ? Map.of() : result.diagnostic());
        diagnostic.put("localSaveDeferred", true);
        return new Result(
                result.state(),
                result.message(),
                result.job(),
                result.applicationId(),
                result.provider(),
                result.postingUrl(),
                result.sourceUrl(),
                result.observedAt(),
                result.missing(),
                result.eligibility(),
                result.preview(),
                Map.copyOf(diagnostic),
                result.candidates(),
                result.officialPosting());
    }

    public record DetailsRequest(
            @jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max = 200)
                    String companyName,
            @jakarta.validation.Valid @jakarta.validation.constraints.NotNull
                    JobOpportunityRequest input,
            Boolean distinctOpportunity) {
        public DetailsRequest(String companyName, JobOpportunityRequest input) {
            this(companyName, input, false);
        }
    }

    public Result saveDetails(DetailsRequest request) {
        var v = request.input();
        String url = urls.normalize(v.applicationUrl());
        String id =
                url == null || url.isBlank()
                        ? "text:"
                                + request.companyName().trim().toLowerCase(Locale.ROOT)
                                + ":"
                                + v.positionTitle().trim().toLowerCase(Locale.ROOT)
                        : browserIdentity(url);
        var identity = new HostedPostingIdentity("APPLICANT_REVIEWED", "details", id, url, url);
        var details =
                new OfficialJobPostingSource.Details(
                        request.companyName().trim(),
                        identity.provider(),
                        id,
                        url,
                        v.location(),
                        v.remoteType() == null ? RemoteType.UNKNOWN : v.remoteType(),
                        v.employmentType(),
                        v.salaryMin(),
                        v.salaryMax(),
                        v.salaryCurrency(),
                        v.salaryNotes(),
                        v.datePosted());
        return transaction.execute(
                status ->
                        save(
                                identity,
                                new OfficialJobPostingSource.Posting(
                                        url, url, v.positionTitle(), v.jobDescription(), details),
                                v,
                                Boolean.TRUE.equals(request.distinctOpportunity())));
    }

    public Object start(String input) {
        String normalized;
        try {
            normalized = urls.normalize(input);
            URI uri = URI.create(normalized);
            if (!"https".equals(uri.getScheme()) || uri.getPort() != -1) {
                throw new IllegalArgumentException();
            }
        } catch (RuntimeException invalid) {
            return failure("UNSAFE_URL", "Enter a public HTTPS job link.");
        }
        if (HostedPostingIdentity.from(URI.create(normalized)).isEmpty()) {
            return intakeSessions.start(normalized);
        }
        return add(normalized);
    }

    private final List<OfficialJobPostingSource> sources;
    private final ApplicationUrlService urls;
    private final JobOpportunityRepository jobs;
    private final JobOpportunityService jobService;
    private final CompanyRepository companies;
    private final ApplicationRepository applications;
    private final ApplicationService applicationService;
    private final ApplicationGenerationContextService contexts;
    private final PreparationAuthorityService eligibility;
    private final com.chengukargbo.careeros.automation.ApplicationAutomationService automation;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;

    public JobUrlIntakeService(
            List<OfficialJobPostingSource> sources,
            ApplicationUrlService urls,
            JobOpportunityRepository jobs,
            JobOpportunityService jobService,
            CompanyRepository companies,
            ApplicationRepository applications,
            ApplicationService applicationService,
            ApplicationGenerationContextService contexts,
            PreparationAuthorityService eligibility,
            JdbcTemplate jdbc,
            PlatformTransactionManager manager,
            com.chengukargbo.careeros.automation.ApplicationAutomationService automation) {
        this.automation = automation;
        this.sources = sources;
        this.urls = urls;
        this.jobs = jobs;
        this.jobService = jobService;
        this.companies = companies;
        this.applications = applications;
        this.applicationService = applicationService;
        this.contexts = contexts;
        this.eligibility = eligibility;
        this.jdbc = jdbc;
        transaction = new TransactionTemplate(manager);
    }

    public Result add(String input) {
        Result result;
        try {
            result = addObserved(input);
        } catch (RuntimeException failure) {
            result =
                    failure(
                            "PERSISTENCE_FAILED",
                            "CareerOS could not save this posting. Retry or review its details manually. No application execution was authorized.");
        }
        // Small bounded outcome in the existing backend log; never query tokens, descriptions or
        // applicant facts.
        String destination = "invalid";
        try {
            URI u = URI.create(input);
            destination = u.getHost() + u.getPath();
        } catch (RuntimeException ignored) {
        }
        String observed = "none";
        try {
            URI u = URI.create(result.postingUrl());
            observed = u.getHost() + u.getPath();
        } catch (RuntimeException ignored) {
        }
        org.slf4j.LoggerFactory.getLogger(getClass())
                .info(
                        "JOB_URL_INTAKE destination={} observed={} method={} outcome={} duplicate={} fields={} missing={} diagnostic={}",
                        destination,
                        observed,
                        result.provider() == null
                                ? "BROWSER_OR_NOT_STARTED"
                                : "GENERIC_HTML".equals(result.provider())
                                        ? "BROWSER_VISIBLE"
                                        : "OFFICIAL_SOURCE",
                        result.state(),
                        "EXISTING_JOB_FOUND".equals(result.state()),
                        result.job() == null
                                ? result.preview().keySet()
                                : List.of("title", "employer", "description", "location"),
                        result.missing(),
                        result.diagnostic());
        return result;
    }

    private Result addObserved(String input) {
        URI uri;
        HostedPostingIdentity identity;
        try {
            String normalized = urls.normalize(input);
            if (normalized == null || normalized.length() > 1000) {
                throw new IllegalArgumentException();
            }
            uri = URI.create(normalized);
            if (!"https".equals(uri.getScheme()) || uri.getPort() != -1) {
                throw new IllegalArgumentException();
            }
        } catch (RuntimeException unsafe) {
            return failure(
                    "UNSAFE_URL",
                    "Enter a public HTTPS job link without credentials or a custom port.");
        }
        identity = HostedPostingIdentity.from(uri).orElse(null);
        if (identity == null) {
            return browserDiscovery(uri);
        }
        var source = sources.stream().filter(s -> s.supports(uri)).findFirst().orElse(null);
        if (source == null) {
            return browserDiscovery(uri);
        }
        OfficialJobPostingSource.Posting posting;
        try {
            posting = source.discover(uri);
            validate(identity, posting);
        } catch (PublicPostingHttp.PostingUnavailable absent) {
            return failure(
                    "POSTING_UNAVAILABLE",
                    "This posting is no longer publicly available. No job or application was changed.");
        } catch (RuntimeException failed) {
            return failure(
                    "INFORMATION_INCOMPLETE",
                    "CareerOS could not verify the public job information. Check the link and retry, or add the details manually. Nothing was authorized.");
        }
        // Network acquisition finishes before the short canonical persistence transaction.
        return transaction.execute(status -> save(identity, posting));
    }

    private Result browserDiscovery(URI input) {
        return failure(
                "INFORMATION_INCOMPLETE",
                "Start read-only URL intake to inspect this public posting.");
    }

    public Result completeObservation(String source, BrowserJobReader.Observation o, boolean save) {
        URI input = URI.create(urls.normalize(source));
        if (!save && "DISCOVERED".equals(o.state())) {
            return new Result(
                    "REVIEW_REQUIRED",
                    "Review the captured job details, then approve and save once.",
                    null,
                    null,
                    null,
                    o.postingUrl(),
                    source,
                    OffsetDateTime.now(),
                    o.missing(),
                    null,
                    preview(o),
                    o.diagnostic() == null ? Map.of() : o.diagnostic());
        }
        if (!"DISCOVERED".equals(o.state())) {
            String message =
                    switch (o.state()) {
                        case "VERIFICATION_REQUIRED" ->
                                "This posting needs your verification in the controlled browser. Nothing was authorized.";
                        case "POSSIBLE_VERIFICATION" ->
                                "Check the controlled browser for a possible verification step, then continue with CareerOS. No verification has been assumed.";
                        case "SIGN_IN_REQUIRED" ->
                                "Sign in yourself in the controlled browser so CareerOS can read this posting. Nothing was authorized.";
                        case "POSTING_UNAVAILABLE" ->
                                "This posting is no longer publicly available. Nothing was changed.";
                        case "MISSING_JOB_IDENTITY" ->
                                "CareerOS could not identify one job on this page. Use a direct posting link or add its details manually.";
                        case "BROWSER_UNAVAILABLE" ->
                                "CareerOS could not start its job reader. Retry after the browser service is available, or add details manually.";
                        case "UNSAFE_DESTINATION" ->
                                "This link reached a destination CareerOS cannot safely inspect. Use a public employer posting or add details manually.";
                        case "DNS_FAILURE" ->
                                "The posting address could not be resolved. Check the link or try again later.";
                        case "TLS_FAILURE" ->
                                "CareerOS could not establish a secure connection to this posting. Check the public employer link.";
                        case "CONNECTION_FAILURE" ->
                                "The posting connection failed. Retry later; your entered details are preserved.";
                        case "NAVIGATION_TIMEOUT" ->
                                "The posting did not finish loading in time. Retry or review any captured details.";
                        case "NAVIGATION_FAILED" ->
                                "The public posting did not load. Check the link and retry, or add its details manually.";
                        case "PAGE_INACCESSIBLE" ->
                                "The posting could not be accessed publicly. Check the link or add its details manually.";
                        default ->
                                "Review the captured details below and provide only the missing information. Nothing was authorized.";
                    };
            return new Result(
                    o.state(),
                    message,
                    null,
                    null,
                    null,
                    o.postingUrl(),
                    input.toString(),
                    OffsetDateTime.now(),
                    o.missing() == null ? List.of() : o.missing(),
                    null,
                    preview(o),
                    o.diagnostic() == null ? Map.of() : o.diagnostic());
        }
        try {
            String destination = urls.normalize(o.postingUrl());
            if (destination == null
                    || !destination.startsWith("https:")
                    || o.title() == null
                    || o.title().isBlank()
                    || o.title().length() > 200
                    || o.company() == null
                    || o.company().isBlank()
                    || o.company().length() > 200
                    || o.text() == null
                    || o.text().length() < 100
                    || o.text().length() > 200000
                    || o.location() != null && o.location().length() > 200) {
                throw new IllegalArgumentException();
            }
            // Reuse canonical save, preserving all existing corrections. Browser observation is
            // never official provider authority.
            String stable = browserIdentity(destination);
            var identity =
                    new HostedPostingIdentity(
                            "GENERIC_HTML", "browser", stable, destination, destination);
            var details =
                    new OfficialJobPostingSource.Details(
                            o.company(),
                            "GENERIC_HTML",
                            stable,
                            destination,
                            o.location(),
                            RemoteType.UNKNOWN,
                            null,
                            null,
                            null,
                            null,
                            null,
                            null);
            var posting =
                    new OfficialJobPostingSource.Posting(
                            input.toString(), destination, o.title(), o.text(), details);
            var saved = transaction.execute(status -> save(identity, posting));
            return new Result(
                    saved.state(),
                    saved.message(),
                    saved.job(),
                    saved.applicationId(),
                    saved.provider(),
                    saved.postingUrl(),
                    saved.sourceUrl(),
                    saved.observedAt(),
                    saved.missing(),
                    saved.eligibility(),
                    preview(o),
                    o.diagnostic() == null ? Map.of() : o.diagnostic(),
                    saved.candidates());
        } catch (RuntimeException invalid) {
            return failure(
                    "INFORMATION_INCOMPLETE",
                    "The observed job details could not be saved safely. Review the link and add its details manually.");
        }
    }

    public record Approval(
            @jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max = 200)
                    String companyName,
            @jakarta.validation.constraints.NotNull @jakarta.validation.Valid
                    com.chengukargbo.careeros.jobs.dto.JobOpportunityRequest input,
            @jakarta.validation.constraints.AssertTrue boolean approved) {}

    public Result approve(String source, Approval approval) {
        var v = approval.input();
        if (!approval.approved()
                || v == null
                || approval.companyName() == null
                || approval.companyName().isBlank()) {
            throw new IllegalArgumentException("Review the employer and job details before saving");
        }
        String url = urls.normalize(v.applicationUrl());
        if (url == null || !url.startsWith("https:")) {
            throw new IllegalArgumentException("A public HTTPS posting link is required");
        }
        var identity =
                new HostedPostingIdentity(
                        "APPLICANT_REVIEWED", "browser", browserIdentity(url), url, url);
        var d =
                new OfficialJobPostingSource.Details(
                        approval.companyName(),
                        "APPLICANT_REVIEWED",
                        identity.id(),
                        url,
                        v.location(),
                        v.remoteType() == null ? RemoteType.UNKNOWN : v.remoteType(),
                        v.employmentType(),
                        v.salaryMin(),
                        v.salaryMax(),
                        v.salaryCurrency(),
                        v.salaryNotes(),
                        v.datePosted());
        return transaction.execute(
                status ->
                        save(
                                identity,
                                new OfficialJobPostingSource.Posting(
                                        source, url, v.positionTitle(), v.jobDescription(), d),
                                v));
    }

    public Result approveCaptured(String source, Approval approval, Result captured) {
        var p = captured.officialPosting();
        var v = approval.input();
        if (p != null
                && approval.approved()
                && Objects.equals(approval.companyName(), p.details().company())
                && Objects.equals(v.positionTitle(), p.title())
                && Objects.equals(v.jobDescription(), p.text())
                && Objects.equals(
                        urls.normalize(v.applicationUrl()),
                        urls.normalize(p.details().applicationUrl()))
                && Objects.equals(blank(v.location()), blank(p.details().location()))
                && v.remoteType() == p.details().arrangement()
                && Objects.equals(blank(v.employmentType()), blank(p.details().employmentType()))
                && Objects.equals(blank(v.salaryNotes()), blank(p.details().salaryNotes()))
                && amountEqual(v.salaryMin(), p.details().salaryMin())
                && amountEqual(v.salaryMax(), p.details().salaryMax())
                && (v.salaryMin() == null && v.salaryMax() == null
                        || Objects.equals(v.salaryCurrency(), p.details().currency()))) {
            var identity = HostedPostingIdentity.from(URI.create(p.postingUrl())).orElseThrow();
            validate(identity, p);
            return transaction.execute(
                    status -> save(identity, p, v, false, captured.observedAt()));
        }
        return approve(source, approval);
    }

    private boolean amountEqual(java.math.BigDecimal a, java.math.BigDecimal b) {
        return a == null ? b == null : b != null && a.compareTo(b) == 0;
    }

    private String blank(String value) {
        return value == null ? "" : value.trim();
    }

    private Map<String, String> preview(BrowserJobReader.Observation o) {
        Map<String, String> fields = new LinkedHashMap<>();
        if (o.title() != null) {
            fields.put("Job title", o.title());
        }
        if (o.company() != null) {
            fields.put("Employer", o.company());
        }
        if (o.location() != null) {
            fields.put("Location", o.location());
        }
        if (o.text() != null) {
            fields.put("Description", o.text());
        }
        return Map.copyOf(fields);
    }

    private String browserIdentity(String value) {
        URI uri = URI.create(urls.normalize(value));
        var official = HostedPostingIdentity.from(uri);
        if (official.isPresent()) {
            return official.get().key();
        }
        String query = uri.getRawQuery();
        if (query != null) {
            query =
                    Arrays.stream(query.split("&"))
                            .filter(p -> !p.matches("(?i)(utm_[^=]*|gclid|fbclid)=.*"))
                            .sorted()
                            .collect(java.util.stream.Collectors.joining("&"));
        }
        return uri.getScheme()
                + "://"
                + uri.getHost()
                + uri.getRawPath()
                + (query == null || query.isEmpty() ? "" : "?" + query);
    }

    private void validate(HostedPostingIdentity i, OfficialJobPostingSource.Posting p) {
        if (p == null
                || p.details() == null
                || !i.provider().equals(p.details().provider())
                || !i.id().equals(p.details().postingId())
                || !HostedPostingIdentity.from(URI.create(p.postingUrl()))
                        .map(v -> v.key().equals(i.key()))
                        .orElse(false)
                || !HostedPostingIdentity.from(URI.create(p.details().applicationUrl()))
                        .map(v -> v.key().equals(i.key()))
                        .orElse(false)
                || p.title() == null
                || p.title().isBlank()
                || p.title().length() > 200
                || p.text() == null
                || p.text().length() < 100
                || p.text().length() > 200000) {
            throw new IllegalArgumentException("Posting identity or content not verified");
        }
        if (p.details().company() != null && p.details().company().length() > 200
                || p.details().location() != null && p.details().location().length() > 200
                || p.details().employmentType() != null
                        && p.details().employmentType().length() > 50) {
            throw new IllegalArgumentException("Posting metadata exceeds supported bounds");
        }
        if (p.details().salaryMin() != null
                && p.details().salaryMax() != null
                && p.details().salaryMin().compareTo(p.details().salaryMax()) > 0) {
            throw new IllegalArgumentException("Invalid salary range");
        }
    }

    private Result ambiguous(List<JobOpportunity> matches) {
        var candidates =
                matches.stream()
                        .map(
                                j -> {
                                    var app =
                                            applications
                                                    .findByJobOpportunityId(j.getId())
                                                    .orElse(null);
                                    return app == null
                                            ? null
                                            : new Candidate(
                                                    jobService.findById(j.getId()),
                                                    app.getId(),
                                                    app.getStatus().name());
                                })
                        .filter(Objects::nonNull)
                        .toList();
        return new Result(
                "AMBIGUOUS_DUPLICATE",
                "Choose the matching saved application, or identify this as a different opportunity.",
                null,
                null,
                null,
                null,
                null,
                null,
                List.of(),
                null,
                Map.of(),
                Map.of(),
                candidates);
    }

    private Result save(HostedPostingIdentity identity, OfficialJobPostingSource.Posting p) {
        return save(identity, p, null);
    }

    private Result save(
            HostedPostingIdentity identity,
            OfficialJobPostingSource.Posting p,
            JobOpportunityRequest approved) {
        return save(identity, p, approved, false);
    }

    private Result save(
            HostedPostingIdentity identity,
            OfficialJobPostingSource.Posting p,
            JobOpportunityRequest approved,
            boolean distinct) {
        return save(identity, p, approved, distinct, null);
    }

    private Result save(
            HostedPostingIdentity identity,
            OfficialJobPostingSource.Posting p,
            JobOpportunityRequest approved,
            boolean distinct,
            OffsetDateTime capturedAt) {
        jdbc.queryForObject(
                "select pg_advisory_xact_lock(hashtextextended(?,0))",
                Object.class,
                p.details().applicationUrl() == null || p.details().applicationUrl().isBlank()
                        ? identity.key()
                        : browserIdentity(p.details().applicationUrl()));
        var existing =
                jobs.findAll().stream()
                        .filter(
                                j -> {
                                    try {
                                        if (identity.id().startsWith("text:")) {
                                            return j.getCompany() != null
                                                    && j.getCompany()
                                                            .getName()
                                                            .equalsIgnoreCase(p.details().company())
                                                    && j.getPositionTitle()
                                                            .equalsIgnoreCase(p.title());
                                        }
                                        return !Set.of("ASHBY", "GREENHOUSE", "LEVER")
                                                        .contains(identity.provider())
                                                ? browserIdentity(j.getApplicationUrl())
                                                        .equals(identity.id())
                                                : HostedPostingIdentity.from(
                                                                URI.create(j.getApplicationUrl()))
                                                        .map(i -> i.key().equals(identity.key()))
                                                        .orElse(false);
                                    } catch (Exception invalid) {
                                        return false;
                                    }
                                })
                        .toList();
        if (identity.id().startsWith("text:") && !existing.isEmpty()) {
            var exact =
                    existing.stream()
                            .filter(
                                    j ->
                                            Objects.equals(
                                                            Objects.toString(
                                                                            j.getJobDescription(),
                                                                            "")
                                                                    .replaceAll("\\s+", " ")
                                                                    .trim(),
                                                            Objects.toString(p.text(), "")
                                                                    .replaceAll("\\s+", " ")
                                                                    .trim())
                                                    && Objects.equals(
                                                            blank(j.getLocation()),
                                                            blank(p.details().location())))
                            .toList();
            if (exact.size() == 1 || distinct) {
                existing = exact;
            } else {
                return ambiguous(existing);
            }
        }
        if (existing.size() > 1) {
            return ambiguous(existing);
        }
        boolean reused = !existing.isEmpty();
        JobOpportunityResponse job;
        var d = p.details();
        if (reused) {
            job = jobService.findById(existing.getFirst().getId());
        } else {
            if (d.company() != null) {
                jdbc.queryForObject(
                        "select pg_advisory_xact_lock(hashtextextended(?,0))",
                        Object.class,
                        "intake-company:" + d.company().toLowerCase(Locale.ROOT));
            }
            Company company =
                    d.company() == null
                            ? null
                            : companies
                                    .findFirstByNameIgnoreCase(d.company())
                                    .orElseGet(
                                            () ->
                                                    companies.saveAndFlush(
                                                            new Company(
                                                                    d.company(),
                                                                    null,
                                                                    null,
                                                                    null,
                                                                    null,
                                                                    null,
                                                                    null,
                                                                    null,
                                                                    null,
                                                                    null,
                                                                    null,
                                                                    false)));
            job =
                    jobService.create(
                            new JobOpportunityRequest(
                                    company == null ? null : company.getId(),
                                    p.title(),
                                    approved == null ? null : approved.department(),
                                    d.location(),
                                    d.arrangement(),
                                    d.employmentType(),
                                    d.currency() == null ? null : d.salaryMin(),
                                    d.currency() == null ? null : d.salaryMax(),
                                    d.currency(),
                                    d.salaryNotes(),
                                    d.applicationUrl(),
                                    !Set.of("ASHBY", "GREENHOUSE", "LEVER")
                                                    .contains(identity.provider())
                                            ? (identity.provider().equals("APPLICANT_REVIEWED")
                                                    ? (approved != null
                                                                    && "Applicant-pasted posting"
                                                                            .equals(
                                                                                    approved
                                                                                            .source())
                                                            ? "Applicant-pasted posting"
                                                            : approved != null
                                                                            && "Applicant-entered details"
                                                                                    .equals(
                                                                                            approved
                                                                                                    .source())
                                                                    ? "Applicant-entered details"
                                                                    : "Applicant-reviewed URL intake")
                                                    : "Browser-observed public posting")
                                            : "Official " + identity.provider() + " posting",
                                    d.datePosted(),
                                    approved == null ? null : approved.closingDate(),
                                    approved == null ? (short) 3 : approved.priority(),
                                    approved == null ? null : approved.matchScore(),
                                    p.text(),
                                    approved == null ? null : approved.notes()));
        }
        final Long jobId = job.id();
        var app = applications.findByJobOpportunityId(jobId).orElse(null);
        if (app == null) {
            var created =
                    applicationService.createFromImport(
                            new ApplicationRequest(
                                    jobId,
                                    ApplicationStatus.SAVED,
                                    null,
                                    null,
                                    false,
                                    null,
                                    null,
                                    null,
                                    null,
                                    null,
                                    null,
                                    null,
                                    null,
                                    null,
                                    null,
                                    null,
                                    null,
                                    null,
                                    null,
                                    null));
            app = applications.findById(created.id()).orElseThrow();
        }
        PreparationAuthorityService.Constraint assessment;
        if (!Set.of("ASHBY", "GREENHOUSE", "LEVER").contains(identity.provider())) {
            assessment = eligibility.constraint(app.getId());
        } else if (!reused) {
            automation.setAts(
                    app.getId(),
                    com.chengukargbo.careeros.automation.AutomationEnums.AtsType.valueOf(
                            identity.provider()));
            contexts.recordOfficial(app.getId(), p, true, capturedAt);
            assessment = eligibility.evaluate(app.getId());
        } else {
            contexts.recordOfficial(app.getId(), p, false, capturedAt);
            assessment = eligibility.constraint(app.getId());
        } // Preserve all application state, corrections and historical evidence on duplicate
        // intake.
        List<String> missing = new ArrayList<>();
        if (d.company() == null) {
            missing.add("Employer name could not be verified");
        }
        if (d.location() == null) {
            missing.add("Location not published");
        }
        if (d.arrangement() == RemoteType.UNKNOWN) {
            missing.add("Work arrangement unspecified");
        }
        if (d.salaryMin() == null && d.salaryMax() == null) {
            missing.add("Compensation not published as a single verified range");
        }
        if (d.currency() == null && (d.salaryMin() != null || d.salaryMax() != null)) {
            missing.add("Compensation currency unspecified");
        }
        String state = reused ? "EXISTING_JOB_FOUND" : "JOB_ADDED";
        return new Result(
                state,
                reused
                        ? "Existing job found. Your saved details and application history were preserved."
                        : "Job added. Review its details or start the application when ready.",
                job,
                app.getId(),
                identity.provider(),
                p.postingUrl(),
                p.sourceUrl(),
                OffsetDateTime.now(),
                List.copyOf(missing),
                assessment);
    }

    private Result failure(String state, String message) {
        return new Result(state, message, null, null, null, null, null, null, List.of(), null);
    }
}

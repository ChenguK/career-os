package com.chengukargbo.careeros.generation;

import com.chengukargbo.careeros.applications.ApplicationRepository;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;

import org.springframework.stereotype.Service;

import java.net.URI;
import java.util.*;

@Service
public class JobContextAcquisitionService {
    public record Result(
            String state,
            String sourceUrl,
            String postingUrl,
            String title,
            String fingerprint,
            String fullText,
            String message) {}

    private final ApplicationRepository applications;
    private final ApplicationGenerationContextService contexts;
    private final JobContextObservationRepository observations;
    private final List<OfficialJobPostingSource> sources;

    public JobContextAcquisitionService(
            ApplicationRepository applications,
            ApplicationGenerationContextService contexts,
            JobContextObservationRepository observations,
            List<OfficialJobPostingSource> sources) {
        this.applications = applications;
        this.contexts = contexts;
        this.observations = observations;
        this.sources = sources;
    }

    private org.springframework.jdbc.core.JdbcTemplate jdbc;

    @org.springframework.beans.factory.annotation.Autowired
    void jdbc(org.springframework.jdbc.core.JdbcTemplate value) {
        jdbc = value;
    }

    public record BrowserContext(
            Long sessionId,
            Long snapshotId,
            String snapshotFingerprint,
            String postingUrl,
            String title,
            String company,
            boolean missing) {}

    /** Reuse the latest persisted observation; context acquisition never grants mutation authority. */
    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public BrowserContext browserContext(Long app) {
        var application =
                applications
                        .findWithJobOpportunityById(app)
                        .orElseThrow(
                                () -> new BusinessValidationException("Application not found"));
        if (jdbc == null) {
            throw new BusinessValidationException("Saved preparation evidence is unavailable");
        }
        var rows =
                jdbc.queryForList(
                        "select p.id,p.checkpoint_snapshot_hash,s.id as snapshot,s.snapshot_fingerprint,t.normalized_form_url from application_preparation_sessions p join form_observation_snapshots s on s.preparation_session_id=p.id join application_form_targets t on t.id=s.form_target_id where p.application_id=? and t.application_id=p.application_id and p.state='WAITING_FOR_USER' and p.id=(select id from application_preparation_sessions where application_id=p.application_id order by created_at desc,id desc limit 1) and s.id=(select id from form_observation_snapshots where form_target_id=t.id order by sequence_number desc limit 1) and p.checkpoint_snapshot_hash=s.snapshot_fingerprint",
                        app);
        var job = application.getJobOpportunity();
        if (rows.size() != 1
                || !Set.of("SAVED", "PREPARING").contains(application.getStatus().name())
                || application.getApplicationDate() != null) {
            throw new BusinessValidationException(
                    "The saved preparation checkpoint is no longer current. Review this application's requirements before continuing.");
        }
        var row = rows.getFirst();
        try {
            if (!URI.create(job.getApplicationUrl())
                    .equals(URI.create(row.get("normalized_form_url").toString()))) {
                throw new BusinessValidationException(
                        "The employer posting changed since the saved form observation");
            }
        } catch (IllegalArgumentException | NullPointerException invalid) {
            throw new BusinessValidationException(
                    "A valid employer application link is required before job details can be read");
        }
        if (Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "select exists(select 1 from application_execution_operations where application_id=?) or exists(select 1 from provider_upload_operations where application_id=?) or exists(select 1 from supervised_browser_sessions where application_id=? and ended_at is null) or exists(select 1 from preparation_execution_authorizations where application_id=?) or exists(select 1 from application_locks where application_id=? and lock_state<>'NOT_SUBMITTED')",
                        Boolean.class,
                        app,
                        app,
                        app,
                        app,
                        app))) {
            throw new BusinessValidationException(
                    "Existing employer work must be checked before local preparation can continue");
        }
        return new BrowserContext(
                ((Number) row.get("id")).longValue(),
                ((Number) row.get("snapshot")).longValue(),
                row.get("snapshot_fingerprint").toString(),
                job.getApplicationUrl(),
                job.getPositionTitle(),
                job.getCompany() == null ? null : job.getCompany().getName(),
                contexts.currentJobFingerprint(app) == null);
    }

    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public boolean recoverable(Long app) {
        try {
            return browserContext(app).missing()
                    || Boolean.TRUE.equals(
                            jdbc.queryForObject(
                                    "select exists(select 1 from application_batch_items where application_id=? and state='FAILED' and safe_reason='Current job context is required' and id=(select max(id) from application_batch_items where application_id=?)) or exists(select 1 from application_human_review_tasks where application_id=? and state<>'RESOLVED' and external_control_id='CAREEROS_JOB_CONTEXT')",
                                    Boolean.class,
                                    app,
                                    app,
                                    app));
        } catch (BusinessValidationException unavailable) {
            return false;
        }
    }

    public record BrowserResult(
            Long sessionId,
            Long snapshotId,
            String snapshotFingerprint,
            OfficialJobPostingSource.Posting posting) {}

    @org.springframework.transaction.annotation.Transactional
    public synchronized Result saveBrowserContext(Long app, BrowserResult result) {
        var expected = browserContext(app);
        if (!Objects.equals(expected.sessionId(), result.sessionId())
                || !Objects.equals(expected.snapshotId(), result.snapshotId())
                || !Objects.equals(expected.snapshotFingerprint(), result.snapshotFingerprint())) {
            throw new BusinessValidationException(
                    "Saved preparation evidence changed during job-details capture");
        }
        if (!expected.missing()) {
            return current(app);
        }
        validateBrowserPosting(expected.postingUrl(), expected.title(), result.posting());
        return result("ACQUIRED", contexts.recordOfficial(app, result.posting()));
    }

    public static void validateBrowserPosting(
            String url, String title, OfficialJobPostingSource.Posting posting) {
        try {
            var expected = URI.create(url);
            var actual = URI.create(posting.postingUrl());
            if (!"https".equals(expected.getScheme())
                    || expected.getHost() == null
                    || expected.getUserInfo() != null
                    || expected.getPort() != -1
                    || !expected.equals(actual)
                    || !url.equals(posting.sourceUrl())
                    || posting.title() == null
                    || !posting.title().strip().equalsIgnoreCase(title.strip())
                    || posting.text() == null
                    || posting.text().length() < 100
                    || posting.text().length() > 200000) {
                throw new IllegalArgumentException();
            }
        } catch (RuntimeException invalid) {
            throw new BusinessValidationException(
                    "CareerOS could not verify the job description against this employer posting");
        }
    }

    public synchronized Result ensure(Long applicationId) {
        var app =
                applications
                        .findWithJobOpportunityById(applicationId)
                        .orElseThrow(
                                () -> new BusinessValidationException("Application not found"));
        if (contexts.currentJobFingerprint(applicationId) != null) {
            var prior =
                    observations
                            .findFirstByApplicationIdOrderByObservedAtDesc(applicationId)
                            .orElse(null);
            return prior == null
                    ? new Result(
                            "AVAILABLE",
                            null,
                            app.getJobOpportunity().getApplicationUrl(),
                            app.getJobOpportunity().getPositionTitle(),
                            contexts.currentJobFingerprint(applicationId),
                            app.getJobOpportunity().getJobDescription(),
                            null)
                    : result("AVAILABLE", prior);
        }
        URI posting;
        try {
            posting = URI.create(app.getJobOpportunity().getApplicationUrl());
        } catch (Exception invalid) {
            return unavailable("A valid official posting URL is missing");
        }
        var source =
                sources.stream().filter(value -> value.supports(posting)).findFirst().orElse(null);
        if (source == null) {
            return unavailable(
                    "This posting provider has no supported authoritative context retrieval adapter");
        }
        // Retrieval has no surrounding transaction: expected network failures cannot poison local
        // answer entry.
        OfficialJobPostingSource.Posting retrieved;
        try {
            retrieved = source.retrieve(posting);
        } catch (PublicPostingHttp.PostingUnavailable absent) {
            return unavailable(
                    "Official posting data is unavailable. CareerOS needs to check the current employer page before continuing.");
        } catch (BusinessValidationException failure) {
            return unavailable(failure.getMessage());
        }
        return result("ACQUIRED", contexts.recordOfficial(applicationId, retrieved));
    }

    /** Snapshot only: periodic controller refresh must never acquire or persist a posting. */
    public Result current(Long applicationId) {
        var app =
                applications
                        .findWithJobOpportunityById(applicationId)
                        .orElseThrow(
                                () -> new BusinessValidationException("Application not found"));
        var fingerprint = contexts.currentJobFingerprint(applicationId);
        if (fingerprint == null) {
            return unavailable("Authoritative job context is not yet available");
        }
        var prior =
                observations
                        .findFirstByApplicationIdOrderByObservedAtDesc(applicationId)
                        .orElse(null);
        return prior == null
                ? new Result(
                        "AVAILABLE",
                        null,
                        app.getJobOpportunity().getApplicationUrl(),
                        app.getJobOpportunity().getPositionTitle(),
                        fingerprint,
                        app.getJobOpportunity().getJobDescription(),
                        null)
                : result("AVAILABLE", prior);
    }

    private Result result(String state, JobContextObservation value) {
        return new Result(
                state,
                value.getSourceUrl(),
                value.getPostingUrl(),
                value.getSourceTitle(),
                value.getSourceFingerprint(),
                value.getFullText(),
                null);
    }

    private Result unavailable(String message) {
        return new Result("UNAVAILABLE", null, null, null, null, null, message);
    }
}

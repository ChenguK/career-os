package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.applications.*;
import com.chengukargbo.careeros.applications.lock.ApplicationLockGuard;
import com.chengukargbo.careeros.automation.ApplicationAutomationService;
import com.chengukargbo.careeros.automation.AutomationEnums.State;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.common.url.ApplicationUrlService;
import com.chengukargbo.careeros.jobs.JobOpportunity;
import com.chengukargbo.careeros.jobs.JobOpportunityRepository;
import com.chengukargbo.careeros.preparation.PreparationDtos.*;
import com.chengukargbo.careeros.preparation.PreparationEnums.*;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@Transactional
public class ApplicationPreparationService {
    private com.chengukargbo.careeros.generation.JobContextAcquisitionService jobContexts;

    @org.springframework.beans.factory.annotation.Autowired
    void setJobContexts(com.chengukargbo.careeros.generation.JobContextAcquisitionService value) {
        jobContexts = value;
    }

    @org.springframework.beans.factory.annotation.Autowired
    private org.springframework.jdbc.core.JdbcTemplate retryEvidence;

    // A failed discovery is retryable only with explicit non-mutation evidence and no execution
    // history.
    public boolean canRetryObservation(Long app) {
        if (retryEvidence == null) {
            return false;
        }
        return Boolean.TRUE.equals(
                retryEvidence.queryForObject(
                        """
            select exists(select 1 from application_preparation_sessions s
              join applications a on a.id=s.application_id
              join application_locks l on l.application_id=a.id
              join application_automation au on au.application_id=a.id
              where s.application_id=? and s.state='FAILED' and a.status in ('SAVED','PREPARING')
              and a.application_date is null and l.lock_state='NOT_SUBMITTED' and au.state not in ('NOT_APPROVED','BLOCKED')
              and not exists(select 1 from tracked_entry_removals r where r.job_opportunity_id=a.job_opportunity_id)
              and s.id=(select id from application_preparation_sessions where application_id=a.id order by created_at desc,id desc limit 1)
              and exists(select 1 from observation_diagnostics d where d.session_id=s.id and d.kind='PRIMARY' and (d.phase='FORM_DISCOVERY' or d.phase='CONTROL_COLLECTION' and d.evidence_json::jsonb->>'category'='CUSTOM_VALIDATION_UNSUPPORTED')
                and d.evidence_json::jsonb @> '{"providerMutated":false,"normalizationBegan":false,"persistenceBegan":false,"persistenceCompleted":false}'::jsonb and (d.phase='CONTROL_COLLECTION' or d.evidence_json::jsonb @> '{"formDiscovered":false,"collectionBegan":false}'::jsonb))
              and not exists(select 1 from form_observation_snapshots x where x.preparation_session_id=s.id)
              and not exists(select 1 from preparation_execution_authorizations x where x.application_id=a.id)
              and not exists(select 1 from application_execution_operations x where x.application_id=a.id)
              and not exists(select 1 from provider_upload_operations x where x.application_id=a.id)
              and not exists(select 1 from material_upload_authorizations x where x.application_id=a.id)
              and not exists(select 1 from submission_authorizations x where x.application_id=a.id)
              and not exists(select 1 from supervised_browser_sessions x where x.application_id=a.id)
              and not exists(select 1 from application_preparation_sessions x where x.application_id=a.id and
                (x.state<>'FAILED' or exists(select 1 from form_observation_snapshots z where z.preparation_session_id=x.id)
                  or not exists(select 1 from observation_diagnostics z where z.session_id=x.id and z.kind='PRIMARY' and (z.phase='FORM_DISCOVERY' or z.phase='CONTROL_COLLECTION' and z.evidence_json::jsonb->>'category'='CUSTOM_VALIDATION_UNSUPPORTED')
                    and z.evidence_json::jsonb @> '{"providerMutated":false,"normalizationBegan":false,"persistenceBegan":false,"persistenceCompleted":false}'::jsonb and (z.phase='CONTROL_COLLECTION' or z.evidence_json::jsonb @> '{"formDiscovered":false,"collectionBegan":false}'::jsonb))))
              and not exists(select 1 from application_batch_items x where x.application_id=a.id and x.state not in ('COMPLETED','SUBMITTED','SKIPPED','BLOCKED','FAILED')))
            """,
                        Boolean.class,
                        app));
    }

    public Response retryObservation(Long app) {
        applications
                .lockForMaterialSelectionById(app)
                .orElseThrow(() -> new ApplicationNotFoundException(app));
        if (!canRetryObservation(app)) {
            throw new BusinessValidationException(
                    "A safe retry is not available. Check the current application outcome before repeating employer actions.");
        }
        return retry(app);
    }

    public static final PreparationCapability CAPABILITY = PreparationCapability.FIELD_PREPARATION;

    private final ApplicationRepository applications;
    private final JobOpportunityRepository jobs;
    private final ApplicationFormTargetRepository targets;
    private final ApplicationPreparationSessionRepository sessions;
    private final PreparationSessionEventRepository events;
    private final ApplicationAutomationService automation;
    private final ApplicationUrlService urls;
    private final FormObservationSnapshotRepository snapshots;
    private final ApplicationLockGuard lockGuard;

    public ApplicationPreparationService(
            ApplicationRepository applications,
            JobOpportunityRepository jobs,
            ApplicationFormTargetRepository targets,
            ApplicationPreparationSessionRepository sessions,
            PreparationSessionEventRepository events,
            ApplicationAutomationService automation,
            ApplicationUrlService urls,
            FormObservationSnapshotRepository snapshots,
            ApplicationLockGuard lockGuard) {
        this.applications = applications;
        this.jobs = jobs;
        this.targets = targets;
        this.sessions = sessions;
        this.events = events;
        this.automation = automation;
        this.urls = urls;
        this.snapshots = snapshots;
        this.lockGuard = lockGuard;
    }

    @org.springframework.beans.factory.annotation.Autowired
    private ApplicationResumeSelectionService resumeSelection;

    public Response initialize(Long applicationId) {
        Application application = application(applicationId);
        lockGuard.requireLiveInteraction(applicationId);
        requirePreparationPermission(applicationId);
        if (jobContexts != null) {
            jobContexts.ensure(applicationId);
        }
        if (active(applicationId) != null) {
            throw new BusinessValidationException("An active preparation session already exists");
        }
        if (resumeSelection != null) {
            resumeSelection.selectAutomatically(applicationId);
        }
        return response(
                create(
                        application,
                        null,
                        EventType.SESSION_INITIALIZED,
                        "Preparation session initialized"));
    }

    public Response cancel(Long applicationId) {
        application(applicationId);
        ApplicationPreparationSession session = active(applicationId);
        if (session == null) {
            throw new BusinessValidationException("No active preparation session exists");
        }
        try {
            session.cancel();
        } catch (IllegalStateException exception) {
            throw new BusinessValidationException(exception.getMessage());
        }
        sessions.saveAndFlush(session);
        events.save(
                new PreparationSessionEvent(
                        session,
                        EventType.SESSION_CANCELLED,
                        true,
                        "Preparation session cancelled",
                        null,
                        null));
        return response(session);
    }

    public Response retry(Long applicationId) {
        return retry(applicationId, false);
    }

    // A local checkpoint copy must not claim the employer identity was observed again.
    Response retrySavedCheckpoint(Long applicationId) {
        return retry(applicationId, true);
    }

    private Response retry(Long applicationId, boolean savedCheckpoint) {
        Application application = application(applicationId);
        lockGuard.requireLiveInteraction(applicationId);
        requirePreparationPermission(applicationId);
        if (active(applicationId) != null) {
            throw new BusinessValidationException(
                    "Cancel the active preparation session before retrying");
        }
        ApplicationPreparationSession previous = latest(applicationId);
        if (previous == null
                || (previous.getState() != SessionState.FAILED
                        && previous.getState() != SessionState.CANCELLED
                        && previous.getState() != SessionState.ABANDONED_UNCERTAIN)) {
            throw new BusinessValidationException(
                    "Only a failed or cancelled preparation session can be retried");
        }
        return response(
                create(
                        application,
                        previous,
                        EventType.SESSION_RETRY_INITIALIZED,
                        "Preparation retry initialized",
                        savedCheckpoint ? previous.getFormTarget() : null));
    }

    public Response resume(Long applicationId) {
        application(applicationId);
        lockGuard.requireLiveInteraction(applicationId);
        requirePreparationPermission(applicationId);
        ApplicationPreparationSession session = active(applicationId);
        if (session == null || session.getState() != SessionState.WAITING_FOR_USER) {
            throw new BusinessValidationException("No paused preparation session exists");
        }
        String checkpointHash = session.getCheckpointSnapshotHash();
        if (checkpointHash != null) {
            String latestHash =
                    snapshots
                            .findFirstByFormTargetApplicationIdOrderBySequenceNumberDesc(
                                    applicationId)
                            .map(FormObservationSnapshot::getSnapshotFingerprint)
                            .orElse(null);
            if (!checkpointHash.equals(latestHash)) {
                throw new BusinessValidationException(
                        "Preparation checkpoint is stale; inspect the form again");
            }
        }
        try {
            session.resume();
        } catch (IllegalStateException exception) {
            throw new BusinessValidationException(exception.getMessage());
        }
        sessions.saveAndFlush(session);
        events.save(
                new PreparationSessionEvent(
                        session,
                        EventType.SESSION_RESUMED,
                        false,
                        "Preparation resumed from the last safe checkpoint",
                        session.getCurrentPage(),
                        session.getCurrentQuestion()));
        return response(session);
    }

    @Transactional(readOnly = true)
    public Response get(Long applicationId) {
        var application = application(applicationId);
        var job = application.getJobOpportunity();
        var context = jobContexts == null ? null : jobContexts.current(applicationId);
        return new Response(
                CAPABILITY,
                session(latest(applicationId)),
                canRetryObservation(applicationId),
                context != null && "UNAVAILABLE".equals(context.state()),
                job.getCompany() == null
                        ? null
                        : new Response.JobIdentity(
                                job.getCompany().getName(),
                                job.getPositionTitle(),
                                job.getApplicationUrl()));
    }

    @Transactional(readOnly = true)
    public List<Event> events(Long applicationId) {
        application(applicationId);
        return events.findBySessionApplicationIdOrderByOccurredAtAscIdAsc(applicationId).stream()
                .map(Event::from)
                .toList();
    }

    private ApplicationPreparationSession create(
            Application application,
            ApplicationPreparationSession previous,
            EventType type,
            String message) {
        return create(application, previous, type, message, null);
    }

    private ApplicationPreparationSession create(
            Application application,
            ApplicationPreparationSession previous,
            EventType type,
            String message,
            ApplicationFormTarget savedTarget) {
        ApplicationFormTarget target = savedTarget == null ? target(application) : savedTarget;
        ApplicationPreparationSession session =
                new ApplicationPreparationSession(application, target, previous);
        try {
            session = sessions.saveAndFlush(session);
        } catch (DataIntegrityViolationException exception) {
            throw new BusinessValidationException("An active preparation session already exists");
        }
        events.save(new PreparationSessionEvent(session, type, false, message, null, null));
        return session;
    }

    private ApplicationFormTarget target(Application application) {
        JobOpportunity job = application.getJobOpportunity();
        String normalized = urls.normalize(job.getApplicationUrl());
        if (normalized == null) {
            throw new BusinessValidationException(
                    "A valid application URL is required to initialize preparation");
        }
        if (!normalized.equals(job.getNormalizedApplicationUrl())) {
            job.setNormalizedApplicationUrl(normalized);
            jobs.save(job);
        }
        return targets.findByApplicationId(application.getId())
                .map(
                        existing -> {
                            existing.confirm(normalized);
                            return targets.save(existing);
                        })
                .orElseGet(() -> targets.save(new ApplicationFormTarget(application, normalized)));
    }

    private void requirePreparationPermission(Long applicationId) {
        State state = automation.get(applicationId).state();
        if (state == State.NOT_APPROVED || state == State.BLOCKED) {
            throw new BusinessValidationException("Application must be approved for preparation");
        }
    }

    private Application application(Long id) {
        return applications.findById(id).orElseThrow(() -> new ApplicationNotFoundException(id));
    }

    private ApplicationPreparationSession active(Long applicationId) {
        return sessions.findByApplicationIdOrderByCreatedAtDescIdDesc(applicationId).stream()
                .filter(session -> session.getState().active())
                .findFirst()
                .orElse(null);
    }

    public void cancelActiveForLock(Long applicationId, String lockState) {
        ApplicationPreparationSession session = active(applicationId);
        if (session == null) {
            return;
        }
        session.cancel();
        sessions.saveAndFlush(session);
        events.save(
                new PreparationSessionEvent(
                        session,
                        EventType.SESSION_CANCELLED,
                        false,
                        "Preparation cancelled because application lock changed to " + lockState,
                        session.getCurrentPage(),
                        session.getCurrentQuestion()));
    }

    private ApplicationPreparationSession latest(Long applicationId) {
        return sessions.findFirstByApplicationIdOrderByCreatedAtDescIdDesc(applicationId)
                .orElse(null);
    }

    private Session session(ApplicationPreparationSession session) {
        return session == null ? null : Session.from(session);
    }

    private Response response(ApplicationPreparationSession session) {
        return new Response(CAPABILITY, Session.from(session));
    }
}

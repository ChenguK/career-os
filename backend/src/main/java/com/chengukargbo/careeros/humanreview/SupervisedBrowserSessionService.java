package com.chengukargbo.careeros.humanreview;

import com.chengukargbo.careeros.applications.ApplicationRepository;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.preparation.RestorationFailureProjectionService;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.ObjectMapper;

import java.time.OffsetDateTime;
import java.util.*;

@Service
@Transactional
public class SupervisedBrowserSessionService {
    public record View(
            String sessionId,
            Long applicationId,
            Long preparationSessionId,
            String state,
            String command,
            long commandVersion,
            boolean active,
            String finalizationState,
            String restorationFailureField,
            String restorationFailureCategory,
            String restorationFailureMessage,
            String reviewBlocker,
            String terminalClassification,
            String terminalMessage,
            OffsetDateTime terminalObservedAt) {}

    public record FinalizationEvidence(
            String provider,
            String providerActionIdentity,
            String classification,
            int controlCount,
            boolean visible,
            boolean enabled,
            Boolean nativeFormValid,
            List<String> invalidRequiredControlIds,
            int blockerCount,
            boolean challengePresent,
            boolean pendingProviderState,
            OffsetDateTime observedAt) {}

    private static final Set<String> FINALIZATION_CLASSES =
            Set.of(
                    "READY",
                    "MISSING",
                    "AMBIGUOUS",
                    "HIDDEN",
                    "DISABLED_PROVIDER_VALIDATION",
                    "CHALLENGE_BLOCKED",
                    "PENDING_PROVIDER_STATE",
                    "DISABLED_NO_BLOCKER",
                    "NOT_INTERACTABLE",
                    "UNSUPPORTED");
    private final SupervisedBrowserSessionRepository sessions;
    private final ApplicationRepository applications;
    private final HumanReviewTaskRepository tasks;
    private final RestorationFailureProjectionService failures;
    private final ProviderFinalizationObservationRepository finalizations;
    private final ObjectMapper json;

    public SupervisedBrowserSessionService(
            SupervisedBrowserSessionRepository sessions,
            ApplicationRepository applications,
            HumanReviewTaskRepository tasks,
            RestorationFailureProjectionService failures,
            ProviderFinalizationObservationRepository finalizations,
            ObjectMapper json) {
        this.sessions = sessions;
        this.applications = applications;
        this.tasks = tasks;
        this.failures = failures;
        this.finalizations = finalizations;
        this.json = json;
    }

    /** Claim current preparation without replacing another active browser owner. */
    public void retireSupersededApplicant(String id) {
        var session = require(id);
        boolean safe =
                Boolean.TRUE.equals(
                        controllerJdbc.queryForObject(
                                "select exists(select 1 from human_intervention_events where supervised_browser_session_id=? and event_type='APPLICANT_LED_ENTRY') and not exists(select 1 from human_intervention_events where supervised_browser_session_id=? and event_type='MANUAL_SUBMISSION_CONSENT') and exists(select 1 from application_preparation_sessions where application_id=? and id>?)",
                                Boolean.class,
                                session.getId(),
                                session.getId(),
                                session.getApplicationId(),
                                session.getPreparationSessionId()));
        if (!safe) {
            throw new BusinessValidationException(
                    "The existing browser needs review before it can be retired.");
        }
        session.terminal(
                SupervisedBrowserSession.State.CANCELLED,
                "SUPERSEDED_PREPARATION",
                "Older applicant-led session retired before fresh answer preparation");
        for (var task :
                tasks.findByApplicationIdAndPreparationSessionIdOrderByIdAsc(
                        session.getApplicationId(), session.getPreparationSessionId())) {
            if (task.getState() != HumanReviewTask.State.RESOLVED
                    && task.getSupervisedBrowserSession() != null
                    && Objects.equals(
                            task.getSupervisedBrowserSession().getId(), session.getId())) {
                var previous = task.getInterventionState();
                task.interventionState(
                        HumanReviewTask.InterventionState.CANCELLED, "SUPERSEDED_PREPARATION");
                task.resolve();
                controllerEvents.saveAndFlush(
                        new HumanInterventionEvent(
                                task.getId(),
                                session.getId(),
                                "SUPERSEDED_PREPARATION",
                                previous,
                                HumanReviewTask.InterventionState.CANCELLED,
                                "SUPERSEDED_PREPARATION",
                                null));
            }
        }
    }

    public View createExclusive(Long app, Long preparation) {
        applications
                .lockForMaterialSelectionById(app)
                .orElseThrow(() -> new BusinessValidationException("Application not found"));
        if (sessions.findFirstByApplicationIdAndEndedAtIsNullOrderByIdDesc(app).isPresent()) {
            throw new BusinessValidationException(
                    "Another browser owns this application. Return to it before continuing.");
        }
        return view(sessions.saveAndFlush(new SupervisedBrowserSession(app, preparation)));
    }

    public View create(Long applicationId, Long preparationSessionId) {
        if (!applications.existsById(applicationId)) {
            throw new BusinessValidationException("Application not found");
        }
        if (preparationSessionId == null) {
            throw new BusinessValidationException("Preparation session identity is required");
        }
        applications
                .lockForMaterialSelectionById(applicationId)
                .orElseThrow(() -> new BusinessValidationException("Application not found"));
        sessions.findFirstByApplicationIdAndEndedAtIsNullOrderByIdDesc(applicationId)
                .ifPresent(
                        s -> {
                            var current = require(s.getOpaqueId());
                            if (!inspectionTasks(current).isEmpty()) {
                                throw new BusinessValidationException(
                                        "A read-only browser already owns this application");
                            }
                            current.state(SupervisedBrowserSession.State.FAILED);
                            sessions.saveAndFlush(current);
                            settleInspectionTasks(current);
                        });
        return view(
                sessions.saveAndFlush(
                        new SupervisedBrowserSession(applicationId, preparationSessionId)));
    }

    public static final String CONTROLLER_READINESS = "CAREEROS_SUPERVISED_READINESS";

    @org.springframework.beans.factory.annotation.Autowired
    private org.springframework.jdbc.core.JdbcTemplate controllerJdbc;

    @org.springframework.beans.factory.annotation.Autowired
    private HumanInterventionEventRepository controllerEvents;

    @org.springframework.beans.factory.annotation.Autowired
    private OwnedSupervisedWorkerRegistry inspectionWorkers;

    @org.springframework.beans.factory.annotation.Autowired
    @org.springframework.context.annotation.Lazy
    private com.chengukargbo.careeros.preparation.ObservationDiagnosticService
            inspectionDiagnostics;

    @org.springframework.beans.factory.annotation.Autowired
    @org.springframework.context.annotation.Lazy
    private HumanReviewService inspectionHumans;

    public record ControllerReadiness(
            Long taskId,
            String sessionId,
            boolean accepted,
            boolean present,
            boolean launchClaimed) {}

    public ControllerReadiness requireController(String id, Long app) {
        var session = ownedControllerSession(id, app);
        var task = controllerTask(session);
        if (task == null) {
            if (session.getState() != SupervisedBrowserSession.State.INITIALIZED) {
                throw new BusinessValidationException(
                        "Controller readiness must precede browser launch");
            }
            task =
                    new HumanReviewTask(
                            app,
                            null,
                            com.chengukargbo.careeros.handoff.HumanActionRequest.Category
                                    .REVIEW_REQUIRED_FIELDS,
                            "Complete the next step in the supervised employer browser. CareerOS will keep this controller available.",
                            CONTROLLER_READINESS,
                            session.getPreparationSessionId());
            task.establishIntervention(session, "SUPERVISED_BROWSER_READINESS");
            task = tasks.saveAndFlush(task);
        }
        return controllerView(session, task);
    }

    public ControllerReadiness controllerPresence(String id, Long app) {
        var session = ownedControllerSession(id, app);
        var task = controllerTask(session);
        if (task == null) {
            return null;
        }
        // This is UI presence only. Never update the session command, command version or worker
        // heartbeat.
        controllerJdbc.update(
                "update application_human_review_tasks set controller_resolvable_at=now() where id=?",
                task.getId());
        controllerJdbc.update(
                "update application_human_review_tasks set state='RESOLVED',resolved_at=coalesce(resolved_at,now()),updated_at=now() where id=? and state<>'RESOLVED' and exists(select 1 from application_human_review_tasks next where next.supervised_browser_session_id=? and next.application_id=? and next.id<>? and next.state<>'RESOLVED' and (next.return_channel_ready_at is not null or exists(select 1 from human_finalization_boundaries f where f.human_review_task_id=next.id and f.state='ACTIVE')))",
                task.getId(),
                session.getId(),
                app,
                task.getId());
        return controllerView(session, task);
    }

    public void controllerAbsent(String id, Long app) {
        var session = ownedControllerSession(id, app);
        var task = controllerTask(session);
        if (task != null) {
            controllerJdbc.update(
                    "update application_human_review_tasks set controller_resolvable_at=null where id=?",
                    task.getId());
        }
    }

    public ControllerReadiness controllerDecision(String id, Long app, boolean accepted) {
        var session = ownedControllerSession(id, app);
        var task = controllerTask(session);
        if (task == null) {
            throw new BusinessValidationException("This readiness decision is no longer available");
        }
        var view = controllerView(session, task);
        if (view.launchClaimed()
                && session.getState() == SupervisedBrowserSession.State.INITIALIZED) {
            throw new BusinessValidationException("The browser launch is already in progress");
        }
        if (session.getState() != SupervisedBrowserSession.State.INITIALIZED
                && !view.launchClaimed()) {
            throw new BusinessValidationException("This readiness decision is no longer available");
        }
        if (accepted && !view.present()) {
            throw new BusinessValidationException(
                    "Open the companion controller before accepting this step");
        }
        if (!view.launchClaimed()) {
            if (accepted) {
                task.start();
            } else {
                task.queue();
            }
        }
        controllerEvent(task, session, accepted ? "SUPERVISED_READY" : "SUPERVISED_DEFERRED");
        return controllerView(session, task);
    }

    @Transactional(readOnly = true)
    public ControllerReadiness controllerStatus(String id, Long app) {
        var session =
                sessions.findByOpaqueId(id)
                        .orElseThrow(
                                () ->
                                        new BusinessValidationException(
                                                "Supervised browser session not found"));
        if ((session.isIntake() || !Objects.equals(session.getApplicationId(), app))
                || session.getEndedAt() != null) {
            throw new BusinessValidationException(
                    "Controller does not own an active browser lifecycle");
        }
        var task = controllerTask(session);
        return task == null ? null : controllerView(session, task);
    }

    public ControllerReadiness claimControllerLaunch(String id, Long app) {
        var session = ownedControllerSession(id, app);
        var task = controllerTask(session);
        if (task == null) {
            throw new BusinessValidationException("Companion controller readiness is required");
        }
        var view = controllerView(session, task);
        if (!view.accepted()
                || !view.present()
                || view.launchClaimed()
                || (session.getState() != SupervisedBrowserSession.State.INITIALIZED
                        && CONTROLLER_READINESS.equals(task.getExternalControlId()))) {
            throw new BusinessValidationException(
                    "A ready, connected companion controller is required before browser launch");
        }
        controllerEvent(task, session, "SUPERVISED_LAUNCH_CLAIMED");
        return controllerView(session, task);
    }

    private SupervisedBrowserSession ownedControllerSession(String id, Long app) {
        var session = require(id);
        if ((session.isIntake() || !Objects.equals(session.getApplicationId(), app))
                || session.getEndedAt() != null) {
            throw new BusinessValidationException(
                    "Controller does not own an active supervised completion lifecycle");
        }
        return session;
    }

    private HumanReviewTask controllerTask(SupervisedBrowserSession session) {
        var owned =
                tasks
                        .findByApplicationIdAndPreparationSessionIdOrderByIdAsc(
                                session.getApplicationId(), session.getPreparationSessionId())
                        .stream()
                        .filter(
                                t ->
                                        t.getSupervisedBrowserSession() != null
                                                && Objects.equals(
                                                        t.getSupervisedBrowserSession().getId(),
                                                        session.getId()))
                        .toList();
        var inspection =
                owned.stream()
                        .filter(
                                t ->
                                        t.getExternalControlId() != null
                                                && t.getExternalControlId()
                                                        .startsWith(
                                                                "CAREEROS_READ_ONLY_INSPECTION:"))
                        .findFirst();
        if (inspection.isPresent()) {
            return inspection.get();
        }
        // Preserve explicit pause/acceptance and its original single launch claim across later
        // tasks.
        var readiness =
                owned.stream()
                        .filter(t -> CONTROLLER_READINESS.equals(t.getExternalControlId()))
                        .findFirst();
        if (readiness.isPresent()) {
            return readiness.get();
        }
        return owned.stream()
                .filter(
                        t ->
                                t.getState() != HumanReviewTask.State.RESOLVED
                                        && java.util.Set.of(
                                                        "COMPLETE_HUMAN_CHALLENGE",
                                                        "HUMAN_PROVIDER_INPUT_REQUIRED",
                                                        "PROVIDER_MANUAL_ACTION")
                                                .contains(t.getCategory().name()))
                .findFirst()
                .orElse(null);
    }

    private ControllerReadiness controllerView(
            SupervisedBrowserSession session, HumanReviewTask task) {
        String last =
                controllerJdbc.query(
                        "select event_type from human_intervention_events where human_review_task_id=? and event_type in ('SUPERVISED_READY','SUPERVISED_DEFERRED') order by id desc limit 1",
                        rs -> rs.next() ? rs.getString(1) : null,
                        task.getId());
        boolean present =
                Boolean.TRUE.equals(
                        controllerJdbc.queryForObject(
                                "select controller_resolvable_at>now()-interval '10 seconds' from application_human_review_tasks where id=?",
                                Boolean.class,
                                task.getId()));
        return new ControllerReadiness(
                task.getId(),
                session.getOpaqueId(),
                !CONTROLLER_READINESS.equals(task.getExternalControlId())
                        || "SUPERVISED_READY".equals(last),
                present,
                controllerEvents.existsByTaskIdAndEventType(
                        task.getId(), "SUPERVISED_LAUNCH_CLAIMED"));
    }

    private void controllerEvent(
            HumanReviewTask task, SupervisedBrowserSession session, String event) {
        controllerEvents.saveAndFlush(
                new HumanInterventionEvent(
                        task.getId(),
                        session.getId(),
                        event,
                        task.getInterventionState(),
                        task.getInterventionState(),
                        null,
                        null));
    }

    public record InspectionReview(String sessionId, Long taskId) {}

    public InspectionReview retainObservation(Long app, Long preparation, String kind) {
        return retainObservation(app, preparation, kind, null);
    }

    public InspectionReview retainObservation(
            Long app, Long preparation, String kind, String interruption) {
        if (interruption != null && !"POPUP_NOT_OBSERVED".equals(interruption)) {
            throw new BusinessValidationException("Unsupported inspection interruption");
        }
        if (!Set.of("SIGN_IN", "VERIFICATION", "POSSIBLE_VERIFICATION", "PAGE", "CONTROL")
                .contains(kind)) {
            throw new BusinessValidationException("Unsupported inspection assistance");
        }
        controllerJdbc.execute("select pg_advisory_xact_lock(202, 1)");
        applications
                .lockForMaterialSelectionById(app)
                .orElseThrow(() -> new BusinessValidationException("Application not found"));
        if (!Boolean.TRUE.equals(
                controllerJdbc.queryForObject(
                        "select exists(select 1 from application_preparation_sessions s join observation_worker_launches w on w.session_id=s.id where s.id=? and s.application_id=? and s.state in ('OPENING','COLLECTING_QUESTIONS') and s.id=(select max(id) from application_preparation_sessions where application_id=s.application_id))",
                        Boolean.class,
                        preparation,
                        app))) {
            throw new BusinessValidationException("An owned active observation is required");
        }
        var existing = sessions.findFirstByApplicationIdAndEndedAtIsNullOrderByIdDesc(app);
        if (existing.isPresent()) {
            var current = existing.get();
            var task =
                    inspectionTasks(current).stream()
                            .filter(
                                    t ->
                                            t.getExternalControlId()
                                                    .startsWith(
                                                            "CAREEROS_READ_ONLY_INSPECTION:INITIAL_OBSERVATION_"))
                            .findFirst();
            if (!Objects.equals(current.getPreparationSessionId(), preparation) || task.isEmpty()) {
                throw new BusinessValidationException("Another browser owns this application");
            }
            if ("CONTROL".equals(kind)) {
                task.get()
                        .reviewInspectionControl(
                                "INITIAL_OBSERVATION_CONTROL_" + preparation,
                                controlInspectionExplanation(preparation));
                tasks.saveAndFlush(task.get());
            }
            current.state(SupervisedBrowserSession.State.WAITING_FOR_HUMAN);
            return new InspectionReview(current.getOpaqueId(), task.get().getId());
        }
        long retained = sessions.countRetainedInspections();
        if (retained >= 3) {
            throw new BusinessValidationException(
                    "Three inspections are already waiting for assistance. Retry this inspection after completing one.");
        }
        var result =
                createInspection(
                        app, preparation, "INITIAL_OBSERVATION_" + kind + "_" + preparation);
        var retainedSession = require(result.sessionId());
        // Remain INITIALIZED until the ready controller has permitted a visible browser launch.
        if (interruption != null) {
            controllerEvent(
                    tasks.findById(result.taskId()).orElseThrow(),
                    retainedSession,
                    "INSPECTION_POPUP_NOT_OBSERVED");
        }
        return result;
    }

    public void failObservationAssistance(
            Long app, Long preparation, String classification, String message) {
        sessions.findFirstByApplicationIdAndEndedAtIsNullOrderByIdDesc(app)
                .filter(session -> session.getPreparationSessionId().equals(preparation))
                .filter(
                        session ->
                                inspectionTasks(session).stream()
                                        .anyMatch(
                                                task ->
                                                        task.getExternalControlId()
                                                                .startsWith(
                                                                        "CAREEROS_READ_ONLY_INSPECTION:INITIAL_OBSERVATION_")))
                .ifPresent(
                        session -> {
                            var current = require(session.getOpaqueId());
                            current.terminal(
                                    SupervisedBrowserSession.State.FAILED, classification, message);
                            settleInspectionTasks(current);
                        });
    }

    @Transactional(readOnly = true)
    public boolean observationAssistanceCompleted(Long app, Long preparation) {
        return Boolean.TRUE.equals(
                controllerJdbc.queryForObject(
                        "select exists(select 1 from supervised_browser_sessions s join application_human_review_tasks t on t.supervised_browser_session_id=s.id where s.application_id=? and s.preparation_session_id=? and s.state='ENDED' and t.external_control_id like 'CAREEROS_READ_ONLY_INSPECTION:INITIAL_OBSERVATION_%' and s.preparation_session_id=(select max(id) from application_preparation_sessions where application_id=s.application_id) and exists(select 1 from form_observation_snapshots where preparation_session_id=s.preparation_session_id))",
                        Boolean.class, app, preparation));
    }

    public View completeObservation(String id, Long app, Long preparation) {
        var session = require(id);
        if ((session.isIntake() || !Objects.equals(session.getApplicationId(), app))
                || !session.getPreparationSessionId().equals(preparation)
                || inspectionTasks(session).stream()
                        .noneMatch(
                                t ->
                                        t.getExternalControlId()
                                                .startsWith(
                                                        "CAREEROS_READ_ONLY_INSPECTION:INITIAL_OBSERVATION_"))) {
            throw new BusinessValidationException(
                    "Observation assistance does not own this browser");
        }
        if (session.getState() != SupervisedBrowserSession.State.REVALIDATING
                || !Boolean.TRUE.equals(
                        controllerJdbc.queryForObject(
                                "select exists(select 1 from form_observation_snapshots where preparation_session_id=?)",
                                Boolean.class,
                                preparation))) {
            throw new BusinessValidationException(
                    "A revalidated saved observation is required before completion");
        }
        session.state(SupervisedBrowserSession.State.ENDED);
        settleInspectionTasks(session);
        return view(session);
    }

    @org.springframework.scheduling.annotation.Scheduled(fixedDelay = 60000)
    public void retireExpiredObservationAssistance() {
        var rows =
                controllerJdbc.queryForList(
                        "select distinct s.opaque_id from supervised_browser_sessions s join application_human_review_tasks t on t.supervised_browser_session_id=s.id where s.ended_at is null and t.external_control_id like 'CAREEROS_READ_ONLY_INSPECTION:INITIAL_OBSERVATION_%' and (s.last_seen_at<now()-interval '2 minutes' or s.created_at<now()-interval '30 minutes')",
                        String.class);
        for (var id : rows) {
            var session = require(id);
            if (session.getEndedAt() != null
                    || !Boolean.TRUE.equals(
                            controllerJdbc.queryForObject(
                                    "select last_seen_at<now()-interval '2 minutes' or created_at<now()-interval '30 minutes' from supervised_browser_sessions where id=?",
                                    Boolean.class,
                                    session.getId()))) {
                continue;
            }
            session.terminal(
                    SupervisedBrowserSession.State.FAILED,
                    "INSPECTION_ASSISTANCE_EXPIRED",
                    "The inspection browser is no longer available. Check safe retry options.");
            settleInspectionTasks(session);
            if (inspectionWorkers != null) {
                inspectionWorkers.stop(session.getApplicationId());
            }
            inspectionDiagnostics.workerExited(
                    session.getApplicationId(), session.getPreparationSessionId(), null);
        }
    }

    @org.springframework.context.event.EventListener(
            org.springframework.boot.context.event.ApplicationReadyEvent.class)
    public void retireObservationAssistanceAfterRestart() {
        var rows =
                controllerJdbc.queryForList(
                        "select distinct s.application_id,s.preparation_session_id from supervised_browser_sessions s join application_human_review_tasks t on t.supervised_browser_session_id=s.id where s.ended_at is null and t.external_control_id like 'CAREEROS_READ_ONLY_INSPECTION:INITIAL_OBSERVATION_%'");
        for (var row : rows) {
            Long app = ((Number) row.get("application_id")).longValue(),
                    preparation = ((Number) row.get("preparation_session_id")).longValue();
            failObservationAssistance(
                    app,
                    preparation,
                    "INSPECTION_BACKEND_RESTARTED",
                    "Inspection browser availability must be re-established after backend restart");
            inspectionDiagnostics.workerExited(app, preparation, null);
        }
    }

    public InspectionReview createInspection(
            Long app, Long preparationSessionId, String inspectionId) {
        applications
                .lockForMaterialSelectionById(app)
                .orElseThrow(() -> new BusinessValidationException("Application not found"));
        if (sessions.findFirstByApplicationIdAndEndedAtIsNullOrderByIdDesc(app).isPresent()) {
            throw new BusinessValidationException(
                    "A supervised browser already owns this application");
        }
        var session =
                sessions.saveAndFlush(new SupervisedBrowserSession(app, preparationSessionId));
        var category =
                com.chengukargbo.careeros.handoff.HumanActionRequest.Category
                        .REVIEW_REQUIRED_FIELDS;
        String explanation =
                "Inspect the employer application. CareerOS will not fill, upload, save or submit.";
        if (inspectionId.startsWith("INITIAL_OBSERVATION_CONTROL_")) {
            explanation = controlInspectionExplanation(preparationSessionId);
        } else if (inspectionId.startsWith("INITIAL_OBSERVATION_VERIFICATION_")) {
            category =
                    com.chengukargbo.careeros.handoff.HumanActionRequest.Category
                            .COMPLETE_HUMAN_CHALLENGE;
            explanation =
                    "Complete the CAPTCHA or employer verification in the controlled browser, then hand back to CareerOS.";
        } else if (inspectionId.startsWith("INITIAL_OBSERVATION_SIGN_IN_")) {
            category =
                    com.chengukargbo.careeros.handoff.HumanActionRequest.Category
                            .PROVIDER_MANUAL_ACTION;
            explanation = "Sign in in the controlled employer browser, then hand back to CareerOS.";
        } else if (inspectionId.startsWith("INITIAL_OBSERVATION_POSSIBLE_VERIFICATION_")) {
            category =
                    com.chengukargbo.careeros.handoff.HumanActionRequest.Category
                            .PROVIDER_MANUAL_ACTION;
            explanation =
                    "Check the possible employer verification step in the controlled browser, then hand back to CareerOS.";
        }
        var task =
                new HumanReviewTask(
                        app,
                        null,
                        category,
                        explanation,
                        "CAREEROS_READ_ONLY_INSPECTION:" + inspectionId,
                        preparationSessionId);
        task.establishIntervention(session, "READ_ONLY_INSPECTION:" + inspectionId);
        task.start();
        task = tasks.saveAndFlush(task);
        return new InspectionReview(session.getOpaqueId(), task.getId());
    }

    private String controlInspectionExplanation(Long preparation) {
        var labels =
                controllerJdbc.queryForList(
                        "select evidence_json::jsonb#>>'{inspection,issues,0,label}' from observation_diagnostics where session_id=? and evidence_json::jsonb->'inspection' is not null order by id desc limit 1",
                        String.class,
                        preparation);
        String label =
                labels.isEmpty() || labels.getFirst() == null
                        ? "an unidentified form control"
                        : labels.getFirst();
        return "Review application question: "
                + label
                + ". CareerOS saved the readable parts of the form but cannot safely identify this control. Review it in the controlled browser and hand back to reinspect. Do not upload or submit. Continuing does not prove the question is resolved.";
    }

    private List<HumanReviewTask> inspectionTasks(SupervisedBrowserSession session) {
        if (session.isIntake()) {
            return List.of();
        }
        return tasks
                .findByApplicationIdAndPreparationSessionIdOrderByIdAsc(
                        session.getApplicationId(), session.getPreparationSessionId())
                .stream()
                .filter(
                        t ->
                                t.getExternalControlId() != null
                                        && t.getExternalControlId()
                                                .startsWith("CAREEROS_READ_ONLY_INSPECTION:")
                                        && t.getSupervisedBrowserSession() != null
                                        && Objects.equals(
                                                t.getSupervisedBrowserSession().getId(),
                                                session.getId()))
                .toList();
    }

    private void settleInspectionTasks(SupervisedBrowserSession session) {
        if (session.getEndedAt() != null) {
            var inspection = inspectionTasks(session);
            // Failure keeps its explanation visible; only completion or cancellation settles it.
            if (session.getState() != SupervisedBrowserSession.State.FAILED) {
                inspection.stream()
                        .filter(t -> t.getState() != HumanReviewTask.State.RESOLVED)
                        .forEach(HumanReviewTask::resolve);
            }
            var readiness = controllerTask(session);
            if (readiness != null
                    && CONTROLLER_READINESS.equals(readiness.getExternalControlId())
                    && readiness.getState() != HumanReviewTask.State.RESOLVED) {
                readiness.resolve();
            }
        }
    }

    public RecoveryLifecycle createRecovery(
            Long applicationId,
            Long preparationSessionId,
            Long operationId,
            Long dispatchAttemptId) {
        if (!applications.existsById(applicationId)) {
            throw new BusinessValidationException("Application not found");
        }
        applications
                .lockForMaterialSelectionById(applicationId)
                .orElseThrow(() -> new BusinessValidationException("Application not found"));
        if (sessions.findFirstByApplicationIdAndEndedAtIsNullOrderByIdDesc(applicationId)
                .isPresent()) {
            throw new BusinessValidationException(
                    "A supervised lifecycle already owns this application");
        }
        var value = new SupervisedBrowserSession(applicationId, preparationSessionId);
        value.bindRecoveryDispatch(operationId, dispatchAttemptId);
        value = sessions.saveAndFlush(value);
        return new RecoveryLifecycle(value.getId(), value.getOpaqueId());
    }

    record RecoveryLifecycle(Long id, String opaqueId) {}

    @Transactional(readOnly = true)
    public View active(Long applicationId) {
        return sessions.findFirstByApplicationIdAndEndedAtIsNullOrderByIdDesc(applicationId)
                .map(this::view)
                .orElse(null);
    }

    @Transactional(readOnly = true)
    public View latest(Long applicationId) {
        return sessions.findFirstByApplicationIdOrderByIdDesc(applicationId)
                .map(this::view)
                .orElse(null);
    }

    @Transactional(readOnly = true)
    public boolean completedHandBack(Long applicationId, Long taskId) {
        var task =
                tasks.findById(taskId)
                        .orElseThrow(
                                () ->
                                        new BusinessValidationException(
                                                "Human review task not found"));
        if (!task.getApplicationId().equals(applicationId)
                || task.getState() != HumanReviewTask.State.IN_PROGRESS) {
            return false;
        }
        var session = sessions.findFirstByApplicationIdOrderByIdDesc(applicationId).orElse(null);
        return session != null
                && session.getState() == SupervisedBrowserSession.State.ENDED
                && (task.getPreparationSessionId() == null
                        || task.getPreparationSessionId()
                                .equals(session.getPreparationSessionId()));
    }

    @Transactional(readOnly = true)
    public View get(String id) {
        return view(
                sessions.findByOpaqueId(id)
                        .orElseThrow(
                                () ->
                                        new BusinessValidationException(
                                                "Supervised browser session not found")));
    }

    public View state(String id, String value) {
        var session = require(id);
        try {
            session.state(SupervisedBrowserSession.State.valueOf(value));
        } catch (IllegalArgumentException e) {
            throw new BusinessValidationException("Unsupported supervised browser state");
        }
        settleInspectionTasks(session);
        return view(session);
    }

    public View heartbeat(String id) {
        var session = require(id);
        try {
            session.heartbeat();
        } catch (IllegalStateException e) {
            throw new BusinessValidationException(e.getMessage());
        }
        return view(session);
    }

    public View terminal(String id, String state, String classification, String message) {
        var session = require(id);
        if (classification == null
                || !classification.matches("[A-Z][A-Z0-9_]{2,63}")
                || message == null
                || message.isBlank()
                || message.length() > 240) {
            throw new BusinessValidationException(
                    "Invalid supervised lifecycle terminal diagnostic");
        }
        try {
            session.terminal(
                    SupervisedBrowserSession.State.valueOf(state), classification, message);
        } catch (IllegalArgumentException e) {
            throw new BusinessValidationException(e.getMessage());
        }
        settleInspectionTasks(session);
        return view(session);
    }

    public void failActive(Long applicationId, Long preparationSessionId) {
        failActive(
                applicationId,
                preparationSessionId,
                "WORKER_PROCESS_EXITED",
                "Owned supervised worker process exited");
    }

    public void failActive(
            Long applicationId, Long preparationSessionId, String classification, String message) {
        sessions.findFirstByApplicationIdAndEndedAtIsNullOrderByIdDesc(applicationId)
                .filter(session -> session.getPreparationSessionId().equals(preparationSessionId))
                .ifPresent(
                        session -> {
                            var current = require(session.getOpaqueId());
                            current.terminal(
                                    SupervisedBrowserSession.State.FAILED, classification, message);
                            settleInspectionTasks(current);
                            sessions.saveAndFlush(current);
                        });
    }

    public View finalization(String id, String value) {
        var session = require(id);
        if (session.getEndedAt() != null) {
            throw new BusinessValidationException("Supervised browser session has ended");
        }
        try {
            session.finalizationState(value);
        } catch (IllegalArgumentException e) {
            throw new BusinessValidationException(e.getMessage());
        }
        return view(session);
    }

    public ProviderFinalizationObservation finalizationEvidence(
            String id, FinalizationEvidence value) {
        var session = require(id);
        if (session.getEndedAt() != null) {
            throw new BusinessValidationException("Supervised browser session has ended");
        }
        if (value == null
                || !FINALIZATION_CLASSES.contains(value.classification())
                || value.provider() == null
                || value.provider().isBlank()
                || value.providerActionIdentity() == null
                || value.providerActionIdentity().isBlank()
                || value.controlCount() < 0
                || value.blockerCount() < 0
                || value.invalidRequiredControlIds() == null
                || value.invalidRequiredControlIds().size() > 100
                || value.invalidRequiredControlIds().stream()
                        .anyMatch(v -> v == null || v.isBlank() || v.length() > 160)) {
            throw new BusinessValidationException("Invalid finalization evidence");
        }
        String ids;
        try {
            ids = json.writeValueAsString(value.invalidRequiredControlIds());
        } catch (Exception e) {
            throw new BusinessValidationException("Invalid finalization evidence");
        }
        var saved =
                finalizations.saveAndFlush(
                        new ProviderFinalizationObservation(
                                session.getApplicationId(),
                                session.getId(),
                                session.getPreparationSessionId(),
                                value.provider(),
                                value.providerActionIdentity(),
                                value.classification(),
                                value.controlCount(),
                                value.visible(),
                                value.enabled(),
                                value.nativeFormValid(),
                                value.invalidRequiredControlIds().size(),
                                value.blockerCount(),
                                value.challengePresent(),
                                value.pendingProviderState(),
                                ids,
                                value.observedAt() == null
                                        ? OffsetDateTime.now()
                                        : value.observedAt()));
        session.finalizationState(
                switch (value.classification()) {
                    case "READY" -> "READY";
                    case "MISSING" -> "MISSING";
                    case "AMBIGUOUS" -> "AMBIGUOUS";
                    default -> "DISABLED";
                });
        return saved;
    }

    public View command(String id, String value, Long applicationId, Long taskId) {
        var session = require(id);
        var task =
                tasks.findById(taskId)
                        .orElseThrow(
                                () ->
                                        new BusinessValidationException(
                                                "Human review task not found"));
        if ((session.isIntake() || !Objects.equals(session.getApplicationId(), applicationId))
                || !task.getApplicationId().equals(applicationId)
                || task.getState() == HumanReviewTask.State.RESOLVED) {
            throw new BusinessValidationException(
                    "Supervised browser command does not match the active Human Review task");
        }
        if (task.getPreparationSessionId() != null
                && !task.getPreparationSessionId().equals(session.getPreparationSessionId())) {
            throw new BusinessValidationException(
                    "Supervised browser command does not match preparation lineage");
        }
        if (task.getSupervisedBrowserSession() != null
                && !Objects.equals(task.getSupervisedBrowserSession().getId(), session.getId())) {
            throw new BusinessValidationException("Command targets a different browser");
        }
        boolean initialObservation =
                inspectionTasks(session).stream()
                        .anyMatch(
                                t ->
                                        t.getExternalControlId()
                                                .startsWith(
                                                        "CAREEROS_READ_ONLY_INSPECTION:INITIAL_OBSERVATION_"));
        if (initialObservation
                && session.getLastSeenAt().isBefore(OffsetDateTime.now().minusMinutes(2))) {
            if (!"CANCEL".equals(value)) {
                throw new BusinessValidationException(
                        "The inspection browser is no longer available. Check safe retry options.");
            }
            session.terminal(
                    SupervisedBrowserSession.State.CANCELLED,
                    "INSPECTION_ASSISTANCE_CANCELLED",
                    "Unavailable inspection assistance was closed");
            settleInspectionTasks(session);
            if (inspectionWorkers != null) {
                inspectionWorkers.stop(applicationId);
            }
            inspectionDiagnostics.workerExited(
                    applicationId, session.getPreparationSessionId(), null);
            return view(session);
        }
        if (initialObservation
                && session.getState() == SupervisedBrowserSession.State.INITIALIZED
                && !"CANCEL".equals(value)) {
            throw new BusinessValidationException(
                    "The employer browser is still opening. Keep the companion controller open.");
        }
        if (!inspectionTasks(session).isEmpty()) {
            if (!inspectionTasks(session).contains(task)) {
                throw new BusinessValidationException(
                        "Read-only browser command requires its inspection task");
            }
            if (session.getCommand() != SupervisedBrowserSession.Command.NONE
                    && !"CANCEL".equals(value)) {
                throw new BusinessValidationException("A browser command is already pending");
            }
        }
        try {
            session.command(SupervisedBrowserSession.Command.valueOf(value));
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw new BusinessValidationException(e.getMessage());
        }
        return view(session);
    }

    public View acknowledge(String id, long version) {
        var session = require(id);
        session.acknowledge(version);
        return view(session);
    }

    private SupervisedBrowserSession require(String id) {
        var session =
                sessions.findByOpaqueIdForUpdate(id)
                        .orElseThrow(
                                () ->
                                        new BusinessValidationException(
                                                "Supervised browser session not found"));
        if (session.isIntake()) {
            throw new BusinessValidationException(
                    "Use the owned job-intake lifecycle for this browser");
        }
        return session;
    }

    private View view(SupervisedBrowserSession s) {
        boolean lost =
                s.getEndedAt() == null
                        && s.getLastSeenAt().isBefore(OffsetDateTime.now().minusMinutes(2))
                        && inspectionTasks(s).stream()
                                .anyMatch(
                                        t ->
                                                t.getExternalControlId()
                                                        .startsWith(
                                                                "CAREEROS_READ_ONLY_INSPECTION:INITIAL_OBSERVATION_"));
        var failure =
                s.getState() == SupervisedBrowserSession.State.FAILED && !s.isIntake()
                        ? failures.latest(s.getPreparationSessionId())
                        : null;
        var evidence =
                finalizations
                        .findFirstBySupervisedBrowserSessionIdOrderByIdDesc(s.getId())
                        .orElse(null);
        String blocker =
                evidence == null
                        ? null
                        : evidence.isChallengePresent()
                                ? "CHALLENGE"
                                : evidence.getInvalidRequiredControlCount() > 0
                                        ? "REQUIRED_FIELD"
                                        : evidence.isPendingProviderState()
                                                ? "PENDING_PROVIDER_STATE"
                                                : !"READY".equals(evidence.getClassification())
                                                        ? "PROVIDER_STATE"
                                                        : null;
        return new View(
                s.getOpaqueId(),
                s.getApplicationId(),
                s.getPreparationSessionId(),
                lost ? "FAILED" : s.getState().name(),
                s.getCommand().name(),
                s.getCommandVersion(),
                s.getEndedAt() == null && !lost,
                s.getFinalizationState(),
                failure == null ? null : failure.externalId(),
                failure == null ? null : failure.category(),
                failure == null ? null : failure.safeMessage(),
                blocker,
                lost ? "INSPECTION_HEARTBEAT_LOST" : s.getTerminalClassification(),
                lost ? "The inspection browser is unavailable." : s.getTerminalMessage(),
                s.getTerminalObservedAt());
    }
}

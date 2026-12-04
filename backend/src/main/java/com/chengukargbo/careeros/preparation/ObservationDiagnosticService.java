package com.chengukargbo.careeros.preparation;

import static com.chengukargbo.careeros.preparation.ObservationDiagnosticDtos.*;

import com.chengukargbo.careeros.common.exception.BusinessValidationException;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.ObjectMapper;

import java.time.OffsetDateTime;
import java.util.*;

@Service
public class ObservationDiagnosticService {
    @org.springframework.beans.factory.annotation.Autowired
    @org.springframework.context.annotation.Lazy
    private com.chengukargbo.careeros.humanreview.HumanReviewService humans;

    private final JdbcTemplate jdbc;
    private final ApplicationPreparationSessionRepository sessions;
    private final PreparationWorkerService workers;
    private final ObjectMapper json = new ObjectMapper();

    public ObservationDiagnosticService(
            JdbcTemplate jdbc,
            ApplicationPreparationSessionRepository sessions,
            PreparationWorkerService workers) {
        this.jdbc = jdbc;
        this.sessions = sessions;
        this.workers = workers;
    }

    @Transactional
    public void progress(Long app, Long session, Evidence e) {
        var owned = owned(app, session);
        if (!owned.getState().active()
                || e.category() != null
                || e.reportingFailed()
                || e.reportingHttpStatus() != null) {
            throw invalid();
        }
        validate(e);
        if (jdbc.queryForObject(
                        "SELECT count(*) FROM observation_diagnostics WHERE session_id=?",
                        Integer.class,
                        session)
                >= 200) {
            throw invalid();
        }
        insert(session, "PROGRESS", e);
    }

    @Transactional
    public void failure(Long app, Long session, Evidence e) {
        var owned = owned(app, session);
        validate(e);
        if (e.category() == null) {
            throw invalid();
        }
        if (hasSnapshot(session)) {
            return;
        } // Accepted immutable evidence wins over a lost HTTP acknowledgement.
        if (primaryExists(session)) {
            if (e.reportingFailed()) {
                secondary(session, e);
            }
            return;
        } // Original primary is immutable.
        if (!owned.getState().active() && !claimed(session)) {
            return;
        } // Historical terminal evidence is not reinterpreted.
        insert(session, "PRIMARY", e);
        if (e.reportingFailed()) {
            secondary(session, e);
        }
        PreparationEnums.ProviderFailureCode code = null;
        try {
            code = PreparationEnums.ProviderFailureCode.valueOf(e.category().name());
        } catch (IllegalArgumentException ignored) {
        }
        if (owned.getState().active()) {
            workers.failed(
                    app,
                    session,
                    new PreparationDtos.WorkerFailureRequest(explanation(e), false, code));
        }
        if (humans != null
                && Set.of(
                                Category.APPLICATION_DESTINATION_INVALID,
                                Category.APPLICATION_DESTINATION_MISMATCH,
                                Category.APPLICATION_SEARCH_RESULTS)
                        .contains(e.category())) {
            humans.queueApplicationLink(app, session);
        }
    }

    @Transactional(readOnly = true)
    public boolean hasOwnedLaunch(Long app, Long session) {
        sessions.findByIdAndApplicationId(session, app)
                .orElseThrow(ObservationDiagnosticService::invalid);
        return claimed(session);
    }

    @Transactional
    public void claim(Long app, Long session) {
        var s = owned(app, session);
        if (s.getState() != PreparationEnums.SessionState.INITIALIZED) {
            throw invalid();
        }
        if (jdbc.update(
                        "INSERT INTO observation_worker_launches(session_id) VALUES (?) ON CONFLICT DO NOTHING",
                        session)
                != 1) {
            throw new BusinessValidationException(
                    "Observation worker was already launched; no retry is permitted");
        }
    }

    @Transactional
    public void workerExited(Long app, Long session, Evidence captured) {
        var s = owned(app, session);
        if (hasSnapshot(session)) {
            return;
        }
        if (primaryExists(session)) {
            if (captured != null && captured.reportingFailed()) {
                failure(app, session, captured);
            }
            return;
        }
        if (!s.getState().active() && !claimed(session)) {
            return;
        }
        if (captured != null) {
            failure(app, session, captured);
            return;
        }
        Evidence last = latestProgress(session);
        if (last == null) {
            var phase =
                    s.getState() == PreparationEnums.SessionState.COLLECTING_QUESTIONS
                            ? Phase.CONTROL_COLLECTION
                            : Phase.FORM_DISCOVERY;
            last =
                    new Evidence(
                            Provider.UNKNOWN,
                            phase,
                            phase,
                            false,
                            s.getState() == PreparationEnums.SessionState.COLLECTING_QUESTIONS,
                            null,
                            false,
                            false,
                            false,
                            false,
                            OffsetDateTime.now(),
                            null,
                            ExceptionType.Unknown,
                            null,
                            false);
        }
        failure(
                app,
                session,
                new Evidence(
                        last.provider(),
                        last.phase(),
                        last.operation(),
                        last.formDiscovered(),
                        last.collectionBegan(),
                        last.controlCount(),
                        last.normalizationBegan(),
                        last.persistenceBegan(),
                        false,
                        false,
                        OffsetDateTime.now(),
                        Category.WORKER_EXITED,
                        ExceptionType.Unknown,
                        null,
                        false,
                        null,
                        null,
                        last.browserObservation(),
                        last.inspection()));
    }

    @Transactional
    public void workerStartFailed(Long app, Long session) {
        failure(
                app,
                session,
                new Evidence(
                        Provider.UNKNOWN,
                        Phase.FORM_DISCOVERY,
                        Phase.FORM_DISCOVERY,
                        false,
                        false,
                        null,
                        false,
                        false,
                        false,
                        false,
                        OffsetDateTime.now(),
                        Category.WORKER_START_FAILED,
                        ExceptionType.Unknown,
                        null,
                        false));
    }

    /** Called outside the failed snapshot transaction. Primary evidence and its first
     * persistence cause commit atomically together, independently of observation rollback. */
    @Transactional(
            propagation = org.springframework.transaction.annotation.Propagation.REQUIRES_NEW)
    public void persistenceFailure(Long app, Long session, SnapshotPersistenceFailure primary) {
        var s = owned(app, session);
        if (hasSnapshot(session) || primaryExists(session) || !s.getState().active()) {
            return;
        }
        var last = latestProgress(session);
        var e =
                new Evidence(
                        last == null ? Provider.UNKNOWN : last.provider(),
                        Phase.SNAPSHOT_PERSISTENCE,
                        Phase.SNAPSHOT_PERSISTENCE,
                        last != null && last.formDiscovered(),
                        last != null && last.collectionBegan(),
                        last == null ? null : last.controlCount(),
                        last != null && last.normalizationBegan(),
                        last != null && last.persistenceBegan(),
                        false,
                        false,
                        OffsetDateTime.now(),
                        Category.OBSERVATION_PERSISTENCE_FAILED,
                        ExceptionType.Error,
                        500,
                        false,
                        primary.detail().reason(),
                        null);
        failure(app, session, e);
        jdbc.update(
                "UPDATE observation_diagnostics SET evidence_json=(evidence_json::jsonb || jsonb_build_object('persistenceFailure',?::jsonb))::text WHERE session_id=? AND kind='PRIMARY'",
                json.writeValueAsString(primary.detail()),
                session);
    }

    public List<Map<String, Object>> read(Long app, Long session) {
        sessions.findByIdAndApplicationId(session, app)
                .orElseThrow(ObservationDiagnosticService::invalid);
        return jdbc.queryForList(
                "SELECT d.id,d.kind,d.phase,d.evidence_json,d.recorded_at,s.application_id,s.previous_session_id FROM observation_diagnostics d JOIN application_preparation_sessions s ON s.id=d.session_id WHERE d.session_id=? ORDER BY d.id",
                session);
    }

    private ApplicationPreparationSession owned(Long app, Long session) {
        return sessions.findForExecution(session, app)
                .orElseThrow(ObservationDiagnosticService::invalid);
    }

    private boolean hasSnapshot(Long session) {
        return Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "SELECT EXISTS(SELECT 1 FROM form_observation_snapshots WHERE preparation_session_id=?)",
                        Boolean.class,
                        session));
    }

    private boolean primaryExists(Long session) {
        return Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "SELECT EXISTS(SELECT 1 FROM observation_diagnostics WHERE session_id=? AND kind='PRIMARY')",
                        Boolean.class,
                        session));
    }

    private boolean claimed(Long session) {
        return Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "SELECT EXISTS(SELECT 1 FROM observation_worker_launches WHERE session_id=?)",
                        Boolean.class,
                        session));
    }

    private Evidence latestProgress(Long session) {
        var rows =
                jdbc.queryForList(
                        "SELECT evidence_json FROM observation_diagnostics WHERE session_id=? AND kind='PROGRESS' ORDER BY id DESC LIMIT 1",
                        String.class,
                        session);
        return rows.isEmpty() ? null : json.readValue(rows.getFirst(), Evidence.class);
    }

    private void insert(Long session, String kind, Evidence e) {
        jdbc.update(
                "INSERT INTO observation_diagnostics(session_id,kind,phase,evidence_json) VALUES (?,?,?,?) ON CONFLICT DO NOTHING",
                session,
                kind,
                e.phase().name(),
                json.writeValueAsString(e));
    }

    private void secondary(Long session, Evidence e) {
        insert(
                session,
                "SECONDARY",
                new Evidence(
                        e.provider(),
                        e.phase(),
                        e.operation(),
                        e.formDiscovered(),
                        e.collectionBegan(),
                        e.controlCount(),
                        e.normalizationBegan(),
                        e.persistenceBegan(),
                        false,
                        false,
                        e.observedAt(),
                        Category.FAILURE_REPORTING_FAILED,
                        ExceptionType.Unknown,
                        e.reportingHttpStatus(),
                        false));
    }

    static void validate(Evidence e) {
        if (e == null
                || e.provider() == null
                || e.phase() == null
                || e.operation() != e.phase()
                || e.observedAt() == null
                || e.observedAt().isAfter(OffsetDateTime.now().plusMinutes(5))
                || e.providerMutated()
                || e.persistenceCompleted()
                || e.controlCount() != null && (e.controlCount() < 0 || e.controlCount() > 2000)
                || e.httpStatus() != null && (e.httpStatus() < 100 || e.httpStatus() > 599)
                || e.reportingHttpStatus() != null
                        && (e.reportingHttpStatus() < 100 || e.reportingHttpStatus() > 599)
                || e.collectionBegan()
                        && !e.formDiscovered()
                        && e.category() != Category.WORKER_EXITED
                || e.normalizationBegan() && !e.collectionBegan()
                || e.persistenceBegan() && !e.collectionBegan()
                || e.inspection() != null
                        && (e.inspection().complete()
                                || !e.collectionBegan()
                                || e.persistenceBegan()
                                || e.inspection().issues() == null
                                || e.inspection().issues().isEmpty()
                                || e.inspection().issues().size() > 200
                                || e.inspection().controls() == null
                                || e.inspection().controls().size() > 200)) {
            throw invalid();
        }
    }

    static String explanation(Evidence e) {
        return "Observation "
                + e.category()
                + " at "
                + e.phase()
                + "; exception type "
                + (e.exceptionType() == null ? ExceptionType.Unknown : e.exceptionType())
                + (e.httpStatus() == null ? "" : "; backend HTTP " + e.httpStatus())
                + (e.reason() == null ? "" : "; reason " + e.reason())
                + (e.controlCount() == null ? "" : "; observed controls " + e.controlCount())
                + ". No provider mutation; no retry performed.";
    }

    private static BusinessValidationException invalid() {
        return new BusinessValidationException(
                "Observation diagnostic identity or bounded facts are invalid");
    }
}

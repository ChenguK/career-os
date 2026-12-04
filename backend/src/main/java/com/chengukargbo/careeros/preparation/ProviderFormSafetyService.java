package com.chengukargbo.careeros.preparation;

import static com.chengukargbo.careeros.preparation.ProviderFormDtos.*;

import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.humanreview.OwnedSupervisedWorkerRegistry;

import jakarta.validation.Validator;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

/** Append-only structural evidence. Absence of an upload row is never a nonexecution proof. */
@Service
@Transactional
public class ProviderFormSafetyService {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final Validator validator;
    private final ReadOnlyProviderObservationRegistry providers;
    private final OwnedSupervisedWorkerRegistry workers;

    ProviderFormSafetyService(
            JdbcTemplate jdbc,
            ObjectMapper json,
            Validator validator,
            ReadOnlyProviderObservationRegistry providers,
            OwnedSupervisedWorkerRegistry workers) {
        this.jdbc = jdbc;
        this.json = json;
        this.validator = validator;
        this.providers = providers;
        this.workers = workers;
    }

    Map<String, Object> operation(Long app, UUID id, boolean lock) {
        var rows =
                jdbc.queryForList(
                        "select * from provider_upload_operations where application_id=? and id=?"
                                + (lock ? " for update" : ""),
                        app,
                        id);
        if (rows.isEmpty()) {
            throw error("The previous operation does not belong to this application.");
        }
        return rows.getFirst();
    }

    public void declare(Long app, UUID operationId, SafetyDeclaration request) {
        var op = operation(app, operationId, true);
        var existing =
                jdbc.queryForList(
                        "select attempt_id,protocol_version from provider_execution_safety_declarations where operation_id=?",
                        operationId);
        if (!existing.isEmpty()) {
            if (!Objects.equals(
                            ((Number) existing.getFirst().get("attempt_id")).longValue(),
                            request.attemptId())
                    || !Objects.equals(
                            existing.getFirst().get("protocol_version"),
                            request.protocolVersion())) {
                throw error("The execution safety declaration cannot be replaced.");
            }
            return;
        }
        if (!SAFETY_PROTOCOL.equals(request.protocolVersion())
                || !"RUNNING".equals(op.get("state"))) {
            throw error("The execution safety boundary is unavailable.");
        }
        var attempt = attempt(app, op, request.attemptId());
        if (Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "select exists(select 1 from preparation_execution_attempt_events where attempt_id=? and event_type in ('BROWSER_STARTED','PROVIDER_CONTACT_STARTED','PROVIDER_MUTATION_STARTED','FIELD_INTERACTION_STARTED','COMPLETED','FAILED_LOCAL','FAILED_AFTER_CONTACT','FAILED_AFTER_MUTATION','FAILED_BEFORE_PROVIDER','FAILED_AFTER_PROVIDER'))",
                        Boolean.class,
                        request.attemptId()))) {
            throw error("Safety must be declared before opening a provider browser.");
        }
        var target =
                jdbc.queryForMap(
                        "select t.normalized_form_url,t.external_form_key from preparation_approvals p join application_preparation_sessions s on s.id=p.session_id join application_form_targets t on t.id=s.form_target_id where p.id=?",
                        op.get("preparation_approval_id"));
        var scope =
                read(
                        op.get("scope_json").toString(),
                        ProviderUploadReadinessService.Assessment.class);
        providers.require(
                scope.provider(),
                target.get("normalized_form_url").toString(),
                Objects.toString(target.get("external_form_key"), null));
        jdbc.update(
                "insert into provider_execution_safety_declarations(operation_id,attempt_id,protocol_version) values(?,?,?)",
                operationId,
                attempt.get("id"),
                SAFETY_PROTOCOL);
    }

    public void recordExecution(Long app, UUID operationId, ExecutionDiagnostic request) {
        var op = operation(app, operationId, false);
        var attempt = attempt(app, op, request.attemptId());
        record(
                app,
                operationId,
                ((Number) attempt.get("session_id")).longValue(),
                request.attemptId(),
                null,
                request.diagnostics());
    }

    void record(
            Long app,
            UUID operationId,
            Long session,
            Long attemptId,
            UUID inspectionId,
            List<Diagnostic> values) {
        if (values == null || values.size() > 64) {
            throw error("Structural diagnostic bound was exceeded.");
        }
        for (var value : values) {
            if (value == null || !validator.validate(value).isEmpty()) {
                throw error("Structural diagnostic schema is invalid.");
            }
            String encoded = write(value);
            String key =
                    hash(
                            app
                                    + "|"
                                    + operationId
                                    + "|"
                                    + attemptId
                                    + "|"
                                    + inspectionId
                                    + "|"
                                    + encoded);
            jdbc.update(
                    "insert into provider_form_diagnostics(application_id,provider_upload_operation_id,preparation_session_id,preparation_attempt_id,inspection_id,diagnostic_key,diagnostic_json) values(?,?,?,?,?,?,?) on conflict(diagnostic_key) do nothing",
                    app,
                    operationId,
                    session,
                    attemptId,
                    inspectionId,
                    key,
                    encoded);
        }
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> diagnostics(Long app, UUID id) {
        operation(app, id, false);
        return jdbc.queryForList(
                "select preparation_session_id,preparation_attempt_id,inspection_id,diagnostic_json,recorded_at from provider_form_diagnostics where application_id=? and provider_upload_operation_id=? order by id",
                app,
                id);
    }

    @Transactional(readOnly = true)
    boolean safeBeforeChange(Long app, UUID operationId) {
        var op = operation(app, operationId, false);
        if (!Set.of("FAILED", "INDETERMINATE").contains(op.get("state"))
                || workers.hasLiveWorker(app)) {
            return false;
        }
        var proofs =
                jdbc.queryForList(
                        "select d.attempt_id,d.declared_at,a.session_id,a.field_plan_id,a.started_at from provider_execution_safety_declarations d join preparation_execution_attempts a on a.id=d.attempt_id where d.operation_id=? and d.protocol_version=? and a.application_id=? and a.execution_authorization_id=? and a.preparation_approval_id=?",
                        operationId,
                        SAFETY_PROTOCOL,
                        app,
                        op.get("execution_authorization_id"),
                        op.get("preparation_approval_id"));
        if (proofs.size() != 1) {
            return false;
        }
        var proof = proofs.getFirst();
        Long attempt = ((Number) proof.get("attempt_id")).longValue();
        var events =
                jdbc.queryForList(
                        "select event_type,occurred_at,safe_failure_classification from preparation_execution_attempt_events where attempt_id=? order by occurred_at,id",
                        attempt);
        var terminal =
                events.stream()
                        .filter(
                                e ->
                                        Set.of("FAILED_LOCAL", "FAILED_AFTER_CONTACT")
                                                .contains(e.get("event_type")))
                        .toList();
        if (terminal.size() != 1
                || terminal.getFirst().get("safe_failure_classification") == null) {
            return false;
        }
        if (events.stream()
                .anyMatch(
                        e ->
                                Set.of(
                                                "PROVIDER_MUTATION_STARTED",
                                                "FIELD_INTERACTION_STARTED",
                                                "FIELD_PREPARATION_COMPLETED",
                                                "MATERIAL_INTERACTION_STARTED",
                                                "MATERIAL_INTERACTION_COMPLETED",
                                                "PROVIDER_INTERACTION_STARTED",
                                                "COMPLETED",
                                                "FAILED_AFTER_MUTATION",
                                                "FAILED_AFTER_PROVIDER")
                                        .contains(e.get("event_type")))) {
            return false;
        }
        var declared = (java.sql.Timestamp) proof.get("declared_at");
        if (events.stream()
                .filter(
                        e ->
                                Set.of("BROWSER_STARTED", "PROVIDER_CONTACT_STARTED")
                                        .contains(e.get("event_type")))
                .anyMatch(e -> !declared.before((java.sql.Timestamp) e.get("occurred_at")))) {
            return false;
        }
        if ("FAILED_LOCAL".equals(terminal.getFirst().get("event_type"))
                && events.stream()
                        .anyMatch(e -> "PROVIDER_CONTACT_STARTED".equals(e.get("event_type")))) {
            return false;
        }
        if ("FAILED_AFTER_CONTACT".equals(terminal.getFirst().get("event_type"))
                && !events.stream()
                        .anyMatch(e -> "PROVIDER_CONTACT_STARTED".equals(e.get("event_type")))) {
            return false;
        }
        // Conservatively reject any material/restoration/submission grant for this application.
        if (Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "select exists(select 1 from material_upload_authorizations where application_id=?) or exists(select 1 from text_restoration_authorizations where application_id=?) or exists(select 1 from submission_authorizations where application_id=?) or exists(select 1 from field_preparation_results r join approved_field_plan_items i on i.id=r.plan_item_id where i.plan_id=?) or exists(select 1 from supervised_browser_sessions where application_id=? and state not in ('ENDED','FAILED','CANCELLED'))",
                        Boolean.class,
                        app,
                        app,
                        app,
                        proof.get("field_plan_id"),
                        app))) {
            return false;
        }
        return true;
    }

    Map<String, Object> attempt(Long app, Map<String, Object> op, Long id) {
        var rows =
                jdbc.queryForList(
                        "select * from preparation_execution_attempts where id=? and application_id=? and execution_authorization_id=? and preparation_approval_id=?",
                        id,
                        app,
                        op.get("execution_authorization_id"),
                        op.get("preparation_approval_id"));
        if (rows.size() != 1) {
            throw error("The diagnostic execution lineage is unavailable.");
        }
        return rows.getFirst();
    }

    String write(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (Exception invalid) {
            throw error("Bounded provider evidence could not be encoded.");
        }
    }

    <T> T read(String value, Class<T> type) {
        try {
            return json.readValue(value, type);
        } catch (Exception invalid) {
            throw error("Stored provider evidence is unavailable.");
        }
    }

    static String hash(String value) {
        try {
            return HexFormat.of()
                    .formatHex(
                            MessageDigest.getInstance("SHA-256")
                                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    static BusinessValidationException error(String message) {
        return new BusinessValidationException(message);
    }
}

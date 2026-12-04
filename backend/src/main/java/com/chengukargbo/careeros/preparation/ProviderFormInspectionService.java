package com.chengukargbo.careeros.preparation;

import static com.chengukargbo.careeros.preparation.ProviderFormDtos.*;
import static com.chengukargbo.careeros.preparation.ProviderFormSafetyService.*;

import com.chengukargbo.careeros.applications.*;
import com.chengukargbo.careeros.applications.lock.ApplicationLockGuard;
import com.chengukargbo.careeros.humanreview.OwnedSupervisedWorkerRegistry;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.*;

import java.time.*;
import java.util.*;

/** Read-only authorization and pending observations never renew an execution permission. */
@Service
@Transactional
public class ProviderFormInspectionService {
    private final JdbcTemplate jdbc;
    private final ApplicationRepository applications;
    private final PreparationApprovalRepository approvals;
    private final FormObservationService observations;
    private final ProviderFormSafetyService safety;
    private final ReadOnlyProviderObservationRegistry providers;
    private final ApplicationLockGuard locks;
    private final OwnedSupervisedWorkerRegistry workers;
    private final ApplicationPreparationService preparation;
    private final ApplicationPreparationSessionRepository sessions;
    private final TransactionTemplate dispatchTransactions;
    private ProviderFormInspectionLauncher launcher;

    @org.springframework.beans.factory.annotation.Autowired
    void launcher(
            @org.springframework.context.annotation.Lazy ProviderFormInspectionLauncher value) {
        launcher = value;
    }

    ProviderFormInspectionService(
            JdbcTemplate jdbc,
            ApplicationRepository applications,
            PreparationApprovalRepository approvals,
            FormObservationService observations,
            ProviderFormSafetyService safety,
            ReadOnlyProviderObservationRegistry providers,
            ApplicationLockGuard locks,
            OwnedSupervisedWorkerRegistry workers,
            ApplicationPreparationService preparation,
            ApplicationPreparationSessionRepository sessions,
            org.springframework.transaction.PlatformTransactionManager transactionManager) {
        this.jdbc = jdbc;
        this.applications = applications;
        this.approvals = approvals;
        this.observations = observations;
        this.safety = safety;
        this.providers = providers;
        this.locks = locks;
        this.workers = workers;
        this.preparation = preparation;
        this.sessions = sessions;
        this.dispatchTransactions = new TransactionTemplate(transactionManager);
        this.dispatchTransactions.setPropagationBehavior(
                org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Transactional(readOnly = true)
    public View view(Long app, UUID operationId) {
        var op = safety.operation(app, operationId, false);
        Contract candidate;
        try {
            candidate = contract(app, op, null);
        } catch (RuntimeException unavailable) {
            return new View(
                    operationId,
                    null,
                    null,
                    null,
                    Action.BLOCKED,
                    "Further review required",
                    "CareerOS cannot safely inspect this application yet. Your approved work is saved.",
                    false,
                    false,
                    false,
                    resolved(operationId),
                    null);
        }
        var rows =
                jdbc.queryForList(
                        "select * from provider_form_inspections where application_id=? and provider_upload_operation_id=? order by created_at desc,id desc limit 1",
                        app,
                        operationId);
        var last = rows.isEmpty() ? null : rows.getFirst();
        UUID inspection = last == null ? null : (UUID) last.get("id");
        String state = last == null ? null : last.get("state").toString();
        boolean current = last != null && candidate.scopeHash().equals(last.get("scope_hash"));
        boolean running =
                last != null
                        && Set.of("AUTHORIZED", "DISPATCHED", "RUNNING").contains(state)
                        && timestamp(last, "expires_at").isAfter(OffsetDateTime.now());
        boolean canInspect = eligibleForInspection(app, op) && !running;
        boolean resolved = resolved(operationId),
                safe = !resolved && safety.safeBeforeChange(app, operationId);
        if (running) {
            return result(
                    candidate,
                    last,
                    Action.INSPECTING,
                    "Checking employer form",
                    "CareerOS is checking the current employer form without changing your application.",
                    false,
                    false,
                    false,
                    resolved);
        }
        var decision =
                jdbc.queryForList(
                        "select id,confirmed_outcome,created_at from historical_reconciliation_events where operation_id=? order by created_at desc,id desc limit 1",
                        operationId);
        boolean independentNoChange =
                !decision.isEmpty()
                        && "VERIFIED_NO_APPLICATION_CHANGING_EFFECT"
                                .equals(decision.getFirst().get("confirmed_outcome"));
        if (independentNoChange
                && (last == null
                        || !((java.sql.Timestamp) last.get("created_at"))
                                .after(
                                        (java.sql.Timestamp)
                                                decision.getFirst().get("created_at")))) {
            return result(
                    candidate,
                    last,
                    canInspect ? Action.INSPECT_EMPLOYER_FORM : Action.BLOCKED,
                    "Inspect current form",
                    "Independent review established no application-changing effect. A new current-form inspection is required before renewed preparation approval and fresh authorization. The historical operation and permission remain unchanged.",
                    canInspect,
                    false,
                    false,
                    true);
        }
        if (safe) {
            return result(
                    candidate,
                    last,
                    Action.REVIEW_RECOVERY,
                    "Safe recovery available",
                    "The execution ledger proves the previous attempt stopped before application-changing actions. Review recovery to close that attempt locally. This does not authorize upload or submission.",
                    canInspect,
                    true,
                    false,
                    false);
        }
        resolved = resolved || independentNoChange;
        if (last != null && state.equals("ADOPTED")) {
            return result(
                    candidate,
                    last,
                    Action.PREPARATION_REVIEW,
                    "Review application",
                    "The refreshed form is available in Needs You. Review it before new authorization.",
                    false,
                    false,
                    false,
                    resolved);
        }
        if (last == null || !current) {
            return result(
                    candidate,
                    last,
                    canInspect ? Action.INSPECT_EMPLOYER_FORM : Action.BLOCKED,
                    "Inspect the employer form",
                    !current && last != null
                            ? "The inspection rules or saved application scope changed. Inspect the current employer form before continuing."
                            : "No new local evidence explains the stopped form check. Your approved answers and documents remain saved.",
                    canInspect,
                    false,
                    false,
                    resolved);
        }
        boolean reviewEnded =
                last != null
                        && "BLOCKED".equals(state)
                        && Boolean.TRUE.equals(
                                jdbc.queryForObject(
                                        "select exists(select 1 from application_human_review_tasks t join supervised_browser_sessions s on s.id=t.supervised_browser_session_id where t.application_id=? and t.external_control_id=? and s.ended_at is not null and s.terminal_classification in ('INSPECTION_REVIEW_CHANGED','EXPLICIT_CANCELLATION'))",
                                        Boolean.class,
                                        app,
                                        "CAREEROS_READ_ONLY_INSPECTION:" + inspection));
        if (canInspect && reviewEnded) {
            return result(
                    candidate,
                    last,
                    Action.INSPECT_EMPLOYER_FORM,
                    "Inspect employer form again",
                    "The read-only review ended or the employer page changed. Inspect it again before continuing. Your saved answers and documents are unchanged; this does not resolve the earlier employer outcome.",
                    true,
                    false,
                    false,
                    resolved);
        }
        if (Set.of("COMPATIBLE", "CHANGES_REQUIRED").contains(state)
                && (resolved || state.equals("CHANGES_REQUIRED"))
                && fresh(last)) {
            return result(
                    candidate,
                    last,
                    Action.REVIEW_CHANGES,
                    state.equals("CHANGES_REQUIRED")
                            ? "Requirements need review"
                            : "Review application",
                    state.equals("CHANGES_REQUIRED")
                            ? last.get("safe_message").toString()
                                    + " Review affected questions locally. The earlier outcome still requires separate reconciliation before execution."
                            : "The current form is compatible. Review the refreshed local application before a fresh full-workflow authorization.",
                    false,
                    false,
                    true,
                    resolved);
        }
        String message =
                (state.equals("COMPATIBLE")
                                ? "CareerOS successfully inspected the employer’s current application form."
                                : savedInspectionMessage(last))
                        + (!resolved
                                ? " The earlier external outcome remains uncertain; this inspection cannot clear it. Further investigation is required before another execution."
                                : " Your application is saved; no execution permission was renewed.");
        return new View(
                operationId,
                candidate.scopeHash(),
                inspection,
                state,
                Action.BLOCKED,
                "Further review required",
                message,
                false,
                false,
                false,
                resolved,
                timestamp(last, "completed_at"));
    }

    /** Derive clearer presentation from append-only evidence without rewriting history. */
    private String savedInspectionMessage(Map<String, Object> last) {
        if ("BLOCKED".equals(last.get("state"))) {
            for (var row :
                    jdbc.queryForList(
                            "select diagnostic_json from provider_form_diagnostics where inspection_id=? order by id limit 64",
                            last.get("id"))) {
                try {
                    var diagnostic =
                            safety.read(row.get("diagnostic_json").toString(), Diagnostic.class);
                    if (diagnostic.material()
                            && diagnostic.category() == Category.INSPECTION_REQUEST_BLOCKED
                            && diagnostic.inspectionEvidence() != null
                            && diagnostic.inspectionEvidence().requests().stream()
                                    .anyMatch(
                                            request ->
                                                    !request.permitted()
                                                            && request.classification()
                                                                    == RequestClass
                                                                            .GRAPHQL_QUERY_UNVERIFIED)) {
                        return applicantMessage(diagnostic);
                    }
                } catch (RuntimeException unreadable) {
                    /* Retain the original safe message for legacy evidence. */
                }
            }
        }
        return last.get("safe_message").toString();
    }

    private View result(
            Contract candidate,
            Map<String, Object> last,
            Action action,
            String title,
            String message,
            boolean inspect,
            boolean recover,
            boolean adopt,
            boolean resolved) {
        return new View(
                candidate.providerUploadOperationId(),
                candidate.scopeHash(),
                last == null ? null : (UUID) last.get("id"),
                last == null ? null : last.get("state").toString(),
                action,
                title,
                message,
                inspect,
                recover,
                adopt,
                resolved,
                last == null ? null : timestamp(last, "completed_at"));
    }

    public View authorize(Long app, UUID operationId, Consent consent) {
        applications
                .lockForMaterialSelectionById(app)
                .orElseThrow(() -> error("Application not found."));
        var op = safety.operation(app, operationId, true);
        if (consent == null || !consent.acknowledged()) {
            throw error("Inspecting the employer form requires explicit acknowledgment.");
        }
        var duplicate =
                jdbc.queryForList(
                        "select provider_upload_operation_id,scope_hash from provider_form_inspections where application_id=? and request_key=?",
                        app,
                        consent.requestKey());
        if (!duplicate.isEmpty()) {
            if (!operationId.equals(duplicate.getFirst().get("provider_upload_operation_id"))
                    || !consent.expectedScopeHash()
                            .equals(duplicate.getFirst().get("scope_hash"))) {
                throw error("Inspection request scope changed.");
            }
            return view(app, operationId);
        }
        if (!eligibleForInspection(app, op)) {
            throw error(
                    "Provider inspection cannot safely start while another execution owns the application.");
        }
        expireIdle(app);
        if (!jdbc.queryForList(
                        "select id from provider_form_inspections where application_id=? and state in ('AUTHORIZED','DISPATCHED','RUNNING')",
                        app)
                .isEmpty()) {
            throw error("A provider inspection is already in progress.");
        }
        launcher.requireRuntime();
        UUID id = UUID.randomUUID();
        String token =
                UUID.randomUUID().toString().replace("-", "")
                        + UUID.randomUUID().toString().replace("-", "");
        var contract = contract(app, op, id);
        if (!contract.scopeHash().equals(consent.expectedScopeHash())) {
            throw error("The application changed. Review it before inspecting the employer form.");
        }
        jdbc.update(
                "insert into provider_form_inspections(id,application_id,provider_upload_operation_id,preparation_approval_id,preparation_session_id,snapshot_id,request_key,scope_hash,contract_json,claim_token_hash,state,expires_at,safe_message) values(?,?,?,?,?,?,?,?,?,?,'AUTHORIZED',now()+interval '5 minutes',?)",
                id,
                app,
                operationId,
                contract.preparationApprovalId(),
                contract.preparationSessionId(),
                contract.snapshotId(),
                consent.requestKey(),
                contract.scopeHash(),
                safety.write(contract),
                hash(token),
                "Read-only inspection permission recorded. No application-changing action is authorized.");
        event(id, "AUTHORIZED");
        TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {
                    public void afterCommit() {
                        boolean dispatched =
                                Boolean.TRUE.equals(
                                        dispatchTransactions.execute(
                                                tx -> {
                                                    boolean changed =
                                                            jdbc.update(
                                                                            "update provider_form_inspections set state='DISPATCHED' where id=? and state='AUTHORIZED'",
                                                                            id)
                                                                    == 1;
                                                    if (changed) {
                                                        event(id, "DISPATCHED");
                                                    }
                                                    return changed;
                                                }));
                        if (dispatched) {
                            try {
                                launcher.launch(app, id, token);
                            } catch (RuntimeException failure) {
                                dispatchTransactions.executeWithoutResult(
                                        tx -> workerExited(app, id));
                            }
                        }
                    }
                });
        return view(app, operationId);
    }

    @org.springframework.beans.factory.annotation.Autowired
    private com.chengukargbo.careeros.humanreview.SupervisedBrowserSessionService browsers;

    public com.chengukargbo.careeros.humanreview.SupervisedBrowserSessionService.InspectionReview
            retainReview(Long app, UUID id, Claim request) {
        applications
                .lockForMaterialSelectionById(app)
                .orElseThrow(() -> error("Application not found."));
        var row = inspection(app, id, true);
        token(row, request.claimToken());
        if (!"RUNNING".equals(row.get("state"))
                || !timestamp(row, "expires_at").isAfter(OffsetDateTime.now())) {
            throw error("Inspection is not available for retained review.");
        }
        return browsers.createInspection(
                app, ((Number) row.get("preparation_session_id")).longValue(), id.toString());
    }

    @Transactional(readOnly = true)
    public boolean reviewAlive(Long app, UUID id) {
        return Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "select exists(select 1 from application_human_review_tasks t join supervised_browser_sessions s on s.id=t.supervised_browser_session_id join provider_form_inspections i on i.application_id=t.application_id where i.id=? and i.application_id=? and i.state='RUNNING' and t.external_control_id=? and t.state='IN_PROGRESS' and s.ended_at is null and s.last_seen_at>now()-interval '2 minutes')",
                        Boolean.class,
                        id,
                        app,
                        "CAREEROS_READ_ONLY_INSPECTION:" + id));
    }

    public Contract claim(Long app, UUID id, Claim request) {
        applications
                .lockForMaterialSelectionById(app)
                .orElseThrow(() -> error("Application not found."));
        var row = inspection(app, id, true);
        token(row, request.claimToken());
        if (!"DISPATCHED".equals(row.get("state"))
                || !timestamp(row, "expires_at").isAfter(OffsetDateTime.now())) {
            throw error("Inspection authority is expired or already claimed.");
        }
        var op = safety.operation(app, (UUID) row.get("provider_upload_operation_id"), false);
        var current = contract(app, op, id);
        if (!current.scopeHash().equals(row.get("scope_hash"))) {
            throw error("The approved inspection scope changed before browser contact.");
        }
        jdbc.update(
                "update provider_form_inspections set state='RUNNING',claimed_at=now() where id=?",
                id);
        event(id, "RUNNING");
        return safety.read(row.get("contract_json").toString(), Contract.class);
    }

    public View complete(Long app, UUID id, Result result) {
        var row = inspection(app, id, true);
        token(row, result.claimToken());
        UUID operationId = (UUID) row.get("provider_upload_operation_id");
        String resultHash = hash(safety.write(result));
        if (row.get("result_hash") != null) {
            if (!resultHash.equals(row.get("result_hash"))) {
                throw error("The original inspection result cannot be replaced.");
            }
            return view(app, operationId);
        }
        if (!"RUNNING".equals(row.get("state"))) {
            throw error("Inspection was not claimed.");
        }
        if (result.applicationChangingActionAttempted()) {
            throw error("Read-only inspection cannot record application-changing actions.");
        }
        var frozen = safety.read(row.get("contract_json").toString(), Contract.class);
        validateObservation(frozen, result.observation());
        if (result.diagnostics() == null || result.diagnostics().size() > 64) {
            throw error("Inspection diagnostic bound exceeded.");
        }
        var diagnostics = new ArrayList<Diagnostic>();
        if (result.observation() != null) {
            boolean unavailable =
                    result.observation().questions().stream()
                                    .anyMatch(
                                            q ->
                                                    (q.required()
                                                                    || frozen.restoredExternalIds()
                                                                            .contains(
                                                                                    q
                                                                                            .externalQuestionId()))
                                                            && q.availability() != null
                                                            && q.availability()
                                                                    != ObservationDtos.Availability
                                                                            .AVAILABLE)
                            || result.observation().materialRequirements().stream()
                                    .anyMatch(
                                            m ->
                                                    (m.required()
                                                                    || frozen.documents().stream()
                                                                            .anyMatch(
                                                                                    d ->
                                                                                            d.externalId()
                                                                                                    .equals(
                                                                                                            m
                                                                                                                    .externalFieldId())))
                                                            && m.availability() != null
                                                            && m.availability()
                                                                    != ObservationDtos.Availability
                                                                            .AVAILABLE);
            if (unavailable) {
                diagnostics.add(
                        new Diagnostic(
                                1,
                                Stage.COMPATIBILITY_VALIDATION,
                                Category.QUESTION_NOT_OBSERVABLE,
                                null,
                                ItemKind.FORM,
                                null,
                                Control.UNKNOWN,
                                Control.UNKNOWN,
                                null,
                                null,
                                null,
                                null,
                                null,
                                null,
                                true,
                                true,
                                true,
                                null,
                                List.of()));
            }
            for (var diagnostic : ProviderFormComparison.compare(frozen, result.observation())) {
                if (diagnostics.size() < 62) {
                    diagnostics.add(diagnostic);
                }
            }
        }
        if (result.observation() != null && !result.submissionCapabilitySupported()) {
            diagnostics.add(
                    new Diagnostic(
                            1,
                            Stage.FORM_INSPECTION,
                            Category.SUBMISSION_CAPABILITY_UNAVAILABLE,
                            null,
                            ItemKind.FORM,
                            null,
                            Control.UNKNOWN,
                            Control.UNKNOWN,
                            null,
                            null,
                            null,
                            null,
                            null,
                            null,
                            true,
                            true,
                            true,
                            null,
                            List.of()));
        }
        for (var diagnostic : result.diagnostics()) {
            if (diagnostics.size() < 64 && !diagnostics.contains(diagnostic)) {
                diagnostics.add(diagnostic);
            }
        }
        boolean environment =
                diagnostics.stream()
                        .anyMatch(
                                d ->
                                        Set.of(
                                                                Category.FORM_DESTINATION_CHANGED,
                                                                Category
                                                                        .PROVIDER_CHALLENGE_REQUIRED,
                                                                Category.SESSION_EXPIRED,
                                                                Category.PROVIDER_FORM_UNAVAILABLE,
                                                                Category.INSPECTION_TIMEOUT,
                                                                Category
                                                                        .SUBMISSION_CAPABILITY_UNAVAILABLE,
                                                                Category
                                                                        .UNKNOWN_FORM_INCOMPATIBILITY,
                                                                Category.REQUIREDNESS_UNDETERMINED,
                                                                Category.QUESTION_NOT_OBSERVABLE,
                                                                Category.INSPECTION_REQUEST_BLOCKED,
                                                                Category
                                                                        .INSPECTION_HYDRATION_INCOMPLETE,
                                                                Category
                                                                        .INSPECTION_PROVIDER_CHALLENGE,
                                                                Category
                                                                        .INSPECTION_EXTRACTION_FAILED,
                                                                Category
                                                                        .INSPECTION_NAVIGATION_BLOCKED,
                                                                Category.INSPECTION_UNKNOWN_FAILURE)
                                                        .contains(d.category())
                                                && d.material());
        if ((result.observation() == null || !result.submissionCapabilitySupported())
                && diagnostics.isEmpty()) {
            throw error("An incomplete form observation cannot assert compatibility.");
        }
        String state =
                environment || result.observation() == null
                        ? "BLOCKED"
                        : diagnostics.stream().anyMatch(Diagnostic::material)
                                ? "CHANGES_REQUIRED"
                                : "COMPATIBLE";
        String message =
                state.equals("COMPATIBLE")
                        ? "The current employer form matches the approved structural requirements. No answers, documents, draft, or submission were changed."
                        : diagnostics.isEmpty()
                                ? "CareerOS couldn't verify the employer's form. Your application is saved."
                                : applicantMessage(
                                        diagnostics.stream()
                                                .filter(Diagnostic::material)
                                                .findFirst()
                                                .orElse(diagnostics.getFirst()));
        safety.record(
                app,
                operationId,
                ((Number) row.get("preparation_session_id")).longValue(),
                null,
                id,
                diagnostics);
        jdbc.update(
                "update provider_form_inspections set state=?,completed_at=now(),observation_json=?,result_hash=?,safe_message=? where id=?",
                state,
                result.observation() == null ? null : safety.write(result.observation()),
                resultHash,
                message,
                id);
        event(id, state);
        return view(app, operationId);
    }

    public void workerExited(Long app, UUID id) {
        for (var row :
                jdbc.queryForList(
                        "select s.opaque_id from supervised_browser_sessions s join application_human_review_tasks t on t.supervised_browser_session_id=s.id where s.application_id=? and t.external_control_id=? and s.ended_at is null",
                        app,
                        "CAREEROS_READ_ONLY_INSPECTION:" + id)) {
            browsers.terminal(
                    row.get("opaque_id").toString(),
                    "FAILED",
                    "INSPECTION_WORKER_EXITED",
                    "Read-only inspection browser closed unexpectedly");
        }
        if (jdbc.update(
                        "update provider_form_inspections set state='FAILED',completed_at=now(),safe_message=? where application_id=? and id=? and state in ('AUTHORIZED','DISPATCHED','RUNNING')",
                        "CareerOS couldn't complete the employer form inspection. Your application is saved; no execution permission was renewed.",
                        app,
                        id)
                > 0) {
            event(id, "FAILED");
        }
    }

    public View acknowledgeRecovery(Long app, UUID operationId, Acknowledge acknowledgment) {
        applications
                .lockForMaterialSelectionById(app)
                .orElseThrow(() -> error("Application not found."));
        var op = safety.operation(app, operationId, true);
        if (acknowledgment == null || !acknowledgment.acknowledged()) {
            throw error("Safe recovery requires your explicit acknowledgment.");
        }
        if (resolved(operationId)) {
            return view(app, operationId);
        }
        if (!contract(app, op, null).scopeHash().equals(acknowledgment.expectedScopeHash())
                || !safety.safeBeforeChange(app, operationId)) {
            throw error(
                    "The execution evidence does not establish safe recovery. The earlier outcome remains uncertain.");
        }
        if (acknowledgment.inspectionId() != null) {
            var observation = inspection(app, acknowledgment.inspectionId(), false);
            if (!operationId.equals(observation.get("provider_upload_operation_id"))) {
                throw error("The inspection belongs to another operation.");
            }
        }
        var terminal =
                jdbc.queryForMap(
                        "select e.safe_failure_classification,a.id as attempt_id from preparation_execution_attempts a join preparation_execution_attempt_events e on e.attempt_id=a.id join provider_execution_safety_declarations d on d.attempt_id=a.id where d.operation_id=? and e.event_type in ('FAILED_LOCAL','FAILED_AFTER_CONTACT')",
                        operationId);
        var evidence =
                Map.of(
                        "schemaVersion",
                        1,
                        "attemptId",
                        terminal.get("attempt_id"),
                        "safetyProtocol",
                        SAFETY_PROTOCOL,
                        "changingBoundaryCrossed",
                        false,
                        "materialAuthorityPresent",
                        false,
                        "submissionAuthorityPresent",
                        false);
        jdbc.update(
                "insert into provider_upload_recovery_resolutions(operation_id,inspection_id,original_state,original_scope_hash,original_failure_classification,classification,evidence_json) values(?,?,?,?,?,'VERIFIED_BEFORE_APPLICATION_CHANGE',?)",
                operationId,
                acknowledgment.inspectionId(),
                op.get("state"),
                op.get("scope_hash"),
                terminal.get("safe_failure_classification"),
                safety.write(evidence));
        jdbc.update(
                "update provider_upload_operations set state='RECONCILED_NO_APPLICATION_CHANGE',safe_message=?,updated_at=now() where id=?",
                "The prior attempt was reconciled before application-changing actions. A new execution requires fresh review and authorization.",
                operationId);
        if (op.get("application_execution_operation_id") != null) {
            jdbc.update(
                    "update application_execution_operations set state='RECONCILED_NO_APPLICATION_CHANGE',safe_message=?,updated_at=now() where id=?",
                    "The prior attempt was reconciled before application-changing actions. Original permission is not reusable.",
                    op.get("application_execution_operation_id"));
            jdbc.update(
                    "insert into application_execution_events(operation_id,stage,safe_message) values(?,'RECONCILED_NO_APPLICATION_CHANGE',?)",
                    op.get("application_execution_operation_id"),
                    "Applicant acknowledged verified recovery before application-changing actions.");
        }
        return view(app, operationId);
    }

    public View reviewChanges(Long app, UUID operationId, Acknowledge acknowledgment) {
        applications
                .lockForMaterialSelectionById(app)
                .orElseThrow(() -> error("Application not found."));
        var op = safety.operation(app, operationId, true);
        if (!acknowledgment.acknowledged() || acknowledgment.inspectionId() == null) {
            throw error("Reviewing updated preparation requires explicit acknowledgment.");
        }
        var row = inspection(app, acknowledgment.inspectionId(), true);
        if (!operationId.equals(row.get("provider_upload_operation_id"))) {
            throw error("Inspection lineage does not match.");
        }
        if ("ADOPTED".equals(row.get("state"))) {
            return view(app, operationId);
        }
        if (!resolved(operationId) && !"CHANGES_REQUIRED".equals(row.get("state"))) {
            throw error(
                    "The previous outcome remains uncertain. Only verified changed requirements can start local review.");
        }
        if (!Set.of("COMPATIBLE", "CHANGES_REQUIRED").contains(row.get("state"))
                || !fresh(row)
                || !contract(app, op, null).scopeHash().equals(acknowledgment.expectedScopeHash())
                || !acknowledgment.expectedScopeHash().equals(row.get("scope_hash"))) {
            throw error(
                    "The inspection or application scope changed. Inspect the current form before updating preparation.");
        }
        var response = preparation.retry(app);
        var session = sessions.findByIdAndApplicationId(response.session().id(), app).orElseThrow();
        session.beginOpening();
        session.beginCollectingQuestions();
        var snapshot =
                observations.reconcile(
                        app,
                        session,
                        safety.read(
                                row.get("observation_json").toString(),
                                ObservationDtos.SnapshotInput.class));
        session.waitForUser(snapshot.fingerprint());
        sessions.saveAndFlush(session);
        jdbc.update(
                "update provider_form_inspections set state='ADOPTED',adopted_snapshot_id=? where id=?",
                snapshot.id(),
                row.get("id"));
        event((UUID) row.get("id"), "ADOPTED");
        return view(app, operationId);
    }

    private Contract contract(Long app, Map<String, Object> op, UUID inspectionId) {
        var application =
                applications.findById(app).orElseThrow(() -> error("Application not found."));
        if (application.getStatus() != ApplicationStatus.SAVED
                || application.getApplicationDate() != null) {
            throw error("This application is not available for inspection.");
        }
        locks.requireLiveInteraction(app);
        var approval =
                approvals
                        .findById(((Number) op.get("preparation_approval_id")).longValue())
                        .orElseThrow();
        if (!approval.getApplication().getId().equals(app)) {
            throw error("Inspection approval ownership changed.");
        }
        var target = approval.getSession().getFormTarget();
        var scope =
                safety.read(
                        op.get("scope_json").toString(),
                        ProviderUploadReadinessService.Assessment.class);
        var policy =
                providers.require(
                        scope.provider(),
                        target.getNormalizedFormUrl(),
                        target.getExternalFormKey());
        var job = application.getJobOpportunity();
        String currentUrl =
                job.getNormalizedApplicationUrl() != null
                        ? job.getNormalizedApplicationUrl()
                        : job.getApplicationUrl();
        providers.require(scope.provider(), currentUrl, target.getExternalFormKey());
        if (job.getCompany() == null
                || !Objects.equals(scope.employer(), job.getCompany().getName())) {
            throw error(
                    "The employer identity changed. Review the application before inspecting the provider.");
        }
        var questions = observations.snapshotQuestions(app, approval.getSnapshot().getId());
        var restored =
                approval.getItems().stream()
                        .filter(
                                i ->
                                        i.getItemKind().equals("QUESTION")
                                                && i.getApprovedValue() != null)
                        .map(PreparationApprovalItem::getExternalId)
                        .toList();
        var documents = new ArrayList<ExpectedDocument>();
        for (var item :
                approval.getItems().stream()
                        .filter(i -> i.getItemKind().equals("UPLOAD") && i.getMaterialId() != null)
                        .toList()) {
            var material =
                    jdbc.queryForMap(
                            "select mime_type,original_filename,content_sha256 from career_materials where id=?",
                            item.getMaterialId());
            String name =
                    Objects.toString(
                            item.getMaterialOriginalFilename(),
                            material.get("original_filename").toString());
            String extension =
                    name.contains(".")
                            ? name.substring(name.lastIndexOf('.')).toLowerCase(Locale.ROOT)
                            : "";
            documents.add(
                    new ExpectedDocument(
                            item.getExternalId(),
                            item.getMaterialType(),
                            material.get("mime_type").toString(),
                            extension,
                            item.isRequired()));
        }
        var canonical =
                jdbc.queryForMap(
                        "select row_to_json(a)::text as app_json,row_to_json(j)::text as job_json from applications a join job_opportunities j on j.id=a.job_opportunity_id where a.id=?",
                        app);
        String materialState =
                jdbc.queryForObject(
                        "select coalesce(string_agg(row_to_json(m)::text,'' order by m.id),'') from career_materials m where m.id in(select material_id from preparation_approval_items where approval_id=? and material_id is not null)",
                        String.class,
                        approval.getId());
        String latest =
                jdbc.queryForObject(
                        "select coalesce((select snapshot_fingerprint from form_observation_snapshots where form_target_id=? order by sequence_number desc limit 1),'')",
                        String.class,
                        target.getId());
        String scopeHash =
                hash(
                        INSPECTION_POLICY
                                + "|"
                                + latest
                                + "|"
                                + op.get("scope_hash")
                                + "|"
                                + approval.getPlanHash()
                                + "|"
                                + target.getNormalizedFormUrl()
                                + "|"
                                + target.getExternalFormKey()
                                + "|"
                                + canonical.get("app_json")
                                + "|"
                                + canonical.get("job_json")
                                + "|"
                                + materialState);
        return new Contract(
                inspectionId,
                app,
                (UUID) op.get("id"),
                approval.getId(),
                approval.getSession().getId(),
                approval.getSnapshot().getId(),
                scopeHash,
                scope.provider(),
                new ObservationDtos.FormIdentityInput(
                        target.getNormalizedFormUrl(),
                        target.getExternalRequisitionId(),
                        target.getExternalFormKey()),
                questions,
                List.copyOf(documents),
                restored,
                INSPECTION_POLICY,
                policy.safetyContractVersion(),
                45000,
                true,
                false,
                false,
                false,
                false);
    }

    private boolean eligibleForInspection(Long app, Map<String, Object> op) {
        return Set.of("FAILED", "INDETERMINATE", "RECONCILED_NO_APPLICATION_CHANGE")
                        .contains(op.get("state"))
                && !workers.hasLiveWorker(app)
                && !Boolean.TRUE.equals(
                        jdbc.queryForObject(
                                "select exists(select 1 from supervised_browser_sessions where application_id=? and state not in ('ENDED','FAILED','CANCELLED')) or exists(select 1 from provider_upload_operations where application_id=? and state in ('AUTHORIZED','DISPATCHED','RUNNING','UPLOAD_ATTEMPTED'))",
                                Boolean.class,
                                app,
                                app));
    }

    private boolean resolved(UUID operationId) {
        return Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "select exists(select 1 from provider_upload_recovery_resolutions where operation_id=?) or exists(select 1 from historical_reconciliation_events h where h.operation_id=? and h.id=(select x.id from historical_reconciliation_events x where x.operation_id=h.operation_id order by x.created_at desc,x.id desc limit 1) and h.confirmed_outcome='VERIFIED_NO_APPLICATION_CHANGING_EFFECT')",
                        Boolean.class,
                        operationId,
                        operationId));
    }

    private boolean fresh(Map<String, Object> row) {
        return timestamp(row, "expires_at").isAfter(OffsetDateTime.now())
                && row.get("observation_json") != null;
    }

    private void expireIdle(Long app) {
        if (!workers.hasLiveWorker(app)) {
            jdbc.update(
                    "update provider_form_inspections set state='FAILED',completed_at=now(),safe_message='The read-only inspection expired. No execution permission was renewed.' where application_id=? and expires_at<=now() and state in ('AUTHORIZED','DISPATCHED','RUNNING')",
                    app);
        }
    }

    private Map<String, Object> inspection(Long app, UUID id, boolean lock) {
        var rows =
                jdbc.queryForList(
                        "select * from provider_form_inspections where application_id=? and id=?"
                                + (lock ? " for update" : ""),
                        app,
                        id);
        if (rows.isEmpty()) {
            throw error("Inspection does not belong to this application.");
        }
        return rows.getFirst();
    }

    private void token(Map<String, Object> row, String token) {
        if (token == null
                || !token.matches("[0-9a-f]{64}")
                || !MessageDigestEqual(hash(token), row.get("claim_token_hash").toString())) {
            throw error("Inspection worker ownership is unavailable.");
        }
    }

    private boolean MessageDigestEqual(String a, String b) {
        return java.security.MessageDigest.isEqual(
                a.getBytes(java.nio.charset.StandardCharsets.US_ASCII),
                b.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
    }

    private static OffsetDateTime timestamp(Map<String, Object> row, String name) {
        Object value = row.get(name);
        return value == null
                ? null
                : ((java.sql.Timestamp) value).toInstant().atOffset(ZoneOffset.UTC);
    }

    private void event(UUID id, String state) {
        jdbc.update(
                "insert into provider_form_inspection_events(inspection_id,state) values(?,?)",
                id,
                state);
    }

    private void validateObservation(Contract contract, ObservationDtos.SnapshotInput observation) {
        if (observation == null) {
            return;
        }
        if (observation.identity() == null
                || !Objects.equals(observation.identity(), contract.identity())
                || observation.customContract() != null) {
            throw error("Inspection form identity or contract changed.");
        }
        if (observation.questions() == null
                || observation.questions().size() > 200
                || observation.materialRequirements() == null
                || observation.materialRequirements().size() > 32) {
            throw error("Inspection structural bounds exceeded.");
        }
        var identities = new HashSet<String>();
        for (var q : observation.questions()) {
            if (q != null && q.context() != null) {
                try {
                    q.context().validate();
                    if (!q.context().provider().equals(contract.provider())) {
                        throw new IllegalArgumentException("Question provider context changed");
                    }
                    if ("ASHBY".equals(contract.provider())
                            && !q.context()
                                    .jobKey()
                                    .equals(
                                            java.net
                                                    .URI
                                                    .create(contract.identity().normalizedFormUrl())
                                                    .getPath()
                                                    .replaceFirst("^/", "")
                                                    .replaceFirst("/application/?$", ""))) {
                        throw new IllegalArgumentException("Question employer/job context changed");
                    }
                    if (!q.context().canonicalIdentity().equals(q.externalQuestionId())) {
                        throw new IllegalArgumentException(
                                "Question identity does not match source context");
                    }
                } catch (IllegalArgumentException e) {
                    throw error(e.getMessage());
                }
            }
            if (q != null
                    && q.externalQuestionId() != null
                    && q.externalQuestionId().startsWith("survey:")
                    && q.context() == null) {
                throw error("Survey provenance is required");
            }
            if (q == null
                    || q.answerType() == null
                    || !bounded(q.externalQuestionId(), 200)
                    || !bounded(q.questionText(), 1000)
                    || !identities.add(q.externalQuestionId())
                    || q.options() == null
                    || q.options().size() > 200
                    || !"application".equals(q.pageKey())) {
                throw error("Inspection question schema is invalid.");
            }
            var options = new HashSet<String>();
            for (var option : q.options()) {
                if (option == null
                        || !bounded(option.externalOptionId(), 200)
                        || (option.value() == null || option.value().length() > 2000)
                        || !bounded(option.label(), 2000)
                        || !options.add(option.externalOptionId())) {
                    throw error("Inspection option schema is invalid.");
                }
            }
        }
        for (var m : observation.materialRequirements()) {
            if (m == null
                    || m.materialType() == null
                    || !bounded(m.externalFieldId(), 200)
                    || !bounded(m.label(), 2000)
                    || !identities.add(m.externalFieldId())
                    || (m.acceptTypes() != null && m.acceptTypes().length() > 1000)
                    || !"application".equals(m.pageKey())) {
                throw error("Inspection document schema is invalid.");
            }
        }
        if (safety.write(observation).length() > 262144) {
            throw error("Inspection observation exceeds its bound.");
        }
    }

    private boolean bounded(String value, int limit) {
        return value != null && !value.isBlank() && value.length() <= limit;
    }
}

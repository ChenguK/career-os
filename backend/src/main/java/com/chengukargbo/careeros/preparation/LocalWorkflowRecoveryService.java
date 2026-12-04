package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.materials.MaterialContentVerificationService;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.security.Principal;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

/** Repairs only local derived state. No dependency on a launcher, grant issuer or provider client. */
@Service
public class LocalWorkflowRecoveryService {
    public enum Classification {
        TRANSIENT_LOCAL_FAILURE,
        STALE_DERIVED_STATE,
        INVALID_LOCAL_EXECUTION_PLAN,
        RECOVERABLE_TASK_PROGRESSION,
        CORRUPT_LOCAL_ORCHESTRATION,
        HISTORICAL_EMPLOYER_UNCERTAINTY,
        UNSUPPORTED_PROVIDER_CAPABILITY,
        UNKNOWN_FAILURE
    }

    public enum RecoveryClass {
        A,
        B,
        C
    }

    public record Result(String outcome, boolean escalationRequired) {}

    private record Scope(String tenant, long applicant) {}

    private record Failure(
            Classification classification,
            RecoveryClass risk,
            String invariant,
            String strategy,
            Long task,
            Long session) {}

    private record Claim(
            UUID id,
            String fingerprint,
            String canonical,
            String work,
            Failure failure,
            long projectionVersion) {}

    private static final int STRATEGY_VERSION = 1;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final AtsPreparationPlanService plans;
    private final PreparationApprovalService approvals;
    private final MaterialContentVerificationService materials;

    @org.springframework.beans.factory.annotation.Autowired
    private com.chengukargbo.careeros.writing.ApplicationCoverLetterSelectionService coverLetters;

    private final org.springframework.beans.factory.ObjectProvider<ApplicationContinuationService>
            continuation;
    private static final org.slf4j.Logger LOG =
            org.slf4j.LoggerFactory.getLogger(LocalWorkflowRecoveryService.class);

    public LocalWorkflowRecoveryService(
            JdbcTemplate jdbc,
            PlatformTransactionManager manager,
            AtsPreparationPlanService plans,
            PreparationApprovalService approvals,
            MaterialContentVerificationService materials,
            org.springframework.beans.factory.ObjectProvider<ApplicationContinuationService>
                    continuation) {
        this.jdbc = jdbc;
        this.tx = new TransactionTemplate(manager);
        this.tx.setPropagationBehavior(
                org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.plans = plans;
        this.approvals = approvals;
        this.materials = materials;
        this.continuation = continuation;
    }

    /** A routine read can repair only a positively detected local inconsistency, never mere incompleteness. */
    public Result check(Principal principal, Long app) {
        if (principal == null) {
            return new Result("OWNERSHIP_UNAVAILABLE", false);
        }
        Scope scope = scope(principal.getName(), app);
        if (scope == null) {
            return new Result("OWNERSHIP_UNAVAILABLE", false);
        }
        Claim claim;
        try {
            claim = tx.execute(status -> claim(principal.getName(), scope, app));
        } catch (RuntimeException conflict) {
            LOG.warn(
                    "Local recovery assessment stopped: application={}, category=CANONICAL_ASSESSMENT_UNAVAILABLE",
                    app);
            return new Result("ASSESSMENT_STOPPED", true);
        }
        if (claim == null) {
            return detect(app) == null ? new Result("NO_LOCAL_FAILURE", false) : latestResult(app);
        }
        Instant start = Instant.now();
        try {
            return tx.execute(status -> activate(principal.getName(), scope, app, claim, start));
        } catch (RuntimeException failed) {
            tx.executeWithoutResult(
                    status -> {
                        lock(app);
                        finish(claim, "FAILED", "REPAIR_VALIDATION_FAILED", null, true, start);
                    });
            // Never log exception messages, answer values, document paths or response bodies.
            LOG.warn(
                    "Local recovery stopped: classification={}, invariant={}, strategy={}",
                    claim.failure.classification,
                    claim.failure.invariant,
                    claim.failure.strategy);
            return new Result("FAILED", true);
        }
    }

    private Scope scope(String principal, Long app) {
        var rows =
                jdbc.queryForList(
                        "select o.tenant_key,o.applicant_profile_id from local_workflow_owners o join local_workflow_principals p on p.tenant_key=o.tenant_key and p.applicant_profile_id=o.applicant_profile_id where o.application_id=? and p.principal_name=?",
                        app,
                        principal);
        return rows.size() == 1
                ? new Scope(
                        rows.getFirst().get("tenant_key").toString(),
                        ((Number) rows.getFirst().get("applicant_profile_id")).longValue())
                : null;
    }

    private void lock(Long app) {
        jdbc.queryForObject("select id from applications where id=? for update", Long.class, app);
    }

    private Claim claim(String principal, Scope scope, Long app) {
        lock(app);
        if (!scope.equals(scope(principal, app))) {
            throw new IllegalStateException("Ownership changed");
        }
        // Serialize the short assessment budget per verified owner, including correlated apps.
        jdbc.execute(
                (org.springframework.jdbc.core.ConnectionCallback<Void>)
                        connection -> {
                            try (var statement =
                                    connection.prepareStatement(
                                            "select pg_advisory_xact_lock(hashtextextended(?,0))")) {
                                statement.setString(
                                        1,
                                        "LOCAL_RECOVERY:" + scope.tenant + ":" + scope.applicant);
                                statement.execute();
                            }
                            return null;
                        });
        // A crashed claim is never retried automatically, including after a process restart.
        jdbc.update(
                "update local_workflow_recovery_attempts set outcome='CRASH_INTERRUPTED',verification_result='ACTIVATION_NOT_CONFIRMED',escalation_required=true,completed_at=now() where application_id=? and outcome='CLAIMED' and created_at<now()-interval '2 minutes'",
                app);
        if (Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "select exists(select 1 from local_workflow_recovery_attempts where application_id=? and outcome='CLAIMED')",
                        Boolean.class,
                        app))) {
            return null;
        }
        String canonical = canonical(app, scope);
        Failure failure = detect(app);
        if (failure == null) {
            return null;
        }
        long version =
                jdbc
                        .queryForList(
                                "select version_number from local_workflow_projections where application_id=?",
                                app)
                        .stream()
                        .mapToLong(r -> ((Number) r.get("version_number")).longValue())
                        .findFirst()
                        .orElse(0);
        String fingerprint =
                GuardedSelectionPlanningService.hash(
                        List.of(
                                        scope.tenant,
                                        scope.applicant,
                                        app,
                                        Objects.toString(failure.task, "none"),
                                        Objects.toString(failure.session, "none"),
                                        failure.classification,
                                        failure.invariant,
                                        canonical,
                                        STRATEGY_VERSION)
                                .toString());
        if (Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "select exists(select 1 from local_workflow_recovery_attempts where failure_fingerprint=?)",
                        Boolean.class,
                        fingerprint))) {
            return null;
        }
        UUID id = UUID.randomUUID();
        boolean systemic =
                jdbc.queryForObject(
                                "select count(*) from local_workflow_recovery_attempts r join applications a on a.id=r.application_id join job_opportunities j on j.id=a.job_opportunity_id join applications current_app on current_app.id=? join job_opportunities current_job on current_job.id=current_app.job_opportunity_id where r.tenant_key=? and r.applicant_profile_id=? and r.created_at>now()-interval '1 hour' and (a.id=current_app.id or j.id=current_job.id or (j.company_id=current_job.company_id and nullif(j.normalized_application_url,'') is not null and regexp_replace(j.normalized_application_url,'/application/?$','')=regexp_replace(current_job.normalized_application_url,'/application/?$','')) or (j.company_id=current_job.company_id and exists(select 1 from application_form_targets x join application_form_targets y on x.external_form_key=y.external_form_key where x.application_id=a.id and y.application_id=current_app.id and nullif(x.external_form_key,'') is not null)))",
                                Integer.class,
                                app,
                                scope.tenant,
                                scope.applicant)
                        >= 3;
        String stop;
        try {
            stop = systemic ? "RECOVERY_FREQUENCY_LIMIT" : precondition(app, scope, failure);
        } catch (RuntimeException unavailable) {
            stop = "CANONICAL_VERIFICATION_UNAVAILABLE";
        }
        jdbc.update(
                "insert into local_workflow_recovery_attempts(id,application_id,tenant_key,applicant_profile_id,failure_fingerprint,classification,recovery_class,failed_invariant,strategy,strategy_version,before_version,outcome,verification_result,escalation_required) values(?,?,?,?,?,?,?,?,?,?,?, ?,?,?)",
                id,
                app,
                scope.tenant,
                scope.applicant,
                fingerprint,
                failure.classification.name(),
                failure.risk.name(),
                failure.invariant,
                failure.strategy,
                STRATEGY_VERSION,
                canonical,
                stop == null ? "CLAIMED" : "STOPPED",
                stop == null ? "AWAITING_VALIDATION" : stop,
                stop != null);
        jdbc.update(
                "update local_workflow_recovery_attempts set before_local_state=? where id=?",
                localState(app),
                id);
        if (stop != null) {
            jdbc.update(
                    "update local_workflow_recovery_attempts set completed_at=now() where id=?",
                    id);
            return null;
        }
        return new Claim(id, fingerprint, canonical, canonicalWork(app, scope), failure, version);
    }

    private Failure detect(Long app) {
        var projection =
                jdbc.queryForList(
                        "select * from local_workflow_projections where application_id=?", app);
        if (!projection.isEmpty()) {
            if (((Number) projection.getFirst().get("schema_version")).intValue() != 1) {
                return new Failure(
                        Classification.CORRUPT_LOCAL_ORCHESTRATION,
                        RecoveryClass.C,
                        "UNKNOWN_PROJECTION_SCHEMA",
                        "NONE",
                        null,
                        null);
            }
            try {
                var node =
                        new tools.jackson.databind.ObjectMapper()
                                .readTree(projection.getFirst().get("projection_json").toString());
                if (!node.isObject() || !node.path("planHash").isString()) {
                    throw new IllegalArgumentException();
                }
            } catch (RuntimeException invalid) {
                return new Failure(
                        Classification.CORRUPT_LOCAL_ORCHESTRATION,
                        RecoveryClass.C,
                        "UNKNOWN_PROJECTION_STRUCTURE",
                        "NONE",
                        null,
                        null);
            }
        }
        var approval =
                jdbc.queryForList(
                        "select session_id,plan_hash from preparation_approvals where application_id=? order by version_number desc,id desc limit 1",
                        app);
        Long session =
                approval.isEmpty()
                        ? null
                        : ((Number) approval.getFirst().get("session_id")).longValue();
        var tasks =
                jdbc.queryForList(
                        "select id,preparation_session_id,compact_status from application_human_review_tasks where application_id=? and state='PENDING' and category='VERIFY_REQUIRED_MATERIAL' and external_control_id='CAREEROS_PROVIDER_UPLOAD_AUTHORITY' order by id",
                        app);
        if (tasks.size() > 1) {
            return new Failure(
                    Classification.CORRUPT_LOCAL_ORCHESTRATION,
                    RecoveryClass.C,
                    "AMBIGUOUS_LOCAL_TASK_CHAIN",
                    "NONE",
                    null,
                    session);
        }
        // A refresh cannot repair an invalid canonical task reference. Only that proven minimum
        // local transition is included with the staged projection, in one atomic repair.
        if (tasks.size() == 1) {
            var task = tasks.getFirst();
            Long id = ((Number) task.get("id")).longValue();
            if (!Objects.equals(task.get("preparation_session_id"), session) && session != null) {
                return new Failure(
                        Classification.CORRUPT_LOCAL_ORCHESTRATION,
                        RecoveryClass.B,
                        "INVALID_LOCAL_CONTINUATION_POINTER",
                        "REBIND_LOCAL_TASK",
                        id,
                        session);
            }
            if (!"REVIEW".equals(task.get("compact_status"))) {
                return new Failure(
                        Classification.RECOVERABLE_TASK_PROGRESSION,
                        RecoveryClass.A,
                        "LOCAL_TASK_PROJECTION_MISMATCH",
                        "RECALCULATE_TASK_PROJECTION",
                        id,
                        session);
            }
        }
        if (projection.isEmpty()) {
            return null;
        }
        var row = projection.getFirst();
        if (((Number) row.get("schema_version")).intValue() != 1) {
            return new Failure(
                    Classification.CORRUPT_LOCAL_ORCHESTRATION,
                    RecoveryClass.C,
                    "UNKNOWN_PROJECTION_SCHEMA",
                    "NONE",
                    null,
                    session);
        }
        try {
            var json =
                    new tools.jackson.databind.ObjectMapper()
                            .readTree(row.get("projection_json").toString());
            if (!json.isObject()) {
                throw new IllegalArgumentException();
            }
            if (!approval.isEmpty()
                    && !Objects.equals(
                            json.path("planHash").asText(), approval.getFirst().get("plan_hash"))) {
                return new Failure(
                        Classification.INVALID_LOCAL_EXECUTION_PLAN,
                        RecoveryClass.A,
                        "STALE_INERT_PLAN_PREVIEW",
                        "REBUILD_INERT_PLAN_PREVIEW",
                        null,
                        session);
            }
        } catch (RuntimeException bad) {
            return new Failure(
                    Classification.CORRUPT_LOCAL_ORCHESTRATION,
                    RecoveryClass.C,
                    "UNKNOWN_PROJECTION_STRUCTURE",
                    "NONE",
                    null,
                    session);
        }
        Scope owner = owner(app);
        if (!Objects.equals(row.get("canonical_version"), canonical(app, owner))) {
            return new Failure(
                    Classification.STALE_DERIVED_STATE,
                    RecoveryClass.A,
                    "STALE_CONTINUATION_PROJECTION",
                    "REFRESH_READINESS",
                    null,
                    session);
        }
        return null;
    }

    private Scope owner(Long app) {
        var row =
                jdbc.queryForMap(
                        "select tenant_key,applicant_profile_id from local_workflow_owners where application_id=?",
                        app);
        return new Scope(
                row.get("tenant_key").toString(),
                ((Number) row.get("applicant_profile_id")).longValue());
    }

    private String precondition(Long app, Scope scope, Failure failure) {
        if (failure.task != null
                && Boolean.TRUE.equals(
                        jdbc.queryForObject(
                                "select exists(select 1 from application_human_review_tasks t join application_preparation_sessions s on s.id=t.preparation_session_id where t.id=? and s.application_id<>?)",
                                Boolean.class,
                                failure.task,
                                app))) {
            return "LOCAL_POINTER_OWNERSHIP_MISMATCH";
        }
        if (failure.risk == RecoveryClass.C) {
            return "UNSUPPORTED_LOCAL_REPAIR";
        }
        if (failure.risk == RecoveryClass.B
                && Boolean.TRUE.equals(
                        jdbc.queryForObject(
                                "select exists(select 1 from provider_upload_operations where application_id=?) or exists(select 1 from application_execution_operations where application_id=?) or exists(select 1 from preparation_execution_authorizations where application_id=?)",
                                Boolean.class,
                                app,
                                app,
                                app))) {
            return "LOCAL_TASK_HAS_EXECUTION_LINEAGE";
        }
        if (Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "select exists(select 1 from application_execution_operations where application_id=? and state not in ('CONFIRMED','FAILED','INDETERMINATE','CHANGES_REQUIRED','REVOKED','RECONCILED_NO_APPLICATION_CHANGE')) or exists(select 1 from provider_upload_operations where application_id=? and state in ('AUTHORIZED','DISPATCHED','RUNNING','UPLOAD_ATTEMPTED')) or exists(select 1 from preparation_execution_attempts a where application_id=? and not exists(select 1 from preparation_execution_attempt_events e where e.attempt_id=a.id and e.event_type in ('COMPLETED','FAILED_BEFORE_PROVIDER','FAILED_AFTER_PROVIDER','FAILED_BEFORE_MUTATION','FAILED_AFTER_MUTATION')))",
                        Boolean.class,
                        app,
                        app,
                        app))) {
            return "ACTIVE_EXECUTION";
        }
        if (Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "select exists(select 1 from provider_form_inspections where application_id=? and state in ('AUTHORIZED','DISPATCHED','RUNNING'))",
                        Boolean.class,
                        app))) {
            return "ACTIVE_FORM_INSPECTION";
        }
        // Local recovery must never renew or reinterpret an existing expired/consumed grant.
        if (Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "select exists(select 1 from preparation_execution_authorizations where application_id=? and (begun_at is not null or expires_at<now()) and not legacy_authorization)",
                        Boolean.class,
                        app))) {
            return "EXISTING_EXECUTION_PERMISSION";
        }
        var approval =
                jdbc.queryForList(
                        "select id,session_id,snapshot_id from preparation_approvals where application_id=? order by version_number desc,id desc limit 1",
                        app);
        if (approval.isEmpty()) {
            return "CANONICAL_APPROVAL_UNAVAILABLE";
        }
        var item = approval.getFirst();
        if (!Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "select exists(select 1 from application_preparation_sessions s join form_observation_snapshots f on f.id=? and f.preparation_session_id=s.id join application_form_targets t on t.id=s.form_target_id where s.id=? and s.application_id=? and t.application_id=?)",
                        Boolean.class,
                        item.get("snapshot_id"),
                        item.get("session_id"),
                        app,
                        app))) {
            return "CANONICAL_REFERENCE_MISMATCH";
        }
        if (approvals.status(app).integrity() != PreparationApprovalDtos.Integrity.MATCHING) {
            return "CHANGED_APPROVED_SCOPE";
        }
        for (var document :
                jdbc.queryForList(
                        "select distinct m.*,i.material_sha256 as approved_sha256,i.material_storage_key as approved_storage_key,i.material_file_size as approved_file_size from career_materials m join preparation_approval_items i on i.material_id=m.id where i.approval_id=? and i.item_kind='UPLOAD'",
                        item.get("id"))) {
            if (((Number) document.get("applicant_profile_id")).longValue() != scope.applicant) {
                return "MATERIAL_OWNERSHIP_MISMATCH";
            }
            Long id = ((Number) document.get("id")).longValue();
            if (!Objects.equals(document.get("content_sha256"), document.get("approved_sha256"))
                    || !Objects.equals(
                            document.get("storage_key"), document.get("approved_storage_key"))
                    || !Objects.equals(
                            document.get("file_size"), document.get("approved_file_size"))) {
                return "APPROVED_DOCUMENT_CHANGED";
            }
            if ("RESUME".equals(document.get("material_type"))
                    && !Objects.equals(
                            id,
                            jdbc.queryForObject(
                                    "select resume_material_id from applications where id=?",
                                    Long.class,
                                    app))) {
                return "SELECTED_RESUME_CHANGED";
            }
            if ("COVER_LETTER".equals(document.get("material_type"))) {
                var selected =
                        coverLetters.current(
                                app,
                                null,
                                Math.max(1L, ((Number) document.get("file_size")).longValue()));
                if (!selected.ready() || !Objects.equals(selected.materialId(), id)) {
                    return "SELECTED_COVER_LETTER_CHANGED";
                }
            }
            var expected =
                    new MaterialContentVerificationService.Expected(
                            ((Number) document.get("id")).longValue(),
                            Objects.toString(document.get("storage_key")),
                            ((Number) document.get("file_size")).longValue(),
                            Objects.toString(document.get("content_sha256"), null));
            if (!materials.verify(expected).verified()) {
                return "DOCUMENT_INTEGRITY_UNAVAILABLE";
            }
        }
        return null;
    }

    private Result activate(String principal, Scope scope, Long app, Claim claim, Instant start) {
        lock(app);
        lockCanonical(app, scope);
        if (!scope.equals(scope(principal, app))
                || !claim.canonical.equals(canonical(app, scope))) {
            throw new IllegalStateException("Canonical version changed");
        }
        if (precondition(app, scope, claim.failure) != null) {
            throw new IllegalStateException("Recovery invariant changed");
        }
        var plan = plans.get(app);
        var decision = continuation.getObject().get(app);
        if (!Objects.equals(plan.applicationId(), app)) {
            throw new IllegalStateException("Plan ownership changed");
        }
        // Stage the complete replacement view in memory; do not generate approvals or executable
        // plans.
        var projection = new LinkedHashMap<String, Object>();
        projection.put("planHash", approvals.status(app).approvedPlanHash());
        projection.put("snapshotId", plan.snapshotId());
        projection.put("continuation", decision);
        String payload = json(projection);
        if (claim.failure.task != null) {
            int changed =
                    jdbc.update(
                            "update application_human_review_tasks set preparation_session_id=?,compact_status='REVIEW',updated_at=clock_timestamp() where id=? and application_id=? and state='PENDING' and category='VERIFY_REQUIRED_MATERIAL' and external_control_id='CAREEROS_PROVIDER_UPLOAD_AUTHORITY'",
                            claim.failure.session,
                            claim.failure.task,
                            app);
            if (changed != 1) {
                throw new IllegalStateException("Local task ownership changed");
            }
        }
        String after = canonical(app, scope);
        // Only the allowlisted task's local projection/reference may differ; applicant data cannot.
        if (!canonicalWork(app, scope).equals(claim.work)) {
            throw new IllegalStateException("Applicant work changed");
        }
        int activated =
                jdbc.update(
                        "insert into local_workflow_projections(application_id,task_id,session_id,schema_version,canonical_version,projection_json,version_number) values(?,?,?,1,?,?,1) on conflict(application_id) do update set task_id=excluded.task_id,session_id=excluded.session_id,schema_version=1,canonical_version=excluded.canonical_version,projection_json=excluded.projection_json,version_number=local_workflow_projections.version_number+1,updated_at=clock_timestamp() where local_workflow_projections.version_number=?",
                        app,
                        claim.failure.task,
                        claim.failure.session,
                        after,
                        payload,
                        claim.projectionVersion);
        if (activated != 1) {
            throw new IllegalStateException("Projection version conflict");
        }
        // Re-read the authoritative decision, never the staged preview, before marking success.
        if (precondition(app, scope, claim.failure) != null) {
            throw new IllegalStateException("Post-repair canonical verification unavailable");
        }
        continuation.getObject().get(app);
        if (detect(app) != null) {
            throw new IllegalStateException("Local invariant remains unresolved");
        }
        if (!after.equals(canonical(app, scope))) {
            throw new IllegalStateException("Post-repair verification changed");
        }
        finish(claim, "VERIFIED", "ALL_LOCAL_INVARIANTS_VERIFIED", after, false, start);
        return new Result("VERIFIED", false);
    }

    private String canonical(Long app, Scope scope) {
        String work = canonicalWork(app, scope);
        return GuardedSelectionPlanningService.hash(
                work + digest("application_human_review_tasks", "application_id=" + app));
    }

    private String canonicalWork(Long app, Scope scope) {
        var parts = new ArrayList<String>();
        parts.add(scope.toString());
        for (String table :
                List.of(
                        "applications",
                        "application_questions",
                        "preparation_approvals",
                        "provider_upload_operations",
                        "application_execution_operations",
                        "preparation_execution_authorizations",
                        "material_upload_authorizations",
                        "submission_authorizations",
                        "historical_reconciliation_events")) {
            parts.add(
                    digest(
                            table,
                            table.equals("applications") ? "id=" + app : "application_id=" + app));
        }
        parts.add(
                digest(
                        "preparation_approval_items",
                        "approval_id in(select id from preparation_approvals where application_id="
                                + app
                                + ")"));
        parts.add(
                digest(
                        "career_materials",
                        "id in(select material_id from preparation_approval_items where approval_id in(select id from preparation_approvals where application_id="
                                + app
                                + ")) or id=(select resume_material_id from applications where id="
                                + app
                                + ")"));
        parts.add(
                digest(
                        "form_observation_snapshots",
                        "form_target_id in(select id from application_form_targets where application_id="
                                + app
                                + ")"));
        parts.add(
                digest(
                        "observed_questions",
                        "snapshot_id in(select id from form_observation_snapshots where form_target_id in(select id from application_form_targets where application_id="
                                + app
                                + "))"));
        parts.add(
                digest(
                        "observed_options",
                        "observed_question_id in(select id from observed_questions where snapshot_id in(select id from form_observation_snapshots where form_target_id in(select id from application_form_targets where application_id="
                                + app
                                + ")))"));
        parts.add(digest("application_form_targets", "application_id=" + app));
        parts.add(digest("applicant_profiles", "id=" + scope.applicant));
        parts.add(digest("application_question_answer_history", "application_id=" + app));
        parts.add(digest("submission_attempt_results", "application_id=" + app));
        parts.add(digest("submission_provider_verifications", "application_id=" + app));
        parts.add(digest("material_upload_results", "application_id=" + app));
        parts.add(digest("material_upload_provider_verifications", "application_id=" + app));
        parts.add(digest("preparation_execution_attempts", "application_id=" + app));
        return GuardedSelectionPlanningService.hash(String.join("|", parts));
    }

    private void lockCanonical(Long app, Scope scope) {
        for (String table :
                List.of(
                        "application_questions",
                        "preparation_approvals",
                        "application_form_targets",
                        "provider_upload_operations",
                        "application_execution_operations",
                        "preparation_execution_authorizations",
                        "material_upload_authorizations",
                        "submission_authorizations",
                        "application_human_review_tasks")) {
            jdbc.queryForList("select id from " + table + " where application_id=? for share", app);
        }
        jdbc.queryForList(
                "select id from applicant_profiles where id=? for share", scope.applicant);
        jdbc.queryForList(
                "select id from career_materials where applicant_profile_id=? and (id in(select material_id from preparation_approval_items where approval_id in(select id from preparation_approvals where application_id=?)) or id=(select resume_material_id from applications where id=?)) for share",
                scope.applicant,
                app,
                app);
        jdbc.queryForList(
                "select id from observed_options where observed_question_id in(select id from observed_questions where snapshot_id in(select id from form_observation_snapshots where form_target_id in(select id from application_form_targets where application_id=?))) for share",
                app);
    }

    private String digest(String table, String where) {
        return jdbc.queryForObject(
                "select encode(sha256(convert_to(coalesce(string_agg(to_jsonb(t)::text,'' order by to_jsonb(t)::text),''),'UTF8')),'hex') from "
                        + table
                        + " t where "
                        + where,
                String.class);
    }

    private void finish(
            Claim claim,
            String outcome,
            String verification,
            String after,
            boolean escalation,
            Instant start) {
        Long app =
                jdbc.queryForObject(
                        "select application_id from local_workflow_recovery_attempts where id=?",
                        Long.class,
                        claim.id);
        jdbc.update(
                "update local_workflow_recovery_attempts set after_local_state=? where id=? and outcome='CLAIMED'",
                localState(app),
                claim.id);
        jdbc.update(
                "update local_workflow_recovery_attempts set outcome=?,verification_result=?,after_version=?,escalation_required=?,duration_ms=?,completed_at=clock_timestamp() where id=? and outcome='CLAIMED'",
                outcome,
                verification,
                after,
                escalation,
                Duration.between(start, Instant.now()).toMillis(),
                claim.id);
    }

    private Result latestResult(Long app) {
        var rows =
                jdbc.queryForList(
                        "select outcome,escalation_required from local_workflow_recovery_attempts where application_id=? order by created_at desc,id desc limit 1",
                        app);
        return rows.isEmpty()
                ? new Result("NO_LOCAL_FAILURE", false)
                : new Result(
                        rows.getFirst().get("outcome").toString(),
                        Boolean.TRUE.equals(rows.getFirst().get("escalation_required")));
    }

    private String localState(Long app) {
        return json(
                Map.of(
                        "tasks",
                        jdbc.queryForList(
                                "select id,state,compact_status,preparation_session_id from application_human_review_tasks where application_id=? order by id",
                                app),
                        "projection",
                        jdbc.queryForList(
                                "select schema_version,version_number,task_id,session_id from local_workflow_projections where application_id=?",
                                app)));
    }

    private static String json(Object value) {
        return new tools.jackson.databind.ObjectMapper().writeValueAsString(value);
    }
}

package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.applications.ApplicationRepository;
import com.chengukargbo.careeros.automation.ApplicationAutomationService;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.humanreview.HumanReviewService;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.*;
import org.springframework.web.bind.annotation.*;

import java.time.OffsetDateTime;
import java.util.*;

/** Consent/dispatch coordinator. File transfer and provider evidence use the existing upload ledgers. */
@Service
public class ProviderUploadOperationService {
    @org.springframework.beans.factory.annotation.Autowired
    private PreparationAuthorityService eligibility;

    public record ClaimContext(
            Long executionAuthorizationId,
            Long approvedFieldPlanId,
            String claimProtocol,
            Long workerPid) {
        public ClaimContext(
                Long executionAuthorizationId, Long approvedFieldPlanId, String claimProtocol) {
            this(executionAuthorizationId, approvedFieldPlanId, claimProtocol, null);
        }
    }

    public record Authorize(@NotBlank String expectedScopeHash, @AssertTrue boolean acknowledged) {}

    public record Operation(
            UUID id,
            String state,
            String scopeHash,
            String message,
            OffsetDateTime expiresAt,
            boolean canRetryStart,
            ProviderUploadReadinessService.Assessment scope) {}

    private final JdbcTemplate jdbc;
    private final ApplicationRepository applications;
    private final ProviderUploadReadinessService readiness;
    private final PreparationApprovalRepository approvals;
    private final PreparationApprovalService approvalStatus;
    private final ObservedMaterialRequirementRepository requirements;
    private final MaterialUploadProviderPolicyRegistry providers;
    private final ApplicationAutomationService automation;
    private final SupervisedPreparationContinuationService continuation;
    private final HumanReviewService humans;
    private final com.chengukargbo.careeros.batch.LocalAnswerBatchContinuationService batches;
    private final TransactionTemplate transactions;
    private ApplicationExecutionOperationService applicationExecutions;

    @org.springframework.beans.factory.annotation.Autowired
    void applicationExecutions(
            @org.springframework.context.annotation.Lazy
                    ApplicationExecutionOperationService value) {
        applicationExecutions = value;
    }

    public ProviderUploadOperationService(
            JdbcTemplate jdbc,
            ApplicationRepository applications,
            ProviderUploadReadinessService readiness,
            PreparationApprovalRepository approvals,
            PreparationApprovalService approvalStatus,
            ObservedMaterialRequirementRepository requirements,
            MaterialUploadProviderPolicyRegistry providers,
            ApplicationAutomationService automation,
            SupervisedPreparationContinuationService continuation,
            HumanReviewService humans,
            com.chengukargbo.careeros.batch.LocalAnswerBatchContinuationService batches,
            org.springframework.transaction.PlatformTransactionManager manager) {
        this.jdbc = jdbc;
        this.applications = applications;
        this.readiness = readiness;
        this.approvals = approvals;
        this.approvalStatus = approvalStatus;
        this.requirements = requirements;
        this.providers = providers;
        this.automation = automation;
        this.continuation = continuation;
        this.humans = humans;
        this.batches = batches;
        transactions = new TransactionTemplate(manager);
    }

    /** A fresh scoped preparation, never a retry of the old operation. */
    public Operation prepareSelectedDocuments(
            Long app,
            java.util.List<SupervisedPreparationContinuationService.SelectedDocument> disclosed) {
        if (eligibility != null) {
            eligibility.requireEligible(app);
        }
        humans.reconcileQueue(app);
        var scope = readiness.get(app);
        if (!scope.canAuthorize()) {
            throw error(
                    scope.blockers().stream()
                            .map(ProviderUploadReadinessService.Blocker::message)
                            .collect(java.util.stream.Collectors.joining(" ")));
        }
        // Selected names were checked against the current plan; existing delivery naming may rename
        // the same verified bytes.
        var selected =
                scope.documents().stream()
                        .map(ProviderUploadReadinessService.Document::materialId)
                        .collect(java.util.stream.Collectors.toSet());
        if (!selected.equals(
                disclosed.stream()
                        .map(SupervisedPreparationContinuationService.SelectedDocument::id)
                        .collect(java.util.stream.Collectors.toSet()))) {
            throw error(
                    "The disclosed documents do not match the supported upload scope. Review the selected documents before continuing.");
        }
        return authorize(app, new Authorize(scope.scopeHash(), true));
    }

    // Only a durable pre-interaction failure can be independent of a new document upload.
    // Missing evidence, expired browser state, or an empty current form is never sufficient.
    static String noPriorMutationProven(String alias) {
        return "("
                + alias
                + ".state='INDETERMINATE' and exists(select 1 from provider_upload_operation_reconciliations proof where proof.operation_id="
                + alias
                + ".id and proof.classification='PROVIDER_CONTACT_PREPARATION_CHECK_FAILED_NO_DOCUMENT_AUTHORITY' and proof.evidence_json::jsonb @> '{\"documentInteractionAuthorized\":false,\"submissionAuthorized\":false,\"terminalEvent\":\"FAILED_AFTER_CONTACT\"}'::jsonb) and exists(select 1 from preparation_execution_authorizations old where old.id="
                + alias
                + ".execution_authorization_id and old.expires_at<now()) and exists(select 1 from preparation_execution_attempts a join preparation_execution_attempt_events e on e.attempt_id=a.id where a.execution_authorization_id="
                + alias
                + ".execution_authorization_id and e.event_type='FAILED_AFTER_CONTACT') and not exists(select 1 from preparation_execution_attempts a join preparation_execution_attempt_events e on e.attempt_id=a.id where a.execution_authorization_id="
                + alias
                + ".execution_authorization_id and e.event_type in ('FIELD_INTERACTION_STARTED','PROVIDER_MUTATION_STARTED','MATERIAL_INTERACTION_STARTED','FAILED_AFTER_MUTATION','COMPLETED')) and not exists(select 1 from material_upload_authorizations a where a.provider_upload_operation_id="
                + alias
                + ".id or a.execution_authorization_id="
                + alias
                + ".execution_authorization_id) and not exists(select 1 from historical_reconciliation_events h where h.operation_id="
                + alias
                + ".id))";
    }

    private static String checkpointOperationProven(String operation) {
        return "("
                + noPriorMutationProven(operation)
                + " and not exists(select 1 from field_preparation_results r join approved_field_plan_items item on item.id=r.plan_item_id where item.plan_id="
                + operation
                + ".approved_field_plan_id) and not exists(select 1 from submission_authorizations permission where permission.execution_authorization_id="
                + operation
                + ".execution_authorization_id))";
    }

    /** Local checkpoint recovery only: every earlier operation must prove no interaction. */
    static String preInteractionRetryProven(String session) {
        return "("
                + session
                + ".state='FAILED' and exists(select 1 from provider_upload_operations o join preparation_approvals p on p.id=o.preparation_approval_id where o.application_id="
                + session
                + ".application_id and p.session_id="
                + session
                + ".id and o.id=(select last.id from provider_upload_operations last where last.application_id=o.application_id order by last.created_at desc,last.id desc limit 1) and "
                + checkpointOperationProven("o")
                + ") and not exists(select 1 from provider_upload_operations other where other.application_id="
                + session
                + ".application_id and not "
                + checkpointOperationProven("other")
                + ") and not exists(select 1 from preparation_execution_authorizations a where a.application_id="
                + session
                + ".application_id and a.result='AUTHORIZED' and a.expires_at>now()) and not exists(select 1 from supervised_browser_sessions b where b.application_id="
                + session
                + ".application_id and b.ended_at is null) and not exists(select 1 from submission_attempt_results r where r.application_id="
                + session
                + ".application_id and r.interaction_count>0) and not exists(select 1 from human_finalization_boundaries f where f.application_id="
                + session
                + ".application_id and (f.state in ('USER_CONFIRMED_SUBMITTED','SUBMISSION_UNCERTAIN') or exists(select 1 from human_intervention_events e where e.human_review_task_id=f.human_review_task_id and e.event_type='MANUAL_SUBMISSION_CONSENT'))) and not exists(select 1 from provider_form_inspections i where i.application_id="
                + session
                + ".application_id and i.state in ('AUTHORIZED','DISPATCHED','RUNNING')) and not exists(select 1 from application_execution_operations x where x.application_id="
                + session
                + ".application_id and (x.state in ('AUTHORIZED','PREPARING','FORM_INSPECTED','RESTORING_ANSWERS','UPLOADING_DOCUMENTS','UPLOADS_VERIFIED','FINAL_FORM_VALIDATED','SUBMISSION_INITIATED') or x.submission_initiated_at is not null)))";
    }

    public Operation authorize(Long app, Authorize request) {
        return authorize(app, request, null);
    }

    public Operation authorizeDelegated(Long app, Authorize request, UUID root) {
        applicationExecutions.requireCurrent(app, root);
        return authorize(app, request, root);
    }

    private Operation authorize(Long app, Authorize request, UUID root) {
        return transactions.execute(
                tx -> {
                    if (eligibility != null) {
                        eligibility.requireEligible(app);
                    }
                    applications
                            .lockForMaterialSelectionById(app)
                            .orElseThrow(() -> error("Application not found"));
                    if (!request.acknowledged()) {
                        throw error(
                                "Explicit document upload and approved-answer restoration permission is required.");
                    }
                    if (Boolean.TRUE.equals(
                            jdbc.queryForObject(
                                    "select "
                                            + com.chengukargbo.careeros.reconciliation
                                                    .HistoricalReconciliationService
                                                    .submissionBlock(),
                                    Boolean.class,
                                    app))) {
                        throw error(
                                "Historical evidence confirms submission. Duplicate execution is blocked.");
                    }
                    var same =
                            jdbc.queryForList(
                                    "select * from provider_upload_operations where application_id=? and scope_hash=?",
                                    app,
                                    request.expectedScopeHash());
                    if (!same.isEmpty()) {
                        return view(same.getFirst());
                    } // lost response / repeated gesture never relaunches
                    if (!jdbc.queryForList(
                                    "select o.id from provider_upload_operations o where application_id=? and o.state in ('AUTHORIZED','DISPATCHED','RUNNING','UPLOAD_ATTEMPTED','INDETERMINATE') and "
                                            + com.chengukargbo.careeros.reconciliation
                                                    .HistoricalReconciliationService.unresolved("o")
                                            + " and not "
                                            + noPriorMutationProven("o"),
                                    app)
                            .isEmpty()) {
                        throw error(
                                "An existing upload operation must be reconciled before another can start.");
                    }
                    var scope = root == null ? readiness.get(app) : readiness.getFull(app);
                    if (!scope.canAuthorize()
                            || !Objects.equals(scope.scopeHash(), request.expectedScopeHash())) {
                        throw error(
                                "Upload scope or readiness changed. Refresh and review the documents and destination.");
                    }
                    var approval =
                            approvals
                                    .findById(scope.preparationApprovalId())
                                    .orElseThrow(
                                            () -> error("Preparation approval is unavailable"));
                    var item =
                            approval.getItems().stream()
                                    .filter(
                                            i ->
                                                    "UPLOAD".equals(i.getItemKind())
                                                            && (i.isRequired() || root != null)
                                                            && scope.documents().stream()
                                                                    .anyMatch(
                                                                            d ->
                                                                                    Objects.equals(
                                                                                            d
                                                                                                    .materialId(),
                                                                                            i
                                                                                                    .getMaterialId())))
                                    .findFirst()
                                    .orElseThrow(() -> error("Upload scope is empty"));
                    var observed =
                            requirements
                                    .findBySnapshotIdOrderByDisplayOrderAscExternalFieldIdAsc(
                                            approval.getSnapshot().getId())
                                    .stream()
                                    .filter(
                                            r ->
                                                    Objects.equals(
                                                            r.getExternalFieldId(),
                                                            item.getExternalId()))
                                    .findFirst()
                                    .orElseThrow(
                                            () -> error("Observed upload identity is unavailable"));
                    automation.setAts(
                            app,
                            providers.observedAtsType(
                                    approval.getSession().getFormTarget(),
                                    approval.getSnapshot(),
                                    observed,
                                    item,
                                    scope.provider()));
                    var contract =
                            continuation.scopedContract(
                                    app, approval.getId(), approval.getPlanHash());
                    UUID id = UUID.randomUUID();
                    String encoded;
                    try {
                        encoded =
                                new tools.jackson.databind.ObjectMapper().writeValueAsString(scope);
                    } catch (Exception invalid) {
                        throw new IllegalStateException(invalid);
                    }
                    jdbc.update(
                            "insert into provider_upload_operations(id,application_id,preparation_approval_id,scope_hash,scope_json,state,execution_authorization_id,approved_field_plan_id,expires_at,safe_message) values (?,?,?,?,?,'AUTHORIZED',?,?,now()+interval '10 minutes',?)",
                            id,
                            app,
                            approval.getId(),
                            scope.scopeHash(),
                            encoded,
                            contract.executionAuthorizationId(),
                            contract.approvedFieldPlanId(),
                            "Permission recorded. Employer upload has not yet been attempted. Nothing was submitted.");
                    if (root != null) {
                        jdbc.update(
                                "update provider_upload_operations set application_execution_operation_id=? where id=?",
                                root,
                                id);
                    }
                    humans.beginUploadAuthority(
                            app,
                            scope.sourceTasks().stream()
                                    .map(ProviderUploadReadinessService.SourceTask::taskId)
                                    .toList());
                    TransactionSynchronizationManager.registerSynchronization(
                            new TransactionSynchronization() {
                                public void afterCommit() {
                                    int claimed =
                                            jdbc.update(
                                                    "update provider_upload_operations set state='DISPATCHED',updated_at=now(),safe_message=? where id=? and state='AUTHORIZED'",
                                                    "CareerOS is starting supervised preparation and upload. Nothing was submitted.",
                                                    id);
                                    if (claimed == 1) {
                                        try {
                                            continuation.launchScoped(app, contract, id);
                                        } catch (RuntimeException failure) {
                                            fail(app, id);
                                        }
                                    }
                                }
                            });
                    return view(row(app, id, false));
                });
    }

    @Transactional(readOnly = true)
    public Operation latest(Long app) {
        var rows =
                jdbc.queryForList(
                        "select * from provider_upload_operations where application_id=? order by created_at desc limit 1",
                        app);
        return rows.isEmpty() ? null : view(rows.getFirst());
    }

    public Operation retryStart(Long app, UUID id, Authorize request) {
        return transactions.execute(
                tx -> {
                    if (eligibility != null) {
                        eligibility.requireEligible(app);
                    }
                    applications
                            .lockForMaterialSelectionById(app)
                            .orElseThrow(() -> error("Application not found"));
                    var value = row(app, id, true);
                    if (!request.acknowledged()
                            || !view(value).canRetryStart()
                            || !Objects.equals(
                                    request.expectedScopeHash(), value.get("scope_hash"))) {
                        throw error("This operation cannot safely be retried.");
                    }
                    requireScope(app, value);
                    var approval =
                            approvals
                                    .findById(
                                            ((Number) value.get("preparation_approval_id"))
                                                    .longValue())
                                    .orElseThrow();
                    if (Boolean.TRUE.equals(
                            jdbc.queryForObject(
                                    "select begun_at is not null from preparation_execution_authorizations where id=?",
                                    Boolean.class,
                                    value.get("execution_authorization_id")))) {
                        throw error(
                                "The previous provider execution has begun. Reconciliation is required, not a retry.");
                    }
                    var contract =
                            continuation.scopedRetryContract(
                                    app, approval.getId(), approval.getPlanHash());
                    jdbc.update(
                            "update provider_upload_operations set execution_authorization_id=?,approved_field_plan_id=? where id=?",
                            contract.executionAuthorizationId(),
                            contract.approvedFieldPlanId(),
                            id);
                    update(
                            id,
                            "AUTHORIZED",
                            "Retry permission recorded for the unchanged operation. Nothing was submitted.");
                    TransactionSynchronizationManager.registerSynchronization(
                            new TransactionSynchronization() {
                                public void afterCommit() {
                                    if (jdbc.update(
                                                    "update provider_upload_operations set state='DISPATCHED',updated_at=now() where id=? and state='AUTHORIZED'",
                                                    id)
                                            == 1) {
                                        try {
                                            continuation.launchScoped(app, contract, id);
                                        } catch (RuntimeException failure) {
                                            fail(app, id);
                                        }
                                    }
                                }
                            });
                    return view(row(app, id, false));
                });
    }

    @Transactional
    public Operation claim(Long app, UUID id) {
        return claim(app, id, null);
    }

    @Transactional
    public Operation claim(Long app, UUID id, ClaimContext context) {
        var value = row(app, id, true);
        if (context != null
                && "APPLICATION_EXECUTION_RECOVERY_V1".equals(context.claimProtocol())) {
            if (value.get("application_execution_operation_id") == null
                    || !"CONFIRMED".equals(value.get("state"))
                    || !Objects.equals(
                            context.executionAuthorizationId(),
                            ((Number) value.get("execution_authorization_id")).longValue())
                    || !Objects.equals(
                            context.approvedFieldPlanId(),
                            ((Number) value.get("approved_field_plan_id")).longValue())) {
                throw error("Recovery dispatch identity does not match verified uploads.");
            }
            applicationExecutions.recoverUploads(
                    app,
                    (UUID) value.get("application_execution_operation_id"),
                    context.workerPid());
            requireScope(app, value);
            update(
                    id,
                    "RUNNING",
                    "Checking current attachments under the original application permission.");
            return view(row(app, id, false));
        }
        requireScope(app, value);
        if (value.get("application_execution_operation_id") != null
                && (context == null
                        || !"APPLICATION_EXECUTION_CLAIM_V1".equals(context.claimProtocol()))) {
            throw error("A full application worker must present its current dispatch identity.");
        }
        if (context != null
                && (!Objects.equals(
                                context.executionAuthorizationId(),
                                ((Number) value.get("execution_authorization_id")).longValue())
                        || !Objects.equals(
                                context.approvedFieldPlanId(),
                                ((Number) value.get("approved_field_plan_id")).longValue()))) {
            throw error(
                    "Worker dispatch identity is stale. It will not acquire execution ownership.");
        }
        if (value.get("application_execution_operation_id") != null
                && !Boolean.TRUE.equals(
                        jdbc.queryForObject(
                                "select begun_at is null and expires_at>now() and result='AUTHORIZED' from preparation_execution_authorizations where id=?",
                                Boolean.class,
                                value.get("execution_authorization_id")))) {
            throw error(
                    "Technical dispatch authorization expired or began already. Refresh the unchanged operation before execution.");
        }
        if (!"DISPATCHED".equals(value.get("state"))
                || !expiry(value).isAfter(OffsetDateTime.now())) {
            throw error("Upload dispatch is expired or already claimed. It will not be replayed.");
        }
        jdbc.update(
                "update provider_upload_operations set state='RUNNING',worker_acknowledged_at=now(),updated_at=now(),safe_message=? where id=?",
                "CareerOS is restoring approved answers and preparing the disclosed documents. Nothing was submitted.",
                id);
        return view(row(app, id, false));
    }

    @Transactional
    public void requireMaterial(Long app, UUID id, Long approvalId, Long materialId) {
        var value = row(app, id, true);
        requireScope(app, value);
        if (!Set.of("RUNNING", "UPLOAD_ATTEMPTED").contains(value.get("state"))
                || !expiry(value).isAfter(OffsetDateTime.now())
                || !Objects.equals(
                        ((Number) value.get("preparation_approval_id")).longValue(), approvalId)) {
            throw error("Upload operation is not current.");
        }
        if ((value.get("application_execution_operation_id") == null
                        ? readiness.get(app)
                        : readiness.getFull(app))
                .documents().stream()
                        .noneMatch(
                                d -> Objects.equals(d.materialId(), materialId) && d.verified())) {
            throw error("Document is outside the applicant's upload scope.");
        }
    }

    @Transactional(readOnly = true)
    public boolean permitsVisibleAbsenceRecovery(Long app, UUID id, Long resultId) {
        var operation = row(app, id, false);
        if (operation.get("application_execution_operation_id") == null) {
            return false;
        }
        requireScope(app, operation);
        return Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "select exists(select 1 from material_upload_results r join material_upload_authorizations a on a.id=r.authorization_id join material_upload_retention_verifications v on v.upload_result_id=r.id where r.id=? and a.provider_upload_operation_id=? and v.id=(select latest.id from material_upload_retention_verifications latest where latest.upload_result_id=r.id order by latest.observed_at desc,latest.id desc limit 1) and v.outcome='NOT_RETAINED' and v.control_connected and v.control_enabled and v.created_at>=(select max(e.occurred_at) from application_execution_events e where e.operation_id=? and e.stage='RECOVERY_STARTED'))",
                        Boolean.class,
                        resultId,
                        id,
                        operation.get("application_execution_operation_id")));
    }

    @Transactional(readOnly = true)
    public String deliveryFilename(Long app, UUID id, Long material) {
        try {
            var scope =
                    new tools.jackson.databind.ObjectMapper()
                            .readTree(row(app, id, false).get("scope_json").toString());
            for (var document : scope.get("documents")) {
                if (document.get("materialId").asLong() == material) {
                    return document.get("filename").asString();
                }
            }
            throw error("Document is outside upload scope");
        } catch (BusinessValidationException failure) {
            throw failure;
        } catch (Exception failure) {
            throw error("Stored upload disclosure is unavailable");
        }
    }

    @Transactional
    public void attempted(Long app, UUID id) {
        var value = row(app, id, true);
        requireScope(app, value);
        if (!Set.of("RUNNING", "UPLOAD_ATTEMPTED").contains(value.get("state"))) {
            throw error("Upload operation cannot begin another interaction.");
        }
        update(
                id,
                "UPLOAD_ATTEMPTED",
                "Employer upload was attempted. Provider confirmation is required; nothing was submitted.");
    }

    @Transactional
    public Operation reconcile(Long app, UUID id) {
        var value = row(app, id, true);
        if (Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "select exists(select 1 from historical_reconciliation_events where operation_id=?)",
                        Boolean.class,
                        id))) {
            return view(value);
        } // New linked assessments never rewrite the original operation.
        if (Set.of("CONFIRMED", "RECONCILED_NO_APPLICATION_CHANGE").contains(value.get("state"))) {
            return view(value);
        }
        var terminal =
                jdbc.queryForList(
                        "select e.event_type,e.execution_stage,e.sanitized_error_code from preparation_execution_attempts a join preparation_execution_attempt_events e on e.attempt_id=a.id where a.execution_authorization_id=? and e.event_type in ('FAILED_LOCAL','FAILED_AFTER_CONTACT','FAILED_AFTER_MUTATION','COMPLETED') order by e.id desc",
                        value.get("execution_authorization_id"));
        if (!terminal.isEmpty()
                && Set.of("FAILED_LOCAL", "FAILED_AFTER_CONTACT")
                        .contains(terminal.getFirst().get("event_type"))
                && Boolean.TRUE.equals(
                        jdbc.queryForObject(
                                "select not exists(select 1 from material_upload_authorizations where provider_upload_operation_id=?)",
                                Boolean.class,
                                id))) {
            String classification =
                    terminal.getFirst().get("event_type").equals("FAILED_LOCAL")
                            ? "LOCAL_FAILURE_NO_DOCUMENT_INTERACTION"
                            : "PROVIDER_CONTACT_PREPARATION_CHECK_FAILED_NO_DOCUMENT_AUTHORITY";
            jdbc.update(
                    "insert into provider_upload_operation_reconciliations(operation_id,classification,evidence_json) values(?,?,?) on conflict(operation_id) do nothing",
                    id,
                    classification,
                    "{\"documentInteractionAuthorized\":false,\"submissionAuthorized\":false,\"terminalEvent\":\""
                            + terminal.getFirst().get("event_type")
                            + "\"}");
            update(
                    id,
                    "INDETERMINATE",
                    "Preparation stopped before CareerOS authorized any document interaction. The employer form check failed after contact; review is required before a fresh execution. Nothing was submitted by this operation.");
            return view(row(app, id, false));
        }
        // Outcome evidence remains recordable after expiry, revocation or canonical changes.
        // It never restores permission for another external interaction.
        var evidence =
                jdbc.queryForList(
                        "select a.career_material_id,r.status,coalesce((select case when rv.outcome='ATTACHED_VERIFIED' then 'PROVIDER_ACCEPTED' else v.outcome end from material_upload_retention_verifications rv where rv.upload_result_id=r.id order by rv.observed_at desc limit 1),v.outcome) as outcome from material_upload_authorizations a left join material_upload_results r on r.authorization_id=a.id left join material_upload_provider_verifications v on v.upload_result_id=r.id where a.provider_upload_operation_id=?",
                        id);
        var scope = view(value).scope();
        var expected =
                scope.documents().stream()
                        .map(ProviderUploadReadinessService.Document::materialId)
                        .collect(java.util.stream.Collectors.toSet());
        boolean rejected =
                evidence.stream().anyMatch(e -> "PROVIDER_REJECTED".equals(e.get("outcome")));
        boolean unknown =
                evidence.stream()
                        .anyMatch(
                                e ->
                                        e.get("outcome") == null
                                                || e.get("outcome") != null
                                                        && Set.of(
                                                                        "PROVIDER_STATE_INDETERMINATE",
                                                                        "PROVIDER_PROCESSING_TIMEOUT")
                                                                .contains(e.get("outcome")));
        var accepted =
                evidence.stream()
                        .filter(e -> "PROVIDER_ACCEPTED".equals(e.get("outcome")))
                        .map(e -> ((Number) e.get("career_material_id")).longValue())
                        .collect(java.util.stream.Collectors.toSet());
        if (unknown) {
            update(
                    id,
                    "INDETERMINATE",
                    "CareerOS must verify whether the employer received your documents. Do not upload them again. Nothing was submitted.");
        } else if (rejected) {
            update(
                    id,
                    "FAILED",
                    "The employer did not accept the document upload. Your selected documents are preserved. Nothing was submitted.");
        } else if (!expected.isEmpty() && accepted.equals(expected)) {
            update(
                    id,
                    "CONFIRMED",
                    "The provider confirmed the disclosed document uploads. Final submission still requires separate authorization.");
            if (value.get("application_execution_operation_id") == null
                    && Objects.equals(readiness.get(app).scopeHash(), value.get("scope_hash"))) {
                humans.completeUploadAuthority(app, sourceTasks(value));
            }
        }
        return view(row(app, id, false));
    }

    public void fail(Long app, UUID id) {
        transactions.executeWithoutResult(
                tx -> {
                    var value = row(app, id, true);
                    if (Set.of(
                                    "CONFIRMED",
                                    "FAILED",
                                    "INDETERMINATE",
                                    "RECONCILED_NO_APPLICATION_CHANGE")
                            .contains(value.get("state"))) {
                        if (value.get("application_execution_operation_id") != null) {
                            applicationExecutions.stopped(
                                    app,
                                    (UUID) value.get("application_execution_operation_id"),
                                    false);
                        }
                        return;
                    }
                    boolean acknowledged = value.get("worker_acknowledged_at") != null;
                    update(
                            id,
                            acknowledged ? "INDETERMINATE" : "FAILED",
                            acknowledged
                                    ? "Provider execution stopped. CareerOS must reconcile the previous attempt before retrying. Nothing was submitted."
                                    : "CareerOS could not start provider execution. Your documents are preserved. Nothing was submitted.");
                    if (value.get("application_execution_operation_id") != null) {
                        applicationExecutions.stopped(
                                app, (UUID) value.get("application_execution_operation_id"), false);
                    } else if (acknowledged) {
                        reconcile(app, id);
                    }
                });
    }

    public void handoff(Long app, UUID id) {
        var operation = latest(app);
        if (operation == null
                || !operation.id().equals(id)
                || !operation.state().equals("CONFIRMED")) {
            throw error("Document upload has not been confirmed.");
        }
        if (Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "select handed_off_at is not null from provider_upload_operations where id=?",
                        Boolean.class,
                        id))) {
            return;
        }
        if (!Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "select exists(select 1 from application_human_review_tasks t join preparation_approvals p on p.session_id=t.preparation_session_id join provider_upload_operations o on o.preparation_approval_id=p.id where o.id=? and t.application_id=? and t.state<>'RESOLVED' and t.return_channel_ready_at is not null and t.category in ('FINAL_APPLICATION_REVIEW','COMPLETE_HUMAN_CHALLENGE','HUMAN_PROVIDER_INPUT_REQUIRED','PROVIDER_MANUAL_ACTION'))",
                        Boolean.class,
                        id,
                        app))) {
            throw error(
                    "The next provider review is not ready yet. CareerOS will keep the operation open.");
        }
        if (jdbc.update(
                        "update provider_upload_operations set handed_off_at=now() where id=? and handed_off_at is null and state='CONFIRMED'",
                        id)
                != 1) {
            return;
        }
        var ids = sourceBatches(row(app, id, false));
        try {
            batches.resume(ids);
        } catch (RuntimeException failure) {
            jdbc.update(
                    "update provider_upload_operations set handed_off_at=null,safe_message=? where id=?",
                    "Documents are confirmed, but batch continuation needs recovery. Nothing was submitted.",
                    id);
            throw failure;
        }
    }

    private void requireScope(Long app, Map<String, Object> row) {
        if (eligibility != null) {
            eligibility.requireEligible(app);
        }
        if (Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "select "
                                + com.chengukargbo.careeros.reconciliation
                                        .HistoricalReconciliationService.submissionBlock(),
                        Boolean.class,
                        app))) {
            throw error(
                    "Historical submission is confirmed. Further employer execution is blocked.");
        }
        var current =
                row.get("application_execution_operation_id") == null
                        ? readiness.get(app)
                        : readiness.getFull(app);
        var status = approvalStatus.status(app);
        if (current.blockers().stream()
                .anyMatch(b -> b.code().equals("HISTORICAL_REQUISITION_BLOCK"))) {
            throw error(
                    "Historical employer activity for this applicant and requisition blocks upload execution.");
        }
        var application = applications.findById(app).orElseThrow();
        if (row.get("application_execution_operation_id") != null) {
            applicationExecutions.requireCurrent(
                    app, (UUID) row.get("application_execution_operation_id"));
        }
        if (application.getStatus()
                        != com.chengukargbo.careeros.applications.ApplicationStatus.SAVED
                || application.getApplicationDate() != null
                || automation.get(app).state()
                        != com.chengukargbo.careeros.automation.AutomationEnums.State
                                .APPROVED_FOR_PREP) {
            throw error("This application no longer permits the approved upload execution.");
        }
        if (!Objects.equals(current.scopeHash(), row.get("scope_hash"))
                || current.documents().stream().anyMatch(d -> !d.verified())
                || !(status.status() == PreparationApprovalDtos.Status.CURRENT
                        || status.status() == PreparationApprovalDtos.Status.EXECUTED)) {
            throw error(
                    "Approved answers, documents, or destination changed. This authorization cannot be reused.");
        }
    }

    private Map<String, Object> row(Long app, UUID id, boolean lock) {
        var values =
                jdbc.queryForList(
                        "select * from provider_upload_operations where application_id=? and id=?"
                                + (lock ? " for update" : ""),
                        app,
                        id);
        if (values.isEmpty()) {
            throw error("Upload operation does not belong to this application");
        }
        return values.getFirst();
    }

    private List<Long> sourceTasks(Map<String, Object> row) {
        return contextIds(row, "taskId");
    }

    private List<Long> sourceBatches(Map<String, Object> row) {
        return contextIds(row, "batchId");
    }

    private List<Long> contextIds(Map<String, Object> row, String field) {
        try {
            var context =
                    new tools.jackson.databind.ObjectMapper()
                            .readTree(row.get("scope_json").toString())
                            .get("sourceTasks");
            var ids = new LinkedHashSet<Long>();
            for (var source : context) {
                var value = source.get(field);
                if (value != null && !value.isNull()) {
                    ids.add(value.asLong());
                }
            }
            return List.copyOf(ids);
        } catch (Exception invalid) {
            throw error(
                    "Stored upload context is unavailable. No batch continuation was performed.");
        }
    }

    private OffsetDateTime expiry(Map<String, Object> row) {
        return ((java.sql.Timestamp) row.get("expires_at"))
                .toInstant()
                .atOffset(java.time.ZoneOffset.UTC);
    }

    private Operation view(Map<String, Object> row) {
        String state = row.get("state").toString();
        String message = row.get("safe_message").toString();
        if ("INDETERMINATE".equals(state)) {
            message =
                    "The previous employer interaction remains uncertain. Your approved work is saved.";
        }
        if (Set.of("AUTHORIZED", "DISPATCHED", "RUNNING", "UPLOAD_ATTEMPTED").contains(state)
                && !expiry(row).isAfter(OffsetDateTime.now())) {
            state = "INDETERMINATE";
            message =
                    "The provider operation has expired. CareerOS must reconcile its outcome before retrying. Nothing was submitted.";
        }
        ProviderUploadReadinessService.Assessment scope;
        try {
            scope =
                    new tools.jackson.databind.ObjectMapper()
                            .readValue(
                                    row.get("scope_json").toString(),
                                    ProviderUploadReadinessService.Assessment.class);
        } catch (Exception invalid) {
            throw error("Stored upload scope is unavailable. The operation will not be replayed.");
        }
        return new Operation(
                (UUID) row.get("id"),
                state,
                row.get("scope_hash").toString(),
                message,
                expiry(row),
                (state.equals("FAILED")
                                || Set.of("AUTHORIZED", "DISPATCHED").contains(state)
                                        && ((java.sql.Timestamp) row.get("updated_at"))
                                                .toInstant()
                                                .isBefore(java.time.Instant.now().minusSeconds(5)))
                        && row.get("worker_acknowledged_at") == null
                        && expiry(row).isAfter(OffsetDateTime.now())
                        && !continuation.hasOwnedWorker(
                                ((Number) row.get("application_id")).longValue()),
                scope);
    }

    private void update(UUID id, String state, String message) {
        jdbc.update(
                "update provider_upload_operations set state=?,safe_message=?,updated_at=now() where id=?",
                state,
                message,
                id);
    }

    private static BusinessValidationException error(String message) {
        return new BusinessValidationException(message);
    }
}

@RestController
@RequestMapping("/api/applications/{applicationId}/needs-you/provider-upload/operations")
class ProviderUploadOperationController {
    private final ProviderUploadOperationService service;

    ProviderUploadOperationController(ProviderUploadOperationService service) {
        this.service = service;
    }

    @GetMapping
    ProviderUploadOperationService.Operation latest(@PathVariable Long applicationId) {
        return service.latest(applicationId);
    }

    @PostMapping
    ProviderUploadOperationService.Operation authorize(
            @PathVariable Long applicationId,
            @Valid @RequestBody ProviderUploadOperationService.Authorize request) {
        return service.authorize(applicationId, request);
    }

    @PostMapping("/{id}/claim")
    ProviderUploadOperationService.Operation claim(
            @PathVariable Long applicationId,
            @PathVariable UUID id,
            @RequestBody(required = false) ProviderUploadOperationService.ClaimContext context) {
        return service.claim(applicationId, id, context);
    }

    @PostMapping("/{id}/reconcile")
    ProviderUploadOperationService.Operation reconcile(
            @PathVariable Long applicationId, @PathVariable UUID id) {
        return service.reconcile(applicationId, id);
    }

    @PostMapping("/{id}/retry-start")
    ProviderUploadOperationService.Operation retry(
            @PathVariable Long applicationId,
            @PathVariable UUID id,
            @Valid @RequestBody ProviderUploadOperationService.Authorize request) {
        return service.retryStart(applicationId, id, request);
    }

    @PostMapping("/{id}/failed")
    void failed(@PathVariable Long applicationId, @PathVariable UUID id) {
        service.fail(applicationId, id);
    }

    @PostMapping("/{id}/handoff")
    void handoff(@PathVariable Long applicationId, @PathVariable UUID id) {
        service.handoff(applicationId, id);
    }
}

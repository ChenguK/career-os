package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.applications.ApplicationRepository;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.*;

/** One applicant consent, with narrowly delegated existing preparation/upload/submission authorities. */
@Service
public class ApplicationExecutionOperationService {
    @org.springframework.beans.factory.annotation.Autowired
    private PreparationAuthorityService authority;

    public record Answer(
            String externalId,
            String label,
            String inputType,
            boolean required,
            String approvedValue) {}

    public record Review(
            Long applicationId,
            String employer,
            String role,
            String destinationUrl,
            String provider,
            Long approvalId,
            String scopeHash,
            List<ProviderUploadReadinessService.Document> documents,
            List<Answer> answers,
            boolean canAuthorize,
            List<String> blockers,
            String providerCapability) {
        public Review(
                Long app,
                String employer,
                String role,
                String destination,
                String provider,
                Long approval,
                String hash,
                List<ProviderUploadReadinessService.Document> documents,
                List<Answer> answers,
                boolean canAuthorize,
                List<String> blockers) {
            this(
                    app,
                    employer,
                    role,
                    destination,
                    provider,
                    approval,
                    hash,
                    documents,
                    answers,
                    canAuthorize,
                    blockers,
                    "UNKNOWN");
        }
    }

    public record Consent(@NotBlank String expectedScopeHash, @AssertTrue boolean acknowledged) {}

    public record Operation(
            UUID id,
            String state,
            String message,
            OffsetDateTime expiresAt,
            boolean canRevoke,
            boolean canResume,
            Review review) {}

    public record Readback(@NotBlank String externalId, @NotBlank String valueJson) {}

    public record FinalValidation(
            @NotBlank String destinationUrl,
            @NotBlank String formExternalKey,
            @NotNull List<Readback> answers) {}

    public record StageRequest(@NotBlank String stage) {}

    public record StopRequest(boolean materialChange, @Size(max = 500) String safeMessage) {}

    private final JdbcTemplate jdbc;
    private final ApplicationRepository applications;
    private final PreparationApprovalRepository approvals;
    private final PreparationApprovalService approvalStatus;
    private final ProviderUploadReadinessService uploadReadiness;
    private final ProviderUploadOperationService uploads;
    private final MaterialUploadProviderPolicyRegistry uploadPolicies;
    private final SubmissionProviderPolicyRegistry submissionPolicies;
    private final ObservedMaterialRequirementRepository requirements;
    private final com.chengukargbo.careeros.automation.ApplicationAutomationService automation;
    private final SubmissionService submissions;
    private final TransactionTemplate transactions;
    private final TransactionTemplate continuationTransactions;
    @org.springframework.beans.factory.annotation.Autowired private AtsPreparationPlanService plans;

    @org.springframework.beans.factory.annotation.Autowired
    private HistoricalExecutionInheritanceService inheritedHistory;

    private SupervisedPreparationContinuationService continuation;

    @org.springframework.beans.factory.annotation.Autowired
    void continuation(SupervisedPreparationContinuationService value) {
        continuation = value;
    }

    private com.chengukargbo.careeros.batch.LocalAnswerBatchContinuationService batches;

    @org.springframework.beans.factory.annotation.Autowired
    void batches(com.chengukargbo.careeros.batch.LocalAnswerBatchContinuationService value) {
        batches = value;
    }

    public ApplicationExecutionOperationService(
            JdbcTemplate jdbc,
            ApplicationRepository applications,
            PreparationApprovalRepository approvals,
            PreparationApprovalService approvalStatus,
            ProviderUploadReadinessService uploadReadiness,
            ProviderUploadOperationService uploads,
            MaterialUploadProviderPolicyRegistry uploadPolicies,
            SubmissionProviderPolicyRegistry submissionPolicies,
            ObservedMaterialRequirementRepository requirements,
            com.chengukargbo.careeros.automation.ApplicationAutomationService automation,
            @org.springframework.context.annotation.Lazy SubmissionService submissions,
            org.springframework.transaction.PlatformTransactionManager manager) {
        this.jdbc = jdbc;
        this.applications = applications;
        this.approvals = approvals;
        this.approvalStatus = approvalStatus;
        this.uploadReadiness = uploadReadiness;
        this.uploads = uploads;
        this.uploadPolicies = uploadPolicies;
        this.submissionPolicies = submissionPolicies;
        this.requirements = requirements;
        this.automation = automation;
        this.submissions = submissions;
        transactions = new TransactionTemplate(manager);
        continuationTransactions = new TransactionTemplate(manager);
        continuationTransactions.setPropagationBehavior(
                org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Transactional(readOnly = true)
    public Review review(Long app) {
        var scope = uploadReadiness.getFull(app);
        String providerCapability = "UNKNOWN";
        var application = applications.findById(app).orElseThrow();
        var blockers = new ArrayList<String>();
        if (authority != null && authority.constraint(app).blocked()) {
            blockers.add(authority.constraint(app).message());
        }
        try {
            continuation.requireFullRuntime();
        } catch (BusinessValidationException unavailable) {
            blockers.add(unavailable.getMessage());
        }
        if (!"NOT_SUBMITTED"
                .equals(
                        jdbc.queryForObject(
                                "select coalesce((select lock_state from application_locks where application_id=?),'NOT_SUBMITTED')",
                                String.class,
                                app))) {
            blockers.add("The application lock does not permit a new employer submission.");
        }
        scope.blockers().forEach(b -> blockers.add(b.message()));
        if (inheritedHistory != null && inheritedHistory.blocked(app)) {
            blockers.add(
                    "Historical employer activity for this applicant and requisition blocks new execution.");
        }
        var approval =
                approvals.findFirstByApplicationIdOrderByVersionNumberDescIdDesc(app).orElse(null);
        var answers = new ArrayList<Answer>();
        if (approval != null) {
            var planLabels = new HashMap<String, String>();
            try {
                plans.get(app).items().forEach(i -> planLabels.put(i.externalId(), i.label()));
            } catch (RuntimeException unavailable) {
                blockers.add("The current approved application details need reconciliation.");
            }
            var labels =
                    jdbc.queryForList(
                            "select external_question_id,question_text from observed_questions where snapshot_id=?",
                            approval.getSnapshot().getId());
            for (var item : approval.getItems()) {
                if (PreparationExecutableItemPolicy.isExecutableQuestion(item)) {
                    String label =
                            labels.stream()
                                    .filter(
                                            q ->
                                                    Objects.equals(
                                                            q.get("external_question_id"),
                                                            item.getExternalId()))
                                    .map(q -> q.get("question_text").toString())
                                    .findFirst()
                                    .orElse(
                                            planLabels.getOrDefault(
                                                    item.getExternalId(), "Approved answer"));
                    answers.add(
                            new Answer(
                                    item.getExternalId(),
                                    label,
                                    item.getInputType(),
                                    item.isRequired(),
                                    item.getApprovedValue()));
                }
            }
            if (approval.getItems().stream()
                    .anyMatch(
                            i ->
                                    "QUESTION".equals(i.getItemKind())
                                            && "READY".equals(i.getReadinessState())
                                            && i.getApprovedValue() != null
                                            && !PreparationExecutableItemPolicy
                                                    .isExecutableQuestion(i))) {
                blockers.add(
                        "An intended approved answer needs a supported exact execution capability before full submission.");
            }
            if (scope.provider() != null) {
                if (!submissionPolicies.registered(scope.provider())) {
                    providerCapability = "UNSUPPORTED";
                    blockers.add(
                            "Automatic submission is unavailable for this verified provider. You can apply on the employer site and record the result in CareerOS.");
                } else {
                    try {
                        var descriptor =
                                submissionPolicies.observed(
                                        approval.getSession().getFormTarget(),
                                        approval.getSnapshot());
                        if (!descriptor.provider().equals(scope.provider())) {
                            throw new BusinessValidationException("Provider evidence changed");
                        }
                        providerCapability = "VERIFIED";
                    } catch (BusinessValidationException unknown) {
                        blockers.add(
                                "Verify the current employer form before automatic submission capability can be determined.");
                    }
                }
            } else {
                blockers.add(
                        "Verify the current employer form before automatic submission capability can be determined.");
            }
        }
        if (Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "select exists(select 1 from provider_upload_operations o where application_id=? and "
                                + com.chengukargbo.careeros.reconciliation
                                        .HistoricalReconciliationService.unresolved("o")
                                + ")",
                        Boolean.class,
                        app))) {
            blockers.add(
                    "The previous document operation must be reconciled before a new application execution can be authorized.");
        }
        if (Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "select "
                                + com.chengukargbo.careeros.reconciliation
                                        .HistoricalReconciliationService.submissionBlock(),
                        Boolean.class,
                        app))) {
            blockers.add(
                    "Independently reviewed historical evidence confirms submission. Duplicate execution is blocked.");
        }
        if (Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "select exists(select 1 from submission_authorizations where application_id=? and consumed_at is not null)",
                        Boolean.class,
                        app))) {
            blockers.add(
                    "A previous submission interaction must be reconciled. CareerOS will not submit again.");
        }
        Long applicant =
                jdbc.queryForObject(
                        "select id from applicant_profiles where profile_key='PRIMARY'",
                        Long.class);
        String hash =
                approval == null
                        ? null
                        : hash(
                                Arrays.asList(
                                        "FULL_APPLICATION_EXECUTION:v1",
                                        applicant,
                                        app,
                                        application.getJobOpportunity().getId(),
                                        scope.employer(),
                                        application.getJobOpportunity().getPositionTitle(),
                                        scope.destinationUrl(),
                                        scope.provider(),
                                        approval.getId(),
                                        approval.getPlanHash(),
                                        approval.getSnapshotFingerprint(),
                                        approval.getSession().getFormTarget().getExternalFormKey(),
                                        scope.documents(),
                                        answers));
        return new Review(
                app,
                scope.employer(),
                application.getJobOpportunity().getPositionTitle(),
                scope.destinationUrl(),
                scope.provider(),
                scope.preparationApprovalId(),
                hash,
                scope.documents(),
                List.copyOf(answers),
                blockers.isEmpty(),
                List.copyOf(blockers),
                providerCapability);
    }

    public Operation authorize(Long app, Consent consent) {
        return transactions.execute(
                tx -> {
                    applications.lockForMaterialSelectionById(app).orElseThrow();
                    if (!consent.acknowledged()) {
                        throw error(
                                "Explicit permission to restore, upload and submit this application is required.");
                    }
                    var same =
                            jdbc.queryForList(
                                    "select * from application_execution_operations where application_id=? and scope_hash=?",
                                    app,
                                    consent.expectedScopeHash());
                    if (!same.isEmpty()) {
                        return view(same.getFirst());
                    }
                    var review = review(app);
                    if (!review.canAuthorize()
                            || !Objects.equals(review.scopeHash(), consent.expectedScopeHash())) {
                        throw error(
                                "Application scope or execution readiness changed. Review the current application before authorizing submission.");
                    }
                    var prior = latest(app);
                    if (prior != null
                            && !(Set.of(
                                                    "CHANGES_REQUIRED",
                                                    "REVOKED",
                                                    "RECONCILED_NO_APPLICATION_CHANGE")
                                            .contains(prior.state())
                                    && Boolean.TRUE.equals(
                                            jdbc.queryForObject(
                                                    "select not exists(select 1 from provider_upload_operations o join material_upload_authorizations a on a.provider_upload_operation_id=o.id where o.application_execution_operation_id=?) and not exists(select 1 from submission_authorizations where application_execution_operation_id=? and consumed_at is not null)",
                                                    Boolean.class,
                                                    prior.id(),
                                                    prior.id())))) {
                        throw error(
                                "The prior application execution must be reconciled before another operation is authorized.");
                    }
                    UUID id = UUID.randomUUID();
                    Long applicant =
                            jdbc.queryForObject(
                                    "select id from applicant_profiles where profile_key='PRIMARY'",
                                    Long.class);
                    jdbc.update(
                            "insert into application_execution_operations(id,application_id,applicant_profile_id,preparation_approval_id,scope_hash,scope_json,state,expires_at,safe_message) values (?,?,?,?,?,?,'AUTHORIZED',now()+interval '10 minutes',?)",
                            id,
                            app,
                            applicant,
                            review.approvalId(),
                            review.scopeHash(),
                            json(review),
                            "Permission recorded to complete and submit the approved application. Submission has not begun.");
                    event(
                            id,
                            "AUTHORIZED",
                            "Applicant authorized the complete unchanged application.");
                    var scope = uploadReadiness.getFull(app);
                    uploads.authorizeDelegated(
                            app,
                            new ProviderUploadOperationService.Authorize(scope.scopeHash(), true),
                            id);
                    return view(row(app, id, false));
                });
    }

    @Transactional(readOnly = true)
    public Operation latest(Long app) {
        var rows =
                jdbc.queryForList(
                        "select r.* from application_execution_operations r where r.application_id=? and r.state<>'RECONCILED_NO_APPLICATION_CHANGE' and not "
                                + com.chengukargbo.careeros.reconciliation
                                        .HistoricalReconciliationService.clearedRoot("r")
                                + " order by r.created_at desc limit 1",
                        app);
        return rows.isEmpty() ? null : view(rows.getFirst());
    }

    @Transactional
    public void stage(Long app, UUID id, String stage) {
        var row = row(app, id, true);
        requireCurrent(app, id);
        String current = row.get("state").toString();
        var order =
                List.of(
                        "AUTHORIZED",
                        "PREPARING",
                        "FORM_INSPECTED",
                        "RESTORING_ANSWERS",
                        "UPLOADING_DOCUMENTS",
                        "UPLOADS_VERIFIED");
        int before = order.indexOf(current), after = order.indexOf(stage);
        if (before < 0 || after < 0 || after < before || after > before + 1) {
            throw error("Application execution stage is out of order.");
        }
        if (after == before) {
            return;
        }
        update(id, stage, message(stage));
    }

    @Transactional(readOnly = true)
    public void requireCurrent(Long app, UUID id) {
        if (authority != null) {
            authority.requireEligible(app);
        }
        if (inheritedHistory != null && inheritedHistory.blocked(app)) {
            throw error(
                    "Historical employer activity for this applicant and requisition blocks execution.");
        }
        if (Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "select "
                                + com.chengukargbo.careeros.reconciliation
                                        .HistoricalReconciliationService.submissionBlock(),
                        Boolean.class,
                        app))) {
            throw error("Historical submission is confirmed. Further execution is blocked.");
        }
        var row = row(app, id, false);
        if (row.get("revoked_at") != null
                || !expiry(row).isAfter(OffsetDateTime.now())
                || Set.of(
                                "CONFIRMED",
                                "FAILED",
                                "INDETERMINATE",
                                "CHANGES_REQUIRED",
                                "REVOKED",
                                "RECONCILED_NO_APPLICATION_CHANGE")
                        .contains(row.get("state"))) {
            throw error("Application execution permission is expired, stopped or revoked.");
        }
        var application = applications.findById(app).orElseThrow();
        if (application.getStatus()
                        != com.chengukargbo.careeros.applications.ApplicationStatus.SAVED
                || application.getApplicationDate() != null
                || !"NOT_SUBMITTED"
                        .equals(
                                jdbc.queryForObject(
                                        "select coalesce((select lock_state from application_locks where application_id=?),'NOT_SUBMITTED')",
                                        String.class,
                                        app))) {
            throw error("Application lifecycle or lock no longer permits this execution.");
        }
        if (Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "select exists(select 1 from provider_upload_operations o where o.application_id=? and o.application_execution_operation_id is distinct from ? and "
                                + com.chengukargbo.careeros.reconciliation
                                        .HistoricalReconciliationService.unresolved("o")
                                + ")",
                        Boolean.class,
                        app,
                        id))) {
            throw error("Historical employer uncertainty blocks execution.");
        }
        var current = review(app);
        if (approvalStatus.status(app).integrity() != PreparationApprovalDtos.Integrity.MATCHING) {
            throw changed(
                    "Approved answers or application snapshot changed. Review changes before proceeding.");
        }
        if (!Objects.equals(current.scopeHash(), row.get("scope_hash"))
                || current.documents().stream().anyMatch(d -> !d.verified())) {
            throw changed(
                    "Approved application, answers, documents or destination changed. Fresh review and authorization are required.");
        }
        var permission = automation.get(app);
        if (permission.state() == com.chengukargbo.careeros.automation.AutomationEnums.State.BLOCKED
                || permission.state()
                        == com.chengukargbo.careeros.automation.AutomationEnums.State
                                .NOT_APPROVED) {
            throw error("Application permission has been revoked.");
        }
    }

    @Transactional
    public SubmissionDtos.ExecutionContract finalizeContract(
            Long app, UUID id, FinalValidation validation) {
        var row = row(app, id, true);
        requireCurrent(app, id);
        if (!Set.of("UPLOADS_VERIFIED", "FINAL_FORM_VALIDATED").contains(row.get("state"))) {
            throw error("Documents must be confirmed before final form validation.");
        }
        var approval =
                approvals
                        .findById(((Number) row.get("preparation_approval_id")).longValue())
                        .orElseThrow();
        if (!Objects.equals(
                        validation.destinationUrl(),
                        approval.getSession().getFormTarget().getNormalizedFormUrl())
                || !Objects.equals(
                        validation.formExternalKey(),
                        approval.getSession().getFormTarget().getExternalFormKey())) {
            throw changed("Employer destination or form identity changed.");
        }
        var review = review(app);
        var actual = new HashMap<String, String>();
        for (var value : validation.answers()) {
            if (actual.put(value.externalId(), value.valueJson()) != null) {
                throw changed("Final form contains ambiguous answer identities.");
            }
        }
        for (var answer : review.answers()) {
            if (!actual.containsKey(answer.externalId())
                    || !sameValue(answer, actual.get(answer.externalId()))) {
                throw changed(
                        "The approved employer answer for "
                                + answer.label()
                                + " differs from the final form. Review changes before submission.");
            }
        }
        for (var value : validation.answers()) {
            if (review.answers().stream().noneMatch(a -> a.externalId().equals(value.externalId()))
                    && !emptyValue(value.valueJson())) {
                throw changed("The final form contains additional unapproved information.");
            }
        }
        var upload =
                jdbc.queryForMap(
                        "select * from provider_upload_operations where application_execution_operation_id=?",
                        id);
        if (!"CONFIRMED".equals(upload.get("state"))) {
            throw error("Document uploads are not confirmed.");
        }
        // Existing file-verification policy can allow provisional attachment for legacy workflows.
        // Full execution requires affirmative acceptance.
        for (var document : review.documents()) {
            if (!Boolean.TRUE.equals(
                    jdbc.queryForObject(
                            "select exists(select 1 from material_upload_authorizations a join material_upload_results r on r.authorization_id=a.id join material_upload_provider_verifications v on v.upload_result_id=r.id where a.provider_upload_operation_id=? and a.career_material_id=? and v.outcome='PROVIDER_ACCEPTED')",
                            Boolean.class,
                            upload.get("id"),
                            document.materialId()))) {
                throw error(
                        "Every disclosed document needs affirmative provider upload confirmation.");
            }
        }
        if (!"FINAL_FORM_VALIDATED".equals(row.get("state"))) {
            update(
                    id,
                    "FINAL_FORM_VALIDATED",
                    "Approved answers and confirmed documents match the final employer form.");
        }
        var request =
                new SubmissionDtos.AuthorizeRequest(
                        approval.getSession().getId(),
                        approval.getSnapshot().getId(),
                        approval.getId(),
                        ((Number) upload.get("execution_authorization_id")).longValue(),
                        ((Number) upload.get("approved_field_plan_id")).longValue(),
                        approval.getPlanHash(),
                        true);
        var authority = submissions.authorizeDelegated(app, request, id);
        return submissions.contract(app, authority.authorizationId());
    }

    @Transactional
    public void requireSubmission(Long app, UUID id) {
        requireCurrent(app, id);
        if (!Set.of("FINAL_FORM_VALIDATED", "SUBMISSION_INITIATED")
                .contains(row(app, id, false).get("state"))) {
            throw error("Final form has not been validated under this application permission.");
        }
    }

    @Transactional
    public void submissionInitiated(Long app, UUID id) {
        var row = row(app, id, true);
        requireSubmission(app, id);
        if (!"FINAL_FORM_VALIDATED".equals(row.get("state"))) {
            throw error("Submission already began and cannot be repeated.");
        }
        jdbc.update(
                "update application_execution_operations set submission_initiated_at=now() where id=?",
                id);
        update(
                id,
                "SUBMISSION_INITIATED",
                "Submitting the approved application; outcome must be verified.");
    }

    /** A stopped upload checkpoint can be reopened only under the unchanged original consent. */
    @Transactional
    public void recoverUploads(Long app, UUID id, Long workerPid) {
        var previous = row(app, id, true);
        if (!"INDETERMINATE".equals(previous.get("state"))
                || previous.get("submission_initiated_at") != null
                || workerPid == null
                || workerPid <= 0
                || continuation.hasOtherOwnedWorker(app, workerPid)) {
            throw error(
                    "Recovery requires a stopped worker and a verified pre-submission checkpoint.");
        }
        if (!Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "select exists(select 1 from application_execution_events where operation_id=? and stage='UPLOADS_VERIFIED') and not exists(select 1 from submission_authorizations where application_execution_operation_id=?)",
                        Boolean.class,
                        id,
                        id))) {
            throw error(
                    "Submission evidence or an incomplete upload checkpoint prevents automatic recovery. Check submission status before continuing.");
        }
        update(
                id,
                "PREPARING",
                "Checking attachments before continuing the authorized application.");
        requireCurrent(
                app,
                id); // Transaction rollback preserves the stopped state on expired/revoked/changed
        // consent.
        event(
                id,
                "RECOVERY_STARTED",
                "Recovering verified uploads under the original unchanged application permission.");
    }

    @Transactional(readOnly = true)
    public boolean recovering(Long app, Long session, Long approval, Long plan) {
        var roots =
                jdbc.queryForList(
                        "select x.id from application_execution_operations x join provider_upload_operations o on o.application_execution_operation_id=x.id join preparation_approvals p on p.id=x.preparation_approval_id where x.application_id=? and p.session_id=? and p.id=? and o.approved_field_plan_id=? and x.state in ('PREPARING','FORM_INSPECTED','RESTORING_ANSWERS','UPLOADING_DOCUMENTS','UPLOADS_VERIFIED') and exists(select 1 from application_execution_events e where e.operation_id=x.id and e.stage='RECOVERY_STARTED')",
                        app,
                        session,
                        approval,
                        plan);
        if (roots.size() != 1) {
            return false;
        }
        requireCurrent(app, (UUID) roots.getFirst().get("id"));
        return true;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> recoveryDocuments(Long app, UUID id) {
        requireCurrent(app, id);
        var documents =
                jdbc.queryForList(
                        "select distinct on (a.career_material_id) a.career_material_id as \"materialId\",a.external_id as \"externalId\",a.material_original_filename as filename,a.material_file_size as bytes,a.material_sha256 as sha256,m.mime_type as mime,r.id as \"resultId\" from material_upload_authorizations a join material_upload_results r on r.authorization_id=a.id join material_upload_provider_verifications v on v.upload_result_id=r.id join career_materials m on m.id=a.career_material_id join provider_upload_operations o on o.id=a.provider_upload_operation_id where o.application_execution_operation_id=? and v.outcome='PROVIDER_ACCEPTED' and m.content_sha256=a.material_sha256 and m.file_size=a.material_file_size and m.updated_at=a.material_updated_at order by a.career_material_id,r.id desc",
                        id);
        UUID upload =
                jdbc.queryForObject(
                        "select id from provider_upload_operations where application_execution_operation_id=?",
                        UUID.class,
                        id);
        for (var document : documents) {
            document.put(
                    "filename",
                    uploads.deliveryFilename(
                            app, upload, ((Number) document.get("materialId")).longValue()));
        }
        return documents;
    }

    @Transactional
    public Operation reconcile(Long app, UUID id) {
        var row = row(app, id, true);
        if (Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "select exists(select 1 from historical_reconciliation_events h join provider_upload_operations o on o.id=h.operation_id where o.application_execution_operation_id=?)",
                        Boolean.class,
                        id))) {
            return view(row);
        }
        if ("RECONCILED_NO_APPLICATION_CHANGE".equals(row.get("state"))) {
            return view(row);
        }
        if ("CONFIRMED".equals(row.get("state"))) {
            continueBatches(app, id);
            return view(row(app, id, false));
        }
        var results =
                jdbc.queryForList(
                        "select v.outcome from submission_authorizations a join submission_attempt_results r on r.authorization_id=a.id left join submission_provider_verifications v on v.submission_result_id=r.id where a.application_execution_operation_id=?",
                        id);
        if (!results.isEmpty()) {
            Object outcome = results.getFirst().get("outcome");
            if ("ACCEPTED".equals(outcome)) {
                update(
                        id,
                        "CONFIRMED",
                        applications.findById(app).orElseThrow().getStatus()
                                        == com.chengukargbo.careeros.applications.ApplicationStatus
                                                .APPLIED
                                ? "The employer confirmed submission. Your application is recorded as Applied."
                                : "The employer confirmed submission. The subsequent application lifecycle state is preserved.");
                jdbc.queryForList(
                                "select scope_json from provider_upload_operations where application_execution_operation_id=?",
                                id)
                        .forEach(
                                u -> {
                                    try {
                                        var scope =
                                                new tools.jackson.databind.ObjectMapper()
                                                        .readTree(u.get("scope_json").toString());
                                        for (var task : scope.get("sourceTasks")) {
                                            jdbc.update(
                                                    "update application_human_review_tasks set state='RESOLVED',resolved_at=coalesce(resolved_at,now()),updated_at=now() where id=? and application_id=?",
                                                    task.get("taskId").asLong(),
                                                    app);
                                        }
                                    } catch (Exception invalid) {
                                        throw error("Owning task context is unavailable.");
                                    }
                                });
                continueBatches(app, id);
            } else if ("REJECTED".equals(outcome)) {
                update(
                        id,
                        "FAILED",
                        "The employer rejected submission. Review the provider validation before any new authorization.");
            } else {
                update(
                        id,
                        "INDETERMINATE",
                        "CareerOS cannot yet confirm whether the employer received the submission. Do not submit again.");
            }
        } else if (row.get("submission_initiated_at") != null) {
            update(
                    id,
                    "INDETERMINATE",
                    "Submission began but its outcome is not confirmed. CareerOS will not repeat it.");
        }
        return view(row(app, id, false));
    }

    @Transactional
    public Operation revoke(Long app, UUID id) {
        var row = row(app, id, true);
        if (row.get("submission_initiated_at") != null) {
            throw error(
                    "Submission has already begun; cancellation cannot undo it. Check its outcome.");
        }
        if (Set.of("CONFIRMED", "RECONCILED_NO_APPLICATION_CHANGE").contains(row.get("state"))) {
            throw error("The operation is already closed.");
        }
        jdbc.update(
                "update application_execution_operations set revoked_at=coalesce(revoked_at,now()) where id=?",
                id);
        update(
                id,
                "REVOKED",
                "Permission revoked. CareerOS will stop future execution; completed employer-side work is preserved.");
        return view(row(app, id, false));
    }

    public boolean canRecoverUploads(Long app, UUID id) {
        var value = row(app, id, false);
        return "INDETERMINATE".equals(value.get("state"))
                && value.get("revoked_at") == null
                && expiry(value).isAfter(OffsetDateTime.now())
                && value.get("submission_initiated_at") == null
                && Boolean.TRUE.equals(
                        jdbc.queryForObject(
                                "select exists(select 1 from application_execution_events where operation_id=? and stage='UPLOADS_VERIFIED') and exists(select 1 from provider_upload_operations where application_execution_operation_id=? and state='CONFIRMED') and not exists(select 1 from submission_authorizations where application_execution_operation_id=?) and (select count(*) from application_execution_events where operation_id=? and stage='RECOVERY_DISPATCHED')<2 and exists(select 1 from applications where id=? and status='SAVED' and application_date is null) and coalesce((select lock_state from application_locks where application_id=?),'NOT_SUBMITTED')='NOT_SUBMITTED'",
                                Boolean.class,
                                id,
                                id,
                                id,
                                id,
                                app,
                                app));
    }

    public void resumeAfterWorkerExit(Long app, UUID id) {
        if (canRecoverUploads(app, id)) {
            try {
                resume(app, id);
            } catch (BusinessValidationException stopped) {
                /* Consent or canonical state changed; preserve the stopped operation. */
            }
        }
    }

    public Operation resume(Long app, UUID id) {
        return transactions.execute(
                tx -> {
                    applications.lockForMaterialSelectionById(app).orElseThrow();
                    var previous = row(app, id, true);
                    if (canRecoverUploads(app, id)) {
                        continuation.requireScopedReady(app);
                        var approval =
                                approvals
                                        .findById(
                                                ((Number) previous.get("preparation_approval_id"))
                                                        .longValue())
                                        .orElseThrow();
                        var contract = continuation.scopedRecoveryContract(app);
                        var upload = uploads.latest(app);
                        if (!Objects.equals(contract.preparationApprovalId(), approval.getId())
                                || !Objects.equals(
                                        contract.executionAuthorizationId(),
                                        ((Number)
                                                        jdbc.queryForObject(
                                                                "select execution_authorization_id from provider_upload_operations where id=?",
                                                                Long.class,
                                                                upload.id()))
                                                .longValue())) {
                            throw error("The original preparation claim has been superseded.");
                        }
                        event(
                                id,
                                "RECOVERY_DISPATCHED",
                                "Restarting the existing execution to check current attachments.");
                        org.springframework.transaction.support.TransactionSynchronizationManager
                                .registerSynchronization(
                                        new org.springframework.transaction.support
                                                .TransactionSynchronization() {
                                            public void afterCommit() {
                                                continuation.launchScoped(
                                                        app, contract, upload.id());
                                            }
                                        });
                        return view(previous);
                    }
                    if (!view(previous).canResume()) {
                        throw error("Previous external work is not proven safe to resume.");
                    }
                    update(
                            id,
                            "AUTHORIZED",
                            "Resuming the same unbegun application execution under its original permission.");
                    requireCurrent(app, id);
                    var upload = uploads.latest(app);
                    uploads.retryStart(
                            app,
                            upload.id(),
                            new ProviderUploadOperationService.Authorize(upload.scopeHash(), true));
                    return view(row(app, id, false));
                });
    }

    @Transactional
    public void scopeChanged(Long app, UUID id, String message) {
        stopped(app, id, true);
        var row = row(app, id, true);
        if ("CHANGES_REQUIRED".equals(row.get("state"))) {
            update(
                    id,
                    "CHANGES_REQUIRED",
                    message.replaceAll("[\\r\\n]+", " ")
                            .substring(
                                    0,
                                    Math.min(500, message.replaceAll("[\\r\\n]+", " ").length())));
        }
    }

    @Transactional
    public void stopped(Long app, UUID id, boolean materialChange, String safeMessage) {
        stopped(app, id, materialChange);
        var current = row(app, id, true);
        if (safeMessage != null
                && !safeMessage.isBlank()
                && "INDETERMINATE".equals(current.get("state"))
                && current.get("submission_initiated_at") == null
                && !Boolean.TRUE.equals(
                        jdbc.queryForObject(
                                "select exists(select 1 from submission_authorizations where application_execution_operation_id=?)",
                                Boolean.class,
                                id))) {
            update(
                    id,
                    "INDETERMINATE",
                    safeMessage
                            .replaceAll("[\\r\\n]+", " ")
                            .substring(
                                    0,
                                    Math.min(
                                            500,
                                            safeMessage.replaceAll("[\\r\\n]+", " ").length())));
        }
    }

    @Transactional
    public void stopped(Long app, UUID id, boolean materialChange) {
        var row = row(app, id, true);
        if ("INDETERMINATE".equals(row.get("state")) && !materialChange) {
            return;
        }
        if (Set.of("CONFIRMED", "REVOKED", "CHANGES_REQUIRED", "RECONCILED_NO_APPLICATION_CHANGE")
                .contains(row.get("state"))) {
            return;
        }
        boolean safeStart =
                Boolean.TRUE.equals(
                        jdbc.queryForObject(
                                "select exists(select 1 from provider_upload_operations o join preparation_execution_authorizations a on a.id=o.execution_authorization_id where o.application_execution_operation_id=? and o.worker_acknowledged_at is null and a.begun_at is null and o.state='FAILED')",
                                Boolean.class,
                                id));
        update(
                id,
                row.get("submission_initiated_at") != null
                        ? "INDETERMINATE"
                        : materialChange
                                ? "CHANGES_REQUIRED"
                                : safeStart ? "FAILED" : "INDETERMINATE",
                row.get("submission_initiated_at") != null
                        ? "Submission outcome requires reconciliation. Do not submit again."
                        : materialChange
                                ? "The employer form differs from the approved application. Review changes before new permission."
                                : "Application execution stopped. Completed external work must be reconciled before continuation.");
    }

    private void continueBatches(Long app, UUID id) {
        if (jdbc.update(
                        "update application_execution_operations set batch_continuation_requested_at=now() where id=? and state='CONFIRMED' and batch_continuation_requested_at is null",
                        id)
                != 1) {
            return;
        }
        var ids = new LinkedHashSet<Long>();
        for (var upload :
                jdbc.queryForList(
                        "select scope_json from provider_upload_operations where application_execution_operation_id=?",
                        id)) {
            try {
                var scope =
                        new tools.jackson.databind.ObjectMapper()
                                .readTree(upload.get("scope_json").toString());
                for (var task : scope.get("sourceTasks")) {
                    var batch = task.get("batchId");
                    if (batch != null && !batch.isNull()) {
                        ids.add(batch.asLong());
                    }
                }
            } catch (Exception invalid) {
                throw error("Owning batch context is unavailable.");
            }
        }
        org.springframework.transaction.support.TransactionSynchronizationManager
                .registerSynchronization(
                        new org.springframework.transaction.support.TransactionSynchronization() {
                            public void afterCommit() {
                                try {
                                    if (!ids.isEmpty()) {
                                        continuationTransactions.executeWithoutResult(
                                                tx -> batches.resume(List.copyOf(ids)));
                                    }
                                } catch (RuntimeException failure) {
                                    continuationTransactions.executeWithoutResult(
                                            tx ->
                                                    jdbc.update(
                                                            "update application_execution_operations set batch_continuation_requested_at=null,safe_message=? where id=?",
                                                            "The employer confirmed submission; batch continuation needs recovery. Check Status to reconcile.",
                                                            id));
                                }
                            }
                        });
    }

    private boolean sameValue(Answer answer, String value) {
        try {
            var mapper = new tools.jackson.databind.ObjectMapper();
            var node = mapper.readTree(value);
            return switch (answer.inputType()) {
                case "TEXT" ->
                        node.isString() && Objects.equals(node.asString(), answer.approvedValue());
                case "NUMBER" ->
                        new BigDecimal(node.asString())
                                        .compareTo(new BigDecimal(answer.approvedValue()))
                                == 0;
                case "BOOLEAN" ->
                        node.isBoolean()
                                && Set.of("true", "false")
                                        .contains(
                                                answer.approvedValue()
                                                        .toLowerCase(java.util.Locale.ROOT))
                                && node.asBoolean() == Boolean.parseBoolean(answer.approvedValue());
                case "SINGLE_SELECT" -> {
                    var expected = mapper.readTree(answer.approvedValue());
                    if (expected.isNull()) {
                        yield node.isNull();
                    }
                    if (!expected.isObject() || !node.isObject()) {
                        yield false;
                    }
                    yield Objects.equals(
                                    node.path("externalOptionId").asString(),
                                    expected.path("externalOptionId").asString())
                            && Objects.equals(
                                    node.path("value").asString(),
                                    expected.path("value").asString());
                }
                default -> false;
            };
        } catch (Exception invalid) {
            return false;
        }
    }

    private boolean emptyValue(String value) {
        try {
            var node = new tools.jackson.databind.ObjectMapper().readTree(value);
            return node.isNull()
                    || node.isString() && node.asString().isEmpty()
                    || node.isBoolean() && !node.asBoolean()
                    || node.isArray() && node.isEmpty();
        } catch (Exception invalid) {
            return false;
        }
    }

    private Map<String, Object> row(Long app, UUID id, boolean lock) {
        var rows =
                jdbc.queryForList(
                        "select * from application_execution_operations where application_id=? and id=?"
                                + (lock ? " for update" : ""),
                        app,
                        id);
        if (rows.isEmpty()) {
            throw error("Application execution does not belong to this application.");
        }
        return rows.getFirst();
    }

    private Operation view(Map<String, Object> row) {
        try {
            String state = row.get("state").toString();
            String message = row.get("safe_message").toString();
            if (!Set.of(
                                    "CONFIRMED",
                                    "FAILED",
                                    "CHANGES_REQUIRED",
                                    "REVOKED",
                                    "RECONCILED_NO_APPLICATION_CHANGE")
                            .contains(state)
                    && !expiry(row).isAfter(OffsetDateTime.now())) {
                state = "INDETERMINATE";
                message =
                        "Execution permission expired. Check completed external work before continuing.";
            }
            return new Operation(
                    (UUID) row.get("id"),
                    state,
                    message,
                    expiry(row),
                    row.get("submission_initiated_at") == null
                            && !Set.of("CONFIRMED", "REVOKED", "RECONCILED_NO_APPLICATION_CHANGE")
                                    .contains(state),
                    canRecoverUploads(
                                            ((Number) row.get("application_id")).longValue(),
                                            (UUID) row.get("id"))
                                    && !continuation.hasOwnedWorker(
                                            ((Number) row.get("application_id")).longValue())
                            || Set.of("AUTHORIZED", "FAILED").contains(state)
                                    && row.get("revoked_at") == null
                                    && expiry(row).isAfter(OffsetDateTime.now())
                                    && uploads.latest(
                                                    ((Number) row.get("application_id"))
                                                            .longValue())
                                            .canRetryStart()
                                    && Boolean.TRUE.equals(
                                            jdbc.queryForObject(
                                                    "select exists(select 1 from provider_upload_operations o join preparation_execution_authorizations a on a.id=o.execution_authorization_id where o.application_execution_operation_id=? and o.state in ('AUTHORIZED','DISPATCHED','FAILED') and o.worker_acknowledged_at is null and a.begun_at is null)",
                                                    Boolean.class,
                                                    row.get("id"))),
                    new tools.jackson.databind.ObjectMapper()
                            .readValue(row.get("scope_json").toString(), Review.class));
        } catch (Exception invalid) {
            throw error("Stored application authorization is unavailable.");
        }
    }

    private OffsetDateTime expiry(Map<String, Object> row) {
        return ((java.sql.Timestamp) row.get("expires_at"))
                .toInstant()
                .atOffset(java.time.ZoneOffset.UTC);
    }

    private void update(UUID id, String stage, String message) {
        jdbc.update(
                "update application_execution_operations set state=?,safe_message=?,updated_at=now() where id=?",
                stage,
                message,
                id);
        event(id, stage, message);
    }

    private void event(UUID id, String stage, String message) {
        jdbc.update(
                "insert into application_execution_events(operation_id,stage,safe_message) values(?,?,?)",
                id,
                stage,
                message);
    }

    private String message(String stage) {
        return switch (stage) {
            case "PREPARING" -> "Preparing employer form.";
            case "FORM_INSPECTED" ->
                    "Checking the current employer form against approved information.";
            case "RESTORING_ANSWERS" -> "Restoring your approved answers.";
            case "UPLOADING_DOCUMENTS" -> "Uploading the selected documents.";
            case "UPLOADS_VERIFIED" ->
                    "Documents confirmed; checking the final application before submission.";
            default -> "Preparing the approved application.";
        };
    }

    private static String json(Object value) {
        try {
            return new tools.jackson.databind.ObjectMapper().writeValueAsString(value);
        } catch (Exception invalid) {
            throw new IllegalStateException(invalid);
        }
    }

    private static String hash(Object value) {
        try {
            return HexFormat.of()
                    .formatHex(
                            java.security.MessageDigest.getInstance("SHA-256")
                                    .digest(
                                            json(value)
                                                    .getBytes(
                                                            java.nio.charset.StandardCharsets
                                                                    .UTF_8)));
        } catch (Exception invalid) {
            throw new IllegalStateException(invalid);
        }
    }

    private static ApplicationExecutionScopeChangedException changed(String message) {
        return new ApplicationExecutionScopeChangedException(message);
    }

    private static BusinessValidationException error(String message) {
        return new BusinessValidationException(message);
    }
}

class ApplicationExecutionScopeChangedException extends BusinessValidationException {
    ApplicationExecutionScopeChangedException(String message) {
        super(message);
    }
}

@RestController
@RequestMapping("/api/applications/{app}/execution")
class ApplicationExecutionOperationController {
    private final ApplicationExecutionOperationService service;

    ApplicationExecutionOperationController(ApplicationExecutionOperationService service) {
        this.service = service;
    }

    @GetMapping("/review")
    ApplicationExecutionOperationService.Review review(@PathVariable Long app) {
        return service.review(app);
    }

    @GetMapping("/operations")
    ApplicationExecutionOperationService.Operation latest(@PathVariable Long app) {
        return service.latest(app);
    }

    @PostMapping("/operations")
    ApplicationExecutionOperationService.Operation authorize(
            @PathVariable Long app,
            @Valid @RequestBody ApplicationExecutionOperationService.Consent request) {
        return service.authorize(app, request);
    }

    @PostMapping("/operations/{id}/stage")
    void stage(
            @PathVariable Long app,
            @PathVariable UUID id,
            @Valid @RequestBody ApplicationExecutionOperationService.StageRequest request) {
        service.stage(app, id, request.stage());
    }

    @PostMapping("/operations/{id}/final-contract")
    SubmissionDtos.ExecutionContract finalContract(
            @PathVariable Long app,
            @PathVariable UUID id,
            @Valid @RequestBody ApplicationExecutionOperationService.FinalValidation request) {
        try {
            return service.finalizeContract(app, id, request);
        } catch (ApplicationExecutionScopeChangedException change) {
            service.scopeChanged(app, id, change.getMessage());
            throw change;
        }
    }

    @PostMapping("/operations/{id}/reconcile")
    ApplicationExecutionOperationService.Operation reconcile(
            @PathVariable Long app, @PathVariable UUID id) {
        return service.reconcile(app, id);
    }

    @GetMapping("/operations/{id}/recovery-documents")
    List<Map<String, Object>> recoveryDocuments(@PathVariable Long app, @PathVariable UUID id) {
        return service.recoveryDocuments(app, id);
    }

    @PostMapping("/operations/{id}/resume")
    ApplicationExecutionOperationService.Operation resume(
            @PathVariable Long app, @PathVariable UUID id) {
        return service.resume(app, id);
    }

    @PostMapping("/operations/{id}/revoke")
    ApplicationExecutionOperationService.Operation revoke(
            @PathVariable Long app, @PathVariable UUID id) {
        return service.revoke(app, id);
    }

    @PostMapping("/operations/{id}/stopped")
    void stopped(
            @PathVariable Long app,
            @PathVariable UUID id,
            @Valid @RequestBody ApplicationExecutionOperationService.StopRequest request) {
        if (request.materialChange()
                && request.safeMessage() != null
                && !request.safeMessage().isBlank()) {
            service.scopeChanged(app, id, request.safeMessage());
        } else {
            service.stopped(app, id, request.materialChange(), request.safeMessage());
        }
    }
}

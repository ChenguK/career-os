package com.chengukargbo.careeros.preparation;

import static com.chengukargbo.careeros.preparation.PreparationApprovalDtos.*;
import static com.chengukargbo.careeros.preparation.PreparationExecutionDtos.*;

import com.chengukargbo.careeros.automation.ApplicationAutomationService;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class SupervisedPreparationContinuationService {
    private com.chengukargbo.careeros.humanreview.OwnedSupervisedWorkerRegistry workers;
    private ProviderUploadOperationService uploadOperations;

    @org.springframework.beans.factory.annotation.Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbc;

    @org.springframework.beans.factory.annotation.Autowired
    void operations(
            @org.springframework.context.annotation.Lazy ProviderUploadOperationService value) {
        uploadOperations = value;
    }

    @org.springframework.beans.factory.annotation.Autowired
    void setWorkers(com.chengukargbo.careeros.humanreview.OwnedSupervisedWorkerRegistry value) {
        workers = value;
    }

    private com.chengukargbo.careeros.humanreview.SupervisedBrowserSessionService browserSessions;

    @org.springframework.beans.factory.annotation.Autowired
    void setBrowserSessions(
            com.chengukargbo.careeros.humanreview.SupervisedBrowserSessionService value) {
        browserSessions = value;
    }

    public record Result(
            String state,
            Long preparationApprovalId,
            Long executionAuthorizationId,
            Long approvedFieldPlanId,
            String message) {}

    private final AtsPreparationPlanService plans;
    private final PreparationApprovalService approvals;
    private final PreparationExecutionService executions;
    private final ApplicationAutomationService automation;
    private com.chengukargbo.careeros.humanreview.HumanInterventionRecoveryService recoveries;
    private com.chengukargbo.careeros.humanreview.HumanInterventionRecoveryOrchestrator
            recoveryOrchestrator;

    @org.springframework.beans.factory.annotation.Autowired
    void setRecoveries(
            com.chengukargbo.careeros.humanreview.HumanInterventionRecoveryService value) {
        recoveries = value;
    }

    @org.springframework.beans.factory.annotation.Autowired
    void setRecoveryOrchestrator(
            com.chengukargbo.careeros.humanreview.HumanInterventionRecoveryOrchestrator value) {
        recoveryOrchestrator = value;
    }

    private final Set<Long> launching = ConcurrentHashMap.newKeySet();
    private final Path workerDirectory;
    private final String nodeExecutable;

    SupervisedPreparationContinuationService(
            AtsPreparationPlanService plans,
            PreparationApprovalService approvals,
            PreparationExecutionService executions,
            ApplicationAutomationService automation,
            @Value("${careeros.worker.directory:../careeros-worker}") String workerDirectory,
            @Value("${careeros.worker.node:${CAREEROS_WORKER_NODE:node}}") String nodeExecutable) {
        this.plans = plans;
        this.approvals = approvals;
        this.executions = executions;
        this.automation = automation;
        this.workerDirectory = Path.of(workerDirectory).toAbsolutePath().normalize();
        this.nodeExecutable = nodeExecutable;
    }

    @org.springframework.beans.factory.annotation.Autowired
    private ApplicationPreparationService preparation;

    @org.springframework.beans.factory.annotation.Autowired
    private ApplicationPreparationSessionRepository preparationSessions;

    @org.springframework.beans.factory.annotation.Autowired
    private FormObservationSnapshotRepository observationSnapshots;

    @org.springframework.beans.factory.annotation.Autowired
    private PreparationSessionEventRepository preparationEvents;

    @org.springframework.beans.factory.annotation.Autowired
    private com.chengukargbo.careeros.applications.ApplicationRepository applicationRecords;

    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public boolean canRestoreLocalReview(Long app) {
        var plan = plans.get(app);
        if (!plan.summary().automationReady()
                || plan.summary().blockedRequired() != 0
                || hasOwnedWorker(app)) {
            return false;
        }
        return Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "select exists(select 1 from application_preparation_sessions s join form_observation_snapshots snap on snap.preparation_session_id=s.id where s.application_id=? and snap.id=? and s.checkpoint_snapshot_hash=snap.snapshot_fingerprint and s.id=(select id from application_preparation_sessions where application_id=s.application_id order by created_at desc,id desc limit 1) and "
                                + ProviderUploadOperationService.preInteractionRetryProven("s")
                                + ")",
                        Boolean.class,
                        app,
                        plan.snapshotId()));
    }

    @org.springframework.beans.factory.annotation.Autowired
    private org.springframework.transaction.PlatformTransactionManager checkpointTransactions;

    public synchronized Result restoreLocalReview(Long app) {
        return new org.springframework.transaction.support.TransactionTemplate(
                        checkpointTransactions)
                .execute(tx -> restoreLocalReviewTransaction(app));
    }

    private Result restoreLocalReviewTransaction(Long app) {
        applicationRecords
                .lockForMaterialSelectionById(app)
                .orElseThrow(() -> new BusinessValidationException("Application not found"));
        if (!canRestoreLocalReview(app)) {
            throw new BusinessValidationException(
                    "A safe pre-interaction retry checkpoint is unavailable. Review the current failure; do not repeat an uncertain employer action.");
        }
        var source =
                observationSnapshots
                        .findByIdAndFormTargetApplicationId(plans.get(app).snapshotId(), app)
                        .orElseThrow();
        preparation.retrySavedCheckpoint(app);
        var session =
                preparationSessions
                        .findFirstByApplicationIdOrderByCreatedAtDescIdDesc(app)
                        .orElseThrow();
        var saved =
                observationSnapshots.saveAndFlush(
                        source.copyForRetry(session, source.getSequenceNumber() + 1));
        session.restoreSavedReviewCheckpoint(saved.getSnapshotFingerprint());
        preparationSessions.saveAndFlush(session);
        preparationEvents.saveAndFlush(
                new PreparationSessionEvent(
                        session,
                        PreparationEnums.EventType.SESSION_PAUSED,
                        true,
                        "Saved preparation restored after a verified pre-interaction failure. No employer inspection or execution occurred; the next continuation requires fresh authorization.",
                        "application",
                        null));
        return new Result(
                "REVIEW_RESTORED",
                null,
                null,
                null,
                "Your saved answers and documents are ready. Continue to authorize a fresh preparation attempt.");
    }

    public synchronized Result continueReady(Long applicationId) {
        var plan = plans.get(applicationId);
        if (!plan.summary().automationReady() || plan.summary().blockedRequired() != 0) {
            return new Result(
                    "INPUT_REQUIRED",
                    null,
                    null,
                    null,
                    plan.summary().blockedRequired()
                            + " required answer(s) remain before CareerOS can resume this application.");
        }
        if (launching.contains(applicationId)) {
            return new Result(
                    "STARTING",
                    null,
                    null,
                    null,
                    "CareerOS is already preparing this application.");
        }
        verifyWorkerRuntime();
        automation.authoritativePreparationReady(applicationId);
        Response approval = approvals.status(applicationId);
        Contract execution;
        boolean completedReviewContinuation =
                approval.status() == Status.EXECUTED || approval.status() == Status.STALE;
        if (completedReviewContinuation) {
            execution = executions.completedSupervisedContinuation(applicationId);
            var operation =
                    recoveries.startCompletedReviewReconstruction(
                            applicationId,
                            "completed-review-reconstruction",
                            "CAREEROS_USER_GESTURE");
            recoveryOrchestrator.dispatch(
                    applicationId, operation.sourceTaskId(), operation.operationId());
            return new Result(
                    "STARTING",
                    execution.preparationApprovalId(),
                    execution.executionAuthorizationId(),
                    execution.approvedFieldPlanId(),
                    "Preparing application…");
        } else {
            if (approval.status() != Status.CURRENT || !approval.executable()) {
                approval =
                        approvals.approve(
                                applicationId, new ApproveRequest(planHash(applicationId), true));
            }
            execution =
                    executions.authorizeForSupervisedContinuation(
                            applicationId,
                            new ResumeRequest(
                                    approval.sessionId(),
                                    approval.approvalId(),
                                    approval.approvedPlanHash()));
        }
        launch(applicationId, execution, false);
        return new Result(
                "STARTING",
                execution.preparationApprovalId(),
                execution.executionAuthorizationId(),
                execution.approvedFieldPlanId(),
                "Preparing application…");
    }

    public record SelectedDocument(Long id, String filename) {}

    public record ContinueFieldsRequest(
            @jakarta.validation.constraints.NotBlank String expectedPlanHash,
            @jakarta.validation.constraints.AssertTrue boolean acknowledged,
            Boolean prepareDocuments,
            java.util.List<SelectedDocument> documents) {
        public ContinueFieldsRequest(String hash, boolean acknowledged) {
            this(hash, acknowledged, false, null);
        }
    }

    /** Fresh preparation consent; document consent delegates to the existing upload path. Never authorizes submission. */
    public synchronized Result continueApprovedFields(Long app, ContinueFieldsRequest request) {
        if (canRestoreLocalReview(app)) {
            var contents = approvals.checkpointContents(app);
            var items = plans.get(app).items();
            if (!request.acknowledged()
                    || !java.util.Objects.equals(
                            approvals.status(app).currentPlanHash(), request.expectedPlanHash())) {
                throw new BusinessValidationException(
                        "The current preparation changed. Review it before continuing.");
            }
            restoreLocalReview(app);
            if (!contents.equals(approvals.checkpointContents(app))
                    || !items.equals(plans.get(app).items())) {
                throw new BusinessValidationException(
                        "The saved answers or documents changed. Review the current preparation before authorizing it.");
            }
            request =
                    new ContinueFieldsRequest(
                            planHash(app), true, request.prepareDocuments(), request.documents());
        }
        if (!request.acknowledged()
                || !java.util.Objects.equals(planHash(app), request.expectedPlanHash())) {
            throw new BusinessValidationException(
                    "The current preparation changed. Review it before continuing.");
        }
        var plan = plans.get(app);
        if (!plan.summary().automationReady() || plan.summary().blockedRequired() != 0) {
            throw new BusinessValidationException(
                    "Required application preparation is incomplete.");
        }
        if (Boolean.TRUE.equals(request.prepareDocuments())) {
            var selected =
                    plan.items().stream()
                            .filter(
                                    i ->
                                            i.kind() == AtsPreparationPlanDtos.ItemKind.UPLOAD
                                                    && i.artifactId() != null
                                                    && i.status()
                                                            == AtsPreparationPlanDtos.ItemStatus
                                                                    .READY)
                            .map(i -> new SelectedDocument(i.artifactId(), i.artifactName()))
                            .toList();
            if (selected.isEmpty()
                    || request.documents() == null
                    || !new java.util.HashSet<>(selected)
                            .equals(new java.util.HashSet<>(request.documents()))) {
                throw new BusinessValidationException(
                        "Selected documents changed. Review their filenames before authorizing preparation.");
            }
        }
        verifyWorkerRuntime();
        try {
            if (!java.nio.file.Files.readString(workerDirectory.resolve("dist/index.js"))
                    .contains("CAREEROS_FIELDS_ONLY_SESSION_ID")) {
                throw new BusinessValidationException(
                        "Rebuild the worker before continuing approved answers.");
            }
        } catch (IOException missing) {
            throw new BusinessValidationException("Approved-answer worker is unavailable.");
        }
        if (Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "select exists(select 1 from application_execution_operations where application_id=? and state in ('AUTHORIZED','PREPARING','FORM_INSPECTED','RESTORING_ANSWERS','UPLOADING_DOCUMENTS','UPLOADS_VERIFIED','FINAL_FORM_VALIDATED','SUBMISSION_INITIATED')) or exists(select 1 from provider_upload_operations where application_id=? and state in ('AUTHORIZED','DISPATCHED','RUNNING','UPLOAD_ATTEMPTED'))",
                        Boolean.class,
                        app,
                        app))) {
            throw new BusinessValidationException(
                    "An employer action is already active. Check its status before starting another browser.");
        }
        var current = browserSessions.active(app);
        if (current != null) {
            boolean supersededApplicant =
                    Boolean.TRUE.equals(
                            jdbc.queryForObject(
                                    "select exists(select 1 from supervised_browser_sessions s join human_intervention_events e on e.supervised_browser_session_id=s.id where s.opaque_id=? and e.event_type='APPLICANT_LED_ENTRY' and s.preparation_session_id<>(select id from application_preparation_sessions where application_id=? order by created_at desc,id desc limit 1)) and not exists(select 1 from human_intervention_events e join supervised_browser_sessions s on s.id=e.supervised_browser_session_id where s.opaque_id=? and e.event_type='MANUAL_SUBMISSION_CONSENT')",
                                    Boolean.class,
                                    current.sessionId(),
                                    app,
                                    current.sessionId()));
            if (!supersededApplicant) {
                throw new BusinessValidationException(
                        "Another browser session is active. Return to it or close it before starting current preparation.");
            }
            browserSessions.retireSupersededApplicant(current.sessionId());
            workers.stop(app);
            launching.remove(app);
        }
        if (hasOwnedWorker(app)) {
            throw new BusinessValidationException("An application worker is still active.");
        }
        automation.authoritativePreparationReady(app);
        var approval = approvals.approve(app, new ApproveRequest(request.expectedPlanHash(), true));
        if (Boolean.TRUE.equals(request.prepareDocuments())) {
            var operation = uploadOperations.prepareSelectedDocuments(app, request.documents());
            var dispatch =
                    jdbc.queryForMap(
                            "select execution_authorization_id,approved_field_plan_id from provider_upload_operations where id=?",
                            operation.id());
            return new Result(
                    "STARTING",
                    approval.approvalId(),
                    ((Number) dispatch.get("execution_authorization_id")).longValue(),
                    ((Number) dispatch.get("approved_field_plan_id")).longValue(),
                    "CareerOS will fill approved answers and upload the disclosed documents, then pause for review. Nothing will be submitted.");
        }
        var contract =
                executions.authorize(
                        app,
                        new ResumeRequest(
                                approval.sessionId(),
                                approval.approvalId(),
                                approval.approvedPlanHash()));
        var browser = browserSessions.createExclusive(app, contract.sessionId());
        browserSessions.requireController(browser.sessionId(), app);
        launchApprovedAnswers(app, contract, browser.sessionId());
        return new Result(
                "STARTING",
                contract.preparationApprovalId(),
                contract.executionAuthorizationId(),
                contract.approvedFieldPlanId(),
                "CareerOS will fill supported approved answers only. Upload and submission require separate authorization.");
    }

    public void launchApprovedAnswers(Long app, Contract contract, String browserId) {
        launch(app, contract, false, null, browserId);
    }

    public void requireApplicantLedRuntime() {
        verifyWorkerRuntime();
        try {
            if (!java.nio.file.Files.readString(workerDirectory.resolve("dist/index.js"))
                    .contains("CAREEROS_APPLICANT_LED_SESSION_ID")) {
                throw new BusinessValidationException(
                        "Rebuild the worker before applicant-led completion.");
            }
        } catch (IOException error) {
            throw new BusinessValidationException("Applicant-led worker is unavailable.");
        }
    }

    public static final String DEFAULT_WORKER_API_ORIGIN = "http://127.0.0.1:8080";

    @org.springframework.beans.factory.annotation.Value(
            "${careeros.worker.applicant-led-api-url:" + DEFAULT_WORKER_API_ORIGIN + "}")
    private String applicantLedApiUrl = DEFAULT_WORKER_API_ORIGIN;

    static String applicantLedApiOrigin(String configured) {
        java.net.URI uri;
        try {
            uri = java.net.URI.create(configured);
        } catch (IllegalArgumentException invalid) {
            throw new BusinessValidationException("Invalid applicant-led worker API origin.");
        }
        if (!"http".equals(uri.getScheme())
                || !"127.0.0.1".equals(uri.getHost())
                || uri.getPort() < 1
                || uri.getPort() > 65535
                || uri.getUserInfo() != null
                || !"".equals(uri.getRawPath())
                || uri.getRawQuery() != null
                || uri.getRawFragment() != null) {
            throw new BusinessValidationException(
                    "Applicant-led worker API origin must be an explicit loopback HTTP port.");
        }
        return uri.toString();
    }

    public void launchApplicantLed(Long app, String sessionId, Long preparationId) {
        String apiOrigin = applicantLedApiOrigin(applicantLedApiUrl);
        if (!launching.add(app)) {
            throw new BusinessValidationException("A provider worker is already active.");
        }
        try {
            var builder =
                    new ProcessBuilder(nodeExecutable, "dist/index.js")
                            .directory(workerDirectory.toFile())
                            .inheritIO();
            var env = builder.environment();
            env.keySet().removeIf(key -> key.startsWith("CAREEROS_"));
            env.put("CAREEROS_API_URL", apiOrigin);
            env.put("CAREEROS_APPLICATION_ID", app.toString());
            env.put("CAREEROS_APPLICANT_LED_SESSION_ID", sessionId);
            var process = builder.start();
            workers.register(
                    app,
                    process,
                    () ->
                            browserSessions.terminal(
                                    sessionId,
                                    "FAILED",
                                    "WORKER_PROCESS_EXITED",
                                    "Applicant-led browser worker exited"));
            Thread.ofVirtual()
                    .start(
                            () -> {
                                try {
                                    process.waitFor();
                                } catch (InterruptedException error) {
                                    Thread.currentThread().interrupt();
                                } finally {
                                    launching.remove(app);
                                }
                            });
        } catch (IOException error) {
            launching.remove(app);
            browserSessions.terminal(
                    sessionId,
                    "FAILED",
                    "WORKER_LAUNCH_FAILED",
                    "Applicant-led browser could not start");
            throw new BusinessValidationException("Applicant-led browser could not start.");
        }
    }

    private String planHash(Long applicationId) {
        return approvals.currentPlanHash(applicationId);
    }

    public void requireScopedRuntime() {
        if (!java.nio.file.Files.isRegularFile(workerDirectory.resolve("dist/index.js"))) {
            throw new BusinessValidationException(
                    "The CareerOS provider worker must be built before upload can start.");
        }
        try {
            if (!java.nio.file.Files.readString(workerDirectory.resolve("dist/index.js"))
                    .contains("CAREEROS_PROVIDER_UPLOAD_OPERATION_ID")) {
                throw new BusinessValidationException(
                        "Rebuild the CareerOS provider worker to enable scoped document upload.");
            }
        } catch (IOException failure) {
            throw new BusinessValidationException("The scoped provider worker is unavailable.");
        }
        verifyWorkerRuntime();
    }

    public void requireFullRuntime() {
        requireScopedRuntime();
        try {
            if (!java.nio.file.Files.readString(workerDirectory.resolve("dist/index.js"))
                            .contains("APPLICATION_EXECUTION_CLAIM_V1")
                    || !java.nio.file.Files.readString(
                                    workerDirectory.resolve("dist/continuousSessionWorker.js"))
                            .contains("applicationExecutionFinalContract")) {
                throw new BusinessValidationException(
                        "Rebuild the CareerOS worker before full application submission is available.");
            }
        } catch (IOException failure) {
            throw new BusinessValidationException(
                    "The full application execution worker is unavailable.");
        }
    }

    @org.springframework.beans.factory.annotation.Autowired
    private org.springframework.beans.factory.ObjectProvider<ApplicationExecutionOperationService>
            applicationExecutionsProvider;

    public boolean hasOtherOwnedWorker(Long app, Long pid) {
        return workers != null && workers.hasOtherLiveWorker(app, pid);
    }

    public boolean hasOwnedWorker(Long app) {
        return launching.contains(app) || workers != null && workers.hasLiveWorker(app);
    }

    public void requireScopedReady(Long app) {
        if (launching.contains(app) || workers != null && workers.hasLiveWorker(app)) {
            throw new BusinessValidationException(
                    "CareerOS already owns a live provider session for this application. Complete or reconcile it first.");
        }
        requireScopedRuntime();
    }

    public Contract scopedRecoveryContract(Long app) {
        requireScopedReady(app);
        try {
            if (!java.nio.file.Files.readString(workerDirectory.resolve("dist/index.js"))
                    .contains("APPLICATION_EXECUTION_RECOVERY_V1")) {
                throw new BusinessValidationException(
                        "Rebuild the CareerOS worker before attachment recovery is available.");
            }
        } catch (IOException unavailable) {
            throw new BusinessValidationException("The attachment recovery worker is unavailable.");
        }
        var session =
                preparationSessions
                        .findFirstByApplicationIdOrderByCreatedAtDescIdDesc(app)
                        .orElseThrow(
                                () ->
                                        new BusinessValidationException(
                                                "Preparation checkpoint is unavailable"));
        if (session.getState() != PreparationEnums.SessionState.READY_FOR_REVIEW) {
            throw new BusinessValidationException("The completed preparation checkpoint changed");
        }
        return executions.completedSupervisedContinuation(app);
    }

    public Contract scopedRetryContract(Long app, Long approvalId, String hash) {
        requireScopedReady(app);
        var approval = approvals.status(app);
        if (approval.status() != Status.CURRENT
                || !java.util.Objects.equals(approval.approvalId(), approvalId)
                || !java.util.Objects.equals(approval.approvedPlanHash(), hash)) {
            throw new BusinessValidationException(
                    "The previous approved upload scope is no longer current.");
        }
        return executions.authorizeForSupervisedContinuation(
                app, new ResumeRequest(approval.sessionId(), approvalId, hash));
    }

    public Contract scopedContract(Long applicationId, Long approvalId, String hash) {
        var approval = approvals.status(applicationId);
        if (approval.status() != Status.CURRENT
                || !java.util.Objects.equals(approval.approvalId(), approvalId)
                || !java.util.Objects.equals(approval.approvedPlanHash(), hash)
                || !plans.get(applicationId).summary().automationReady()) {
            throw new BusinessValidationException(
                    "The preparation scope changed. Refresh before authorizing upload.");
        }
        requireScopedRuntime();
        automation.authoritativePreparationReady(applicationId);
        return executions.authorizeForSupervisedContinuation(
                applicationId, new ResumeRequest(approval.sessionId(), approvalId, hash));
    }

    public void launchScoped(Long applicationId, Contract contract, java.util.UUID operationId) {
        launch(applicationId, contract, false, operationId);
    }

    private void verifyWorkerRuntime() {
        try {
            Process process =
                    new ProcessBuilder(nodeExecutable, "--version")
                            .redirectErrorStream(true)
                            .start();
            String version =
                    new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8)
                            .trim();
            int exit = process.waitFor();
            int major =
                    version.matches("v[0-9]+\\..*")
                            ? Integer.parseInt(version.substring(1, version.indexOf('.')))
                            : -1;
            if (exit != 0 || major < 20) {
                throw new BusinessValidationException(
                        "CareerOS supervised preparation requires Node.js 20 or newer; configured runtime reported "
                                + (version.isBlank() ? "no version" : version));
            }
        } catch (IOException failure) {
            throw new BusinessValidationException(
                    "CareerOS could not start the configured worker runtime: "
                            + failure.getMessage());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new BusinessValidationException(
                    "CareerOS worker runtime validation was interrupted");
        }
    }

    private void launch(
            Long applicationId, Contract contract, boolean completedReviewContinuation) {
        launch(applicationId, contract, completedReviewContinuation, null);
    }

    private void launch(
            Long applicationId,
            Contract contract,
            boolean completedReviewContinuation,
            java.util.UUID operationId) {
        launch(applicationId, contract, completedReviewContinuation, operationId, null);
    }

    private void launch(
            Long applicationId,
            Contract contract,
            boolean completedReviewContinuation,
            java.util.UUID operationId,
            String fieldsOnlyBrowser) {
        if (!launching.add(applicationId)) {
            if (operationId != null) {
                throw new BusinessValidationException(
                        "Another provider worker is already active for this application.");
            }
            return;
        }
        try {
            ProcessBuilder builder =
                    new ProcessBuilder(nodeExecutable, "dist/index.js")
                            .directory(workerDirectory.toFile())
                            .inheritIO();
            var env = builder.environment();
            env.keySet().removeIf(key -> key.startsWith("CAREEROS_"));
            if (operationId != null) {
                env.put("CAREEROS_PROVIDER_UPLOAD_OPERATION_ID", operationId.toString());
                var root =
                        jdbc.queryForObject(
                                "select application_execution_operation_id from provider_upload_operations where id=?",
                                java.util.UUID.class,
                                operationId);
                if (root != null) {
                    requireFullRuntime();
                    env.put("CAREEROS_APPLICATION_EXECUTION_OPERATION_ID", root.toString());
                }
            }
            env.put("CAREEROS_API_URL", DEFAULT_WORKER_API_ORIGIN);
            env.put("CAREEROS_APPLICATION_ID", applicationId.toString());
            env.put("CAREEROS_SUPERVISED_CONTINUATION", "true");
            if (completedReviewContinuation) {
                env.put("CAREEROS_COMPLETED_REVIEW_CONTINUATION", "true");
            }
            env.put("CAREEROS_SESSION_ID", contract.sessionId().toString());
            env.put("CAREEROS_SNAPSHOT_ID", contract.snapshotId().toString());
            env.put(
                    "CAREEROS_PREPARATION_APPROVAL_ID",
                    contract.preparationApprovalId().toString());
            env.put(
                    "CAREEROS_EXECUTION_AUTHORIZATION_ID",
                    contract.executionAuthorizationId().toString());
            env.put("CAREEROS_APPROVED_FIELD_PLAN_ID", contract.approvedFieldPlanId().toString());
            env.put("CAREEROS_APPROVED_PLAN_HASH", contract.planHash());
            boolean fullApplication =
                    env.containsKey("CAREEROS_APPLICATION_EXECUTION_OPERATION_ID");
            var materials =
                    contract.materials().stream()
                            .filter(
                                    material ->
                                            material.required()
                                                    || fullApplication
                                                            && material.materialId() != null)
                            .toList();
            if (materials.isEmpty()) {
                throw new BusinessValidationException(
                        "A current approved required material is required");
            }
            env.put(
                    "CAREEROS_MATERIAL_UPLOADS",
                    materials.stream()
                            .map(
                                    value ->
                                            value.materialId()
                                                    + "|"
                                                    + value.materialType()
                                                    + "|"
                                                    + value.externalId())
                            .collect(java.util.stream.Collectors.joining(";")));
            materials.stream()
                    .filter(value -> "RESUME".equals(value.materialType()))
                    .findFirst()
                    .ifPresent(
                            resume ->
                                    env.put(
                                            "CAREEROS_CAREER_MATERIAL_ID",
                                            resume.materialId().toString()));
            env.put(
                    "CAREEROS_OPTIONAL_EXTERNAL_IDS",
                    String.join(",", contract.intentionallyUnmappedOptionalIds()));
            if (fieldsOnlyBrowser != null) {
                var allowed =
                        Set.of(
                                "CAREEROS_API_URL",
                                "CAREEROS_APPLICATION_ID",
                                "CAREEROS_SESSION_ID",
                                "CAREEROS_PREPARATION_APPROVAL_ID",
                                "CAREEROS_APPROVED_PLAN_HASH");
                env.keySet().removeIf(key -> key.startsWith("CAREEROS_") && !allowed.contains(key));
                env.put("CAREEROS_FIELDS_ONLY_SESSION_ID", fieldsOnlyBrowser);
            }
            Process process = builder.start();
            if (workers != null) {
                workers.register(
                        applicationId,
                        process,
                        () -> {
                            if (browserSessions != null) {
                                if (fieldsOnlyBrowser == null) {
                                    browserSessions.failActive(
                                            applicationId,
                                            contract.sessionId(),
                                            "WORKER_PROCESS_EXITED",
                                            "Owned supervised worker process exited before lifecycle completion");
                                } else {
                                    browserSessions.terminal(
                                            fieldsOnlyBrowser,
                                            "FAILED",
                                            "WORKER_PROCESS_EXITED",
                                            "Approved-answer worker exited");
                                }
                            }
                            if (operationId != null && uploadOperations != null) {
                                launching.remove(applicationId);
                                uploadOperations.fail(applicationId, operationId);
                                var root =
                                        jdbc.queryForObject(
                                                "select application_execution_operation_id from provider_upload_operations where id=?",
                                                java.util.UUID.class,
                                                operationId);
                                if (root != null) {
                                    var executions = applicationExecutionsProvider.getIfAvailable();
                                    if (executions != null) {
                                        executions.resumeAfterWorkerExit(applicationId, root);
                                    }
                                }
                            }
                        });
            }
            Thread.ofVirtual()
                    .start(
                            () -> {
                                try {
                                    process.waitFor();
                                } catch (InterruptedException interrupted) {
                                    Thread.currentThread().interrupt();
                                } finally {
                                    launching.remove(applicationId);
                                }
                            });
        } catch (IOException failure) {
            launching.remove(applicationId);
            throw new BusinessValidationException(
                    "CareerOS could not start the supervised worker: " + failure.getMessage());
        }
    }
}

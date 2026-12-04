package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.applications.ApplicationRepository;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.materials.CareerMaterialRepository;
import com.chengukargbo.careeros.materials.MaterialContentVerificationService;
import com.chengukargbo.careeros.writing.ApplicationCoverLetterSelectionService;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.*;

/** Disclosure is not permission. This projection never creates authority or starts a worker. */
@Service
@Transactional(readOnly = true)
public class ProviderUploadReadinessService {
    public record Document(
            Long materialId,
            String materialType,
            String filename,
            long bytes,
            String sha256,
            boolean verified) {}

    public record Blocker(String code, String message) {}

    public record SourceTask(Long taskId, Long batchId) {}

    public record Assessment(
            Long applicationId,
            String employer,
            String destinationUrl,
            String provider,
            Long preparationApprovalId,
            List<Document> documents,
            boolean canAuthorize,
            List<Blocker> blockers,
            String scopeHash,
            List<SourceTask> sourceTasks) {}

    @org.springframework.beans.factory.annotation.Autowired
    private SubmissionProviderPolicyRegistry submissionProviders;

    private final ApplicationRepository applications;
    private final PreparationApprovalRepository approvals;
    private final PreparationApprovalService approvalStatus;
    private final CareerMaterialRepository materials;
    private final MaterialContentVerificationService verification;
    private final ApplicationCoverLetterSelectionService coverLetters;
    private final MaterialUploadAuthorizationService uploads;
    private AtsPreparationPlanService plans;
    private MaterialUploadProviderPolicyRegistry policies;
    private ObservedMaterialRequirementRepository requirements;
    private SupervisedPreparationContinuationService continuation;
    private com.chengukargbo.careeros.automation.ApplicationAutomationService automation;

    @org.springframework.beans.factory.annotation.Autowired
    private HistoricalExecutionInheritanceService inheritedHistory;

    private org.springframework.jdbc.core.JdbcTemplate jdbc;

    @org.springframework.beans.factory.annotation.Autowired
    void jdbc(org.springframework.jdbc.core.JdbcTemplate value) {
        jdbc = value;
    }

    @org.springframework.beans.factory.annotation.Autowired
    void executionReadiness(
            AtsPreparationPlanService plans,
            MaterialUploadProviderPolicyRegistry policies,
            ObservedMaterialRequirementRepository requirements,
            SupervisedPreparationContinuationService continuation,
            com.chengukargbo.careeros.automation.ApplicationAutomationService automation) {
        this.plans = plans;
        this.policies = policies;
        this.requirements = requirements;
        this.continuation = continuation;
        this.automation = automation;
    }

    public ProviderUploadReadinessService(
            ApplicationRepository applications,
            PreparationApprovalRepository approvals,
            PreparationApprovalService approvalStatus,
            CareerMaterialRepository materials,
            MaterialContentVerificationService verification,
            ApplicationCoverLetterSelectionService coverLetters,
            MaterialUploadAuthorizationService uploads) {
        this.applications = applications;
        this.approvals = approvals;
        this.approvalStatus = approvalStatus;
        this.materials = materials;
        this.verification = verification;
        this.coverLetters = coverLetters;
        this.uploads = uploads;
    }

    public Assessment get(Long applicationId) {
        return assess(applicationId, false);
    }

    public Assessment getFull(Long applicationId) {
        return assess(applicationId, true);
    }

    private Assessment assess(Long applicationId, boolean includeApprovedOptional) {
        var application =
                applications
                        .findById(applicationId)
                        .orElseThrow(
                                () -> new BusinessValidationException("Application not found"));
        String employer =
                application.getJobOpportunity().getCompany() == null
                        ? null
                        : application.getJobOpportunity().getCompany().getName();
        var approval =
                approvals
                        .findFirstByApplicationIdOrderByVersionNumberDescIdDesc(applicationId)
                        .orElse(null);
        var documents = new ArrayList<Document>();
        var blockers = new ArrayList<Blocker>();
        if (inheritedHistory != null && inheritedHistory.blocked(applicationId)) {
            blockers.add(
                    new Blocker(
                            "HISTORICAL_REQUISITION_BLOCK",
                            "Historical employer activity for this applicant and requisition must be reconciled before upload."));
        }
        if (jdbc != null
                && Boolean.TRUE.equals(
                        jdbc.queryForObject(
                                "select exists(select 1 from provider_form_inspections where application_id=? and state in ('AUTHORIZED','DISPATCHED','RUNNING'))",
                                Boolean.class,
                                applicationId))) {
            blockers.add(
                    new Blocker(
                            "FORM_INSPECTION_ACTIVE",
                            "Wait for the read-only employer inspection to finish before authorizing execution."));
        }
        if (employer == null || employer.isBlank()) {
            blockers.add(
                    new Blocker(
                            "EMPLOYER_UNVERIFIED",
                            "The destination employer needs to be identified before documents can be sent outside CareerOS."));
        }
        List<SourceTask> sourceTasks =
                jdbc == null
                        ? List.of()
                        : jdbc
                                .queryForList(
                                        "select id,batch_id from application_human_review_tasks where application_id=? and state<>'RESOLVED' and external_control_id='CAREEROS_PROVIDER_UPLOAD_AUTHORITY' order by id",
                                        applicationId)
                                .stream()
                                .map(
                                        t ->
                                                new SourceTask(
                                                        ((Number) t.get("id")).longValue(),
                                                        t.get("batch_id") == null
                                                                ? null
                                                                : ((Number) t.get("batch_id"))
                                                                        .longValue()))
                                .toList();
        String destination =
                approval == null
                        ? null
                        : approval.getSession().getFormTarget().getNormalizedFormUrl();
        // A host is disclosed as a host, not asserted to be an adapter identity.
        String provider = null;
        if (!includeApprovedOptional && destination != null) {
            try {
                provider = java.net.URI.create(destination).getHost();
            } catch (IllegalArgumentException ignored) {
            }
        }
        if (includeApprovedOptional && approval != null && submissionProviders != null) {
            try {
                provider =
                        submissionProviders
                                .observed(
                                        approval.getSession().getFormTarget(),
                                        approval.getSnapshot())
                                .provider();
            } catch (BusinessValidationException unknown) {
                /* Missing provider evidence is separate from selected documents. */
            }
        }
        if (approval != null
                && jdbc != null
                && Boolean.TRUE.equals(
                        jdbc.queryForObject(
                                "select exists(select 1 from provider_upload_operations o join provider_upload_recovery_resolutions r on r.operation_id=o.id where o.application_id=? and o.preparation_approval_id=?)",
                                Boolean.class,
                                applicationId,
                                approval.getId()))) {
            blockers.add(
                    new Blocker(
                            "FRESH_PREPARATION_APPROVAL_REQUIRED",
                            "Review a refreshed form and approve the new preparation before a new execution."));
        }
        if (approval == null) {
            blockers.add(
                    new Blocker(
                            "PREPARATION_APPROVAL_MISSING",
                            "CareerOS needs a current preparation approval before it can offer employer upload."));
        } else {
            var status = approvalStatus.status(applicationId);
            if (status.status() != PreparationApprovalDtos.Status.CURRENT
                    && status.status() != PreparationApprovalDtos.Status.EXECUTED) {
                blockers.add(
                        new Blocker(
                                "PREPARATION_APPROVAL_NOT_CURRENT",
                                "The preparation approval needs reconciliation. Your saved answers and documents are preserved."));
            }
            for (var item :
                    approval.getItems().stream()
                            .filter(
                                    i ->
                                            (i.isRequired() || includeApprovedOptional)
                                                    && "UPLOAD".equals(i.getItemKind())
                                                    && i.getMaterialId() != null)
                            .toList()) {
                var material = materials.findById(item.getMaterialId()).orElse(null);
                if (material == null) {
                    blockers.add(
                            new Blocker(
                                    "MATERIAL_UNAVAILABLE",
                                    "An approved document is no longer available. No upload was started."));
                    continue;
                }
                boolean verified =
                        material.isActive()
                                && material.getDeletedAt() == null
                                && Objects.equals(
                                        item.getMaterialStorageKey(), material.getStorageKey())
                                && Objects.equals(
                                        item.getMaterialFileSize(), material.getFileSize())
                                && item.getMaterialUpdatedAt() != null
                                && item.getMaterialUpdatedAt()
                                        .toInstant()
                                        .equals(material.getUpdatedAt().toInstant());
                String filename = material.getOriginalFilename();
                if ("RESUME".equals(item.getMaterialType())) {
                    verified &=
                            application.getResumeMaterial() != null
                                    && Objects.equals(
                                            application.getResumeMaterial().getId(),
                                            material.getId());
                } else if ("COVER_LETTER".equals(item.getMaterialType())) {
                    var selected =
                            coverLetters.current(
                                    applicationId, null, Math.max(1L, material.getFileSize()));
                    verified &=
                            selected.ready()
                                    && Objects.equals(selected.materialId(), material.getId());
                    if (Objects.equals(selected.materialId(), material.getId())) {
                        filename = selected.deliveryFilename();
                    }
                } else {
                    verified = false;
                    blockers.add(
                            new Blocker(
                                    "MATERIAL_CAPABILITY_UNSUPPORTED",
                                    "This approved document type has no supported exact upload execution capability."));
                }
                verified &=
                        verification
                                .verify(
                                        new MaterialContentVerificationService.Expected(
                                                material.getId(),
                                                material.getStorageKey(),
                                                material.getFileSize(),
                                                material.getContentSha256()))
                                .verified();
                documents.add(
                        new Document(
                                material.getId(),
                                item.getMaterialType(),
                                filename,
                                material.getFileSize(),
                                material.getContentSha256(),
                                verified));
                if (!verified) {
                    blockers.add(
                            new Blocker(
                                    "MATERIAL_CHANGED",
                                    "An approved document no longer matches the current selection or stored file. Refresh and review the selection before authorizing upload."));
                }
            }
        }
        if (documents.isEmpty()) {
            blockers.add(
                    new Blocker(
                            "UPLOAD_SCOPE_EMPTY",
                            "Choose or reconcile the application documents before employer upload."));
        }
        if (plans == null) {
            var eligibility = uploads.eligibility(applicationId);
            if (!eligibility.eligible()) {
                blockers.add(
                        new Blocker(eligibility.reasonCode(), explain(eligibility.reasonCode())));
            }
            blockers.add(
                    new Blocker(
                            "SCOPED_UPLOAD_DISPATCH_UNAVAILABLE",
                            "Upload execution is unavailable."));
        } else if (approval != null) {
            try {
                var plan = plans.get(applicationId);
                if (sourceTasks.isEmpty() && !includeApprovedOptional) {
                    throw new BusinessValidationException(
                            "Open the application's Needs You workflow to establish its current upload work.");
                }
                if (!plan.summary().automationReady()
                        || !Objects.equals(plan.snapshotId(), approval.getSnapshot().getId())) {
                    throw new BusinessValidationException(
                            "Current approved preparation needs reconciliation before upload.");
                }
                var permission = automation.get(applicationId);
                if (permission.approvedForPrepAt() == null
                        || permission.state()
                                == com.chengukargbo.careeros.automation.AutomationEnums.State
                                        .NOT_APPROVED
                        || permission.state()
                                == com.chengukargbo.careeros.automation.AutomationEnums.State
                                        .BLOCKED
                        || permission.submissionMode()
                                != com.chengukargbo.careeros.automation.AutomationEnums
                                        .SubmissionMode.PREPARE_ONLY) {
                    throw new BusinessValidationException(
                            "Preparation permission is unavailable. Upload cannot override a blocked or revoked permission.");
                }
                if (application.getStatus()
                                != com.chengukargbo.careeros.applications.ApplicationStatus.SAVED
                        || application.getApplicationDate() != null) {
                    throw new BusinessValidationException(
                            "Only an unsubmitted saved application can authorize upload.");
                }
                var observed =
                        requirements.findBySnapshotIdOrderByDisplayOrderAscExternalFieldIdAsc(
                                approval.getSnapshot().getId());
                var providers = new HashSet<String>();
                for (var item : approval.getItems()) {
                    if ((item.isRequired()
                                    || includeApprovedOptional && item.getMaterialId() != null)
                            && "UPLOAD".equals(item.getItemKind())) {
                        var requirement =
                                observed.stream()
                                        .filter(
                                                r ->
                                                        Objects.equals(
                                                                r.getExternalFieldId(),
                                                                item.getExternalId()))
                                        .findFirst()
                                        .orElseThrow(
                                                () ->
                                                        new BusinessValidationException(
                                                                "Approved upload field is missing from the observed form."));
                        if (item.getMaterialId() == null) {
                            throw new BusinessValidationException(
                                    "Choose the required application document before upload.");
                        }
                        var material =
                                materials
                                        .findById(item.getMaterialId())
                                        .orElseThrow(
                                                () ->
                                                        new BusinessValidationException(
                                                                "Selected document is unavailable."));
                        MaterialFileCompatibility.require(requirement, material);
                        providers.add(
                                policies.observed(
                                                approval.getSession().getFormTarget(),
                                                approval.getSnapshot(),
                                                requirement,
                                                item)
                                        .provider());
                    }
                }
                if (providers.size() > 1
                        || includeApprovedOptional
                                && provider != null
                                && !providers.isEmpty()
                                && !providers.contains(provider)) {
                    throw new BusinessValidationException(
                            "The observed upload fields disagree with the verified employer form. Review the current form.");
                }
                if (provider == null && providers.size() == 1) {
                    provider = providers.iterator().next();
                }
                if (provider == null) {
                    blockers.add(
                            new Blocker(
                                    "PROVIDER_IDENTITY_UNKNOWN",
                                    "Verify the current employer form before automatic submission capability can be determined."));
                }
                if (approval.getItems().stream()
                                .noneMatch(PreparationExecutableItemPolicy::isExecutableQuestion)
                        || approval.getItems().stream()
                                .anyMatch(
                                        i ->
                                                i.isRequired()
                                                        && "QUESTION".equals(i.getItemKind())
                                                        && !PreparationExecutableItemPolicy
                                                                .isExecutableQuestion(i))) {
                    throw new BusinessValidationException(
                            "The approved employer answers require a supported preparation path before document upload.");
                }
                if (!includeApprovedOptional) {
                    if (providers.size() != 1) {
                        throw new BusinessValidationException(
                                "The upload provider needs verification.");
                    }
                    provider = providers.iterator().next();
                }
                if (approval.getSession().getState()
                                != PreparationEnums.SessionState.WAITING_FOR_USER
                        || approval.getSession().getResumeState()
                                != PreparationEnums.SessionState.PREPARING_FIELDS) {
                    throw new BusinessValidationException(
                            "An existing provider execution needs reconciliation before another upload can be authorized.");
                }
                continuation.requireScopedReady(applicationId);
            } catch (BusinessValidationException failure) {
                blockers.add(new Blocker("EXECUTION_NOT_READY", failure.getMessage()));
            }
        }
        String scopeHash =
                approval == null
                        ? null
                        : scope(
                                applicationId,
                                application.getJobOpportunity().getId(),
                                employer,
                                destination,
                                approval.getSession().getFormTarget().getExternalFormKey(),
                                approval.getId(),
                                approval.getPlanHash(),
                                approval.getSnapshotFingerprint(),
                                documents,
                                sourceTasks);
        return new Assessment(
                applicationId,
                employer,
                destination,
                provider,
                approval == null ? null : approval.getId(),
                List.copyOf(documents),
                blockers.isEmpty(),
                List.copyOf(blockers),
                scopeHash,
                sourceTasks);
    }

    static String scope(
            Long app,
            Long job,
            String employer,
            String destination,
            String formKey,
            Long approval,
            String plan,
            String snapshot,
            List<Document> documents,
            List<SourceTask> context) {
        try {
            String value =
                    new tools.jackson.databind.ObjectMapper()
                            .writeValueAsString(
                                    Arrays.asList(
                                            "UPLOAD_WITH_APPROVED_ANSWER_RESTORATION:v1:submission=false",
                                            app,
                                            job,
                                            employer,
                                            destination,
                                            formKey,
                                            approval,
                                            plan,
                                            snapshot,
                                            documents,
                                            context));
            return HexFormat.of()
                    .formatHex(
                            java.security.MessageDigest.getInstance("SHA-256")
                                    .digest(
                                            value.getBytes(
                                                    java.nio.charset.StandardCharsets.UTF_8)));
        } catch (Exception failure) {
            throw new IllegalStateException("Upload scope could not be calculated", failure);
        }
    }

    static String explain(String code) {
        return switch (code == null ? "" : code) {
            case "AUTOMATION_PERMISSION" ->
                    "CareerOS has not reconciled provider preparation with your completed local preparation. Upload is unavailable until CareerOS resolves that state.";
            case "SESSION_NOT_READY_FOR_REVIEW",
                            "EXECUTION_IDENTITY_MISSING",
                            "EXECUTION_NOT_BEGUN",
                            "FIELD_PREPARATION_INCOMPLETE" ->
                    "The employer-side preparation session is not ready for document upload. CareerOS must establish that session without repeating your completed local work.";
            case "PROVIDER_CAPABILITY_UNSUPPORTED", "PROVIDER_IDENTITY_MISSING" ->
                    "CareerOS has not verified a supported upload path for this employer form.";
            default ->
                    "CareerOS could not verify safe upload readiness. Your selected documents are preserved; no upload has started.";
        };
    }
}

@RestController
@RequestMapping("/api/applications/{applicationId}/needs-you/provider-upload")
class ProviderUploadReadinessController {
    private final ProviderUploadReadinessService service;

    ProviderUploadReadinessController(ProviderUploadReadinessService service) {
        this.service = service;
    }

    @GetMapping
    ProviderUploadReadinessService.Assessment get(@PathVariable Long applicationId) {
        return service.get(applicationId);
    }
}

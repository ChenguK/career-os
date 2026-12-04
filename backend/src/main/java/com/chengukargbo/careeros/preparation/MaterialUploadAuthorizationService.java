package com.chengukargbo.careeros.preparation;

import static com.chengukargbo.careeros.preparation.ResumeUploadAuthorizationDtos.*;

import com.chengukargbo.careeros.applications.*;
import com.chengukargbo.careeros.applications.lock.*;
import com.chengukargbo.careeros.automation.*;
import com.chengukargbo.careeros.automation.AutomationEnums.*;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.humanreview.HumanInterventionRecoveryAuthority;
import com.chengukargbo.careeros.materials.*;
import com.chengukargbo.careeros.preparation.PreparationEnums.*;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.*;

@Service
@Transactional
public class MaterialUploadAuthorizationService {
    @org.springframework.beans.factory.annotation.Autowired
    private PreparationAuthorityService eligibility;

    static final int LIFETIME_MINUTES = 10;
    private final ApplicationRepository applications;
    private final ApplicationPreparationSessionRepository sessions;
    private final FormObservationSnapshotRepository snapshots;
    private final ObservedMaterialRequirementRepository requirements;
    private final PreparationApprovalRepository approvals;
    private final PreparationApprovalRevocationRepository revocations;
    private final PreparationExecutionAuthorizationRepository executions;
    private final ApprovedFieldPlanRepository plans;
    private final ApprovedFieldPlanItemRepository planItems;
    private final FieldPreparationResultRepository results;
    private final CareerMaterialRepository materials;
    private final MaterialContentVerificationService verification;
    private final MaterialUploadAuthorizationRepository authorizations;
    private final ApplicationLockGuard locks;
    private final ApplicationAutomationService automation;
    private final MaterialUploadProviderPolicyRegistry providerPolicies;
    private final MaterialUploadResultRepository uploadResults;
    private final MaterialVerificationRecoveryAssessmentRepository recoveryAssessments;
    private final HumanInterventionRecoveryAuthority recoveryAuthority;
    private ProviderUploadOperationService uploadOperations;

    @org.springframework.beans.factory.annotation.Autowired
    void uploadOperations(
            @org.springframework.context.annotation.Lazy ProviderUploadOperationService value) {
        uploadOperations = value;
    }

    public MaterialUploadAuthorizationService(
            ApplicationRepository applications,
            ApplicationPreparationSessionRepository sessions,
            FormObservationSnapshotRepository snapshots,
            ObservedMaterialRequirementRepository requirements,
            PreparationApprovalRepository approvals,
            PreparationApprovalRevocationRepository revocations,
            PreparationExecutionAuthorizationRepository executions,
            ApprovedFieldPlanRepository plans,
            ApprovedFieldPlanItemRepository planItems,
            FieldPreparationResultRepository results,
            CareerMaterialRepository materials,
            MaterialContentVerificationService verification,
            MaterialUploadAuthorizationRepository authorizations,
            ApplicationLockGuard locks,
            ApplicationAutomationService automation,
            MaterialUploadProviderPolicyRegistry providerPolicies,
            MaterialUploadResultRepository uploadResults,
            MaterialVerificationRecoveryAssessmentRepository recoveryAssessments,
            HumanInterventionRecoveryAuthority recoveryAuthority) {
        this.applications = applications;
        this.sessions = sessions;
        this.snapshots = snapshots;
        this.requirements = requirements;
        this.approvals = approvals;
        this.revocations = revocations;
        this.executions = executions;
        this.plans = plans;
        this.planItems = planItems;
        this.results = results;
        this.materials = materials;
        this.verification = verification;
        this.authorizations = authorizations;
        this.locks = locks;
        this.automation = automation;
        this.providerPolicies = providerPolicies;
        this.uploadResults = uploadResults;
        this.recoveryAssessments = recoveryAssessments;
        this.recoveryAuthority = recoveryAuthority;
    }

    @Transactional(readOnly = true)
    public Eligibility eligibility(Long applicationId) {
        try {
            return eligibility(validate(applicationId, null));
        } catch (Ineligible exception) {
            return ineligible(applicationId, exception);
        } catch (BusinessValidationException exception) {
            return ineligible(
                    applicationId, new Ineligible("INVARIANT_FAILED", exception.getMessage()));
        }
    }

    public AuthorizationResponse authorize(Long applicationId, AuthorizeRequest request) {
        if (!request.acknowledged()) {
            throw error("Explicit document upload permission is required");
        }
        if (request.providerUploadOperationId() != null && request.recoveryDispatchId() != null) {
            throw error("Upload operation and recovery permissions cannot be combined");
        }
        if (request.providerUploadOperationId() != null) {
            uploadOperations.requireMaterial(
                    applicationId,
                    request.providerUploadOperationId(),
                    request.preparationApprovalId(),
                    request.careerMaterialId());
        }
        sessions.findForExecution(request.sessionId(), applicationId)
                .orElseThrow(() -> error("Preparation session not found for application"));
        Validated value = validate(applicationId, request);
        OffsetDateTime now = OffsetDateTime.now();
        var active = active(value.session().getId(), now);
        if (active != null) {
            if (!sameIdentity(active, value)
                    || !Objects.equals(
                            active.getProviderUploadOperationId(),
                            request.providerUploadOperationId())) {
                throw error("A different resume-upload authorization is already active");
            }
            return response(active, now);
        }
        MaterialUploadAuthorization authorization =
                new MaterialUploadAuthorization(
                        value.application(),
                        value.session(),
                        value.snapshot(),
                        value.approval(),
                        value.approvalItem().getId(),
                        value.execution(),
                        value.plan(),
                        value.session().getFormTarget(),
                        value.provider().provider(),
                        value.provider().capability(),
                        value.provider().externalId(),
                        value.provider().expectedControlType(),
                        value.provider().maximumInteractions(),
                        value.material(),
                        now,
                        now.plusMinutes(LIFETIME_MINUTES));
        if (request.recoveryDispatchId() != null) {
            var owner =
                    recoveryAuthority.requireAcknowledgedOwner(
                            request.recoveryDispatchId(),
                            applicationId,
                            value.session().getId(),
                            value.snapshot().getId(),
                            value.approval().getId(),
                            value.plan().getId(),
                            HumanInterventionRecoveryAuthority.Phase.MATERIAL_RECONSTRUCTION);
            authorization.bindRecoveryOperation(owner.operationId());
            authorization.bindRecoveryDispatch(owner.dispatchAttemptId());
        }
        if (request.providerUploadOperationId() != null) {
            authorization.bindProviderUploadOperation(request.providerUploadOperationId());
        }
        return response(authorizations.saveAndFlush(authorization), now);
    }

    @Transactional(readOnly = true)
    public MaterialUploadAuthorization requireCurrent(Long id) {
        MaterialUploadAuthorization value =
                authorizations
                        .findById(id)
                        .orElseThrow(() -> error("Resume upload authorization not found"));
        if (value.getRevokedAt() != null) {
            throw error("Resume upload authorization is revoked");
        }
        if (value.getConsumedAt() != null) {
            throw error("Resume upload authorization is consumed");
        }
        if (!value.getExpiresAt().isAfter(OffsetDateTime.now())) {
            throw error("Resume upload authorization is expired");
        }
        return value;
    }

    @Transactional(readOnly = true)
    MaterialUploadAuthorization requireExecution(
            Long applicationId, Long sessionId, Long authorizationId) {
        MaterialUploadAuthorization authorization = requireCurrent(authorizationId);
        if (authorization.getProviderUploadOperationId() != null) {
            uploadOperations.requireMaterial(
                    applicationId,
                    authorization.getProviderUploadOperationId(),
                    authorization.getPreparationApprovalId(),
                    authorization.getMaterialId());
        }
        Validated current = validate(applicationId, null, authorization);
        if (!Objects.equals(authorization.getApplicationId(), applicationId)
                || !Objects.equals(authorization.getSessionId(), sessionId)
                || !sameIdentity(authorization, current)
                || !sameFrozenMaterial(authorization, current.material())) {
            throw error("Resume upload authorization identity no longer matches");
        }
        if (!authorization.isUploadAuthorized()
                || authorization.isRefillAuthorized()
                || authorization.isContextualAnswerAuthorized()
                || authorization.isSubmissionAuthorized()
                || authorization.getMaximumUploadInteractions() != 1) {
            throw error("Resume upload authorization permissions are invalid");
        }
        return authorization;
    }

    @Transactional(readOnly = true)
    MaterialUploadAuthorization requireHistoricalIdentity(
            Long applicationId, Long authorizationId) {
        MaterialUploadAuthorization value =
                authorizations
                        .findById(authorizationId)
                        .orElseThrow(() -> error("Resume upload authorization not found"));
        if (!Objects.equals(value.getApplicationId(), applicationId)
                || !value.isUploadAuthorized()
                || value.isRefillAuthorized()
                || value.isContextualAnswerAuthorized()
                || value.isSubmissionAuthorized()
                || value.getMaximumUploadInteractions() != 1) {
            throw error("Resume upload authorization identity is invalid");
        }
        return value;
    }

    public void revoke(Long id) {
        var value = currentForUpdate(id);
        value.revoke();
        authorizations.saveAndFlush(value);
    }

    public void consume(Long id) {
        var value = currentForUpdate(id);
        value.consume();
        authorizations.saveAndFlush(value);
    }

    private MaterialUploadAuthorization currentForUpdate(Long id) {
        MaterialUploadAuthorization value =
                authorizations
                        .findForUpdate(id)
                        .orElseThrow(() -> error("Resume upload authorization not found"));
        if (value.getRevokedAt() != null) {
            throw error("Resume upload authorization is revoked");
        }
        if (value.getConsumedAt() != null) {
            throw error("Resume upload authorization is consumed");
        }
        if (!value.getExpiresAt().isAfter(OffsetDateTime.now())) {
            throw error("Resume upload authorization is expired");
        }
        return value;
    }

    private Validated validate(Long applicationId, AuthorizeRequest request) {
        return validate(applicationId, request, null);
    }

    private Validated validate(
            Long applicationId, AuthorizeRequest request, MaterialUploadAuthorization frozen) {
        if (eligibility != null) {
            eligibility.requireEligible(applicationId);
        }
        Application application =
                applications
                        .findById(applicationId)
                        .orElseThrow(
                                () -> ineligible("APPLICATION_NOT_FOUND", "Application not found"));
        if (application.getStatus() != ApplicationStatus.SAVED
                || application.getApplicationDate() != null) {
            throw ineligible(
                    "APPLICATION_NOT_SAVED",
                    "Only an unsubmitted SAVED application can authorize resume upload");
        }
        if (locks.state(applicationId) != ApplicationLockState.NOT_SUBMITTED) {
            throw ineligible(
                    "APPLICATION_LOCKED",
                    "Application lock does not permit resume upload preparation");
        }
        AutomationDtos.Response permission = automation.get(applicationId);
        if (permission.state() != State.APPROVED_FOR_PREP
                || permission.submissionMode() != SubmissionMode.PREPARE_ONLY) {
            throw ineligible(
                    "AUTOMATION_PERMISSION",
                    "Automation permission must be APPROVED_FOR_PREP and PREPARE_ONLY");
        }

        ApplicationPreparationSession session =
                frozen != null
                        ? sessions.findByIdAndApplicationId(frozen.getSessionId(), applicationId)
                                .orElseThrow(
                                        () ->
                                                ineligible(
                                                        "SESSION_MISSING",
                                                        "Preparation session not found"))
                        : request == null
                                ? sessions.findFirstByApplicationIdOrderByCreatedAtDescIdDesc(
                                                applicationId)
                                        .orElseThrow(
                                                () ->
                                                        ineligible(
                                                                "SESSION_MISSING",
                                                                "Preparation session not found"))
                                : sessions.findByIdAndApplicationId(
                                                request.sessionId(), applicationId)
                                        .orElseThrow(
                                                () ->
                                                        ineligible(
                                                                "SESSION_MISSING",
                                                                "Preparation session not found"));
        if (session.getState() != SessionState.READY_FOR_REVIEW) {
            throw ineligible(
                    "SESSION_NOT_READY_FOR_REVIEW",
                    "Session is not ready for manual-review continuation");
        }

        PreparationExecutionAuthorization execution =
                executions
                        .findFirstBySessionIdAndResultOrderByOccurredAtDescIdDesc(
                                session.getId(),
                                PreparationExecutionAuthorization.Result.AUTHORIZED)
                        .orElseThrow(
                                () ->
                                        ineligible(
                                                "EXECUTION_IDENTITY_MISSING",
                                                "Authorized historical execution not found"));
        if (execution.getBegunAt() == null && !execution.isLegacyAuthorization()) {
            throw ineligible(
                    "EXECUTION_NOT_BEGUN",
                    "Approved field plan has not begun authorized execution");
        }
        PreparationApproval approval =
                approvals
                        .findById(execution.getAuthorizedApprovalId())
                        .orElseThrow(
                                () ->
                                        ineligible(
                                                "APPROVAL_MISSING",
                                                "Preparation approval not found"));
        PreparationApproval latest =
                approvals
                        .findFirstByApplicationIdOrderByVersionNumberDescIdDesc(applicationId)
                        .orElseThrow(
                                () ->
                                        ineligible(
                                                "APPROVAL_MISSING",
                                                "Preparation approval not found"));
        if (!latest.getId().equals(approval.getId())
                || revocations.existsByApprovalId(approval.getId())
                || !approval.getApplication().getId().equals(applicationId)
                || !approval.getSession().getId().equals(session.getId())
                || !Objects.equals(execution.getApplicationId(), applicationId)
                || !Objects.equals(execution.getSessionId(), session.getId())
                || !Objects.equals(execution.getRequestedApprovalId(), approval.getId())
                || !Objects.equals(execution.getRequestedPlanHash(), approval.getPlanHash())) {
            throw ineligible(
                    "APPROVAL_LINEAGE_MISMATCH",
                    "Immutable preparation approval lineage does not match");
        }

        FormObservationSnapshot snapshot = approval.getSnapshot();
        FormObservationSnapshot latestSnapshot =
                snapshots
                        .findFirstByFormTargetApplicationIdOrderBySequenceNumberDesc(applicationId)
                        .orElseThrow(
                                () ->
                                        ineligible(
                                                "SNAPSHOT_MISSING",
                                                "Preparation snapshot not found"));
        if (!latestSnapshot.getId().equals(snapshot.getId())
                || snapshot.getPreparationSession() == null
                || !snapshot.getPreparationSession().getId().equals(session.getId())
                || !snapshot.getFormTarget().getId().equals(session.getFormTarget().getId())
                || !approval.getSnapshotFingerprint().equals(snapshot.getSnapshotFingerprint())
                || !Objects.equals(
                        session.getCheckpointSnapshotHash(), snapshot.getSnapshotFingerprint())) {
            throw ineligible(
                    "SNAPSHOT_LINEAGE_MISMATCH",
                    "Immutable preparation snapshot lineage does not match");
        }

        ApprovedFieldPlan plan =
                plans.findBySessionId(session.getId())
                        .orElseThrow(
                                () ->
                                        ineligible(
                                                "FIELD_PLAN_MISSING",
                                                "Approved field plan not found"));
        List<ApprovedFieldPlanItem> fields =
                planItems.findByPlanIdOrderByDisplayOrderAscIdAsc(plan.getId());
        List<FieldPreparationResult> terminal =
                results.findByPlanItemPlanIdOrderByPlanItemDisplayOrderAscIdAsc(plan.getId());
        if (terminal.size() != fields.size()
                || terminal.stream()
                        .anyMatch(r -> r.getOutcome() != FieldPreparationResult.Outcome.PREPARED)
                || fields.stream()
                        .anyMatch(
                                f ->
                                        f.getValueSource()
                                                        != ApprovedFieldPlan.ValueSource
                                                                .PREPARATION_APPROVAL
                                                || !Objects.equals(
                                                        f.getSourceRecordId(), approval.getId())
                                                || f.getExternalId() == null
                                                || f.getAnswerType() == null)) {
            throw ineligible(
                    "FIELD_PREPARATION_INCOMPLETE",
                    "Historical approved field preparation is incomplete");
        }

        if (request != null
                && approval.getItems().stream()
                        .noneMatch(
                                i ->
                                        "UPLOAD".equals(i.getItemKind())
                                                && Objects.equals(
                                                        i.getMaterialId(),
                                                        request.careerMaterialId()))) {
            throw ineligible(
                    "REQUEST_IDENTITY_MISMATCH",
                    "Requested resume-upload continuation identity does not match");
        }
        MaterialUploadResult recovered =
                request == null
                        ? uploadResults
                                .findByApplicationIdOrderByOccurredAtDescIdDesc(applicationId)
                                .stream()
                                .filter(
                                        r ->
                                                recoveryAssessments
                                                        .findByUploadResult_Id(r.getId())
                                                        .map(
                                                                a ->
                                                                        a.getDisposition()
                                                                                == MaterialVerificationRecoveryAssessment
                                                                                        .Disposition
                                                                                        .FRESH_AUTHORITY_REQUIRED)
                                                        .orElse(false))
                                .findFirst()
                                .orElse(null)
                        : null;
        CareerMaterial material =
                frozen != null
                        ? materials.findById(frozen.getMaterialId()).orElse(null)
                        : request == null
                                ? recovered == null
                                        ? application.getResumeMaterial()
                                        : materials.findById(recovered.getMaterialId()).orElse(null)
                                : materials.findById(request.careerMaterialId()).orElse(null);
        if (material == null) {
            throw ineligible(
                    request == null ? "MATERIAL_IDENTITY_MISMATCH" : "MATERIAL_MISSING",
                    request == null
                            ? "Frozen material identity no longer matches"
                            : "Approved career material not found");
        }
        if (material.getMaterialType() == null) {
            throw ineligible(
                    "MATERIAL_IDENTITY_MISMATCH", "Frozen material identity no longer matches");
        }
        MaterialType expected = MaterialType.valueOf(material.getMaterialType().name());
        List<ObservedMaterialRequirement> observed =
                requirements.findBySnapshotIdOrderByDisplayOrderAscExternalFieldIdAsc(
                        snapshot.getId());
        List<ObservedMaterialRequirement> matches =
                observed.stream().filter(r -> r.getMaterialType() == expected).toList();
        if (matches.size() != 1) {
            throw ineligible(
                    "UPLOAD_IDENTITY_MISSING",
                    "Exactly one observed "
                            + expected.name().toLowerCase(Locale.ROOT)
                            + " upload identity is required");
        }
        ObservedMaterialRequirement requirement = matches.get(0);
        MaterialFileCompatibility.require(requirement, material);
        PreparationApprovalItem approvalItem =
                approval.getItems().stream()
                        .filter(
                                i ->
                                        "UPLOAD".equals(i.getItemKind())
                                                && Objects.equals(
                                                        i.getMaterialId(), material.getId()))
                        .findFirst()
                        .orElseThrow(
                                () ->
                                        ineligible(
                                                "APPROVED_MATERIAL_MISSING",
                                                "Approved material item not found"));
        if (!Objects.equals(requirement.getExternalFieldId(), approvalItem.getExternalId())
                || !("UPLOAD_" + expected.name()).equals(approvalItem.getInputType())
                || !expected.name().equals(approvalItem.getMaterialType())
                || !"READY".equals(approvalItem.getReadinessState())) {
            throw ineligible(
                    "UPLOAD_CONTRACT_MISMATCH", "Approved upload-control contract does not match");
        }

        boolean correctScope =
                expected == MaterialType.RESUME
                        ? application.getResumeMaterial() != null
                                && material.getId().equals(application.getResumeMaterial().getId())
                        : material.isApplicationScoped()
                                && material.getApplication() != null
                                && material.getApplication().getId().equals(applicationId);
        if (material.getContentSha256() == null
                || !material.getContentSha256().matches("[0-9a-f]{64}")) {
            throw ineligible(
                    "MATERIAL_DIGEST_MISSING", "Material does not have a valid verified digest");
        }
        boolean frozenApplicationScope =
                "APPLICATION_GENERATED".equals(approvalItem.getMaterialArtifactScope())
                        || "APPLICATION_USER".equals(approvalItem.getMaterialArtifactScope());
        if (!correctScope
                || !material.isActive()
                || !Objects.equals(approvalItem.getMaterialId(), material.getId())
                || !Objects.equals(approvalItem.getMaterialStorageKey(), material.getStorageKey())
                || !Objects.equals(approvalItem.getMaterialFileSize(), material.getFileSize())
                || frozenApplicationScope
                        && !Objects.equals(
                                approvalItem.getMaterialSha256(), material.getContentSha256())
                || frozenApplicationScope
                        && !Objects.equals(
                                approvalItem.getMaterialOriginalFilename(),
                                material.getOriginalFilename())
                || frozenApplicationScope
                        && !Objects.equals(
                                approvalItem.getMaterialArtifactScope(),
                                material.getArtifactScope())
                || frozenApplicationScope
                        && !Objects.equals(
                                approvalItem.getMaterialGenerationVersion(),
                                material.getGenerationVersion())
                || approvalItem.getMaterialUpdatedAt() == null
                || !approvalItem
                        .getMaterialUpdatedAt()
                        .toInstant()
                        .equals(material.getUpdatedAt().toInstant())) {
            throw ineligible(
                    "MATERIAL_IDENTITY_MISMATCH", "Frozen material identity no longer matches");
        }
        var verified =
                verification.verify(
                        new MaterialContentVerificationService.Expected(
                                material.getId(),
                                material.getStorageKey(),
                                material.getFileSize(),
                                material.getContentSha256()));
        if (!verified.verified()) {
            throw ineligible(
                    "MATERIAL_VERIFICATION_" + verified.status(),
                    "Resume material content identity could not be verified");
        }

        ApplicationFormTarget target = session.getFormTarget();
        if (!target.getId().equals(snapshot.getFormTarget().getId())) {
            throw ineligible(
                    "PROVIDER_IDENTITY_MISSING", "Approved form-target identity is unavailable");
        }
        MaterialUploadProviderPolicy.AuthorizationDescriptor provider;
        try {
            provider =
                    providerPolicies.authorize(
                            new MaterialUploadProviderPolicy.AuthorizationContext(
                                    permission.atsType(),
                                    target,
                                    snapshot,
                                    requirement,
                                    approvalItem));
        } catch (BusinessValidationException exception) {
            throw ineligible("PROVIDER_CAPABILITY_UNSUPPORTED", exception.getMessage());
        }
        if (request != null
                && (!Objects.equals(request.sessionId(), session.getId())
                        || !Objects.equals(request.snapshotId(), snapshot.getId())
                        || !Objects.equals(request.preparationApprovalId(), approval.getId())
                        || !Objects.equals(request.executionAuthorizationId(), execution.getId())
                        || !Objects.equals(request.approvedFieldPlanId(), plan.getId())
                        || !Objects.equals(request.careerMaterialId(), material.getId())
                        || !Objects.equals(request.expectedPlanHash(), approval.getPlanHash()))) {
            throw ineligible(
                    "REQUEST_IDENTITY_MISMATCH",
                    "Requested resume-upload continuation identity does not match");
        }
        var prior =
                uploadResults.findByApplicationIdOrderByOccurredAtDescIdDesc(applicationId).stream()
                        .filter(
                                r ->
                                        Objects.equals(r.getSessionId(), session.getId())
                                                && Objects.equals(
                                                        r.getSnapshotId(), snapshot.getId())
                                                && Objects.equals(
                                                        r.getMaterialId(), material.getId())
                                                && Objects.equals(
                                                        r.getExternalId(),
                                                        requirement.getExternalFieldId()))
                        .findFirst();
        if (request != null
                && request.recoveryDispatchId() == null
                && prior.isPresent()
                && !(request.providerUploadOperationId() != null
                        && uploadOperations.permitsVisibleAbsenceRecovery(
                                applicationId,
                                request.providerUploadOperationId(),
                                prior.get().getId()))
                && recoveryAssessments
                        .findByUploadResult_Id(prior.get().getId())
                        .map(
                                a ->
                                        a.getDisposition()
                                                != MaterialVerificationRecoveryAssessment
                                                        .Disposition.FRESH_AUTHORITY_REQUIRED)
                        .orElse(true)) {
            throw ineligible(
                    "FRESH_AUTHORITY_NOT_PERMITTED",
                    "Prior material interaction does not permit fresh authority");
        }
        return new Validated(
                application,
                session,
                snapshot,
                approval,
                approvalItem,
                execution,
                plan,
                material,
                requirement,
                target,
                provider);
    }

    private Eligibility eligibility(Validated value) {
        OffsetDateTime now = OffsetDateTime.now();
        var active = active(value.session().getId(), now);
        return new Eligibility(
                true,
                null,
                null,
                value.application().getId(),
                value.session().getId(),
                value.session().getState().name(),
                value.snapshot().getId(),
                value.snapshot().getSnapshotFingerprint(),
                value.approval().getId(),
                value.execution().getId(),
                value.plan().getId(),
                value.material().getId(),
                value.material().getMaterialType().name(),
                true,
                value.provider().provider(),
                true,
                value.provider().externalId(),
                value.provider().expectedControlType(),
                active == null ? null : active.getId(),
                active == null ? null : status(active, now),
                active == null ? null : active.getExpiresAt(),
                SubmissionMode.PREPARE_ONLY.name());
    }

    private Eligibility ineligible(Long applicationId, Ineligible failure) {
        return new Eligibility(
                false,
                failure.code,
                failure.getMessage(),
                applicationId,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                false,
                null,
                false,
                null,
                null,
                null,
                null,
                null,
                null);
    }

    private MaterialUploadAuthorization active(Long sessionId, OffsetDateTime now) {
        return authorizations.findBySession_IdOrderByIssuedAtDescIdDesc(sessionId).stream()
                .filter(a -> "CURRENT".equals(status(a, now)))
                .findFirst()
                .orElse(null);
    }

    private String status(MaterialUploadAuthorization value, OffsetDateTime now) {
        if (value.getRevokedAt() != null) {
            return "REVOKED";
        }
        if (value.getConsumedAt() != null) {
            return "CONSUMED";
        }
        if (!value.getExpiresAt().isAfter(now)) {
            return "EXPIRED";
        }
        return "CURRENT";
    }

    private boolean sameIdentity(MaterialUploadAuthorization existing, Validated value) {
        return Objects.equals(existing.getApplicationId(), value.application().getId())
                && Objects.equals(existing.getSessionId(), value.session().getId())
                && Objects.equals(existing.getSnapshotId(), value.snapshot().getId())
                && Objects.equals(
                        existing.getSnapshotFingerprint(),
                        value.snapshot().getSnapshotFingerprint())
                && Objects.equals(existing.getPreparationApprovalId(), value.approval().getId())
                && existing.getApprovalVersion() == value.approval().getVersionNumber()
                && Objects.equals(existing.getApprovalItemId(), value.approvalItem().getId())
                && Objects.equals(existing.getApprovedPlanHash(), value.approval().getPlanHash())
                && Objects.equals(existing.getExecutionAuthorizationId(), value.execution().getId())
                && Objects.equals(existing.getApprovedFieldPlanId(), value.plan().getId())
                && Objects.equals(existing.getFormTargetId(), value.target().getId())
                && Objects.equals(
                        existing.getFormNormalizedUrl(), value.target().getNormalizedFormUrl())
                && Objects.equals(
                        existing.getFormExternalKey(), value.target().getExternalFormKey())
                && Objects.equals(existing.getMaterialId(), value.material().getId())
                && Objects.equals(existing.getProvider(), value.provider().provider())
                && Objects.equals(existing.getOperation(), value.provider().capability())
                && Objects.equals(existing.getExternalId(), value.provider().externalId())
                && Objects.equals(
                        existing.getExpectedControlType(), value.provider().expectedControlType())
                && existing.getMaximumUploadInteractions()
                        == value.provider().maximumInteractions();
    }

    private boolean sameFrozenMaterial(
            MaterialUploadAuthorization authorization, CareerMaterial material) {
        return Objects.equals(authorization.getMaterialId(), material.getId())
                && Objects.equals(
                        authorization.getMaterialType(), material.getMaterialType().name())
                && Objects.equals(authorization.getMaterialStorageKey(), material.getStorageKey())
                && authorization.getMaterialFileSize() == material.getFileSize()
                && Objects.equals(authorization.getMaterialSha256(), material.getContentSha256())
                && Objects.equals(
                        authorization.getMaterialOriginalFilename(), material.getOriginalFilename())
                && authorization
                        .getMaterialUpdatedAt()
                        .toInstant()
                        .equals(material.getUpdatedAt().toInstant());
    }

    private AuthorizationResponse response(MaterialUploadAuthorization value, OffsetDateTime now) {
        return new AuthorizationResponse(
                value.getId(),
                value.getOperation(),
                status(value, now),
                value.getApplicationId(),
                value.getSessionId(),
                value.getSnapshotId(),
                value.getSnapshotFingerprint(),
                value.getPreparationApprovalId(),
                value.getApprovalVersion(),
                value.getApprovedPlanHash(),
                value.getExecutionAuthorizationId(),
                value.getApprovedFieldPlanId(),
                value.getMaterialId(),
                value.getMaterialType(),
                value.getFormTargetId(),
                value.getProvider(),
                value.getExternalId(),
                value.getExpectedControlType(),
                value.getMaximumUploadInteractions(),
                value.getIssuedAt(),
                value.getExpiresAt(),
                value.getConsumedAt(),
                value.isUploadAuthorized(),
                value.isRefillAuthorized(),
                value.isContextualAnswerAuthorized(),
                value.isSubmissionAuthorized());
    }

    private static Ineligible ineligible(String code, String message) {
        return new Ineligible(code, message);
    }

    private static BusinessValidationException error(String message) {
        return new BusinessValidationException(message);
    }

    private record Validated(
            Application application,
            ApplicationPreparationSession session,
            FormObservationSnapshot snapshot,
            PreparationApproval approval,
            PreparationApprovalItem approvalItem,
            PreparationExecutionAuthorization execution,
            ApprovedFieldPlan plan,
            CareerMaterial material,
            ObservedMaterialRequirement requirement,
            ApplicationFormTarget target,
            MaterialUploadProviderPolicy.AuthorizationDescriptor provider) {}

    private static final class Ineligible extends BusinessValidationException {
        private final String code;

        private Ineligible(String code, String message) {
            super(message);
            this.code = code;
        }
    }
}

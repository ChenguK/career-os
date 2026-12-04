package com.chengukargbo.careeros.preparation;

import static com.chengukargbo.careeros.preparation.ManualReviewContinuationDtos.*;

import com.chengukargbo.careeros.applications.*;
import com.chengukargbo.careeros.applications.lock.*;
import com.chengukargbo.careeros.automation.*;
import com.chengukargbo.careeros.automation.AutomationEnums.*;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.humanreview.HumanInterventionRecoveryAuthority;
import com.chengukargbo.careeros.preparation.PreparationEnums.SessionState;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.*;

@Service
@Transactional
public class TextRestorationAuthorizationService {
    @org.springframework.beans.factory.annotation.Autowired
    private PreparationAuthorityService eligibility;

    @org.springframework.beans.factory.annotation.Autowired
    @org.springframework.context.annotation.Lazy
    private ApplicationExecutionOperationService applicationExecutions;

    static final Duration AUTHORIZATION_LIFETIME = Duration.ofMinutes(15);

    /** Avoid beginning supervised work with authority that is predictably about to expire. */
    @Value("${careeros.restoration.minimum-safe-lifetime:PT2M}")
    private Duration minimumSafeLifetime = Duration.ofMinutes(2);

    private final ApplicationRepository applications;
    private final ApplicationPreparationSessionRepository sessions;
    private final FormObservationSnapshotRepository snapshots;
    private final PreparationApprovalRepository approvals;
    private final PreparationApprovalRevocationRepository revocations;
    private final ApprovedFieldPlanRepository plans;
    private final ApprovedFieldPlanItemRepository items;
    private final FieldPreparationResultRepository results;
    private final TextRestorationAuthorizationRepository authorizations;
    private final ApplicationLockGuard locks;
    private final ApplicationAutomationService automation;
    private final HumanApplicationAnswerCaptureRepository captures;
    private final HistoricalPreparationContinuationService historicalContinuation;
    private final HumanInterventionRecoveryAuthority recoveryAuthority;

    public TextRestorationAuthorizationService(
            ApplicationRepository applications,
            ApplicationPreparationSessionRepository sessions,
            FormObservationSnapshotRepository snapshots,
            PreparationApprovalRepository approvals,
            PreparationApprovalRevocationRepository revocations,
            ApprovedFieldPlanRepository plans,
            ApprovedFieldPlanItemRepository items,
            FieldPreparationResultRepository results,
            TextRestorationAuthorizationRepository authorizations,
            ApplicationLockGuard locks,
            ApplicationAutomationService automation,
            HumanApplicationAnswerCaptureRepository captures,
            HistoricalPreparationContinuationService historicalContinuation,
            HumanInterventionRecoveryAuthority recoveryAuthority) {
        this.applications = applications;
        this.sessions = sessions;
        this.snapshots = snapshots;
        this.approvals = approvals;
        this.revocations = revocations;
        this.plans = plans;
        this.items = items;
        this.results = results;
        this.authorizations = authorizations;
        this.locks = locks;
        this.automation = automation;
        this.captures = captures;
        this.historicalContinuation = historicalContinuation;
        this.recoveryAuthority = recoveryAuthority;
    }

    public TextRestorationResponse authorize(
            Long applicationId, AuthorizeTextRestorationRequest request) {
        if (eligibility != null) {
            eligibility.requireEligible(applicationId);
        }
        Application application =
                applications
                        .findById(applicationId)
                        .orElseThrow(() -> error("Application not found"));
        if (application.getStatus() != ApplicationStatus.SAVED
                || application.getApplicationDate() != null) {
            throw error("Only an unsubmitted SAVED application can authorize text restoration");
        }
        if (locks.state(applicationId) != ApplicationLockState.NOT_SUBMITTED) {
            throw error("Application lock does not permit restoration");
        }
        var permission = automation.get(applicationId);
        if (permission.submissionMode() != SubmissionMode.PREPARE_ONLY
                || permission.state() != State.APPROVED_FOR_PREP) {
            throw error("Automation permission does not permit preparation-only restoration");
        }
        ApplicationPreparationSession session =
                sessions.findForExecution(request.sessionId(), applicationId)
                        .orElseThrow(() -> error("Preparation session not found"));
        if (session.getState() != SessionState.READY_FOR_REVIEW) {
            throw error("Session is not ready for manual-review continuation");
        }
        PreparationApproval approval =
                approvals
                        .findById(request.preparationApprovalId())
                        .orElseThrow(() -> error("Preparation approval not found"));
        if (!approval.getApplication().getId().equals(applicationId)
                || !approval.getSession().getId().equals(session.getId())
                || revocations.existsByApprovalId(approval.getId())) {
            throw error("Preparation approval identity is invalid");
        }
        FormObservationSnapshot snapshot =
                snapshots
                        .findById(approval.getSnapshot().getId())
                        .orElseThrow(() -> error("Preparation snapshot not found"));
        if (snapshot.getPreparationSession() == null
                || !snapshot.getPreparationSession().getId().equals(session.getId())
                || !approval.getSnapshotFingerprint().equals(snapshot.getSnapshotFingerprint())) {
            throw error("Preparation snapshot identity is invalid");
        }
        ApprovedFieldPlan plan =
                plans.findById(request.approvedFieldPlanId())
                        .orElseThrow(() -> error("Approved field plan not found"));
        if (!plan.getSession().getId().equals(session.getId())) {
            throw error("Approved field plan identity is invalid");
        }
        var fields = items.findByPlanIdOrderByDisplayOrderAscIdAsc(plan.getId());
        var terminal =
                results.findByPlanItemPlanIdOrderByPlanItemDisplayOrderAscIdAsc(plan.getId());
        if (fields.isEmpty() || terminal.size() != fields.size()) {
            throw error("Historical field preparation is incomplete");
        }
        var externalIds = new HashSet<String>();
        for (var field : fields) {
            if (field.getValueSource() != ApprovedFieldPlan.ValueSource.PREPARATION_APPROVAL
                    || !approval.getId().equals(field.getSourceRecordId())
                    || field.getExternalId() == null
                    || !externalIds.add(field.getExternalId())
                    || !supported(field)) {
                throw error("Approved field plan contains an unauthorized restoration item");
            }
        }
        if (terminal.stream()
                .anyMatch(r -> r.getOutcome() != FieldPreparationResult.Outcome.PREPARED)) {
            throw error("Only historically PREPARED fields may be restored");
        }
        OffsetDateTime issued = OffsetDateTime.now();
        TextRestorationAuthorization requested =
                new TextRestorationAuthorization(
                        application,
                        session,
                        snapshot,
                        approval,
                        plan,
                        issued,
                        issued.plus(AUTHORIZATION_LIFETIME));
        fields.forEach(requested::add);
        approval.getItems().stream()
                .filter(item -> "QUESTION".equals(item.getItemKind()))
                .filter(item -> "READY".equals(item.getReadinessState()))
                .filter(item -> "APPLICATION_APPROVED_ANSWER".equals(item.getAuthoritySource()))
                .filter(
                        item ->
                                "TEXT".equals(item.getInputType())
                                        && item.getApprovedValue() != null)
                .filter(item -> externalIds.add(item.getExternalId()))
                .sorted(java.util.Comparator.comparing(PreparationApprovalItem::getExternalId))
                .forEach(requested::add);
        captures.findFirstByApplicationIdOrderByIdDesc(applicationId)
                .filter(
                        capture ->
                                capture.getSnapshotId().equals(snapshot.getId())
                                        && capture.getApprovalId().equals(approval.getId()))
                .ifPresent(
                        capture -> {
                            requested.bind(capture);
                            capture.getValues().forEach(requested::add);
                        });
        var existing =
                authorizations.findBySession_IdOrderByIssuedAtDescIdDesc(session.getId()).stream()
                        .filter(value -> compatible(value, requested))
                        .findFirst()
                        .orElse(null);
        var recoveryOwner =
                request.recoveryDispatchId() == null
                        ? null
                        : recoveryAuthority.requireAcknowledgedOwner(
                                request.recoveryDispatchId(),
                                applicationId,
                                session.getId(),
                                snapshot.getId(),
                                approval.getId(),
                                plan.getId(),
                                HumanInterventionRecoveryAuthority.Phase.TEXT_RESTORATION);
        if (existing != null) {
            if (existing.getRevokedAt() != null) {
                throw error(
                        "Compatible text restoration authorization is revoked; fresh user authority is required");
            }
            if (existing.getConsumedAt() != null) {
                if (recoveryOwner == null
                        && !applicationExecutions.recovering(
                                applicationId, session.getId(), approval.getId(), plan.getId())
                        && !historicalContinuation.permitsFreshRestorationSuccessor(
                                applicationId,
                                session.getId(),
                                snapshot.getId(),
                                approval.getId(),
                                plan.getId())) {
                    throw error(
                            "Compatible text restoration authorization is consumed; fresh user authority is required");
                }
            } else {
                if (existing.getExpiresAt().isAfter(issued.plus(minimumSafeLifetime))) {
                    return response(existing);
                }
                if (!existing.isRefillAuthorized()) {
                    throw error("Compatible text restoration authorization cannot be refilled");
                }
                if (existing.getExpiresAt().isAfter(issued)) {
                    existing.revoke();
                    authorizations.saveAndFlush(existing);
                }
            }
        }
        if (recoveryOwner != null) {
            requested.bindRecoveryOperation(recoveryOwner.operationId());
            requested.bindRecoveryDispatch(recoveryOwner.dispatchAttemptId());
        }
        return response(authorizations.saveAndFlush(requested));
    }

    @Transactional(readOnly = true)
    public TextRestorationAuthorization requireCurrent(Long id) {
        var value =
                authorizations
                        .findById(id)
                        .orElseThrow(() -> error("Text restoration authorization not found"));
        if (value.getRevokedAt() != null) {
            throw error("Text restoration authorization is revoked");
        }
        if (value.getConsumedAt() != null) {
            throw error("Text restoration authorization is consumed");
        }
        if (!value.getExpiresAt().isAfter(OffsetDateTime.now())) {
            throw error("Text restoration authorization is expired");
        }
        if (value.getCapturedAnswerSetId() != null
                && !captures.findFirstByApplicationIdOrderByIdDesc(value.getApplicationId())
                        .map(HumanApplicationAnswerCapture::getId)
                        .filter(value.getCapturedAnswerSetId()::equals)
                        .isPresent()) {
            throw error("Text restoration authorization references a stale captured answer set");
        }
        return value;
    }

    public void revoke(Long id) {
        var value = requireCurrent(id);
        value.revoke();
        authorizations.saveAndFlush(value);
    }

    public void consume(Long id) {
        var value = requireCurrent(id);
        if (eligibility != null) {
            eligibility.requireEligible(value.getApplicationId());
        }
        value.consume();
        authorizations.saveAndFlush(value);
    }

    private static boolean compatible(
            TextRestorationAuthorization existing, TextRestorationAuthorization requested) {
        if (!Objects.equals(existing.getApplicationId(), requested.getApplicationId())
                || !Objects.equals(existing.getSessionId(), requested.getSessionId())
                || !Objects.equals(existing.getSnapshotId(), requested.getSnapshotId())
                || !Objects.equals(
                        existing.getSnapshotFingerprint(), requested.getSnapshotFingerprint())
                || !Objects.equals(
                        existing.getPreparationApprovalId(), requested.getPreparationApprovalId())
                || existing.getApprovalVersion() != requested.getApprovalVersion()
                || !Objects.equals(existing.getApprovedPlanHash(), requested.getApprovedPlanHash())
                || !Objects.equals(
                        existing.getApprovedFieldPlanId(), requested.getApprovedFieldPlanId())
                || !Objects.equals(existing.getOperation(), requested.getOperation())
                || existing.isRefillAuthorized() != requested.isRefillAuthorized()
                || existing.isUploadAuthorized() != requested.isUploadAuthorized()
                || existing.isContextualAnswerAuthorized()
                        != requested.isContextualAnswerAuthorized()
                || existing.isSubmissionAuthorized() != requested.isSubmissionAuthorized()
                || !Objects.equals(
                        existing.getCapturedAnswerSetId(), requested.getCapturedAnswerSetId())) {
            return false;
        }
        return itemScope(existing).equals(itemScope(requested));
    }

    private static List<String> itemScope(TextRestorationAuthorization value) {
        return value.getItems().stream()
                .map(
                        item ->
                                String.join(
                                        "\0",
                                        Objects.toString(item.getExternalId(), ""),
                                        Objects.toString(item.getCanonicalKey(), ""),
                                        Objects.toString(item.getInputType(), ""),
                                        Objects.toString(item.getValueFormat(), ""),
                                        Objects.toString(item.getApprovedValue(), "")))
                .sorted()
                .toList();
    }

    private TextRestorationResponse response(TextRestorationAuthorization value) {
        return new TextRestorationResponse(
                value.getId(),
                value.getApplicationId(),
                value.getSessionId(),
                value.getSnapshotId(),
                value.getSnapshotFingerprint(),
                value.getPreparationApprovalId(),
                value.getApprovalVersion(),
                value.getApprovedPlanHash(),
                value.getApprovedFieldPlanId(),
                value.getExpectedFieldCount(),
                "CURRENT",
                value.getOperation(),
                value.getIssuedAt(),
                value.getExpiresAt(),
                value.isRefillAuthorized(),
                value.isUploadAuthorized(),
                value.isContextualAnswerAuthorized(),
                value.isSubmissionAuthorized(),
                value.getItems().stream()
                        .map(
                                i ->
                                        new RestorationItem(
                                                i.getExternalId(),
                                                i.getCanonicalKey(),
                                                i.getInputType(),
                                                i.getValueFormat()))
                        .toList());
    }

    private static boolean supported(ApprovedFieldPlanItem item) {
        return switch (item.getAnswerType()) {
            case TEXT, SINGLE_SELECT -> item.getTextValue() != null;
            case BOOLEAN -> item.getBooleanValue() != null;
            case NUMBER -> item.getNumberValue() != null;
            default -> false;
        };
    }

    private static BusinessValidationException error(String message) {
        return new BusinessValidationException(message);
    }
}

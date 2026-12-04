package com.chengukargbo.careeros.preparation;

import static com.chengukargbo.careeros.preparation.PreparationExecutionDtos.*;

import com.chengukargbo.careeros.applications.lock.ApplicationLockGuard;
import com.chengukargbo.careeros.automation.ApplicationAutomationService;
import com.chengukargbo.careeros.automation.AutomationEnums.State;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.preparation.PreparationApprovalService.ExecutionGateException;
import com.chengukargbo.careeros.preparation.PreparationEnums.*;

import jakarta.persistence.EntityManager;

import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.OffsetDateTime;
import java.util.*;

@Service
public class PreparationExecutionService {
    @org.springframework.beans.factory.annotation.Autowired
    private PreparationAuthorityService eligibility;

    static final long AUTHORIZATION_TTL_MINUTES = 5;
    private final PreparationApprovalService approvalService;
    private final PreparationApprovalRepository approvals;
    private final PreparationApprovalRevocationRepository approvalRevocations;
    private final FormObservationSnapshotRepository snapshots;
    private final ApplicationPreparationSessionRepository sessions;
    private final PreparationExecutionAuthorizationRepository authorizations;
    private final PreparationExecutionAuditService audit;
    private final ApprovedFieldPlanService fieldPlans;
    private final ApplicationLockGuard locks;
    private final ApplicationAutomationService automation;
    private final PreparationSessionEventRepository events;
    private final EntityManager entityManager;
    private final TransactionTemplate transaction;

    PreparationExecutionService(
            PreparationApprovalService approvalService,
            PreparationApprovalRepository approvals,
            PreparationApprovalRevocationRepository approvalRevocations,
            FormObservationSnapshotRepository snapshots,
            ApplicationPreparationSessionRepository sessions,
            PreparationExecutionAuthorizationRepository authorizations,
            PreparationExecutionAuditService audit,
            ApprovedFieldPlanService fieldPlans,
            ApplicationLockGuard locks,
            ApplicationAutomationService automation,
            PreparationSessionEventRepository events,
            EntityManager entityManager,
            PlatformTransactionManager transactionManager) {
        this.approvalService = approvalService;
        this.approvals = approvals;
        this.approvalRevocations = approvalRevocations;
        this.snapshots = snapshots;
        this.sessions = sessions;
        this.authorizations = authorizations;
        this.audit = audit;
        this.fieldPlans = fieldPlans;
        this.locks = locks;
        this.automation = automation;
        this.events = events;
        this.entityManager = entityManager;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    public Contract authorize(Long applicationId, ResumeRequest request) {
        try {
            return transaction.execute(status -> authorizeTransaction(applicationId, request));
        } catch (ExecutionGateException exception) {
            audit.refused(
                    applicationId,
                    request.sessionId(),
                    request.preparationApprovalId(),
                    request.planHash(),
                    exception.reason());
            throw exception;
        } catch (BusinessValidationException exception) {
            audit.refused(
                    applicationId,
                    request.sessionId(),
                    request.preparationApprovalId(),
                    request.planHash(),
                    "EXECUTION_NOT_PERMITTED");
            throw exception;
        }
    }

    public Contract authorizeForSupervisedContinuation(Long applicationId, ResumeRequest request) {
        if (eligibility != null) {
            eligibility.requireEligible(applicationId);
        }
        try {
            return transaction.execute(
                    status -> {
                        var session = session(applicationId, request.sessionId());
                        if (session.getState() != SessionState.READY_FOR_REVIEW) {
                            return authorizeTransaction(applicationId, request);
                        }
                        locks.requireLiveInteraction(applicationId);
                        State permission = automation.get(applicationId).state();
                        if (permission == State.NOT_APPROVED || permission == State.BLOCKED) {
                            throw new ExecutionGateException(
                                    "AUTOMATION_NOT_APPROVED",
                                    "Application is not approved for supervised review");
                        }
                        var approval =
                                approvals
                                        .findById(request.preparationApprovalId())
                                        .orElseThrow(
                                                () ->
                                                        new ExecutionGateException(
                                                                "APPROVAL_NOT_FOUND",
                                                                "Completed preparation approval is unavailable"));
                        var latest =
                                approvals
                                        .findFirstByApplicationIdOrderByVersionNumberDescIdDesc(
                                                applicationId)
                                        .orElseThrow(
                                                () ->
                                                        new ExecutionGateException(
                                                                "APPROVAL_NOT_FOUND",
                                                                "Completed preparation approval is unavailable"));
                        if (!latest.getId().equals(approval.getId())
                                || approvalRevocations.existsByApprovalId(approval.getId())
                                || !approval.getApplication().getId().equals(applicationId)
                                || !approval.getSession().getId().equals(request.sessionId())
                                || !Objects.equals(approval.getPlanHash(), request.planHash())) {
                            throw new ExecutionGateException(
                                    "APPROVAL_NOT_CURRENT",
                                    "Completed preparation approval lineage is not current");
                        }
                        var latestSnapshot =
                                snapshots
                                        .findFirstByFormTargetApplicationIdOrderBySequenceNumberDesc(
                                                applicationId)
                                        .orElseThrow(
                                                () ->
                                                        new ExecutionGateException(
                                                                "SNAPSHOT_NOT_FOUND",
                                                                "Current observation snapshot is unavailable"));
                        if (!latestSnapshot.getId().equals(approval.getSnapshot().getId())
                                || !Objects.equals(
                                        latestSnapshot.getSnapshotFingerprint(),
                                        approval.getSnapshotFingerprint())) {
                            throw new ExecutionGateException(
                                    "SNAPSHOT_NOT_CURRENT",
                                    "Completed preparation snapshot lineage is not current");
                        }
                        var prior =
                                authorizations
                                        .findFirstBySessionIdAndResultOrderByOccurredAtDescIdDesc(
                                                request.sessionId(),
                                                PreparationExecutionAuthorization.Result.AUTHORIZED)
                                        .orElseThrow(
                                                () ->
                                                        new ExecutionGateException(
                                                                "EXECUTION_NOT_FOUND",
                                                                "Completed preparation execution is unavailable"));
                        if (prior.getBegunAt() == null
                                || !Objects.equals(
                                        prior.getAuthorizedApprovalId(),
                                        request.preparationApprovalId())
                                || !Objects.equals(
                                        prior.getRequestedPlanHash(), request.planHash())) {
                            throw new ExecutionGateException(
                                    "EXECUTION_IDENTITY_MISMATCH",
                                    "Completed preparation execution does not match current approval");
                        }
                        return contract(
                                approval, fieldPlans.get(applicationId, session.getId()), prior);
                    });
        } catch (ExecutionGateException exception) {
            audit.refused(
                    applicationId,
                    request.sessionId(),
                    request.preparationApprovalId(),
                    request.planHash(),
                    exception.reason());
            throw exception;
        } catch (BusinessValidationException exception) {
            audit.refused(
                    applicationId,
                    request.sessionId(),
                    request.preparationApprovalId(),
                    request.planHash(),
                    "CONTINUATION_NOT_PERMITTED");
            throw exception;
        }
    }

    public Contract completedSupervisedContinuation(Long applicationId) {
        var approval =
                approvals
                        .findFirstByApplicationIdOrderByVersionNumberDescIdDesc(applicationId)
                        .orElseThrow(
                                () ->
                                        new ExecutionGateException(
                                                "APPROVAL_NOT_FOUND",
                                                "Completed preparation approval is unavailable"));
        return authorizeForSupervisedContinuation(
                applicationId,
                new ResumeRequest(
                        approval.getSession().getId(), approval.getId(), approval.getPlanHash()));
    }

    protected Contract authorizeTransaction(Long applicationId, ResumeRequest request) {
        if (eligibility != null) {
            eligibility.requireEligible(applicationId);
        }
        var lockedSession = session(applicationId, request.sessionId());
        var prior =
                authorizations
                        .findFirstBySessionIdAndResultOrderByOccurredAtDescIdDesc(
                                request.sessionId(),
                                PreparationExecutionAuthorization.Result.AUTHORIZED)
                        .orElse(null);
        if (prior != null) {
            if (prior.getBegunAt() != null) {
                throw new ExecutionGateException(
                        "EXECUTION_ALREADY_BEGUN",
                        "Preparation execution authorization was already consumed");
            }
            if (!prior.expiredAt(OffsetDateTime.now())) {
                if (!Objects.equals(
                        prior.getAuthorizedApprovalId(), request.preparationApprovalId())) {
                    throw new ExecutionGateException(
                            "DUPLICATE_EXECUTION",
                            "Preparation session already has a different execution authorization");
                }
                PreparationApproval approval =
                        approvals
                                .findById(request.preparationApprovalId())
                                .orElseThrow(
                                        () ->
                                                new ExecutionGateException(
                                                        "APPROVAL_NOT_FOUND",
                                                        "Preparation approval is unavailable"));
                if (!approval.getPlanHash().equals(request.planHash())) {
                    throw new ExecutionGateException(
                            "PLAN_HASH_MISMATCH", "Preparation approval hash does not match");
                }
                if (lockedSession.getState() != SessionState.PREPARING_FIELDS) {
                    throw new ExecutionGateException(
                            "SESSION_NOT_EXECUTABLE",
                            "Preparation session is not executing fields");
                }
                return contract(
                        approval, fieldPlans.get(applicationId, lockedSession.getId()), prior);
            }
            recoverUnavailable(
                    lockedSession,
                    "Preparation execution authorization expired before execution began");
        }
        locks.requireLiveInteraction(applicationId);
        State permission = automation.get(applicationId).state();
        if (permission == State.NOT_APPROVED || permission == State.BLOCKED) {
            throw new ExecutionGateException(
                    "AUTOMATION_NOT_APPROVED", "Application is not approved for preparation");
        }
        var verified =
                approvalService.requireCurrentForExecution(
                        applicationId,
                        request.sessionId(),
                        request.preparationApprovalId(),
                        request.planHash());
        var session = lockedSession;
        if (session.getState() != SessionState.WAITING_FOR_USER) {
            throw new ExecutionGateException(
                    "SESSION_NOT_WAITING", "Preparation session must be waiting for user review");
        }
        try {
            session.resume();
        } catch (IllegalStateException exception) {
            throw new ExecutionGateException("SESSION_NOT_WAITING", exception.getMessage());
        }
        sessions.saveAndFlush(session);
        var plan =
                fieldPlans.createFromApproval(applicationId, session.getId(), verified.approval());
        OffsetDateTime issuedAt = OffsetDateTime.now();
        var authorization =
                authorizations.saveAndFlush(
                        new PreparationExecutionAuthorization(
                                applicationId,
                                session.getId(),
                                request.preparationApprovalId(),
                                request.preparationApprovalId(),
                                request.planHash(),
                                PreparationExecutionAuthorization.Result.AUTHORIZED,
                                null,
                                issuedAt,
                                issuedAt.plusMinutes(AUTHORIZATION_TTL_MINUTES)));
        events.save(
                new PreparationSessionEvent(
                        session,
                        EventType.SESSION_RESUMED,
                        false,
                        "Preparation resumed using a current approved execution contract",
                        session.getCurrentPage(),
                        session.getCurrentQuestion()));
        entityManager.flush();
        return contract(verified.approval(), plan, authorization);
    }

    public AuthorizationResponse begin(
            Long applicationId, Long authorizationId, BeginRequest request) {
        try {
            BeginOutcome outcome =
                    transaction.execute(
                            status -> beginTransaction(applicationId, authorizationId, request));
            if (outcome.failure() != null) {
                throw outcome.failure();
            }
            return outcome.response();
        } catch (ExecutionGateException exception) {
            audit.refused(
                    applicationId,
                    request.sessionId(),
                    request.preparationApprovalId(),
                    request.planHash(),
                    exception.reason());
            throw exception;
        } catch (BusinessValidationException exception) {
            audit.refused(
                    applicationId,
                    request.sessionId(),
                    request.preparationApprovalId(),
                    request.planHash(),
                    "EXECUTION_NOT_PERMITTED");
            throw exception;
        }
    }

    private BeginOutcome beginTransaction(
            Long applicationId, Long authorizationId, BeginRequest request) {
        if (eligibility != null) {
            eligibility.requireEligible(applicationId);
        }
        var session = session(applicationId, request.sessionId());
        var authorization =
                authorizations
                        .findById(authorizationId)
                        .orElseThrow(
                                () ->
                                        new ExecutionGateException(
                                                "AUTHORIZATION_NOT_FOUND",
                                                "Preparation execution authorization is unavailable"));
        validateIdentity(applicationId, authorization, request);
        if (authorization.getBegunAt() != null) {
            throw new ExecutionGateException(
                    "EXECUTION_ALREADY_BEGUN",
                    "Preparation execution authorization was already consumed");
        }
        OffsetDateTime now = OffsetDateTime.now();
        if (authorization.expiredAt(now)) {
            recoverUnavailable(
                    session, "Preparation execution authorization expired before execution began");
            return new BeginOutcome(
                    null,
                    new ExecutionGateException(
                            "EXECUTION_AUTHORIZATION_EXPIRED",
                            "Preparation execution authorization expired before execution began"));
        }
        if (session.getState() != SessionState.PREPARING_FIELDS) {
            throw new ExecutionGateException(
                    "SESSION_NOT_EXECUTABLE", "Preparation session is not executing fields");
        }
        PreparationApprovalDtos.Response approvalState = approvalService.status(applicationId);
        if (approvalState.status() != PreparationApprovalDtos.Status.CURRENT
                || approvalState.integrity() != PreparationApprovalDtos.Integrity.MATCHING
                || !approvalState.executable()) {
            recoverUnavailable(session, "Preparation approval changed before execution began");
            String reason =
                    approvalState.status() == PreparationApprovalDtos.Status.REVOKED
                            ? "APPROVAL_REVOKED"
                            : "AUTHORITATIVE_PLAN_STALE";
            return new BeginOutcome(
                    null,
                    new ExecutionGateException(
                            reason, "Preparation approval is no longer current for execution"));
        }
        approvalService.requireCurrentForExecution(
                applicationId,
                request.sessionId(),
                request.preparationApprovalId(),
                request.planHash(),
                false);
        authorization.begin(now);
        authorizations.saveAndFlush(authorization);
        return new BeginOutcome(response(authorization, AuthorizationStatus.CONSUMED, false), null);
    }

    public AuthorizationResponse status(Long applicationId, Long authorizationId) {
        var authorization =
                authorizations
                        .findById(authorizationId)
                        .orElseThrow(
                                () ->
                                        new ExecutionGateException(
                                                "AUTHORIZATION_NOT_FOUND",
                                                "Preparation execution authorization is unavailable"));
        if (!authorization.getApplicationId().equals(applicationId)) {
            throw new ExecutionGateException(
                    "AUTHORIZATION_IDENTITY_MISMATCH",
                    "Preparation execution authorization identity does not match");
        }
        PreparationApprovalDtos.Response approval = approvalService.status(applicationId);
        AuthorizationStatus state =
                authorization.getResult() != PreparationExecutionAuthorization.Result.AUTHORIZED
                                || authorization.isLegacyAuthorization()
                        ? AuthorizationStatus.INACTIVE
                        : authorization.getBegunAt() != null
                                ? AuthorizationStatus.CONSUMED
                                : authorization.expiredAt(OffsetDateTime.now())
                                        ? AuthorizationStatus.EXPIRED
                                        : approval.status()
                                                        == PreparationApprovalDtos.Status.REVOKED
                                                ? AuthorizationStatus.REVOKED
                                                : approval.status()
                                                                        != PreparationApprovalDtos
                                                                                .Status.CURRENT
                                                                || approval.integrity()
                                                                        != PreparationApprovalDtos
                                                                                .Integrity.MATCHING
                                                        ? AuthorizationStatus.DRIFTED
                                                        : AuthorizationStatus.CURRENT;
        return response(authorization, state, state == AuthorizationStatus.CURRENT);
    }

    private ApplicationPreparationSession session(Long app, Long id) {
        return sessions.findForExecution(id, app)
                .orElseThrow(
                        () ->
                                new ExecutionGateException(
                                        "SESSION_NOT_FOUND",
                                        "Preparation session not found for application"));
    }

    private Contract contract(
            PreparationApproval approval,
            FieldPreparationDtos.PlanResponse plan,
            PreparationExecutionAuthorization authorization) {
        int expectedExecutableFieldCount = plan.fields().size();
        List<String> unmapped =
                approval.getItems().stream()
                        .filter(
                                i ->
                                        !i.isRequired()
                                                && "INTENTIONALLY_UNMAPPED"
                                                        .equals(i.getMappingState()))
                        .map(PreparationApprovalItem::getExternalId)
                        .sorted()
                        .toList();
        List<FrozenMaterial> materials =
                approval.getItems().stream()
                        .filter(i -> "UPLOAD".equals(i.getItemKind()))
                        .sorted(Comparator.comparing(PreparationApprovalItem::getExternalId))
                        .map(
                                i ->
                                        new FrozenMaterial(
                                                i.getExternalId(),
                                                i.isRequired(),
                                                i.getMaterialId(),
                                                i.getMaterialType(),
                                                i.getMaterialFileSize(),
                                                i.getMaterialUpdatedAt()))
                        .toList();
        return new Contract(
                approval.getApplication().getId(),
                approval.getSession().getId(),
                approval.getId(),
                authorization.getId(),
                plan.id(),
                approval.getVersionNumber(),
                approval.getSchemaVersion(),
                approval.getPlanHash(),
                approval.getSnapshot().getId(),
                approval.getSnapshotFingerprint(),
                approval.getSession().getFormTarget().getNormalizedFormUrl(),
                authorization.getOccurredAt(),
                authorization.getExpiresAt(),
                AuthorizationStatus.CURRENT,
                expectedExecutableFieldCount,
                plan.fields(),
                unmapped,
                materials,
                false,
                "PREPARE_ONLY");
    }

    private void validateIdentity(
            Long applicationId,
            PreparationExecutionAuthorization authorization,
            BeginRequest request) {
        if (authorization.getResult() != PreparationExecutionAuthorization.Result.AUTHORIZED
                || !authorization.getApplicationId().equals(applicationId)
                || !authorization.getSessionId().equals(request.sessionId())
                || !Objects.equals(
                        authorization.getAuthorizedApprovalId(), request.preparationApprovalId())
                || !authorization.getRequestedPlanHash().equals(request.planHash())) {
            throw new ExecutionGateException(
                    "AUTHORIZATION_IDENTITY_MISMATCH",
                    "Preparation execution authorization identity does not match");
        }
    }

    private void recoverUnavailable(ApplicationPreparationSession session, String message) {
        if (session.getState() == SessionState.PREPARING_FIELDS) {
            session.executionAuthorizationExpired();
            sessions.saveAndFlush(session);
            events.save(
                    new PreparationSessionEvent(
                            session,
                            EventType.SESSION_PAUSED,
                            true,
                            message,
                            session.getCurrentPage(),
                            null));
        }
    }

    private AuthorizationResponse response(
            PreparationExecutionAuthorization value,
            AuthorizationStatus status,
            boolean executable) {
        PreparationApproval approval =
                approvals.findById(value.getAuthorizedApprovalId()).orElse(null);
        return new AuthorizationResponse(
                value.getId(),
                value.getApplicationId(),
                value.getSessionId(),
                approval == null ? null : approval.getSnapshot().getId(),
                value.getAuthorizedApprovalId(),
                value.getRequestedPlanHash(),
                value.getOccurredAt(),
                value.getExpiresAt(),
                value.getBegunAt(),
                status,
                executable,
                false,
                false,
                false,
                "PREPARE_ONLY");
    }

    private record BeginOutcome(AuthorizationResponse response, ExecutionGateException failure) {}
}

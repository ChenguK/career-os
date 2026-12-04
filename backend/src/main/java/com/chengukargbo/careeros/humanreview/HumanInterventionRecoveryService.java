package com.chengukargbo.careeros.humanreview;

import com.chengukargbo.careeros.common.exception.BusinessValidationException;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.util.HexFormat;
import java.util.Objects;
import java.util.Set;

@Service
@Transactional
public class HumanInterventionRecoveryService {
    private static final Set<HumanInterventionRecoveryOperation.State> NONTERMINAL =
            Set.of(
                    HumanInterventionRecoveryOperation.State.AUTHORIZATION_REQUIRED,
                    HumanInterventionRecoveryOperation.State.AUTHORIZED,
                    HumanInterventionRecoveryOperation.State.STARTING,
                    HumanInterventionRecoveryOperation.State.IN_PROGRESS,
                    HumanInterventionRecoveryOperation.State.WAITING_FOR_HUMAN);
    private static final Duration AUTHORIZATION_LIFETIME = Duration.ofMinutes(15);

    public record Projection(
            Long operationId,
            Long sourceTaskId,
            String state,
            String recoveryScopeHash,
            boolean authorizationRequired,
            OffsetDateTime authorizationExpiresAt,
            boolean executionAllowed,
            boolean restoreApprovedText,
            boolean reconstructApprovedMaterial,
            boolean createSupervisedLifecycle,
            boolean returnToHumanBoundary,
            boolean submissionAuthorized,
            Long resultingLifecycleId,
            Long resultingTaskId,
            String failureClassification,
            String recoveryClassification,
            Long predecessorOperationId,
            Long predecessorDispatchId,
            Long acceptedMaterialId,
            Long acceptedUploadResultId,
            Long acceptedProviderVerificationId) {}

    private final HumanInterventionRecoveryOperationRepository operations;
    private final HumanInterventionService interventions;
    private JdbcTemplate jdbc;
    private final HumanInterventionRecoveryLineageResolver lineage;
    private final Clock clock;
    private final HumanInterventionRacePersistence racePersistence;

    @Autowired
    public HumanInterventionRecoveryService(
            HumanInterventionRecoveryOperationRepository operations,
            HumanInterventionService interventions,
            HumanInterventionRecoveryLineageResolver lineage,
            HumanInterventionRacePersistence racePersistence) {
        this(operations, interventions, lineage, racePersistence, Clock.systemUTC());
    }

    @Autowired
    void setJdbc(JdbcTemplate value) {
        jdbc = value;
    }

    HumanInterventionRecoveryService(
            HumanInterventionRecoveryOperationRepository operations,
            HumanInterventionService interventions,
            HumanInterventionRecoveryLineageResolver lineage,
            Clock clock) {
        this(operations, interventions, lineage, null, clock);
    }

    private HumanInterventionRecoveryService(
            HumanInterventionRecoveryOperationRepository operations,
            HumanInterventionService interventions,
            HumanInterventionRecoveryLineageResolver lineage,
            HumanInterventionRacePersistence racePersistence,
            Clock clock) {
        this.operations = operations;
        this.interventions = interventions;
        this.lineage = lineage;
        this.racePersistence = racePersistence;
        this.clock = clock;
    }

    public Projection request(Long applicationId, Long taskId, String requestKey) {
        var decision = interventions.recover(applicationId, taskId);
        if (!decision.recoveryRequired()
                || !decision.freshProviderMutationAuthorityRequired()
                || decision.submissionAuthorityPresent()) {
            throw unavailable();
        }
        var frozen = lineage.resolve(applicationId, taskId);
        if (!lineage.executionStateValid(frozen)) {
            throw unavailable();
        }
        var evidence = lineage.acceptedAttachmentEvidence(frozen);
        String scope = scope(frozen, evidence);
        var existing =
                operations
                        .findFirstBySourceHumanReviewTaskIdAndRecoveryScopeHashAndStateInOrderByIdDesc(
                                taskId, scope, NONTERMINAL);
        if (existing.isPresent()) {
            return project(existing.get());
        }
        if (operations
                .findFirstBySourceHumanReviewTaskIdAndRecoveryScopeHashOrderByIdDesc(taskId, scope)
                .isPresent()) {
            throw new BusinessValidationException(
                    "Terminal recovery evidence cannot be reused; fresh historical evidence is required");
        }
        String key =
                hash(
                        (requestKey == null || requestKey.isBlank()
                                        ? "semantic"
                                        : requestKey.trim())
                                + "|"
                                + scope);
        var byKey = operations.findByIdempotencyKey(key);
        if (byKey.isPresent()) {
            return project(byKey.get());
        }
        try {
            var value =
                    new HumanInterventionRecoveryOperation(
                            frozen, evidence, key, scope, OffsetDateTime.now(clock));
            return project(
                    racePersistence == null
                            ? operations.saveAndFlush(value)
                            : racePersistence.insert(value));
        } catch (DataIntegrityViolationException race) {
            return project(
                    operations
                            .findFirstBySourceHumanReviewTaskIdAndRecoveryScopeHashAndStateInOrderByIdDesc(
                                    taskId, scope, NONTERMINAL)
                            .orElseThrow(() -> race));
        }
    }

    @Transactional(readOnly = true)
    public Projection get(Long applicationId, Long taskId, Long operationId) {
        return project(owned(applicationId, taskId, operationId));
    }

    public Projection authorize(Long applicationId, Long taskId, Long operationId, String actor) {
        var op = owned(applicationId, taskId, operationId);
        revalidate(op);
        var now = OffsetDateTime.now(clock);
        op.authorize(actor, now, now.plus(AUTHORIZATION_LIFETIME));
        return project(op);
    }

    public Projection start(Long applicationId, Long taskId, Long operationId) {
        var op = owned(applicationId, taskId, operationId);
        revalidate(op);
        op.begin(OffsetDateTime.now(clock));
        return project(op);
    }

    public Projection startFromUserGesture(
            Long applicationId, Long taskId, String requestKey, String actor) {
        var frozen = lineage.resolve(applicationId, taskId);
        var evidence = lineage.acceptedAttachmentEvidence(frozen);
        var existing =
                operations
                        .findFirstBySourceHumanReviewTaskIdAndRecoveryScopeHashAndStateInOrderByIdDesc(
                                taskId, scope(frozen, evidence), NONTERMINAL);
        var resolved =
                existing.map(this::project)
                        .orElseGet(() -> request(applicationId, taskId, requestKey));
        var op = owned(applicationId, taskId, resolved.operationId());
        if (existing.isPresent()) {
            revalidateForDispatch(op);
        } else {
            revalidate(op);
        }
        var now = OffsetDateTime.now(clock);
        if (op.getState() == HumanInterventionRecoveryOperation.State.AUTHORIZATION_REQUIRED
                || op.getState() == HumanInterventionRecoveryOperation.State.AUTHORIZED
                        && (op.getAuthorizationExpiresAt() == null
                                || !op.getAuthorizationExpiresAt().isAfter(now))) {
            revalidate(op);
            op.authorize(actor, now, now.plus(AUTHORIZATION_LIFETIME));
        }
        if (op.getState() == HumanInterventionRecoveryOperation.State.AUTHORIZED) {
            revalidate(op);
            op.begin(now);
        }
        return project(op);
    }

    public Projection startCompletedReviewReconstruction(
            Long applicationId, String requestKey, String actor) {
        Long taskId =
                jdbc.queryForObject(
                        """
            select t.id from application_human_review_tasks t join supervised_browser_sessions b on b.id=t.supervised_browser_session_id
             where t.application_id=? and t.state='RESOLVED' and t.intervention_state='COMPLETED'
               and b.ended_at is not null and b.terminal_classification='COMPLETED'
             order by t.resolved_at desc,t.id desc limit 1""",
                        Long.class,
                        applicationId);
        var frozen = lineage.resolve(applicationId, taskId);
        if (!lineage.completedReviewStateValid(frozen, null)) {
            throw unavailable();
        }
        String scope = completedReviewScope(frozen);
        var existing =
                operations
                        .findFirstBySourceHumanReviewTaskIdAndRecoveryScopeHashAndStateInOrderByIdDesc(
                                taskId, scope, NONTERMINAL);
        HumanInterventionRecoveryOperation op =
                existing.orElseGet(
                        () -> {
                            var prior =
                                    operations
                                            .findFirstBySourceHumanReviewTaskIdAndRecoveryScopeHashOrderByIdDesc(
                                                    taskId, scope);
                            if (prior.filter(
                                            value ->
                                                    value.getState()
                                                            == HumanInterventionRecoveryOperation
                                                                    .State.COMPLETED)
                                    .isPresent()) {
                                throw new BusinessValidationException(
                                        "Completed-review reconstruction already succeeded");
                            }
                            String key =
                                    hash(
                                            (requestKey == null || requestKey.isBlank()
                                                            ? "semantic"
                                                            : requestKey.trim())
                                                    + "|"
                                                    + scope
                                                    + "|after:"
                                                    + prior.map(
                                                                    HumanInterventionRecoveryOperation
                                                                            ::getId)
                                                            .orElse(0L));
                            var byKey = operations.findByIdempotencyKey(key);
                            if (byKey.isPresent()) {
                                return byKey.get();
                            }
                            return operations.saveAndFlush(
                                    new HumanInterventionRecoveryOperation(
                                            frozen,
                                            HumanInterventionRecoveryOperation
                                                    .COMPLETED_REVIEW_RECONSTRUCTION,
                                            key,
                                            scope,
                                            OffsetDateTime.now(clock)));
                        });
        var now = OffsetDateTime.now(clock);
        if (op.getState() == HumanInterventionRecoveryOperation.State.AUTHORIZATION_REQUIRED) {
            op.authorize(actor, now, now.plus(AUTHORIZATION_LIFETIME));
        }
        if (op.getState() == HumanInterventionRecoveryOperation.State.AUTHORIZED) {
            op.begin(now);
        }
        return project(op);
    }

    public Projection markInProgress(Long applicationId, Long taskId, Long operationId) {
        var op = owned(applicationId, taskId, operationId);
        op.inProgress();
        return project(op);
    }

    public Projection waitingForHuman(
            Long applicationId,
            Long taskId,
            Long operationId,
            Long lifecycleId,
            Long replacementTaskId) {
        var op = owned(applicationId, taskId, operationId);
        op.waitingForHuman(lifecycleId, replacementTaskId);
        return project(op);
    }

    public Projection fail(
            Long applicationId, Long taskId, Long operationId, String classification) {
        var op = owned(applicationId, taskId, operationId);
        op.fail(classification);
        return project(op);
    }

    private void revalidate(HumanInterventionRecoveryOperation op) {
        var current = lineage.resolve(op.getApplicationId(), op.getSourceHumanReviewTaskId());
        if (!scopeFor(op, current).equals(op.getRecoveryScopeHash())
                || !lineage.executionStateValid(current)) {
            throw new BusinessValidationException(
                    "Recovery authority no longer matches current authoritative state");
        }
    }

    private void revalidateForDispatch(HumanInterventionRecoveryOperation op) {
        var current = lineage.resolve(op.getApplicationId(), op.getSourceHumanReviewTaskId());
        if (!scopeForDispatch(op, current).equals(op.getRecoveryScopeHash())
                || !executionStateValidForDispatch(op, current)) {
            throw new BusinessValidationException(
                    "Recovery authority no longer matches current authoritative state");
        }
    }

    private String scopeFor(
            HumanInterventionRecoveryOperation op,
            HumanInterventionRecoveryOperation.Lineage current) {
        if (op.getRecoveryClassification() == null) {
            return scope(current);
        }
        var e = lineage.acceptedAttachmentEvidence(current);
        if (!Objects.equals(op.getPredecessorRecoveryOperationId(), e.predecessorOperationId())
                || !Objects.equals(op.getPredecessorDispatchAttemptId(), e.predecessorDispatchId())
                || !Objects.equals(op.getAcceptedMaterialId(), e.materialId())
                || !Objects.equals(
                        op.getAcceptedMaterialAuthorizationId(), e.materialAuthorizationId())
                || !Objects.equals(op.getAcceptedUploadResultId(), e.uploadResultId())
                || !Objects.equals(
                        op.getAcceptedProviderVerificationId(), e.providerVerificationId())) {
            throw new BusinessValidationException(
                    "Accepted-attachment recovery evidence no longer matches");
        }
        return scope(current, e);
    }

    String scopeForDispatch(
            HumanInterventionRecoveryOperation op,
            HumanInterventionRecoveryOperation.Lineage current) {
        if (HumanInterventionRecoveryOperation.COMPLETED_REVIEW_RECONSTRUCTION.equals(
                op.getRecoveryClassification())) {
            return completedReviewScope(current);
        }
        if (op.getRecoveryClassification() == null) {
            return scope(current);
        }
        var e = lineage.acceptedAttachmentEvidenceForDispatch(current, op.getId());
        if (!Objects.equals(op.getPredecessorRecoveryOperationId(), e.predecessorOperationId())
                || !Objects.equals(op.getPredecessorDispatchAttemptId(), e.predecessorDispatchId())
                || !Objects.equals(op.getAcceptedMaterialId(), e.materialId())
                || !Objects.equals(
                        op.getAcceptedMaterialAuthorizationId(), e.materialAuthorizationId())
                || !Objects.equals(op.getAcceptedUploadResultId(), e.uploadResultId())
                || !Objects.equals(
                        op.getAcceptedProviderVerificationId(), e.providerVerificationId())) {
            throw new BusinessValidationException(
                    "Accepted-attachment recovery evidence no longer matches");
        }
        return scope(current, e);
    }

    boolean executionStateValidForDispatch(
            HumanInterventionRecoveryOperation op,
            HumanInterventionRecoveryOperation.Lineage current) {
        return HumanInterventionRecoveryOperation.COMPLETED_REVIEW_RECONSTRUCTION.equals(
                        op.getRecoveryClassification())
                ? lineage.completedReviewStateValid(current, op.getId())
                : lineage.executionStateValidForDispatch(current, op.getId());
    }

    private HumanInterventionRecoveryOperation owned(Long app, Long task, Long id) {
        var op =
                operations
                        .findById(id)
                        .orElseThrow(
                                () ->
                                        new BusinessValidationException(
                                                "Recovery operation not found"));
        if (!op.getApplicationId().equals(app) || !op.getSourceHumanReviewTaskId().equals(task)) {
            throw new BusinessValidationException("Recovery operation lineage does not match");
        }
        return op;
    }

    private Projection project(HumanInterventionRecoveryOperation op) {
        var now = OffsetDateTime.now(clock);
        boolean allowed =
                op.getState() == HumanInterventionRecoveryOperation.State.AUTHORIZED
                        && op.getAuthorizationExpiresAt() != null
                        && op.getAuthorizationExpiresAt().isAfter(now);
        return new Projection(
                op.getId(),
                op.getSourceHumanReviewTaskId(),
                op.getState().name(),
                op.getRecoveryScopeHash(),
                op.getState() == HumanInterventionRecoveryOperation.State.AUTHORIZATION_REQUIRED,
                op.getAuthorizationExpiresAt(),
                allowed,
                op.isRestoreApprovedText(),
                op.isReconstructApprovedMaterial(),
                op.isCreateSupervisedLifecycle(),
                op.isReturnToHumanBoundary(),
                op.isSubmissionAuthorized(),
                op.getResultingSupervisedBrowserSessionId(),
                op.getResultingHumanReviewTaskId(),
                op.getFailureClassification(),
                op.getRecoveryClassification(),
                op.getPredecessorRecoveryOperationId(),
                op.getPredecessorDispatchAttemptId(),
                op.getAcceptedMaterialId(),
                op.getAcceptedUploadResultId(),
                op.getAcceptedProviderVerificationId());
    }

    static String scope(HumanInterventionRecoveryOperation.Lineage l) {
        return hash(
                String.join(
                        "|",
                        String.valueOf(l.taskId()),
                        String.valueOf(l.lifecycleId()),
                        String.valueOf(l.applicationId()),
                        String.valueOf(l.sessionId()),
                        String.valueOf(l.snapshotId()),
                        l.snapshotFingerprint(),
                        String.valueOf(l.approvalId()),
                        String.valueOf(l.approvalVersion()),
                        String.valueOf(l.planId()),
                        l.planHash(),
                        String.valueOf(l.recoveryAssessmentId()),
                        "RESTORE_TEXT",
                        "RECONSTRUCT_MATERIAL",
                        "CREATE_LIFECYCLE",
                        "RETURN_TO_HUMAN",
                        "SUBMISSION_FALSE"));
    }

    static String scope(
            HumanInterventionRecoveryOperation.Lineage l,
            HumanInterventionRecoveryOperation.AcceptedAttachmentEvidence e) {
        return hash(
                String.join(
                        "|",
                        HumanInterventionRecoveryOperation.ACCEPTED_ATTACHMENT_BROWSER_LOSS,
                        String.valueOf(l.applicationId()),
                        String.valueOf(l.sessionId()),
                        String.valueOf(l.taskId()),
                        String.valueOf(l.lifecycleId()),
                        String.valueOf(e.predecessorOperationId()),
                        String.valueOf(e.predecessorDispatchId()),
                        String.valueOf(e.materialId()),
                        String.valueOf(e.materialAuthorizationId()),
                        String.valueOf(e.uploadResultId()),
                        String.valueOf(e.providerVerificationId()),
                        String.valueOf(l.snapshotId()),
                        l.snapshotFingerprint(),
                        String.valueOf(l.approvalId()),
                        String.valueOf(l.approvalVersion()),
                        String.valueOf(l.planId()),
                        l.planHash(),
                        "DISCOVER_SURFACE",
                        "RESTORE_TEXT",
                        "ONE_MATERIAL_INTERACTION",
                        "VERIFY_ATTACHMENT",
                        "VERIFY_REQUIRED_STATE",
                        "RETURN_TO_HUMAN",
                        "SUBMISSION_FALSE"));
    }

    static String completedReviewScope(HumanInterventionRecoveryOperation.Lineage l) {
        return hash(
                String.join(
                        "|",
                        HumanInterventionRecoveryOperation.COMPLETED_REVIEW_RECONSTRUCTION,
                        String.valueOf(l.applicationId()),
                        String.valueOf(l.sessionId()),
                        String.valueOf(l.taskId()),
                        String.valueOf(l.lifecycleId()),
                        String.valueOf(l.snapshotId()),
                        l.snapshotFingerprint(),
                        String.valueOf(l.approvalId()),
                        String.valueOf(l.approvalVersion()),
                        String.valueOf(l.planId()),
                        l.planHash(),
                        "DISCOVER_SURFACE",
                        "RESTORE_TEXT",
                        "ONE_MATERIAL_INTERACTION",
                        "VERIFY_ATTACHMENT",
                        "HUMAN_PROVIDER_INPUT",
                        "SUBMISSION_FALSE"));
    }

    static String hash(String value) {
        try {
            return HexFormat.of()
                    .formatHex(
                            MessageDigest.getInstance("SHA-256")
                                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static BusinessValidationException unavailable() {
        return new BusinessValidationException(
                "Human intervention is not eligible for recovery authorization");
    }
}

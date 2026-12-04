package com.chengukargbo.careeros.preparation;

import static com.chengukargbo.careeros.preparation.PreparationApprovalDtos.*;

import com.chengukargbo.careeros.applications.*;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.materials.*;
import com.chengukargbo.careeros.preparation.PreparationEnums.SessionState;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Service
public class PreparationApprovalService {
    static final String SCHEMA_VERSION = "1";
    private final AtsPreparationPlanService plans;
    private final ApplicationRepository applications;
    private final ApplicationPreparationSessionRepository sessions;
    private final FormObservationSnapshotRepository snapshots;
    private final CareerMaterialRepository materials;
    private final PreparationApprovalRepository approvals;
    private final PreparationApprovalRevocationRepository revocations;
    private final PreparationExecutionAuthorizationRepository executions;

    public PreparationApprovalService(
            AtsPreparationPlanService plans,
            ApplicationRepository applications,
            ApplicationPreparationSessionRepository sessions,
            FormObservationSnapshotRepository snapshots,
            CareerMaterialRepository materials,
            PreparationApprovalRepository approvals,
            PreparationApprovalRevocationRepository revocations,
            PreparationExecutionAuthorizationRepository executions) {
        this.plans = plans;
        this.applications = applications;
        this.sessions = sessions;
        this.snapshots = snapshots;
        this.materials = materials;
        this.approvals = approvals;
        this.revocations = revocations;
        this.executions = executions;
    }

    @Transactional(readOnly = true)
    public Response status(Long applicationId) {
        applications
                .findById(applicationId)
                .orElseThrow(() -> new ApplicationNotFoundException(applicationId));
        Contract current = null;
        try {
            current = contract(applicationId, false, false);
        } catch (RuntimeException ignored) {
        }
        var latest =
                approvals
                        .findFirstByApplicationIdOrderByVersionNumberDescIdDesc(applicationId)
                        .orElse(null);
        if (latest == null) {
            return empty(applicationId, current);
        }
        var revoked = revocations.findByApprovalId(latest.getId()).orElse(null);
        boolean matching =
                current != null
                        && latest.getPlanHash().equals(current.hash())
                        && latest.getSession().getId().equals(current.session().getId())
                        && latest.getSnapshot().getId().equals(current.snapshot().getId())
                        && latest.getSnapshotFingerprint()
                                .equals(current.snapshot().getSnapshotFingerprint());
        var execution =
                executions
                        .findFirstBySessionIdAndResultOrderByOccurredAtDescIdDesc(
                                latest.getSession().getId(),
                                PreparationExecutionAuthorization.Result.AUTHORIZED)
                        .filter(value -> latest.getId().equals(value.getAuthorizedApprovalId()))
                        .orElse(null);
        boolean executed =
                execution != null
                        && (execution.getBegunAt() != null || execution.isLegacyAuthorization());
        boolean pending =
                execution != null
                        && execution.getBegunAt() == null
                        && !execution.isLegacyAuthorization();
        Status state =
                revoked != null
                        ? Status.REVOKED
                        : !matching
                                ? Status.STALE
                                : executed
                                        ? Status.EXECUTED
                                        : latest.getSession().getState()
                                                                == SessionState.WAITING_FOR_USER
                                                        || (pending
                                                                && latest.getSession().getState()
                                                                        == SessionState
                                                                                .PREPARING_FIELDS)
                                                ? Status.CURRENT
                                                : Status.INACTIVE;
        return response(latest, current, state, revoked == null ? null : revoked.getRevokedAt());
    }

    @Transactional
    public Response approve(Long applicationId, ApproveRequest request) {
        Contract current = contract(applicationId, true, true);
        if (!current.hash().equals(request.planHash())) {
            throw new BusinessValidationException(
                    "Preparation plan changed; review the current plan before approving");
        }
        var latest =
                approvals
                        .findFirstByApplicationIdOrderByVersionNumberDescIdDesc(applicationId)
                        .orElse(null);
        if (latest != null
                && !revocations.existsByApprovalId(latest.getId())
                && latest.getPlanHash().equals(current.hash())) {
            return response(latest, current, Status.CURRENT, null);
        }
        var application =
                applications
                        .findById(applicationId)
                        .orElseThrow(() -> new ApplicationNotFoundException(applicationId));
        int version = Math.toIntExact(approvals.countByApplicationId(applicationId) + 1);
        var approval =
                new PreparationApproval(
                        application,
                        current.session(),
                        current.snapshot(),
                        SCHEMA_VERSION,
                        current.hash(),
                        version);
        for (int i = 0; i < current.items().size(); i++) {
            var frozen = current.items().get(i);
            var item = new PreparationApprovalItem(approval, frozen, i);
            if (current.bindings().containsKey(frozen.externalId())) {
                item.bindSelection(current.bindings().get(frozen.externalId()));
            }
            approval.add(item);
        }
        return response(approvals.saveAndFlush(approval), current, Status.CURRENT, null);
    }

    @Transactional
    public Response revoke(Long applicationId) {
        var latest =
                approvals
                        .findFirstByApplicationIdOrderByVersionNumberDescIdDesc(applicationId)
                        .orElseThrow(
                                () ->
                                        new BusinessValidationException(
                                                "No preparation approval exists"));
        if (!latest.getApplication().getId().equals(applicationId)) {
            throw new BusinessValidationException(
                    "Preparation approval does not belong to the application");
        }
        var existing = revocations.findByApprovalId(latest.getId()).orElse(null);
        if (existing == null) {
            existing = revocations.saveAndFlush(new PreparationApprovalRevocation(latest));
        }
        Contract current = null;
        try {
            current = contract(applicationId, false, false);
        } catch (RuntimeException ignored) {
        }
        return response(latest, current, Status.REVOKED, existing.getRevokedAt());
    }

    // Compare the same frozen answers/material identities across a local checkpoint copy.
    @Transactional(readOnly = true)
    List<FrozenItem> checkpointContents(Long applicationId) {
        return contract(applicationId, false, false).items();
    }

    @Transactional(readOnly = true)
    public String currentPlanHash(Long applicationId) {
        return contract(applicationId, false, true).hash();
    }

    @Transactional(readOnly = true)
    public ExecutionApproval requireCurrentForExecution(
            Long applicationId, Long sessionId, Long approvalId, String suppliedHash) {
        return requireCurrentForExecution(applicationId, sessionId, approvalId, suppliedHash, true);
    }

    public ExecutionApproval requireCurrentForExecution(
            Long applicationId,
            Long sessionId,
            Long approvalId,
            String suppliedHash,
            boolean requireWaiting) {
        var latest =
                approvals
                        .findFirstByApplicationIdOrderByVersionNumberDescIdDesc(applicationId)
                        .orElseThrow(
                                () ->
                                        new ExecutionGateException(
                                                "APPROVAL_NOT_FOUND",
                                                "A current preparation approval is required"));
        if (!latest.getId().equals(approvalId) || !latest.getSession().getId().equals(sessionId)) {
            throw new ExecutionGateException(
                    "APPROVAL_IDENTITY_MISMATCH", "Preparation approval identity does not match");
        }
        if (revocations.existsByApprovalId(latest.getId())) {
            throw new ExecutionGateException(
                    "APPROVAL_REVOKED", "Preparation approval was revoked");
        }
        if (!latest.getPlanHash().equals(suppliedHash)) {
            throw new ExecutionGateException(
                    "PLAN_HASH_MISMATCH", "Preparation approval hash does not match");
        }
        Contract current;
        try {
            current = contract(applicationId, true, requireWaiting);
        } catch (RuntimeException exception) {
            throw new ExecutionGateException(
                    "AUTHORITATIVE_PLAN_STALE", "Preparation approval is no longer current");
        }
        if (!current.session().getId().equals(sessionId)
                || !latest.getPlanHash().equals(current.hash())
                || !latest.getSnapshot().getId().equals(current.snapshot().getId())
                || !latest.getSnapshotFingerprint()
                        .equals(current.snapshot().getSnapshotFingerprint())) {
            throw new ExecutionGateException(
                    "AUTHORITATIVE_PLAN_STALE", "Preparation approval is no longer current");
        }
        return new ExecutionApproval(latest, current.session(), current.snapshot());
    }

    private Contract contract(Long applicationId, boolean approving, boolean requireWaiting) {
        var plan = plans.get(applicationId);
        var session =
                sessions.findFirstByApplicationIdOrderByCreatedAtDescIdDesc(applicationId)
                        .orElseThrow(
                                () ->
                                        new BusinessValidationException(
                                                "No preparation session is available"));
        var snapshot =
                snapshots
                        .findByIdAndFormTargetApplicationId(plan.snapshotId(), applicationId)
                        .orElseThrow(
                                () ->
                                        new BusinessValidationException(
                                                "Preparation snapshot is unavailable"));
        if (approving
                && snapshot.getQuestions().stream()
                        .anyMatch(
                                q ->
                                        q.isActive()
                                                && q.isRequired()
                                                && q.getContext() != null
                                                && q.getContext().survey()
                                                && plan.items().stream()
                                                        .noneMatch(
                                                                i ->
                                                                        i.externalId()
                                                                                        .equals(
                                                                                                q
                                                                                                        .getExternalQuestionId())
                                                                                && i
                                                                                                .selectionBinding()
                                                                                        != null
                                                                                && i.status()
                                                                                        == AtsPreparationPlanDtos
                                                                                                .ItemStatus
                                                                                                .READY))) {
            throw new BusinessValidationException(
                    "Survey execution requires a current exact approval binding and a verified provider capability; local approval alone is insufficient");
        }
        if (requireWaiting && session.getState() != SessionState.WAITING_FOR_USER) {
            throw new BusinessValidationException(
                    "Preparation session must be waiting for user review");
        }
        if (snapshot.getPreparationSession() == null
                || !snapshot.getPreparationSession().getId().equals(session.getId())) {
            throw new BusinessValidationException(
                    "Preparation session and snapshot lineage do not match");
        }
        if (!snapshot.getSnapshotFingerprint().equals(plan.snapshotFingerprint())
                || !snapshot.getSnapshotFingerprint().equals(session.getCheckpointSnapshotHash())) {
            throw new BusinessValidationException("Preparation snapshot fingerprint changed");
        }
        if (approving
                && (!plan.summary().automationReady()
                        || plan.summary().blockedRequired() > 0
                        || !plan.summary().blockers().isEmpty())) {
            throw new BusinessValidationException("Preparation plan is not ready for approval");
        }
        List<FrozenItem> items =
                plan.items().stream()
                        .map(this::freeze)
                        .sorted(
                                Comparator.comparing(FrozenItem::itemKind)
                                        .thenComparing(FrozenItem::externalId))
                        .toList();
        var bindings = new java.util.TreeMap<String, SelectionExecutionBinding>();
        for (var item : plan.items()) {
            if (item.selectionBinding() != null) {
                item.selectionBinding().validate();
                bindings.put(item.externalId(), item.selectionBinding());
            }
        }
        String hash =
                hash(
                        applicationId,
                        session.getId(),
                        snapshot.getId(),
                        snapshot.getSnapshotFingerprint(),
                        items);
        if (!bindings.isEmpty()) {
            hash =
                    GuardedSelectionPlanningService.hash(
                            hash
                                    + "|"
                                    + bindings.entrySet().stream()
                                            .map(
                                                    e ->
                                                            e.getKey()
                                                                    + "|"
                                                                    + SelectionExecutionBinding
                                                                            .json(e.getValue()))
                                            .collect(java.util.stream.Collectors.joining("|")));
        }
        return new Contract(session, snapshot, items, hash, Map.copyOf(bindings));
    }

    private FrozenItem freeze(AtsPreparationPlanDtos.Item item) {
        if (item.kind() == AtsPreparationPlanDtos.ItemKind.UPLOAD && item.artifactId() != null) {
            CareerMaterial material =
                    materials
                            .findById(item.artifactId())
                            .orElseThrow(
                                    () ->
                                            new BusinessValidationException(
                                                    "Approved career material is unavailable"));
            return new FrozenItem(
                    item.kind().name(),
                    item.externalId(),
                    item.required(),
                    item.inputType(),
                    null,
                    null,
                    item.authoritySource(),
                    item.status().name(),
                    item.blocker(),
                    null,
                    material.getId(),
                    material.getMaterialType().name(),
                    material.getStorageKey(),
                    material.getFileSize(),
                    material.getUpdatedAt().truncatedTo(ChronoUnit.MICROS),
                    material.getContentSha256(),
                    material.getOriginalFilename(),
                    material.getArtifactScope(),
                    material.getGenerationVersion());
        }
        return new FrozenItem(
                item.kind().name(),
                item.externalId(),
                item.required(),
                item.inputType(),
                item.mappingState() == null ? null : item.mappingState().name(),
                item.canonicalKey(),
                item.authoritySource(),
                item.status().name(),
                item.blocker(),
                item.status() == AtsPreparationPlanDtos.ItemStatus.READY ? item.safeValue() : null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null);
    }

    private String hash(
            Long applicationId,
            Long sessionId,
            Long snapshotId,
            String fingerprint,
            List<FrozenItem> items) {
        StringBuilder value = new StringBuilder();
        append(value, SCHEMA_VERSION);
        append(value, applicationId);
        append(value, sessionId);
        append(value, snapshotId);
        append(value, fingerprint);
        for (FrozenItem item : items) {
            append(value, item.itemKind());
            append(value, item.externalId());
            append(value, item.required());
            append(value, item.inputType());
            append(value, item.mappingState());
            append(value, item.canonicalKey());
            append(value, item.authoritySource());
            append(value, item.readinessState());
            append(value, item.blocking());
            append(value, item.approvedValue());
            append(value, item.materialId());
            append(value, item.materialType());
            append(value, item.materialStorageKey());
            append(value, item.materialFileSize());
            append(value, item.materialUpdatedAt());
            append(value, item.materialSha256());
            append(value, item.materialOriginalFilename());
            append(value, item.materialArtifactScope());
            append(value, item.materialGenerationVersion());
        }
        try {
            return HexFormat.of()
                    .formatHex(
                            MessageDigest.getInstance("SHA-256")
                                    .digest(value.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private void append(StringBuilder target, Object value) {
        String text = value == null ? "" : String.valueOf(value);
        target.append(text.length()).append(':').append(text).append('|');
    }

    private Response empty(Long applicationId, Contract current) {
        return new Response(
                applicationId,
                SCHEMA_VERSION,
                current == null ? null : current.hash(),
                Status.NONE,
                null,
                false,
                null,
                null,
                null,
                current == null ? null : current.snapshot().getId(),
                current == null ? null : current.snapshot().getSnapshotFingerprint(),
                null,
                null,
                null,
                null,
                List.of());
    }

    private Response response(
            PreparationApproval approval,
            Contract current,
            Status status,
            OffsetDateTime revokedAt) {
        boolean matching =
                current != null
                        && approval.getPlanHash().equals(current.hash())
                        && approval.getSession().getId().equals(current.session().getId())
                        && approval.getSnapshot().getId().equals(current.snapshot().getId())
                        && approval.getSnapshotFingerprint()
                                .equals(current.snapshot().getSnapshotFingerprint());
        return new Response(
                approval.getApplication().getId(),
                approval.getSchemaVersion(),
                current == null ? null : current.hash(),
                status,
                matching ? Integrity.MATCHING : Integrity.DRIFTED,
                status == Status.CURRENT,
                approval.getId(),
                approval.getVersionNumber(),
                approval.getSession().getId(),
                approval.getSnapshot().getId(),
                approval.getSnapshotFingerprint(),
                approval.getPlanHash(),
                approval.getApprovalSource(),
                approval.getApprovedAt(),
                revokedAt,
                approval.getItems().stream()
                        .map(
                                i ->
                                        new PreparationApprovalDtos.FrozenItem(
                                                i.getItemKind(),
                                                i.getExternalId(),
                                                i.isRequired(),
                                                i.getInputType(),
                                                i.getMappingState(),
                                                i.getCanonicalKey(),
                                                i.getAuthoritySource(),
                                                i.getReadinessState(),
                                                i.isBlocking(),
                                                i.getMaterialId(),
                                                i.getMaterialType()))
                        .toList());
    }

    record FrozenItem(
            String itemKind,
            String externalId,
            boolean required,
            String inputType,
            String mappingState,
            String canonicalKey,
            String authoritySource,
            String readinessState,
            boolean blocking,
            String approvedValue,
            Long materialId,
            String materialType,
            String materialStorageKey,
            Long materialFileSize,
            OffsetDateTime materialUpdatedAt,
            String materialSha256,
            String materialOriginalFilename,
            String materialArtifactScope,
            Integer materialGenerationVersion) {
        FrozenItem(
                String itemKind,
                String externalId,
                boolean required,
                String inputType,
                String mappingState,
                String canonicalKey,
                String authoritySource,
                String readinessState,
                boolean blocking,
                String approvedValue,
                Long materialId,
                String materialType,
                String materialStorageKey,
                Long materialFileSize,
                OffsetDateTime materialUpdatedAt) {
            this(
                    itemKind,
                    externalId,
                    required,
                    inputType,
                    mappingState,
                    canonicalKey,
                    authoritySource,
                    readinessState,
                    blocking,
                    approvedValue,
                    materialId,
                    materialType,
                    materialStorageKey,
                    materialFileSize,
                    materialUpdatedAt,
                    null,
                    null,
                    null,
                    null);
        }
    }

    private record Contract(
            ApplicationPreparationSession session,
            FormObservationSnapshot snapshot,
            List<FrozenItem> items,
            String hash,
            Map<String, SelectionExecutionBinding> bindings) {}

    record ExecutionApproval(
            PreparationApproval approval,
            ApplicationPreparationSession session,
            FormObservationSnapshot snapshot) {}

    static class ExecutionGateException extends BusinessValidationException {
        private final String reason;

        ExecutionGateException(String reason, String message) {
            super(message);
            this.reason = reason;
        }

        String reason() {
            return reason;
        }
    }
}

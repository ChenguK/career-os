package com.chengukargbo.careeros.humanreview;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.util.HexFormat;
import java.util.Set;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;

@Service @Transactional
public class HumanInterventionRecoveryService {
    private static final Set<HumanInterventionRecoveryOperation.State> NONTERMINAL=Set.of(HumanInterventionRecoveryOperation.State.AUTHORIZATION_REQUIRED,HumanInterventionRecoveryOperation.State.AUTHORIZED,HumanInterventionRecoveryOperation.State.STARTING,HumanInterventionRecoveryOperation.State.IN_PROGRESS,HumanInterventionRecoveryOperation.State.WAITING_FOR_HUMAN);
    private static final Duration AUTHORIZATION_LIFETIME=Duration.ofMinutes(15);
    public record Projection(Long operationId,Long sourceTaskId,String state,String recoveryScopeHash,boolean authorizationRequired,
        OffsetDateTime authorizationExpiresAt,boolean executionAllowed,boolean restoreApprovedText,boolean reconstructApprovedMaterial,
        boolean createSupervisedLifecycle,boolean returnToHumanBoundary,boolean submissionAuthorized,Long resultingLifecycleId,Long resultingTaskId,String failureClassification){}
    private final HumanInterventionRecoveryOperationRepository operations;private final HumanInterventionService interventions;
    private final HumanInterventionRecoveryLineageResolver lineage;private final Clock clock;private final HumanInterventionRacePersistence racePersistence;
    @Autowired public HumanInterventionRecoveryService(HumanInterventionRecoveryOperationRepository operations,HumanInterventionService interventions,HumanInterventionRecoveryLineageResolver lineage,HumanInterventionRacePersistence racePersistence){this(operations,interventions,lineage,racePersistence,Clock.systemUTC());}
    HumanInterventionRecoveryService(HumanInterventionRecoveryOperationRepository operations,HumanInterventionService interventions,HumanInterventionRecoveryLineageResolver lineage,Clock clock){this(operations,interventions,lineage,null,clock);}
    private HumanInterventionRecoveryService(HumanInterventionRecoveryOperationRepository operations,HumanInterventionService interventions,HumanInterventionRecoveryLineageResolver lineage,HumanInterventionRacePersistence racePersistence,Clock clock){this.operations=operations;this.interventions=interventions;this.lineage=lineage;this.racePersistence=racePersistence;this.clock=clock;}

    public Projection request(Long applicationId,Long taskId,String requestKey){
        var decision=interventions.recover(applicationId,taskId);if(!decision.recoveryRequired()||!decision.freshProviderMutationAuthorityRequired()||decision.submissionAuthorityPresent())throw unavailable();
        var frozen=lineage.resolve(applicationId,taskId);if(!lineage.executionStateValid(frozen))throw unavailable();String scope=scope(frozen);
        var existing=operations.findFirstBySourceHumanReviewTaskIdAndRecoveryScopeHashAndStateInOrderByIdDesc(taskId,scope,NONTERMINAL);if(existing.isPresent())return project(existing.get());
        String key=hash((requestKey==null||requestKey.isBlank()?"semantic":requestKey.trim())+"|"+scope);var byKey=operations.findByIdempotencyKey(key);if(byKey.isPresent())return project(byKey.get());
        try{var value=new HumanInterventionRecoveryOperation(frozen,key,scope,OffsetDateTime.now(clock));return project(racePersistence==null?operations.saveAndFlush(value):racePersistence.insert(value));}
        catch(DataIntegrityViolationException race){return project(operations.findFirstBySourceHumanReviewTaskIdAndRecoveryScopeHashAndStateInOrderByIdDesc(taskId,scope,NONTERMINAL).orElseThrow(()->race));}
    }
    @Transactional(readOnly=true) public Projection get(Long applicationId,Long taskId,Long operationId){return project(owned(applicationId,taskId,operationId));}
    public Projection authorize(Long applicationId,Long taskId,Long operationId,String actor){var op=owned(applicationId,taskId,operationId);revalidate(op);var now=OffsetDateTime.now(clock);op.authorize(actor,now,now.plus(AUTHORIZATION_LIFETIME));return project(op);}
    public Projection start(Long applicationId,Long taskId,Long operationId){var op=owned(applicationId,taskId,operationId);revalidate(op);op.begin(OffsetDateTime.now(clock));return project(op);}
    public Projection startFromUserGesture(Long applicationId,Long taskId,String requestKey,String actor){
        var frozen=lineage.resolve(applicationId,taskId);var existing=operations.findFirstBySourceHumanReviewTaskIdAndRecoveryScopeHashAndStateInOrderByIdDesc(taskId,scope(frozen),NONTERMINAL);
        var resolved=existing.map(this::project).orElseGet(()->request(applicationId,taskId,requestKey));var op=owned(applicationId,taskId,resolved.operationId());if(existing.isPresent())revalidateForDispatch(op);else revalidate(op);var now=OffsetDateTime.now(clock);
        if(op.getState()==HumanInterventionRecoveryOperation.State.AUTHORIZATION_REQUIRED||op.getState()==HumanInterventionRecoveryOperation.State.AUTHORIZED&&(op.getAuthorizationExpiresAt()==null||!op.getAuthorizationExpiresAt().isAfter(now))){revalidate(op);op.authorize(actor,now,now.plus(AUTHORIZATION_LIFETIME));}
        if(op.getState()==HumanInterventionRecoveryOperation.State.AUTHORIZED){revalidate(op);op.begin(now);}
        return project(op);
    }
    public Projection markInProgress(Long applicationId,Long taskId,Long operationId){var op=owned(applicationId,taskId,operationId);op.inProgress();return project(op);}
    public Projection waitingForHuman(Long applicationId,Long taskId,Long operationId,Long lifecycleId,Long replacementTaskId){var op=owned(applicationId,taskId,operationId);op.waitingForHuman(lifecycleId,replacementTaskId);return project(op);}
    public Projection fail(Long applicationId,Long taskId,Long operationId,String classification){var op=owned(applicationId,taskId,operationId);op.fail(classification);return project(op);}
    private void revalidate(HumanInterventionRecoveryOperation op){var current=lineage.resolve(op.getApplicationId(),op.getSourceHumanReviewTaskId());if(!scope(current).equals(op.getRecoveryScopeHash())||!lineage.executionStateValid(current))throw new BusinessValidationException("Recovery authority no longer matches current authoritative state");}
    private void revalidateForDispatch(HumanInterventionRecoveryOperation op){var current=lineage.resolve(op.getApplicationId(),op.getSourceHumanReviewTaskId());if(!scope(current).equals(op.getRecoveryScopeHash())||!lineage.executionStateValidForDispatch(current,op.getId()))throw new BusinessValidationException("Recovery authority no longer matches current authoritative state");}
    private HumanInterventionRecoveryOperation owned(Long app,Long task,Long id){var op=operations.findById(id).orElseThrow(()->new BusinessValidationException("Recovery operation not found"));if(!op.getApplicationId().equals(app)||!op.getSourceHumanReviewTaskId().equals(task))throw new BusinessValidationException("Recovery operation lineage does not match");return op;}
    private Projection project(HumanInterventionRecoveryOperation op){var now=OffsetDateTime.now(clock);boolean allowed=op.getState()==HumanInterventionRecoveryOperation.State.AUTHORIZED&&op.getAuthorizationExpiresAt()!=null&&op.getAuthorizationExpiresAt().isAfter(now);return new Projection(op.getId(),op.getSourceHumanReviewTaskId(),op.getState().name(),op.getRecoveryScopeHash(),op.getState()==HumanInterventionRecoveryOperation.State.AUTHORIZATION_REQUIRED,op.getAuthorizationExpiresAt(),allowed,op.isRestoreApprovedText(),op.isReconstructApprovedMaterial(),op.isCreateSupervisedLifecycle(),op.isReturnToHumanBoundary(),op.isSubmissionAuthorized(),op.getResultingSupervisedBrowserSessionId(),op.getResultingHumanReviewTaskId(),op.getFailureClassification());}
    static String scope(HumanInterventionRecoveryOperation.Lineage l){return hash(String.join("|",String.valueOf(l.taskId()),String.valueOf(l.lifecycleId()),String.valueOf(l.applicationId()),String.valueOf(l.sessionId()),String.valueOf(l.snapshotId()),l.snapshotFingerprint(),String.valueOf(l.approvalId()),String.valueOf(l.approvalVersion()),String.valueOf(l.planId()),l.planHash(),String.valueOf(l.recoveryAssessmentId()),"RESTORE_TEXT","RECONSTRUCT_MATERIAL","CREATE_LIFECYCLE","RETURN_TO_HUMAN","SUBMISSION_FALSE"));}
    static String hash(String value){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException(e);}}
    private static BusinessValidationException unavailable(){return new BusinessValidationException("Human intervention is not eligible for recovery authorization");}
}

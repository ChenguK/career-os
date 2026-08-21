package com.chengukargbo.careeros.preparation;

import static com.chengukargbo.careeros.preparation.PreparationExecutionDtos.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import com.chengukargbo.careeros.applications.lock.ApplicationLockGuard;
import com.chengukargbo.careeros.automation.ApplicationAutomationService;
import com.chengukargbo.careeros.automation.AutomationEnums.State;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.preparation.PreparationApprovalService.ExecutionGateException;
import com.chengukargbo.careeros.preparation.PreparationEnums.*;
import jakarta.persistence.EntityManager;

@Service
public class PreparationExecutionService {
    private final PreparationApprovalService approvalService;
    private final PreparationApprovalRepository approvals;
    private final ApplicationPreparationSessionRepository sessions;
    private final PreparationExecutionAuthorizationRepository authorizations;
    private final PreparationExecutionAuditService audit;
    private final ApprovedFieldPlanService fieldPlans;
    private final ApplicationLockGuard locks;
    private final ApplicationAutomationService automation;
    private final PreparationSessionEventRepository events;
    private final EntityManager entityManager;
    private final TransactionTemplate transaction;
    PreparationExecutionService(PreparationApprovalService approvalService,
        PreparationApprovalRepository approvals,ApplicationPreparationSessionRepository sessions,
        PreparationExecutionAuthorizationRepository authorizations,PreparationExecutionAuditService audit,
        ApprovedFieldPlanService fieldPlans,ApplicationLockGuard locks,
        ApplicationAutomationService automation,PreparationSessionEventRepository events,
        EntityManager entityManager,PlatformTransactionManager transactionManager){this.approvalService=approvalService;this.approvals=approvals;
        this.sessions=sessions;this.authorizations=authorizations;this.audit=audit;this.fieldPlans=fieldPlans;
        this.locks=locks;this.automation=automation;this.events=events;this.entityManager=entityManager;
        this.transaction=new TransactionTemplate(transactionManager);}

    public Contract authorize(Long applicationId,ResumeRequest request){
        try{return transaction.execute(status->authorizeTransaction(applicationId,request));}
        catch(ExecutionGateException exception){audit.refused(applicationId,request.sessionId(),
            request.preparationApprovalId(),request.planHash(),exception.reason());throw exception;}
        catch(BusinessValidationException exception){audit.refused(applicationId,request.sessionId(),
            request.preparationApprovalId(),request.planHash(),"EXECUTION_NOT_PERMITTED");throw exception;}
    }

    protected Contract authorizeTransaction(Long applicationId,ResumeRequest request){
        var lockedSession=session(applicationId,request.sessionId());
        var prior=authorizations.findBySessionIdAndResult(request.sessionId(),
            PreparationExecutionAuthorization.Result.AUTHORIZED).orElse(null);
        if(prior!=null){
            if(!Objects.equals(prior.getAuthorizedApprovalId(),request.preparationApprovalId()))
                throw new ExecutionGateException("DUPLICATE_EXECUTION","Preparation session already has a different execution authorization");
            PreparationApproval approval=approvals.findById(request.preparationApprovalId())
                .orElseThrow(()->new ExecutionGateException("APPROVAL_NOT_FOUND","Preparation approval is unavailable"));
            if(!approval.getPlanHash().equals(request.planHash()))
                throw new ExecutionGateException("PLAN_HASH_MISMATCH","Preparation approval hash does not match");
            if(lockedSession.getState()!=SessionState.PREPARING_FIELDS)
                throw new ExecutionGateException("SESSION_NOT_EXECUTABLE","Preparation session is not executing fields");
            return contract(approval,fieldPlans.get(applicationId,lockedSession.getId()),prior);
        }
        locks.requireLiveInteraction(applicationId);
        State permission=automation.get(applicationId).state();
        if(permission==State.NOT_APPROVED||permission==State.BLOCKED)
            throw new ExecutionGateException("AUTOMATION_NOT_APPROVED","Application is not approved for preparation");
        var verified=approvalService.requireCurrentForExecution(applicationId,request.sessionId(),
            request.preparationApprovalId(),request.planHash());
        var session=lockedSession;
        if(session.getState()!=SessionState.WAITING_FOR_USER)
            throw new ExecutionGateException("SESSION_NOT_WAITING","Preparation session must be waiting for user review");
        try{session.resume();}catch(IllegalStateException exception){
            throw new ExecutionGateException("SESSION_NOT_WAITING",exception.getMessage());}
        sessions.saveAndFlush(session);
        var plan=fieldPlans.createFromApproval(applicationId,session.getId(),verified.approval());
        var authorization=authorizations.saveAndFlush(new PreparationExecutionAuthorization(applicationId,session.getId(),
            request.preparationApprovalId(),request.preparationApprovalId(),request.planHash(),
            PreparationExecutionAuthorization.Result.AUTHORIZED,null));
        events.save(new PreparationSessionEvent(session,EventType.SESSION_RESUMED,false,
            "Preparation resumed using a current approved execution contract",session.getCurrentPage(),
            session.getCurrentQuestion()));
        entityManager.flush();
        return contract(verified.approval(),plan,authorization);
    }

    private ApplicationPreparationSession session(Long app,Long id){return sessions.findForExecution(id,app)
        .orElseThrow(()->new ExecutionGateException("SESSION_NOT_FOUND","Preparation session not found for application"));}
    private Contract contract(PreparationApproval approval,FieldPreparationDtos.PlanResponse plan,
        PreparationExecutionAuthorization authorization){
        int expectedExecutableFieldCount=(int)approval.getItems().stream()
            .filter(i->"QUESTION".equals(i.getItemKind()))
            .filter(i->"READY".equals(i.getReadinessState()))
            .filter(i->i.getCanonicalKey()!=null&&i.getApprovedValue()!=null)
            .count();
        List<String> unmapped=approval.getItems().stream()
            .filter(i->!i.isRequired()&&"INTENTIONALLY_UNMAPPED".equals(i.getMappingState()))
            .map(PreparationApprovalItem::getExternalId).sorted().toList();
        List<FrozenMaterial> materials=approval.getItems().stream().filter(i->"UPLOAD".equals(i.getItemKind()))
            .sorted(Comparator.comparing(PreparationApprovalItem::getExternalId))
            .map(i->new FrozenMaterial(i.getExternalId(),i.isRequired(),i.getMaterialId(),i.getMaterialType(),
                i.getMaterialFileSize(),i.getMaterialUpdatedAt())).toList();
        return new Contract(approval.getApplication().getId(),approval.getSession().getId(),approval.getId(),
            authorization.getId(),plan.id(),
            approval.getVersionNumber(),approval.getSchemaVersion(),approval.getPlanHash(),approval.getSnapshot().getId(),
            approval.getSnapshotFingerprint(),approval.getSession().getFormTarget().getNormalizedFormUrl(),
            authorization.getOccurredAt(),expectedExecutableFieldCount,plan.fields(),unmapped,materials,false,"PREPARE_ONLY");
    }
}

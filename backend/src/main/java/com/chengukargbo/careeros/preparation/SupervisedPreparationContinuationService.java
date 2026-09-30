package com.chengukargbo.careeros.preparation;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.automation.ApplicationAutomationService;
import static com.chengukargbo.careeros.preparation.PreparationApprovalDtos.*;
import static com.chengukargbo.careeros.preparation.PreparationExecutionDtos.*;

@Service
public class SupervisedPreparationContinuationService {
    private com.chengukargbo.careeros.humanreview.OwnedSupervisedWorkerRegistry workers;
    @org.springframework.beans.factory.annotation.Autowired void setWorkers(com.chengukargbo.careeros.humanreview.OwnedSupervisedWorkerRegistry value){workers=value;}
    private com.chengukargbo.careeros.humanreview.SupervisedBrowserSessionService browserSessions;
    @org.springframework.beans.factory.annotation.Autowired void setBrowserSessions(com.chengukargbo.careeros.humanreview.SupervisedBrowserSessionService value){browserSessions=value;}
    public record Result(String state,Long preparationApprovalId,Long executionAuthorizationId,Long approvedFieldPlanId,String message){}
    private final AtsPreparationPlanService plans;private final PreparationApprovalService approvals;private final PreparationExecutionService executions;private final ApplicationAutomationService automation;
    private com.chengukargbo.careeros.humanreview.HumanInterventionRecoveryService recoveries;
    private com.chengukargbo.careeros.humanreview.HumanInterventionRecoveryOrchestrator recoveryOrchestrator;
    @org.springframework.beans.factory.annotation.Autowired void setRecoveries(com.chengukargbo.careeros.humanreview.HumanInterventionRecoveryService value){recoveries=value;}
    @org.springframework.beans.factory.annotation.Autowired void setRecoveryOrchestrator(com.chengukargbo.careeros.humanreview.HumanInterventionRecoveryOrchestrator value){recoveryOrchestrator=value;}
    private final Set<Long> launching=ConcurrentHashMap.newKeySet();private final Path workerDirectory;private final String nodeExecutable;
    SupervisedPreparationContinuationService(AtsPreparationPlanService plans,PreparationApprovalService approvals,PreparationExecutionService executions,ApplicationAutomationService automation,
        @Value("${careeros.worker.directory:../careeros-worker}") String workerDirectory,
        @Value("${careeros.worker.node:${CAREEROS_WORKER_NODE:node}}") String nodeExecutable){this.plans=plans;this.approvals=approvals;this.executions=executions;this.automation=automation;this.workerDirectory=Path.of(workerDirectory).toAbsolutePath().normalize();this.nodeExecutable=nodeExecutable;}

    public synchronized Result continueReady(Long applicationId){
        var plan=plans.get(applicationId);if(!plan.summary().automationReady()||plan.summary().blockedRequired()!=0)
            return new Result("INPUT_REQUIRED",null,null,null,plan.summary().blockedRequired()+" required answer(s) remain before CareerOS can resume this application.");
        if(launching.contains(applicationId))return new Result("STARTING",null,null,null,"CareerOS is already preparing this application.");
        verifyWorkerRuntime();
        automation.authoritativePreparationReady(applicationId);
        Response approval=approvals.status(applicationId);Contract execution;
        boolean completedReviewContinuation=approval.status()==Status.EXECUTED||approval.status()==Status.STALE;
        if(completedReviewContinuation){
            execution=executions.completedSupervisedContinuation(applicationId);
            var operation=recoveries.startCompletedReviewReconstruction(applicationId,"completed-review-reconstruction","CAREEROS_USER_GESTURE");
            recoveryOrchestrator.dispatch(applicationId,operation.sourceTaskId(),operation.operationId());
            return new Result("STARTING",execution.preparationApprovalId(),execution.executionAuthorizationId(),execution.approvedFieldPlanId(),"Preparing application…");
        }
        else {if(approval.status()!=Status.CURRENT||!approval.executable())approval=approvals.approve(applicationId,new ApproveRequest(planHash(applicationId),true));
            execution=executions.authorizeForSupervisedContinuation(applicationId,new ResumeRequest(approval.sessionId(),approval.approvalId(),approval.approvedPlanHash()));}
        launch(applicationId,execution,false);return new Result("STARTING",execution.preparationApprovalId(),execution.executionAuthorizationId(),execution.approvedFieldPlanId(),"Preparing application…");
    }
    private String planHash(Long applicationId){return approvals.currentPlanHash(applicationId);}
    private void verifyWorkerRuntime(){
        try{Process process=new ProcessBuilder(nodeExecutable,"--version").redirectErrorStream(true).start();
            String version=new String(process.getInputStream().readAllBytes(),StandardCharsets.UTF_8).trim();int exit=process.waitFor();
            int major=version.matches("v[0-9]+\\..*")?Integer.parseInt(version.substring(1,version.indexOf('.'))):-1;
            if(exit!=0||major<20)throw new BusinessValidationException("CareerOS supervised preparation requires Node.js 20 or newer; configured runtime reported "+(version.isBlank()?"no version":version));
        }catch(IOException failure){throw new BusinessValidationException("CareerOS could not start the configured worker runtime: "+failure.getMessage());}
        catch(InterruptedException interrupted){Thread.currentThread().interrupt();throw new BusinessValidationException("CareerOS worker runtime validation was interrupted");}
    }
    private void launch(Long applicationId,Contract contract,boolean completedReviewContinuation){
        if(!launching.add(applicationId))return;
        try{ProcessBuilder builder=new ProcessBuilder(nodeExecutable,"dist/index.js").directory(workerDirectory.toFile()).inheritIO();var env=builder.environment();
            env.put("CAREEROS_API_URL","http://127.0.0.1:8080");env.put("CAREEROS_APPLICATION_ID",applicationId.toString());env.put("CAREEROS_SUPERVISED_CONTINUATION","true");
            if(completedReviewContinuation)env.put("CAREEROS_COMPLETED_REVIEW_CONTINUATION","true");
            env.put("CAREEROS_SESSION_ID",contract.sessionId().toString());env.put("CAREEROS_SNAPSHOT_ID",contract.snapshotId().toString());env.put("CAREEROS_PREPARATION_APPROVAL_ID",contract.preparationApprovalId().toString());
            env.put("CAREEROS_EXECUTION_AUTHORIZATION_ID",contract.executionAuthorizationId().toString());env.put("CAREEROS_APPROVED_FIELD_PLAN_ID",contract.approvedFieldPlanId().toString());env.put("CAREEROS_APPROVED_PLAN_HASH",contract.planHash());
            var materials=contract.materials().stream().filter(FrozenMaterial::required).toList();if(materials.isEmpty())throw new BusinessValidationException("A current approved required material is required");
            env.put("CAREEROS_MATERIAL_UPLOADS",materials.stream().map(value->value.materialId()+"|"+value.materialType()+"|"+value.externalId()).collect(java.util.stream.Collectors.joining(";")));
            materials.stream().filter(value->"RESUME".equals(value.materialType())).findFirst().ifPresent(resume->env.put("CAREEROS_CAREER_MATERIAL_ID",resume.materialId().toString()));
            env.put("CAREEROS_OPTIONAL_EXTERNAL_IDS",String.join(",",contract.intentionallyUnmappedOptionalIds()));Process process=builder.start();if(workers!=null)workers.register(applicationId,process,()->{if(browserSessions!=null)browserSessions.failActive(applicationId,contract.sessionId(),"WORKER_PROCESS_EXITED","Owned supervised worker process exited before lifecycle completion");});Thread.ofVirtual().start(()->{try{process.waitFor();}catch(InterruptedException interrupted){Thread.currentThread().interrupt();}finally{launching.remove(applicationId);}});
        }catch(IOException failure){launching.remove(applicationId);throw new BusinessValidationException("CareerOS could not start the supervised worker: "+failure.getMessage());}
    }
}

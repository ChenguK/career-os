package com.chengukargbo.careeros.preparation;

import java.io.IOException;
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
    public record Result(String state,Long preparationApprovalId,Long executionAuthorizationId,Long approvedFieldPlanId,String message){}
    private final AtsPreparationPlanService plans;private final PreparationApprovalService approvals;private final PreparationExecutionService executions;private final ApplicationAutomationService automation;
    private final Set<Long> launching=ConcurrentHashMap.newKeySet();private final Path workerDirectory;private final String nodeExecutable;
    SupervisedPreparationContinuationService(AtsPreparationPlanService plans,PreparationApprovalService approvals,PreparationExecutionService executions,ApplicationAutomationService automation,
        @Value("${careeros.worker.directory:../careeros-worker}") String workerDirectory,
        @Value("${careeros.worker.node:node}") String nodeExecutable){this.plans=plans;this.approvals=approvals;this.executions=executions;this.automation=automation;this.workerDirectory=Path.of(workerDirectory).toAbsolutePath().normalize();this.nodeExecutable=nodeExecutable;}

    public synchronized Result continueReady(Long applicationId){
        var plan=plans.get(applicationId);if(!plan.summary().automationReady()||plan.summary().blockedRequired()!=0)
            return new Result("INPUT_REQUIRED",null,null,null,plan.summary().blockedRequired()+" required answer(s) remain before CareerOS can resume this application.");
        if(launching.contains(applicationId))return new Result("STARTING",null,null,null,"CareerOS is already preparing this application.");
        automation.authoritativePreparationReady(applicationId);
        Response approval=approvals.status(applicationId);if(approval.status()!=Status.CURRENT||!approval.executable())approval=approvals.approve(applicationId,new ApproveRequest(planHash(applicationId),true));
        Contract execution=executions.authorize(applicationId,new ResumeRequest(approval.sessionId(),approval.approvalId(),approval.approvedPlanHash()));
        launch(applicationId,execution);return new Result("STARTING",approval.approvalId(),execution.executionAuthorizationId(),execution.approvedFieldPlanId(),"Preparing application…");
    }
    private String planHash(Long applicationId){return approvals.currentPlanHash(applicationId);}
    private void launch(Long applicationId,Contract contract){
        if(!launching.add(applicationId))return;
        try{ProcessBuilder builder=new ProcessBuilder(nodeExecutable,"dist/index.js").directory(workerDirectory.toFile()).inheritIO();var env=builder.environment();
            env.put("CAREEROS_API_URL","http://127.0.0.1:8080");env.put("CAREEROS_APPLICATION_ID",applicationId.toString());env.put("CAREEROS_SUPERVISED_CONTINUATION","true");
            env.put("CAREEROS_SESSION_ID",contract.sessionId().toString());env.put("CAREEROS_SNAPSHOT_ID",contract.snapshotId().toString());env.put("CAREEROS_PREPARATION_APPROVAL_ID",contract.preparationApprovalId().toString());
            env.put("CAREEROS_EXECUTION_AUTHORIZATION_ID",contract.executionAuthorizationId().toString());env.put("CAREEROS_APPROVED_FIELD_PLAN_ID",contract.approvedFieldPlanId().toString());env.put("CAREEROS_APPROVED_PLAN_HASH",contract.planHash());
            var resume=contract.materials().stream().filter(value->"RESUME".equals(value.materialType())).findFirst().orElseThrow(()->new BusinessValidationException("A current approved resume is required"));env.put("CAREEROS_CAREER_MATERIAL_ID",resume.materialId().toString());
            env.put("CAREEROS_OPTIONAL_EXTERNAL_IDS",String.join(",",contract.intentionallyUnmappedOptionalIds()));Process process=builder.start();Thread.ofVirtual().start(()->{try{process.waitFor();}catch(InterruptedException interrupted){Thread.currentThread().interrupt();}finally{launching.remove(applicationId);}});
        }catch(IOException failure){launching.remove(applicationId);throw new BusinessValidationException("CareerOS could not start the supervised worker: "+failure.getMessage());}
    }
}

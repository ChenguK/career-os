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
    private ProviderUploadOperationService uploadOperations;
    @org.springframework.beans.factory.annotation.Autowired private org.springframework.jdbc.core.JdbcTemplate jdbc;
    @org.springframework.beans.factory.annotation.Autowired void operations(@org.springframework.context.annotation.Lazy ProviderUploadOperationService value){uploadOperations=value;}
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
    public void requireApplicantLedRuntime(){verifyWorkerRuntime();try{if(!java.nio.file.Files.readString(workerDirectory.resolve("dist/index.js")).contains("CAREEROS_APPLICANT_LED_SESSION_ID"))throw new BusinessValidationException("Rebuild the worker before applicant-led completion.");}catch(IOException error){throw new BusinessValidationException("Applicant-led worker is unavailable.");}}
    public void launchApplicantLed(Long app,String sessionId,Long preparationId){
        if(!launching.add(app))throw new BusinessValidationException("A provider worker is already active.");
        try{var builder=new ProcessBuilder(nodeExecutable,"dist/index.js").directory(workerDirectory.toFile()).inheritIO();var env=builder.environment();env.keySet().removeIf(key->key.startsWith("CAREEROS_"));env.put("CAREEROS_API_URL","http://127.0.0.1:8080");env.put("CAREEROS_APPLICATION_ID",app.toString());env.put("CAREEROS_APPLICANT_LED_SESSION_ID",sessionId);var process=builder.start();workers.register(app,process,()->browserSessions.terminal(sessionId,"FAILED","WORKER_PROCESS_EXITED","Applicant-led browser worker exited"));Thread.ofVirtual().start(()->{try{process.waitFor();}catch(InterruptedException error){Thread.currentThread().interrupt();}finally{launching.remove(app);}});
        }catch(IOException error){launching.remove(app);browserSessions.terminal(sessionId,"FAILED","WORKER_LAUNCH_FAILED","Applicant-led browser could not start");throw new BusinessValidationException("Applicant-led browser could not start.");}
    }
    private String planHash(Long applicationId){return approvals.currentPlanHash(applicationId);}
    public void requireScopedRuntime(){
        if(!java.nio.file.Files.isRegularFile(workerDirectory.resolve("dist/index.js")))throw new BusinessValidationException("The CareerOS provider worker must be built before upload can start.");
        try{if(!java.nio.file.Files.readString(workerDirectory.resolve("dist/index.js")).contains("CAREEROS_PROVIDER_UPLOAD_OPERATION_ID"))throw new BusinessValidationException("Rebuild the CareerOS provider worker to enable scoped document upload.");}catch(IOException failure){throw new BusinessValidationException("The scoped provider worker is unavailable.");}
        verifyWorkerRuntime();
    }
    public void requireFullRuntime(){requireScopedRuntime();try{if(!java.nio.file.Files.readString(workerDirectory.resolve("dist/index.js")).contains("APPLICATION_EXECUTION_CLAIM_V1")||!java.nio.file.Files.readString(workerDirectory.resolve("dist/continuousSessionWorker.js")).contains("applicationExecutionFinalContract"))throw new BusinessValidationException("Rebuild the CareerOS worker before full application submission is available.");}catch(IOException failure){throw new BusinessValidationException("The full application execution worker is unavailable.");}}
    public boolean hasOwnedWorker(Long app){return launching.contains(app)||workers!=null&&workers.hasLiveWorker(app);}
    public void requireScopedReady(Long app){if(launching.contains(app)||workers!=null&&workers.hasLiveWorker(app))throw new BusinessValidationException("CareerOS already owns a live provider session for this application. Complete or reconcile it first.");requireScopedRuntime();}
    public Contract scopedRetryContract(Long app,Long approvalId,String hash){requireScopedReady(app);var approval=approvals.status(app);if(approval.status()!=Status.CURRENT||!java.util.Objects.equals(approval.approvalId(),approvalId)||!java.util.Objects.equals(approval.approvedPlanHash(),hash))throw new BusinessValidationException("The previous approved upload scope is no longer current.");return executions.authorizeForSupervisedContinuation(app,new ResumeRequest(approval.sessionId(),approvalId,hash));}
    public Contract scopedContract(Long applicationId,Long approvalId,String hash){
        var approval=approvals.status(applicationId);
        if(approval.status()!=Status.CURRENT||!java.util.Objects.equals(approval.approvalId(),approvalId)||!java.util.Objects.equals(approval.approvedPlanHash(),hash)||!plans.get(applicationId).summary().automationReady())
            throw new BusinessValidationException("The preparation scope changed. Refresh before authorizing upload.");
        requireScopedRuntime();automation.authoritativePreparationReady(applicationId);
        return executions.authorizeForSupervisedContinuation(applicationId,new ResumeRequest(approval.sessionId(),approvalId,hash));
    }
    public void launchScoped(Long applicationId,Contract contract,java.util.UUID operationId){launch(applicationId,contract,false,operationId);}
    private void verifyWorkerRuntime(){
        try{Process process=new ProcessBuilder(nodeExecutable,"--version").redirectErrorStream(true).start();
            String version=new String(process.getInputStream().readAllBytes(),StandardCharsets.UTF_8).trim();int exit=process.waitFor();
            int major=version.matches("v[0-9]+\\..*")?Integer.parseInt(version.substring(1,version.indexOf('.'))):-1;
            if(exit!=0||major<20)throw new BusinessValidationException("CareerOS supervised preparation requires Node.js 20 or newer; configured runtime reported "+(version.isBlank()?"no version":version));
        }catch(IOException failure){throw new BusinessValidationException("CareerOS could not start the configured worker runtime: "+failure.getMessage());}
        catch(InterruptedException interrupted){Thread.currentThread().interrupt();throw new BusinessValidationException("CareerOS worker runtime validation was interrupted");}
    }
    private void launch(Long applicationId,Contract contract,boolean completedReviewContinuation){
        launch(applicationId,contract,completedReviewContinuation,null);
    }
    private void launch(Long applicationId,Contract contract,boolean completedReviewContinuation,java.util.UUID operationId){
        if(!launching.add(applicationId)){if(operationId!=null)throw new BusinessValidationException("Another provider worker is already active for this application.");return;}
        try{ProcessBuilder builder=new ProcessBuilder(nodeExecutable,"dist/index.js").directory(workerDirectory.toFile()).inheritIO();var env=builder.environment();env.keySet().removeIf(key->key.startsWith("CAREEROS_"));
            if(operationId!=null){env.put("CAREEROS_PROVIDER_UPLOAD_OPERATION_ID",operationId.toString());var root=jdbc.queryForObject("select application_execution_operation_id from provider_upload_operations where id=?",java.util.UUID.class,operationId);if(root!=null){requireFullRuntime();env.put("CAREEROS_APPLICATION_EXECUTION_OPERATION_ID",root.toString());}}
            env.put("CAREEROS_API_URL","http://127.0.0.1:8080");env.put("CAREEROS_APPLICATION_ID",applicationId.toString());env.put("CAREEROS_SUPERVISED_CONTINUATION","true");
            if(completedReviewContinuation)env.put("CAREEROS_COMPLETED_REVIEW_CONTINUATION","true");
            env.put("CAREEROS_SESSION_ID",contract.sessionId().toString());env.put("CAREEROS_SNAPSHOT_ID",contract.snapshotId().toString());env.put("CAREEROS_PREPARATION_APPROVAL_ID",contract.preparationApprovalId().toString());
            env.put("CAREEROS_EXECUTION_AUTHORIZATION_ID",contract.executionAuthorizationId().toString());env.put("CAREEROS_APPROVED_FIELD_PLAN_ID",contract.approvedFieldPlanId().toString());env.put("CAREEROS_APPROVED_PLAN_HASH",contract.planHash());
            boolean fullApplication=env.containsKey("CAREEROS_APPLICATION_EXECUTION_OPERATION_ID");var materials=contract.materials().stream().filter(material->material.required()||fullApplication&&material.materialId()!=null).toList();if(materials.isEmpty())throw new BusinessValidationException("A current approved required material is required");
            env.put("CAREEROS_MATERIAL_UPLOADS",materials.stream().map(value->value.materialId()+"|"+value.materialType()+"|"+value.externalId()).collect(java.util.stream.Collectors.joining(";")));
            materials.stream().filter(value->"RESUME".equals(value.materialType())).findFirst().ifPresent(resume->env.put("CAREEROS_CAREER_MATERIAL_ID",resume.materialId().toString()));
            env.put("CAREEROS_OPTIONAL_EXTERNAL_IDS",String.join(",",contract.intentionallyUnmappedOptionalIds()));Process process=builder.start();if(workers!=null)workers.register(applicationId,process,()->{if(browserSessions!=null)browserSessions.failActive(applicationId,contract.sessionId(),"WORKER_PROCESS_EXITED","Owned supervised worker process exited before lifecycle completion");if(operationId!=null&&uploadOperations!=null)uploadOperations.fail(applicationId,operationId);});Thread.ofVirtual().start(()->{try{process.waitFor();}catch(InterruptedException interrupted){Thread.currentThread().interrupt();}finally{launching.remove(applicationId);}});
        }catch(IOException failure){launching.remove(applicationId);throw new BusinessValidationException("CareerOS could not start the supervised worker: "+failure.getMessage());}
    }
}

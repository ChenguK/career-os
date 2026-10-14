package com.chengukargbo.careeros.preparation;

import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.*;
import org.springframework.web.bind.annotation.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import com.chengukargbo.careeros.applications.ApplicationRepository;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.humanreview.HumanReviewService;
import com.chengukargbo.careeros.automation.ApplicationAutomationService;

/** Consent/dispatch coordinator. File transfer and provider evidence use the existing upload ledgers. */
@Service
public class ProviderUploadOperationService {
    public record Authorize(@NotBlank String expectedScopeHash,@AssertTrue boolean acknowledged) {}
    public record Operation(UUID id,String state,String scopeHash,String message,OffsetDateTime expiresAt,boolean canRetryStart,ProviderUploadReadinessService.Assessment scope) {}
    private final JdbcTemplate jdbc;private final ApplicationRepository applications;
    private final ProviderUploadReadinessService readiness;private final PreparationApprovalRepository approvals;
    private final PreparationApprovalService approvalStatus;private final ObservedMaterialRequirementRepository requirements;
    private final MaterialUploadProviderPolicyRegistry providers;private final ApplicationAutomationService automation;
    private final SupervisedPreparationContinuationService continuation;private final HumanReviewService humans;
    private final com.chengukargbo.careeros.batch.LocalAnswerBatchContinuationService batches;
    private final TransactionTemplate transactions;
    public ProviderUploadOperationService(JdbcTemplate jdbc,ApplicationRepository applications,ProviderUploadReadinessService readiness,
        PreparationApprovalRepository approvals,PreparationApprovalService approvalStatus,ObservedMaterialRequirementRepository requirements,
        MaterialUploadProviderPolicyRegistry providers,ApplicationAutomationService automation,SupervisedPreparationContinuationService continuation,
        HumanReviewService humans,com.chengukargbo.careeros.batch.LocalAnswerBatchContinuationService batches,
        org.springframework.transaction.PlatformTransactionManager manager){this.jdbc=jdbc;this.applications=applications;this.readiness=readiness;this.approvals=approvals;
        this.approvalStatus=approvalStatus;this.requirements=requirements;this.providers=providers;this.automation=automation;this.continuation=continuation;this.humans=humans;this.batches=batches;transactions=new TransactionTemplate(manager);}

    public Operation authorize(Long app,Authorize request){return transactions.execute(tx->{
        applications.lockForMaterialSelectionById(app).orElseThrow(()->error("Application not found"));
        if(!request.acknowledged())throw error("Explicit document upload and approved-answer restoration permission is required.");
        var same=jdbc.queryForList("select * from provider_upload_operations where application_id=? and scope_hash=?",app,request.expectedScopeHash());
        if(!same.isEmpty())return view(same.getFirst()); // lost response / repeated gesture never relaunches
        if(!jdbc.queryForList("select id from provider_upload_operations where application_id=? and state in ('AUTHORIZED','DISPATCHED','RUNNING','UPLOAD_ATTEMPTED','INDETERMINATE')",app).isEmpty())throw error("An existing upload operation must be reconciled before another can start.");
        var scope=readiness.get(app);
        if(!scope.canAuthorize()||!Objects.equals(scope.scopeHash(),request.expectedScopeHash()))throw error("Upload scope or readiness changed. Refresh and review the documents and destination.");
        var approval=approvals.findById(scope.preparationApprovalId()).orElseThrow(()->error("Preparation approval is unavailable"));
        var item=approval.getItems().stream().filter(i->i.isRequired()&&"UPLOAD".equals(i.getItemKind())).findFirst().orElseThrow(()->error("Upload scope is empty"));
        var observed=requirements.findBySnapshotIdOrderByDisplayOrderAscExternalFieldIdAsc(approval.getSnapshot().getId()).stream().filter(r->Objects.equals(r.getExternalFieldId(),item.getExternalId())).findFirst().orElseThrow(()->error("Observed upload identity is unavailable"));
        automation.setAts(app,providers.observedAtsType(approval.getSession().getFormTarget(),approval.getSnapshot(),observed,item,scope.provider()));
        var contract=continuation.scopedContract(app,approval.getId(),approval.getPlanHash());
        UUID id=UUID.randomUUID();String encoded;
        try{encoded=new tools.jackson.databind.ObjectMapper().writeValueAsString(scope);}catch(Exception invalid){throw new IllegalStateException(invalid);}
        jdbc.update("insert into provider_upload_operations(id,application_id,preparation_approval_id,scope_hash,scope_json,state,execution_authorization_id,approved_field_plan_id,expires_at,safe_message) values (?,?,?,?,?,'AUTHORIZED',?,?,now()+interval '10 minutes',?)",id,app,approval.getId(),scope.scopeHash(),encoded,contract.executionAuthorizationId(),contract.approvedFieldPlanId(),"Permission recorded. Employer upload has not yet been attempted. Nothing was submitted.");
        humans.beginUploadAuthority(app,scope.sourceTasks().stream().map(ProviderUploadReadinessService.SourceTask::taskId).toList());
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization(){public void afterCommit(){
            int claimed=jdbc.update("update provider_upload_operations set state='DISPATCHED',updated_at=now(),safe_message=? where id=? and state='AUTHORIZED'","CareerOS is starting supervised preparation and upload. Nothing was submitted.",id);
            if(claimed==1)try{continuation.launchScoped(app,contract,id);}catch(RuntimeException failure){fail(app,id);}
        }});
        return view(row(app,id,false));
    });}

    @Transactional(readOnly=true) public Operation latest(Long app){var rows=jdbc.queryForList("select * from provider_upload_operations where application_id=? order by created_at desc limit 1",app);return rows.isEmpty()?null:view(rows.getFirst());}
    public Operation retryStart(Long app,UUID id,Authorize request){return transactions.execute(tx->{
        applications.lockForMaterialSelectionById(app).orElseThrow(()->error("Application not found"));var value=row(app,id,true);
        if(!request.acknowledged()||!view(value).canRetryStart()||!Objects.equals(request.expectedScopeHash(),value.get("scope_hash")))throw error("This operation cannot safely be retried.");
        requireScope(app,value);var approval=approvals.findById(((Number)value.get("preparation_approval_id")).longValue()).orElseThrow();
        if(Boolean.TRUE.equals(jdbc.queryForObject("select begun_at is not null from preparation_execution_authorizations where id=?",Boolean.class,value.get("execution_authorization_id"))))throw error("The previous provider execution has begun. Reconciliation is required, not a retry.");
        var contract=continuation.scopedRetryContract(app,approval.getId(),approval.getPlanHash());
        update(id,"AUTHORIZED","Retry permission recorded for the unchanged operation. Nothing was submitted.");
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization(){public void afterCommit(){if(jdbc.update("update provider_upload_operations set state='DISPATCHED',updated_at=now() where id=? and state='AUTHORIZED'",id)==1)try{continuation.launchScoped(app,contract,id);}catch(RuntimeException failure){fail(app,id);}}});
        return view(row(app,id,false));
    });}
    @Transactional public Operation claim(Long app,UUID id){var value=row(app,id,true);requireScope(app,value);
        if(!"DISPATCHED".equals(value.get("state"))||!expiry(value).isAfter(OffsetDateTime.now()))throw error("Upload dispatch is expired or already claimed. It will not be replayed.");
        jdbc.update("update provider_upload_operations set state='RUNNING',worker_acknowledged_at=now(),updated_at=now(),safe_message=? where id=?","CareerOS is restoring approved answers and preparing the disclosed documents. Nothing was submitted.",id);return view(row(app,id,false));}
    @Transactional public void requireMaterial(Long app,UUID id,Long approvalId,Long materialId){var value=row(app,id,true);requireScope(app,value);
        if(!Set.of("RUNNING","UPLOAD_ATTEMPTED").contains(value.get("state"))||!expiry(value).isAfter(OffsetDateTime.now())||!Objects.equals(((Number)value.get("preparation_approval_id")).longValue(),approvalId))throw error("Upload operation is not current.");
        if(readiness.get(app).documents().stream().noneMatch(d->Objects.equals(d.materialId(),materialId)&&d.verified()))throw error("Document is outside the applicant's upload scope.");}
    @Transactional(readOnly=true) public String deliveryFilename(Long app,UUID id,Long material){try{var scope=new tools.jackson.databind.ObjectMapper().readTree(row(app,id,false).get("scope_json").toString());for(var document:scope.get("documents"))if(document.get("materialId").asLong()==material)return document.get("filename").asString();throw error("Document is outside upload scope");}catch(BusinessValidationException failure){throw failure;}catch(Exception failure){throw error("Stored upload disclosure is unavailable");}}
    @Transactional public void attempted(Long app,UUID id){var value=row(app,id,true);requireScope(app,value);if(!Set.of("RUNNING","UPLOAD_ATTEMPTED").contains(value.get("state")))throw error("Upload operation cannot begin another interaction.");update(id,"UPLOAD_ATTEMPTED","Employer upload was attempted. Provider confirmation is required; nothing was submitted.");}
    @Transactional public Operation reconcile(Long app,UUID id){var value=row(app,id,true);
        if("CONFIRMED".equals(value.get("state")))return view(value);
        requireScope(app,value);
        var evidence=jdbc.queryForList("select a.career_material_id,r.status,coalesce((select case when rv.outcome='ATTACHED_VERIFIED' then 'PROVIDER_ACCEPTED' else v.outcome end from material_upload_retention_verifications rv where rv.upload_result_id=r.id order by rv.observed_at desc limit 1),v.outcome) as outcome from material_upload_authorizations a left join material_upload_results r on r.authorization_id=a.id left join material_upload_provider_verifications v on v.upload_result_id=r.id where a.provider_upload_operation_id=?",id);
        var scope=readiness.get(app);var expected=scope.documents().stream().map(ProviderUploadReadinessService.Document::materialId).collect(java.util.stream.Collectors.toSet());
        boolean rejected=evidence.stream().anyMatch(e->"PROVIDER_REJECTED".equals(e.get("outcome"))||e.get("status")!=null&&!"INTERACTION_COMPLETED_PENDING_PROVIDER_VERIFICATION".equals(e.get("status")));
        boolean unknown=evidence.stream().anyMatch(e->e.get("outcome")==null&&(e.get("status")==null||"INTERACTION_COMPLETED_PENDING_PROVIDER_VERIFICATION".equals(e.get("status")))||e.get("outcome")!=null&&Set.of("PROVIDER_STATE_INDETERMINATE","PROVIDER_PROCESSING_TIMEOUT").contains(e.get("outcome")));
        var accepted=evidence.stream().filter(e->"PROVIDER_ACCEPTED".equals(e.get("outcome"))).map(e->((Number)e.get("career_material_id")).longValue()).collect(java.util.stream.Collectors.toSet());
        if(unknown)update(id,"INDETERMINATE","CareerOS must verify whether the employer received your documents. Do not upload them again. Nothing was submitted.");
        else if(rejected)update(id,"FAILED","The employer did not accept the document upload. Your selected documents are preserved. Nothing was submitted.");
        else if(!expected.isEmpty()&&accepted.equals(expected)){update(id,"CONFIRMED","The provider confirmed the disclosed document uploads. Final submission still requires separate authorization.");humans.completeUploadAuthority(app,sourceTasks(value));}
        return view(row(app,id,false));
    }
    public void fail(Long app,UUID id){transactions.executeWithoutResult(tx->{var value=row(app,id,true);if(Set.of("CONFIRMED","FAILED","INDETERMINATE").contains(value.get("state")))return;
        boolean acknowledged=value.get("worker_acknowledged_at")!=null;
        update(id,acknowledged?"INDETERMINATE":"FAILED",acknowledged?"Provider execution stopped. CareerOS must reconcile the previous attempt before retrying. Nothing was submitted.":"CareerOS could not start provider execution. Your documents are preserved. Nothing was submitted.");});}
    public void handoff(Long app,UUID id){var operation=latest(app);if(operation==null||!operation.id().equals(id)||!operation.state().equals("CONFIRMED"))throw error("Document upload has not been confirmed.");
        if(Boolean.TRUE.equals(jdbc.queryForObject("select handed_off_at is not null from provider_upload_operations where id=?",Boolean.class,id)))return;
        if(!Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from application_human_review_tasks t join preparation_approvals p on p.session_id=t.preparation_session_id join provider_upload_operations o on o.preparation_approval_id=p.id where o.id=? and t.application_id=? and t.state<>'RESOLVED' and t.return_channel_ready_at is not null and t.category in ('FINAL_APPLICATION_REVIEW','COMPLETE_HUMAN_CHALLENGE','HUMAN_PROVIDER_INPUT_REQUIRED','PROVIDER_MANUAL_ACTION'))",Boolean.class,id,app)))throw error("The next provider review is not ready yet. CareerOS will keep the operation open.");
        if(jdbc.update("update provider_upload_operations set handed_off_at=now() where id=? and handed_off_at is null and state='CONFIRMED'",id)!=1)return;
        var ids=sourceBatches(row(app,id,false));
        try{batches.resume(ids);}catch(RuntimeException failure){jdbc.update("update provider_upload_operations set handed_off_at=null,safe_message=? where id=?","Documents are confirmed, but batch continuation needs recovery. Nothing was submitted.",id);throw failure;}
    }
    private void requireScope(Long app,Map<String,Object> row){var current=readiness.get(app);var status=approvalStatus.status(app);
        var application=applications.findById(app).orElseThrow();if(application.getStatus()!=com.chengukargbo.careeros.applications.ApplicationStatus.SAVED||application.getApplicationDate()!=null||automation.get(app).state()!=com.chengukargbo.careeros.automation.AutomationEnums.State.APPROVED_FOR_PREP)throw error("This application no longer permits the approved upload execution.");
        if(!Objects.equals(current.scopeHash(),row.get("scope_hash"))||current.documents().stream().anyMatch(d->!d.verified())||!(status.status()==PreparationApprovalDtos.Status.CURRENT||status.status()==PreparationApprovalDtos.Status.EXECUTED))throw error("Approved answers, documents, or destination changed. This authorization cannot be reused.");}
    private Map<String,Object> row(Long app,UUID id,boolean lock){var values=jdbc.queryForList("select * from provider_upload_operations where application_id=? and id=?"+(lock?" for update":""),app,id);if(values.isEmpty())throw error("Upload operation does not belong to this application");return values.getFirst();}
    private List<Long> sourceTasks(Map<String,Object> row){return contextIds(row,"taskId");}
    private List<Long> sourceBatches(Map<String,Object> row){return contextIds(row,"batchId");}
    private List<Long> contextIds(Map<String,Object> row,String field){try{var context=new tools.jackson.databind.ObjectMapper().readTree(row.get("scope_json").toString()).get("sourceTasks");var ids=new LinkedHashSet<Long>();for(var source:context){var value=source.get(field);if(value!=null&&!value.isNull())ids.add(value.asLong());}return List.copyOf(ids);}catch(Exception invalid){throw error("Stored upload context is unavailable. No batch continuation was performed.");}}
    private OffsetDateTime expiry(Map<String,Object> row){return ((java.sql.Timestamp)row.get("expires_at")).toInstant().atOffset(java.time.ZoneOffset.UTC);}
    private Operation view(Map<String,Object> row){String state=row.get("state").toString();String message=row.get("safe_message").toString();if(Set.of("AUTHORIZED","DISPATCHED","RUNNING","UPLOAD_ATTEMPTED").contains(state)&&!expiry(row).isAfter(OffsetDateTime.now())){state="INDETERMINATE";message="The provider operation has expired. CareerOS must reconcile its outcome before retrying. Nothing was submitted.";}
        ProviderUploadReadinessService.Assessment scope;try{scope=new tools.jackson.databind.ObjectMapper().readValue(row.get("scope_json").toString(),ProviderUploadReadinessService.Assessment.class);}catch(Exception invalid){throw error("Stored upload scope is unavailable. The operation will not be replayed.");}
        return new Operation((UUID)row.get("id"),state,row.get("scope_hash").toString(),message,expiry(row),state.equals("FAILED")&&row.get("worker_acknowledged_at")==null&&expiry(row).isAfter(OffsetDateTime.now()),scope);}
    private void update(UUID id,String state,String message){jdbc.update("update provider_upload_operations set state=?,safe_message=?,updated_at=now() where id=?",state,message,id);}
    private static BusinessValidationException error(String message){return new BusinessValidationException(message);}
}

@RestController @RequestMapping("/api/applications/{applicationId}/needs-you/provider-upload/operations")
class ProviderUploadOperationController {
    private final ProviderUploadOperationService service;ProviderUploadOperationController(ProviderUploadOperationService service){this.service=service;}
    @GetMapping ProviderUploadOperationService.Operation latest(@PathVariable Long applicationId){return service.latest(applicationId);}
    @PostMapping ProviderUploadOperationService.Operation authorize(@PathVariable Long applicationId,@Valid @RequestBody ProviderUploadOperationService.Authorize request){return service.authorize(applicationId,request);}
    @PostMapping("/{id}/claim") ProviderUploadOperationService.Operation claim(@PathVariable Long applicationId,@PathVariable UUID id){return service.claim(applicationId,id);}
    @PostMapping("/{id}/reconcile") ProviderUploadOperationService.Operation reconcile(@PathVariable Long applicationId,@PathVariable UUID id){return service.reconcile(applicationId,id);}
    @PostMapping("/{id}/retry-start") ProviderUploadOperationService.Operation retry(@PathVariable Long applicationId,@PathVariable UUID id,@Valid @RequestBody ProviderUploadOperationService.Authorize request){return service.retryStart(applicationId,id,request);}
    @PostMapping("/{id}/failed") void failed(@PathVariable Long applicationId,@PathVariable UUID id){service.fail(applicationId,id);}
    @PostMapping("/{id}/handoff") void handoff(@PathVariable Long applicationId,@PathVariable UUID id){service.handoff(applicationId,id);}
}

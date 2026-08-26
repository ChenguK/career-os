package com.chengukargbo.careeros.preparation;

import static com.chengukargbo.careeros.preparation.PreparationWorkflowDtos.*;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.chengukargbo.careeros.applications.*;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.questions.QuestionQueueService;

@Service @Transactional
public class ApplicationPreparationWorkflowService {
    private final ApplicationRepository applications;private final ApplicationPreparationSessionRepository sessions;
    private final FormObservationSnapshotRepository snapshots;private final PreparationApprovalRepository approvals;
    private final PreparationHumanResponseRepository responses;private final AtsPreparationPlanService plans;
    private final PreparationApprovalRevocationRepository approvalRevocations;
    private final QuestionQueueService questions;private final ApprovedFieldPlanRepository fieldPlans;
    private final ApprovedFieldPlanItemRepository fieldItems;private final FieldPreparationResultRepository fieldResults;
    private final PreparationReviewRepository reviews;private final MaterialUploadResultRepository uploadResults;
    private final MaterialUploadProviderVerificationRepository uploadVerifications;
    private final com.chengukargbo.careeros.answers.ApprovedAnswerService approvedAnswers;
    ApplicationPreparationWorkflowService(ApplicationRepository applications,ApplicationPreparationSessionRepository sessions,
        FormObservationSnapshotRepository snapshots,PreparationApprovalRepository approvals,PreparationApprovalRevocationRepository approvalRevocations,PreparationHumanResponseRepository responses,
        AtsPreparationPlanService plans,QuestionQueueService questions,ApprovedFieldPlanRepository fieldPlans,
        ApprovedFieldPlanItemRepository fieldItems,FieldPreparationResultRepository fieldResults,PreparationReviewRepository reviews,
        MaterialUploadResultRepository uploadResults,MaterialUploadProviderVerificationRepository uploadVerifications,
        com.chengukargbo.careeros.answers.ApprovedAnswerService approvedAnswers){this.applications=applications;this.sessions=sessions;this.snapshots=snapshots;this.approvals=approvals;this.approvalRevocations=approvalRevocations;this.responses=responses;this.plans=plans;this.questions=questions;this.fieldPlans=fieldPlans;this.fieldItems=fieldItems;this.fieldResults=fieldResults;this.reviews=reviews;this.uploadResults=uploadResults;this.uploadVerifications=uploadVerifications;this.approvedAnswers=approvedAnswers;}

    @Transactional(readOnly=true) public RunView get(Long applicationId){return reconstruct(applicationId);}
    @Transactional(readOnly=true) public RunView resume(Long applicationId){return reconstruct(applicationId);}
    public RunView save(Long applicationId,SaveResponseRequest request){Context c=context(applicationId);var item=requireRequest(c.plan,request.requirementId());String category=category(item);
        boolean reusableAllowed=questions.reusableObserved(applicationId,item.externalId());
        if(request.answerScope()==PreparationHumanResponse.Scope.REUSABLE_WITH_EXPLICIT_APPROVAL&&!reusableAllowed)
            throw new BusinessValidationException("This response cannot be reused outside this application");
        current(c,request.requirementId()).ifPresent(existing->{validateResponses(c,List.of(existing));existing.revoke();});
        boolean custom="CUSTOM_WRITTEN_RESPONSE".equals(category);
        var saved=responses.saveAndFlush(new PreparationHumanResponse(applicationId,c.session.getId(),c.snapshot.getId(),
            c.snapshot.getSnapshotFingerprint(),c.approval.getId(),item.externalId(),category,item.inputType(),item.required(),request.answerScope(),request.answer().trim(),true,custom));
        if(!custom){questions.answerObserved(applicationId,item.externalId(),saved.getAnswerValue(),true);if(request.answerScope()==PreparationHumanResponse.Scope.REUSABLE_WITH_EXPLICIT_APPROVAL)promote(item,saved.getAnswerValue());}
        return reconstruct(applicationId);
    }
    public RunView approve(Long applicationId,Long responseId){Context c=context(applicationId);PreparationHumanResponse response=requireCurrentResponse(c,responseId);response.approve();responses.saveAndFlush(response);questions.answerObserved(applicationId,response.getRequirementIdentity(),response.getAnswerValue(),true);return reconstruct(applicationId);}
    public RunView revoke(Long applicationId,Long responseId){Context c=context(applicationId);PreparationHumanResponse response=requireCurrentResponse(c,responseId);response.revoke();responses.saveAndFlush(response);questions.revokeObserved(applicationId,response.getRequirementIdentity());return reconstruct(applicationId);}

    private RunView reconstruct(Long applicationId){Application app=applications.findById(applicationId).orElseThrow(()->new ApplicationNotFoundException(applicationId));Context c;
        try{c=context(applicationId);}catch(BusinessValidationException missing){var job=app.getJobOpportunity();WorkflowState state="PREPARATION_STALE".equals(missing.getMessage())?WorkflowState.PREPARATION_STALE:WorkflowState.PREPARATION_NOT_STARTED;return new RunView(applicationId,job.getCompany()==null?null:job.getCompany().getName(),job.getPositionTitle(),state,0,0,0,0,0,0,List.of(missing.getMessage()),false,false,NextAction.NONE,List.of(),List.of(),null);}
        Map<String,PreparationHumanResponse> currentResponses;
        try{currentResponses=currentResponses(c);validateResponses(c,currentResponses.values());}catch(BusinessValidationException drift){return stale(app,"PREPARATION_STALE");}
        Set<String> approved=currentResponses.values().stream().filter(r->r.getStatus()==PreparationHumanResponse.Status.APPROVED).map(PreparationHumanResponse::getRequirementIdentity).collect(java.util.stream.Collectors.toSet());
        List<HumanRequest> requests=new ArrayList<>();int ready=0,materials=0,verifying=0;List<String> blockers=new ArrayList<>();
        for(var item:c.plan.items()){if(item.kind()==AtsPreparationPlanDtos.ItemKind.UPLOAD){if(materialAccepted(applicationId,c.snapshot.getId(),item)){ready++;}else materials++;continue;}
            if(item.status()==AtsPreparationPlanDtos.ItemStatus.READY||approved.contains(item.externalId())){ready++;continue;}
            if(!item.required())continue;if(item.status()==AtsPreparationPlanDtos.ItemStatus.UNSUPPORTED&&item.mappingState()==null){blockers.add("A required application control is unsupported");continue;}
            requests.add(new HumanRequest(item.externalId(),category(item),item.label(),item.inputType(),true,item.explanation(),questions.reusableObserved(applicationId,item.externalId())));}
        int completed=completed(c.session.getId());boolean manual=reviews.findBySessionId(c.session.getId()).isPresent()||c.session.getState()==PreparationEnums.SessionState.READY_FOR_REVIEW;
        WorkflowState state;NextAction next=NextAction.NONE;boolean readySubmission=false;
        if(!blockers.isEmpty())state=WorkflowState.BLOCKED_UNSUPPORTED;else if(!requests.isEmpty())state=WorkflowState.WAITING_FOR_USER_INPUT;
        else if(materials>0){state=WorkflowState.WAITING_FOR_MATERIAL;next=NextAction.MATERIAL_UPLOAD_AUTHORIZATION_REQUIRED;}
        else if(verifying>0)state=WorkflowState.WAITING_FOR_PROVIDER_VERIFICATION;
        else if(!manual){state=WorkflowState.READY_FOR_REVIEW;next=NextAction.MANUAL_REVIEW_REQUIRED;}
        else{state=WorkflowState.READY_FOR_SUBMISSION;next=NextAction.SUBMISSION_AUTHORIZATION_REQUIRED;readySubmission=true;}
        var job=app.getJobOpportunity();return new RunView(applicationId,job.getCompany()==null?null:job.getCompany().getName(),job.getPositionTitle(),state,c.plan.items().size(),ready,completed,requests.size(),materials,verifying,List.copyOf(blockers),manual,readySubmission,next,List.copyOf(requests),currentResponses.values().stream().map(this::dto).toList(),new Advanced(c.session.getId(),c.snapshot.getId(),c.snapshot.getSnapshotFingerprint(),c.approval.getId()));}
    private Context context(Long app){ApplicationPreparationSession session=sessions.findFirstByApplicationIdOrderByCreatedAtDescIdDesc(app).orElseThrow(()->new BusinessValidationException("Preparation has not started"));FormObservationSnapshot snapshot=snapshots.findFirstByFormTargetApplicationIdOrderBySequenceNumberDesc(app).orElseThrow(()->new BusinessValidationException("Application requirements have not been observed"));PreparationApproval approval=approvals.findFirstByApplicationIdOrderByVersionNumberDescIdDesc(app).orElseThrow(()->new BusinessValidationException("Preparation has not been approved"));if(approvalRevocations.existsByApprovalId(approval.getId())||snapshot.getPreparationSession()==null||!snapshot.getPreparationSession().getId().equals(session.getId())||!approval.getSession().getId().equals(session.getId())||!approval.getSnapshot().getId().equals(snapshot.getId())||!approval.getSnapshotFingerprint().equals(snapshot.getSnapshotFingerprint()))throw new BusinessValidationException("PREPARATION_STALE");return new Context(session,snapshot,approval,plans.get(app));}
    private void validateResponses(Context c,Collection<PreparationHumanResponse> values){for(var response:values){var item=c.plan.items().stream().filter(i->i.externalId().equals(response.getRequirementIdentity())).findFirst().orElseThrow(()->new BusinessValidationException("PREPARATION_STALE"));if(!response.getPreparationApprovalId().equals(c.approval.getId())||!response.getExpectedAnswerType().equals(item.inputType())||response.isRequirementRequired()!=item.required()||!response.getRequirementClassification().equals(category(item)))throw new BusinessValidationException("PREPARATION_STALE");}}
    private RunView stale(Application app,String message){var job=app.getJobOpportunity();return new RunView(app.getId(),job.getCompany()==null?null:job.getCompany().getName(),job.getPositionTitle(),WorkflowState.PREPARATION_STALE,0,0,0,0,0,0,List.of(message),false,false,NextAction.NONE,List.of(),List.of(),null);}
    private AtsPreparationPlanDtos.Item requireRequest(AtsPreparationPlanDtos.Response plan,String id){return plan.items().stream().filter(i->i.externalId().equals(id)&&i.kind()==AtsPreparationPlanDtos.ItemKind.QUESTION&&i.required()&&i.status()!=AtsPreparationPlanDtos.ItemStatus.READY).findFirst().orElseThrow(()->new BusinessValidationException("Human input request is not current"));}
    private Optional<PreparationHumanResponse> current(Context c,String req){return responses.findByApplicationIdAndSessionIdAndSnapshotIdOrderByCreatedAtAscIdAsc(c.session.getApplication().getId(),c.session.getId(),c.snapshot.getId()).stream().filter(r->r.getRequirementIdentity().equals(req)&&r.getRevokedAt()==null).reduce((a,b)->b);}
    private Map<String,PreparationHumanResponse> currentResponses(Context c){Map<String,PreparationHumanResponse> out=new LinkedHashMap<>();responses.findByApplicationIdAndSessionIdAndSnapshotIdOrderByCreatedAtAscIdAsc(c.session.getApplication().getId(),c.session.getId(),c.snapshot.getId()).stream().filter(r->r.getRevokedAt()==null).forEach(r->out.put(r.getRequirementIdentity(),r));return out;}
    private PreparationHumanResponse requireCurrentResponse(Context c,Long id){PreparationHumanResponse value=responses.findById(id).orElseThrow(()->new BusinessValidationException("Human response not found"));if(!value.getApplicationId().equals(c.session.getApplication().getId())||!value.getSessionId().equals(c.session.getId())||!value.getSnapshotId().equals(c.snapshot.getId())||!value.getSnapshotFingerprint().equals(c.snapshot.getSnapshotFingerprint())||value.getRevokedAt()!=null)throw new BusinessValidationException("Human response lineage is stale");return value;}
    private int completed(Long session){return fieldPlans.findBySessionId(session).map(p->(int)fieldResults.findByPlanItemPlanIdOrderByPlanItemDisplayOrderAscIdAsc(p.getId()).stream().filter(r->r.getOutcome()==FieldPreparationResult.Outcome.PREPARED).count()).orElse(0);}
    private boolean materialAccepted(Long app,Long snapshot,AtsPreparationPlanDtos.Item item){return uploadResults.findByApplicationIdOrderByOccurredAtDescIdDesc(app).stream().filter(r->r.getSnapshotId().equals(snapshot)&&r.getExternalId().equals(item.externalId())&&Objects.equals(r.getMaterialId(),item.artifactId())).anyMatch(r->uploadVerifications.findByUploadResultId(r.getId()).map(v->v.getOutcome()==MaterialUploadProviderVerification.Outcome.PROVIDER_ACCEPTED).orElse(false));}
    private String category(AtsPreparationPlanDtos.Item item){if(item.inputType().startsWith("UPLOAD"))return "MATERIAL_REQUIREMENT";if(item.inputType().equals("TEXT")&&(item.canonicalKey()==null||item.status()==AtsPreparationPlanDtos.ItemStatus.NEEDS_ANSWER))return "CUSTOM_WRITTEN_RESPONSE";if(item.status()==AtsPreparationPlanDtos.ItemStatus.UNSUPPORTED||item.status()==AtsPreparationPlanDtos.ItemStatus.NEEDS_ANSWER)return "CONTEXTUAL_DECISION";return "KNOWN_DETERMINISTIC_PREFERENCE";}
    private void promote(AtsPreparationPlanDtos.Item item,String value){com.chengukargbo.careeros.answers.AnswerType type;String text=null;Boolean bool=null;java.math.BigDecimal number=null;try{switch(item.inputType()){case "BOOLEAN"->{type=com.chengukargbo.careeros.answers.AnswerType.BOOLEAN;if(value.equalsIgnoreCase("yes")||value.equalsIgnoreCase("true"))bool=true;else if(value.equalsIgnoreCase("no")||value.equalsIgnoreCase("false"))bool=false;else throw new IllegalArgumentException();}case "NUMBER"->{type=com.chengukargbo.careeros.answers.AnswerType.NUMBER;number=new java.math.BigDecimal(value);}default->{type=com.chengukargbo.careeros.answers.AnswerType.TEXT;text=value;}}}catch(RuntimeException invalid){throw new BusinessValidationException("Reusable response does not match the expected answer type");}var request=new com.chengukargbo.careeros.answers.dto.ApprovedAnswerRequest(item.canonicalKey(),item.label(),type,text,bool,number,com.chengukargbo.careeros.answers.AnswerClassification.VERIFIED_REUSABLE,true,com.chengukargbo.careeros.answers.AnswerSource.MANUAL,null,"Approved from application preparation workflow");var existing=approvedAnswers.findAll().stream().filter(a->a.canonicalKey().equals(item.canonicalKey())).findFirst();Long id=existing.map(a->approvedAnswers.update(a.id(),request).id()).orElseGet(()->approvedAnswers.create(request).id());approvedAnswers.approve(id);}
    private HumanResponse dto(PreparationHumanResponse r){return new HumanResponse(r.getId(),r.getRequirementIdentity(),r.getRequirementClassification(),r.getExpectedAnswerType(),r.getAnswerScope().name(),r.getStatus().name(),r.isUserConfirmed(),r.getCreatedAt(),r.getApprovedAt(),r.getRevokedAt());}
    private record Context(ApplicationPreparationSession session,FormObservationSnapshot snapshot,PreparationApproval approval,AtsPreparationPlanDtos.Response plan){}
}

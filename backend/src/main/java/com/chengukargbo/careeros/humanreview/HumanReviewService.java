package com.chengukargbo.careeros.humanreview;

import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.chengukargbo.careeros.applications.ApplicationRepository;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.handoff.HumanActionRequest.Category;
import com.chengukargbo.careeros.preparation.ApplicationPreparationWorkflowService;
import com.chengukargbo.careeros.preparation.PreparationWorkflowDtos.WorkflowState;

@Service @Transactional
public class HumanReviewService {
    public static final String PREPARATION_APPROVAL_CONTROL="CAREEROS_PREPARATION_APPROVAL";
    private final com.chengukargbo.careeros.preparation.LocalPreparationPlanRepository localPlans;
    public record Summary(String compactStatus,String detail,long pendingCount) { public static Summary empty(){return new Summary(null,null,0);} }
    public record TaskView(Long id,Long applicationId,Long batchId,Category category,String compactStatus,String explanation,String state,String externalControlId,Long preparationSessionId,String taskKind) {}
    public record Transition(String outcome,TaskView completedTask,TaskView nextTask,String workflowState,String message) {}
    public record LocalProgress(int total,int completed){}
    public LocalProgress localProgress(Long applicationId,Long sessionId){Map<String,HumanReviewTask> latest=new LinkedHashMap<>();
        if(sessionId!=null)for(var task:tasks.findByApplicationIdAndPreparationSessionIdOrderByIdAsc(applicationId,sessionId))
            if(task.getCategory()==Category.REVIEW_GENERATED_WRITTEN_RESPONSE&&task.getExternalControlId()!=null&&!task.getExternalControlId().startsWith("NARRATIVE:")&&new com.chengukargbo.careeros.preparation.ApplicantFactSemanticResolver().resolve(task.getExplanation(),com.chengukargbo.careeros.questions.QuestionEnums.AnswerType.TEXT).requiresHumanConfirmation())latest.put(task.getExternalControlId(),task);
        return new LocalProgress(latest.size(),(int)latest.values().stream().filter(task->task.getState()==HumanReviewTask.State.RESOLVED).count());}
    private final HumanReviewTaskRepository tasks; private final AutomationBatchRepository batches; private final ApplicationRepository applications;private final ApplicationPreparationWorkflowService workflow;
    private HumanInterventionRecoveryOperationRepository recoveries;
    private org.springframework.jdbc.core.JdbcTemplate jdbc;
    @org.springframework.beans.factory.annotation.Autowired
    public HumanReviewService(HumanReviewTaskRepository tasks,AutomationBatchRepository batches,ApplicationRepository applications,ApplicationPreparationWorkflowService workflow,com.chengukargbo.careeros.preparation.LocalPreparationPlanRepository localPlans){this.tasks=tasks;this.batches=batches;this.applications=applications;this.workflow=workflow;this.localPlans=localPlans;}
    public HumanReviewService(HumanReviewTaskRepository tasks,AutomationBatchRepository batches,ApplicationRepository applications,ApplicationPreparationWorkflowService workflow){this(tasks,batches,applications,workflow,null);}
    @org.springframework.beans.factory.annotation.Autowired(required=false) void setRecoveries(HumanInterventionRecoveryOperationRepository value){recoveries=value;}
    @org.springframework.beans.factory.annotation.Autowired(required=false) void setJdbc(org.springframework.jdbc.core.JdbcTemplate value){jdbc=value;}
    public AutomationBatch createBatch(){return batches.save(new AutomationBatch());}
    public AutomationBatch availability(Long id,String decision){AutomationBatch batch=batches.findById(id).orElseThrow(()->new BusinessValidationException("Automation batch not found"));if("SAVE_FOR_LATER".equals(decision)||"TIMEOUT".equals(decision))batch.deferHumanTasks();else if(!"YES".equals(decision))throw new BusinessValidationException("Unsupported availability decision");return batch;}
    public TaskView queue(Long applicationId,Long batchId,Category category,String explanation,String externalControlId,Long sessionId){if(!applications.existsById(applicationId))throw new BusinessValidationException("Application not found");if(batchId!=null&&!batches.existsById(batchId))throw new BusinessValidationException("Automation batch not found");return view(tasks.save(new HumanReviewTask(applicationId,batchId,category,explanation,externalControlId,sessionId)));}
    public TaskView queuePreparationApproval(Long applicationId,Long batchId){return active(applicationId).stream().filter(t->PREPARATION_APPROVAL_CONTROL.equals(t.getExternalControlId())&&Objects.equals(batchId,t.getBatchId())).findFirst().map(this::view).orElseGet(()->queue(applicationId,batchId,Category.REVIEW_REQUIRED_FIELDS,"Review this application and approve CareerOS to prepare it. This does not authorize provider submission.",PREPARATION_APPROVAL_CONTROL,null));}
    public void resolvePreparationApproval(Long applicationId,Long batchId){active(applicationId).stream().filter(t->PREPARATION_APPROVAL_CONTROL.equals(t.getExternalControlId())&&Objects.equals(batchId,t.getBatchId())).forEach(HumanReviewTask::resolve);}
    @Transactional(readOnly=true) public List<TaskView> details(Long applicationId){return active(applicationId).stream().map(this::view).toList();}
    @Transactional(readOnly=true) public Summary summary(Long applicationId){List<HumanReviewTask> active=active(applicationId);if(active.isEmpty())return Summary.empty();HumanReviewTask top=active.stream().min(Comparator.comparingInt(t->priority(t.getCompactStatus()))).orElseThrow();return new Summary(top.getCompactStatus().name(),top.getExplanation(),active.size());}
    public TaskView start(Long applicationId,Long taskId){HumanReviewTask task=owned(applicationId,taskId);task.start();return view(task);}
    public TaskView saveForLater(Long applicationId,Long taskId){HumanReviewTask task=owned(applicationId,taskId);task.queue();return view(task);}
    public TaskView technicalFailure(Long applicationId,Long taskId){return saveForLater(applicationId,taskId);}
    public TaskView reconcileQueue(Long applicationId){
        List<HumanReviewTask> current=new ArrayList<>(active(applicationId));var run=workflow.get(applicationId);
        var previous=tasks.findFirstByApplicationIdOrderByCreatedAtDescIdDesc(applicationId).orElse(null);
        Long batchId=previous==null?null:previous.getBatchId(),sessionId=run.advanced()==null?null:run.advanced().sessionId();
        Set<String> existing=new HashSet<>();current.stream().map(HumanReviewTask::getExternalControlId).filter(Objects::nonNull).forEach(existing::add);
        if(run.state()==WorkflowState.WAITING_FOR_USER_INPUT)for(var request:run.humanRequests())if(existing.add(request.requirementId()))current.add(tasks.save(new HumanReviewTask(applicationId,batchId,Category.REVIEW_GENERATED_WRITTEN_RESPONSE,request.question(),request.requirementId(),sessionId)));
        if(run.state()==WorkflowState.WAITING_FOR_USER_INPUT&&!run.humanRequests().isEmpty()){
            current.stream().filter(task->task.getExternalControlId()==null&&task.getCategory()==Category.REVIEW_GENERATED_WRITTEN_RESPONSE).forEach(HumanReviewTask::resolve);
            current.removeIf(task->task.getState()==HumanReviewTask.State.RESOLVED);
        }
        boolean coverNeeded=run.advanced()!=null&&run.advanced().preparationApprovalId()==null&&localPlans!=null&&localPlans.findFirstByApplicationIdOrderByIdDesc(applicationId).map(p->p.getJson().contains("NEEDS_USER_AUTHORED_MATERIAL")).orElse(false);
        if(coverNeeded&&existing.add("HUMAN_COVER_LETTER_PDF"))current.add(tasks.save(new HumanReviewTask(applicationId,batchId,Category.PROVIDER_MANUAL_ACTION,"Provide the employer-required human-authored cover letter as a searchable PDF (maximum 5,242,880 bytes)","HUMAN_COVER_LETTER_PDF",sessionId)));
        if(!current.isEmpty())return view(ordered(current).getFirst());
        if(run.state()!=WorkflowState.READY_FOR_REVIEW)return null;
        return view(tasks.save(new HumanReviewTask(applicationId,batchId,Category.FINAL_APPLICATION_REVIEW,"Final review — confirm the prepared application is ready for a separately authorized submission",null,sessionId)));
    }
    public void resolveLocal(Long applicationId,Long taskId){owned(applicationId,taskId).resolve();}
    public void resolveForManualSubmission(Long applicationId){active(applicationId).forEach(HumanReviewTask::resolve);}
    public Transition handBack(Long applicationId,Long taskId,boolean conditionSatisfied,boolean finalReviewAcknowledged){HumanReviewTask task=owned(applicationId,taskId);if(!conditionSatisfied)return new Transition("STILL_UNRESOLVED",null,view(task),workflow.get(applicationId).state().name(),"Human Review remains unresolved after revalidation");if(task.getCategory()==Category.FINAL_APPLICATION_REVIEW&&!finalReviewAcknowledged)throw new BusinessValidationException("Final review acknowledgement is required");if(task.getCategory()==Category.FINAL_APPLICATION_REVIEW)workflow.completeReview(applicationId);task.resolve();TaskView completed=view(task);var current=workflow.get(applicationId);ensureFinalReview(applicationId,task,current.state());List<HumanReviewTask> remaining=active(applicationId);if(remaining.isEmpty())return new Transition("HUMAN_REVIEW_COMPLETE",completed,null,current.state().name(),"Human Review complete");HumanReviewTask next=ordered(remaining).getFirst();next.start();return new Transition("NEXT_HUMAN_TASK",completed,view(next),current.state().name(),"Continue with the next Human Review task");}
    private void ensureFinalReview(Long applicationId,HumanReviewTask completed,WorkflowState state){if(state!=WorkflowState.READY_FOR_REVIEW||completed.getCategory()==Category.FINAL_APPLICATION_REVIEW)return;if(active(applicationId).stream().anyMatch(t->t.getCategory()==Category.FINAL_APPLICATION_REVIEW))return;tasks.save(new HumanReviewTask(applicationId,completed.getBatchId(),Category.FINAL_APPLICATION_REVIEW,"Final review — confirm the prepared application is ready for a separately authorized submission",null,completed.getPreparationSessionId()));}
    private List<HumanReviewTask> active(Long id){
        var active=tasks.findByApplicationIdAndStateNotOrderByCreatedAtAsc(id,HumanReviewTask.State.RESOLVED);
        if(active.isEmpty())return active;
        if(recoveries==null)return actionable(active);
        var history=recoveries.findByApplicationIdOrderByIdAsc(id);Set<Long> superseded=new HashSet<>();
        history.stream().filter(o->o.getState()==HumanInterventionRecoveryOperation.State.COMPLETED).map(HumanInterventionRecoveryOperation::getSourceHumanReviewTaskId).forEach(superseded::add);
        boolean changed;do{changed=false;for(var operation:history)if(operation.getResultingHumanReviewTaskId()!=null&&superseded.contains(operation.getResultingHumanReviewTaskId()))changed|=superseded.add(operation.getSourceHumanReviewTaskId());}while(changed);
        return actionable(active.stream().filter(task->task.getId()==null||!superseded.contains(task.getId())).toList());
    }
    private List<HumanReviewTask> actionable(List<HumanReviewTask> values){return values.stream().filter(task->jdbc==null||!retainedBrowserTask(task)||Boolean.TRUE.equals(jdbc.queryForObject("select return_channel_ready_at is not null from application_human_review_tasks where id=?",Boolean.class,task.getId()))).toList();}
    private static boolean retainedBrowserTask(HumanReviewTask task){return task.getCategory()==Category.HUMAN_PROVIDER_INPUT_REQUIRED||task.getCategory()==Category.COMPLETE_HUMAN_CHALLENGE&&task.getSupervisedBrowserSession()!=null;}
    private HumanReviewTask owned(Long app,Long id){HumanReviewTask task=tasks.findById(id).orElseThrow(()->new BusinessValidationException("Human review task not found"));if(!task.getApplicationId().equals(app))throw new BusinessValidationException("Human review task belongs to another application");return task;}
    private List<HumanReviewTask> ordered(List<HumanReviewTask> values){return values.stream().sorted(Comparator.comparingInt((HumanReviewTask t)->priority(t.getCompactStatus())).thenComparing(HumanReviewTask::getCreatedAt).thenComparing(HumanReviewTask::getId,Comparator.nullsLast(Long::compareTo))).toList();}
    private static int priority(HumanReviewTask.CompactStatus s){return switch(s){case QUESTION->0;case CAPTCHA->1;case REVIEW->2;case MANUAL->3;};}
    private TaskView view(HumanReviewTask t){return new TaskView(t.getId(),t.getApplicationId(),t.getBatchId(),t.getCategory(),t.getCompactStatus().name(),t.getExplanation(),t.getState().name(),t.getExternalControlId(),t.getPreparationSessionId(),kind(t));}
    private static String kind(HumanReviewTask task){if(PREPARATION_APPROVAL_CONTROL.equals(task.getExternalControlId()))return "PREPARATION_APPROVAL";if(task.getCategory()==Category.COMPLETE_HUMAN_CHALLENGE)return "CAPTCHA";if(task.getCategory()==Category.FINAL_APPLICATION_REVIEW)return "FINAL_REVIEW";if("HUMAN_COVER_LETTER_PDF".equals(task.getExternalControlId()))return "LOCAL_MATERIAL";if(task.getCategory()==Category.HUMAN_PROVIDER_INPUT_REQUIRED||task.getCategory()==Category.PROVIDER_MANUAL_ACTION)return "PROVIDER_INTERACTION";if(task.getCompactStatus()==HumanReviewTask.CompactStatus.QUESTION)return QuestionAssistanceService.classify(task.getExplanation())==QuestionAssistanceService.Mode.HUMAN_ONLY_NO_AI_ASSISTANCE?"HUMAN_ONLY_NARRATIVE":"APPLICANT_QUESTION";return "PROVIDER_INTERACTION";}
}

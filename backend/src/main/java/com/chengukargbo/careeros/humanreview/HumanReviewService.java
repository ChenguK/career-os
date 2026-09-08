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
    public record Summary(String compactStatus,String detail,long pendingCount) { public static Summary empty(){return new Summary(null,null,0);} }
    public record TaskView(Long id,Long applicationId,Long batchId,Category category,String compactStatus,String explanation,String state,String externalControlId,Long preparationSessionId) {}
    public record Transition(String outcome,TaskView completedTask,TaskView nextTask,String workflowState,String message) {}
    private final HumanReviewTaskRepository tasks; private final AutomationBatchRepository batches; private final ApplicationRepository applications;private final ApplicationPreparationWorkflowService workflow;
    public HumanReviewService(HumanReviewTaskRepository tasks,AutomationBatchRepository batches,ApplicationRepository applications,ApplicationPreparationWorkflowService workflow){this.tasks=tasks;this.batches=batches;this.applications=applications;this.workflow=workflow;}
    public AutomationBatch createBatch(){return batches.save(new AutomationBatch());}
    public AutomationBatch availability(Long id,String decision){AutomationBatch batch=batches.findById(id).orElseThrow(()->new BusinessValidationException("Automation batch not found"));if("SAVE_FOR_LATER".equals(decision)||"TIMEOUT".equals(decision))batch.deferHumanTasks();else if(!"YES".equals(decision))throw new BusinessValidationException("Unsupported availability decision");return batch;}
    public TaskView queue(Long applicationId,Long batchId,Category category,String explanation,String externalControlId,Long sessionId){if(!applications.existsById(applicationId))throw new BusinessValidationException("Application not found");if(batchId!=null&&!batches.existsById(batchId))throw new BusinessValidationException("Automation batch not found");return view(tasks.save(new HumanReviewTask(applicationId,batchId,category,explanation,externalControlId,sessionId)));}
    @Transactional(readOnly=true) public List<TaskView> details(Long applicationId){return active(applicationId).stream().map(this::view).toList();}
    @Transactional(readOnly=true) public Summary summary(Long applicationId){List<HumanReviewTask> active=active(applicationId);if(active.isEmpty())return Summary.empty();HumanReviewTask top=active.stream().min(Comparator.comparingInt(t->priority(t.getCompactStatus()))).orElseThrow();return new Summary(top.getCompactStatus().name(),top.getExplanation(),active.size());}
    public TaskView start(Long applicationId,Long taskId){HumanReviewTask task=owned(applicationId,taskId);task.start();return view(task);}
    public TaskView saveForLater(Long applicationId,Long taskId){HumanReviewTask task=owned(applicationId,taskId);task.queue();return view(task);}
    public TaskView technicalFailure(Long applicationId,Long taskId){return saveForLater(applicationId,taskId);}
    public TaskView reconcileQueue(Long applicationId){List<HumanReviewTask> current=active(applicationId);if(!current.isEmpty())return view(ordered(current).getFirst());var state=workflow.get(applicationId).state();if(state!=WorkflowState.READY_FOR_REVIEW)return null;var previous=tasks.findFirstByApplicationIdOrderByCreatedAtDescIdDesc(applicationId).orElse(null);Long batchId=previous==null?null:previous.getBatchId(),sessionId=previous==null?null:previous.getPreparationSessionId();return view(tasks.save(new HumanReviewTask(applicationId,batchId,Category.FINAL_APPLICATION_REVIEW,"Final review — confirm the prepared application is ready for a separately authorized submission",null,sessionId)));}
    public void resolveForManualSubmission(Long applicationId){active(applicationId).forEach(HumanReviewTask::resolve);}
    public Transition handBack(Long applicationId,Long taskId,boolean conditionSatisfied,boolean finalReviewAcknowledged){HumanReviewTask task=owned(applicationId,taskId);if(!conditionSatisfied)return new Transition("STILL_UNRESOLVED",null,view(task),workflow.get(applicationId).state().name(),"Human Review remains unresolved after revalidation");if(task.getCategory()==Category.FINAL_APPLICATION_REVIEW&&!finalReviewAcknowledged)throw new BusinessValidationException("Final review acknowledgement is required");if(task.getCategory()==Category.FINAL_APPLICATION_REVIEW)workflow.completeReview(applicationId);task.resolve();TaskView completed=view(task);var current=workflow.get(applicationId);ensureFinalReview(applicationId,task,current.state());List<HumanReviewTask> remaining=active(applicationId);if(remaining.isEmpty())return new Transition("HUMAN_REVIEW_COMPLETE",completed,null,current.state().name(),"Human Review complete");HumanReviewTask next=ordered(remaining).getFirst();next.start();return new Transition("NEXT_HUMAN_TASK",completed,view(next),current.state().name(),"Continue with the next Human Review task");}
    private void ensureFinalReview(Long applicationId,HumanReviewTask completed,WorkflowState state){if(state!=WorkflowState.READY_FOR_REVIEW||completed.getCategory()==Category.FINAL_APPLICATION_REVIEW)return;if(active(applicationId).stream().anyMatch(t->t.getCategory()==Category.FINAL_APPLICATION_REVIEW))return;tasks.save(new HumanReviewTask(applicationId,completed.getBatchId(),Category.FINAL_APPLICATION_REVIEW,"Final review — confirm the prepared application is ready for a separately authorized submission",null,completed.getPreparationSessionId()));}
    private List<HumanReviewTask> active(Long id){return tasks.findByApplicationIdAndStateNotOrderByCreatedAtAsc(id,HumanReviewTask.State.RESOLVED);}
    private HumanReviewTask owned(Long app,Long id){HumanReviewTask task=tasks.findById(id).orElseThrow(()->new BusinessValidationException("Human review task not found"));if(!task.getApplicationId().equals(app))throw new BusinessValidationException("Human review task belongs to another application");return task;}
    private List<HumanReviewTask> ordered(List<HumanReviewTask> values){return values.stream().sorted(Comparator.comparingInt((HumanReviewTask t)->priority(t.getCompactStatus())).thenComparing(HumanReviewTask::getCreatedAt).thenComparing(HumanReviewTask::getId,Comparator.nullsLast(Long::compareTo))).toList();}
    private static int priority(HumanReviewTask.CompactStatus s){return switch(s){case QUESTION->0;case CAPTCHA->1;case REVIEW->2;case MANUAL->3;};}
    private TaskView view(HumanReviewTask t){return new TaskView(t.getId(),t.getApplicationId(),t.getBatchId(),t.getCategory(),t.getCompactStatus().name(),t.getExplanation(),t.getState().name(),t.getExternalControlId(),t.getPreparationSessionId());}
}

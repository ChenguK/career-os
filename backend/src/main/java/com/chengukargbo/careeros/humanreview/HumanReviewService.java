package com.chengukargbo.careeros.humanreview;

import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.chengukargbo.careeros.applications.ApplicationRepository;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.handoff.HumanActionRequest.Category;

@Service @Transactional
public class HumanReviewService {
    public record Summary(String compactStatus,String detail,long pendingCount) { public static Summary empty(){return new Summary(null,null,0);} }
    public record TaskView(Long id,Long applicationId,Long batchId,Category category,String compactStatus,String explanation,String state,String externalControlId,Long preparationSessionId) {}
    private final HumanReviewTaskRepository tasks; private final AutomationBatchRepository batches; private final ApplicationRepository applications;
    public HumanReviewService(HumanReviewTaskRepository tasks,AutomationBatchRepository batches,ApplicationRepository applications){this.tasks=tasks;this.batches=batches;this.applications=applications;}
    public AutomationBatch createBatch(){return batches.save(new AutomationBatch());}
    public AutomationBatch availability(Long id,String decision){AutomationBatch batch=batches.findById(id).orElseThrow(()->new BusinessValidationException("Automation batch not found"));if("SAVE_FOR_LATER".equals(decision)||"TIMEOUT".equals(decision))batch.deferHumanTasks();else if(!"YES".equals(decision))throw new BusinessValidationException("Unsupported availability decision");return batch;}
    public TaskView queue(Long applicationId,Long batchId,Category category,String explanation,String externalControlId,Long sessionId){if(!applications.existsById(applicationId))throw new BusinessValidationException("Application not found");if(batchId!=null&&!batches.existsById(batchId))throw new BusinessValidationException("Automation batch not found");return view(tasks.save(new HumanReviewTask(applicationId,batchId,category,explanation,externalControlId,sessionId)));}
    @Transactional(readOnly=true) public List<TaskView> details(Long applicationId){return active(applicationId).stream().map(this::view).toList();}
    @Transactional(readOnly=true) public Summary summary(Long applicationId){List<HumanReviewTask> active=active(applicationId);if(active.isEmpty())return Summary.empty();HumanReviewTask top=active.stream().min(Comparator.comparingInt(t->priority(t.getCompactStatus()))).orElseThrow();return new Summary(top.getCompactStatus().name(),top.getExplanation(),active.size());}
    public TaskView start(Long applicationId,Long taskId){HumanReviewTask task=owned(applicationId,taskId);task.start();return view(task);}
    public TaskView saveForLater(Long applicationId,Long taskId){HumanReviewTask task=owned(applicationId,taskId);task.queue();return view(task);}
    public TaskView technicalFailure(Long applicationId,Long taskId){return saveForLater(applicationId,taskId);}
    public void resolveForManualSubmission(Long applicationId){active(applicationId).forEach(HumanReviewTask::resolve);}
    public TaskView handBack(Long applicationId,Long taskId,boolean conditionSatisfied,boolean finalReviewAcknowledged){HumanReviewTask task=owned(applicationId,taskId);if(!conditionSatisfied)throw new BusinessValidationException("Human task condition has not been revalidated");if(task.getCategory()==Category.FINAL_APPLICATION_REVIEW&&!finalReviewAcknowledged)throw new BusinessValidationException("Final review acknowledgement is required");task.resolve();return view(task);}
    private List<HumanReviewTask> active(Long id){return tasks.findByApplicationIdAndStateNotOrderByCreatedAtAsc(id,HumanReviewTask.State.RESOLVED);}
    private HumanReviewTask owned(Long app,Long id){HumanReviewTask task=tasks.findById(id).orElseThrow(()->new BusinessValidationException("Human review task not found"));if(!task.getApplicationId().equals(app))throw new BusinessValidationException("Human review task belongs to another application");return task;}
    private static int priority(HumanReviewTask.CompactStatus s){return switch(s){case QUESTION->0;case CAPTCHA->1;case REVIEW->2;case MANUAL->3;};}
    private TaskView view(HumanReviewTask t){return new TaskView(t.getId(),t.getApplicationId(),t.getBatchId(),t.getCategory(),t.getCompactStatus().name(),t.getExplanation(),t.getState().name(),t.getExternalControlId(),t.getPreparationSessionId());}
}

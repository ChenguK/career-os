package com.chengukargbo.careeros.batch;

import static org.assertj.core.api.Assertions.assertThat;import static org.mockito.Mockito.*;
import java.lang.reflect.Field;import java.util.*;import org.junit.jupiter.api.Test;
import com.chengukargbo.careeros.applications.*;import com.chengukargbo.careeros.automation.*;import com.chengukargbo.careeros.automation.AutomationEnums.State;import com.chengukargbo.careeros.humanreview.*;import com.chengukargbo.careeros.preparation.ApplicationPreparationWorkflowService;

class ApplicationBatchPreparationBoundaryTest {
 @Test void ordinaryUnapprovedApplicationBecomesNeedsYouInsteadOfTerminalBlock()throws Exception{
  AutomationBatchRepository batches=mock(AutomationBatchRepository.class);ApplicationBatchItemRepository items=mock(ApplicationBatchItemRepository.class);ApplicationBatchEventRepository events=mock(ApplicationBatchEventRepository.class);ApplicationRepository applications=mock(ApplicationRepository.class);ApplicationAutomationService automation=mock(ApplicationAutomationService.class);HumanReviewService humans=mock(HumanReviewService.class);ApplicationPreparationWorkflowService preparation=mock(ApplicationPreparationWorkflowService.class);
  AutomationBatch batch=new AutomationBatch();setId(batch,105L);batch.start();ApplicationBatchItem item=new ApplicationBatchItem(105L,9354L,1);setId(item,209L);Application application=mock(Application.class);when(application.getId()).thenReturn(9354L);when(application.getStatus()).thenReturn(ApplicationStatus.SAVED);
  when(batches.findById(105L)).thenReturn(Optional.of(batch));when(batches.lockById(105L)).thenReturn(Optional.of(batch));when(items.lockBatch(105L)).thenReturn(List.of(item));when(applications.findById(9354L)).thenReturn(Optional.of(application));when(humans.summary(9354L)).thenReturn(HumanReviewService.Summary.empty());when(automation.findExistingState(9354L)).thenReturn(State.NOT_APPROVED);
  var service=new ApplicationBatchService(batches,items,events,applications,automation,humans,preparation);
  assertThat(service.claimNext(105L)).isNull();assertThat(item.getState()).isEqualTo(ApplicationBatchItem.State.WAITING_FOR_HUMAN);assertThat(item.getResultCode()).isEqualTo("PREPARATION_APPROVAL_REQUIRED");assertThat(item.getCompletedAt()).isNull();assertThat(batch.getStatus()).isEqualTo(AutomationBatch.Status.PAUSED);verify(humans).queuePreparationApproval(9354L,105L);verify(items).save(item);
  when(automation.findExistingState(9354L)).thenReturn(State.APPROVED_FOR_PREP);when(items.findByBatchIdOrderByQueueOrder(105L)).thenReturn(List.of(item));when(preparation.get(9354L)).thenReturn(new com.chengukargbo.careeros.preparation.PreparationWorkflowDtos.RunView(9354L,"Employer","Engineer",com.chengukargbo.careeros.preparation.PreparationWorkflowDtos.WorkflowState.PREPARATION_NOT_STARTED,0,0,0,0,0,0,List.of(),false,false,com.chengukargbo.careeros.preparation.PreparationWorkflowDtos.NextAction.NONE,List.of(),List.of(),List.of(),null));
  service.resume(105L);assertThat(item.getState()).isEqualTo(ApplicationBatchItem.State.QUEUED);verify(humans).resolvePreparationApproval(9354L,105L);assertThat(service.claimNext(105L)).isNotNull();assertThat(item.getState()).isEqualTo(ApplicationBatchItem.State.RUNNING);assertThat(item.getClaimToken()).isNotBlank();
 }
 private static void setId(Object value,Long id)throws Exception{Field field=value.getClass().getDeclaredField("id");field.setAccessible(true);field.set(value,id);}
}

package com.chengukargbo.careeros.batch;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.List;
import org.junit.jupiter.api.Test;

class LocalAnswerBatchContinuationServiceTest {
 @Test void legacyTaskWithoutBatchIdentityResumesOnlyItsApplicationsExistingOwner(){
  var batches=mock(ApplicationBatchService.class);var processors=mock(ApplicationBatchProcessorService.class);var items=mock(ApplicationBatchItemRepository.class);var pending=mock(ApplicationBatchItem.class);when(pending.getState()).thenReturn(ApplicationBatchItem.State.WAITING_FOR_HUMAN);when(pending.getBatchId()).thenReturn(108L);when(items.findByApplicationId(7L)).thenReturn(List.of(pending));var batch=mock(ApplicationBatchDtos.Batch.class);when(batch.state()).thenReturn("PAUSED");when(batches.get(108L)).thenReturn(batch);
  when(batches.hasCurrentContinuationScope(anyLong())).thenReturn(true);var running=mock(ApplicationBatchDtos.Batch.class);when(running.state()).thenReturn("RUNNING");when(batches.resume(108L)).thenReturn(running);var service=new LocalAnswerBatchContinuationService(batches,processors);service.items(items);service.resumeForApplication(7L,List.of());verify(batches).resume(108L);verify(processors).launch(108L);verifyNoMoreInteractions(processors);verify(batches,never()).acceptSubmissionScope(anyLong());
 }
 @Test void completedLocalWorkIsReconciledWhileOtherBatchPeersAreRunningWithoutNewConsent(){
  var batches=mock(ApplicationBatchService.class);var processors=mock(ApplicationBatchProcessorService.class);var view=mock(ApplicationBatchDtos.Batch.class);when(view.state()).thenReturn("RUNNING");when(batches.get(108L)).thenReturn(view);
  when(batches.hasCurrentContinuationScope(anyLong())).thenReturn(true);new LocalAnswerBatchContinuationService(batches,processors).resume(List.of(108L));verify(batches).reconcile(108L);verify(processors).launch(108L);verify(batches,never()).acceptSubmissionScope(anyLong());verify(batches,never()).resume(anyLong());
 }
 @Test void userPauseIntentSurvivesTheSafeBoundaryUntilExplicitResume(){var batch=new com.chengukargbo.careeros.humanreview.AutomationBatch();batch.start();batch.requestPause();batch.pause();assertThat(batch.isPauseRequested()).isTrue();batch.start();assertThat(batch.isPauseRequested()).isFalse();var automatic=new com.chengukargbo.careeros.humanreview.AutomationBatch();automatic.start();automatic.pause();assertThat(automatic.isPauseRequested()).isFalse();}
 @Test void automaticallyResumesOwningPausedBatchOnceWithoutGrantingProviderAuthority(){
  var batches=mock(ApplicationBatchService.class);var processors=mock(ApplicationBatchProcessorService.class);var view=mock(ApplicationBatchDtos.Batch.class);
  when(view.state()).thenReturn("PAUSED");when(batches.get(108L)).thenReturn(view);
  when(batches.hasCurrentContinuationScope(anyLong())).thenReturn(true);var running=mock(ApplicationBatchDtos.Batch.class);when(running.state()).thenReturn("RUNNING");when(batches.resume(108L)).thenReturn(running);assertThat(new LocalAnswerBatchContinuationService(batches,processors).resume(List.of(108L,108L))).contains("resumed your batch");
  verify(batches,times(1)).resume(108L);verify(processors,times(1)).launch(108L);
 }
 @Test void preservesExplicitUserPauseAndHistoricalTerminalBatch(){
  var batches=mock(ApplicationBatchService.class);var processors=mock(ApplicationBatchProcessorService.class);var paused=mock(ApplicationBatchDtos.Batch.class);var completed=mock(ApplicationBatchDtos.Batch.class);
  when(paused.state()).thenReturn("PAUSED");when(paused.pauseRequested()).thenReturn(true);when(completed.state()).thenReturn("COMPLETED");when(batches.get(108L)).thenReturn(paused);when(batches.get(105L)).thenReturn(completed);
  new LocalAnswerBatchContinuationService(batches,processors).resume(List.of(105L,108L));verify(batches,never()).resume(anyLong());verifyNoInteractions(processors);
 }
 @Test void unchangedReadinessNeverLaunchesAProcessorOrRenewsAuthority(){
 var batches=mock(ApplicationBatchService.class);var processors=mock(ApplicationBatchProcessorService.class);var paused=mock(ApplicationBatchDtos.Batch.class);
 when(paused.state()).thenReturn("PAUSED");when(batches.get(108L)).thenReturn(paused);when(batches.hasCurrentContinuationScope(108L)).thenReturn(true);when(batches.resume(108L)).thenReturn(paused);
 new LocalAnswerBatchContinuationService(batches,processors).resume(List.of(108L));verifyNoInteractions(processors);verify(batches,never()).acceptSubmissionScope(anyLong());
 }
 @Test void expiredScopeNeverResumesOrLaunches(){
 var batches=mock(ApplicationBatchService.class);var processors=mock(ApplicationBatchProcessorService.class);var paused=mock(ApplicationBatchDtos.Batch.class);when(paused.state()).thenReturn("PAUSED");when(batches.get(108L)).thenReturn(paused);
 new LocalAnswerBatchContinuationService(batches,processors).resume(List.of(108L));verify(batches,never()).resume(anyLong());verifyNoInteractions(processors);
 }
}

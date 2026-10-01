package com.chengukargbo.careeros.batch;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.List;
import org.junit.jupiter.api.Test;

class LocalAnswerBatchContinuationServiceTest {
 @Test void userPauseIntentSurvivesTheSafeBoundaryUntilExplicitResume(){var batch=new com.chengukargbo.careeros.humanreview.AutomationBatch();batch.start();batch.requestPause();batch.pause();assertThat(batch.isPauseRequested()).isTrue();batch.start();assertThat(batch.isPauseRequested()).isFalse();var automatic=new com.chengukargbo.careeros.humanreview.AutomationBatch();automatic.start();automatic.pause();assertThat(automatic.isPauseRequested()).isFalse();}
 @Test void automaticallyResumesOwningPausedBatchOnceWithoutGrantingProviderAuthority(){
  var batches=mock(ApplicationBatchService.class);var processors=mock(ApplicationBatchProcessorService.class);var view=mock(ApplicationBatchDtos.Batch.class);
  when(view.state()).thenReturn("PAUSED");when(batches.get(108L)).thenReturn(view);
  assertThat(new LocalAnswerBatchContinuationService(batches,processors).resume(List.of(108L,108L))).contains("resumed your batch");
  verify(batches,times(1)).resume(108L);verify(processors,times(1)).launch(108L);
 }
 @Test void preservesExplicitUserPauseAndHistoricalTerminalBatch(){
  var batches=mock(ApplicationBatchService.class);var processors=mock(ApplicationBatchProcessorService.class);var paused=mock(ApplicationBatchDtos.Batch.class);var completed=mock(ApplicationBatchDtos.Batch.class);
  when(paused.state()).thenReturn("PAUSED");when(paused.pauseRequested()).thenReturn(true);when(completed.state()).thenReturn("COMPLETED");when(batches.get(108L)).thenReturn(paused);when(batches.get(105L)).thenReturn(completed);
  new LocalAnswerBatchContinuationService(batches,processors).resume(List.of(105L,108L));verify(batches,never()).resume(anyLong());verifyNoInteractions(processors);
 }
}

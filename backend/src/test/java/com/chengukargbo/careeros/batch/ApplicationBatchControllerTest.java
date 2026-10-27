package com.chengukargbo.careeros.batch;

import static org.assertj.core.api.Assertions.assertThat;import static org.mockito.Mockito.*;
import com.chengukargbo.careeros.batch.ApplicationBatchDtos.Batch;import org.junit.jupiter.api.Test;import org.springframework.beans.factory.annotation.Autowired;

class ApplicationBatchControllerTest {
 @Test void startAndResumeLaunchTheGenericProcessorAfterTheDurableTransition(){
  ApplicationBatchService batches=mock(ApplicationBatchService.class);ApplicationBatchProcessorService processors=mock(ApplicationBatchProcessorService.class);Batch batch=mock(Batch.class);when(batches.start(105L)).thenReturn(batch);when(batches.resume(105L)).thenReturn(batch);var controller=new ApplicationBatchController(batches,processors);
  assertThat(controller.start(105L)).isSameAs(batch);assertThat(controller.resume(105L)).isSameAs(batch);
  var order=inOrder(batches,processors);order.verify(batches).start(105L);order.verify(processors).launch(105L);order.verify(batches).resume(105L);order.verify(processors).launch(105L);
 }
 @Test void explicitResumeRecordsScopeBeforeResumingAndLaunching(){var service=mock(ApplicationBatchService.class);var processors=mock(ApplicationBatchProcessorService.class);var controller=new ApplicationBatchController(service,processors);controller.resume(200L,new ApplicationBatchController.PreparationScope(true));var order=inOrder(service,processors);order.verify(service).acceptPreparationScope(200L);order.verify(service).resume(200L);order.verify(processors).launch(200L);}
 @Test void fullBatchConsentIsExplicitAndPrecedesDispatch(){var service=mock(ApplicationBatchService.class);var processors=mock(ApplicationBatchProcessorService.class);var controller=new ApplicationBatchController(service,processors);controller.create(new ApplicationBatchDtos.CreateRequest(java.util.List.of(1L,2L),true,true));verify(service).create(java.util.List.of(1L,2L),true,true,false);controller.start(300L,new ApplicationBatchController.PreparationScope(true,true));var order=inOrder(service,processors);order.verify(service).acceptSubmissionScope(300L,false);order.verify(service).start(300L);order.verify(processors).launch(300L);verify(service,never()).acceptPreparationScope(300L);}
 @Test void writingDelegationIsExplicitRatherThanInferredFromOldConsent(){var service=mock(ApplicationBatchService.class);var processors=mock(ApplicationBatchProcessorService.class);var controller=new ApplicationBatchController(service,processors);controller.create(new ApplicationBatchDtos.CreateRequest(java.util.List.of(1L),true,true,true));verify(service).create(java.util.List.of(1L),true,true,true);controller.resume(300L,new ApplicationBatchController.PreparationScope(true,true,true));verify(service).acceptSubmissionScope(300L,true);}
 @Test void springUsesTheConfiguredProductionConstructor(){
  assertThat(java.util.Arrays.stream(ApplicationBatchProcessorService.class.getDeclaredConstructors()).filter(c->c.isAnnotationPresent(Autowired.class))).hasSize(1);
 }
}

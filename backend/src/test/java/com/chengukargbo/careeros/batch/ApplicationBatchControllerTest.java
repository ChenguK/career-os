package com.chengukargbo.careeros.batch;

import static org.assertj.core.api.Assertions.assertThat;import static org.mockito.Mockito.*;
import com.chengukargbo.careeros.batch.ApplicationBatchDtos.Batch;import org.junit.jupiter.api.Test;import org.springframework.beans.factory.annotation.Autowired;

class ApplicationBatchControllerTest {
 @Test void startAndResumeLaunchTheGenericProcessorAfterTheDurableTransition(){
  ApplicationBatchService batches=mock(ApplicationBatchService.class);ApplicationBatchProcessorService processors=mock(ApplicationBatchProcessorService.class);Batch batch=mock(Batch.class);when(batches.start(105L)).thenReturn(batch);when(batches.resume(105L)).thenReturn(batch);var controller=new ApplicationBatchController(batches,processors);
  assertThat(controller.start(105L)).isSameAs(batch);assertThat(controller.resume(105L)).isSameAs(batch);
  var order=inOrder(batches,processors);order.verify(batches).start(105L);order.verify(processors).launch(105L);order.verify(batches).resume(105L);order.verify(processors).launch(105L);
 }
 @Test void springUsesTheConfiguredProductionConstructor(){
  assertThat(java.util.Arrays.stream(ApplicationBatchProcessorService.class.getDeclaredConstructors()).filter(c->c.isAnnotationPresent(Autowired.class))).hasSize(1);
 }
}

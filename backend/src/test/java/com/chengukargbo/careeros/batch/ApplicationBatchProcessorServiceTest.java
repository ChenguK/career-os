package com.chengukargbo.careeros.batch;

import static org.assertj.core.api.Assertions.assertThat;import static org.mockito.ArgumentMatchers.*;import static org.mockito.Mockito.*;
import java.nio.file.Path;import java.util.*;import org.junit.jupiter.api.Test;import org.springframework.jdbc.core.JdbcTemplate;

class ApplicationBatchProcessorServiceTest {
 @Test void launchesGenericWorkerForRunningBatchWithDurableProcessorEvidence()throws Exception{
  JdbcTemplate jdbc=mock(JdbcTemplate.class);Process process=mock(Process.class);when(process.pid()).thenReturn(4242L);when(process.waitFor()).thenReturn(0);
  when(jdbc.queryForObject(anyString(),eq(Boolean.class),any(Object[].class))).thenReturn(true,false);
  when(jdbc.queryForObject(anyString(),eq(Long.class),any(Object[].class))).thenReturn(901L);
  List<String> command=new ArrayList<>();Map<String,String> environment=new HashMap<>();
  var service=new ApplicationBatchProcessorService(jdbc,"/node20",Path.of("/worker"),(c,d,e,l)->{command.addAll(c);environment.putAll(e);return process;});
  service.launch(105L);
  assertThat(command).containsExactly("/node20","dist/index.js");
  assertThat(environment).containsEntry("CAREEROS_BATCH_ID","105").containsEntry("CAREEROS_API_URL","http://127.0.0.1:8080");
  verify(jdbc).update(startsWith("update application_batch_processor_runs set state='RUNNING'"),eq(4242L),eq(901L));
 }
 @Test void uncertainProcessorAcceptanceDoesNotLaunchAgain() throws Exception {
  JdbcTemplate jdbc=mock(JdbcTemplate.class);
  when(jdbc.queryForObject(anyString(),eq(Boolean.class),any(Object[].class))).thenReturn(true,true);
  var launcher=mock(ApplicationBatchProcessorService.Launcher.class);
  var service=new ApplicationBatchProcessorService(jdbc,"node",Path.of("/worker"),launcher);
  assertThat(service.launch(105L)).isEqualTo(ApplicationBatchProcessorService.LaunchResult.ACCEPTANCE_UNKNOWN);
  verifyNoInteractions(launcher);
 }
 @Test void launchFailureIsRecordedAgainstTheBatchAndProcessorRun() throws Exception {
  JdbcTemplate jdbc=mock(JdbcTemplate.class);
  var batches=mock(ApplicationBatchService.class);
  when(jdbc.queryForObject(anyString(),eq(Boolean.class),any(Object[].class))).thenReturn(true,false);
  when(jdbc.queryForObject(anyString(),eq(Long.class),any(Object[].class))).thenReturn(901L);
  var service=new ApplicationBatchProcessorService(jdbc,"node",Path.of("/worker"),(c,d,e,l)->{
   throw new java.io.IOException("sensitive host details");
  });
  org.springframework.test.util.ReflectionTestUtils.setField(service,"batches",batches);
  assertThat(service.launch(105L)).isEqualTo(ApplicationBatchProcessorService.LaunchResult.FAILED_BEFORE_START);
  verify(jdbc).update(startsWith("update application_batch_processor_runs set state='FAILED'"),eq("PROCESSOR_LAUNCH_FAILED"),eq(901L));
  verify(batches).recordProcessorLaunchFailure(105L,901L);
 }
 @Test void recordsKnownProcessExitEvenWhenTheRunningUpdateFails() throws Exception {
  JdbcTemplate jdbc=mock(JdbcTemplate.class);
  Process process=mock(Process.class);
  when(process.pid()).thenReturn(4242L);
  when(process.waitFor()).thenReturn(1);
  when(jdbc.queryForObject(anyString(),eq(Boolean.class),any(Object[].class))).thenReturn(true,false);
  when(jdbc.queryForObject(anyString(),eq(Long.class),any(Object[].class))).thenReturn(901L);
  when(jdbc.update(startsWith("update application_batch_processor_runs set state='RUNNING'"),eq(4242L),eq(901L)))
   .thenThrow(new org.springframework.dao.DataAccessResourceFailureException("fixture database interruption"));
  var service=new ApplicationBatchProcessorService(jdbc,"node",Path.of("/worker"),(c,d,e,l)->process);
  org.assertj.core.api.Assertions.assertThatThrownBy(()->service.launch(105L))
   .isInstanceOf(org.springframework.dao.DataAccessResourceFailureException.class);
  verify(jdbc,timeout(2000)).update(contains("exit_code=?"),eq("FAILED"),eq(1),eq("PROCESSOR_EXITED_NONZERO"),eq(901L));
 }
}

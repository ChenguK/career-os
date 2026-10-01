package com.chengukargbo.careeros.batch;

import static org.assertj.core.api.Assertions.assertThat;import static org.mockito.ArgumentMatchers.*;import static org.mockito.Mockito.*;
import java.nio.file.Path;import java.util.*;import org.junit.jupiter.api.Test;import org.springframework.jdbc.core.JdbcTemplate;

class ApplicationBatchProcessorServiceTest {
 @Test void launchesGenericWorkerForRunningBatchWithDurableProcessorEvidence()throws Exception{
  JdbcTemplate jdbc=mock(JdbcTemplate.class);Process process=mock(Process.class);when(process.pid()).thenReturn(4242L);when(process.waitFor()).thenReturn(0);
  when(jdbc.queryForObject(anyString(),eq(Boolean.class),any(Object[].class))).thenReturn(true);
  when(jdbc.queryForObject(anyString(),eq(Long.class),any(Object[].class))).thenReturn(901L);
  List<String> command=new ArrayList<>();Map<String,String> environment=new HashMap<>();
  var service=new ApplicationBatchProcessorService(jdbc,"/node20",Path.of("/worker"),(c,d,e,l)->{command.addAll(c);environment.putAll(e);return process;});
  service.launch(105L);
  assertThat(command).containsExactly("/node20","dist/index.js");
  assertThat(environment).containsEntry("CAREEROS_BATCH_ID","105").containsEntry("CAREEROS_API_URL","http://127.0.0.1:8080");
  verify(jdbc).update(startsWith("update application_batch_processor_runs set state='FAILED'"),eq(105L));
  verify(jdbc).update(startsWith("update application_batch_processor_runs set state='RUNNING'"),eq(4242L),eq(901L));
 }
}

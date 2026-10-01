package com.chengukargbo.careeros.batch;

import java.util.List;
import org.springframework.stereotype.Service;

/** Continues only the batches owning the completed local work, retaining user pause policy. */
@Service
public class LocalAnswerBatchContinuationService {
 private final ApplicationBatchService batches;private final ApplicationBatchProcessorService processors;
 public LocalAnswerBatchContinuationService(ApplicationBatchService batches,ApplicationBatchProcessorService processors){this.batches=batches;this.processors=processors;}
 public synchronized String resume(List<Long> ids){
  boolean resumed=false;
  for(Long id:ids.stream().distinct().toList()){
   var batch=batches.get(id);
   if(!"PAUSED".equals(batch.state())||batch.pauseRequested())continue;
   batches.resume(id);processors.launch(id);resumed=true;
  }
  return resumed?"Required questions complete. CareerOS resumed your batch and is checking the next preparation boundary. Nothing was submitted.":"Required questions complete. CareerOS is checking preparation readiness; any explicit user pause is preserved. Nothing was submitted.";
 }
}

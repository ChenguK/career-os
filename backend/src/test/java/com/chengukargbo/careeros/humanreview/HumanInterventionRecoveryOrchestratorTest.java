package com.chengukargbo.careeros.humanreview;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class HumanInterventionRecoveryOrchestratorTest {
 @Test void rejectsAnUnsupportedNodeRuntimeBeforeClaimingADispatch(){
  var dispatches=mock(HumanInterventionRecoveryDispatchService.class);
  var service=new HumanInterventionRecoveryOrchestrator(dispatches,mock(HumanInterventionRecoveryService.class),mock(SupervisedBrowserSessionService.class),mock(OwnedSupervisedWorkerRegistry.class),mock(JdbcTemplate.class),"/usr/bin/false",Path.of("../careeros-worker").toString());
  assertThatThrownBy(()->service.dispatch(2517L,531L,15L)).hasMessageContaining("Node.js 20 or newer");
  verifyNoInteractions(dispatches);
 }
}

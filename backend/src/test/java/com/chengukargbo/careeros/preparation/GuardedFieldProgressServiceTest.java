package com.chengukargbo.careeros.preparation;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
class GuardedFieldProgressServiceTest {
 JdbcTemplate jdbc=mock(JdbcTemplate.class);ApplicationExecutionOperationService executions=mock(ApplicationExecutionOperationService.class);GuardedFieldProgressService service=new GuardedFieldProgressService(jdbc,executions);
 @Test void noProgressWithoutExactAttemptAndFullRootOwnership(){assertThatThrownBy(()->service.record(1L,2L,3L,new GuardedFieldProgressService.Event(4L,"INTERACTING","INTERACTION_STARTED",null,true))).hasMessageContaining("ownership");verifyNoInteractions(executions);}
 @Test void invalidEvidenceCannotInventReadbackSuccess(){assertThatThrownBy(()->service.record(1L,2L,3L,new GuardedFieldProgressService.Event(4L,"READBACK","VERIFIED","SELECTION_OUTCOME_UNCERTAIN",true))).hasMessageContaining("transition");verifyNoInteractions(jdbc,executions);}
 @Test void duplicateInteractionStartIsNotReplayed(){UUID root=UUID.randomUUID();when(jdbc.queryForList(contains("for update"),anyLong(),anyLong(),anyLong())).thenReturn(List.of(Map.of("id",3L)));when(jdbc.queryForList(contains("application_execution_operation_id"),anyLong(),anyLong(),anyLong(),anyLong())).thenReturn(List.of(Map.of("application_execution_operation_id",root)));when(jdbc.queryForObject(contains("state in"),eq(Boolean.class),eq(3L),eq(4L))).thenReturn(true);assertThatThrownBy(()->service.record(1L,2L,3L,new GuardedFieldProgressService.Event(4L,"INTERACTING","INTERACTION_STARTED",null,true))).hasMessageContaining("replayed");verify(executions).requireCurrent(1L,root);verify(jdbc,never()).update(anyString(),any(Object[].class));}
}

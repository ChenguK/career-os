package com.chengukargbo.careeros.humanreview;

import static org.assertj.core.api.Assertions.*;import static org.mockito.Mockito.*;
import java.time.*;import java.util.*;
import org.junit.jupiter.api.*;import org.junit.jupiter.api.extension.ExtendWith;import org.mockito.*;import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class HumanInterventionRecoveryServiceTest {
 @Mock HumanInterventionRecoveryOperationRepository operations;@Mock HumanInterventionService interventions;@Mock HumanInterventionRecoveryLineageResolver lineage;
 private HumanInterventionRecoveryService service;private final Clock clock=Clock.fixed(Instant.parse("2026-09-28T12:00:00Z"),ZoneOffset.UTC);private static final String HASH="a".repeat(64);
 private final HumanInterventionRecoveryOperation.Lineage frozen=new HumanInterventionRecoveryOperation.Lineage(7L,11L,13L,17L,19L,23L,HASH,29L,3,31L,HASH);
 @BeforeEach void setup(){service=new HumanInterventionRecoveryService(operations,interventions,lineage,clock);lenient().when(interventions.recover(7L,13L)).thenReturn(new HumanInterventionService.Decision(13L,"RECOVERY_REQUIRED",17L,"opaque","FAILED",false,false,false,true,"LOST","UNKNOWN",true,true,true,false,false,false,true));lenient().when(lineage.resolve(7L,13L)).thenReturn(frozen);lenient().when(lineage.executionStateValid(frozen)).thenReturn(true);}
 @Test void duplicateRequestReturnsExistingNonterminalOperation(){var existing=new HumanInterventionRecoveryOperation(frozen,HASH,HumanInterventionRecoveryService.scope(frozen),OffsetDateTime.now(clock));when(operations.findFirstBySourceHumanReviewTaskIdAndRecoveryScopeHashAndStateInOrderByIdDesc(eq(13L),anyString(),anyCollection())).thenReturn(Optional.of(existing));var result=service.request(7L,13L,"click");assertThat(result.state()).isEqualTo("AUTHORIZATION_REQUIRED");verify(operations,never()).saveAndFlush(any());}
 @Test void requestCreatesExplicitlyNonSubmissionOperation(){when(operations.findFirstBySourceHumanReviewTaskIdAndRecoveryScopeHashAndStateInOrderByIdDesc(eq(13L),anyString(),anyCollection())).thenReturn(Optional.empty());when(operations.findByIdempotencyKey(anyString())).thenReturn(Optional.empty());when(operations.saveAndFlush(any())).thenAnswer(i->i.getArgument(0));var result=service.request(7L,13L,"click");assertThat(result.submissionAuthorized()).isFalse();assertThat(result.authorizationRequired()).isTrue();}
 @Test void eligibilityIsNotAuthorization(){when(interventions.recover(7L,13L)).thenReturn(new HumanInterventionService.Decision(13L,"RECOVERY_REQUIRED",17L,"opaque","FAILED",false,false,false,true,"LOST","UNKNOWN",true,true,false,false,false,false,true));assertThatThrownBy(()->service.request(7L,13L,"click")).hasMessageContaining("not eligible");verifyNoInteractions(operations);}
}

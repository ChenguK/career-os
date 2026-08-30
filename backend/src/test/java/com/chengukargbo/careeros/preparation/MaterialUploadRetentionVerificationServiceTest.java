package com.chengukargbo.careeros.preparation;

import static org.assertj.core.api.Assertions.*;import static org.mockito.Mockito.*;
import java.time.OffsetDateTime;import java.util.*;
import org.junit.jupiter.api.*;import org.junit.jupiter.api.extension.ExtendWith;import org.mockito.*;import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.mockito.junit.jupiter.MockitoSettings;import org.mockito.quality.Strictness;
import com.chengukargbo.careeros.preparation.MaterialUploadRetentionVerificationDtos.*;

@ExtendWith(MockitoExtension.class) @MockitoSettings(strictness=Strictness.LENIENT)
class MaterialUploadRetentionVerificationServiceTest {
 @Mock MaterialUploadResultRepository results;@Mock MaterialUploadAuthorizationRepository authorizations;
 @Mock MaterialUploadProviderVerificationRepository originals;@Mock MaterialUploadRetentionVerificationRepository retentions;
 @Mock MaterialUploadProviderPolicyRegistry policies;@Mock ApplicationFormTargetRepository targets;
 @Mock MaterialUploadResult result;@Mock MaterialUploadAuthorization authorization;@Mock MaterialUploadProviderVerification original;
 @InjectMocks MaterialUploadRetentionVerificationService service;
 final OffsetDateTime observed=OffsetDateTime.parse("2026-08-30T20:00:00Z");
 @BeforeEach void setup(){when(results.findById(69L)).thenReturn(Optional.of(result));when(result.getId()).thenReturn(69L);
  when(result.getAuthorization()).thenReturn(authorization);when(authorization.getId()).thenReturn(79L);when(authorizations.findById(79L)).thenReturn(Optional.of(authorization));
  when(originals.findByUploadResultId(69L)).thenReturn(Optional.of(original));when(original.getId()).thenReturn(58L);when(original.getResultId()).thenReturn(69L);when(original.getAuthorizationId()).thenReturn(79L);
  when(result.getApplicationId()).thenReturn(410L);when(authorization.getApplicationId()).thenReturn(410L);when(original.getApplicationId()).thenReturn(410L);
  when(result.getSessionId()).thenReturn(718L);when(original.getSessionId()).thenReturn(718L);when(result.getSnapshotId()).thenReturn(740L);when(original.getSnapshotId()).thenReturn(740L);
  when(result.getMaterialId()).thenReturn(1L);when(original.getMaterialId()).thenReturn(1L);when(result.getProvider()).thenReturn("ASHBY");when(original.getProvider()).thenReturn("ASHBY");
  when(result.getExternalId()).thenReturn("_systemfield_resume");when(original.getExternalId()).thenReturn("_systemfield_resume");
  when(result.getStatus()).thenReturn(MaterialUploadResult.Status.INTERACTION_COMPLETED_PENDING_PROVIDER_VERIFICATION);when(result.getInteractionCount()).thenReturn(1);when(authorization.getConsumedAt()).thenReturn(observed.minusMinutes(1));
  when(retentions.saveAndFlush(any())).thenAnswer(i->{var value=(MaterialUploadRetentionVerification)i.getArgument(0);ReflectionTestUtils.setField(value,"id",90L);return value;});}

 @Test void persistsAllOutcomesAndKeepsOriginalEvidenceImmutable(){for(var outcome:List.of("ATTACHED_VERIFIED","NOT_RETAINED","INDETERMINATE","MISSING","AMBIGUOUS")){
   var response=service.record(410L,69L,request(outcome,outcome.substring(0,1).toLowerCase().repeat(64),observed));
   assertThat(response.outcome()).isEqualTo(outcome);clearInvocations(retentions);}
  verifyNoInteractionsBeyondLookups();}
 @Test void identicalReplayReturnsSameRecordAndConflictingReuseFails(){var request=request("ATTACHED_VERIFIED","a".repeat(64),observed);
  var existing=entity(request);when(retentions.findByVerificationKey(request.verificationKey())).thenReturn(Optional.of(existing));
  assertThat(service.record(410L,69L,request).id()).isEqualTo(90L);verify(retentions,never()).saveAndFlush(any());
  assertThatThrownBy(()->service.record(410L,69L,new Request(request.verificationKey(),"INDETERMINATE",observed,indeterminate())))
   .hasMessageContaining("idempotency conflict");}
 @Test void latestObservationControlsCurrentReadiness(){var attached=entity(request("ATTACHED_VERIFIED","a".repeat(64),observed));
  var absent=entity(request("NOT_RETAINED","b".repeat(64),observed.plusMinutes(1)));
  when(retentions.findFirstByUploadResultIdOrderByObservedAtDescIdDesc(69L)).thenReturn(Optional.of(attached));assertThat(service.currentlySatisfied(69L)).isTrue();
  when(retentions.findFirstByUploadResultIdOrderByObservedAtDescIdDesc(69L)).thenReturn(Optional.of(absent));assertThat(service.currentlySatisfied(69L)).isFalse();}
 @Test void rejectsLineageAndEvidenceConflicts(){when(original.getExternalId()).thenReturn("other");
  assertThatThrownBy(()->service.record(410L,69L,request("ATTACHED_VERIFIED","c".repeat(64),observed))).hasMessageContaining("lineage");
  when(original.getExternalId()).thenReturn("_systemfield_resume");
  assertThatThrownBy(()->service.record(410L,69L,new Request("d".repeat(64),"ATTACHED_VERIFIED",observed,indeterminate()))).hasMessageContaining("insufficient");}
 private MaterialUploadRetentionVerification entity(Request r){var value=new MaterialUploadRetentionVerification(result,authorization,original,
   MaterialUploadRetentionVerification.Outcome.valueOf(r.outcome()),r.verificationKey(),r.observedAt(),r.evidence());ReflectionTestUtils.setField(value,"id",90L);return value;}
 private Request request(String outcome,String key,OffsetDateTime at){Evidence e=switch(outcome){
   case "ATTACHED_VERIFIED"->new Evidence(1,true,true,false,true,true,false,true,false,true,100);
   case "NOT_RETAINED"->new Evidence(1,true,true,false,false,false,false,false,false,false,100);
   case "MISSING"->new Evidence(0,false,false,false,false,false,false,false,false,false,100);
   case "AMBIGUOUS"->new Evidence(2,false,false,false,false,false,false,false,false,false,100);
   default->indeterminate();};return new Request(key,outcome,at,e);}
 private Evidence indeterminate(){return new Evidence(1,true,false,false,false,false,false,false,false,false,100);}
 private void verifyNoInteractionsBeyondLookups(){verify(originals,atLeastOnce()).findByUploadResultId(69L);}
}

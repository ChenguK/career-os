package com.chengukargbo.careeros.preparation;

import static org.assertj.core.api.Assertions.*;import static org.mockito.Mockito.*;
import java.time.OffsetDateTime;import java.util.*;
import org.junit.jupiter.api.*;import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;
import com.chengukargbo.careeros.preparation.MaterialUploadProviderVerificationDtos.*;

@ExtendWith(MockitoExtension.class) @MockitoSettings(strictness=Strictness.LENIENT)
class MaterialUploadProviderVerificationServiceTest {
 @Mock MaterialUploadResultRepository results;@Mock MaterialUploadAuthorizationRepository authorizations;
 @Mock MaterialUploadProviderVerificationRepository verifications;@Mock MaterialUploadResult result;
 @Mock MaterialUploadAuthorization authorization;@Mock MaterialUploadProviderPolicyRegistry providerPolicies;
 @InjectMocks MaterialUploadProviderVerificationService service;
 OffsetDateTime observed=OffsetDateTime.parse("2026-08-24T20:00:00Z");
 @BeforeEach void setup(){when(results.findById(7L)).thenReturn(Optional.of(result));when(result.getId()).thenReturn(7L);
  when(result.getAuthorization()).thenReturn(authorization);when(authorization.getId()).thenReturn(17L);
  when(authorizations.findById(17L)).thenReturn(Optional.of(authorization));when(result.getApplicationId()).thenReturn(9L);
  when(authorization.getApplicationId()).thenReturn(9L);when(result.getSessionId()).thenReturn(33L);when(authorization.getSessionId()).thenReturn(33L);
  when(result.getSnapshotId()).thenReturn(40L);when(authorization.getSnapshotId()).thenReturn(40L);
  when(result.getMaterialId()).thenReturn(1L);when(authorization.getMaterialId()).thenReturn(1L);
  when(result.getProvider()).thenReturn("ASHBY");when(authorization.getProvider()).thenReturn("ASHBY");
  when(providerPolicies.require("ASHBY")).thenReturn(mock(MaterialUploadProviderPolicy.class));
  when(result.getExternalId()).thenReturn("_systemfield_resume");when(authorization.getExternalId()).thenReturn("_systemfield_resume");
  when(result.getStatus()).thenReturn(MaterialUploadResult.Status.INTERACTION_COMPLETED_PENDING_PROVIDER_VERIFICATION);
  when(result.getInteractionCount()).thenReturn(1);when(authorization.getConsumedAt()).thenReturn(observed.minusMinutes(1));
  when(authorization.isUploadAuthorized()).thenReturn(true);when(authorization.getMaximumUploadInteractions()).thenReturn(1);
  when(verifications.saveAndFlush(any())).thenAnswer(invocation->{var value=(MaterialUploadProviderVerification)invocation.getArgument(0);
   ReflectionTestUtils.setField(value,"id",81L);return value;});}

 @Test void persistsEverySupportedOutcome(){for(String outcome:List.of("PROVIDER_ACCEPTED","PROVIDER_REJECTED","PROVIDER_PROCESSING_TIMEOUT","PROVIDER_STATE_INDETERMINATE")){
   resetExisting();var response=service.record(9L,7L,request(outcome,"a".repeat(63)+(outcome.length()%10)));
   assertThat(response.outcome()).isEqualTo(outcome);verify(verifications).saveAndFlush(any());clearInvocations(verifications);}}
 @Test void identicalPostIsIdempotentAndConflictFailsClosed(){var request=request("PROVIDER_ACCEPTED","b".repeat(64));
  var existing=new MaterialUploadProviderVerification(result,authorization,MaterialUploadProviderVerification.Outcome.PROVIDER_ACCEPTED,
   request.verificationKey(),request.observedAt(),request.evidence());ReflectionTestUtils.setField(existing,"id",81L);
  when(verifications.findByVerificationKey(request.verificationKey())).thenReturn(Optional.of(existing));
  assertThat(service.record(9L,7L,request).id()).isEqualTo(81L);verify(verifications,never()).saveAndFlush(any());
  var conflict=new Request(request.verificationKey(),request.outcome(),observed.plusSeconds(1),request.evidence());
  assertThatThrownBy(()->service.record(9L,7L,conflict)).hasMessageContaining("idempotency conflict");}
 @Test void rejectsWrongApplicationLineageAndIneligibleInteraction(){assertThatThrownBy(()->service.record(8L,7L,request("PROVIDER_ACCEPTED","c".repeat(64)))).hasMessageContaining("lineage");
  when(result.getInteractionCount()).thenReturn(0);assertThatThrownBy(()->service.record(9L,7L,request("PROVIDER_ACCEPTED","d".repeat(64)))).hasMessageContaining("not eligible");}
 @Test void rejectsWrongProviderExternalIdentityAndAuthorizationRelationship(){when(result.getProvider()).thenReturn("OTHER");
  assertThatThrownBy(()->service.record(9L,7L,request("PROVIDER_ACCEPTED","e".repeat(64)))).hasMessageContaining("lineage");
  when(result.getProvider()).thenReturn("ASHBY");when(result.getExternalId()).thenReturn("other");
  assertThatThrownBy(()->service.record(9L,7L,request("PROVIDER_ACCEPTED","f".repeat(64)))).hasMessageContaining("lineage");}
 @Test void conflictingSecondRecordForResultFailsWithoutMutation(){when(verifications.findByUploadResultId(7L)).thenReturn(Optional.of(mock(MaterialUploadProviderVerification.class)));
  assertThatThrownBy(()->service.record(9L,7L,request("PROVIDER_ACCEPTED","1".repeat(64)))).hasMessageContaining("already has");
  verify(verifications,never()).saveAndFlush(any());}
 @Test void privacySafeResponseContainsOnlyStructuredEvidence(){var response=service.record(9L,7L,request("PROVIDER_STATE_INDETERMINATE","2".repeat(64)));
  assertThat(response.toString()).doesNotContain("filename").doesNotContain("filesystem").doesNotContain("applicant");}
 @Test void acceptsCompleteProviderContractWithoutVisibleWidgetState(){var widget=new Widget(1,false,false,false,false,false,false,false,false);
  var evidence=new Evidence(3,0,3,0,false,420,widget,true,true,true,true,false,120,true,true,true,false);
  assertThat(service.record(9L,7L,new Request("3".repeat(64),"PROVIDER_ACCEPTED",observed,evidence)).outcome()).isEqualTo("PROVIDER_ACCEPTED");}
 private void resetExisting(){when(verifications.findByVerificationKey(anyString())).thenReturn(Optional.empty());when(verifications.findByUploadResultId(7L)).thenReturn(Optional.empty());}
 private Request request(String outcome,String key){boolean accepted=outcome.equals("PROVIDER_ACCEPTED"),rejected=outcome.equals("PROVIDER_REJECTED"),timeout=outcome.equals("PROVIDER_PROCESSING_TIMEOUT");
  var widget=new Widget(1,accepted,accepted,false,true,timeout,accepted,rejected,false);
  var evidence=new Evidence(timeout?1:rejected?1:0,timeout?1:0,0,rejected?1:0,timeout,100,widget,false,false,false,false,false,0,false,false,false,false);
  return new Request(key,outcome,observed,evidence);}
}

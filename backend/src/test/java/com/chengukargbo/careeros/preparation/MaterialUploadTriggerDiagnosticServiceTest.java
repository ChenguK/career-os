package com.chengukargbo.careeros.preparation;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.time.OffsetDateTime;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;
import com.chengukargbo.careeros.preparation.MaterialUploadTriggerDiagnosticDtos.*;

@ExtendWith(MockitoExtension.class) @MockitoSettings(strictness=Strictness.LENIENT)
class MaterialUploadTriggerDiagnosticServiceTest {
    @Mock MaterialUploadResultRepository results;
    @Mock MaterialUploadAuthorizationRepository authorizations;
    @Mock MaterialUploadProviderVerificationRepository verifications;
    @Mock MaterialUploadTriggerDiagnosticRepository diagnostics;
    @Mock MaterialUploadResult result;
    @Mock MaterialUploadAuthorization authorization;
    @Mock MaterialUploadProviderVerification verification;
    @Mock MaterialUploadProviderPolicyRegistry providerPolicies;@Mock MaterialUploadProviderPolicy providerPolicy;
    @InjectMocks MaterialUploadTriggerDiagnosticService service;
    private final OffsetDateTime observed=OffsetDateTime.parse("2026-08-24T20:00:00Z");

    @BeforeEach void setup(){
        when(results.findById(7L)).thenReturn(Optional.of(result));when(result.getId()).thenReturn(7L);
        when(result.getAuthorization()).thenReturn(authorization);when(authorization.getId()).thenReturn(17L);
        when(authorizations.findById(17L)).thenReturn(Optional.of(authorization));
        when(verifications.findByUploadResultId(7L)).thenReturn(Optional.of(verification));when(verification.getId()).thenReturn(81L);
        when(result.getApplicationId()).thenReturn(9L);when(authorization.getApplicationId()).thenReturn(9L);when(verification.getApplicationId()).thenReturn(9L);
        when(result.getSessionId()).thenReturn(33L);when(authorization.getSessionId()).thenReturn(33L);when(verification.getSessionId()).thenReturn(33L);
        when(result.getSnapshotId()).thenReturn(40L);when(authorization.getSnapshotId()).thenReturn(40L);when(verification.getSnapshotId()).thenReturn(40L);
        when(result.getMaterialId()).thenReturn(1L);when(authorization.getMaterialId()).thenReturn(1L);when(verification.getMaterialId()).thenReturn(1L);
        when(result.getProvider()).thenReturn("ASHBY");when(authorization.getProvider()).thenReturn("ASHBY");when(verification.getProvider()).thenReturn("ASHBY");
        when(providerPolicies.require("ASHBY")).thenReturn(providerPolicy);
        when(result.getExternalId()).thenReturn("_systemfield_resume");when(authorization.getExternalId()).thenReturn("_systemfield_resume");when(verification.getExternalId()).thenReturn("_systemfield_resume");
        when(verification.getResultId()).thenReturn(7L);when(verification.getAuthorizationId()).thenReturn(17L);
        when(result.getStatus()).thenReturn(MaterialUploadResult.Status.INTERACTION_COMPLETED_PENDING_PROVIDER_VERIFICATION);
        when(result.getInteractionCount()).thenReturn(1);when(authorization.getConsumedAt()).thenReturn(observed.minusMinutes(1));
        when(authorization.isUploadAuthorized()).thenReturn(true);when(authorization.getMaximumUploadInteractions()).thenReturn(1);
        when(diagnostics.saveAndFlush(any())).thenAnswer(invocation->{var value=(MaterialUploadTriggerDiagnostic)invocation.getArgument(0);
            ReflectionTestUtils.setField(value,"id",91L);return value;});
    }

    @Test void persistsEverySupportedTransitionAndBoundedEvidence(){
        for(String transition:List.of("CONTROL_STABLE","CONTROL_REPLACED","CONTROL_DISCONNECTED_NO_REPLACEMENT",
            "CONTROL_BECAME_AMBIGUOUS","CONTROL_STATE_INDETERMINATE")){
            resetExisting();var response=service.record(9L,7L,request(transition,key(transition)));
            assertThat(response.controlTransition()).isEqualTo(transition);
            assertThat(response.events()).extracting(Event::sequence).containsExactly(1,2);
            assertThat(response.mutationCandidates()).singleElement().satisfies(candidate->{
                assertThat(candidate.pathname()).isEqualTo("/api/candidate-draft");assertThat(candidate.state()).isEqualTo("COMPLETED");});
            verify(diagnostics).saveAndFlush(any());clearInvocations(diagnostics);
        }
    }

    @Test void zeroCandidatesPersistsAndSafeSummaryDoesNotExposePrivatePayloads(){
        var original=request("CONTROL_STABLE","a".repeat(64));
        var request=new Request(original.diagnosticKey(),original.observedAt(),original.controlTransition(),original.samples(),original.events(),List.of());
        var response=service.record(9L,7L,request);
        assertThat(response.mutationCandidates()).isEmpty();
        assertThat(response.toString()).doesNotContain("fixture.pdf","/private/","storage-key","cookie","Bearer","requestBody",
            "responseBody","Fixture Applicant","fixture@example.test","linkedin.com","<html");
    }

    @Test void identicalPostIsIdempotentAndConflictingEvidenceFailsClosed(){
        var request=request("CONTROL_STABLE","b".repeat(64));var existing=entity(request);when(diagnostics.findByDiagnosticKey(request.diagnosticKey())).thenReturn(Optional.of(existing));
        assertThat(service.record(9L,7L,request).id()).isEqualTo(91L);verify(diagnostics,never()).saveAndFlush(any());
        var conflict=request("CONTROL_STATE_INDETERMINATE",request.diagnosticKey());
        assertThatThrownBy(()->service.record(9L,7L,conflict)).hasMessageContaining("idempotency conflict");
    }

    @Test void secondDiagnosticForResultFailsClosed(){
        var existing=entity(request("CONTROL_STABLE","c".repeat(64)));
        when(diagnostics.findByUploadResultId(7L)).thenReturn(Optional.of(existing));
        assertThatThrownBy(()->service.record(9L,7L,request("CONTROL_STABLE","d".repeat(64)))).hasMessageContaining("already has");
        verify(diagnostics,never()).saveAndFlush(any());
    }

    @Test void rejectsWrongApplicationAuthorizationProviderExternalAndInteraction(){
        var request=request("CONTROL_STABLE","e".repeat(64));
        assertThatThrownBy(()->service.record(8L,7L,request)).hasMessageContaining("lineage");
        when(verification.getAuthorizationId()).thenReturn(18L);assertThatThrownBy(()->service.record(9L,7L,request)).hasMessageContaining("lineage");
        when(verification.getAuthorizationId()).thenReturn(17L);when(result.getProvider()).thenReturn("OTHER");assertThatThrownBy(()->service.record(9L,7L,request)).hasMessageContaining("lineage");
        when(result.getProvider()).thenReturn("ASHBY");when(result.getExternalId()).thenReturn("other");assertThatThrownBy(()->service.record(9L,7L,request)).hasMessageContaining("lineage");
        when(result.getExternalId()).thenReturn("_systemfield_resume");when(result.getInteractionCount()).thenReturn(0);assertThatThrownBy(()->service.record(9L,7L,request)).hasMessageContaining("not eligible");
    }

    @Test void rejectsUnboundedOrUnsanitizedEvidence(){
        var base=request("CONTROL_STABLE","f".repeat(64));
        var leaked=new MutationCandidate(1,"POST","jobs.ashbyhq.com","/api/candidate?token=secret","fetch","COMPLETED",200,20,"AFTER_RESOLVED");
        var bad=new Request(base.diagnosticKey(),base.observedAt(),base.controlTransition(),base.samples(),base.events(),List.of(leaked));
        assertThatThrownBy(()->service.record(9L,7L,bad)).hasMessageContaining("bounded privacy contract");
    }

    @Test void rejectsFilenameLikePathSegmentsSubmittedOutsideTheWorker(){
        for(String filename:List.of("private.pdf","Chengu_Kargbo_Resume_2026.pdf","secret.docx","candidate-photo.JPG",
            "portfolio.final.v3.pdf","archive.tar.gz")){
            var base=request("CONTROL_STABLE","f".repeat(64));
            var leaked=new MutationCandidate(1,"PATCH","jobs.ashbyhq.com","/api/candidate/"+filename,
                "fetch","COMPLETED",200,20,"AFTER_RESOLVED");
            var bad=new Request(base.diagnosticKey(),base.observedAt(),base.controlTransition(),base.samples(),base.events(),List.of(leaked));
            assertThatThrownBy(()->service.record(9L,7L,bad)).hasMessageContaining("bounded privacy contract");
        }
    }

    private void resetExisting(){when(diagnostics.findByDiagnosticKey(anyString())).thenReturn(Optional.empty());when(diagnostics.findByUploadResultId(7L)).thenReturn(Optional.empty());}
    private MaterialUploadTriggerDiagnostic entity(Request request){var value=new MaterialUploadTriggerDiagnostic(result,authorization,verification,
        request.diagnosticKey(),request.observedAt(),MaterialUploadTriggerDiagnostic.Transition.valueOf(request.controlTransition()),request.samples(),request.events(),request.mutationCandidates());
        ReflectionTestUtils.setField(value,"id",91L);return value;}
    private String key(String transition){return Integer.toHexString(transition.hashCode()).replace("-", "0").repeat(64).substring(0,64);}
    private Request request(String transition,String key){
        Sample sample=switch(transition){
            case "CONTROL_REPLACED"->new Sample(1,"OBSERVATION_ENDED",1,false,null,false,true,false);
            case "CONTROL_DISCONNECTED_NO_REPLACEMENT"->new Sample(1,"OBSERVATION_ENDED",0,false,null,false,false,false);
            case "CONTROL_BECAME_AMBIGUOUS"->new Sample(1,"OBSERVATION_ENDED",2,true,null,false,false,true);
            default->new Sample(1,"BEFORE_FILE_INTERACTION",1,true,null,true,false,false);
        };
        return new Request(key,observed,transition,List.of(sample),List.of(
            new Event(1,"BEFORE_FILE_INTERACTION","BEFORE_INPUT"),new Event(2,"OBSERVATION_ENDED","AFTER_RESOLVED")),List.of(
            new MutationCandidate(1,"PATCH","jobs.ashbyhq.com","/api/candidate-draft","xhr","COMPLETED",200,20,"AFTER_RESOLVED")));
    }
}

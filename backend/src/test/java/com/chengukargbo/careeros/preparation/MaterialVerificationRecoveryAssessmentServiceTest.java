package com.chengukargbo.careeros.preparation;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.time.OffsetDateTime;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.test.util.ReflectionTestUtils;
import com.chengukargbo.careeros.applications.*;
import com.chengukargbo.careeros.humanreview.*;
import com.chengukargbo.careeros.preparation.MaterialVerificationRecoveryDtos.ReconcileRequest;

class MaterialVerificationRecoveryAssessmentServiceTest {
    ApplicationRepository applications=mock(ApplicationRepository.class);ApplicationPreparationSessionRepository sessions=mock(ApplicationPreparationSessionRepository.class);
    MaterialUploadResultRepository results=mock(MaterialUploadResultRepository.class);MaterialUploadProviderVerificationRepository verifications=mock(MaterialUploadProviderVerificationRepository.class);
    MaterialVerificationRecoveryAssessmentRepository assessments=mock(MaterialVerificationRecoveryAssessmentRepository.class);SupervisedBrowserSessionRepository browsers=mock(SupervisedBrowserSessionRepository.class);
    SubmissionAuthorizationRepository submissionAuthorizations=mock(SubmissionAuthorizationRepository.class);SubmissionAttemptResultRepository submissionResults=mock(SubmissionAttemptResultRepository.class);
    MaterialVerificationRecoveryAssessmentService service=new MaterialVerificationRecoveryAssessmentService(applications,sessions,results,verifications,assessments,browsers,submissionAuthorizations,submissionResults);
    Application app=mock(Application.class);ApplicationPreparationSession session=mock(ApplicationPreparationSession.class);
    MaterialUploadResult result=mock(MaterialUploadResult.class);MaterialUploadProviderVerification verification=mock(MaterialUploadProviderVerification.class);SupervisedBrowserSession browser=mock(SupervisedBrowserSession.class);
    @BeforeEach void setup(){
        when(app.getStatus()).thenReturn(ApplicationStatus.SAVED);when(app.getApplicationDate()).thenReturn(null);when(applications.findById(7L)).thenReturn(Optional.of(app));
        when(submissionAuthorizations.findByApplication_IdOrderByIssuedAtDescIdDesc(7L)).thenReturn(List.of());
        when(sessions.findByIdAndApplicationId(11L,7L)).thenReturn(Optional.of(session));when(session.getId()).thenReturn(11L);
        when(results.findById(13L)).thenReturn(Optional.of(result));when(result.getId()).thenReturn(13L);when(result.getApplicationId()).thenReturn(7L);when(result.getSessionId()).thenReturn(11L);
        when(result.getStatus()).thenReturn(MaterialUploadResult.Status.INTERACTION_COMPLETED_PENDING_PROVIDER_VERIFICATION);when(result.getInteractionCount()).thenReturn(1);
        when(verifications.findById(17L)).thenReturn(Optional.of(verification));when(verification.getId()).thenReturn(17L);when(verification.getResultId()).thenReturn(13L);
        when(verification.getApplicationId()).thenReturn(7L);when(verification.getSessionId()).thenReturn(11L);when(verification.getOutcome()).thenReturn(MaterialUploadProviderVerification.Outcome.PROVIDER_STATE_INDETERMINATE);
        when(browsers.findById(19L)).thenReturn(Optional.of(browser));when(browser.getId()).thenReturn(19L);when(browser.getApplicationId()).thenReturn(7L);when(browser.getPreparationSessionId()).thenReturn(11L);when(browser.getEndedAt()).thenReturn(OffsetDateTime.now());
        when(assessments.saveAndFlush(any())).thenAnswer(inv->{var value=(MaterialVerificationRecoveryAssessment)inv.getArgument(0);ReflectionTestUtils.setField(value,"id",23L);return value;});
    }
    ReconcileRequest request(String durability,String reference){return new ReconcileRequest(11L,13L,17L,19L,durability,"SAFE_REASON",reference);}
    @Test void endedEphemeralEvidenceRequiresFreshAuthorityAndIsIdempotent(){
        var captured=new java.util.concurrent.atomic.AtomicReference<MaterialVerificationRecoveryAssessment>();
        doAnswer(inv->{var value=(MaterialVerificationRecoveryAssessment)inv.getArgument(0);ReflectionTestUtils.setField(value,"id",23L);captured.set(value);return value;}).when(assessments).saveAndFlush(any());
        var first=service.reconcile(7L,request("EPHEMERAL_BROWSER",null));
        assertThat(first.evidenceDurability()).isEqualTo("EPHEMERAL_BROWSER");assertThat(first.recoveryDisposition()).isEqualTo("FRESH_AUTHORITY_REQUIRED");
        when(assessments.findByVerification_Id(17L)).thenReturn(Optional.of(captured.get()));
        assertThat(service.reconcile(7L,request("EPHEMERAL_BROWSER",null)).assessmentId()).isEqualTo(23L);verify(assessments,times(1)).saveAndFlush(any());
    }
    @Test void durableReferenceRemainsContinuable(){assertThat(service.reconcile(7L,request("DURABLE_PROVIDER","safe-reference")).recoveryDisposition()).isEqualTo("VERIFICATION_CONTINUABLE");}
    @Test void unknownEvidenceFailsClosed(){assertThat(service.reconcile(7L,request("UNKNOWN",null)).recoveryDisposition()).isEqualTo("UNDETERMINED");}
    @Test void activeBrowserCannotBecomeFreshAuthority(){when(browser.getEndedAt()).thenReturn(null);assertThatThrownBy(()->service.reconcile(7L,request("EPHEMERAL_BROWSER",null))).hasMessageContaining("inconsistent");}
    @Test void acceptedRejectedAndCrossApplicationEvidenceAreRejected(){
        when(verification.getOutcome()).thenReturn(MaterialUploadProviderVerification.Outcome.PROVIDER_REJECTED);
        assertThatThrownBy(()->service.reconcile(7L,request("EPHEMERAL_BROWSER",null))).hasMessageContaining("Only an indeterminate");
        when(verification.getOutcome()).thenReturn(MaterialUploadProviderVerification.Outcome.PROVIDER_STATE_INDETERMINATE);when(browser.getApplicationId()).thenReturn(8L);
        assertThatThrownBy(()->service.reconcile(7L,request("UNKNOWN",null))).hasMessageContaining("lineage");
    }
}

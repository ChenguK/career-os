package com.chengukargbo.careeros.preparation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import org.junit.jupiter.api.Test;

class RequiredMaterialSatisfactionPolicyTest {
    @Test void requiredSafeIndeterminateIsProvisionalAndEvidenceStaysIndeterminate(){Fixture f=fixture();
        assertThat(RequiredMaterialSatisfactionPolicy.evaluate(true,f.result,f.verification))
            .isEqualTo(RequiredMaterialSatisfactionPolicy.State.PROVISIONALLY_SATISFIED_FOR_SUBMISSION);
        assertThat(f.verification.getOutcome()).isEqualTo(MaterialUploadProviderVerification.Outcome.PROVIDER_STATE_INDETERMINATE);}
    @Test void deterministicAcceptanceIsVerified(){Fixture f=fixture();when(f.verification.getOutcome()).thenReturn(MaterialUploadProviderVerification.Outcome.PROVIDER_ACCEPTED);
        assertThat(RequiredMaterialSatisfactionPolicy.evaluate(true,f.result,f.verification)).isEqualTo(RequiredMaterialSatisfactionPolicy.State.VERIFIED_ATTACHED);}
    @Test void optionalIndeterminateIsNotSatisfied(){Fixture f=fixture();assertThat(RequiredMaterialSatisfactionPolicy.evaluate(false,f.result,f.verification)).isEqualTo(RequiredMaterialSatisfactionPolicy.State.NOT_SATISFIED);}
    @Test void transferFailureBlocks(){Fixture f=fixture();when(f.verification.isDirectTransferSucceeded()).thenReturn(false);when(f.verification.isDirectTransferFailed()).thenReturn(true);assertBlocked(f);}
    @Test void providerErrorBlocks(){Fixture f=fixture();when(f.verification.isProviderErrorsPresent()).thenReturn(true);assertBlocked(f);}
    @Test void wrongAssociationBlocks(){Fixture f=fixture();when(f.verification.isTargetFieldCorrelated()).thenReturn(false);assertBlocked(f);}
    @Test void ambiguousControlBlocks(){Fixture f=fixture();when(f.verification.getCandidateCount()).thenReturn(2);assertBlocked(f);}
    private void assertBlocked(Fixture f){assertThat(RequiredMaterialSatisfactionPolicy.evaluate(true,f.result,f.verification)).isEqualTo(RequiredMaterialSatisfactionPolicy.State.NOT_SATISFIED);}
    private Fixture fixture(){MaterialUploadAuthorization a=mock(MaterialUploadAuthorization.class);MaterialUploadResult r=mock(MaterialUploadResult.class);MaterialUploadProviderVerification v=mock(MaterialUploadProviderVerification.class);
        when(r.getAuthorization()).thenReturn(a);when(r.getStatus()).thenReturn(MaterialUploadResult.Status.INTERACTION_COMPLETED_PENDING_PROVIDER_VERIFICATION);when(r.getInteractionCount()).thenReturn(1);
        when(r.getApplicationId()).thenReturn(9L);when(r.getSessionId()).thenReturn(8L);when(r.getSnapshotId()).thenReturn(7L);when(r.getMaterialId()).thenReturn(6L);when(r.getExternalId()).thenReturn("resume");
        when(a.getConsumedAt()).thenReturn(java.time.OffsetDateTime.now());when(a.isUploadAuthorized()).thenReturn(true);when(a.getMaximumUploadInteractions()).thenReturn(1);when(a.getApplicationId()).thenReturn(9L);when(a.getSessionId()).thenReturn(8L);when(a.getSnapshotId()).thenReturn(7L);when(a.getMaterialId()).thenReturn(6L);when(a.getExternalId()).thenReturn("resume");
        when(v.getOutcome()).thenReturn(MaterialUploadProviderVerification.Outcome.PROVIDER_STATE_INDETERMINATE);when(v.getCandidateCount()).thenReturn(1);when(v.isUploadHandleCreated()).thenReturn(true);when(v.isUploadTargetPresent()).thenReturn(true);when(v.isDirectTransferAttempted()).thenReturn(true);when(v.isDirectTransferSucceeded()).thenReturn(true);when(v.isFileAssociationRecognized()).thenReturn(true);when(v.isTargetFieldCorrelated()).thenReturn(true);when(v.getRelevantRequestCount()).thenReturn(2);when(v.getCompletedRequestCount()).thenReturn(2);return new Fixture(r,v);}
    private record Fixture(MaterialUploadResult result,MaterialUploadProviderVerification verification){}
}

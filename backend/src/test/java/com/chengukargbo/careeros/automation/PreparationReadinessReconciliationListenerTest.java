package com.chengukargbo.careeros.automation;

import static org.mockito.Mockito.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import com.chengukargbo.careeros.applications.ApplicationRepository;

class PreparationReadinessReconciliationListenerTest {
    private final ApplicationAutomationService automation = mock(ApplicationAutomationService.class);
    private final ApplicationRepository applications = mock(ApplicationRepository.class);
    private final PreparationReadinessReconciliationListener listener =
        new PreparationReadinessReconciliationListener(automation, applications);

    @Test
    void reconcilesOneApplicationThroughTheAuthoritativeAutomationService() {
        listener.reconcile(PreparationReadinessChanged.application(410L));
        verify(automation).recalculate(410L);
        verifyNoInteractions(applications);
    }

    @Test
    void reconcilesAllApplicationsDeterministicallyForSharedAuthorityChanges() {
        when(applications.findAllIds()).thenReturn(List.of(9L, 410L));
        listener.reconcile(PreparationReadinessChanged.allApplications());
        verify(automation).recalculate(9L);
        verify(automation).recalculate(410L);
    }
    @Test void durableApplicationChangesContinueOnlyTheExistingOwnerWithoutChangingConsent() {
        var continuation=mock(com.chengukargbo.careeros.batch.LocalAnswerBatchContinuationService.class);
        org.springframework.test.util.ReflectionTestUtils.setField(listener,"continuation",continuation);
        listener.continueAuthorizedWork(PreparationReadinessChanged.application(410L));
        verify(continuation).resumeForApplication(410L,List.of());
        listener.continueAuthorizedWork(PreparationReadinessChanged.allApplications());
        verifyNoMoreInteractions(continuation);
    }
    @Test void afterCommitContinuationFailureDoesNotInvalidateSavedApplicantWork() {
        var continuation=mock(com.chengukargbo.careeros.batch.LocalAnswerBatchContinuationService.class);
        org.springframework.test.util.ReflectionTestUtils.setField(listener,"continuation",continuation);
        when(continuation.resumeForApplication(410L,List.of())).thenThrow(new IllegalStateException("fixture"));
        org.assertj.core.api.Assertions.assertThatCode(()->listener.continueAuthorizedWork(PreparationReadinessChanged.application(410L))).doesNotThrowAnyException();
    }
}

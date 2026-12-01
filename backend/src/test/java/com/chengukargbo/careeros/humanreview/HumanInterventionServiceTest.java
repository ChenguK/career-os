package com.chengukargbo.careeros.humanreview;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import java.lang.reflect.Field;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.handoff.HumanActionRequest.Category;

class HumanInterventionServiceTest {
    HumanReviewTaskRepository tasks=mock(HumanReviewTaskRepository.class);SupervisedBrowserSessionRepository lifecycles=mock(SupervisedBrowserSessionRepository.class);
    HumanInterventionEventRepository events=mock(HumanInterventionEventRepository.class);OwnedSupervisedWorkerRegistry workers=mock(OwnedSupervisedWorkerRegistry.class);JdbcTemplate jdbc=mock(JdbcTemplate.class);
    HumanInterventionService service=new HumanInterventionService(tasks,lifecycles,events,workers,jdbc);
    SupervisedBrowserSession lifecycle;HumanReviewTask task;
    @BeforeEach void setup(){
        lifecycle=new SupervisedBrowserSession(7L,11L);id(lifecycle,13L);task=new HumanReviewTask(7L,null,Category.COMPLETE_HUMAN_CHALLENGE,"challenge",null,11L);id(task,17L);
        when(lifecycles.findById(13L)).thenReturn(Optional.of(lifecycle));when(tasks.findById(17L)).thenReturn(Optional.of(task));
        when(jdbc.queryForObject(contains("select exists"),eq(Boolean.class),any(Object[].class))).thenReturn(false);
    }
    @Test void observedChallengeRemainsInTheSameTaskWithoutGrantingAuthority() {
        when(workers.hasLiveWorker(7L)).thenReturn(true);
        task.establishIntervention(lifecycle,"HUMAN_CHALLENGE:CAPTCHA");
        task.interventionState(HumanReviewTask.InterventionState.HAND_BACK_REQUESTED,null);
        lifecycle.state(SupervisedBrowserSession.State.WAITING_FOR_HUMAN);
        var observation=new com.chengukargbo.careeros.preparation.ObservationDiagnosticDtos.BrowserEvidence(
            com.chengukargbo.careeros.preparation.ObservationDiagnosticDtos.BrowserCondition.VERIFICATION,java.util.List.of(),1);
        var result=service.observedBrowser(7L,17L,new HumanInterventionService.BrowserResult(lifecycle.getOpaqueId(),21L,observation));
        assertThat(result.interventionState()).isEqualTo("USER_IN_CONTROL");
        assertThat(task.getState()).isNotEqualTo(HumanReviewTask.State.RESOLVED);
    }
    @Test void browserObservationCannotClearAChallengeWithoutCurrentAuthority() {
        task.establishIntervention(lifecycle,"HUMAN_CHALLENGE:CAPTCHA");
        task.interventionState(HumanReviewTask.InterventionState.HAND_BACK_REQUESTED,null);
        lifecycle.state(SupervisedBrowserSession.State.REVALIDATING);
        var approvals=mock(com.chengukargbo.careeros.preparation.PreparationApprovalService.class);
        var approval=mock(com.chengukargbo.careeros.preparation.PreparationApprovalDtos.Response.class);
        when(approvals.status(7L)).thenReturn(approval);
        org.springframework.test.util.ReflectionTestUtils.setField(service,"browserApprovals",approvals);
        var observation=new com.chengukargbo.careeros.preparation.ObservationDiagnosticDtos.BrowserEvidence(
            com.chengukargbo.careeros.preparation.ObservationDiagnosticDtos.BrowserCondition.AVAILABLE,java.util.List.of(),0);
        assertThatThrownBy(()->service.observedBrowser(7L,17L,new HumanInterventionService.BrowserResult(lifecycle.getOpaqueId(),21L,observation)))
            .isInstanceOf(BusinessValidationException.class);
        assertThat(task.getState()).isNotEqualTo(HumanReviewTask.State.RESOLVED);
    }

    @Test void observedClearanceCompletesOnlyTheOwnedTaskUnderCurrentMatchingScope() {
        task.establishIntervention(lifecycle,"HUMAN_CHALLENGE:CAPTCHA");
        task.interventionState(HumanReviewTask.InterventionState.HAND_BACK_REQUESTED,null);
        lifecycle.state(SupervisedBrowserSession.State.REVALIDATING);
        when(workers.hasLiveWorker(7L)).thenReturn(true);
        var approvals=mock(com.chengukargbo.careeros.preparation.PreparationApprovalService.class);
        var approval=mock(com.chengukargbo.careeros.preparation.PreparationApprovalDtos.Response.class);
        when(approvals.status(7L)).thenReturn(approval);
        when(approval.approvalId()).thenReturn(19L);
        when(approval.status()).thenReturn(com.chengukargbo.careeros.preparation.PreparationApprovalDtos.Status.CURRENT);
        when(approval.integrity()).thenReturn(com.chengukargbo.careeros.preparation.PreparationApprovalDtos.Integrity.MATCHING);
        when(jdbc.queryForObject(contains("select exists"),eq(Boolean.class),any(Object[].class))).thenReturn(true);
        org.springframework.test.util.ReflectionTestUtils.setField(service,"browserApprovals",approvals);
        var observation=new com.chengukargbo.careeros.preparation.ObservationDiagnosticDtos.BrowserEvidence(
            com.chengukargbo.careeros.preparation.ObservationDiagnosticDtos.BrowserCondition.AVAILABLE,java.util.List.of(),0);
        assertThat(service.observedBrowser(7L,17L,new HumanInterventionService.BrowserResult(lifecycle.getOpaqueId(),21L,observation)).interventionState()).isEqualTo("COMPLETED");
        assertThat(task.getState()).isEqualTo(HumanReviewTask.State.RESOLVED);
    }

    @Test void requestBindsExactLifecycleAndIsIdempotent(){
        when(tasks.findBySupervisedBrowserSessionIdAndBoundaryKeyAndStateNot(13L,"CHALLENGE:PRIMARY",HumanReviewTask.State.RESOLVED)).thenReturn(Optional.empty(),Optional.of(task));
        when(tasks.saveAndFlush(any())).thenAnswer(i->{HumanReviewTask saved=i.getArgument(0);id(saved,17L);return saved;});
        HumanReviewTask created=service.request(7L,11L,13L,Category.COMPLETE_HUMAN_CHALLENGE,"challenge",null,"CHALLENGE:PRIMARY");
        assertThat(created.getSupervisedBrowserSession().getId()).isEqualTo(13L);assertThat(created.getInterventionState()).isEqualTo(HumanReviewTask.InterventionState.PENDING_USER);
        assertThat(service.request(7L,11L,13L,Category.COMPLETE_HUMAN_CHALLENGE,"challenge",null,"CHALLENGE:PRIMARY")).isSameAs(task);verify(events,times(1)).save(any());
    }
    @Test void crossApplicationLifecycleIsRejected(){assertThatThrownBy(()->service.request(8L,11L,13L,Category.COMPLETE_HUMAN_CHALLENGE,"challenge",null,"key")).isInstanceOf(BusinessValidationException.class);}
    @Test void sameLifecycleHandBackResumesAndCompletesOnlyAfterVerification(){
        task.establishIntervention(lifecycle,"key");task.interventionState(HumanReviewTask.InterventionState.USER_IN_CONTROL,null);when(workers.hasLiveWorker(7L)).thenReturn(true);lifecycle.state(SupervisedBrowserSession.State.WAITING_FOR_HUMAN);
        assertThat(service.handBack(7L,17L).interventionState()).isEqualTo("HAND_BACK_REQUESTED");assertThat(service.beginResume(7L,17L).interventionState()).isEqualTo("RESUMING");assertThat(service.complete(7L,17L).interventionState()).isEqualTo("COMPLETED");assertThat(task.getState()).isEqualTo(HumanReviewTask.State.RESOLVED);
    }
    @Test void providerVerificationCompletesHandBackWithoutAllowingLaterFailureToRewriteIt(){
        task.establishIntervention(lifecycle,"HUMAN_PROVIDER_INPUT:projects");task.interventionState(HumanReviewTask.InterventionState.HAND_BACK_REQUESTED,null);
        assertThat(service.completeAfterProviderVerification(7L,17L).interventionState()).isEqualTo("COMPLETED");
        assertThat(task.getState()).isEqualTo(HumanReviewTask.State.RESOLVED);
        lifecycle.state(SupervisedBrowserSession.State.FAILED);
        assertThatThrownBy(()->service.lifecycleLost(7L,17L,"LATER_FAILURE")).isInstanceOf(BusinessValidationException.class);
        assertThat(task.getInterventionState()).isEqualTo(HumanReviewTask.InterventionState.COMPLETED);
    }
    @Test void challengeRemainingReturnsControlWithoutCompleting(){
        task.establishIntervention(lifecycle,"key");task.interventionState(HumanReviewTask.InterventionState.HAND_BACK_REQUESTED,null);task.interventionState(HumanReviewTask.InterventionState.RESUMING,null);
        assertThat(service.challengeRemains(7L,17L).interventionState()).isEqualTo("USER_IN_CONTROL");assertThat(task.getState()).isNotEqualTo(HumanReviewTask.State.RESOLVED);
    }
    @Test void browserLossRequiresRecoveryAndDeniesResume(){
        task.establishIntervention(lifecycle,"key");task.interventionState(HumanReviewTask.InterventionState.USER_IN_CONTROL,null);lifecycle.state(SupervisedBrowserSession.State.FAILED);
        var value=service.lifecycleLost(7L,17L,null);assertThat(value.recoveryRequired()).isTrue();assertThat(value.sameBrowserResumeAvailable()).isFalse();assertThat(value.startAllowed()).isFalse();assertThat(task.getRecoveryReasonCode()).isEqualTo(HumanInterventionService.LOST_BEFORE_VERIFICATION);
        assertThatThrownBy(()->service.handBack(7L,17L)).isInstanceOf(BusinessValidationException.class);
    }
    @Test void recoveryBoundaryDoesNotStartOrCreateAuthority(){task.establishIntervention(lifecycle,"key");lifecycle.state(SupervisedBrowserSession.State.FAILED);task.interventionState(HumanReviewTask.InterventionState.RECOVERY_REQUIRED,HumanInterventionService.LOST_BEFORE_VERIFICATION);assertThat(service.recover(7L,17L).recoverEligible()).isTrue();assertThatThrownBy(()->service.start(7L,17L)).isInstanceOf(BusinessValidationException.class);verifyNoInteractions(events);}
    @Test void liveInterventionStartsAndContinuesOnlyOnOwnedWorker(){task.establishIntervention(lifecycle,"key");lifecycle.state(SupervisedBrowserSession.State.WAITING_FOR_HUMAN);when(workers.hasLiveWorker(7L)).thenReturn(true);assertThat(service.start(7L,17L).interventionState()).isEqualTo("USER_IN_CONTROL");assertThat(service.continueControl(7L,17L).continueAllowed()).isTrue();verify(events,times(1)).save(any());}
    @Test void invalidCompletedTransitionFailsClosed(){task.establishIntervention(lifecycle,"key");task.interventionState(HumanReviewTask.InterventionState.COMPLETED,null);assertThatThrownBy(()->service.presented(7L,17L)).isInstanceOf(BusinessValidationException.class);}
    @Test void reviewedHistoricalLineageReconcilesOnceWithoutClaimingCaptchaSuccess(){
        lifecycle.state(SupervisedBrowserSession.State.FAILED);when(jdbc.queryForObject(startsWith("select count"),eq(Integer.class),any(Object[].class))).thenReturn(1);
        var request=new HumanInterventionService.ReconciliationRequest(17L,13L,7L,11L,19L,23L);var result=service.reconcile(request);
        assertThat(result.changed()).isTrue();assertThat(result.decision().interventionState()).isEqualTo("RECOVERY_REQUIRED");assertThat(result.decision().challengeCompletionVerified()).isEqualTo("UNKNOWN");assertThat(task.getState()).isEqualTo(HumanReviewTask.State.PENDING);verify(events,times(2)).save(any());
        assertThat(service.reconcile(request).changed()).isFalse();verify(events,times(2)).save(any());
    }
    @Test void reconciliationRejectsMismatchedEvidence(){lifecycle.state(SupervisedBrowserSession.State.FAILED);when(jdbc.queryForObject(startsWith("select count"),eq(Integer.class),any(Object[].class))).thenReturn(0);assertThatThrownBy(()->service.reconcile(new HumanInterventionService.ReconciliationRequest(17L,13L,7L,11L,19L,23L))).isInstanceOf(BusinessValidationException.class);}
    private static void id(Object target,Long value){try{Field field=target.getClass().getDeclaredField("id");field.setAccessible(true);field.set(target,value);}catch(Exception e){throw new AssertionError(e);}}
}

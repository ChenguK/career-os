package com.chengukargbo.careeros.preparation;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.time.OffsetDateTime;import java.util.*;
import org.junit.jupiter.api.*;import org.junit.jupiter.api.extension.ExtendWith;import org.mockito.*;import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;
import com.chengukargbo.careeros.applications.*;import com.chengukargbo.careeros.applications.lock.*;
import com.chengukargbo.careeros.automation.*;import com.chengukargbo.careeros.automation.AutomationEnums.*;
import com.chengukargbo.careeros.preparation.PreparationApprovalDtos.*;import com.chengukargbo.careeros.preparation.PreparationWorkflowDtos.*;

@ExtendWith(MockitoExtension.class) @MockitoSettings(strictness=Strictness.LENIENT)
class HistoricalPreparationContinuationServiceTest {
 @Mock ApplicationRepository applications;@Mock ApplicationPreparationSessionRepository sessions;@Mock FormObservationSnapshotRepository snapshots;
 @Mock PreparationApprovalService approvalState;@Mock PreparationExecutionAuthorizationRepository authorizations;@Mock PreparationExecutionAttemptRepository attempts;
 @Mock PreparationExecutionAttemptEventRepository events;@Mock ApprovedFieldPlanRepository plans;@Mock ApprovedFieldPlanItemRepository items;
 @Mock FieldPreparationResultRepository results;@Mock ApplicationPreparationWorkflowService workflow;@Mock ApplicationLockGuard locks;
 @Mock ApplicationAutomationService automation;@Mock SubmissionAttemptResultRepository submissions;@InjectMocks HistoricalPreparationContinuationService service;
 PreparationExecutionAttempt attempt;PreparationExecutionAuthorization authorization;Application application;ApplicationPreparationSession session;
 FormObservationSnapshot snapshot;ApprovedFieldPlan plan;PreparationExecutionAttemptEvent terminal;
 static final String HASH="a".repeat(64),FINGERPRINT="b".repeat(64);
 @BeforeEach void setup(){application=mock(Application.class);session=mock(ApplicationPreparationSession.class);snapshot=mock(FormObservationSnapshot.class);plan=mock(ApprovedFieldPlan.class);
  authorization=mock(PreparationExecutionAuthorization.class);attempt=new PreparationExecutionAttempt(7L,11L,13L,17L,19L,23L,HASH,OffsetDateTime.now());ReflectionTestUtils.setField(attempt,"id",29L);
  when(applications.findById(7L)).thenReturn(Optional.of(application));when(application.getStatus()).thenReturn(ApplicationStatus.SAVED);when(locks.state(7L)).thenReturn(ApplicationLockState.NOT_SUBMITTED);
  when(automation.get(7L)).thenReturn(new AutomationDtos.Response(1L,7L,State.APPROVED_FOR_PREP,SubmissionMode.PREPARE_ONLY,AtsType.UNKNOWN,0,0,0,null,null,null,null,OffsetDateTime.now()));
  when(authorizations.findById(19L)).thenReturn(Optional.of(authorization));when(authorization.getId()).thenReturn(19L);when(authorization.getApplicationId()).thenReturn(7L);
  when(authorizations.findFirstBySessionIdAndResultOrderByOccurredAtDescIdDesc(11L,PreparationExecutionAuthorization.Result.AUTHORIZED)).thenReturn(Optional.of(authorization));
  when(attempts.findByExecutionAuthorizationId(19L)).thenReturn(Optional.of(attempt));when(attempts.findBySessionIdOrderByStartedAtDescIdDesc(11L)).thenReturn(List.of(attempt));
  when(sessions.findFirstByApplicationIdOrderByCreatedAtDescIdDesc(7L)).thenReturn(Optional.of(session));when(session.getId()).thenReturn(11L);when(session.getState()).thenReturn(PreparationEnums.SessionState.READY_FOR_REVIEW);
  when(approvalState.status(7L)).thenReturn(new Response(7L,"1",HASH,Status.EXECUTED,Integrity.MATCHING,false,17L,3,11L,13L,FINGERPRINT,HASH,"USER",OffsetDateTime.now(),null,List.of()));
  when(snapshots.findFirstByFormTargetApplicationIdOrderBySequenceNumberDesc(7L)).thenReturn(Optional.of(snapshot));when(snapshot.getId()).thenReturn(13L);when(snapshot.getSnapshotFingerprint()).thenReturn(FINGERPRINT);
  when(plans.findBySessionId(11L)).thenReturn(Optional.of(plan));when(plan.getId()).thenReturn(23L);var item=mock(ApprovedFieldPlanItem.class);var result=mock(FieldPreparationResult.class);when(result.getOutcome()).thenReturn(FieldPreparationResult.Outcome.PREPARED);when(items.findByPlanIdOrderByDisplayOrderAscIdAsc(23L)).thenReturn(List.of(item));when(results.findByPlanItemPlanIdOrderByPlanItemDisplayOrderAscIdAsc(23L)).thenReturn(List.of(result));
  when(workflow.get(7L)).thenReturn(new RunView(7L,null,null,WorkflowState.WAITING_FOR_MATERIAL,1,0,1,0,1,0,List.of(),false,false,NextAction.MATERIAL_UPLOAD_AUTHORIZATION_REQUIRED,List.of(),List.of(),List.of(),null));
  terminal=event(PreparationExecutionAttemptEvent.Type.FAILED_AFTER_MUTATION,"SUPERVISED_CONTINUATION_FAILED");var contact=event(PreparationExecutionAttemptEvent.Type.PROVIDER_CONTACT_STARTED,null);var mutation=event(PreparationExecutionAttemptEvent.Type.PROVIDER_MUTATION_STARTED,null);var completed=event(PreparationExecutionAttemptEvent.Type.FIELD_PREPARATION_COMPLETED,null);when(events.findByAttemptIdOrderByOccurredAtAscIdAsc(29L)).thenReturn(List.of(contact,mutation,completed,terminal));}
 @Test void acceptsCompletedPreparationFromTruthfullyFailedContinuation(){var value=service.evaluate(7L,19L,HistoricalPreparationContinuationService.Operation.MATERIAL);assertThat(value.eligible()).isTrue();assertThat(value.anchorMode()).isEqualTo(HistoricalPreparationContinuationService.AnchorMode.HISTORICAL_PREPARATION);assertThat(value.attemptId()).isEqualTo(29L);}
 @Test void acceptsNonterminalExecution(){var completed=event(PreparationExecutionAttemptEvent.Type.FIELD_PREPARATION_COMPLETED,null);when(events.findByAttemptIdOrderByOccurredAtAscIdAsc(29L)).thenReturn(List.of(completed));assertThat(service.evaluate(7L,19L,HistoricalPreparationContinuationService.Operation.MATERIAL).anchorMode()).isEqualTo(HistoricalPreparationContinuationService.AnchorMode.ACTIVE_EXECUTION);}
 @Test void rejectsIncompleteOrFailedFields(){when(results.findByPlanItemPlanIdOrderByPlanItemDisplayOrderAscIdAsc(23L)).thenReturn(List.of());assertThat(service.evaluate(7L,19L,HistoricalPreparationContinuationService.Operation.MATERIAL).reasonCode()).isEqualTo("FIELDS_INCOMPLETE");}
 @Test void rejectsWrongTerminalClassificationOrPrematureFailure(){var failed=event(PreparationExecutionAttemptEvent.Type.FAILED_AFTER_MUTATION,"OTHER");when(events.findByAttemptIdOrderByOccurredAtAscIdAsc(29L)).thenReturn(List.of(failed));assertThat(service.evaluate(7L,19L,HistoricalPreparationContinuationService.Operation.MATERIAL).reasonCode()).isEqualTo("HISTORICAL_EVIDENCE_INELIGIBLE");}
 @Test void rejectsLineageDriftAndSupersession(){when(snapshot.getSnapshotFingerprint()).thenReturn("c".repeat(64));assertThat(service.evaluate(7L,19L,HistoricalPreparationContinuationService.Operation.MATERIAL).reasonCode()).isEqualTo("SNAPSHOT_MISMATCH");when(snapshot.getSnapshotFingerprint()).thenReturn(FINGERPRINT);when(attempts.findBySessionIdOrderByStartedAtDescIdDesc(11L)).thenReturn(List.of(mock(PreparationExecutionAttempt.class),attempt));assertThat(service.evaluate(7L,19L,HistoricalPreparationContinuationService.Operation.MATERIAL).reasonCode()).isEqualTo("EVIDENCE_SUPERSEDED");}
 @Test void rejectsWorkflowOrSubmissionDrift(){when(workflow.get(7L)).thenReturn(new RunView(7L,null,null,WorkflowState.READY_FOR_SUBMISSION,1,1,1,0,0,0,List.of(),true,true,NextAction.SUBMISSION_AUTHORIZATION_REQUIRED,List.of(),List.of(),List.of(),null));assertThat(service.evaluate(7L,19L,HistoricalPreparationContinuationService.Operation.MATERIAL).reasonCode()).isEqualTo("WORKFLOW_MISMATCH");when(application.getStatus()).thenReturn(ApplicationStatus.APPLIED);assertThat(service.evaluate(7L,19L,HistoricalPreparationContinuationService.Operation.MATERIAL).reasonCode()).isEqualTo("APPLICATION_NOT_CONTINUABLE");}
 private PreparationExecutionAttemptEvent event(PreparationExecutionAttemptEvent.Type type,String classification){var value=mock(PreparationExecutionAttemptEvent.class);when(value.getEventType()).thenReturn(type);when(value.getSafeFailureClassification()).thenReturn(classification);return value;}
}

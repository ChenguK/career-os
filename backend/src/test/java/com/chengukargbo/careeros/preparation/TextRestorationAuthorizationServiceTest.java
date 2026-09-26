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
import com.chengukargbo.careeros.answers.AnswerType;
import com.chengukargbo.careeros.applications.*;
import com.chengukargbo.careeros.applications.lock.*;
import com.chengukargbo.careeros.automation.*;
import com.chengukargbo.careeros.automation.AutomationEnums.*;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.preparation.ManualReviewContinuationDtos.AuthorizeTextRestorationRequest;
import com.chengukargbo.careeros.preparation.PreparationEnums.SessionState;

@ExtendWith(MockitoExtension.class) @MockitoSettings(strictness=Strictness.LENIENT)
class TextRestorationAuthorizationServiceTest {
 @Mock ApplicationRepository applications;@Mock ApplicationPreparationSessionRepository sessions;
 @Mock FormObservationSnapshotRepository snapshots;@Mock PreparationApprovalRepository approvals;
 @Mock PreparationApprovalRevocationRepository revocations;@Mock ApprovedFieldPlanRepository plans;
 @Mock ApprovedFieldPlanItemRepository items;@Mock FieldPreparationResultRepository results;
 @Mock TextRestorationAuthorizationRepository authorizations;@Mock ApplicationLockGuard locks;
 @Mock ApplicationAutomationService automation;@Mock HumanApplicationAnswerCaptureRepository captures;@InjectMocks TextRestorationAuthorizationService service;
 Application app;ApplicationPreparationSession session;FormObservationSnapshot snapshot;
 PreparationApproval approval;ApprovedFieldPlan plan;List<ApprovedFieldPlanItem> fields;
 @BeforeEach void setup(){app=mock(Application.class);session=mock(ApplicationPreparationSession.class);
  snapshot=mock(FormObservationSnapshot.class);approval=mock(PreparationApproval.class);plan=mock(ApprovedFieldPlan.class);
  when(app.getStatus()).thenReturn(ApplicationStatus.SAVED);when(app.getApplicationDate()).thenReturn(null);
  when(applications.findById(9L)).thenReturn(Optional.of(app));when(locks.state(9L)).thenReturn(ApplicationLockState.NOT_SUBMITTED);
  when(automation.get(9L)).thenReturn(new AutomationDtos.Response(1L,9L,State.APPROVED_FOR_PREP,SubmissionMode.PREPARE_ONLY,AtsType.ASHBY,0,0,0,null,null,null,null,OffsetDateTime.now()));
  when(sessions.findByIdAndApplicationId(33L,9L)).thenReturn(Optional.of(session));when(sessions.findForExecution(33L,9L)).thenReturn(Optional.of(session));when(session.getId()).thenReturn(33L);when(session.getState()).thenReturn(SessionState.READY_FOR_REVIEW);
  when(approvals.findById(28L)).thenReturn(Optional.of(approval));when(approval.getId()).thenReturn(28L);when(approval.getApplication()).thenReturn(app);when(app.getId()).thenReturn(9L);when(approval.getSession()).thenReturn(session);when(approval.getSnapshot()).thenReturn(snapshot);when(approval.getSnapshotFingerprint()).thenReturn("a".repeat(64));when(approval.getVersionNumber()).thenReturn(3);when(approval.getPlanHash()).thenReturn("b".repeat(64));
  when(snapshot.getId()).thenReturn(40L);when(snapshot.getPreparationSession()).thenReturn(session);when(snapshot.getSnapshotFingerprint()).thenReturn("a".repeat(64));when(snapshots.findById(40L)).thenReturn(Optional.of(snapshot));
  when(plans.findById(15L)).thenReturn(Optional.of(plan));when(plan.getId()).thenReturn(15L);when(plan.getSession()).thenReturn(session);
  fields=List.of(field(1L,"name","full_name"),field(2L,"email","email"),field(3L,"linkedin","linkedin_url"));when(items.findByPlanIdOrderByDisplayOrderAscIdAsc(15L)).thenReturn(fields);
  var terminal=List.of(result(),result(),result());
  when(results.findByPlanItemPlanIdOrderByPlanItemDisplayOrderAscIdAsc(15L)).thenReturn(terminal);
  when(captures.findFirstByApplicationIdOrderByIdDesc(anyLong())).thenReturn(Optional.empty());
  when(authorizations.saveAndFlush(any())).thenAnswer(inv->{TextRestorationAuthorization a=inv.getArgument(0);ReflectionTestUtils.setField(a,"id",44L);return a;});}
 @Test void freezesExactlyThreeExternalIdentitiesWithRestorationOnlyPermissions(){assertCardinality(3);}
 @Test void derivesOneTwoAndMoreThanThreeFieldsFromImmutablePlan(){assertCardinality(1);assertCardinality(2);assertCardinality(4);}
 @Test void includesFrozenApplicationApprovedTextWithoutFabricatingCanonicalIdentity(){PreparationApprovalItem narrative=mock(PreparationApprovalItem.class);when(narrative.getItemKind()).thenReturn("QUESTION");when(narrative.getExternalId()).thenReturn("provider-question-1");when(narrative.getCanonicalKey()).thenReturn(null);when(narrative.getInputType()).thenReturn("TEXT");when(narrative.getAuthoritySource()).thenReturn("APPLICATION_APPROVED_ANSWER");when(narrative.getReadinessState()).thenReturn("READY");when(narrative.getApprovedValue()).thenReturn("User approved narrative");when(approval.getItems()).thenReturn(List.of(narrative));var response=service.authorize(9L,new AuthorizeTextRestorationRequest(33L,28L,15L,true));assertThat(response.expectedFieldCount()).isEqualTo(4);assertThat(response.items()).anySatisfy(item->{assertThat(item.externalId()).isEqualTo("provider-question-1");assertThat(item.canonicalKey()).isNull();assertThat(item.inputType()).isEqualTo("TEXT");});}
 @Test void preservesStructuredSingleSelectAuthorityWithoutCanonicalIdentity(){
  ApprovedFieldPlanItem select=mock(ApprovedFieldPlanItem.class);when(select.getId()).thenReturn(8L);
  when(select.getExternalId()).thenReturn("id:provider-owned-select");when(select.getCanonicalKey()).thenReturn(null);
  when(select.getAnswerType()).thenReturn(AnswerType.SINGLE_SELECT);when(select.getTextValue()).thenReturn("provider-option-identity");
  when(select.getValueSource()).thenReturn(ApprovedFieldPlan.ValueSource.PREPARATION_APPROVAL);when(select.getSourceRecordId()).thenReturn(28L);
  when(items.findByPlanIdOrderByDisplayOrderAscIdAsc(15L)).thenReturn(List.of(select));
  FieldPreparationResult prepared=result();
  when(results.findByPlanItemPlanIdOrderByPlanItemDisplayOrderAscIdAsc(15L)).thenReturn(List.of(prepared));
  var response=service.authorize(9L,new AuthorizeTextRestorationRequest(33L,28L,15L,true));
  assertThat(response.items()).singleElement().satisfies(item->{assertThat(item.externalId()).isEqualTo("id:provider-owned-select");assertThat(item.canonicalKey()).isNull();assertThat(item.inputType()).isEqualTo("SINGLE_SELECT");});
 }
 @Test void refusesEmptyRestorationPlan(){when(items.findByPlanIdOrderByDisplayOrderAscIdAsc(15L)).thenReturn(List.of());when(results.findByPlanItemPlanIdOrderByPlanItemDisplayOrderAscIdAsc(15L)).thenReturn(List.of());assertThatThrownBy(()->service.authorize(9L,new AuthorizeTextRestorationRequest(33L,28L,15L,true))).hasMessageContaining("incomplete");}
 @Test void refusesWrongSessionSnapshotApprovalAndPlan(){when(approval.getSession()).thenReturn(mock(ApplicationPreparationSession.class));assertThatThrownBy(()->service.authorize(9L,new AuthorizeTextRestorationRequest(33L,28L,15L,true))).isInstanceOf(BusinessValidationException.class);}
 @Test void refusesDuplicateExternalIdentity(){fields=List.of(field(1L,"same","one"),field(2L,"same","two"),field(3L,"three","three"));when(items.findByPlanIdOrderByDisplayOrderAscIdAsc(15L)).thenReturn(fields);assertThatThrownBy(()->service.authorize(9L,new AuthorizeTextRestorationRequest(33L,28L,15L,true))).hasMessageContaining("unauthorized restoration item");}
 @Test void refusesExpiredRevokedAndConsumedAuthorizations(){var value=created();when(authorizations.findById(44L)).thenReturn(Optional.of(value));ReflectionTestUtils.setField(value,"expiresAt",OffsetDateTime.now().minusMinutes(1));assertThatThrownBy(()->service.requireCurrent(44L)).hasMessageContaining("expired");ReflectionTestUtils.setField(value,"expiresAt",OffsetDateTime.now().plusMinutes(1));ReflectionTestUtils.setField(value,"revokedAt",OffsetDateTime.now());assertThatThrownBy(()->service.requireCurrent(44L)).hasMessageContaining("revoked");ReflectionTestUtils.setField(value,"revokedAt",null);ReflectionTestUtils.setField(value,"consumedAt",OffsetDateTime.now());assertThatThrownBy(()->service.requireCurrent(44L)).hasMessageContaining("consumed");}
 @Test void reusesCompatibleAuthorityWithSafeLifetimeWithoutIssuingDuplicate(){var existing=created();clearInvocations(authorizations,sessions);when(authorizations.findBySession_IdOrderByIssuedAtDescIdDesc(33L)).thenReturn(List.of(existing));var selected=service.authorize(9L,new AuthorizeTextRestorationRequest(33L,28L,15L,true));assertThat(selected.id()).isEqualTo(44L);verify(authorizations,never()).saveAndFlush(any());verify(sessions).findForExecution(33L,9L);}
 @Test void expiredCompatibleAuthorityProducesSameScopeSuccessorAndPreservesHistory(){var existing=created();ReflectionTestUtils.setField(existing,"expiresAt",OffsetDateTime.now().minusSeconds(1));reset(authorizations);when(authorizations.findBySession_IdOrderByIssuedAtDescIdDesc(33L)).thenReturn(List.of(existing));when(authorizations.saveAndFlush(any(TextRestorationAuthorization.class))).thenAnswer(inv->{TextRestorationAuthorization a=inv.getArgument(0);ReflectionTestUtils.setField(a,"id",45L);return a;});var selected=service.authorize(9L,new AuthorizeTextRestorationRequest(33L,28L,15L,true));assertThat(selected.id()).isEqualTo(45L);assertThat(existing.getRevokedAt()).isNull();assertThat(selected.items()).extracting(ManualReviewContinuationDtos.RestorationItem::externalId).containsExactly("name","email","linkedin");assertThat(selected.uploadAuthorized()).isFalse();assertThat(selected.contextualAnswerAuthorized()).isFalse();assertThat(selected.submissionAuthorized()).isFalse();}
 @Test void insufficientLifetimeRevokesOverlappingAuthorityBeforeIssuingSuccessor(){var existing=created();ReflectionTestUtils.setField(existing,"expiresAt",OffsetDateTime.now().plusSeconds(30));reset(authorizations);when(authorizations.findBySession_IdOrderByIssuedAtDescIdDesc(33L)).thenReturn(List.of(existing));when(authorizations.saveAndFlush(any(TextRestorationAuthorization.class))).thenAnswer(inv->{TextRestorationAuthorization a=inv.getArgument(0);if(a!=existing)ReflectionTestUtils.setField(a,"id",45L);return a;});var selected=service.authorize(9L,new AuthorizeTextRestorationRequest(33L,28L,15L,true));assertThat(selected.id()).isEqualTo(45L);assertThat(existing.getRevokedAt()).isNotNull();verify(authorizations).saveAndFlush(existing);}
 @Test void consumedOrRevokedCompatibleAuthorityRequiresFreshUserAuthority(){var existing=created();when(authorizations.findBySession_IdOrderByIssuedAtDescIdDesc(33L)).thenReturn(List.of(existing));ReflectionTestUtils.setField(existing,"consumedAt",OffsetDateTime.now());assertThatThrownBy(()->service.authorize(9L,new AuthorizeTextRestorationRequest(33L,28L,15L,true))).hasMessageContaining("fresh user authority");ReflectionTestUtils.setField(existing,"consumedAt",null);ReflectionTestUtils.setField(existing,"revokedAt",OffsetDateTime.now());assertThatThrownBy(()->service.authorize(9L,new AuthorizeTextRestorationRequest(33L,28L,15L,true))).hasMessageContaining("fresh user authority");}
 @Test void incompatibleAuthorityIsNotReused(){var existing=created();ReflectionTestUtils.setField(existing.getItems().get(0),"approvedValue","different-value");reset(authorizations);when(authorizations.findBySession_IdOrderByIssuedAtDescIdDesc(33L)).thenReturn(List.of(existing));when(authorizations.saveAndFlush(any(TextRestorationAuthorization.class))).thenAnswer(inv->{TextRestorationAuthorization a=inv.getArgument(0);ReflectionTestUtils.setField(a,"id",45L);return a;});assertThat(service.authorize(9L,new AuthorizeTextRestorationRequest(33L,28L,15L,true)).id()).isEqualTo(45L);}
 private TextRestorationAuthorization created(){service.authorize(9L,new AuthorizeTextRestorationRequest(33L,28L,15L,true));ArgumentCaptor<TextRestorationAuthorization> capture=ArgumentCaptor.forClass(TextRestorationAuthorization.class);verify(authorizations).saveAndFlush(capture.capture());return capture.getValue();}
 private void assertCardinality(int count){reset(authorizations);var planned=new java.util.ArrayList<ApprovedFieldPlanItem>();var terminal=new java.util.ArrayList<FieldPreparationResult>();for(int i=0;i<count;i++){var item=field((long)i+1,"field-"+i,"key-"+i);planned.add(item);var result=mock(FieldPreparationResult.class);when(result.getOutcome()).thenReturn(FieldPreparationResult.Outcome.PREPARED);terminal.add(result);}when(items.findByPlanIdOrderByDisplayOrderAscIdAsc(15L)).thenReturn(planned);when(results.findByPlanItemPlanIdOrderByPlanItemDisplayOrderAscIdAsc(15L)).thenReturn(terminal);when(authorizations.saveAndFlush(any())).thenAnswer(inv->{TextRestorationAuthorization a=inv.getArgument(0);ReflectionTestUtils.setField(a,"id",44L);return a;});var response=service.authorize(9L,new AuthorizeTextRestorationRequest(33L,28L,15L,true));assertThat(response.expectedFieldCount()).isEqualTo(count);assertThat(response.items()).hasSize(count);assertThat(response.refillAuthorized()).isTrue();assertThat(response.uploadAuthorized()).isFalse();assertThat(response.contextualAnswerAuthorized()).isFalse();assertThat(response.submissionAuthorized()).isFalse();assertThat(response.toString()).doesNotContain("approved-");}
 private ApprovedFieldPlanItem field(Long id,String external,String key){ApprovedFieldPlanItem value=mock(ApprovedFieldPlanItem.class);when(value.getId()).thenReturn(id);when(value.getExternalId()).thenReturn(external);when(value.getCanonicalKey()).thenReturn(key);when(value.getAnswerType()).thenReturn(AnswerType.TEXT);when(value.getTextValue()).thenReturn("approved-"+key);when(value.getValueSource()).thenReturn(ApprovedFieldPlan.ValueSource.PREPARATION_APPROVAL);when(value.getSourceRecordId()).thenReturn(28L);return value;}
 private FieldPreparationResult result(){FieldPreparationResult result=mock(FieldPreparationResult.class);when(result.getOutcome()).thenReturn(FieldPreparationResult.Outcome.PREPARED);return result;}
}

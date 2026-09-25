package com.chengukargbo.careeros.preparation;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import java.lang.reflect.Field;
import java.time.OffsetDateTime;
import java.util.*;
import org.junit.jupiter.api.*;
import com.chengukargbo.careeros.answers.AnswerType;
import com.chengukargbo.careeros.applications.*;
import com.chengukargbo.careeros.applications.lock.*;
import com.chengukargbo.careeros.automation.*;
import com.chengukargbo.careeros.automation.AutomationEnums.*;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.preparation.FieldPreparationResult.Outcome;
import com.chengukargbo.careeros.preparation.PreparationEnums.*;

class PreparationCompletionServiceTest {
    private final ApplicationPreparationSessionRepository sessions=mock(ApplicationPreparationSessionRepository.class);
    private final ApprovedFieldPlanRepository plans=mock(ApprovedFieldPlanRepository.class);private final ApprovedFieldPlanItemRepository items=mock(ApprovedFieldPlanItemRepository.class);
    private final FieldPreparationResultRepository results=mock(FieldPreparationResultRepository.class);private final PreparationApprovalRepository approvals=mock(PreparationApprovalRepository.class);
    private final PreparationExecutionAuthorizationRepository authorizations=mock(PreparationExecutionAuthorizationRepository.class);private final PreparationSessionEventRepository events=mock(PreparationSessionEventRepository.class);
    private final ApplicationLockGuard locks=mock(ApplicationLockGuard.class);private final ApplicationAutomationService automation=mock(ApplicationAutomationService.class);
    private PreparationCompletionService service;private ApplicationPreparationSession session;private PreparationApproval approval;private ApprovedFieldPlan plan;private ApprovedFieldPlanItem field;private PreparationExecutionAuthorization authorization;private FieldPreparationResult prepared;private final String hash="a".repeat(64);

    @BeforeEach void setup(){
        Application application=mock(Application.class);when(application.getId()).thenReturn(12L);when(application.getStatus()).thenReturn(ApplicationStatus.SAVED);
        session=new ApplicationPreparationSession(application,new ApplicationFormTarget(application,"https://example.test/form"),null);setId(session,7L);session.beginOpening();session.beginCollectingQuestions();session.waitForUser("b".repeat(64));session.resume();
        FormObservationSnapshot snapshot=mock(FormObservationSnapshot.class);when(snapshot.getId()).thenReturn(8L);when(snapshot.getSnapshotFingerprint()).thenReturn("b".repeat(64));
        approval=new PreparationApproval(application,session,snapshot,"1",hash,3);setId(approval,9L);
        approval.add(new PreparationApprovalItem(approval,new PreparationApprovalService.FrozenItem("QUESTION","name",true,"TEXT","CONFIRMED","full_name","APPLICATION_APPROVED_ANSWER","READY",false,"sanitized",null,null,null,null,null),0));
        approval.add(new PreparationApprovalItem(approval,new PreparationApprovalService.FrozenItem("QUESTION","optional",false,"BOOLEAN","INTENTIONALLY_UNMAPPED",null,"NO_TRUSTED_ANSWER","INTENTIONALLY_UNMAPPED",false,null,null,null,null,null,null),1));
        approval.add(new PreparationApprovalItem(approval,new PreparationApprovalService.FrozenItem("UPLOAD","resume",true,"UPLOAD_RESUME",null,null,"APPLICATION_SELECTION","READY",false,null,2L,"RESUME","opaque",100L,OffsetDateTime.now()),2));
        plan=new ApprovedFieldPlan(session);setId(plan,10L);plan.add("name","full_name",AnswerType.TEXT,"sanitized",null,null,ApprovedFieldPlan.ValueSource.PREPARATION_APPROVAL,9L,approval.getApprovedAt());field=plan.getItems().getFirst();setId(field,11L);
        prepared=new FieldPreparationResult(field,Outcome.PREPARED,null,OffsetDateTime.now());setId(prepared,12L);
        authorization=new PreparationExecutionAuthorization(12L,7L,9L,9L,hash,PreparationExecutionAuthorization.Result.AUTHORIZED,null);setId(authorization,13L);
        when(sessions.findForExecution(7L,12L)).thenReturn(Optional.of(session));when(sessions.findByIdAndApplicationId(7L,12L)).thenReturn(Optional.of(session));when(plans.findById(10L)).thenReturn(Optional.of(plan));when(plans.findBySessionId(7L)).thenReturn(Optional.of(plan));when(items.findByPlanIdOrderByDisplayOrderAscIdAsc(10L)).thenReturn(plan.getItems());when(results.findByPlanItemPlanIdOrderByPlanItemDisplayOrderAscIdAsc(10L)).thenReturn(List.of(prepared));when(approvals.findById(9L)).thenReturn(Optional.of(approval));when(authorizations.findById(13L)).thenReturn(Optional.of(authorization));when(authorizations.findFirstBySessionIdAndResultOrderByOccurredAtDescIdDesc(7L,PreparationExecutionAuthorization.Result.AUTHORIZED)).thenReturn(Optional.of(authorization));when(locks.state(12L)).thenReturn(ApplicationLockState.NOT_SUBMITTED);when(automation.get(12L)).thenReturn(permission(SubmissionMode.PREPARE_ONLY,State.APPROVED_FOR_PREP));when(sessions.saveAndFlush(any())).thenAnswer(i->i.getArgument(0));when(events.save(any())).thenAnswer(i->i.getArgument(0));
        service=new PreparationCompletionService(sessions,plans,items,results,approvals,authorizations,events,locks,automation);
    }

    @Test void eligibilityIsReadOnlyAndUsesCompletionInvariants(){var response=service.eligibility(12L,7L);assertThat(response.eligible()).isTrue();assertThat(response.alreadyCompleted()).isFalse();assertThat(response.plannedCount()).isEqualTo(1);assertThat(response.preparedCount()).isEqualTo(1);assertThat(response.failedCount()).isZero();assertThat(response.skippedCount()).isZero();assertThat(response.intentionallyUnmappedCount()).isEqualTo(1);assertThat(response.materialCount()).isEqualTo(1);assertThat(session.getState()).isEqualTo(SessionState.PREPARING_FIELDS);verify(sessions,never()).saveAndFlush(any());verify(events,never()).save(any());verify(automation,never()).reviewPackageReady(any());}
    @Test void countsAllThirteenApprovedExecutableItemsIncludingFiveWithoutCanonicalKeys(){
        for(int index=1;index<13;index++){
            String external="provider-field-"+index;
            String canonical=index<8?"canonical-"+index:null;
            approval.add(new PreparationApprovalItem(approval,new PreparationApprovalService.FrozenItem(
                "QUESTION",external,true,"TEXT","CONFIRMED",canonical,"APPLICATION_APPROVED_ANSWER",
                "READY",false,"approved-"+index,null,null,null,null,null),index+2));
            plan.add(external,canonical,AnswerType.TEXT,"approved-"+index,null,null,
                ApprovedFieldPlan.ValueSource.PREPARATION_APPROVAL,9L,approval.getApprovedAt());
            setId(plan.getItems().getLast(),20L+index);
        }
        List<FieldPreparationResult> allResults=new ArrayList<>();
        for(ApprovedFieldPlanItem item:plan.getItems())allResults.add(new FieldPreparationResult(item,Outcome.PREPARED,null,OffsetDateTime.now()));
        when(items.findByPlanIdOrderByDisplayOrderAscIdAsc(10L)).thenReturn(plan.getItems());
        when(results.findByPlanItemPlanIdOrderByPlanItemDisplayOrderAscIdAsc(10L)).thenReturn(allResults);
        var eligibility=service.eligibility(12L,7L);
        assertThat(eligibility.eligible()).isTrue();
        assertThat(eligibility.plannedCount()).isEqualTo(13);
        assertThat(eligibility.preparedCount()).isEqualTo(13);
        var response=service.complete(12L,7L,10L,copy(9L,13L,10L,hash,13,false,"PREPARE_ONLY"));
        assertThat(response.plannedCount()).isEqualTo(13);
        assertThat(response.preparedCount()).isEqualTo(13);
    }
    @Test void eligibilityExplainsFailedSkippedMissingAndDuplicateResults(){when(results.findByPlanItemPlanIdOrderByPlanItemDisplayOrderAscIdAsc(10L)).thenReturn(List.of());assertIneligible("exactly one");when(results.findByPlanItemPlanIdOrderByPlanItemDisplayOrderAscIdAsc(10L)).thenReturn(List.of(new FieldPreparationResult(field,Outcome.FAILED,"safe",null)));assertIneligible("must be PREPARED");when(results.findByPlanItemPlanIdOrderByPlanItemDisplayOrderAscIdAsc(10L)).thenReturn(List.of(new FieldPreparationResult(field,Outcome.SKIPPED,"safe",null)));assertIneligible("must be PREPARED");when(results.findByPlanItemPlanIdOrderByPlanItemDisplayOrderAscIdAsc(10L)).thenReturn(List.of(prepared,prepared));assertIneligible("duplicate");}
    @Test void completesPreparedPlanWithoutChangingAutomationAndIsIdempotent(){var response=service.complete(12L,7L,10L,request());assertThat(response.state()).isEqualTo("READY_FOR_REVIEW");assertThat(response.preparedCount()).isEqualTo(1);assertThat(response.intentionallyUnmappedCount()).isEqualTo(1);assertThat(response.materials()).singleElement().extracting(PreparationCompletionDtos.Material::materialType).isEqualTo("RESUME");service.complete(12L,7L,10L,request());verify(events,times(1)).save(argThat(e->e.getEventType()==EventType.FIELD_PREPARATION_READY_FOR_REVIEW));verify(automation,never()).reviewPackageReady(any());}
    @Test void refusesMissingFailedSkippedAndDuplicateResults(){when(results.findByPlanItemPlanIdOrderByPlanItemDisplayOrderAscIdAsc(10L)).thenReturn(List.of());fails(request(),"exactly one");when(results.findByPlanItemPlanIdOrderByPlanItemDisplayOrderAscIdAsc(10L)).thenReturn(List.of(new FieldPreparationResult(field,Outcome.FAILED,"safe",null)));fails(request(),"must be PREPARED");when(results.findByPlanItemPlanIdOrderByPlanItemDisplayOrderAscIdAsc(10L)).thenReturn(List.of(new FieldPreparationResult(field,Outcome.SKIPPED,"safe",null)));fails(request(),"must be PREPARED");when(results.findByPlanItemPlanIdOrderByPlanItemDisplayOrderAscIdAsc(10L)).thenReturn(List.of(prepared,prepared));fails(request(),"duplicate");}
    @Test void refusesWrongImmutableIdentitiesAndHash(){fails(new PreparationCompletionDtos.CompleteRequest(8L,9L,13L,10L,hash,1,false,"PREPARE_ONLY"),"identity");fails(copy(99L,13L,10L,hash,1,false,"PREPARE_ONLY"),"authorization");fails(copy(9L,99L,10L,hash,1,false,"PREPARE_ONLY"),"not found");fails(copy(9L,13L,99L,hash,1,false,"PREPARE_ONLY"),"identity");fails(copy(9L,13L,10L,"c".repeat(64),1,false,"PREPARE_ONLY"),"authorization");}
    @Test void refusesCountLeakageUploadSubmissionAndLock(){fails(copy(9L,13L,10L,hash,2,false,"PREPARE_ONLY"),"count");fails(copy(9L,13L,10L,hash,1,true,"PREPARE_ONLY"),"upload");fails(copy(9L,13L,10L,hash,1,false,"REQUIRE_REVIEW_BEFORE_SUBMIT"),"PREPARE_ONLY");when(locks.state(12L)).thenReturn(ApplicationLockState.SUBMITTED);fails(request(),"NOT_SUBMITTED");}
    @Test void refusesIntentionalOrMaterialItemsEnteringExecutablePlan(){ApprovedFieldPlan leaked=new ApprovedFieldPlan(session);setId(leaked,10L);leaked.add("optional","context",AnswerType.BOOLEAN,null,false,null,ApprovedFieldPlan.ValueSource.PREPARATION_APPROVAL,9L,approval.getApprovedAt());setId(leaked.getItems().getFirst(),21L);when(plans.findById(10L)).thenReturn(Optional.of(leaked));when(items.findByPlanIdOrderByDisplayOrderAscIdAsc(10L)).thenReturn(leaked.getItems());fails(request(),"unauthorized");leaked=new ApprovedFieldPlan(session);setId(leaked,10L);leaked.add("resume","resume",AnswerType.TEXT,"metadata",null,null,ApprovedFieldPlan.ValueSource.PREPARATION_APPROVAL,9L,approval.getApprovedAt());setId(leaked.getItems().getFirst(),22L);when(plans.findById(10L)).thenReturn(Optional.of(leaked));when(items.findByPlanIdOrderByDisplayOrderAscIdAsc(10L)).thenReturn(leaked.getItems());fails(request(),"unauthorized");}

    private PreparationCompletionDtos.CompleteRequest request(){return copy(9L,13L,10L,hash,1,false,"PREPARE_ONLY");}
    private PreparationCompletionDtos.CompleteRequest copy(Long approvalId,Long authId,Long planId,String value,int count,boolean upload,String mode){return new PreparationCompletionDtos.CompleteRequest(7L,approvalId,authId,planId,value,count,upload,mode);}
    private void fails(PreparationCompletionDtos.CompleteRequest request,String text){assertThatThrownBy(()->service.complete(12L,7L,10L,request)).isInstanceOf(BusinessValidationException.class).hasMessageContaining(text);assertThat(session.getState()).isEqualTo(SessionState.PREPARING_FIELDS);}
    private void assertIneligible(String text){var value=service.eligibility(12L,7L);assertThat(value.eligible()).isFalse();assertThat(value.reason()).contains(text);assertThat(session.getState()).isEqualTo(SessionState.PREPARING_FIELDS);verify(events,never()).save(any());}
    private AutomationDtos.Response permission(SubmissionMode mode,State state){return new AutomationDtos.Response(1L,12L,state,mode,AtsType.ASHBY,0,0,0,null,null,null,null,OffsetDateTime.now());}
    private static void setId(Object target,Long id){try{Field value=target.getClass().getDeclaredField("id");value.setAccessible(true);value.set(target,id);}catch(ReflectiveOperationException e){throw new AssertionError(e);}}
}

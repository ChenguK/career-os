package com.chengukargbo.careeros.preparation;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.chengukargbo.careeros.answers.*;
import com.chengukargbo.careeros.answers.dto.ApprovedAnswerResponse;
import com.chengukargbo.careeros.applications.Application;
import com.chengukargbo.careeros.jobs.RemoteType;
import com.chengukargbo.careeros.preparation.FieldPreparationDtos.*;
import com.chengukargbo.careeros.preparation.FieldPreparationResult.Outcome;
import com.chengukargbo.careeros.preparation.PreparationEnums.*;
import com.chengukargbo.careeros.profile.*;

class ApprovedFieldPlanServiceTest {
    private final ApplicationPreparationSessionRepository sessions=mock(ApplicationPreparationSessionRepository.class);
    private final ApprovedFieldPlanRepository plans=mock(ApprovedFieldPlanRepository.class);
    private final ApprovedFieldPlanItemRepository items=mock(ApprovedFieldPlanItemRepository.class);
    private final FieldPreparationResultRepository results=mock(FieldPreparationResultRepository.class);
    private final PreparationSessionEventRepository events=mock(PreparationSessionEventRepository.class);
    private final ApplicantProfileRepository profiles=mock(ApplicantProfileRepository.class);
    private final ApprovedAnswerService answers=mock(ApprovedAnswerService.class);
    private ApprovedFieldPlanService service;
    private ApplicationPreparationSession session;

    @BeforeEach void setup() {
        service=new ApprovedFieldPlanService(sessions,plans,items,results,events);
        Application app=mock(Application.class); when(app.getId()).thenReturn(12L);
        session=new ApplicationPreparationSession(app,new ApplicationFormTarget(app,"https://jobs.ashbyhq.com/acme/1"),null);
        session.beginOpening(); session.beginCollectingQuestions(); session.waitForUser(null); session.resume();
        setId(session,7L);
        when(sessions.findByIdAndApplicationId(7L,12L)).thenReturn(Optional.of(session));
        when(plans.saveAndFlush(any())).thenAnswer(invocation->{ApprovedFieldPlan p=invocation.getArgument(0);setId(p,9L);long id=20;for(var i:p.getItems())setId(i,id++);return p;});
        when(sessions.saveAndFlush(any())).thenAnswer(i->i.getArgument(0));
        when(events.save(any())).thenAnswer(i->i.getArgument(0));
    }

    @Test void createsPlanOnlyFromFrozenApprovalItems() {
        FormObservationSnapshot snapshot=mock(FormObservationSnapshot.class);
        PreparationApproval approval=new PreparationApproval(session.getApplication(),session,snapshot,"1","a".repeat(64),1);setId(approval,4L);
        approval.add(new PreparationApprovalItem(approval,new PreparationApprovalService.FrozenItem(
            "QUESTION","name",true,"TEXT","CONFIRMED","full_name","DERIVED_VERIFIED_VALUE",
            "READY",false,"Ada Lovelace",null,null,null,null,null),0));
        approval.add(new PreparationApprovalItem(approval,new PreparationApprovalService.FrozenItem(
            "QUESTION","optional",false,"BOOLEAN","INTENTIONALLY_UNMAPPED",null,"NO_TRUSTED_ANSWER",
            "INTENTIONALLY_UNMAPPED",false,null,null,null,null,null,null),1));
        approval.add(new PreparationApprovalItem(approval,new PreparationApprovalService.FrozenItem(
            "UPLOAD","resume",true,"FILE",null,null,"CAREER_MATERIAL",
            "READY",false,null,8L,"RESUME","materials/resume.pdf",1200L,OffsetDateTime.now()),2));
        PlanResponse plan=service.createFromApproval(12L,7L,approval);
        assertEquals(1,plan.fields().size());assertEquals("full_name",plan.fields().getFirst().canonicalKey());
        assertEquals("name",plan.fields().getFirst().externalId());
        assertEquals(AnswerType.TEXT,plan.fields().getFirst().answerType());
        assertEquals("Ada Lovelace",plan.fields().getFirst().textValue());
        assertEquals(ApprovedFieldPlan.ValueSource.PREPARATION_APPROVAL,plan.fields().getFirst().source());
        verifyNoInteractions(profiles,answers);
        verify(events).save(argThat(e->e.getEventType()==EventType.FIELD_PLAN_CREATED));
    }

    @Test void rejectsLegacyMutableFieldPlanConstruction() {
        assertThrows(com.chengukargbo.careeros.common.exception.BusinessValidationException.class,
            ()->service.create(12L,7L));
        verifyNoInteractions(profiles,answers);
    }

    @Test void freezesApplicationApprovedTextWithProviderIdentityAndNoCanonicalKey() {
        PreparationApproval approval=approvalWith(new PreparationApprovalService.FrozenItem(
            "QUESTION","provider-question-1",true,"TEXT","UNCONFIRMED",null,
            "APPLICATION_APPROVED_ANSWER","READY",false,"User approved narrative",
            null,null,null,null,null));

        PlanResponse plan=service.createFromApproval(12L,7L,approval);

        assertEquals(1,plan.fields().size());
        assertEquals("provider-question-1",plan.fields().getFirst().externalId());
        assertNull(plan.fields().getFirst().canonicalKey());
        assertEquals("User approved narrative",plan.fields().getFirst().textValue());
    }

    @Test void preservesStructuredSingleSelectTypeAndProviderOptionAuthority() {
        String selection="{\"externalOptionId\":\"opaque-choice\",\"value\":\"provider-value\"}";
        PreparationApproval approval=approvalWith(new PreparationApprovalService.FrozenItem(
            "QUESTION","provider-select",true,"SINGLE_SELECT","UNCONFIRMED",null,
            "APPLICATION_APPROVED_ANSWER","READY",false,selection,null,null,null,null,null));
        PlanResponse plan=service.createFromApproval(12L,7L,approval);
        assertEquals(AnswerType.SINGLE_SELECT,plan.fields().getFirst().answerType());
        assertEquals(selection,plan.fields().getFirst().textValue());
    }

    @Test void rejectsMissingFrozenExternalIdentityWithoutCreatingPlan() {
        PreparationApproval approval=approvalWith(
            frozen(null,"full_name","Ada Lovelace"));
        var failure=assertThrows(PreparationApprovalService.ExecutionGateException.class,
            ()->service.createFromApproval(12L,7L,approval));
        assertEquals("APPROVED_FIELD_EXTERNAL_ID_MISSING",failure.reason());
        verify(plans,never()).saveAndFlush(any());
    }

    @Test void rejectsDuplicateFrozenExternalIdentityWithoutChoosingOne() {
        PreparationApproval approval=approvalWith(
            frozen("duplicate-id","full_name","Ada Lovelace"),
            frozen("duplicate-id","email","ada@example.test"));
        var failure=assertThrows(PreparationApprovalService.ExecutionGateException.class,
            ()->service.createFromApproval(12L,7L,approval));
        assertEquals("DUPLICATE_APPROVED_FIELD_EXTERNAL_ID",failure.reason());
        verify(plans,never()).saveAndFlush(any());
    }

    @Test void persistsPreparedSkippedAndFailureAuditAndFailsSession() {
        ApprovedFieldPlan plan=new ApprovedFieldPlan(session); setId(plan,9L);
        plan.add(null,"first_name",AnswerType.TEXT,"Ada",null,null,ApprovedFieldPlan.ValueSource.APPLICANT_PROFILE,3L,OffsetDateTime.now());
        plan.add(null,"email",AnswerType.TEXT,"ada@example.com",null,null,ApprovedFieldPlan.ValueSource.APPLICANT_PROFILE,3L,OffsetDateTime.now());
        plan.add(null,"years_experience",AnswerType.TEXT,"8",null,null,ApprovedFieldPlan.ValueSource.APPROVED_ANSWER,5L,OffsetDateTime.now());
        long id=20;for(var i:plan.getItems())setId(i,id++);
        when(plans.findBySessionId(7L)).thenReturn(Optional.of(plan));
        when(items.findByPlanIdOrderByDisplayOrderAscIdAsc(9L)).thenReturn(plan.getItems());
        OffsetDateTime preparedAt=OffsetDateTime.now();

        ResultsResponse response=service.record(12L,7L,new ResultsRequest(List.of(
            new ResultInput(20L,Outcome.PREPARED,null,preparedAt),
            new ResultInput(21L,Outcome.SKIPPED,"Field was not present",null),
            new ResultInput(22L,Outcome.FAILED,"Field rejected the value",null)
        )));

        assertEquals(1,response.preparedCount()); assertEquals(1,response.skippedCount()); assertEquals(1,response.failedCount());
        assertEquals(SessionState.FAILED,session.getState()); verify(results,times(3)).save(any());
        verify(results).save(argThat(r->r.getOutcome()==Outcome.PREPARED&&preparedAt.equals(r.getPreparedAt())));
        verify(events).save(argThat(e->e.getEventType()==EventType.FIELD_PREPARATION_FAILED));
    }

    private ApplicantProfile profile(){return new ApplicantProfile("Ada","Lovelace",null,"ada@example.com",null,"London",null,"UK",null,null,"https://github.com/ada",null,"resume-v1",RemoteType.REMOTE,new BigDecimal("100000"),"USD",true,null);}
    private ApprovedAnswerResponse answer(Long id,String key,boolean effective,String value){return new ApprovedAnswerResponse(id,key,key,AnswerType.TEXT,value,null,null,AnswerClassification.VERIFIED_REUSABLE,true,effective,OffsetDateTime.now(),null,AnswerSource.MANUAL,null,true,effective,value,null,null,null,null,OffsetDateTime.now(),OffsetDateTime.now());}
    private PreparationApproval approvalWith(PreparationApprovalService.FrozenItem... frozenItems){
        FormObservationSnapshot snapshot=mock(FormObservationSnapshot.class);
        PreparationApproval approval=new PreparationApproval(session.getApplication(),session,snapshot,"1","a".repeat(64),1);
        setId(approval,4L);int order=0;
        for(var frozen:frozenItems)approval.add(new PreparationApprovalItem(approval,frozen,order++));
        return approval;
    }
    private PreparationApprovalService.FrozenItem frozen(String externalId,String canonicalKey,String value){
        return new PreparationApprovalService.FrozenItem("QUESTION",externalId,true,"TEXT","CONFIRMED",
            canonicalKey,"DERIVED_VERIFIED_VALUE","READY",false,value,null,null,null,null,null);
    }
    private static void setId(Object target,Long id){try{Field field=target.getClass().getDeclaredField("id");field.setAccessible(true);field.set(target,id);}catch(ReflectiveOperationException e){throw new AssertionError(e);}}
}

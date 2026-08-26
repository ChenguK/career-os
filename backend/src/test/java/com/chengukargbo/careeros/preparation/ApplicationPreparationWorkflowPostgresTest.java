package com.chengukargbo.careeros.preparation;

import static com.chengukargbo.careeros.preparation.AtsPreparationPlanDtos.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import java.util.List;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;
import com.chengukargbo.careeros.preparation.QuestionMappingEnums.MappingState;

@SpringBootTest @Transactional
class ApplicationPreparationWorkflowPostgresTest {
    @Autowired JdbcTemplate jdbc;@Autowired ApplicationPreparationWorkflowService service;@Autowired EntityManager entityManager;
    @MockitoBean AtsPreparationPlanService plans;

    @Test void humanResponseSurvivesReloadRequiresWrittenApprovalAndFailsClosedOnLineageDrift(){Fixture f=fixture();
        when(plans.get(f.application())).thenReturn(plan(f));
        var initial=service.get(f.application());assertThat(initial.state()).isEqualTo(PreparationWorkflowDtos.WorkflowState.WAITING_FOR_USER_INPUT);
        assertThat(initial.humanRequests()).singleElement().satisfies(r->{assertThat(r.requirementId()).isEqualTo("essay-control");assertThat(r.question()).doesNotContain("snapshot");});
        var saved=service.save(f.application(),new PreparationWorkflowDtos.SaveResponseRequest("essay-control","Sanitized reviewed response",PreparationHumanResponse.Scope.APPLICATION_ONLY,true));
        assertThat(saved.responses()).singleElement().satisfies(r->assertThat(r.status()).isEqualTo("DRAFT"));
        assertThat(saved.state()).isEqualTo(PreparationWorkflowDtos.WorkflowState.WAITING_FOR_USER_INPUT);
        entityManager.flush();entityManager.clear();
        var reconstructed=service.get(f.application());assertThat(reconstructed.responses()).singleElement().satisfies(r->assertThat(r.status()).isEqualTo("DRAFT"));
        var changed=plan(f);var changedItem=new Item(ItemKind.QUESTION,"essay-control","Why are you interested in this role?",false,"TEXT",null,MappingState.UNCONFIRMED,"NO_TRUSTED_ANSWER",ItemStatus.NEEDS_ANSWER,false,null,null,null,"A written response requires review",0);when(plans.get(f.application())).thenReturn(new Response(f.application(),f.snapshot(),"a".repeat(64),List.of(changedItem),changed.summary()));
        assertThat(service.resume(f.application()).state()).isEqualTo(PreparationWorkflowDtos.WorkflowState.PREPARATION_STALE);when(plans.get(f.application())).thenReturn(plan(f));
        Long response=reconstructed.responses().getFirst().id();var approved=service.approve(f.application(),response);
        assertThat(approved.responses().getFirst().status()).isEqualTo("APPROVED");assertThat(approved.state()).isEqualTo(PreparationWorkflowDtos.WorkflowState.READY_FOR_REVIEW);
        assertThat(jdbc.queryForObject("select approved_answer from application_questions where application_id=? and external_question_key='essay-control'",String.class,f.application())).isEqualTo("Sanitized reviewed response");
        assertThat(jdbc.queryForObject("select count(*) from submission_authorizations where application_id=?",Integer.class,f.application())).isZero();
        var revoked=service.revoke(f.application(),response);assertThat(revoked.state()).isEqualTo(PreparationWorkflowDtos.WorkflowState.WAITING_FOR_USER_INPUT);
        assertThat(jdbc.queryForObject("select status from preparation_human_responses where id=?",String.class,response)).isEqualTo("REVOKED");
        assertThat(jdbc.queryForObject("select approved_answer is null from application_questions where application_id=? and external_question_key='essay-control'",Boolean.class,f.application())).isTrue();
        jdbc.update("update form_observation_snapshots set snapshot_fingerprint=repeat('c',64) where id=?",f.snapshot());entityManager.clear();
        assertThat(service.resume(f.application()).state()).isEqualTo(PreparationWorkflowDtos.WorkflowState.PREPARATION_STALE);
        assertThat(jdbc.queryForObject("select count(*) from preparation_human_responses where application_id=?",Integer.class,f.application())).isEqualTo(1);
    }
    @Test void reusableAnswerRequiresExplicitReusableScopeAndCreatesApprovedAnswer(){Fixture f=fixture();String key="fixture_preference_"+f.application();var item=new Item(ItemKind.QUESTION,"essay-control","Sanitized reusable preference",true,"TEXT",key,MappingState.CONFIRMED,"NO_TRUSTED_ANSWER",ItemStatus.BLOCKED_AUTHORITY,true,null,null,null,"Approved reusable value required",0);when(plans.get(f.application())).thenReturn(new Response(f.application(),f.snapshot(),"a".repeat(64),List.of(item),new Summary(1,1,0,0,1,0,0,false,List.of())));jdbc.update("update application_questions set canonical_question_key=?,classification='VERIFIED_REUSABLE' where application_id=?",key,f.application());var saved=service.save(f.application(),new PreparationWorkflowDtos.SaveResponseRequest("essay-control","Sanitized preference",PreparationHumanResponse.Scope.REUSABLE_WITH_EXPLICIT_APPROVAL,true));assertThat(saved.responses()).singleElement().satisfies(r->{assertThat(r.answerScope()).isEqualTo("REUSABLE_WITH_EXPLICIT_APPROVAL");assertThat(r.status()).isEqualTo("APPROVED");});assertThat(jdbc.queryForObject("select user_approved and reusable from approved_answers where canonical_key=?",Boolean.class,key)).isTrue();}

    private Response plan(Fixture f){var item=new Item(ItemKind.QUESTION,"essay-control","Why are you interested in this role?",true,"TEXT",null,MappingState.UNCONFIRMED,"NO_TRUSTED_ANSWER",ItemStatus.NEEDS_ANSWER,true,null,null,null,"A written response requires review",0);return new Response(f.application(),f.snapshot(),"a".repeat(64),List.of(item),new Summary(1,1,0,0,1,0,0,false,List.of("Written response required")));}
    private Fixture fixture(){Long job=jdbc.queryForObject("insert into job_opportunities(position_title,remote_type,salary_currency,priority,created_at,updated_at) values('Workflow fixture','REMOTE','USD',3,now(),now()) returning id",Long.class);Long app=jdbc.queryForObject("insert into applications(job_opportunity_id,status,cover_letter_needed,created_at,updated_at) values(?,'SAVED',false,now(),now()) returning id",Long.class,job);jdbc.update("insert into application_automation(application_id,state,submission_mode,ats_type,approved_for_prep_at,created_at,updated_at) values(?,'APPROVED_FOR_PREP','PREPARE_ONLY','UNKNOWN',now(),now(),now())",app);Long target=jdbc.queryForObject("insert into application_form_targets(application_id,normalized_form_url,identity_source,last_confirmed_at,created_at,updated_at) values(?,'https://example.test/workflow','USER',now(),now(),now()) returning id",Long.class,app);Long session=jdbc.queryForObject("insert into application_preparation_sessions(application_id,form_target_id,state,started_at,last_progress_at,current_page,checkpoint,checkpoint_snapshot_hash,resume_state,paused_at,created_at,updated_at) values(?,?,'WAITING_FOR_USER',now(),now(),'application','questions-reviewed',repeat('a',64),'PREPARING_FIELDS',now(),now(),now()) returning id",Long.class,app,target);Long snapshot=jdbc.queryForObject("insert into form_observation_snapshots(form_target_id,preparation_session_id,sequence_number,snapshot_fingerprint,observed_at,created_at) values(?,?,1,repeat('a',64),now(),now()) returning id",Long.class,target,session);Long approval=jdbc.queryForObject("insert into preparation_approvals(application_id,session_id,snapshot_id,snapshot_fingerprint,schema_version,plan_hash,version_number,approval_source,approved_at,created_at) values(?,?,?,repeat('a',64),'1',repeat('b',64),1,'USER',now(),now()) returning id",Long.class,app,session,snapshot);jdbc.update("insert into application_questions(application_id,external_question_key,question_text,answer_type,required,classification,status,source,created_at,updated_at) values(?,'essay-control','Why are you interested in this role?','TEXT',true,'UNKNOWN','UNANSWERED','ATS',now(),now())",app);return new Fixture(app,session,snapshot,approval);}
    private record Fixture(Long application,Long session,Long snapshot,Long approval){}
}

package com.chengukargbo.careeros.preparation;

import static org.assertj.core.api.Assertions.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import com.chengukargbo.careeros.preparation.ObservationDtos.*;
import com.chengukargbo.careeros.preparation.ProviderDiscoveryDtos.*;
import com.chengukargbo.careeros.questions.QuestionEnums.AnswerType;

@SpringBootTest @Transactional
class ProviderDiscoveryAuthorityPostgresTest {
    @Autowired JdbcTemplate jdbc;@Autowired ProviderDiscoveryAuthorityService service;

    @Test void narrowAuthorityCreatesImmutableSuccessorAndRecordsVerifiedReversal(){
        Fixture f=fixture();var authorized=service.authorize(f.application(),new AuthorizeRequest(f.session(),f.snapshot(),List.of("schema:projects"),1,true));
        assertThat(authorized).extracting(View::answerMutationAuthorized,View::materialAccessAuthorized,View::captchaAuthorized,View::authenticationChangeAuthorized,View::submissionAuthorized).containsOnly(false);
        assertThat(authorized.repeatableGroupDiscoveryAuthorized()).isTrue();service.begin(authorized.authorizationId());
        var group=new RepeatedGroup("schema:projects",List.of("provider:project:a:title"),true);
        var control=new ContractControl("provider:project:a:title",Requiredness.REQUIRED,null,"schema:projects",false);
        var observation=new SnapshotInput(new FormIdentityInput("https://example.test/apply","req-1","form-1"),List.of(new QuestionInput("provider:project:a:title","Project title",AnswerType.TEXT,true,"application",0,List.of())),List.of(),new CustomObservationContract("discovery-v1","form-1",List.of(control),List.of(group),false,"submit-control",0));
        var complete=service.complete(authorized.authorizationId(),new CompleteRequest(observation,"{\"group\":\"schema:projects\",\"reverted\":true}",false,true,1,0,0,0));
        assertThat(complete.status()).isEqualTo("COMPLETED");assertThat(complete.successorSnapshotId()).isNotEqualTo(f.snapshot());
        assertThat(jdbc.queryForObject("select count(*) from form_observation_snapshots where id=?",Integer.class,f.snapshot())).isOne();
        assertThat(jdbc.queryForObject("select reverted_and_verified and not structural_mutation_retained from provider_discovery_results where authorization_id=?",Boolean.class,authorized.authorizationId())).isTrue();
        assertThat(jdbc.queryForObject("select count(*) from submission_authorizations where application_id=?",Integer.class,f.application())).isZero();
    }

    @Test void refusesOverBoundOrAnyAnswerMaterialOrSubmissionMutationEvidence(){
        Fixture f=fixture();var authority=service.authorize(f.application(),new AuthorizeRequest(f.session(),f.snapshot(),List.of("schema:projects"),1,true));service.begin(authority.authorizationId());
        var input=new SnapshotInput(new FormIdentityInput("https://example.test/apply","req-1","form-1"),List.of());
        assertThatThrownBy(()->service.complete(authority.authorizationId(),new CompleteRequest(input,"{}",false,false,1,1,0,0))).hasMessageContaining("cannot record answers");
        assertThat(jdbc.queryForObject("select status from provider_discovery_authorizations where id=?",String.class,authority.authorizationId())).isEqualTo("IN_PROGRESS");
        assertThat(jdbc.queryForObject("select count(*) from form_observation_snapshots where form_target_id=?",Integer.class,f.target())).isOne();
    }
    @Test void recordsFailClosedPreInteractionOutcomeWithoutCreatingResultOrSnapshot(){Fixture f=fixture();var authority=service.authorize(f.application(),new AuthorizeRequest(f.session(),f.snapshot(),List.of("schema:projects"),1,true));var failed=service.fail(authority.authorizationId(),"REPEATABLE_GROUP_CONTROL_IDENTITY_MISSING");assertThat(failed.status()).isEqualTo("FAILED");assertThat(jdbc.queryForObject("select failure_code from provider_discovery_authorizations where id=?",String.class,authority.authorizationId())).isEqualTo("REPEATABLE_GROUP_CONTROL_IDENTITY_MISSING");assertThat(jdbc.queryForObject("select count(*) from provider_discovery_results where authorization_id=?",Integer.class,authority.authorizationId())).isZero();assertThat(jdbc.queryForObject("select count(*) from form_observation_snapshots where form_target_id=?",Integer.class,f.target())).isOne();}
    @Test void recordsBoundedEvidenceWhenFailedDiscoveryRetainsStructuralMutation(){Fixture f=fixture();var authority=service.authorize(f.application(),new AuthorizeRequest(f.session(),f.snapshot(),List.of("schema:projects"),1,true));service.begin(authority.authorizationId());service.fail(authority.authorizationId(),"REPEATABLE_GROUP_CHILD_IDENTITY_UNSTABLE","{\"actionActivated\":true,\"childControlCount\":2}",true);assertThat(jdbc.queryForObject("select failure_structural_mutation_retained from provider_discovery_authorizations where id=?",Boolean.class,authority.authorizationId())).isTrue();assertThat(jdbc.queryForObject("select failure_structural_evidence_json from provider_discovery_authorizations where id=?",String.class,authority.authorizationId())).contains("childControlCount");}

    private Fixture fixture(){Long job=jdbc.queryForObject("insert into job_opportunities(position_title,remote_type,salary_currency,priority,created_at,updated_at) values('Discovery fixture','REMOTE','USD',3,now(),now()) returning id",Long.class);Long app=jdbc.queryForObject("insert into applications(job_opportunity_id,status,cover_letter_needed,created_at,updated_at) values(?,'SAVED',false,now(),now()) returning id",Long.class,job);Long target=jdbc.queryForObject("insert into application_form_targets(application_id,normalized_form_url,external_requisition_id,external_form_key,identity_source,last_confirmed_at,created_at,updated_at) values(?,'https://example.test/apply','req-1','form-1','USER',now(),now(),now()) returning id",Long.class,app);Long session=jdbc.queryForObject("insert into application_preparation_sessions(application_id,form_target_id,state,started_at,last_progress_at,completed_at,created_at,updated_at) values(?,?,'READY_FOR_REVIEW',now(),now(),now(),now(),now()) returning id",Long.class,app,target);Long snapshot=jdbc.queryForObject("insert into form_observation_snapshots(form_target_id,preparation_session_id,sequence_number,snapshot_fingerprint,observed_at,created_at,custom_contract_json) values(?,?,1,repeat('a',64),now(),now(),'{\"groups\":[{\"externalGroupId\":\"schema:projects\",\"childExternalIds\":[],\"repeatable\":true}]}') returning id",Long.class,target,session);return new Fixture(app,target,session,snapshot);}
    private record Fixture(Long application,Long target,Long session,Long snapshot){}
}

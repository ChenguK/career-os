package com.chengukargbo.careeros.preparation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import java.time.OffsetDateTime;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import jakarta.persistence.EntityManager;
import com.chengukargbo.careeros.preparation.SubmissionDtos.*;

@SpringBootTest @Transactional
class SubmissionPostgresTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired SubmissionService service;
    @Autowired EntityManager entityManager;

    @Test void verifiedAcceptanceAtomicallyAppliesAndLocksExactlyOnce() {
        Fixture value=fixture("verified");
        assertThat(service.readiness(value.application()).eligible()).isTrue();
        var authorization=service.authorize(value.application(),request(value,true));
        assertThat(authorization.provider()).isEqualTo("ASHBY");
        assertThat(authorization.capability()).isEqualTo("FINAL_SUBMISSION");
        assertThat(authorization.maximumSubmissionInteractions()).isEqualTo(1);
        assertThat(authorization.submissionAuthorized()).isTrue();
        assertThat(authorization.fieldPreparationAuthorized()).isFalse();
        assertThat(authorization.materialUploadAuthorized()).isFalse();
        assertThat(authorization.contextualAnswerAuthorized()).isFalse();
        assertThat(service.authorize(value.application(),request(value,true)).authorizationId())
            .isEqualTo(authorization.authorizationId());

        service.beginInteraction(value.application(),authorization.authorizationId(),new InteractionRequest(value.session()));
        assertThatThrownBy(()->service.beginInteraction(value.application(),authorization.authorizationId(),new InteractionRequest(value.session())))
            .hasMessageContaining("consumed");
        var result=service.record(value.application(),authorization.authorizationId(),new ResultRequest(
            "SUBMISSION_INTERACTION_COMPLETED_PENDING_VERIFICATION",true,"Provider verification pending"));
        var verified=service.verify(value.application(),result.resultId(),new VerificationRequest("c".repeat(64),
            "ACCEPTED","d".repeat(64),true,OffsetDateTime.parse("2026-08-25T20:00:00Z")));
        assertThat(verified.lifecycleTransitioned()).isTrue();
        assertThat(verified.applicationStatus()).isEqualTo("APPLIED");
        assertThat(verified.lockState()).isEqualTo("SUBMITTED");
        assertThat(service.verify(value.application(),result.resultId(),new VerificationRequest("c".repeat(64),
            "ACCEPTED","d".repeat(64),true,OffsetDateTime.parse("2026-08-25T20:00:00Z"))).lifecycleTransitioned()).isFalse();
        assertThat(jdbc.queryForObject("select application_date is not null from applications where id=?",Boolean.class,value.application())).isTrue();
        assertThat(jdbc.queryForObject("select count(*) from application_status_history where application_id=? and new_status='APPLIED'",Integer.class,value.application())).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from application_lock_history where application_id=? and new_lock='SUBMITTED'",Integer.class,value.application())).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from submission_attempt_results where application_id=?",Integer.class,value.application())).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from submission_provider_verifications where application_id=?",Integer.class,value.application())).isEqualTo(1);
        assertThat(jdbc.queryForObject("select state from application_automation where application_id=?",String.class,value.application())).isEqualTo("SUBMITTED");
        assertThat(jdbc.queryForObject("select submission_mode from application_automation where application_id=?",String.class,value.application())).isEqualTo("CAREEROS_SUBMITTED");
    }

    @Test void providerAcceptanceRemainsDurableWhenTheApplicantAlreadyAdvancedTheLifecycle(){Fixture value=fixture("late-acceptance-lifecycle");var authority=service.authorize(value.application(),request(value,true));service.beginInteraction(value.application(),authority.authorizationId(),new InteractionRequest(value.session()));var result=service.record(value.application(),authority.authorizationId(),new ResultRequest("SUBMISSION_INTERACTION_COMPLETED_PENDING_VERIFICATION",true,"Awaiting actual provider acknowledgment"));jdbc.update("update applications set status='APPLIED',application_date=current_date where id=?",value.application());jdbc.update("update application_locks set lock_state='SUBMITTED' where application_id=?",value.application());entityManager.clear();var verified=service.verify(value.application(),result.resultId(),new VerificationRequest("1".repeat(64),"ACCEPTED","2".repeat(64),true,OffsetDateTime.now()));assertThat(verified.lifecycleTransitioned()).isFalse();assertThat(verified.applicationStatus()).isEqualTo("APPLIED");assertThat(jdbc.queryForObject("select outcome from submission_provider_verifications where submission_result_id=?",String.class,result.resultId())).isEqualTo("ACCEPTED");assertThat(jdbc.queryForObject("select status from submission_attempt_results where id=?",String.class,result.resultId())).isEqualTo("SUBMISSION_VERIFIED");assertThat(jdbc.queryForObject("select count(*) from application_status_history where application_id=? and new_status='APPLIED'",Long.class,value.application())).isZero();}

    @Test void rejectionTimeoutAndIndeterminateNeverMarkApplied() {
        for(String outcome:new String[]{"REJECTED","PROCESSING_TIMEOUT","INDETERMINATE"}){
            Fixture value=fixture(outcome.toLowerCase());var authorization=service.authorize(value.application(),request(value,true));
            service.beginInteraction(value.application(),authorization.authorizationId(),new InteractionRequest(value.session()));
            var result=service.record(value.application(),authorization.authorizationId(),new ResultRequest(
                "SUBMISSION_INTERACTION_COMPLETED_PENDING_VERIFICATION",true,"Pending"));
            var response=service.verify(value.application(),result.resultId(),new VerificationRequest(
                Integer.toHexString(outcome.hashCode()).replace("-","").repeat(64).substring(0,64),outcome,null,false,OffsetDateTime.now()));
            assertThat(response.lifecycleTransitioned()).isFalse();
            if(!outcome.equals("REJECTED"))assertThatThrownBy(()->service.authorize(value.application(),request(value,true))).hasMessageContaining("previous submission");
            assertThat(jdbc.queryForObject("select status from applications where id=?",String.class,value.application())).isEqualTo("SAVED");
            assertThat(jdbc.queryForObject("select application_date is null from applications where id=?",Boolean.class,value.application())).isTrue();
            assertThat(jdbc.queryForObject("select lock_state from application_locks where application_id=?",String.class,value.application())).isEqualTo("NOT_SUBMITTED");
            assertThat(jdbc.queryForObject("select count(*) from application_human_review_tasks where application_id=? and state<>'RESOLVED'",Integer.class,value.application())).isEqualTo(1);
        }
    }

    @Test void refusalBeforeInteractionRevokesAuthorityAndQueuesUntimedManualReview() {
        Fixture value=fixture("refused-before-interaction");
        var authorization=service.authorize(value.application(),request(value,true));

        var result=service.record(value.application(),authorization.authorizationId(),new ResultRequest(
            "SUBMISSION_REFUSED_BEFORE_INTERACTION",false,"Submission control was disabled"));

        assertThat(result.interactionCount()).isZero();
        assertThat(result.authorizationRevoked()).isTrue();
        assertThat(jdbc.queryForObject("select count(*) from application_human_review_tasks where application_id=? and state<>'RESOLVED'",Integer.class,value.application())).isEqualTo(1);
        assertThat(jdbc.queryForObject("select category from application_human_review_tasks where application_id=?",String.class,value.application())).isEqualTo("PROVIDER_MANUAL_ACTION");
        assertThat(jdbc.queryForObject("select explanation from application_human_review_tasks where application_id=?",String.class,value.application()))
            .contains("untimed supervised review").contains("No submission was attempted");
        assertThat(jdbc.queryForObject("select status from applications where id=?",String.class,value.application())).isEqualTo("SAVED");
        assertThat(jdbc.queryForObject("select lock_state from application_locks where application_id=?",String.class,value.application())).isEqualTo("NOT_SUBMITTED");
    }

    @Test void preparationPermissionAndUnresolvedQuestionCannotCreateSubmissionAuthority() {
        Fixture value=fixture("blocked");
        jdbc.update("update application_automation set state='APPROVED_FOR_PREP',submission_mode='PREPARE_ONLY' where application_id=?",value.application());
        assertThat(service.readiness(value.application()).reasonCode()).isEqualTo("SUBMISSION_PERMISSION");
        assertThatThrownBy(()->service.authorize(value.application(),request(value,true))).hasMessageContaining("permission");
        jdbc.update("update application_automation set state='APPROVED_TO_SUBMIT',submission_mode='REQUIRE_REVIEW_BEFORE_SUBMIT' where application_id=?",value.application());
        entityManager.clear();
        jdbc.update("insert into application_questions(application_id,question_text,answer_type,required,classification,status,source,created_at,updated_at) values(?,'Legal contextual question','BOOLEAN',true,'CONTEXTUAL','UNANSWERED','ATS',now(),now())",value.application());
        assertThat(service.readiness(value.application()).reasonCode()).isEqualTo("REQUIRED_QUESTIONS_UNRESOLVED");
        assertThat(jdbc.queryForObject("select count(*) from submission_authorizations where application_id=?",Integer.class,value.application())).isZero();
    }

    @Test void preparedProviderControlsDoNotReopenAsUnresolvedApplicationQuestions() {
        Fixture value=fixture("prepared-provider-controls");
        jdbc.update("insert into observed_questions(snapshot_id,external_question_id,question_text,answer_type,required,active,display_order,question_fingerprint,page_key) values(?,'_systemfield_name','Name','TEXT',true,true,1,repeat('c',64),'application')",value.snapshot());
        jdbc.update("insert into observed_questions(snapshot_id,external_question_id,question_text,answer_type,required,active,display_order,question_fingerprint,page_key) values(?,'_systemfield_email','Email','TEXT',true,true,2,repeat('d',64),'application')",value.snapshot());
        entityManager.clear();
        assertThat(service.readiness(value.application()).eligible()).isTrue();
        assertThat(jdbc.queryForObject("select count(*) from submission_authorizations where application_id=?",Integer.class,value.application())).isZero();
    }

    @Test void explicitAcknowledgementRevocationExpiryAndProviderDriftFailClosed() {
        Fixture missing=fixture("acknowledgement");
        assertThatThrownBy(()->service.authorize(missing.application(),request(missing,false)))
            .hasMessageContaining("acknowledgement");
        Fixture revoked=fixture("revoked");var revokedAuthorization=service.authorize(revoked.application(),request(revoked,true));
        assertThat(service.revoke(revoked.application(),revokedAuthorization.authorizationId(),new RevokeRequest(revoked.session())).status())
            .isEqualTo("REVOKED");
        assertThatThrownBy(()->service.beginInteraction(revoked.application(),revokedAuthorization.authorizationId(),new InteractionRequest(revoked.session())))
            .hasMessageContaining("revoked");
        Fixture expired=fixture("expired");var expiredAuthorization=service.authorize(expired.application(),request(expired,true));
        jdbc.update("update submission_authorizations set expires_at=issued_at + interval '1 millisecond' where id=?",expiredAuthorization.authorizationId());
        entityManager.clear();
        assertThatThrownBy(()->service.beginInteraction(expired.application(),expiredAuthorization.authorizationId(),new InteractionRequest(expired.session())))
            .hasMessageContaining("expired");
        Fixture drift=fixture("provider-drift");var driftAuthorization=service.authorize(drift.application(),request(drift,true));
        jdbc.update("update application_automation set ats_type='GREENHOUSE' where application_id=?",drift.application());entityManager.clear();
        assertThatThrownBy(()->service.beginInteraction(drift.application(),driftAuthorization.authorizationId(),new InteractionRequest(drift.session())))
            .hasMessageContaining("does not support");
        assertThat(jdbc.queryForObject("select count(*) from submission_attempt_results where application_id in (?,?,?,?)",Integer.class,
            missing.application(),revoked.application(),expired.application(),drift.application())).isZero();
    }

    private AuthorizeRequest request(Fixture value,boolean acknowledged){return new AuthorizeRequest(value.session(),value.snapshot(),
        value.approval(),value.execution(),value.plan(),"b".repeat(64),acknowledged);}
    private Fixture fixture(String suffix){
        Long job=jdbc.queryForObject("insert into job_opportunities(position_title,remote_type,salary_currency,priority,created_at,updated_at) values(?,'REMOTE','USD',3,now(),now()) returning id",Long.class,"Submission fixture "+suffix);
        Long application=jdbc.queryForObject("insert into applications(job_opportunity_id,status,cover_letter_needed,created_at,updated_at) values(?,'SAVED',false,now(),now()) returning id",Long.class,job);
        jdbc.update("insert into application_automation(application_id,state,submission_mode,ats_type,approved_for_prep_at,ready_for_review_at,approved_to_submit_at,created_at,updated_at) values(?,'APPROVED_TO_SUBMIT','REQUIRE_REVIEW_BEFORE_SUBMIT','ASHBY',now(),now(),now(),now(),now())",application);
        jdbc.update("insert into application_locks(application_id,lock_state,changed_at,reason,created_at,updated_at) values(?,'NOT_SUBMITTED',now(),'fixture',now(),now())",application);
        Long target=jdbc.queryForObject("insert into application_form_targets(application_id,normalized_form_url,external_form_key,identity_source,last_confirmed_at,created_at,updated_at) values(?,'https://jobs.ashbyhq.com/fixture/requisition','ashby:fixture:requisition','ADAPTER',now(),now(),now()) returning id",Long.class,application);
        Long session=jdbc.queryForObject("insert into application_preparation_sessions(application_id,form_target_id,state,started_at,last_progress_at,completed_at,current_page,checkpoint,checkpoint_snapshot_hash,created_at,updated_at) values(?,?,'READY_FOR_REVIEW',now(),now(),now(),'application','questions-reviewed',repeat('a',64),now(),now()) returning id",Long.class,application,target);
        Long snapshot=jdbc.queryForObject("insert into form_observation_snapshots(form_target_id,preparation_session_id,sequence_number,snapshot_fingerprint,observed_at,created_at) values(?,?,1,repeat('a',64),now(),now()) returning id",Long.class,target,session);
        Long approval=jdbc.queryForObject("insert into preparation_approvals(application_id,session_id,snapshot_id,snapshot_fingerprint,schema_version,plan_hash,version_number,approval_source,approved_at,created_at) values(?,?,?,repeat('a',64),'1',repeat('b',64),1,'USER',now(),now()) returning id",Long.class,application,session,snapshot);
        jdbc.update("insert into preparation_approval_items(approval_id,item_kind,external_id,required,input_type,canonical_key,authority_source,readiness_state,blocking,approved_value,display_order) values(?,'QUESTION','_systemfield_email',true,'TEXT','email','APPLICANT_PROFILE','READY',false,'sanitized',0)",approval);
        Long execution=jdbc.queryForObject("insert into preparation_execution_authorizations(application_id,session_id,requested_approval_id,authorized_approval_id,requested_plan_hash,result,occurred_at,expires_at,legacy_authorization) values(?,?,?,?,repeat('b',64),'AUTHORIZED',now(),now(),true) returning id",Long.class,application,session,approval,approval);
        Long plan=jdbc.queryForObject("insert into approved_field_plans(session_id,generated_at,created_at) values(?,now(),now()) returning id",Long.class,session);
        Long item=jdbc.queryForObject("insert into approved_field_plan_items(plan_id,canonical_key,answer_type,text_value,value_source,source_record_id,source_verified_at,display_order,external_id) values(?,'email','TEXT','sanitized','PREPARATION_APPROVAL',?,now(),0,'_systemfield_email') returning id",Long.class,plan,approval);
        jdbc.update("insert into field_preparation_results(plan_item_id,outcome,prepared_at,recorded_at) values(?,'PREPARED',now(),now())",item);
        return new Fixture(application,session,snapshot,approval,execution,plan);
    }
    private record Fixture(Long application,Long session,Long snapshot,Long approval,Long execution,Long plan){}
}

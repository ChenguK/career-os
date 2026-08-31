package com.chengukargbo.careeros.preparation;

import static org.assertj.core.api.Assertions.assertThat;
import java.io.ByteArrayInputStream;
import java.security.MessageDigest;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import com.chengukargbo.careeros.materials.CareerMaterialStorage;
import com.chengukargbo.careeros.preparation.ResumeUploadAuthorizationDtos.AuthorizeRequest;

@SpringBootTest @Transactional
class MaterialUploadAuthorizationPostgresTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired CareerMaterialStorage storage;
    @Autowired MaterialUploadAuthorizationService service;
    @Autowired ResumeUploadExecutionService executionService;
    @Autowired MaterialUploadProviderVerificationService providerVerification;
    @Autowired MaterialUploadTriggerDiagnosticService triggerDiagnostic;
    @Autowired MaterialUploadRetentionVerificationService retentionVerification;

    @Test void verifiedHistoricalLineageCreatesOneDigestBoundUploadOnlyAuthorization() throws Exception {
        byte[] bytes="sanitized resume upload authorization fixture".getBytes();
        String storageKey=storage.store(new ByteArrayInputStream(bytes));
        try {
            String digest=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
            OffsetDateTime version=OffsetDateTime.parse("2026-08-20T12:00:00Z");
            Long profile=jdbc.queryForObject("""
                insert into applicant_profiles(profile_key,first_name,last_name,email,preferred_work_arrangement,
                  salary_currency,verified,created_at,updated_at)
                values('PRIMARY','Fixture','Applicant','fixture@example.test','UNKNOWN','USD',false,now(),now())
                on conflict(profile_key) do update set profile_key=excluded.profile_key returning id
                """,Long.class);
            Long material=jdbc.queryForObject("""
                insert into career_materials(applicant_profile_id,material_type,display_name,original_filename,
                  storage_key,mime_type,file_size,active,version_label,created_at,updated_at,content_sha256)
                values(?,'RESUME','Upload fixture','fixture.pdf',?,'application/pdf',?,true,'v1',now(),?,?) returning id
                """,Long.class,profile,storageKey,bytes.length,version,digest);
            Long job=jdbc.queryForObject("insert into job_opportunities(position_title,remote_type,salary_currency,priority,created_at,updated_at) values('Upload authorization fixture','REMOTE','USD',3,now(),now()) returning id",Long.class);
            Long application=jdbc.queryForObject("insert into applications(job_opportunity_id,status,cover_letter_needed,resume_material_id,created_at,updated_at) values(?,'SAVED',false,?,now(),now()) returning id",Long.class,job,material);
            jdbc.update("insert into application_automation(application_id,state,submission_mode,ats_type,approved_for_prep_at,created_at,updated_at) values(?,'APPROVED_FOR_PREP','PREPARE_ONLY','ASHBY',now(),now(),now())",application);
            Long target=jdbc.queryForObject("insert into application_form_targets(application_id,normalized_form_url,external_form_key,identity_source,last_confirmed_at,created_at,updated_at) values(?,'https://jobs.ashbyhq.com/fixture/requisition','ashby:fixture:requisition','ADAPTER',now(),now(),now()) returning id",Long.class,application);
            Long session=jdbc.queryForObject("insert into application_preparation_sessions(application_id,form_target_id,state,started_at,last_progress_at,completed_at,current_page,checkpoint,checkpoint_snapshot_hash,created_at,updated_at) values(?,?,'READY_FOR_REVIEW',now(),now(),now(),'application','questions-reviewed',repeat('a',64),now(),now()) returning id",Long.class,application,target);
            Long snapshot=jdbc.queryForObject("insert into form_observation_snapshots(form_target_id,preparation_session_id,sequence_number,snapshot_fingerprint,observed_at,created_at) values(?,?,1,repeat('a',64),now(),now()) returning id",Long.class,target,session);
            jdbc.update("insert into observed_material_requirements(snapshot_id,external_field_id,material_type,field_label,required,accept_types,display_order,page_key) values(?,'_systemfield_resume','RESUME','Resume',true,'.pdf',0,'application')",snapshot);
            Long approval=jdbc.queryForObject("insert into preparation_approvals(application_id,session_id,snapshot_id,snapshot_fingerprint,schema_version,plan_hash,version_number,approval_source,approved_at,created_at) values(?,?,?,repeat('a',64),'1',repeat('b',64),1,'USER',now(),now()) returning id",Long.class,application,session,snapshot);
            jdbc.update("""
                insert into preparation_approval_items(approval_id,item_kind,external_id,required,input_type,
                  authority_source,readiness_state,blocking,material_id,material_type,material_storage_key,
                  material_file_size,material_updated_at,display_order)
                values(?,'UPLOAD','_systemfield_resume',true,'UPLOAD_RESUME','APPLICATION_SELECTION','READY',false,
                  ?,'RESUME',?,?,?,3)
                """,approval,material,storageKey,bytes.length,version);
            Long execution=jdbc.queryForObject("insert into preparation_execution_authorizations(application_id,session_id,requested_approval_id,authorized_approval_id,requested_plan_hash,result,occurred_at,expires_at,legacy_authorization) values(?,?,?,?,repeat('b',64),'AUTHORIZED',now(),now(),true) returning id",Long.class,application,session,approval,approval);
            Long plan=jdbc.queryForObject("insert into approved_field_plans(session_id,generated_at,created_at) values(?,now(),now()) returning id",Long.class,session);
            for(int index=0;index<3;index++){
                Long item=jdbc.queryForObject("insert into approved_field_plan_items(plan_id,canonical_key,answer_type,text_value,value_source,source_record_id,source_verified_at,display_order,external_id) values(?,?,'TEXT','sanitized','PREPARATION_APPROVAL',?,now(),?,?) returning id",Long.class,plan,"field_"+index,approval,index,"external_"+index);
                jdbc.update("insert into field_preparation_results(plan_item_id,outcome,prepared_at,recorded_at) values(?,'PREPARED',now(),now())",item);
            }

            var eligibility=service.eligibility(application);
            assertThat(eligibility.eligible()).withFailMessage("%s: %s",eligibility.reasonCode(),eligibility.reason()).isTrue();
            var request=new AuthorizeRequest(session,snapshot,approval,execution,plan,material,"b".repeat(64),true);
            var first=service.authorize(application,request);
            var repeated=service.authorize(application,request);

            assertThat(repeated.authorizationId()).isEqualTo(first.authorizationId());
            assertThat(jdbc.queryForObject("select count(*) from material_upload_authorizations where application_id=?",Integer.class,application)).isEqualTo(1);
            assertThat(jdbc.queryForMap("""
                select session_id,snapshot_id,snapshot_fingerprint,preparation_approval_id,approval_version,
                  approved_plan_hash,execution_authorization_id,approved_field_plan_id,career_material_id,
                  material_type,material_file_size,material_updated_at,material_sha256,form_normalized_url,
                  form_external_key,provider,external_id,
                  expected_control_type,maximum_upload_interactions,upload_authorized,refill_authorized,
                  contextual_answer_authorized,submission_authorized
                from material_upload_authorizations where id=?
                """,first.authorizationId()))
                .containsEntry("session_id",session).containsEntry("snapshot_id",snapshot)
                .containsEntry("snapshot_fingerprint","a".repeat(64))
                .containsEntry("preparation_approval_id",approval).containsEntry("approval_version",1)
                .containsEntry("approved_plan_hash","b".repeat(64))
                .containsEntry("execution_authorization_id",execution).containsEntry("approved_field_plan_id",plan)
                .containsEntry("career_material_id",material).containsEntry("material_type","RESUME")
                .containsEntry("material_file_size",(long)bytes.length).containsEntry("material_sha256",digest)
                .containsEntry("form_normalized_url","https://jobs.ashbyhq.com/fixture/requisition")
                .containsEntry("form_external_key","ashby:fixture:requisition")
                .containsEntry("provider","ASHBY").containsEntry("external_id","_systemfield_resume")
                .containsEntry("expected_control_type","FILE").containsEntry("maximum_upload_interactions",1)
                .containsEntry("upload_authorized",true).containsEntry("refill_authorized",false)
                .containsEntry("contextual_answer_authorized",false).containsEntry("submission_authorized",false);
            assertThat(jdbc.queryForObject("select status from applications where id=?",String.class,application)).isEqualTo("SAVED");
            assertThat(jdbc.queryForObject("select count(*) from application_status_history where application_id=?",Integer.class,application)).isZero();

            var contract=executionService.contract(application,first.authorizationId(),
                new ResumeUploadExecutionDtos.ContractRequest(session));
            assertThat(contract.externalId()).isEqualTo("_systemfield_resume");
            assertThat(contract.maximumUploadInteractions()).isEqualTo(1);
            assertThat(contract.uploadAuthorized()).isTrue();assertThat(contract.refillAuthorized()).isFalse();
            assertThat(contract.contextualAnswerAuthorized()).isFalse();assertThat(contract.submissionAuthorized()).isFalse();
            assertThat(contract.toString()).doesNotContain(storageKey).doesNotContain(digest);
            var delivered=executionService.bytes(application,first.authorizationId(),contract.byteCapability());
            assertThat(delivered.bytes()).containsExactly(bytes);
            executionService.beginInteraction(application,first.authorizationId(),
                new ResumeUploadExecutionDtos.ContractRequest(session));
            var result=executionService.record(application,first.authorizationId(),
                new ResumeUploadExecutionDtos.ResultRequest(
                    "INTERACTION_COMPLETED_PENDING_PROVIDER_VERIFICATION",true,"Provider verification pending"));
            assertThat(result.interactionCount()).isEqualTo(1);assertThat(result.authorizationConsumed()).isTrue();
            assertThat(jdbc.queryForObject("select count(*) from material_upload_results where authorization_id=?",Integer.class,first.authorizationId())).isEqualTo(1);
            var widget=new MaterialUploadProviderVerificationDtos.Widget(1,true,true,false,true,false,true,false,false);
            var evidence=new MaterialUploadProviderVerificationDtos.Evidence(1,0,1,0,false,250,widget,true,false,false,false,false,0,false,false,true,false);
            var verification=providerVerification.record(application,result.resultId(),new MaterialUploadProviderVerificationDtos.Request(
                "d".repeat(64),"PROVIDER_ACCEPTED",OffsetDateTime.parse("2026-08-24T20:00:00Z"),evidence));
            var repeatedVerification=providerVerification.record(application,result.resultId(),new MaterialUploadProviderVerificationDtos.Request(
                "d".repeat(64),"PROVIDER_ACCEPTED",OffsetDateTime.parse("2026-08-24T20:00:00Z"),evidence));
            assertThat(repeatedVerification.id()).isEqualTo(verification.id());
            assertThat(jdbc.queryForMap("select outcome,application_id,session_id,snapshot_id,career_material_id from material_upload_provider_verifications where id=?",verification.id()))
                .containsEntry("outcome","PROVIDER_ACCEPTED").containsEntry("application_id",application)
                .containsEntry("session_id",session).containsEntry("snapshot_id",snapshot).containsEntry("career_material_id",material);
            var attachedEvidence=new MaterialUploadRetentionVerificationDtos.Evidence(1,true,true,false,true,true,false,true,false,true,100);
            var attached=retentionVerification.record(application,result.resultId(),new MaterialUploadRetentionVerificationDtos.Request(
                "1".repeat(64),"ATTACHED_VERIFIED",OffsetDateTime.parse("2026-08-24T20:01:00Z"),attachedEvidence));
            var replay=retentionVerification.record(application,result.resultId(),new MaterialUploadRetentionVerificationDtos.Request(
                "1".repeat(64),"ATTACHED_VERIFIED",OffsetDateTime.parse("2026-08-24T20:01:00Z"),attachedEvidence));
            assertThat(replay.id()).isEqualTo(attached.id());
            assertThat(retentionVerification.status(application,result.resultId()).currentlySatisfied()).isTrue();
            var absentEvidence=new MaterialUploadRetentionVerificationDtos.Evidence(1,true,true,false,false,false,false,false,false,false,100);
            retentionVerification.record(application,result.resultId(),new MaterialUploadRetentionVerificationDtos.Request(
                "2".repeat(64),"NOT_RETAINED",OffsetDateTime.parse("2026-08-24T20:02:00Z"),absentEvidence));
            assertThat(retentionVerification.status(application,result.resultId()).currentlySatisfied()).isFalse();
            assertThat(jdbc.queryForObject("select count(*) from material_upload_retention_verifications where upload_result_id=?",Integer.class,result.resultId())).isEqualTo(2);
            assertThat(jdbc.queryForObject("select outcome from material_upload_provider_verifications where id=?",String.class,verification.id())).isEqualTo("PROVIDER_ACCEPTED");
            assertThat(jdbc.queryForObject("select status from material_upload_results where id=?",String.class,result.resultId())).isEqualTo("INTERACTION_COMPLETED_PENDING_PROVIDER_VERIFICATION");
            var triggerRequest=new MaterialUploadTriggerDiagnosticDtos.Request("e".repeat(64),
                OffsetDateTime.parse("2026-08-24T20:00:01Z"),"CONTROL_REPLACED",
                java.util.List.of(new MaterialUploadTriggerDiagnosticDtos.Sample(1,"OBSERVATION_ENDED",1,false,null,false,true,false)),
                java.util.List.of(
                    new MaterialUploadTriggerDiagnosticDtos.Event(1,"BEFORE_FILE_INTERACTION","BEFORE_INPUT"),
                    new MaterialUploadTriggerDiagnosticDtos.Event(2,"UNCLASSIFIED_ASHBY_MUTATION_STARTED","AFTER_RESOLVED"),
                    new MaterialUploadTriggerDiagnosticDtos.Event(3,"REQUEST_COMPLETED","AFTER_RESOLVED"),
                    new MaterialUploadTriggerDiagnosticDtos.Event(4,"OBSERVATION_ENDED","AFTER_RESOLVED")),
                java.util.List.of(new MaterialUploadTriggerDiagnosticDtos.MutationCandidate(1,"PATCH","jobs.ashbyhq.com",
                    "/api/candidate/:id","xhr","COMPLETED",200,125,"AFTER_RESOLVED")));
            var trigger=triggerDiagnostic.record(application,result.resultId(),triggerRequest);
            var repeatedTrigger=triggerDiagnostic.record(application,result.resultId(),triggerRequest);
            assertThat(repeatedTrigger.id()).isEqualTo(trigger.id());
            assertThat(triggerDiagnostic.get(application,result.resultId()).samples()).hasSize(1);
            assertThat(triggerDiagnostic.summary(application,result.resultId()).completedMutationCount()).isEqualTo(1);
            assertThat(jdbc.queryForMap("select control_transition,upload_result_id,provider_verification_id from material_upload_trigger_diagnostics where id=?",trigger.id()))
                .containsEntry("control_transition","CONTROL_REPLACED").containsEntry("upload_result_id",result.resultId())
                .containsEntry("provider_verification_id",verification.id());
            assertThat(jdbc.queryForObject("select count(*) from material_upload_trigger_samples where diagnostic_id=?",Integer.class,trigger.id())).isEqualTo(1);
            assertThat(jdbc.queryForObject("select count(*) from material_upload_trigger_events where diagnostic_id=?",Integer.class,trigger.id())).isEqualTo(4);
            assertThat(jdbc.queryForMap("select sanitized_host,sanitized_pathname,request_state,status_code from material_upload_mutation_candidates where diagnostic_id=?",trigger.id()))
                .containsEntry("sanitized_host","jobs.ashbyhq.com").containsEntry("sanitized_pathname","/api/candidate/:id")
                .containsEntry("request_state","COMPLETED").containsEntry("status_code",200);
            assertThat(jdbc.queryForObject("select outcome from material_upload_provider_verifications where id=?",String.class,verification.id())).isEqualTo("PROVIDER_ACCEPTED");
            assertThat(jdbc.queryForObject("select interaction_count from material_upload_results where id=?",Integer.class,result.resultId())).isEqualTo(1);
            assertThat(executionService.record(application,first.authorizationId(),new ResumeUploadExecutionDtos.ResultRequest(
                "INTERACTION_COMPLETED_PENDING_PROVIDER_VERIFICATION",true,"ignored")).resultId()).isEqualTo(result.resultId());
            assertThat(jdbc.queryForObject("select count(*) from material_upload_byte_capabilities where authorization_id=? and fetched_at is not null",Integer.class,first.authorizationId())).isEqualTo(1);
            assertThat(jdbc.queryForObject("select status from applications where id=?",String.class,application)).isEqualTo("SAVED");
            assertThat(jdbc.queryForObject("select count(*) from application_status_history where application_id=?",Integer.class,application)).isZero();
        } finally { storage.delete(storageKey); }
    }
}

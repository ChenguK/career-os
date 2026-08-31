package com.chengukargbo.careeros.preparation;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.security.MessageDigest;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import com.chengukargbo.careeros.automation.AutomationEnums.AtsType;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.materials.CareerMaterialStorage;
import com.chengukargbo.careeros.preparation.ResumeUploadAuthorizationDtos.AuthorizeRequest;

@SpringBootTest
@Transactional
@Import(SyntheticMaterialUploadProviderPostgresTest.SyntheticPolicyConfiguration.class)
class SyntheticMaterialUploadProviderPostgresTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired CareerMaterialStorage storage;
    @Autowired MaterialUploadAuthorizationService authorizations;
    @Autowired ResumeUploadExecutionService execution;
    @Autowired MaterialUploadProviderVerificationService verifications;
    @Autowired MaterialUploadTriggerDiagnosticService diagnostics;

    @Test void syntheticRestProviderTraversesTheGenericBackendContract() throws Exception {
        byte[] bytes = "synthetic provider material".getBytes();
        String storageKey = storage.store(new ByteArrayInputStream(bytes));
        try {
            String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
            OffsetDateTime version = OffsetDateTime.parse("2026-08-24T12:00:00Z");
            Long profile = jdbc.queryForObject("""
                insert into applicant_profiles(profile_key,first_name,last_name,email,preferred_work_arrangement,
                  salary_currency,verified,created_at,updated_at)
                values('PRIMARY','Synthetic','Applicant','synthetic@example.test','UNKNOWN','USD',false,now(),now())
                on conflict(profile_key) do update set profile_key=excluded.profile_key returning id
                """, Long.class);
            Long material = jdbc.queryForObject("""
                insert into career_materials(applicant_profile_id,material_type,display_name,original_filename,
                  storage_key,mime_type,file_size,active,version_label,created_at,updated_at,content_sha256)
                values(?,'RESUME','Synthetic resume','fixture.pdf',?,'application/pdf',?,true,'v1',now(),?,?) returning id
                """, Long.class, profile, storageKey, bytes.length, version, digest);
            Long job = jdbc.queryForObject("insert into job_opportunities(position_title,remote_type,salary_currency,priority,created_at,updated_at) values('Synthetic provider fixture','REMOTE','USD',3,now(),now()) returning id", Long.class);
            Long application = jdbc.queryForObject("insert into applications(job_opportunity_id,status,cover_letter_needed,resume_material_id,created_at,updated_at) values(?,'SAVED',false,?,now(),now()) returning id", Long.class, job, material);
            jdbc.update("insert into application_automation(application_id,state,submission_mode,ats_type,approved_for_prep_at,created_at,updated_at) values(?,'APPROVED_FOR_PREP','PREPARE_ONLY','CUSTOM',now(),now(),now())", application);
            Long target = jdbc.queryForObject("insert into application_form_targets(application_id,normalized_form_url,external_form_key,identity_source,last_confirmed_at,created_at,updated_at) values(?,'https://apply.synthetic.test/jobs/fixture','synthetic-rest:fixture','ADAPTER',now(),now(),now()) returning id", Long.class, application);
            Long session = jdbc.queryForObject("insert into application_preparation_sessions(application_id,form_target_id,state,started_at,last_progress_at,completed_at,current_page,checkpoint,checkpoint_snapshot_hash,created_at,updated_at) values(?,?,'READY_FOR_REVIEW',now(),now(),now(),'application','questions-reviewed',repeat('a',64),now(),now()) returning id", Long.class, application, target);
            Long snapshot = jdbc.queryForObject("insert into form_observation_snapshots(form_target_id,preparation_session_id,sequence_number,snapshot_fingerprint,observed_at,created_at) values(?,?,1,repeat('a',64),now(),now()) returning id", Long.class, target, session);
            jdbc.update("insert into observed_material_requirements(snapshot_id,external_field_id,material_type,field_label,required,accept_types,display_order,page_key) values(?,'id:resume-native','RESUME','Resume',true,'.pdf',0,'application')", snapshot);
            Long approval = jdbc.queryForObject("insert into preparation_approvals(application_id,session_id,snapshot_id,snapshot_fingerprint,schema_version,plan_hash,version_number,approval_source,approved_at,created_at) values(?,?,?,repeat('a',64),'1',repeat('b',64),1,'USER',now(),now()) returning id", Long.class, application, session, snapshot);
            jdbc.update("""
                insert into preparation_approval_items(approval_id,item_kind,external_id,required,input_type,
                  authority_source,readiness_state,blocking,material_id,material_type,material_storage_key,
                  material_file_size,material_updated_at,display_order)
                values(?,'UPLOAD','id:resume-native',true,'UPLOAD_RESUME','APPLICATION_SELECTION','READY',false,
                  ?,'RESUME',?,?,?,1)
                """, approval, material, storageKey, bytes.length, version);
            Long executionAuthorization = jdbc.queryForObject("insert into preparation_execution_authorizations(application_id,session_id,requested_approval_id,authorized_approval_id,requested_plan_hash,result,occurred_at,expires_at,legacy_authorization) values(?,?,?,?,repeat('b',64),'AUTHORIZED',now(),now(),true) returning id", Long.class, application, session, approval, approval);
            Long plan = jdbc.queryForObject("insert into approved_field_plans(session_id,generated_at,created_at) values(?,now(),now()) returning id", Long.class, session);
            Long item = jdbc.queryForObject("insert into approved_field_plan_items(plan_id,canonical_key,answer_type,text_value,value_source,source_record_id,source_verified_at,display_order,external_id) values(?,'email','TEXT','sanitized','PREPARATION_APPROVAL',?,now(),0,'id:email') returning id", Long.class, plan, approval);
            jdbc.update("insert into field_preparation_results(plan_item_id,outcome,prepared_at,recorded_at) values(?,'PREPARED',now(),now())", item);

            var request = new AuthorizeRequest(session, snapshot, approval, executionAuthorization, plan, material,
                "b".repeat(64), true);
            var authorized = authorizations.authorize(application, request);
            assertThat(authorized.provider()).isEqualTo("SYNTHETIC_REST");
            assertThat(authorized.operation()).isEqualTo("SINGLE_FILE_UPLOAD");
            assertThat(authorized.externalId()).isEqualTo("id:resume-native");
            assertThat(authorized.maximumUploadInteractions()).isEqualTo(1);
            assertThat(authorized.refillAuthorized()).isFalse();
            assertThat(authorized.contextualAnswerAuthorized()).isFalse();
            assertThat(authorized.submissionAuthorized()).isFalse();

            var contract = execution.contract(application, authorized.authorizationId(),
                new ResumeUploadExecutionDtos.ContractRequest(session));
            assertThat(contract.provider()).isEqualTo("SYNTHETIC_REST");
            assertThat(contract.externalId()).isEqualTo("id:resume-native");
            assertThat(execution.bytes(application, authorized.authorizationId(), contract.byteCapability()).bytes())
                .containsExactly(bytes);
            execution.beginInteraction(application, authorized.authorizationId(),
                new ResumeUploadExecutionDtos.ContractRequest(session));
            var result = execution.record(application, authorized.authorizationId(),
                new ResumeUploadExecutionDtos.ResultRequest(
                    "INTERACTION_COMPLETED_PENDING_PROVIDER_VERIFICATION", true, "Verification pending"));
            var widget = new MaterialUploadProviderVerificationDtos.Widget(1, false, false, false, false, false, false, false, false);
            var evidence = new MaterialUploadProviderVerificationDtos.Evidence(2, 0, 2, 0, false, 100, widget,
                true,true,true,true,false,80,true,true,false,false);
            var verification = verifications.record(application, result.resultId(),
                new MaterialUploadProviderVerificationDtos.Request("c".repeat(64),
                    "PROVIDER_STATE_INDETERMINATE", OffsetDateTime.parse("2026-08-24T20:00:00Z"), evidence));
            var diagnostic = diagnostics.record(application, result.resultId(),
                new MaterialUploadTriggerDiagnosticDtos.Request("d".repeat(64),
                    OffsetDateTime.parse("2026-08-24T20:00:01Z"), "CONTROL_STABLE",
                    List.of(new MaterialUploadTriggerDiagnosticDtos.Sample(1, "OBSERVATION_ENDED", 1, true, null, true, false, false)),
                    List.of(new MaterialUploadTriggerDiagnosticDtos.Event(1, "BEFORE_FILE_INTERACTION", "BEFORE_INPUT"),
                        new MaterialUploadTriggerDiagnosticDtos.Event(2, "UNCLASSIFIED_PROVIDER_MUTATION_STARTED", "AFTER_RESOLVED"),
                        new MaterialUploadTriggerDiagnosticDtos.Event(3, "REQUEST_COMPLETED", "AFTER_RESOLVED"),
                        new MaterialUploadTriggerDiagnosticDtos.Event(4, "OBSERVATION_ENDED", "AFTER_RESOLVED")),
                    List.of(new MaterialUploadTriggerDiagnosticDtos.MutationCandidate(1, "POST", "uploads.synthetic.test",
                        "/v1/materials/:id", "fetch", "COMPLETED", 202, 80, "AFTER_RESOLVED"))));

            assertThat(jdbc.queryForMap("select provider,operation,external_id,maximum_upload_interactions,submission_authorized from material_upload_authorizations where id=?", authorized.authorizationId()))
                .containsEntry("provider", "SYNTHETIC_REST").containsEntry("operation", "SINGLE_FILE_UPLOAD")
                .containsEntry("external_id", "id:resume-native").containsEntry("maximum_upload_interactions", 1)
                .containsEntry("submission_authorized", false);
            assertThat(jdbc.queryForMap("select provider,external_id,interaction_count from material_upload_results where id=?", result.resultId()))
                .containsEntry("provider", "SYNTHETIC_REST").containsEntry("external_id", "id:resume-native")
                .containsEntry("interaction_count", 1);
            assertThat(jdbc.queryForObject("select outcome from material_upload_provider_verifications where id=?", String.class, verification.id()))
                .isEqualTo("PROVIDER_STATE_INDETERMINATE");
            assertThat(verifications.status(application).materialSatisfaction()).isEqualTo("PROVISIONALLY_SATISFIED_FOR_SUBMISSION");
            assertThat(verifications.status(application).providerOutcome()).isEqualTo("PROVIDER_STATE_INDETERMINATE");
            assertThat(jdbc.queryForMap("select provider,external_id,control_transition from material_upload_trigger_diagnostics where id=?", diagnostic.id()))
                .containsEntry("provider", "SYNTHETIC_REST").containsEntry("external_id", "id:resume-native")
                .containsEntry("control_transition", "CONTROL_STABLE");
            assertThat(jdbc.queryForMap("select sanitized_host,sanitized_pathname from material_upload_mutation_candidates where diagnostic_id=?", diagnostic.id()))
                .containsEntry("sanitized_host", "uploads.synthetic.test")
                .containsEntry("sanitized_pathname", "/v1/materials/:id");
            assertThat(jdbc.queryForObject("select count(*) from material_upload_byte_capabilities where authorization_id=? and fetched_at is not null", Integer.class, authorized.authorizationId())).isEqualTo(1);
            assertThat(jdbc.queryForObject("select status from applications where id=?", String.class, application)).isEqualTo("SAVED");
            assertThat(jdbc.queryForObject("select count(*) from application_status_history where application_id=?", Integer.class, application)).isZero();
        } finally {
            storage.delete(storageKey);
        }
    }

    @TestConfiguration
    static class SyntheticPolicyConfiguration {
        @Bean MaterialUploadProviderPolicy syntheticRestUploadPolicy() {
            return new MaterialUploadProviderPolicy() {
                public String provider() { return "SYNTHETIC_REST"; }
                public boolean supports(AuthorizationContext context) {
                    return context.atsType() == AtsType.CUSTOM
                        && context.formTarget().getExternalFormKey().startsWith("synthetic-rest:")
                        && context.requirement().getExternalFieldId().startsWith("id:");
                }
                public AuthorizationDescriptor authorize(AuthorizationContext context) {
                    return new AuthorizationDescriptor(provider(), "SINGLE_FILE_UPLOAD",
                        context.requirement().getExternalFieldId(), "FILE", 1);
                }
                public void validateMutationObservation(MaterialUploadAuthorization authorization,
                    String host, String sanitizedPath) {
                    if (!"uploads.synthetic.test".equals(host))
                        throw new BusinessValidationException("Synthetic provider observation is outside its boundary");
                }
            };
        }
    }
}

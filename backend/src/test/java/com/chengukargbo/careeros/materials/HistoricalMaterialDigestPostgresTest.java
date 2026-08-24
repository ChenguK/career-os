package com.chengukargbo.careeros.materials;

import static org.assertj.core.api.Assertions.assertThat;
import java.io.ByteArrayInputStream;
import java.time.OffsetDateTime;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import com.chengukargbo.careeros.materials.CareerMaterial.MaterialType;
import com.chengukargbo.careeros.materials.HistoricalMaterialDigestDtos.*;

@SpringBootTest @Transactional
class HistoricalMaterialDigestPostgresTest {
    @Autowired JdbcTemplate jdbc;@Autowired CareerMaterialStorage storage;
    @Autowired HistoricalMaterialDigestVerificationService service;

    @Test void digestPersistsIdempotentlyWithoutChangingMaterialOrApprovalVersionIdentity() throws Exception {
        byte[] bytes="sanitized historical resume fixture".getBytes();String key=storage.store(new ByteArrayInputStream(bytes));
        try {
            Long profile=jdbc.queryForObject("""
                insert into applicant_profiles(profile_key,first_name,last_name,email,preferred_work_arrangement,
                  salary_currency,verified,created_at,updated_at)
                values('PRIMARY','Fixture','Applicant','fixture@example.test','UNKNOWN','USD',false,now(),now())
                on conflict(profile_key) do update set profile_key=excluded.profile_key returning id
                """,Long.class);
            OffsetDateTime version=OffsetDateTime.parse("2026-08-20T12:00:00Z");
            Long material=jdbc.queryForObject("""
                insert into career_materials(applicant_profile_id,material_type,display_name,original_filename,
                  storage_key,mime_type,file_size,active,version_label,created_at,updated_at,content_sha256)
                values(?,'RESUME','Fixture resume','fixture.pdf',?,'application/pdf',?,true,'v1',? - interval '1 day',?,null)
                returning id
                """,Long.class,profile,key,bytes.length,version,version);
            Long job=jdbc.queryForObject("insert into job_opportunities(position_title,remote_type,salary_currency,priority,created_at,updated_at) values('Digest fixture','REMOTE','USD',3,now(),now()) returning id",Long.class);
            Long application=jdbc.queryForObject("insert into applications(job_opportunity_id,status,cover_letter_needed,resume_material_id,created_at,updated_at) values(?,'SAVED',false,?,now(),now()) returning id",Long.class,job,material);
            Long target=jdbc.queryForObject("insert into application_form_targets(application_id,normalized_form_url,identity_source,last_confirmed_at,created_at,updated_at) values(?,'https://example.test/digest','USER',now(),now(),now()) returning id",Long.class,application);
            Long session=jdbc.queryForObject("insert into application_preparation_sessions(application_id,form_target_id,state,started_at,last_progress_at,current_page,checkpoint,checkpoint_snapshot_hash,created_at,updated_at) values(?,?,'WAITING_FOR_USER',now(),now(),'application','questions-reviewed',repeat('a',64),now(),now()) returning id",Long.class,application,target);
            Long snapshot=jdbc.queryForObject("insert into form_observation_snapshots(form_target_id,preparation_session_id,sequence_number,snapshot_fingerprint,observed_at,created_at) values(?,?,1,repeat('a',64),now(),now()) returning id",Long.class,target,session);
            Long approval=jdbc.queryForObject("insert into preparation_approvals(application_id,session_id,snapshot_id,snapshot_fingerprint,schema_version,plan_hash,version_number,approval_source,approved_at,created_at) values(?,?,?,repeat('a',64),'1',repeat('b',64),1,'USER',now(),now()) returning id",Long.class,application,session,snapshot);
            jdbc.update("""
                insert into preparation_approval_items(approval_id,item_kind,external_id,required,input_type,
                  authority_source,readiness_state,blocking,material_id,material_type,material_storage_key,
                  material_file_size,material_updated_at,display_order)
                values(?,'UPLOAD','_systemfield_resume',true,'UPLOAD_RESUME','APPLICATION_SELECTION','READY',false,
                  ?,'RESUME',?,?,?,0)
                """,approval,material,key,bytes.length,version);
            long uploadBefore=jdbc.queryForObject("select count(*) from material_upload_authorizations",Long.class);
            long restorationBefore=jdbc.queryForObject("select count(*) from text_restoration_authorizations",Long.class);
            long executionBefore=jdbc.queryForObject("select count(*) from preparation_execution_authorizations",Long.class);
            long plansBefore=jdbc.queryForObject("select count(*) from approved_field_plans",Long.class);
            long lifecycleBefore=jdbc.queryForObject("select count(*) from application_status_history",Long.class);
            String versionIdentity=service.status(material).versionIdentity();
            VerifyRequest request=new VerifyRequest(MaterialType.RESUME,versionIdentity,(long)bytes.length,version);

            VerifyResponse first=service.verify(material,request);
            VerifyResponse second=service.verify(material,request);

            assertThat(first.result()).isEqualTo(VerificationResult.BACKFILLED);
            assertThat(second.result()).isEqualTo(VerificationResult.VERIFIED_UNCHANGED);
            assertThat(second.contentSha256()).isEqualTo(first.contentSha256()).matches("[0-9a-f]{64}");
            assertThat(jdbc.queryForObject("select content_sha256 from career_materials where id=?",String.class,material)).isEqualTo(first.contentSha256());
            assertThat(jdbc.queryForObject("select updated_at from career_materials where id=?",OffsetDateTime.class,material).toInstant()).isEqualTo(version.toInstant());
            assertThat(jdbc.queryForObject("select material_updated_at from preparation_approval_items where approval_id=?",OffsetDateTime.class,approval).toInstant()).isEqualTo(version.toInstant());
            assertThat(jdbc.queryForObject("select count(*) from material_upload_authorizations",Long.class)).isEqualTo(uploadBefore);
            assertThat(jdbc.queryForObject("select count(*) from text_restoration_authorizations",Long.class)).isEqualTo(restorationBefore);
            assertThat(jdbc.queryForObject("select count(*) from preparation_execution_authorizations",Long.class)).isEqualTo(executionBefore);
            assertThat(jdbc.queryForObject("select count(*) from approved_field_plans",Long.class)).isEqualTo(plansBefore);
            assertThat(jdbc.queryForObject("select count(*) from application_status_history",Long.class)).isEqualTo(lifecycleBefore);
            assertThat(jdbc.queryForObject("select status from applications where id=?",String.class,application)).isEqualTo("SAVED");
        } finally { storage.delete(key); }
    }
}

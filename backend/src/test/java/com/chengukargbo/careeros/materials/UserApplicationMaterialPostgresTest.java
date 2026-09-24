package com.chengukargbo.careeros.materials;

import static org.assertj.core.api.Assertions.assertThat;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest @Transactional
class UserApplicationMaterialPostgresTest {
 @Autowired JdbcTemplate jdbc;
 @Test void applicationUserPdfWithImmutableLineageSatisfiesProductionConstraint(){
  Long profile=jdbc.queryForObject("select id from applicant_profiles order by id limit 1",Long.class);
  Long job=jdbc.queryForObject("insert into job_opportunities(position_title,remote_type,salary_currency,priority,created_at,updated_at) values('User material fixture','REMOTE','USD',3,now(),now()) returning id",Long.class);
  Long app=jdbc.queryForObject("insert into applications(job_opportunity_id,status,cover_letter_needed,created_at,updated_at) values(?,'SAVED',true,now(),now()) returning id",Long.class,job);
  Long material=jdbc.queryForObject("""
   insert into career_materials(applicant_profile_id,application_id,material_type,display_name,original_filename,
     storage_key,mime_type,file_size,content_sha256,active,artifact_scope,version_label,generation_lineage_json,created_at,updated_at)
   values(?,?,'COVER_LETTER','Cover Letter','Applicant_Cover_Letter.pdf',gen_random_uuid()::text,
     'application/pdf',42,repeat('a',64),true,'APPLICATION_USER','User authored','{"authorship":"USER"}',now(),now()) returning id
   """,Long.class,profile,app);
  assertThat(jdbc.queryForMap("select application_id,artifact_scope,mime_type,content_sha256 from career_materials where id=?",material))
   .containsEntry("application_id",app).containsEntry("artifact_scope","APPLICATION_USER")
   .containsEntry("mime_type","application/pdf").containsEntry("content_sha256","a".repeat(64));
 }
}

package com.chengukargbo.careeros.materials;
import static org.assertj.core.api.Assertions.*;
import java.util.*;
import java.io.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import com.chengukargbo.careeros.preparation.*;
import com.chengukargbo.careeros.profile.*;

/** New applications and material bytes only. Every database change rolls back. */
@SpringBootTest @Transactional
class ApplicationResumeSelectionPostgresTest {
 @Autowired JdbcTemplate jdbc;@Autowired ApplicationResumeSelectionService selections;
 @Autowired CareerMaterialRepository materials;@Autowired ApplicantProfileRepository profiles;
 @Autowired CareerMaterialStorage storage;@Autowired jakarta.persistence.EntityManager entities;
 @Autowired AtsPreparationPlanService plans;
 Long app,snapshot;List<String> keys=new ArrayList<>();
 @BeforeEach void setup(){
  jdbc.update("""
      insert into applicant_profiles(profile_key,first_name,last_name,email,verified,last_verified_at)
      values('PRIMARY','Synthetic','Applicant','synthetic@example.invalid',true,now()) on conflict do nothing
      """);
  Long job=jdbc.queryForObject("insert into job_opportunities(position_title,remote_type,salary_currency,priority,created_at,updated_at) values('Resume selection fixture','REMOTE','USD',3,now(),now()) returning id",Long.class);
  app=jdbc.queryForObject("insert into applications(job_opportunity_id,status,cover_letter_needed,created_at,updated_at) values(?,'SAVED',false,now(),now()) returning id",Long.class,job);
  Long target=jdbc.queryForObject("insert into application_form_targets(application_id,normalized_form_url,external_form_key,identity_source,last_confirmed_at,created_at,updated_at) values(?,'https://example.test/jobs/resume','fixture:resume','ADAPTER',now(),now(),now()) returning id",Long.class,app);
  Long session=jdbc.queryForObject("insert into application_preparation_sessions(application_id,form_target_id,state,started_at,last_progress_at,created_at,updated_at) values(?,?,'WAITING_FOR_MATERIAL',now(),now(),now(),now()) returning id",Long.class,app,target);
  snapshot=jdbc.queryForObject("insert into form_observation_snapshots(form_target_id,preparation_session_id,sequence_number,snapshot_fingerprint,observed_at,created_at) values(?,?,1,repeat('a',64),now(),now()) returning id",Long.class,target,session);
  jdbc.update("insert into observed_material_requirements(snapshot_id,external_field_id,material_type,field_label,required,accept_types,display_order,page_key) values(?,'resume','RESUME','Resume',true,'.pdf',0,'application')",snapshot);
 }
 @AfterEach void cleanup()throws Exception{for(String key:keys)storage.delete(key);}
 CareerMaterial material(String name,String mime)throws Exception{
  byte[] bytes="%PDF-1.7 isolated resume integrity fixture".getBytes();String key=storage.store(new ByteArrayInputStream(bytes));keys.add(key);
  var profile=profiles.findByProfileKey(ApplicantProfile.PRIMARY_PROFILE_KEY).orElseThrow();
  return materials.saveAndFlush(new CareerMaterial(profile,"Fixture résumé",name,key,mime,bytes.length,HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes)),null,null,null,null));
 }
 @Autowired com.chengukargbo.careeros.resume.ResumeRoutingService routing;

 @Test void tailorsFullStackFixtureSelectsOnceWithoutEmployerAuthority()throws Exception{
  jdbc.update("update job_opportunities set position_title='Full-Stack Software Engineer' where id=(select job_opportunity_id from applications where id=?)",app);
  var material=material("software.pdf","application/pdf");
  var other=material("admin.pdf","application/pdf");
  var incompatible=material("software.docx","application/vnd.openxmlformats-officedocument.wordprocessingml.document");
  var software=new com.chengukargbo.careeros.resume.ResumeRouting.Profile(
      "Software Engineering",List.of(),List.of("Full-Stack Development"),List.of());
  routing.save(material.getId(),software);
  routing.save(incompatible.getId(),software);
  routing.save(other.getId(),new com.chengukargbo.careeros.resume.ResumeRouting.Profile(
      "Administrative Operations",List.of(),List.of(),List.of()));
  var pending=applications.findById(app).orElseThrow();
  assertThat(selections.previewResume(pending)).isEqualTo(new ApplicationResumeSelectionService.PreviewResume("software.pdf",true));
  assertThat(selections.current(app).selectedMaterialId()).isNull();
  selections.selectAutomatically(app);
  selections.selectAutomatically(app);
  entities.clear();
  assertThat(selections.current(app).selectedMaterialId()).isEqualTo(material.getId());
  assertThat(selections.previewResume(applications.findById(app).orElseThrow())).isEqualTo(
      new ApplicationResumeSelectionService.PreviewResume("software.pdf",false));
  assertThat(plans.get(app).items()).anyMatch(i->"UPLOAD_RESUME".equals(i.inputType())
      &&i.status()==AtsPreparationPlanDtos.ItemStatus.READY&&material.getId().equals(i.artifactId()));
  assertThat(jdbc.queryForList("select selection_reason from application_resume_selection_events where application_id=?",String.class,app))
      .singleElement().asString().contains("Automatic","Software Engineering");
  assertThat(jdbc.queryForObject("select count(*) from submission_authorizations where application_id=?",Long.class,app)).isZero();
  assertThat(jdbc.queryForObject("select count(*) from material_upload_authorizations where application_id=?",Long.class,app)).isZero();
 }

 @Autowired CareerMaterialService library;
 @Autowired com.chengukargbo.careeros.applications.ApplicationRepository applications;

 @Test void missingFileIsUnavailableWithoutChangingTheRecord() throws Exception {
  var resume=material("missing.pdf","application/pdf");
  storage.delete(resume.getStorageKey());
  assertThat(library.list()).anyMatch(row->row.id().equals(resume.getId())&&!row.fileAvailable());
 }

 @Test void libraryDeletionKeepsSelectionHistoryAndClearsAnUnapprovedSelection() throws Exception {
  var resume=material("deletion.pdf","application/pdf");
  library.rename(resume.getId(),"Renamed fixture");
  library.deactivate(resume.getId());
  assertThat(library.restore(resume.getId()).displayName()).isEqualTo("Renamed fixture");
  selections.select(app,new ApplicationResumeSelectionService.Select(resume.getId(),null,true));
  library.setDefault(resume.getId());
  assertThat(library.deletionImpact(resume.getId()).selectionEvents()).isEqualTo(1);
  library.delete(resume.getId());
  entities.clear();
  assertThat(library.list()).noneMatch(row->row.id().equals(resume.getId()));
  assertThat(selections.current(app).selectedMaterialId()).isNull();
  assertThat(materials.findById(resume.getId()).orElseThrow().getDeletedAt()).isNotNull();
  assertThat(jdbc.queryForObject("select count(*) from application_resume_selection_events where selected_material_id=?",Long.class,resume.getId())).isEqualTo(1);
  assertThat(profiles.findByProfileKey(ApplicantProfile.PRIMARY_PROFILE_KEY).orElseThrow().getDefaultResumeMaterial()).isNull();
 }

 @Test void replacementUsesNewIdentityAndKeepsPriorRoutingForReview() throws Exception {
  var old=material("original.pdf","application/pdf");
  var profile=new com.chengukargbo.careeros.resume.ResumeRouting.Profile(
      "Software Engineering",List.of(),List.of(),List.of());
  routing.save(old.getId(),profile);
  byte[] content;
  try(var document=new org.apache.poi.xwpf.usermodel.XWPFDocument(); var bytes=new ByteArrayOutputStream()){
   document.createParagraph().createRun().setText("Synthetic résumé with Java experience");
   document.write(bytes);
   content=bytes.toByteArray();
  }
  var file=new org.springframework.mock.web.MockMultipartFile("file","replacement.docx",null,content);
  var replaced=library.replace(old.getId(),file);
  var newMaterial=materials.findById(replaced.id()).orElseThrow();
  keys.add(newMaterial.getStorageKey());
  assertThat(replaced.id()).isNotEqualTo(old.getId());
  assertThat(old.isActive()).isFalse();
  assertThat(replaced.routing().current()).isFalse();
  assertThat(routing.approved(newMaterial)).isNull();
  assertThat(routing.analyze(replaced.id()).approved()).isEqualTo(profile);
  assertThat(library.download(replaced.id()).content()).isEqualTo(content);
 }

 @Test void strongApprovalMergesSavedRoutingAndIsIdempotent() throws Exception {
  byte[] content;
  try(var document=new org.apache.poi.xwpf.usermodel.XWPFDocument(); var bytes=new ByteArrayOutputStream()){
   for(String line:List.of("Synthetic Applicant","EXPERIENCE","Fixture Corp | Software Engineer | Remote | 2024 - Present",
       "- Maintained a MERN application and updated user interfaces.","SKILLS","Playwright, React"))
    document.createParagraph().createRun().setText(line);
   document.write(bytes);
   content=bytes.toByteArray();
  }
  var file=new org.springframework.mock.web.MockMultipartFile("file","strong.docx",null,content);
  var row=library.upload(file,"Strong fixture",null,null,null,null);
  var material=materials.findById(row.id()).orElseThrow();
  keys.add(material.getStorageKey());
  routing.save(row.id(),new com.chengukargbo.careeros.resume.ResumeRouting.Profile(
      "Existing family",List.of(),List.of(),List.of("Existing title")));
  var first=routing.addStrong(row.id());
  assertThat(first.added()).isTrue();
  assertThat(first.profile().primaryFamily()).isEqualTo("Existing family");
  assertThat(first.profile().titles()).contains("Existing title","Full-Stack Developer")
      .doesNotContain("Software QA Analyst","Application Support Specialist");
  assertThat(routing.addStrong(row.id()).added()).isFalse();
  assertThat(library.list().stream().filter(resume->resume.id().equals(row.id())).findFirst().orElseThrow().routing().titles())
      .containsExactlyElementsOf(first.profile().titles());
 }

 @Test void equalMatchesRequireReviewAndExplicitChoiceStaysSelected()throws Exception{
  jdbc.update("update job_opportunities set position_title='Software Developer' where id=(select job_opportunity_id from applications where id=?)",app);
  var first=material("first.pdf","application/pdf");
  var second=material("second.pdf","application/pdf");
  var profile=new com.chengukargbo.careeros.resume.ResumeRouting.Profile(
      "Software Engineering",List.of(),List.of(),List.of());
  routing.save(first.getId(),profile);
  routing.save(second.getId(),profile);
  selections.selectAutomatically(app);
  assertThat(selections.current(app).selectedMaterialId()).isNull();
  selections.select(app,new ApplicationResumeSelectionService.Select(second.getId(),null,true));
  selections.selectAutomatically(app);
  assertThat(selections.current(app).selectedMaterialId()).isEqualTo(second.getId());
 }

 @Test void selectionPersistsWithoutDuplicateOrProviderAuthorityAndPlanAgrees()throws Exception{
  var m=material("fixture.pdf","application/pdf");long before=jdbc.queryForObject("select count(*) from career_materials",Long.class);
  assertThat(selections.current(app).choices()).anyMatch(c->c.id().equals(m.getId())&&c.eligible()&&!c.selected());
  selections.select(app,new ApplicationResumeSelectionService.Select(m.getId(),null,true));entities.clear();
  assertThat(selections.current(app).ready()).isTrue();
  assertThat(plans.get(app).items()).anyMatch(i->"UPLOAD_RESUME".equals(i.inputType())&&i.status()==AtsPreparationPlanDtos.ItemStatus.READY&&m.getId().equals(i.artifactId()));
  selections.select(app,new ApplicationResumeSelectionService.Select(m.getId(),m.getId(),true));
  assertThat(jdbc.queryForObject("select count(*) from application_resume_selection_events where application_id=?",Long.class,app)).isEqualTo(1);
  assertThat(jdbc.queryForObject("select count(*) from career_materials",Long.class)).isEqualTo(before);
  for(String table:List.of("material_upload_authorizations","material_upload_results","submission_authorizations","submission_attempt_results"))assertThat(jdbc.queryForObject("select count(*) from "+table+" where application_id=?",Long.class,app)).isZero();
 }
 @Test void selectionAndReplacementRequireConfirmationAndExactPreviousId()throws Exception{
  var first=material("first.pdf","application/pdf");var next=material("next.pdf","application/pdf");
  assertThatThrownBy(()->selections.select(app,new ApplicationResumeSelectionService.Select(first.getId(),null,false))).hasMessageContaining("Confirm");
  selections.select(app,new ApplicationResumeSelectionService.Select(first.getId(),null,true));
  assertThatThrownBy(()->selections.select(app,new ApplicationResumeSelectionService.Select(next.getId(),null,true))).hasMessageContaining("changed");
  selections.select(app,new ApplicationResumeSelectionService.Select(next.getId(),first.getId(),true));
  assertThat(selections.current(app).selectedMaterialId()).isEqualTo(next.getId());assertThat(first.isActive()).isTrue();
 }
 @Test void employerMimeAndCorruptStorageFailClosed()throws Exception{
  var incompatible=material("resume.docx","application/vnd.openxmlformats-officedocument.wordprocessingml.document");
  assertThatThrownBy(()->selections.select(app,new ApplicationResumeSelectionService.Select(incompatible.getId(),null,true))).hasMessageContaining("format");
  var valid=material("resume.pdf","application/pdf");storage.delete(valid.getStorageKey());
  assertThatThrownBy(()->selections.select(app,new ApplicationResumeSelectionService.Select(valid.getId(),null,true))).hasMessageContaining("integrity");
 }
 @Test void archivedMaterialsCannotBeSelected()throws Exception{
  var m=material("resume.pdf","application/pdf");jdbc.update("update career_materials set active=false where id=?",m.getId());entities.clear();
  assertThatThrownBy(()->selections.select(app,new ApplicationResumeSelectionService.Select(m.getId(),null,true))).hasMessageContaining("not available");
 }
 @Test void selectionDoesNotTouchCoverLettersOrLiveApplications()throws Exception{
  Long sentinelJob=jdbc.queryForObject("insert into job_opportunities(position_title,remote_type,salary_currency,priority,created_at,updated_at) values('Synthetic preserved application','REMOTE','USD',3,now(),now()) returning id",Long.class);
  Long sentinel=jdbc.queryForObject("insert into applications(job_opportunity_id,status,application_date,cover_letter_needed,created_at,updated_at) values(?,'APPLIED',current_date,false,now(),now()) returning id",Long.class,sentinelJob);
  var cover=material("preserved-cover.pdf","application/pdf");jdbc.update("update career_materials set material_type='COVER_LETTER' where id=?",cover.getId());entities.clear();
  String live=jdbc.queryForObject("select md5(row_to_json(a)::text) from applications a where id=?",String.class,sentinel);
  String coverBefore=jdbc.queryForObject("select md5(row_to_json(m)::text) from career_materials m where id=?",String.class,cover.getId());
  var m=material("resume.pdf","application/pdf");selections.select(app,new ApplicationResumeSelectionService.Select(m.getId(),null,true));
  assertThat(jdbc.queryForObject("select md5(row_to_json(m)::text) from career_materials m where id=?",String.class,cover.getId())).isEqualTo(coverBefore);
  assertThat(jdbc.queryForObject("select md5(row_to_json(a)::text) from applications a where id=?",String.class,sentinel)).isEqualTo(live);
 }
}

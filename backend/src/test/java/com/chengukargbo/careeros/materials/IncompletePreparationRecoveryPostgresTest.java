package com.chengukargbo.careeros.materials;
import com.chengukargbo.careeros.preparation.*;

import static org.assertj.core.api.Assertions.*;
import java.util.*;
import java.io.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import com.chengukargbo.careeros.materials.*;
import com.chengukargbo.careeros.profile.*;
import com.chengukargbo.careeros.batch.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT) @Transactional
class IncompletePreparationRecoveryPostgresTest {
 @org.springframework.boot.test.web.server.LocalServerPort int port;
 @org.springframework.test.context.bean.override.mockito.MockitoBean ApplicationBatchProcessorService processor;
 @Autowired JdbcTemplate jdbc;@Autowired jakarta.persistence.EntityManager entities;
 @Autowired PreparationApprovalService approvals;@Autowired ApplicationExecutionOperationService executions;
 @Autowired ProviderUploadReadinessService readiness;@Autowired ApplicationResumeSelectionService selections;
 @Autowired CareerMaterialRepository materials;@Autowired ApplicantProfileRepository profiles;@Autowired CareerMaterialStorage storage;
 @Autowired com.chengukargbo.careeros.resume.ResumeRoutingService routing;
 @Autowired ApplicationBatchService batches;@Autowired PreparationNextBoundaryService boundaries;
 @Autowired com.chengukargbo.careeros.applications.ManualSubmissionService manual;
 Long app,job,session,snapshot,oldApproval;List<String> keys=new ArrayList<>();
 @BeforeEach void fixture(){
  assertThat(jdbc.queryForObject("select current_database()",String.class)).startsWith("career_os_dry_run_");
  Long company=jdbc.queryForObject("insert into companies(name) values(?) returning id",Long.class,"Synthetic blocked preparation "+UUID.randomUUID());
  String url="https://jobs.ashbyhq.com/fixture/00000000-0000-4000-8000-000000000204";
  job=jdbc.queryForObject("insert into job_opportunities(company_id,position_title,job_description,remote_type,salary_currency,priority,application_url,created_at,updated_at) values(?,'204 Fixture Full-Stack Engineer','Synthetic software role. Remote.','REMOTE','USD',3,?,now(),now()) returning id",Long.class,company,url);
  app=jdbc.queryForObject("insert into applications(job_opportunity_id,status,cover_letter_needed,notes,created_at,updated_at) values(?,'SAVED',false,'Existing applicant note',now(),now()) returning id",Long.class,job);
  jdbc.update("insert into application_locks(application_id,lock_state,changed_at,reason,created_at,updated_at) values(?,'NOT_SUBMITTED',now(),'fixture',now(),now())",app);
  jdbc.update("insert into application_automation(application_id,state,submission_mode,ats_type,approved_for_prep_at,created_at,updated_at) values(?,'APPROVED_FOR_PREP','PREPARE_ONLY','UNKNOWN',now(),now(),now())",app);
  Long target=jdbc.queryForObject("insert into application_form_targets(application_id,normalized_form_url,external_form_key,identity_source,last_confirmed_at,created_at,updated_at) values(?,?,'ashby:fixture:00000000-0000-4000-8000-000000000204','ADAPTER',now(),now(),now()) returning id",Long.class,app,url);
  session=jdbc.queryForObject("insert into application_preparation_sessions(application_id,form_target_id,state,resume_state,checkpoint,checkpoint_snapshot_hash,started_at,last_progress_at,created_at,updated_at) values(?,?,'WAITING_FOR_USER','PREPARING_FIELDS','fixture',repeat('a',64),'2026-10-29 18:35:09+00',now(),now(),now()) returning id",Long.class,app,target);
  snapshot=jdbc.queryForObject("insert into form_observation_snapshots(form_target_id,preparation_session_id,sequence_number,snapshot_fingerprint,observed_at,created_at) values(?,?,1,repeat('a',64),now(),now()) returning id",Long.class,target,session);
  jdbc.update("insert into observed_material_requirements(snapshot_id,external_field_id,material_type,field_label,required,accept_types,display_order,page_key) values(?,'_systemfield_resume','RESUME','Resume',false,'.pdf',0,'application')",snapshot);
  oldApproval=approvals.approve(app,new PreparationApprovalDtos.ApproveRequest(approvals.status(app).currentPlanHash(),true)).approvalId();
 }
 @AfterEach void cleanup()throws Exception{for(String key:keys)storage.delete(key);}
 void noMatch(){jdbc.update("update job_opportunities set position_title='qzx204isolated',job_description='qzx204isolated' where id=?",job);entities.clear();}
 CareerMaterial match()throws Exception{
  var bytes="%PDF-1.7 synthetic approved resume".getBytes();var key=storage.store(new ByteArrayInputStream(bytes));keys.add(key);
  var profile=profiles.findByProfileKey(ApplicantProfile.PRIMARY_PROFILE_KEY).orElseThrow();
  var material=materials.saveAndFlush(new CareerMaterial(profile,"204 Fixture résumé","204-fixture.pdf",key,"application/pdf",bytes.length,HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes)),null,null,null,null));
  routing.save(material.getId(),new com.chengukargbo.careeros.resume.ResumeRouting.Profile("Software Engineering",List.of("204 Fixture Full-Stack Engineer"),List.of("Full-Stack Development"),List.of()));
  return material;
 }
 Long historicalBlock(){
  Long batch=jdbc.queryForObject("insert into automation_batches(status,human_availability_mode,created_at,updated_at,completed_at) values('COMPLETED','ASK_EACH_TIME',now(),now(),now()) returning id",Long.class);
  jdbc.update("insert into application_batch_items(batch_id,application_id,queue_order,state,result_code,safe_reason,updated_at) values(?,?,1,'BLOCKED','PROVIDER_SUBMISSION_UNSUPPORTED','Historical fixture blocker',now())",batch,app);
  return batch;
 }
 @Test void optionalMissingResumeDoesNotMakeAshbyUnsupported(){
  var scope=readiness.getFull(app);assertThat(scope.provider()).isEqualTo("ASHBY");assertThat(scope.documents()).isEmpty();
  var review=executions.review(app);assertThat(review.providerCapability()).isEqualTo("VERIFIED");assertThat(review.canAuthorize()).isFalse();
  assertThat(review.blockers()).noneMatch(value->value.contains("cannot currently execute verified final submission"));
  assertThat(jdbc.queryForObject("select count(*) from submission_authorizations where application_id=?",Integer.class,app)).isZero();
 }
 @Test void unknownFormEvidenceIsNotUnsupported(){
  jdbc.update("update application_form_targets set external_form_key='unverified' where application_id=?",app);entities.clear();
  assertThat(executions.review(app).providerCapability()).isEqualTo("UNKNOWN");
 }
 @Test void unknownProviderDoesNotInventALinkCorrection() throws Exception {
  match(); selections.resolve(app);
  approvals.approve(app,new PreparationApprovalDtos.ApproveRequest(approvals.status(app).currentPlanHash(),true));
  historicalBlock();
  jdbc.update("update application_form_targets set external_form_key='unverified' where application_id=?",app);
  entities.clear();
  assertThat(batches.applicantAction(app,boundaries.get(app)).kind()).isNotEqualTo("EDIT_LINK");
 }
 @Test void repeatedUnchangedBlockedStartsCreateNoEquivalentBatches(){
  noMatch();Long historical=historicalBlock();
  for(int n=0;n<2;n++)assertThatThrownBy(()->batches.create(List.of(app),true,true,true)).hasMessageContaining("résumé");
  assertThat(batches.applicantAction(app,boundaries.get(app)).kind()).isEqualTo("EDIT_MATERIALS");
  assertThat(jdbc.queryForObject("select count(*) from application_batch_items where application_id=?",Integer.class,app)).isEqualTo(1);
  assertThat(jdbc.queryForObject("select result_code from application_batch_items where batch_id=?",String.class,historical)).isEqualTo("PROVIDER_SUBMISSION_UNSUPPORTED");
 }
 @Test void approvedMatchReconcilesWithFreshConsentAndKeepsOldApproval()throws Exception{
  var material=match();historicalBlock();
  assertThat(selections.resolve(app).selectedMaterialId()).isEqualTo(material.getId());
  assertThat(approvals.status(app).status()).isEqualTo(PreparationApprovalDtos.Status.STALE);
  var batch=batches.create(List.of(app),true,true,true);batches.start(batch.id());var claim=batches.claimNext(batch.id());
  var dispatch=batches.executeApproved(batch.id(),claim.item().id(),new ApplicationBatchService.FieldAuthorityRequest(claim.claimToken()));
  assertThat(dispatch.state()).isNotEqualTo("UNSUPPORTED");assertThat(dispatch.operationId()).isNull();
  batches.report(batch.id(),claim.item().id(),new com.chengukargbo.careeros.batch.ApplicationBatchDtos.ReportRequest(claim.claimToken(),com.chengukargbo.careeros.batch.ApplicationBatchItem.State.BLOCKED,null,"PREPARATION_RECONCILIATION_REQUIRED","The fixture has no executable answer contract",null));
  assertThat(batches.applicantAction(app,boundaries.get(app)).kind()).isEqualTo("NONE");
  assertThatThrownBy(()->batches.create(List.of(app),true,true,true)).hasMessageContaining("approved preparation");
  assertThat(jdbc.queryForObject("select count(*) from application_batch_items where application_id=?",Integer.class,app)).isEqualTo(2);
  assertThat(jdbc.queryForObject("select count(*) from preparation_approvals where application_id=?",Integer.class,app)).isEqualTo(2);
  assertThat(jdbc.queryForObject("select count(*) from preparation_approval_items where approval_id=? and material_id is not null",Integer.class,oldApproval)).isZero();
  assertThat(readiness.getFull(app).documents()).singleElement().extracting(ProviderUploadReadinessService.Document::materialId).isEqualTo(material.getId());
  assertThat(jdbc.queryForObject("select count(*) from submission_authorizations where application_id=?",Integer.class,app)).isZero();
 }
 @Test void unchangedDocumentFreePlanDoesNotOfferEquivalentBlockedStarts(){
  var prior=historicalBlock();jdbc.update("update application_batch_items set result_code='MATERIAL_SCOPE_EMPTY' where batch_id=?",prior);
  jdbc.update("delete from observed_material_requirements where snapshot_id=?",snapshot);entities.clear();
  assertThat(batches.applicantAction(app,boundaries.get(app)).kind()).isEqualTo("NONE");
  assertThatThrownBy(()->batches.create(List.of(app),true,true,true)).hasMessageContaining("document");
  assertThat(jdbc.queryForObject("select count(*) from application_batch_items where application_id=?",Integer.class,app)).isEqualTo(1);
 }
 @Test void missingSelectedFileReturnsToMaterialResolution()throws Exception{
  var material=match();selections.resolve(app);storage.delete(material.getStorageKey());
  assertThat(selections.selectionNeeded(app)).isTrue();
  assertThat(batches.applicantAction(app,boundaries.get(app)).kind()).isEqualTo("EDIT_MATERIALS");
  assertThatThrownBy(()->batches.create(List.of(app),true,true,true)).hasMessageContaining("résumé");
 }
 @Test void headedEditorResolvesMaterialsThenStartsOnlyOneNewRun()throws Exception{
  match();historicalBlock();entities.flush();
  org.springframework.test.context.transaction.TestTransaction.flagForCommit();org.springframework.test.context.transaction.TestTransaction.end();
  var root=java.nio.file.Path.of(System.getProperty("user.dir")).toAbsolutePath();if(root.endsWith("backend"))root=root.getParent();
  var process=new ProcessBuilder(System.getenv().getOrDefault("CAREEROS_WORKER_NODE","node"),root.resolve("scripts/unified-editor-e2e.mjs").toString(),Integer.toString(port),app.toString(),job.toString(),"materials").directory(root.toFile()).redirectError(ProcessBuilder.Redirect.INHERIT).start();
  try{
   assertThat(process.waitFor(90,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
   var output=new String(process.getInputStream().readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);
   assertThat(process.exitValue()).as(output).isZero();assertThat(output).contains("VERIFIED_HEADED_MATERIAL_RECONCILIATION_AND_SINGLE_AUTHORIZED_START");
   assertThat(jdbc.queryForObject("select count(*) from application_batch_items where application_id=?",Integer.class,app)).isEqualTo(2);
   assertThat(jdbc.queryForObject("select count(*) from application_execution_operations where application_id=?",Integer.class,app)).isZero();
   assertThat(jdbc.queryForObject("select count(*) from submission_authorizations where application_id=?",Integer.class,app)).isZero();
  }finally{process.destroyForcibly();for(Long id:jdbc.queryForList("select id from automation_batches where id in (select batch_id from application_batch_items where application_id=?) and status in ('RUNNING','PAUSED','CREATED')",Long.class,app))batches.cancel(id);org.springframework.test.context.transaction.TestTransaction.start();}
 }
 @Test void manualSubmissionKeepsHistoryAndUsesApplicantReportedDateAndNotes(){
  Long historical=historicalBlock();jdbc.update("update application_preparation_sessions set state='FAILED' where id=?",session);entities.clear();
  var date=java.time.LocalDate.of(2026,11,30);manual.markApplied(app,date,"Applicant reports an employer confirmation page");
  assertThat(jdbc.queryForObject("select status from applications where id=?",String.class,app)).isEqualTo("APPLIED");
  assertThat(jdbc.queryForObject("select application_date from applications where id=?",java.time.LocalDate.class,app)).isEqualTo(date);
  assertThat(jdbc.queryForObject("select notes from applications where id=?",String.class,app)).contains("Existing applicant note","Applicant reports");
  assertThat(jdbc.queryForObject("select state from application_preparation_sessions where id=?",String.class,session)).isEqualTo("FAILED");
  var next=batches.create(List.of(app),true,true);batches.start(next.id());assertThat(batches.claimNext(next.id())).isNull();
  assertThat(jdbc.queryForObject("select result_code from application_batch_items where batch_id=?",String.class,next.id())).isIn("ALREADY_APPLIED","MANUALLY_SUBMITTED");
  assertThat(jdbc.queryForObject("select count(*) from application_execution_operations where application_id=?",Integer.class,app)).isZero();
  assertThat(jdbc.queryForObject("select count(*) from provider_upload_operations where application_id=?",Integer.class,app)).isZero();
  assertThat(jdbc.queryForObject("select count(*) from preparation_approvals where id=?",Integer.class,oldApproval)).isEqualTo(1);
 }
}

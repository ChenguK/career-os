package com.chengukargbo.careeros.preparation;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.*;
import java.time.OffsetDateTime;
import java.io.*;
import java.nio.file.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.test.context.transaction.TestTransaction;
import com.chengukargbo.careeros.questions.*;
import static com.chengukargbo.careeros.preparation.AtsPreparationPlanDtos.*;

/** Committed HTTP fixtures must run in a disposable database, never the applicant database. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties="careeros.intelligence.provider=CONTROLLED_188")
@Import(WorkflowDryRunPostgresTest.Contracts.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class WorkflowDryRunPostgresTest extends ProviderUploadOperationPostgresTest {
 @LocalServerPort int port;
 boolean productionGreenhouse;
 @Autowired org.springframework.context.ApplicationContext fixtureContext;
 void useRealGreenhousePlan(){Long owned=app;
  doCallRealMethod().when(covers).current(eq(app),any(),anyLong());
  if(Boolean.TRUE.equals(jdbc.queryForObject("select active from career_materials where id=?",Boolean.class,cover))&&jdbc.queryForObject("select generation_lineage_json from career_materials where id=?",String.class,cover).contains("ISOLATED_TEST_FIXTURE")){
   var profile=entities.find(com.chengukargbo.careeros.profile.ApplicantProfile.class,jdbc.queryForObject("select applicant_profile_id from career_materials where id=?",Long.class,cover));
   byte[] pdf=fixtureContext.getBean(com.chengukargbo.careeros.materials.CoverLetterArtifactRenderer.class).pdf("Dear Hiring Team, I am applying to this synthetic fixture. I build accessible software and verify form behavior.",profile,5_242_880).bytes();
   try{String key=storage.store(new ByteArrayInputStream(pdf));keys.add(key);String hash=HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(pdf));jdbc.update("update career_materials set storage_key=?,file_size=?,content_sha256=?,original_filename='Disclosed_CoverLetter.pdf',updated_at=now() where id=?",key,pdf.length,hash,cover);entities.flush();entities.clear();}catch(Exception failure){throw new IllegalStateException(failure);}
  }
  var real=fixtureContext.getAutowireCapableBeanFactory().createBean(AtsPreparationPlanService.class);when(plans.get(owned)).thenAnswer(invocation->new org.springframework.transaction.support.TransactionTemplate(transactionManager).execute(tx->real.get(owned)));plan=plans.get(owned);}
 @org.springframework.test.context.bean.override.mockito.MockitoBean com.chengukargbo.careeros.generation.AshbyJobPostingSource officialPostings;
 @Autowired GuardedSelectionPlanningService selectionPlanning;
 @Autowired ApplicationQuestionPlanSource source;
 @Autowired ObservedQuestionRepository observed;
 @Autowired FormObservationSnapshotRepository snapshots;
 @Autowired QuestionReviewService review;
 @Autowired ApplicationContinuationService decisions;
 @BeforeAll void isolatedSeed(){
  assertThat(jdbc.queryForObject("select current_database()",String.class)).startsWith("career_os_dry_run_");
  jdbc.update("insert into companies(name) values('Synthetic Workflow Employer') on conflict do nothing");
  jdbc.update("insert into applicant_profiles(profile_key,first_name,last_name,email,verified,last_verified_at) values('PRIMARY','Synthetic','Applicant','synthetic@example.invalid',true,now()) on conflict do nothing");
 }
 @TestConfiguration static class Contracts {
  @Bean com.chengukargbo.careeros.intelligence.WritingIntelligenceProvider controlledWriting(){return new com.chengukargbo.careeros.intelligence.WritingIntelligenceProvider(){
   public String id(){return "CONTROLLED_188";}public String model(){return "isolated-evidence-fixture";}public boolean available(){return true;}
   public Result generate(Request request){
    var evidence=request.evidence().stream().filter(e->e.kind().equals("APPLICANT_SUMMARY")).findFirst().orElseThrow();
    String text=request.priorDraft()==null?evidence.text():request.priorDraft();
    var claims=Arrays.stream(evidence.text().split("(?<=[.!?])\\s+")).map(sentence->new Claim(sentence,evidence.id(),sentence)).toList();
    return new Result(text,"Verified fixture summary",List.of(evidence.id()),claims,List.of(),false);
   }
  };}
  @Bean GuardedSelectionProviderContract syntheticSelections(){return new GuardedSelectionProviderContract(){
   public boolean matches(QuestionContext c){return c.provider().equals("ASHBY")&&c.jobKey().equals("isolated-workflow-176");}
   public boolean liveVerified(){return true;} public String version(){return "SYNTHETIC_176_V1";}
   public boolean supports(String type){return type.equals("SINGLE_SELECT");}public boolean explicitOptionalSkipSupported(){return false;}
  };}
 }
 void approvedQuestions(){approvedQuestions(false);}
 void approvedQuestions(boolean browser){approvedQuestions(browser,7);}
 void approvedQuestions(boolean browser,int applicationQuestions){approvedQuestions(browser,applicationQuestions,3);}
 void approvedQuestions(boolean browser,int applicationQuestions,int surveyQuestions){approvedQuestions(browser,applicationQuestions,surveyQuestions,false);}
 void approvedQuestions(boolean browser,int applicationQuestions,int surveyQuestions,boolean productionAshby){
  Long company=jdbc.queryForObject("insert into companies(name) values(?) returning id",Long.class,"Synthetic 176 "+UUID.randomUUID());jdbc.update("update job_opportunities set company_id=? where id=(select job_opportunity_id from applications where id=?)",company,app);entities.clear();
  var snapshotEntity=snapshots.findById(snapshot).orElseThrow();String classifiedUrl=jdbc.queryForObject("select normalized_form_url from application_form_targets where id=?",String.class,target);var classifiedRoute=java.net.URI.create(classifiedUrl).getPath().split("/");
  var all=new ArrayList<Item>();all.addAll(plan.items().stream().filter(i->i.kind()==ItemKind.UPLOAD||applicationQuestions==4&&i.externalId().equals("_systemfield_name")).toList());
  for(int index=0;index<applicationQuestions+surveyQuestions;index++){
   boolean survey=index>=applicationQuestions;String path=survey?"selection-"+index:(browser&&!productionAshby?"id:":"")+"answer-"+index;
   if(productionGreenhouse&&!survey)path="id:"+(index==0?"first_name":index==1?"last_name":"answer-"+index);
   var context=new QuestionContext(survey?QuestionContext.FormClassification.SURVEY:QuestionContext.FormClassification.APPLICATION,"ASHBY","isolated-workflow-176",survey?"survey-"+index:"main","section","Synthetic",path,path,"SYNTHETIC_176_V1","VERIFIED");
   var q=new ObservedQuestion(snapshotEntity,context.canonicalIdentity(),"Synthetic question "+index,survey?QuestionEnums.AnswerType.SINGLE_SELECT:browser&&index==2?QuestionEnums.AnswerType.BOOLEAN:QuestionEnums.AnswerType.TEXT,!survey,true,index,Integer.toHexString(index+1).repeat(64));if(!productionAshby&&!productionGreenhouse)q.context(context);else if(classifiedRoute[2].matches("[0-9a-f-]{36}"))q.context(new QuestionContext(QuestionContext.FormClassification.APPLICATION,"ASHBY",classifiedRoute[1]+"/"+classifiedRoute[2],"application-definition","section:0","",path,path,"ASHBY_FORM_CLASSIFICATION_V1","VERIFIED"));
   if(survey){q.add(new ObservedOption(q,"one","1","Synthetic choice",0,true));q.add(new ObservedOption(q,"two","2",browser?"Synthetic choice":"Other choice",1,true));}
   entities.persist(q);entities.flush();var owned=surveyQueue.reconcileObserved(app,q,null,survey?QuestionEnums.Classification.SENSITIVE:QuestionEnums.Classification.CONTEXTUAL,false);
   String answer=survey?"1":browser&&index==2?"true":"Synthetic approved "+index;
   surveyQueue.answer(owned.id(),answer,q.getQuestionFingerprint());surveyQueue.approve(owned.id(),q.getQuestionFingerprint());
   if(survey){var current=source.forApplication(app).stream().filter(v->v.externalId().equals(q.getExternalQuestionId())).findFirst().orElseThrow();var projected=selectionPlanning.question(q,current);assertThat(projected.selectionBinding()).as("Applicant-reviewed survey value must produce an exact executable binding").isNotNull();all.add(projected);}
   else all.add(new Item(ItemKind.QUESTION,q.getExternalQuestionId(),q.getQuestionText(),true,q.getAnswerType().name(),"synthetic_"+index,QuestionMappingEnums.MappingState.CONFIRMED,"APPLICATION_APPROVED_ANSWER",ItemStatus.READY,false,answer,null,null,null,index));
  }
  // Match the real HTTP boundary: approvals bind database-normalized answer versions.
  entities.flush();entities.clear();
  var persisted=snapshots.findById(snapshot).orElseThrow();
  var owned=source.forApplication(app);
  all.replaceAll(item->{if(item.selectionBinding()==null)return item;var q=persisted.getQuestions().stream().filter(v->v.getExternalQuestionId().equals(item.externalId())).findFirst().orElseThrow();return selectionPlanning.question(q,owned.stream().filter(v->v.externalId().equals(item.externalId())).findFirst().orElseThrow());});
  plan=new Response(app,snapshot,plan.snapshotFingerprint(),all,new Summary(12,12,0,12,0,0,0,true,List.of()));when(plans.get(app)).thenReturn(plan);
  approval=approvals.approve(app,new PreparationApprovalDtos.ApproveRequest(approvals.currentPlanHash(app),true)).approvalId();entities.flush();
  assertThat(review.get(app).approved()).isEqualTo(applicationQuestions+surveyQuestions);
  assertThat(decisions.get(app).state()).as(decisions.get(app).details().toString()).isEqualTo(ApplicationContinuationService.State.READY_FOR_AUTHORIZATION);
 }
 @org.junit.jupiter.params.ParameterizedTest @org.junit.jupiter.params.provider.ValueSource(booleans={false,true}) void currentAnswersContinueDespiteOldUploadAndUnsupportedOptionalSurveys(boolean prepareDocuments)throws Exception{runContinuationJourney(prepareDocuments,false);}
 @Test void retryFailedPreparationStopsAtApplicantReview()throws Exception{runContinuationJourney(true,true);}
 void runContinuationJourney(boolean prepareDocuments,boolean retry)throws Exception{
  approvedQuestions(true,4);var stopped=stoppedForm(false,true);
  if(prepareDocuments){jdbc.update("update provider_upload_operations set created_at=now()-interval '7 days' where id=?",stopped.operation().id());operations.reconcile(app,stopped.operation().id());jdbc.update("update preparation_execution_authorizations set occurred_at=now()-interval '10 minutes',expires_at=now()-interval '1 second' where id=?",stopped.authorization());}

  doNothing().when(continuation).requireApplicantLedRuntime();doNothing().when(continuation).launchApplicantLed(anyLong(),anyString(),anyLong());doNothing().when(continuation).launchApprovedAnswers(anyLong(),any(),anyString());doNothing().when(continuation).launchScoped(anyLong(),any(),any());
  var oldBrowser=humanFinalization.startApplicantLed(app,true);
  Long oldSession=session,oldSnapshot=snapshot;String oldRecord=jdbc.queryForObject("select md5(to_jsonb(o)::text) from provider_upload_operations o where id=?",String.class,stopped.operation().id());
  jdbc.update("update application_preparation_sessions set state='FAILED' where id=?",oldSession);entities.clear();
  session=jdbc.queryForObject("insert into application_preparation_sessions(application_id,form_target_id,previous_session_id,state,resume_state,paused_at,started_at,last_progress_at,checkpoint_snapshot_hash,created_at,updated_at) values(?,?,?,'WAITING_FOR_USER','PREPARING_FIELDS',now(),now(),now(),repeat('b',64),now()+interval '1 second',now()) returning id",Long.class,app,target,oldSession);
  snapshot=jdbc.queryForObject("insert into form_observation_snapshots(form_target_id,preparation_session_id,sequence_number,snapshot_fingerprint,observed_at,created_at) values(?,?,2,repeat('b',64),now(),now()) returning id",Long.class,target,session);
  var next=snapshots.findById(snapshot).orElseThrow();
  for(var q:observed.findBySnapshotIdOrderByDisplayOrderAscExternalQuestionIdAsc(oldSnapshot)){var copy=new ObservedQuestion(next,q.getExternalQuestionId(),q.getQuestionText(),q.getAnswerType(),q.isRequired(),q.isActive(),q.getDisplayOrder(),q.getQuestionFingerprint());copy.context(q.getContext());for(var o:q.getOptions())copy.add(new ObservedOption(copy,o.getExternalOptionId(),o.getOptionValue(),o.getOptionLabel(),o.getDisplayOrder(),o.isActive()));entities.persist(copy);}
  jdbc.update("insert into observed_material_requirements(snapshot_id,external_field_id,material_type,field_label,required,accept_types,display_order,page_key) select ?,external_field_id,material_type,field_label,required,accept_types,display_order,page_key from observed_material_requirements where snapshot_id=?",snapshot,oldSnapshot);
  var items=plan.items().stream().map(i->i.externalId().startsWith("survey:")?new Item(i.kind(),i.externalId(),i.label(),false,i.inputType(),i.canonicalKey(),i.mappingState(),"NO_TRUSTED_ANSWER",ItemStatus.UNSUPPORTED,false,null,null,null,"Saved optional answer requires assistance",i.displayOrder()):i).toList();
  plan=new Response(app,snapshot,"b".repeat(64),items,new Summary(items.size(),6,3,6,0,3,0,true,List.of()));when(plans.get(app)).thenReturn(plan);jdbc.update("update application_automation set state='NEEDS_ANSWERS' where application_id=?",app);entities.flush();entities.clear();
  assertThat(review.get(app).approved()).isEqualTo(7);assertThat(approvals.status(app).status()).isEqualTo(PreparationApprovalDtos.Status.STALE);assertThat(decisions.get(app).action()).isEqualTo(ApplicationContinuationService.Action.CONTINUE_APPLICATION);
  String failedOperationHash=null;java.util.UUID failedOperationId=null;Long failedSession=null;
  if(retry){
   continuation.continueApprovedFields(app,new SupervisedPreparationContinuationService.ContinueFieldsRequest(approvals.currentPlanHash(app),true,true,plan.items().stream().filter(i->i.kind()==ItemKind.UPLOAD).map(i->new SupervisedPreparationContinuationService.SelectedDocument(i.artifactId(),i.artifactName())).toList()));
   var failed=operations.latest(app);entities.flush();entities.clear();jdbc.update("update provider_upload_operations set state='DISPATCHED' where id=?",failed.id());assertThat(readiness.get(app).scopeHash()).isEqualTo(failed.scopeHash());claim(failed);var row=jdbc.queryForMap("select execution_authorization_id,approved_field_plan_id from provider_upload_operations where id=?",failed.id());Long auth=((Number)row.get("execution_authorization_id")).longValue(),fieldPlan=((Number)row.get("approved_field_plan_id")).longValue();var approved=approvals.status(app);
   executions.begin(app,auth,new PreparationExecutionDtos.BeginRequest(session,approved.approvalId(),approved.approvedPlanHash()));var attempt=attempts.start(app,auth,new PreparationExecutionAttemptDtos.StartRequest(session,snapshot,approved.approvalId(),fieldPlan,approved.approvedPlanHash()));attempts.stage(app,auth,attempt.attemptId(),PreparationExecutionAttemptDtos.Stage.BROWSER_STARTED);attempts.stage(app,auth,attempt.attemptId(),PreparationExecutionAttemptDtos.Stage.PROVIDER_CONTACT_STARTED);attempts.terminal(app,auth,attempt.attemptId(),new PreparationExecutionAttemptDtos.TerminalRequest(PreparationExecutionAttemptDtos.TerminalStatus.FAILED_AFTER_CONTACT,"PREPARATION_FAILED_AFTER_CONTACT",PreparationExecutionAttemptDtos.LocalStage.PROVIDER_CONTACT,"INSPECTION_HYDRATION_INCOMPLETE"));operations.fail(app,failed.id());operations.reconcile(app,failed.id());jdbc.update("update application_preparation_sessions set state='FAILED',completed_at=now() where id=?",session);jdbc.update("update preparation_execution_authorizations set occurred_at=now()-interval '10 minutes',expires_at=now()-interval '1 second' where id=?",auth);entities.flush();entities.clear();
   failedOperationId=failed.id();failedSession=session;failedOperationHash=jdbc.queryForObject("select md5(to_jsonb(o)::text) from provider_upload_operations o where id=?",String.class,failed.id());
   when(plans.get(app)).thenAnswer(ignored->{var latest=snapshots.findFirstByFormTargetApplicationIdOrderBySequenceNumberDesc(app).orElseThrow();return new Response(app,latest.getId(),latest.getSnapshotFingerprint(),plan.items(),plan.summary());});
   assertThat(continuation.canRestoreLocalReview(app)).isTrue();assertThat(decisions.get(app).action()).isEqualTo(ApplicationContinuationService.Action.CONTINUE_APPLICATION);
  }
  TestTransaction.flagForCommit();TestTransaction.end();
  var directory=Path.of(System.getProperty("user.dir")).toAbsolutePath();if(directory.endsWith("backend"))directory=directory.getParent();
  var process=new ProcessBuilder(System.getenv().getOrDefault("CAREEROS_WORKER_NODE","node"),directory.resolve(prepareDocuments?"scripts/prepared-supervised-continuation-e2e.mjs":"scripts/approved-answer-continuation-e2e.mjs").toString(),Integer.toString(port),app.toString(),retry?"preparation-only":"complete").directory(directory.toFile()).redirectError(ProcessBuilder.Redirect.INHERIT).start();
  try{assertThat(process.waitFor(120,java.util.concurrent.TimeUnit.SECONDS)).isTrue();String transcript=new String(process.getInputStream().readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);assertThat(process.exitValue()).as(transcript).isZero();assertThat(transcript).contains(prepareDocuments?"VERIFIED_PREPARED_SUPERVISED_APPLICATION":"VERIFIED_CURRENT_APPROVED_ANSWERS");
   assertThat(jdbc.queryForObject("select md5(to_jsonb(o)::text) from provider_upload_operations o where id=?",String.class,stopped.operation().id())).isEqualTo(oldRecord);
   assertThat(supervised.get(oldBrowser.sessionId()).state()).isEqualTo("CANCELLED");assertThat(review.get(app).approved()).isEqualTo(7);
   if(!prepareDocuments)assertThat(jdbc.queryForObject("select state from application_automation where application_id=?",String.class,app)).isEqualTo("APPROVED_FOR_PREP");
   if(prepareDocuments)assertThat(jdbc.queryForObject("select count(*) from provider_form_diagnostics where application_id=? and diagnostic_json::jsonb @> '{\"category\":\"ANSWER_CHOICE_UNAVAILABLE\",\"material\":false,\"applicantInputRequired\":false}'::jsonb",Integer.class,app)).isGreaterThan(0);
   if(retry){assertThat(jdbc.queryForObject("select md5(to_jsonb(o)::text) from provider_upload_operations o where o.id=?",String.class,failedOperationId)).isEqualTo(failedOperationHash);assertThat(jdbc.queryForObject("select state from application_preparation_sessions where id=?",String.class,failedSession)).isEqualTo("FAILED");assertThat(jdbc.queryForObject("select status from applications where id=?",String.class,app)).isEqualTo("SAVED");assertThat(jdbc.queryForObject("select count(distinct execution_authorization_id) from provider_upload_operations where application_id=?",Integer.class,app)).isEqualTo(3);}
   if(prepareDocuments&&!retry){assertThat(jdbc.queryForObject("select status from applications where id=?",String.class,app)).isEqualTo("APPLIED");assertThat(jdbc.queryForObject("select application_date from applications where id=?",java.time.LocalDate.class,app)).isEqualTo(java.time.LocalDate.now());assertThat(jdbc.queryForObject("select count(*) from human_intervention_events e join application_human_review_tasks t on t.id=e.human_review_task_id where t.application_id=? and e.event_type='APPLICANT_REVIEW_FEEDBACK' and e.safe_metadata_json->>'comment'='Synthetic prepared review completed; attachments verified.'",Integer.class,app)).isEqualTo(1);assertThat(jdbc.queryForObject("select count(*) from material_upload_provider_verifications where application_id=? and outcome='PROVIDER_ACCEPTED'",Integer.class,app)).isEqualTo("expired".equals(interruption)?0:2);}
   assertThat(jdbc.queryForObject("select count(*) from submission_authorizations where application_id=?",Long.class,app)).isZero();
  }finally{process.destroyForcibly();if(!TestTransaction.isActive())TestTransaction.start();}
 }
 @org.junit.jupiter.params.ParameterizedTest @org.junit.jupiter.params.provider.ValueSource(strings={"ready","missing-proof","unexpired","interaction","field-result","active-browser","changed-checkpoint"})
 void failedPreparationRetryRequiresCompleteLocalEvidence(String scenario){
  approvedQuestions(true,4);var stopped=stoppedForm(false,true);
  if(scenario.equals("interaction"))jdbc.update("insert into preparation_execution_attempt_events(attempt_id,event_type,occurred_at) values(?,'FIELD_INTERACTION_STARTED',now())",stopped.attempt());
  if(scenario.equals("field-result"))fields.record(app,session,new FieldPreparationDtos.ResultsRequest(fields.get(app,session).fields().stream().map(field->new FieldPreparationDtos.ResultInput(field.id(),FieldPreparationResult.Outcome.PREPARED,null,OffsetDateTime.now())).toList()));
  if(!scenario.equals("missing-proof"))operations.reconcile(app,stopped.operation().id());
  if(!scenario.equals("unexpired"))jdbc.update("update preparation_execution_authorizations set occurred_at=now()-interval '10 minutes',expires_at=now()-interval '1 second' where id=?",stopped.authorization());
  jdbc.update("update application_preparation_sessions set state='FAILED',completed_at=now() where id=?",session);entities.flush();entities.clear();
  if(scenario.equals("active-browser"))supervised.create(app,session);
  if(scenario.equals("changed-checkpoint"))jdbc.update("update application_preparation_sessions set checkpoint_snapshot_hash=repeat('f',64) where id=?",session);
  String targetBefore=jdbc.queryForObject("select md5(to_jsonb(t)::text) from application_form_targets t where id=?",String.class,target);String others=jdbc.queryForObject("select md5(coalesce(string_agg(to_jsonb(a)::text,'' order by id),'')) from applications a where id<>?",String.class,app);String browsers=jdbc.queryForObject("select md5(coalesce(string_agg(to_jsonb(b)::text,'' order by id),'')) from supervised_browser_sessions b where ended_at is null",String.class);
  String opHash=jdbc.queryForObject("select md5(to_jsonb(o)::text) from provider_upload_operations o where id=?",String.class,stopped.operation().id());Long sourceSession=session,sourceSnapshot=snapshot;var observedAt=snapshots.findById(snapshot).orElseThrow().getObservedAt();int authorities=jdbc.queryForObject("select count(*) from preparation_execution_authorizations where application_id=?",Integer.class,app);
  assertThat(continuation.canRestoreLocalReview(app)).isEqualTo(scenario.equals("ready"));
  if(scenario.equals("ready")){continuation.restoreLocalReview(app);entities.clear();var checkpoint=snapshots.findFirstByFormTargetApplicationIdOrderBySequenceNumberDesc(app).orElseThrow();assertThat(checkpoint.getPreparationSession().getId()).isNotEqualTo(sourceSession);assertThat(checkpoint.getPreparationSession().getState()).isEqualTo(PreparationEnums.SessionState.WAITING_FOR_USER);assertThat(checkpoint.getObservedAt()).isEqualTo(observedAt);assertThat(checkpoint.getSnapshotFingerprint()).isEqualTo(snapshots.findById(sourceSnapshot).orElseThrow().getSnapshotFingerprint());assertThat(jdbc.queryForObject("select state from application_preparation_sessions where id=?",String.class,sourceSession)).isEqualTo("FAILED");assertThatThrownBy(()->continuation.restoreLocalReview(app)).hasMessageContaining("unavailable");}
  else assertThatThrownBy(()->continuation.restoreLocalReview(app)).hasMessageContaining("unavailable");
  assertThat(jdbc.queryForObject("select md5(to_jsonb(t)::text) from application_form_targets t where id=?",String.class,target)).isEqualTo(targetBefore);
  assertThat(jdbc.queryForObject("select md5(coalesce(string_agg(to_jsonb(a)::text,'' order by id),'')) from applications a where id<>?",String.class,app)).isEqualTo(others);assertThat(jdbc.queryForObject("select md5(coalesce(string_agg(to_jsonb(b)::text,'' order by id),'')) from supervised_browser_sessions b where ended_at is null",String.class)).isEqualTo(browsers);
  assertThat(jdbc.queryForObject("select count(*) from preparation_execution_authorizations where application_id=?",Integer.class,app)).isEqualTo(authorities);assertThat(jdbc.queryForObject("select count(*) from material_upload_authorizations where application_id=?",Integer.class,app)).isZero();assertThat(jdbc.queryForObject("select md5(to_jsonb(o)::text) from provider_upload_operations o where id=?",String.class,stopped.operation().id())).isEqualTo(opHash);
 }
 @Test void secondPreparationFailureOffersCurrentRetryOrAssistance(){
  approvedQuestions(true,4);var old=stoppedForm(false,true);operations.reconcile(app,old.operation().id());jdbc.update("update provider_upload_operations set created_at=now()-interval '7 days' where id=?",old.operation().id());jdbc.update("update preparation_execution_authorizations set occurred_at=now()-interval '10 minutes',expires_at=now()-interval '1 second' where id=?",old.authorization());jdbc.update("update application_preparation_sessions set state='FAILED' where id=?",session);entities.flush();entities.clear();
  continuation.restoreLocalReview(app);
  var items=plan.items().stream().map(i->i.externalId().startsWith("survey:")?new Item(i.kind(),i.externalId(),i.label(),false,i.inputType(),i.canonicalKey(),i.mappingState(),"NO_TRUSTED_ANSWER",ItemStatus.UNSUPPORTED,false,null,null,null,"Saved optional answer requires assistance",i.displayOrder()):i).toList();
  when(plans.get(app)).thenAnswer(ignored->{var latest=snapshots.findFirstByFormTargetApplicationIdOrderBySequenceNumberDesc(app).orElseThrow();return new Response(app,latest.getId(),latest.getSnapshotFingerprint(),items,plan.summary());});
  doNothing().when(continuation).launchScoped(anyLong(),any(),any());var started=continuation.continueApprovedFields(app,new SupervisedPreparationContinuationService.ContinueFieldsRequest(approvals.currentPlanHash(app),true,true,items.stream().filter(i->i.kind()==ItemKind.UPLOAD).map(i->new SupervisedPreparationContinuationService.SelectedDocument(i.artifactId(),i.artifactName())).toList()));entities.flush();entities.clear();
  var current=operations.latest(app);jdbc.update("update provider_upload_operations set state='DISPATCHED' where id=?",current.id());claim(current);var approved=approvals.status(app);var checkpoint=snapshots.findFirstByFormTargetApplicationIdOrderBySequenceNumberDesc(app).orElseThrow();Long activeSession=checkpoint.getPreparationSession().getId();
  executions.begin(app,started.executionAuthorizationId(),new PreparationExecutionDtos.BeginRequest(activeSession,approved.approvalId(),approved.approvedPlanHash()));var attempt=attempts.start(app,started.executionAuthorizationId(),new PreparationExecutionAttemptDtos.StartRequest(activeSession,checkpoint.getId(),approved.approvalId(),started.approvedFieldPlanId(),approved.approvedPlanHash()));attempts.stage(app,started.executionAuthorizationId(),attempt.attemptId(),PreparationExecutionAttemptDtos.Stage.BROWSER_STARTED);attempts.stage(app,started.executionAuthorizationId(),attempt.attemptId(),PreparationExecutionAttemptDtos.Stage.PROVIDER_CONTACT_STARTED);attempts.terminal(app,started.executionAuthorizationId(),attempt.attemptId(),new PreparationExecutionAttemptDtos.TerminalRequest(PreparationExecutionAttemptDtos.TerminalStatus.FAILED_AFTER_CONTACT,"PREPARATION_FAILED_AFTER_CONTACT",PreparationExecutionAttemptDtos.LocalStage.PROVIDER_CONTACT,"INSPECTION_HYDRATION_INCOMPLETE"));jdbc.update("update application_preparation_sessions set state='FAILED' where id=?",activeSession);operations.fail(app,current.id());entities.flush();entities.clear();
  assertThat(decisions.get(app).state()).isEqualTo(ApplicationContinuationService.State.BLOCKED);assertThat(decisions.get(app).recoveryOperationId()).isNull();assertThat(decisions.get(app).message()).contains("latest preparation","ask for help");
  jdbc.update("update preparation_execution_authorizations set occurred_at=now()-interval '10 minutes',expires_at=now()-interval '1 second' where id=?",started.executionAuthorizationId());
  assertThat(decisions.get(app).action()).isEqualTo(ApplicationContinuationService.Action.CONTINUE_APPLICATION);assertThat(decisions.get(app).currentStep()).isEqualTo("Retry preparation");assertThat(decisions.get(app).recoveryOperationId()).isNull();assertThat(jdbc.queryForObject("select count(*) from submission_authorizations where application_id=?",Integer.class,app)).isZero();
 }
 @Test void freshUploadRequiresDurableProofOfNoEarlierInteraction(){
  approvedQuestions(true,4);var stopped=stoppedForm(false,true);operations.reconcile(app,stopped.operation().id());
  String predicate="select "+ProviderUploadOperationService.noPriorMutationProven("o")+" from provider_upload_operations o where o.id=?";
  assertThat(jdbc.queryForObject(predicate,Boolean.class,stopped.operation().id())).isFalse();
  jdbc.update("update preparation_execution_authorizations set occurred_at=now()-interval '10 minutes',expires_at=now()-interval '1 second' where id=?",stopped.authorization());
  assertThat(jdbc.queryForObject(predicate,Boolean.class,stopped.operation().id())).isTrue();
  jdbc.update("update preparation_execution_attempt_events set event_type='PROVIDER_MUTATION_STARTED' where attempt_id=? and event_type='PROVIDER_CONTACT_STARTED'",stopped.attempt());
  assertThat(jdbc.queryForObject(predicate,Boolean.class,stopped.operation().id())).isFalse();
  jdbc.update("update preparation_execution_attempt_events set event_type='PROVIDER_CONTACT_STARTED' where attempt_id=? and event_type='PROVIDER_MUTATION_STARTED'",stopped.attempt());
  jdbc.update("delete from provider_upload_operation_reconciliations where operation_id=?",stopped.operation().id());
  assertThat(jdbc.queryForObject(predicate,Boolean.class,stopped.operation().id())).isFalse();
  assertThat(operations.latest(app).state()).isEqualTo("INDETERMINATE");
 }
 @Test void browserAuthorizationThroughPersistedUploadAndVerifiedOutcome()throws Exception{
  approvedQuestions();TestTransaction.flagForCommit();TestTransaction.end();
  // The browser accesses real continuation, review, authorization and outcome HTTP contracts.
  var root=Path.of(System.getProperty("user.dir")).toAbsolutePath();if(root.endsWith("backend"))root=root.getParent();
  var process=new ProcessBuilder(System.getenv().getOrDefault("CAREEROS_WORKER_NODE","node"),root.resolve("scripts/workflow-dry-run-e2e.mjs").toString(),Integer.toString(port),app.toString()).directory(root.toFile()).redirectError(ProcessBuilder.Redirect.INHERIT).start();
  try(var output=new BufferedReader(new InputStreamReader(process.getInputStream()));var input=new PrintWriter(process.getOutputStream(),true)){
   String line;do{line=java.util.concurrent.CompletableFuture.supplyAsync(()->{try{return output.readLine();}catch(IOException e){throw new java.io.UncheckedIOException(e);}}).get(60,java.util.concurrent.TimeUnit.SECONDS);assertThat(line).as("Browser reached explicit authorization").isNotNull();}while(!line.equals("AUTHORIZED"));
   TestTransaction.start();entities.clear();var operation=applicationExecutions.latest(app);assertThat(operation.state()).isEqualTo("AUTHORIZED");assertThat(operation.review().answers()).hasSize(10);
   fullStages(operation);var uploadOperation=operations.latest(app);jdbc.update("update provider_upload_operations set state='DISPATCHED' where id=?",uploadOperation.id());claim(uploadOperation);
   var dispatch=jdbc.queryForMap("select execution_authorization_id,approved_field_plan_id from provider_upload_operations where id=?",uploadOperation.id());Long authority=((Number)dispatch.get("execution_authorization_id")).longValue(),fieldPlan=((Number)dispatch.get("approved_field_plan_id")).longValue();
   executions.begin(app,authority,new PreparationExecutionDtos.BeginRequest(session,approval,approvals.status(app).approvedPlanHash()));
   var items=fields.get(app,session).fields();assertThat(items).hasSize(10);assertThat(items.stream().filter(i->i.selectionBinding()!=null)).hasSize(3);
   fields.record(app,session,new FieldPreparationDtos.ResultsRequest(items.stream().map(i->new FieldPreparationDtos.ResultInput(i.id(),FieldPreparationResult.Outcome.PREPARED,null,OffsetDateTime.now())).toList()));
   completion.complete(app,session,fieldPlan,new PreparationCompletionDtos.CompleteRequest(session,approval,authority,fieldPlan,approvals.status(app).approvedPlanHash(),10,false,"PREPARE_ONLY"));
   upload(uploadOperation,resume,"PROVIDER_ACCEPTED");upload(uploadOperation,cover,"PROVIDER_ACCEPTED");operations.reconcile(app,uploadOperation.id());applicationExecutions.stage(app,operation.id(),"UPLOADS_VERIFIED");
   var readback=operation.review().answers().stream().map(a->new ApplicationExecutionOperationService.Readback(a.externalId(),a.inputType().equals("TEXT")?"\""+a.approvedValue()+"\"":a.approvedValue())).toList();
   var contract=applicationExecutions.finalizeContract(app,operation.id(),new ApplicationExecutionOperationService.FinalValidation("https://jobs.ashbyhq.com/upload-fixture/requisition","ashby:upload-fixture:requisition",readback));
   assertThat(contract.expectedForms()).hasSize(4);
   submissions.beginInteraction(app,contract.authorizationId(),new SubmissionDtos.InteractionRequest(session));
   var result=submissions.record(app,contract.authorizationId(),new SubmissionDtos.ResultRequest("SUBMISSION_INTERACTION_COMPLETED_PENDING_VERIFICATION",true,"Controlled local receipt only"));
   submissions.verify(app,result.resultId(),new SubmissionDtos.VerificationRequest(UUID.randomUUID().toString().replace("-","").repeat(2),"ACCEPTED","8".repeat(64),true,OffsetDateTime.now()));applicationExecutions.reconcile(app,operation.id());
   assertThat(decisions.get(app).state()).isEqualTo(ApplicationContinuationService.State.SUBMITTED_VERIFIED);
   assertThat(jdbc.queryForObject("select count(*) from application_execution_operations where application_id=?",Integer.class,app)).isEqualTo(1);
   assertThat(jdbc.queryForObject("select count(*) from material_upload_authorizations where application_id=?",Integer.class,app)).isEqualTo(2);
   TestTransaction.flagForCommit();TestTransaction.end();input.println("VERIFIED");
   assertThat(process.waitFor(90,java.util.concurrent.TimeUnit.SECONDS)).isTrue();assertThat(process.exitValue()).isZero();
  }finally{process.destroyForcibly();if(!TestTransaction.isActive())TestTransaction.start();}
 }
 @Autowired com.chengukargbo.careeros.humanreview.OwnedSupervisedWorkerRegistry controlledWorkers;
 @Autowired tools.jackson.databind.ObjectMapper browserJson;
 @Autowired com.chengukargbo.careeros.batch.ApplicationBatchService applicationBatches;
 @org.junit.jupiter.params.ParameterizedTest @org.junit.jupiter.params.provider.ValueSource(booleans={false,true}) void completeBrowserJourneyThroughExistingContracts(boolean batchConsent)throws Exception{
  approvedQuestions(true);
  Long batchId=null;
  if(batchConsent){
   jdbc.update("delete from application_human_review_tasks where application_id=? and external_control_id='CAREEROS_PROVIDER_UPLOAD_AUTHORITY'",app);
   var selected=new ArrayList<Long>();selected.add(app);
   for(int n=0;n<4;n++){
    Long peerJob=jdbc.queryForObject("insert into job_opportunities(company_id,position_title,remote_type,salary_currency,priority,application_url,created_at,updated_at) select company_id,'Synthetic batch peer','REMOTE','USD',3,'https://fixture.invalid/peer',now(),now() from job_opportunities where id=? returning id",Long.class,job);
    selected.add(jdbc.queryForObject("insert into applications(job_opportunity_id,status,cover_letter_needed,created_at,updated_at) values(?,'SAVED',false,now(),now()) returning id",Long.class,peerJob));
   }
   batchId=applicationBatches.create(selected,true,true).id();applicationBatches.start(batchId);
  }
  TestTransaction.flagForCommit();TestTransaction.end();
  var directory=Path.of(System.getProperty("user.dir")).toAbsolutePath();if(directory.endsWith("backend"))directory=directory.getParent();
  var process=new ProcessBuilder(System.getenv().getOrDefault("CAREEROS_WORKER_NODE","node"),directory.resolve("scripts/browser-application-journey.mjs").toString(),Integer.toString(port),app.toString(),batchId==null?"":batchId.toString()).directory(directory.toFile()).redirectError(ProcessBuilder.Redirect.INHERIT).start();
  try(var output=new BufferedReader(new InputStreamReader(process.getInputStream()));var input=new PrintWriter(process.getOutputStream(),true)){
   String line=java.util.concurrent.CompletableFuture.supplyAsync(()->{try{return output.readLine();}catch(IOException e){throw new java.io.UncheckedIOException(e);}}).get(60,java.util.concurrent.TimeUnit.SECONDS);assertThat(line).isEqualTo("AUTHORIZED");
   TestTransaction.start();entities.clear();var operation=applicationExecutions.latest(app);assertThat(operation.state()).isEqualTo("AUTHORIZED");applicationExecutions.stage(app,operation.id(),"PREPARING");
   var upload=operations.latest(app);jdbc.update("update provider_upload_operations set state='DISPATCHED' where id=?",upload.id());claim(upload);
   var dispatch=jdbc.queryForMap("select execution_authorization_id,approved_field_plan_id from provider_upload_operations where id=?",upload.id());Long authority=((Number)dispatch.get("execution_authorization_id")).longValue();
   executions.begin(app,authority,new PreparationExecutionDtos.BeginRequest(session,approval,approvals.status(app).approvedPlanHash()));
   var identity=new LinkedHashMap<String,Object>();identity.put("applicationId",app);identity.put("sessionId",session);identity.put("snapshotId",snapshot);identity.put("preparationApprovalId",approval);identity.put("approvalVersion",jdbc.queryForObject("select version_number from preparation_approvals where id=?",Integer.class,approval));identity.put("executionAuthorizationId",authority);identity.put("approvedFieldPlanId",dispatch.get("approved_field_plan_id"));identity.put("planHash",approvals.status(app).approvedPlanHash());identity.put("snapshotFingerprint",plan.snapshotFingerprint());identity.put("expiresAt",operation.expiresAt());identity.put("applicationExecutionId",operation.id());identity.put("uploadOperationId",upload.id());identity.put("fields",fields.get(app,session).fields());identity.put("expectedExecutableFieldCount",10);identity.put("uploadAuthorized",false);identity.put("submissionMode","PREPARE_ONLY");
   identity.put("materials",jdbc.queryForList("select id as \"materialId\",material_type as \"materialType\",content_sha256 as sha256,case when id=? then '_systemfield_resume' else 'cover' end as \"externalId\" from career_materials where id in (?,?) order by id",resume,resume,cover));
   if("expired".equals(interruption))jdbc.update("update application_execution_operations set expires_at=now()-interval '1 second' where id=?",operation.id());
   TestTransaction.flagForCommit();TestTransaction.end();input.println(browserJson.writeValueAsString(identity));
   assertThat(process.waitFor(120,java.util.concurrent.TimeUnit.SECONDS)).isTrue();String transcript=output.lines().collect(java.util.stream.Collectors.joining("\n"));assertThat(process.exitValue()).as(transcript).isZero();assertThat(transcript).contains("VERIFIED_BROWSER_JOURNEY");
   if(java.util.Set.of("after-fields","recover-process-pending","recover-process-rejected","recover-process-ambiguous","recover-process-revoked").contains(interruption==null?"":interruption)){assertThat(applicationExecutions.latest(app).state()).isEqualTo("recover-process-revoked".equals(interruption)?"REVOKED":"INDETERMINATE");assertThat(jdbc.queryForObject("select status from applications where id=?",String.class,app)).isEqualTo("SAVED");assertThat(jdbc.queryForObject("select count(*) from submission_attempt_results where application_id=?",Integer.class,app)).isZero();return;}
   if("after-verified-uploads".equals(interruption)||"lost-submission-response".equals(interruption)||"expired".equals(interruption)){assertThat(applicationExecutions.latest(app).state()).isEqualTo("INDETERMINATE");assertThat(applicationExecutions.latest(app).canResume()).isFalse();assertThat(jdbc.queryForObject("select status from applications where id=?",String.class,app)).isEqualTo("SAVED");assertThat(jdbc.queryForObject("select count(*) from material_upload_provider_verifications where application_id=? and outcome='PROVIDER_ACCEPTED'",Integer.class,app)).isEqualTo("expired".equals(interruption)?0:2);assertThat(jdbc.queryForObject("select count(*) from submission_attempt_results where application_id=?",Integer.class,app)).isEqualTo("lost-submission-response".equals(interruption)?1:0);return;}
   assertThat(applicationExecutions.latest(app).state()).isEqualTo("CONFIRMED");
   if(batchConsent){var done=applicationBatches.get(batchId);assertThat(done.progress().submitted()).isEqualTo(1);assertThat(done.progress().waitingForHuman()).isEqualTo(4);assertThat(jdbc.queryForObject("select count(*) from application_human_review_tasks where application_id=?",Integer.class,app)).isZero();assertThat(jdbc.queryForObject("select count(*) from application_batch_events where batch_id=? and event_type='ITEM_FULL_EXECUTION_AUTHORIZED'",Integer.class,batchId)).isEqualTo(1);assertThat(jdbc.queryForObject("select count(*) from application_human_review_tasks where batch_id=? and external_control_id='PREPARATION_APPROVAL'",Integer.class,batchId)).isZero();}
   assertThat(jdbc.queryForObject("select count(*) from submission_attempt_results where application_id=?",Integer.class,app)).isEqualTo(1);
   assertThat(jdbc.queryForObject("select count(*) from material_upload_provider_verifications where application_id=? and outcome='PROVIDER_ACCEPTED'",Integer.class,app)).isEqualTo("expired".equals(interruption)?0:2);
   assertThat(jdbc.queryForObject("select count(*) from guarded_field_execution_events e join preparation_execution_attempts a on a.id=e.attempt_id where a.application_id=? and e.state='VERIFIED'",Integer.class,app)).isEqualTo(3);
   assertThat(jdbc.queryForObject("select count(*) from supervised_browser_sessions where application_id=?",Integer.class,app)).isEqualTo(1);
  }finally{process.destroyForcibly();if(!TestTransaction.isActive())TestTransaction.start();}
 }

 @org.junit.jupiter.params.ParameterizedTest @org.junit.jupiter.params.provider.ValueSource(booleans={false,true}) void autonomousProductionBatchReachesConfirmedSubmissionWithoutReview(boolean generateWriting)throws Exception{autonomousJourney(generateWriting,false);}
 @org.junit.jupiter.params.ParameterizedTest @org.junit.jupiter.params.provider.ValueSource(booleans={false,true}) void registeredAshbyAdapterReachesConfirmedSubmission(boolean generateWriting)throws Exception{autonomousJourney(generateWriting,true);}
 @Test void individualEditorReachesConfirmationWithRegisteredAshbyAdapter()throws Exception{autonomousJourney(false,true,true);}
 void autonomousJourney(boolean generateWriting,boolean productionAshby)throws Exception{autonomousJourney(generateWriting,productionAshby,false);}
 @Test void recoveredRegisteredAshbyExecutionReusesVerifiedAttachments()throws Exception{interruption="recover-retained";try{autonomousJourney(false,true,false,true,false);}finally{interruption=null;}}
 @Test void freshWorkerProcessRecoversOriginalAshbyExecution()throws Exception{interruption="recover-process-retained";try{autonomousJourney(false,true,false,true,false);}finally{interruption=null;}}
 @Test void attachmentHandbackContinuesOriginalExecutionWithoutAnotherConsent()throws Exception{interruption="recover-process-pending-handback";try{autonomousJourney(false,true,false,true,false);}finally{interruption=null;}}
 @org.junit.jupiter.params.ParameterizedTest @org.junit.jupiter.params.provider.ValueSource(strings={"same-browser","empty","optional","label-only","pending","rejected","ambiguous","revoked"})
 void processRecoveryHonorsCurrentVisibleState(String scenario)throws Exception{interruption="recover-process-"+scenario;try{autonomousJourney(false,true,false,!"same-browser".equals(scenario),false);}finally{interruption=null;}}
 String interruption;
 @org.junit.jupiter.params.ParameterizedTest @org.junit.jupiter.params.provider.ValueSource(strings={"safe-checkpoint","lost-submission-response","expired"}) void interruptedRegisteredAshbyExecutionDoesNotReplay(String scenario)throws Exception{interruption=scenario;try{autonomousJourney(false,true,false,true,false);}finally{interruption=null;}}
 @Test void interruptedGreenhouseFieldsDoNotReplayWithoutVerifiedUploadCheckpoint()throws Exception{registeredGreenhouseReachesConfirmation("after-fields");}
 @Test void registeredGreenhouseApprovedApplicationUsesRealServices()throws Exception{registeredGreenhouseReachesConfirmation("batch");}
 @org.junit.jupiter.params.ParameterizedTest @org.junit.jupiter.params.provider.ValueSource(strings={"individual","writing","recover-process-retained","recover-process-empty","recover-process-ambiguous","recover-process-pending","recover-process-rejected","lost-submission-response"})
 void registeredGreenhouseReachesConfirmation(String mode)throws Exception{
  productionGreenhouse=true;interruption=mode.startsWith("recover-")||mode.equals("lost-submission-response")||mode.equals("after-fields")?mode:null;
  try{
   String url="https://job-boards.greenhouse.io/careeros-fixture/jobs/192001";
   jdbc.update("update job_opportunities set application_url=?,normalized_application_url=?,job_description='Responsibilities: Build synthetic remote software. Requirements: Verified fixture engineering experience.' where id=?",url,url,job);
   jdbc.update("update application_form_targets set normalized_form_url=?,external_form_key='greenhouse:192001' where id=?",url,target);
   jdbc.update("update observed_material_requirements set external_field_id=case when material_type='RESUME' then 'id:resume' else 'id:cover_letter' end where snapshot_id=?",snapshot);
   var items=plan.items().stream().map(i->i.kind()==ItemKind.UPLOAD?new Item(i.kind(),i.inputType().equals("UPLOAD_RESUME")?"id:resume":"id:cover_letter",i.label(),i.required(),i.inputType(),i.canonicalKey(),i.mappingState(),i.authoritySource(),i.status(),i.blocker(),i.safeValue(),i.artifactId(),i.artifactName(),i.explanation(),i.displayOrder()):i).toList();
   plan=new Response(app,snapshot,plan.snapshotFingerprint(),items,plan.summary());when(plans.get(app)).thenReturn(plan);entities.flush();entities.clear();
   approvedQuestions(true,7,0,false);
   jdbc.update("delete from application_human_review_tasks where application_id=? and external_control_id='CAREEROS_PROVIDER_UPLOAD_AUTHORITY'",app);
   if(mode.equals("writing"))prepareMissingCoverLetterFixture();
   useRealGreenhousePlan();if(!mode.equals("writing"))approval=approvals.approve(app,new PreparationApprovalDtos.ApproveRequest(approvals.currentPlanHash(app),true)).approvalId();
   var batch=mode.equals("individual")?null:applicationBatches.create(List.of(app),true,true,mode.equals("writing"));if(batch!=null)applicationBatches.start(batch.id());
   executeControlledJourney(batch,false,mode.equals("writing"),mode.equals("individual"),false);
  }finally{productionGreenhouse=false;interruption=null;}
 }
 @org.junit.jupiter.params.ParameterizedTest @org.junit.jupiter.params.provider.ValueSource(booleans={false,true}) void registeredRenderedSurveyReachesConfirmation(boolean required)throws Exception{autonomousJourney(false,true,false,true,required);}
 void autonomousJourney(boolean generateWriting,boolean productionAshby,boolean individual)throws Exception{autonomousJourney(generateWriting,productionAshby,individual,false,false);}
 void autonomousJourney(boolean generateWriting,boolean productionAshby,boolean individual,boolean renderedSurvey,boolean requiredSurvey)throws Exception{
  if(productionAshby){
   String requisition=renderedSurvey?UUID.randomUUID().toString():"requisition",destination="https://jobs.ashbyhq.com/careeros-fixture/"+requisition;
   jdbc.update("update job_opportunities set application_url=?,normalized_application_url=? where id=?",destination,destination,job);
   jdbc.update("update application_form_targets set normalized_form_url=?,external_form_key=? where id=?",destination,"ashby:careeros-fixture:"+requisition,target);entities.clear();
  }
  if("recover-process-optional".equals(interruption)){
   var optionalItems=new ArrayList<Item>();for(var item:plan.items())optionalItems.add(item.kind()==ItemKind.UPLOAD&&"UPLOAD_COVER_LETTER".equals(item.inputType())?new Item(item.kind(),item.externalId(),item.label(),false,item.inputType(),item.canonicalKey(),item.mappingState(),item.authoritySource(),item.status(),item.blocker(),item.safeValue(),item.artifactId(),item.artifactName(),item.explanation(),item.displayOrder()):item);
   plan=new Response(app,snapshot,plan.snapshotFingerprint(),optionalItems,plan.summary());when(plans.get(app)).thenReturn(plan);jdbc.update("update observed_material_requirements set required=false where snapshot_id=? and external_field_id='cover'",snapshot);entities.clear();
  }
  approvedQuestions(true,7,0,productionAshby);
  if(renderedSurvey)appendRenderedRadio(requiredSurvey,true);
  jdbc.update("update job_opportunities set job_description='Responsibilities: Build synthetic remote software. Requirements: Verified fixture engineering experience.' where id=?",job);entities.clear();
  jdbc.update("delete from application_human_review_tasks where application_id=? and external_control_id='CAREEROS_PROVIDER_UPLOAD_AUTHORITY'",app);
  if(generateWriting)prepareMissingCoverLetterFixture();
  com.chengukargbo.careeros.batch.ApplicationBatchDtos.Batch batch=individual?null:applicationBatches.create(List.of(app),true,true,generateWriting);if(batch!=null)applicationBatches.start(batch.id());
  executeControlledJourney(batch,productionAshby,generateWriting,individual,false);
 }
 void executeControlledJourney(com.chengukargbo.careeros.batch.ApplicationBatchDtos.Batch batch,boolean productionAshby,boolean generateWriting,boolean individual,boolean dispatched)throws Exception{
  TestTransaction.flagForCommit();TestTransaction.end();
  var directory=Path.of(System.getProperty("user.dir")).toAbsolutePath().getParent();
  var process=new ProcessBuilder(System.getenv().getOrDefault("CAREEROS_WORKER_NODE","node"),directory.resolve(productionGreenhouse?"scripts/greenhouse-production-journey.mjs":productionAshby?"scripts/ashby-production-journey.mjs":"scripts/autonomous-production-journey.mjs").toString(),Integer.toString(port),app.toString(),individual?"0":batch.id().toString(),dispatched?"dispatched":"dispatch",interruption==null?"":interruption).directory(directory.toFile()).redirectError(ProcessBuilder.Redirect.INHERIT).start();
  try(var output=new BufferedReader(new InputStreamReader(process.getInputStream()));var input=new PrintWriter(process.getOutputStream(),true)){
   String line;try{line=java.util.concurrent.CompletableFuture.supplyAsync(()->{try{return output.readLine();}catch(IOException e){throw new java.io.UncheckedIOException(e);}}).get(Integer.getInteger("careeros.test.fixtureTimeoutSeconds",60),java.util.concurrent.TimeUnit.SECONDS);}catch(java.util.concurrent.TimeoutException timedOut){for(var child:process.descendants().toList())child.destroyForcibly();process.destroyForcibly();throw timedOut;}assertThat(line).isEqualTo("AUTHORIZED");
   TestTransaction.start();entities.clear();if(individual)batch=applicationBatches.get(jdbc.queryForObject("select batch_id from application_batch_items where application_id=?",Long.class,app));var operation=applicationExecutions.latest(app);approval=operation.review().approvalId();
   if(generateWriting){
    var selected=covers.current(app,"*/*",5_242_880);assertThat(selected.ready()).isTrue();cover=selected.materialId();approval=approvals.status(app).approvalId();
    assertThat(jdbc.queryForObject("select count(*) from application_batch_events where batch_id=? and event_type='ITEM_WRITING_SYSTEM_APPROVAL'",Integer.class,batch.id())).isEqualTo(2);
    assertThat(jdbc.queryForObject("select count(*) from human_intervention_events e join application_human_review_tasks t on t.id=e.human_review_task_id where t.application_id=? and e.event_type='ACTIVITY_COMPLETED' and e.reason_code='SYSTEM_DELEGATED_WRITING_ACCEPTED'",Integer.class,app)).isEqualTo(1);
    assertThat(jdbc.queryForObject("select generation_lineage_json from career_materials where id=?",String.class,cover)).contains("SYSTEM_DELEGATED");
    keys.add(jdbc.queryForObject("select storage_key from career_materials where id=?",String.class,cover));
   }
   if("safe-checkpoint".equals(interruption)){var before=applicationExecutions.latest(app);operations.fail(app,operations.latest(app).id());applicationExecutions.stopped(app,before.id(),false);assertThat(applicationExecutions.latest(app).canResume()).isTrue();applicationExecutions.resume(app,before.id());assertThat(applicationExecutions.latest(app).id()).isEqualTo(before.id());assertThat(approvals.status(app).approvalId()).isEqualTo(approval);}
   var upload=operations.latest(app);var dispatch=jdbc.queryForMap("select execution_authorization_id,approved_field_plan_id from provider_upload_operations where id=?",upload.id());Long authority=((Number)dispatch.get("execution_authorization_id")).longValue();
   var identity=new LinkedHashMap<String,Object>();identity.put("applicationId",app);identity.put("sessionId",session);identity.put("snapshotId",snapshot);identity.put("preparationApprovalId",approval);identity.put("executionAuthorizationId",authority);identity.put("approvedFieldPlanId",dispatch.get("approved_field_plan_id"));identity.put("planHash",approvals.status(app).approvedPlanHash());identity.put("applicationExecutionId",operation.id());identity.put("uploadOperationId",upload.id());identity.put("fields",fields.get(app,session).fields());identity.put("optionalExternalIds",List.of());
   identity.put("materials",jdbc.queryForList("select id as \"materialId\",material_type as \"materialType\",content_sha256 as sha256,case when id=? then '_systemfield_resume' else 'cover' end as \"externalId\" from career_materials where id in (?,?) order by id",resume,resume,cover));
   if(productionGreenhouse)identity.put("materials",jdbc.queryForList("select id as \"materialId\",material_type as \"materialType\",content_sha256 as sha256,case when id=? then 'id:resume' else 'id:cover_letter' end as \"externalId\" from career_materials where id in (?,?) order by id",resume,resume,cover));
   if("expired".equals(interruption))jdbc.update("update application_execution_operations set expires_at=now()-interval '1 second' where id=?",operation.id());
   TestTransaction.flagForCommit();TestTransaction.end();
   final Long ownedApplication=app;
   var observedOutput=java.util.concurrent.CompletableFuture.runAsync(()->{try{String status;while((status=output.readLine())!=null){if(status.startsWith("WORKER_PID:")){var handle=ProcessHandle.of(Long.parseLong(status.substring("WORKER_PID:".length()))).orElse(null);if(handle!=null){Process owned=mock(Process.class);when(owned.pid()).thenReturn(handle.pid());when(owned.isAlive()).thenAnswer(call->handle.isAlive());when(owned.onExit()).thenReturn(handle.onExit().thenApply(exited->owned));controlledWorkers.register(ownedApplication,owned);}}}}catch(IOException failure){throw new java.io.UncheckedIOException(failure);}});
   input.println(browserJson.writeValueAsString(identity));
   boolean exited=process.waitFor(Integer.getInteger("careeros.test.fixtureTimeoutSeconds",90),java.util.concurrent.TimeUnit.SECONDS);if(!exited){for(var child:process.descendants().toList())child.destroyForcibly();process.destroyForcibly();}assertThat(exited).isTrue();assertThat(process.exitValue()).isZero();observedOutput.get(5,java.util.concurrent.TimeUnit.SECONDS);TestTransaction.start();entities.clear();
   if(java.util.Set.of("after-fields","recover-process-pending","recover-process-rejected","recover-process-ambiguous","recover-process-revoked").contains(interruption==null?"":interruption)){assertThat(applicationExecutions.latest(app).state()).isEqualTo("recover-process-revoked".equals(interruption)?"REVOKED":"INDETERMINATE");assertThat(jdbc.queryForObject("select status from applications where id=?",String.class,app)).isEqualTo("SAVED");assertThat(jdbc.queryForObject("select count(*) from submission_attempt_results where application_id=?",Integer.class,app)).isZero();return;}
   if("after-verified-uploads".equals(interruption)||"lost-submission-response".equals(interruption)||"expired".equals(interruption)){assertThat(applicationExecutions.latest(app).state()).isEqualTo("INDETERMINATE");assertThat(applicationExecutions.latest(app).canResume()).isFalse();assertThat(jdbc.queryForObject("select status from applications where id=?",String.class,app)).isEqualTo("SAVED");assertThat(jdbc.queryForObject("select count(*) from material_upload_provider_verifications where application_id=? and outcome='PROVIDER_ACCEPTED'",Integer.class,app)).isEqualTo("expired".equals(interruption)?0:2);assertThat(jdbc.queryForObject("select count(*) from submission_attempt_results where application_id=?",Integer.class,app)).isEqualTo("lost-submission-response".equals(interruption)?1:0);return;}
   assertThat(applicationExecutions.latest(app).state()).isEqualTo("CONFIRMED");assertThat(jdbc.queryForObject("select status from applications where id=?",String.class,app)).isEqualTo("APPLIED");assertThat(applicationBatches.get(batch.id()).progress().submitted()).isGreaterThanOrEqualTo(1);
   if(interruption!=null&&interruption.startsWith("recover-process")){
    assertThat(applicationExecutions.latest(app).id()).isEqualTo(operation.id());assertThat(applicationExecutions.latest(app).expiresAt()).isEqualTo(operation.expiresAt());
    assertThat(jdbc.queryForObject("select count(*) from preparation_execution_authorizations where application_id=?",Integer.class,app)).isEqualTo(1);
    assertThat(jdbc.queryForObject("select count(*) from preparation_execution_attempts a join preparation_execution_attempt_events e on e.attempt_id=a.id where a.application_id=? and e.event_type='COMPLETED'",Integer.class,app)).isEqualTo(1);
    assertThat(jdbc.queryForObject("select execution_authorization_id from provider_upload_operations where id=?",Long.class,upload.id())).isEqualTo(authority);
    assertThat(jdbc.queryForObject("select count(*) from material_upload_results where application_id=?",Integer.class,app)).isEqualTo("recover-process-empty".equals(interruption)?4:2);
   }
   assertThat(jdbc.queryForObject("select count(*) from application_human_review_tasks where application_id=? and state<>'RESOLVED'",Integer.class,app)).isZero();
   assertThat(jdbc.queryForObject("select count(*) from application_execution_operations where application_id=?",Integer.class,app)).isEqualTo(1);
   assertThat(jdbc.queryForObject("select count(*) from submission_attempt_results where application_id=?",Integer.class,app)).isEqualTo(1);
   assertThat(applicationBatches.get(batch.id()).items().stream().filter(i->i.applicationId().equals(app)).findFirst().orElseThrow().outcomeCategory()).isEqualTo(jdbc.queryForObject("select count(*) from human_intervention_events e join application_human_review_tasks t on t.id=e.human_review_task_id where t.application_id=? and e.event_type in ('ACTIVITY_COMPLETED','INTERVENTION_COMPLETED') and e.reason_code<>'SYSTEM_DELEGATED_WRITING_ACCEPTED'",Integer.class,app)>0?"CONFIRMED_WITH_ASSISTANCE":"CONFIRMED_AUTONOMOUS");
  }finally{process.destroyForcibly();if(!TestTransaction.isActive())TestTransaction.start();}
 }
 @Autowired com.chengukargbo.careeros.importing.csv.CsvImportParser csvParser;
 @Autowired com.chengukargbo.careeros.importing.csv.CsvImportPreviewService csvPreview;
 @Autowired com.chengukargbo.careeros.importing.persistence.ImportPersistenceService importPersistence;
 @Autowired com.chengukargbo.careeros.applications.ApplicationTrackerService tracker;
 @Autowired PreparationAuthorityService preparationAuthority;
 record ImportedFixture(Long application,Long jobId,Long targetId,Long sessionId,Long snapshotId,Long resumeId,Long coverId,Long approvalId){}
 ImportedFixture importedFixture(){return new ImportedFixture(app,job,target,session,snapshot,resume,cover,approval);}
 void useImportedFixture(ImportedFixture f){app=f.application();job=f.jobId();target=f.targetId();session=f.sessionId();snapshot=f.snapshotId();resume=f.resumeId();cover=f.coverId();approval=f.approvalId();plan=plans.get(app);entities.clear();}
 void seedImportedFixture(Long importedApp)throws Exception{
  app=importedApp;job=jdbc.queryForObject("select job_opportunity_id from applications where id=?",Long.class,app);
  Long profile=jdbc.queryForObject("select id from applicant_profiles where profile_key='PRIMARY'",Long.class);
  resume=material(profile,"RESUME","fixture.pdf",null);cover=material(profile,"COVER_LETTER","stored-letter.pdf",app);
  jdbc.update("update applications set resume_material_id=?,cover_letter_needed=true where id=?",resume,app);
  jdbc.update("insert into application_automation(application_id,state,submission_mode,ats_type,approved_for_prep_at,created_at,updated_at) values(?,'NEEDS_ANSWERS','PREPARE_ONLY','UNKNOWN',now(),now(),now()) on conflict(application_id) do update set state='NEEDS_ANSWERS',submission_mode='PREPARE_ONLY',approved_for_prep_at=now()",app);
  String url=jdbc.queryForObject("select application_url from job_opportunities where id=?",String.class,job);
  String external=productionGreenhouse?"greenhouse:"+java.net.URI.create(url).getPath().split("/")[3]:"ashby:careeros-fixture:"+java.net.URI.create(url).getPath().substring(1).replace("careeros-fixture/","");
  target=jdbc.queryForObject("insert into application_form_targets(application_id,normalized_form_url,external_form_key,identity_source,last_confirmed_at,created_at,updated_at) values(?,?,?,'ADAPTER',now(),now(),now()) returning id",Long.class,app,url,external);
  session=jdbc.queryForObject("insert into application_preparation_sessions(application_id,form_target_id,state,resume_state,paused_at,started_at,last_progress_at,checkpoint_snapshot_hash,created_at,updated_at) values(?,?,'WAITING_FOR_USER','PREPARING_FIELDS',now(),now(),now(),repeat('a',64),now(),now()) returning id",Long.class,app,target);
  snapshot=jdbc.queryForObject("insert into form_observation_snapshots(form_target_id,preparation_session_id,sequence_number,snapshot_fingerprint,observed_at,created_at) values(?,?,1,repeat('a',64),now(),now()) returning id",Long.class,target,session);
  var items=new ArrayList<Item>();var saved=snapshots.findById(snapshot).orElseThrow();
  for(int n=0;n<7;n++){
   String id=productionGreenhouse?"id:"+(n==0?"first_name":n==1?"last_name":"answer-"+n):"answer-"+n,value=n==2?"true":"Synthetic approved "+n;var type=n==2?QuestionEnums.AnswerType.BOOLEAN:QuestionEnums.AnswerType.TEXT;
   var q=new ObservedQuestion(saved,id,"Synthetic question "+n,type,true,true,n,Integer.toHexString(n+1).repeat(64));var segments=java.net.URI.create(url).getPath().split("/");if(segments.length>2&&!productionGreenhouse)q.context(new QuestionContext(QuestionContext.FormClassification.APPLICATION,"ASHBY",segments[1]+"/"+segments[2],"application-definition","section:0","",id,id,"ASHBY_FORM_CLASSIFICATION_V1","VERIFIED"));entities.persist(q);entities.flush();
   var owned=surveyQueue.reconcileObserved(app,q,null,QuestionEnums.Classification.CONTEXTUAL,false);surveyQueue.answer(owned.id(),value,q.getQuestionFingerprint());surveyQueue.approve(owned.id(),q.getQuestionFingerprint());
   items.add(new Item(ItemKind.QUESTION,id,q.getQuestionText(),true,type.name(),"synthetic_"+n,QuestionMappingEnums.MappingState.CONFIRMED,"APPLICATION_APPROVED_ANSWER",ItemStatus.READY,false,value,null,null,null,n));
  }
  int index=7;
  for(var entry:List.of(List.of(productionGreenhouse?"id:resume":"_systemfield_resume","RESUME"),List.of(productionGreenhouse?"id:cover_letter":"cover","COVER_LETTER"))){
   jdbc.update("insert into observed_material_requirements(snapshot_id,external_field_id,material_type,field_label,required,accept_types,display_order,page_key) values(?,?,?,?,true,'.pdf',?,'application')",snapshot,entry.get(0),entry.get(1),entry.get(1),index);
   items.add(new Item(ItemKind.UPLOAD,entry.get(0),entry.get(1),true,"UPLOAD_"+entry.get(1),null,null,"APPLICATION_SELECTION",ItemStatus.READY,false,null,entry.get(1).equals("RESUME")?resume:cover,"fixture.pdf",null,index++));
  }
  plan=new Response(app,snapshot,"a".repeat(64),items,new Summary(9,9,0,9,0,0,0,true,List.of()));when(plans.get(app)).thenReturn(plan);
  var selection=mock(com.chengukargbo.careeros.writing.ApplicationCoverLetterSelectionService.Selection.class);when(selection.ready()).thenReturn(true);when(selection.materialId()).thenReturn(cover);when(selection.deliveryFilename()).thenReturn("Disclosed_CoverLetter.pdf");when(covers.current(eq(app),any(),anyLong())).thenReturn(selection);
  approval=null;entities.flush();entities.clear();
 }
 @Test void importedFiveApplicationBatchHasIndependentVerifiedOutcomes()throws Exception{
  String prefix="Synthetic 190 "+UUID.randomUUID();var csv=new StringBuilder("company_name,position_title,application_url,work_arrangement,job_description,status,cover_letter_needed\n");
  for(int n=0;n<5;n++)csv.append(prefix).append('-').append(n).append(",Scoped upload fixture,").append(n==3?"https://careeros-unsupported.invalid/":"https://jobs.ashbyhq.com/careeros-fixture/").append(UUID.randomUUID()).append(n==4?",ONSITE,In-office availability: 5 days/week in our New York or San Francisco office.,SAVED,true\n":",REMOTE,Responsibilities: Build synthetic remote software. Requirements: Verified fixture engineering experience.,SAVED,true\n");
  byte[] bytes=csv.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);var parsed=csvParser.parse(bytes);assertThat(parsed.rows()).hasSize(5);
  csvPreview.preview(new org.springframework.mock.web.MockMultipartFile("file","controlled-190.csv","text/csv",bytes));
  var imported=importPersistence.persist(new com.chengukargbo.careeros.importing.persistence.ImportPersistenceRequest("controlled-190.csv",5,parsed.rows().stream().map(r->new com.chengukargbo.careeros.importing.persistence.SelectedImportRowRequest(r.rowNumber(),r.fields())).toList()));
  assertThat(imported.failed()).isZero();assertThat(imported.rows()).hasSize(5);var fixtures=new ArrayList<ImportedFixture>();
  for(int n=0;n<5;n++){
   var row=imported.rows().get(n);assertThat(tracker.findByJobOpportunityId(row.jobOpportunityId()).applicationId()).isEqualTo(row.applicationId());seedImportedFixture(row.applicationId());
   if(n<2)appendRenderedRadio(false,true,n==0);if(n==2)appendRenderedRadio(true,false);if(n==1)prepareMissingCoverLetterFixture();if(n==4)preparationAuthority.confirmRemoteConstraint(app);
   fixtures.add(importedFixture());
  }
  var batch=applicationBatches.create(fixtures.stream().map(ImportedFixture::application).toList(),true,true,true);applicationBatches.start(batch.id());TestTransaction.flagForCommit();TestTransaction.end();
  var directory=Path.of(System.getProperty("user.dir")).toAbsolutePath().getParent();var dispatch=new ProcessBuilder(System.getenv().getOrDefault("CAREEROS_WORKER_NODE","node"),directory.resolve("scripts/dispatch-controlled-batch.mjs").toString(),Integer.toString(port),batch.id().toString()).directory(directory.toFile()).redirectError(ProcessBuilder.Redirect.INHERIT).start();assertThat(dispatch.waitFor(90,java.util.concurrent.TimeUnit.SECONDS)).isTrue();assertThat(dispatch.exitValue()).isZero();TestTransaction.start();entities.clear();
  for(int n=0;n<2;n++){useImportedFixture(fixtures.get(n));executeControlledJourney(batch,true,n==1,false,true);}
  var result=applicationBatches.get(batch.id());assertThat(result.progress().submitted()).isEqualTo(2);
  assertThat(result.items().stream().filter(i->i.applicationId().equals(fixtures.get(2).application())).findFirst().orElseThrow().outcomeCategory()).isEqualTo("NEEDS_YOU");
  assertThat(result.items().stream().filter(i->i.applicationId().equals(fixtures.get(3).application())).findFirst().orElseThrow().outcomeCategory()).isEqualTo("UNSUPPORTED_PROVIDER");
  assertThat(result.items().stream().filter(i->i.applicationId().equals(fixtures.get(4).application())).findFirst().orElseThrow().resultCode()).isEqualTo("JOB_ELIGIBILITY_CONFLICT");
  assertThat(jdbc.queryForObject("select count(*) from application_batch_events where batch_id=? and event_type='BATCH_SUBMISSION_AUTHORIZED'",Integer.class,batch.id())).isEqualTo(1);
  useImportedFixture(fixtures.get(2));TestTransaction.flagForCommit();TestTransaction.end();
  var assisted=new ProcessBuilder(System.getenv().getOrDefault("CAREEROS_WORKER_NODE","node"),directory.resolve("scripts/ashby-survey-needs-you.mjs").toString(),Integer.toString(port),app.toString()).directory(directory.toFile()).redirectError(ProcessBuilder.Redirect.INHERIT).start();assertThat(assisted.waitFor(60,java.util.concurrent.TimeUnit.SECONDS)).isTrue();assertThat(assisted.exitValue()).isZero();TestTransaction.start();entities.clear();
  var reviewedSelection=plans.get(app).items().stream().filter(i->i.externalId().startsWith("survey:")).findFirst().orElseThrow();assertThat(reviewedSelection.selectionBinding()).as("Current reviewed fixture selection: %s",reviewedSelection).isNotNull();assertThat(review.get(app).unresolved()).isZero();
  assertThat(jdbc.queryForObject("select count(*) from application_human_review_tasks where application_id=? and external_control_id like 'survey:%' and state<>'RESOLVED'",Integer.class,app)).as("Canonical survey approval completes its exact Needs You task").isZero();
  assertThat(applicationBatches.get(batch.id()).state()).isEqualTo("RUNNING");
  TestTransaction.flagForCommit();TestTransaction.end();
  var resumed=new ProcessBuilder(System.getenv().getOrDefault("CAREEROS_WORKER_NODE","node"),directory.resolve("scripts/dispatch-controlled-batch.mjs").toString(),Integer.toString(port),batch.id().toString()).directory(directory.toFile()).redirectError(ProcessBuilder.Redirect.INHERIT).start();assertThat(resumed.waitFor(60,java.util.concurrent.TimeUnit.SECONDS)).isTrue();assertThat(resumed.exitValue()).isZero();TestTransaction.start();entities.clear();
  executeControlledJourney(batch,true,false,false,true);
  assertThat(applicationBatches.get(batch.id()).progress().submitted()).isEqualTo(3);
  assertThat(jdbc.queryForObject("select count(*) from application_batch_events where batch_id=? and event_type='BATCH_SUBMISSION_AUTHORIZED'",Integer.class,batch.id())).isEqualTo(1);


 }
 @Test void importedGreenhouseBatchContinuesAfterApplicantAnswer()throws Exception{
  productionGreenhouse=true;
  try{
   long fixtureJobBase=System.currentTimeMillis()*10L;String prefix="Synthetic 190 Greenhouse "+UUID.randomUUID();var csv=new StringBuilder("company_name,position_title,application_url,work_arrangement,job_description,status,cover_letter_needed\n");
   for(int n=0;n<5;n++)csv.append(prefix).append('-').append(n).append(",Scoped upload fixture,https://job-boards.greenhouse.io/careeros-fixture/jobs/").append(fixtureJobBase+n).append(n==4?",ONSITE,In-office availability: 5 days/week in our New York or San Francisco office.,SAVED,true\n":",REMOTE,Responsibilities: Build synthetic remote software. Requirements: Verified fixture engineering experience.,SAVED,true\n");
   byte[] bytes=csv.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);var parsed=csvParser.parse(bytes);
   csvPreview.preview(new org.springframework.mock.web.MockMultipartFile("file","controlled-greenhouse.csv","text/csv",bytes));
   var imported=importPersistence.persist(new com.chengukargbo.careeros.importing.persistence.ImportPersistenceRequest("controlled-greenhouse.csv",5,parsed.rows().stream().map(r->new com.chengukargbo.careeros.importing.persistence.SelectedImportRowRequest(r.rowNumber(),r.fields())).toList()));
   assertThat(imported.failed()).isZero();assertThat(imported.rows()).hasSize(5);assertThat(imported.rows()).allSatisfy(row->{assertThat(row.jobOpportunityId()).isNotNull();assertThat(row.applicationId()).isNotNull();});var fixtures=new ArrayList<ImportedFixture>();
   for(int n=0;n<5;n++){var row=imported.rows().get(n);assertThat(tracker.findByJobOpportunityId(row.jobOpportunityId()).applicationId()).isEqualTo(row.applicationId());seedImportedFixture(row.applicationId());if(n==1)prepareMissingCoverLetterFixture();if(n==2||n==3)appendGreenhouseException(n==3);if(n==4)preparationAuthority.confirmRemoteConstraint(app);useRealGreenhousePlan();fixtures.add(importedFixture());}
   var batch=applicationBatches.create(fixtures.stream().map(ImportedFixture::application).toList(),true,true,true);applicationBatches.start(batch.id());dispatchFixtureBatch(batch.id());
   for(int n=0;n<2;n++){useImportedFixture(fixtures.get(n));executeControlledJourney(batch,false,n==1,false,true);}
   var before=applicationBatches.get(batch.id());assertThat(before.progress().submitted()).isEqualTo(2);
   assertThat(before.items().stream().filter(i->i.applicationId().equals(fixtures.get(2).application())).findFirst().orElseThrow().outcomeCategory()).isEqualTo("NEEDS_YOU");
   assertThat(before.items().stream().filter(i->i.applicationId().equals(fixtures.get(3).application())).findFirst().orElseThrow().outcomeCategory()).isEqualTo("NEEDS_YOU");
   assertThat(before.items().stream().filter(i->i.applicationId().equals(fixtures.get(4).application())).findFirst().orElseThrow().resultCode()).isEqualTo("JOB_ELIGIBILITY_CONFLICT");
   useImportedFixture(fixtures.get(2));TestTransaction.flagForCommit();TestTransaction.end();var directory=Path.of(System.getProperty("user.dir")).toAbsolutePath().getParent();
   var assisted=new ProcessBuilder(System.getenv().getOrDefault("CAREEROS_WORKER_NODE","node"),directory.resolve("scripts/greenhouse-answer-needs-you.mjs").toString(),Integer.toString(port),app.toString()).directory(directory.toFile()).redirectError(ProcessBuilder.Redirect.INHERIT).start();assertThat(assisted.waitFor(60,java.util.concurrent.TimeUnit.SECONDS)).isTrue();assertThat(assisted.exitValue()).isZero();TestTransaction.start();entities.clear();
   assertThat(review.get(app).unresolved()).isZero();assertThat(applicationBatches.get(batch.id()).state()).isEqualTo("RUNNING");dispatchFixtureBatch(batch.id());executeControlledJourney(batch,false,false,false,true);
   assertThat(applicationBatches.get(batch.id()).progress().submitted()).isEqualTo(3);assertThat(applicationBatches.get(batch.id()).items().stream().filter(i->i.applicationId().equals(fixtures.get(2).application())).findFirst().orElseThrow().outcomeCategory()).isEqualTo("CONFIRMED_WITH_ASSISTANCE");assertThat(jdbc.queryForObject("select count(*) from application_batch_events where batch_id=? and event_type='BATCH_SUBMISSION_AUTHORIZED'",Integer.class,batch.id())).isEqualTo(1);
  }finally{productionGreenhouse=false;}
 }
 void dispatchFixtureBatch(Long batchId)throws Exception{
  TestTransaction.flagForCommit();TestTransaction.end();var directory=Path.of(System.getProperty("user.dir")).toAbsolutePath().getParent();var dispatch=new ProcessBuilder(System.getenv().getOrDefault("CAREEROS_WORKER_NODE","node"),directory.resolve("scripts/dispatch-controlled-batch.mjs").toString(),Integer.toString(port),batchId.toString()).directory(directory.toFile()).redirectError(ProcessBuilder.Redirect.INHERIT).start();assertThat(dispatch.waitFor(90,java.util.concurrent.TimeUnit.SECONDS)).isTrue();assertThat(dispatch.exitValue()).isZero();TestTransaction.start();entities.clear();
 }
 void appendGreenhouseException(boolean unsupported){
  var q=new ObservedQuestion(snapshots.findById(snapshot).orElseThrow(),"id:fixture_missing","Fixture availability confirmation",unsupported?QuestionEnums.AnswerType.MULTI_SELECT:QuestionEnums.AnswerType.BOOLEAN,true,true,8,"e".repeat(64));entities.persist(q);entities.flush();
  var task=surveyQueue.reconcileObserved(app,q,null,QuestionEnums.Classification.CONTEXTUAL,false);if(unsupported){q.add(new ObservedOption(q,"one","one","Fixture one",0,true));entities.flush();surveyQueue.answer(task.id(),browserJson.writeValueAsString(List.of("one")),q.getQuestionFingerprint());surveyQueue.approve(task.id(),q.getQuestionFingerprint());}entities.flush();entities.clear();
 }
 Long appendRenderedRadio(boolean required,boolean approved){return appendRenderedRadio(required,approved,true);}
 Long appendRenderedRadio(boolean required,boolean approved,boolean freeze){
  String destination=jdbc.queryForObject("select normalized_form_url from application_form_targets where id=?",String.class,target);
  var route=java.net.URI.create(destination).getPath().split("/");String field="_systemfield_eeoc_gender";
  var context=new QuestionContext(QuestionContext.FormClassification.SURVEY,"ASHBY",route[1]+"/"+route[2],"survey-definition","section:0","",field,field,"ASHBY_FORM_CLASSIFICATION_V1","VERIFIED");
  var q=new ObservedQuestion(snapshots.findById(snapshot).orElseThrow(),context.canonicalIdentity(),"Fixture choice",QuestionEnums.AnswerType.SINGLE_SELECT,required,true,8,"e".repeat(64));q.context(context);
  var labels=List.of("Fixture A","Fixture B","Decline");for(int n=0;n<labels.size();n++)q.add(new ObservedOption(q,field+"-labeled-radio-"+n,labels.get(n),labels.get(n),n,true));entities.persist(q);entities.flush();
  var owned=surveyQueue.reconcileObserved(app,q,null,QuestionEnums.Classification.SENSITIVE,false);
  if(approved){surveyQueue.answer(owned.id(),"Fixture B",q.getQuestionFingerprint());surveyQueue.approve(owned.id(),q.getQuestionFingerprint());}
  Long fixtureApp=app,fixtureSnapshot=snapshot,questionId=q.getId();entities.flush();entities.clear();var previous=plan;
  when(plans.get(fixtureApp)).thenAnswer(invocation->new org.springframework.transaction.support.TransactionTemplate(transactionManager).execute(tx->{
   var current=observed.findById(questionId).orElseThrow();var authority=source.forApplication(fixtureApp).stream().filter(v->v.externalId().equals(current.getExternalQuestionId())).findFirst().orElseThrow();
   var items=new ArrayList<>(previous.items());items.add(selectionPlanning.question(current,authority));int requiredCount=(int)items.stream().filter(Item::required).count(),blocked=(int)items.stream().filter(item->item.required()&&item.status()!=ItemStatus.READY).count();
   return new Response(fixtureApp,fixtureSnapshot,previous.snapshotFingerprint(),items,new Summary(items.size(),requiredCount,items.size()-requiredCount,requiredCount-blocked,blocked,(int)items.stream().filter(item->!item.required()&&item.status()!=ItemStatus.READY).count(),0,blocked==0,blocked==0?List.of():List.of("Fixture choice requires your answer")));
  }));plan=plans.get(app);if(approved&&freeze)approval=approvals.approve(app,new PreparationApprovalDtos.ApproveRequest(approvals.currentPlanHash(app),true)).approvalId();entities.flush();entities.clear();if(approved&&freeze)assertThat(approvals.status(fixtureApp).status()).as("Frozen rendered-radio preparation remains current after reload: %s",approvals.status(fixtureApp)).isEqualTo(PreparationApprovalDtos.Status.CURRENT);return owned.id();
 }
 @Test void humanAuthorshipPolicyStopsDelegatedWritingBeforeInference(){
  approvedQuestions(true,7,0);prepareMissingCoverLetterFixture();
  jdbc.update("update application_writing_policy_evidence set writing_policy='USER_AUTHORED_REQUIRED' where application_id=?",app);
  jdbc.update("delete from application_human_review_tasks where application_id=? and external_control_id='CAREEROS_PROVIDER_UPLOAD_AUTHORITY'",app);
  var batch=applicationBatches.create(List.of(app),true,true,true);applicationBatches.start(batch.id());var claim=applicationBatches.claimNext(batch.id());assertThat(claim).isNotNull();
  var boundary=applicationBatches.prepareOwnedWriting(batch.id(),claim.item().id(),new com.chengukargbo.careeros.batch.ApplicationBatchService.FieldAuthorityRequest(claim.claimToken()));
  assertThat(boundary.kind()).isEqualTo("WRITING");assertThat(boundary.actionableUserWork()).isTrue();
  assertThat(jdbc.queryForObject("select count(*) from writing_intelligence_steps where application_id=?",Integer.class,app)).isZero();
  assertThat(jdbc.queryForObject("select count(*) from writing_artifacts a join writing_revisions r on r.id=a.writing_revision_id join writing_contents c on c.id=r.writing_content_id where c.application_id=?",Integer.class,app)).isZero();
  assertThat(applicationExecutions.latest(app)).isNull();assertThat(jdbc.queryForObject("select count(*) from submission_authorizations where application_id=?",Integer.class,app)).isZero();
 }
 @Autowired com.chengukargbo.careeros.generation.ApplicationGenerationContextService generationContexts;
 Long originalWritingResume,writingFixtureResume;boolean writingProfileChanged;
 @AfterEach void restoreWritingFixtureProfile(){if(!writingProfileChanged)return;
  if(TestTransaction.isActive()){TestTransaction.flagForRollback();TestTransaction.end();}
  new org.springframework.transaction.support.TransactionTemplate(transactionManager).executeWithoutResult(tx->jdbc.update("update applicant_profiles set default_resume_material_id=? where profile_key='PRIMARY' and default_resume_material_id=?",originalWritingResume,writingFixtureResume));
  writingProfileChanged=false;TestTransaction.start();
 }
 void prepareMissingCoverLetterFixture(){
  originalWritingResume=jdbc.queryForObject("select default_resume_material_id from applicant_profiles where profile_key='PRIMARY'",Long.class);writingFixtureResume=resume;writingProfileChanged=true;
  jdbc.update("update applicant_profiles set default_resume_material_id=? where profile_key='PRIMARY'",resume);
  jdbc.update("update career_materials set active=false where id=?",cover);
  jdbc.update("delete from preparation_approval_items where approval_id in(select id from preparation_approvals where application_id=?)",app);jdbc.update("delete from preparation_approvals where application_id=?",app);
  var structure=new com.chengukargbo.careeros.resume.StructuredResume(null,"I develop accessible web applications. I test form behavior and verify document attachments.",List.of(),List.of(),List.of(),List.of(),List.of());
  var material=jdbc.queryForMap("select content_sha256,updated_at from career_materials where id=?",resume);
  entities.persist(new com.chengukargbo.careeros.resume.ResumeExtraction(resume,(String)material.get("content_sha256"),jdbc.queryForObject("select updated_at from career_materials where id=?",OffsetDateTime.class,resume),"1.1",structure.summary(),browserJson.writeValueAsString(structure)));entities.flush();
  var fixtureUrl=jdbc.queryForObject("select application_url from job_opportunities where id=?",String.class,job);
  generationContexts.recordOfficial(app,new com.chengukargbo.careeros.generation.OfficialJobPostingSource.Posting(fixtureUrl,fixtureUrl,"Scoped upload fixture","Responsibilities\nBuild accessible remote software.\nRequirements\nTest form behavior."));
  jdbc.update("insert into application_writing_policy_evidence(application_id,scope,writing_policy,evidence_hash,evidence_source,observed_at) values(?,'APPLICATION','AI_ALLOWED',repeat('f',64),'APPLICATION_NOTICE',now())",app);
  doCallRealMethod().when(covers).current(eq(app),any(),anyLong());
  var previous=plan;Long writingApp=app,writingSnapshot=snapshot;
  when(plans.get(writingApp)).thenAnswer(invocation->{
   var selected=covers.current(writingApp,"*/*",5_242_880);var all=previous.items().stream().map(item->!"UPLOAD_COVER_LETTER".equals(item.inputType())?item:new Item(item.kind(),item.externalId(),item.label(),true,item.inputType(),null,null,"APPLICATION_SELECTION",selected.ready()?ItemStatus.READY:ItemStatus.BLOCKED_AUTHORITY,!selected.ready(),null,selected.materialId(),selected.deliveryFilename(),selected.issue(),item.displayOrder())).toList();
   return new Response(writingApp,writingSnapshot,previous.snapshotFingerprint(),all,new Summary(all.size(),all.size(),0,selected.ready()?all.size():all.size()-1,selected.ready()?0:1,0,0,selected.ready(),selected.ready()?List.of():List.of("Cover letter required")));
  });entities.clear();
 }
 @Autowired com.chengukargbo.careeros.humanreview.SupervisedBrowserSessionService supervised;
 @Autowired org.springframework.transaction.PlatformTransactionManager transactionManager;
 @Autowired PreparationNextBoundaryService nextBoundary;
 @Autowired com.chengukargbo.careeros.humanreview.HumanFinalizationService humanFinalization;
 @Autowired com.chengukargbo.careeros.humanreview.HumanReviewService humanReview;
 @Test void savedTaskCommentsSurviveCompletionAndDoNotAuthorizeExecution(){
  var task=humanReview.queue(app,null,com.chengukargbo.careeros.handoff.HumanActionRequest.Category.REVIEW_REQUIRED_FIELDS,"Synthetic question","synthetic-feedback",session);
  String before=jdbc.queryForObject("select md5(to_jsonb(a)::text) from applications a where id=?",String.class,app);
  humanReview.feedback(app,task.id(),"Synthetic applicant problem");humanReview.feedback(app,task.id(),"Synthetic applicant problem");
  assertThat(humanReview.completion(app,task.id()).completed()).isFalse();
  jdbc.update("update application_human_review_tasks set state='RESOLVED' where id=?",task.id());
  assertThat(humanReview.completion(app,task.id()).completed()).isFalse(); // A disappeared task or comment is not accepted completion.
  humanReview.resolveLocal(app,task.id());assertThat(humanReview.completion(app,task.id()).completed()).isTrue();
  entities.flush();jdbc.update("update application_human_review_tasks set intervention_state='CANCELLED' where id=?",task.id());entities.clear();
  assertThat(humanReview.completion(app,task.id()).completed()).isFalse();
  assertThat(jdbc.queryForObject("select count(*) from human_intervention_events where human_review_task_id=? and event_type='APPLICANT_REVIEW_FEEDBACK' and safe_metadata_json->>'comment'='Synthetic applicant problem'",Integer.class,task.id())).isEqualTo(1);
  assertThat(jdbc.queryForObject("select md5(to_jsonb(a)::text) from applications a where id=?",String.class,app)).isEqualTo(before);
  assertThat(jdbc.queryForObject("select count(*) from preparation_execution_authorizations where application_id=?",Integer.class,app)).isZero();
  assertThatThrownBy(()->humanReview.feedback(app+999999,task.id(),"Wrong application")).hasMessageContaining("another application");
 }

 @org.junit.jupiter.params.ParameterizedTest @org.junit.jupiter.params.provider.ValueSource(strings={"COMPLETE_HUMAN_CHALLENGE","HUMAN_PROVIDER_INPUT_REQUIRED","FINAL_APPLICATION_REVIEW"})
 void legacyOwnedIntermediateHandoffRoutesWithoutExecution(String category){
  approvedQuestions();var browser=supervised.create(app,session);supervised.state(browser.sessionId(),"WAITING_FOR_HUMAN");
  Long task=jdbc.queryForObject("insert into application_human_review_tasks(application_id,category,compact_status,explanation,state,preparation_session_id,supervised_browser_session_id,return_channel_ready_at,created_at,updated_at) select ?,?,'REVIEW','Synthetic legacy handoff','IN_PROGRESS',?,id,now(),now(),now() from supervised_browser_sessions where opaque_id=? returning application_human_review_tasks.id",Long.class,app,category,session,browser.sessionId());
  entities.flush();assertThat(decisions.get(app).state()).isEqualTo(ApplicationContinuationService.State.PROVIDER_ACTIVITY);supervised.command(browser.sessionId(),"HAND_BACK",app,task);assertThat(supervised.get(browser.sessionId()).command()).isEqualTo("HAND_BACK");
  assertThat(jdbc.queryForObject("select count(*) from application_execution_operations where application_id=?",Integer.class,app)).isZero();
 }
 @Test void ownedHumanFinalizationRoutesWithoutFullExecutionAndRejectsStaleLineage() throws Exception {
  boolean committedHold="true".equals(System.getenv("FIXTURE_COMMITTED_APPLIED_HOLD"));
  String restartSeed=System.getenv("FIXTURE_RECOVERY_RESTART_SEED");
  boolean rollbackCases=restartSeed==null&&!committedHold&&!"true".equals(System.getenv("FIXTURE_COMMITTED_RETRY"));
  approvedQuestions();var browser=supervised.create(app,session);supervised.state(browser.sessionId(),"WAITING_FOR_HUMAN");
  // A prepared field plan is local evidence, not permission for a new employer interaction.
  Long fieldPlan=jdbc.queryForObject("insert into approved_field_plans(session_id,generated_at) values(?,now()) returning id",Long.class,session);
  Long taskId=jdbc.queryForObject("insert into application_human_review_tasks(application_id,category,compact_status,explanation,state,external_control_id,intervention_state,preparation_session_id,supervised_browser_session_id,created_at,updated_at) select ?,'PROVIDER_MANUAL_ACTION','MANUAL','Finish the synthetic application','IN_PROGRESS','HUMAN_FINALIZATION','PENDING_USER',?,id,now(),now() from supervised_browser_sessions where opaque_id=? returning application_human_review_tasks.id",Long.class,app,session,browser.sessionId());
  jdbc.update("insert into human_finalization_boundaries(application_id,preparation_session_id,snapshot_id,preparation_approval_id,approved_field_plan_id,supervised_browser_session_id,human_review_task_id,provider,form_external_key,execution_mode,prepared_summary,human_owned_actions,state,browser_live_at_transfer,transferred_at) select ?,?,?,?,?,id,?,'ASHBY','ashby:upload-fixture:requisition','HUMAN_FINALIZATION','{}'::jsonb,'[\"FINAL_REVIEW\",\"SUBMIT\"]'::jsonb,'ACTIVE',true,now() from supervised_browser_sessions where opaque_id=?",app,session,snapshot,approval,fieldPlan,taskId,browser.sessionId());
  entities.flush();assertThat(jdbc.queryForObject("select external_control_id from application_human_review_tasks where id=?",String.class,taskId)).isEqualTo("HUMAN_FINALIZATION");
  assertThat(nextBoundary.get(app).kind()).isEqualTo("HUMAN_FINALIZATION");assertThat(decisions.get(app).state()).isEqualTo(ApplicationContinuationService.State.PROVIDER_ACTIVITY);
  assertThat(jdbc.queryForObject("select count(*) from application_execution_operations where application_id=?",Integer.class,app)).isZero();
  Long finalizationId=jdbc.queryForObject("select id from human_finalization_boundaries where human_review_task_id=?",Long.class,taskId);assertThat(humanFinalization.get(app,finalizationId).finalSubmissionConsent()).isFalse();if(rollbackCases)assertThatThrownBy(()->humanFinalization.consent(app,finalizationId,false)).hasMessageContaining("invalid");assertThat(humanFinalization.consent(app,finalizationId,true).finalSubmissionConsent()).isTrue();humanFinalization.consent(app,finalizationId,true);assertThat(jdbc.queryForObject("select count(*) from human_intervention_events where human_review_task_id=? and event_type='MANUAL_SUBMISSION_CONSENT'",Integer.class,taskId)).isEqualTo(1);assertThat(jdbc.queryForObject("select count(*) from submission_authorizations where application_id=?",Integer.class,app)).isZero();
  humanFinalization.feedback(app,finalizationId,"Synthetic problem note");humanFinalization.feedback(app,finalizationId,"Synthetic problem note");
  assertThat(jdbc.queryForObject("select count(*) from human_intervention_events where human_review_task_id=? and event_type='APPLICANT_REVIEW_FEEDBACK'",Integer.class,taskId)).isEqualTo(1);
  if(rollbackCases)assertThatThrownBy(()->humanFinalization.feedback(app+1000000,finalizationId,"Wrong application")).hasMessageContaining("invalid");
  if(rollbackCases)assertThatThrownBy(()->humanFinalization.feedback(app,finalizationId,"x".repeat(4001))).hasMessageContaining("4,000");
  supervised.command(browser.sessionId(),"FOCUS",app,taskId);
  jdbc.update("update supervised_browser_sessions set last_seen_at=now()-interval '3 minutes' where opaque_id=?",browser.sessionId());entities.clear();assertThat(nextBoundary.activeHandoffKind(app)).isNull();
  jdbc.update("update supervised_browser_sessions set last_seen_at=now() where opaque_id=?",browser.sessionId());jdbc.update("update application_human_review_tasks set preparation_session_id=null where id=?",taskId);assertThat(nextBoundary.activeHandoffKind(app)).isNull();
  jdbc.update("update application_human_review_tasks set preparation_session_id=? where id=?",session,taskId);
  jdbc.update("update application_human_review_tasks set state='RESOLVED' where id=?",taskId);assertThat(nextBoundary.activeHandoffKind(app)).isNull();
  assertThat(humanFinalization.outcome(app,finalizationId,"UNSURE","Synthetic uncertain outcome").outcomeProvenance()).isEqualTo("USER");assertThat(jdbc.queryForObject("select status from applications where id=?",String.class,app)).isNotEqualTo("APPLIED");
  jdbc.update("update application_human_review_tasks set state='PENDING' where id=?",taskId);
  assertThat(nextBoundary.get(app).resultCode()).isEqualTo("SUBMISSION_CONFIRMATION_REQUIRED");
  for(int hours:new int[]{1,3,6,12,24,48,72,168}){
   var hold=humanFinalization.hold(app,finalizationId,hours);
   assertThat(hold.returnAt()).isEqualTo(jdbc.queryForObject(
       "select now()+cast(? as integer)*interval '1 hour'",java.time.OffsetDateTime.class,hours));
   assertThat(humanFinalization.currentHold(app,finalizationId)).isEqualTo(hold);
   assertThat(nextBoundary.get(app).actionableUserWork()).isFalse();
  }
  jdbc.update("""
      update human_intervention_events set safe_metadata_json=jsonb_set(safe_metadata_json,'{returnAt}',to_jsonb(now()-interval '1 second'))
      where id=(select max(id) from human_intervention_events where human_review_task_id=? and event_type='SUBMISSION_RECOVERY_HOLD')
      """,taskId);
  assertThat(humanFinalization.currentHold(app,finalizationId).returnAt()).isNull();
  assertThat(nextBoundary.get(app).actionableUserWork()).isTrue();
  assertThat(nextBoundary.get(app).resultCode()).isEqualTo("SUBMISSION_CONFIRMATION_REQUIRED");
  assertThat(humanFinalization.get(app,finalizationId).state()).isEqualTo("SUBMISSION_UNCERTAIN");
  assertThat(jdbc.queryForObject("select count(*) from submission_authorizations where application_id=?",Integer.class,app)).isZero();

  if(restartSeed!=null){
   requireDisposableRecoveryDatabase();
   var held=humanFinalization.hold(app,finalizationId,24);
   String sessionId="";
   if("retry".equals(restartSeed)){
    supervised.state(browser.sessionId(),"ENDED");
    entities.flush();
    doNothing().when(continuation).launchApplicantLed(anyLong(),anyString(),anyLong());
    sessionId=humanFinalization.prepareRetry(app,finalizationId,true).sessionId();
   }
   String capturedPlan=Base64.getEncoder().encodeToString(new tools.jackson.databind.ObjectMapper().writeValueAsBytes(plans.get(app)));
   TestTransaction.flagForCommit();
   TestTransaction.end();
   java.nio.file.Files.writeString(Path.of(System.getenv("FIXTURE_RECOVERY_RESTART_RECORDS")),
       restartSeed+"|"+app+"|"+finalizationId+"|"+held.returnAt()+"|"+sessionId+"|"+capturedPlan+"\n",
       java.nio.file.StandardOpenOption.CREATE,java.nio.file.StandardOpenOption.APPEND);
   return;
  }
  if(committedHold){
   assertThat(jdbc.queryForObject("select current_database()",String.class)).isEqualTo("career_os_dry_run_195x");
   assertThat(jdbc.queryForObject("select current_setting('data_directory')",String.class))
       .startsWith("/private/tmp/careeros-195x.").endsWith("/data");
   var held=humanFinalization.hold(app,finalizationId,24);
   TestTransaction.flagForCommit();
   TestTransaction.end();
   try{
    assertThat(humanFinalization.currentHold(app,finalizationId)).isEqualTo(held);
    humanFinalization.outcome(app,finalizationId,"YES_SUBMITTED");
    jdbc.update("""
        update human_intervention_events set safe_metadata_json=jsonb_set(safe_metadata_json,'{returnAt}',to_jsonb(now()-interval '1 second'))
        where human_review_task_id=? and event_type='SUBMISSION_RECOVERY_HOLD'
        """,taskId);
    assertThat(fixtureContext.getBean(com.chengukargbo.careeros.applications.ApplicationTrackerService.class)
        .needsYouQueue()).noneMatch(row->app.equals(row.applicationId()));
    assertThat(nextBoundary.get(app).kind()).isEqualTo("APPLIED");
    assertThat(jdbc.queryForObject("select count(*) from submission_authorizations where application_id=?",Integer.class,app)).isZero();
   }finally{TestTransaction.start();}
   return;
  }
  supervised.state(browser.sessionId(),"ENDED");
  assertThat(humanFinalization.applicantEntry(app).available()).isFalse();
  if("true".equals(System.getenv("FIXTURE_COMMITTED_RETRY"))){
   assertThat(jdbc.queryForObject("select current_setting('data_directory')",String.class))
       .startsWith("/private/tmp/careeros-195x.").endsWith("/data");
   assertThat(System.getenv("CAREEROS_WORKER_NODE")).endsWith("/scripts/automatic-verification-fixture-node.sh");
   var launcher=org.springframework.test.util.AopTestUtils.getUltimateTargetObject(continuation);
   entities.flush();
   org.springframework.test.util.ReflectionTestUtils.setField(launcher,"applicantLedApiUrl","http://127.0.0.1:"+port);
   jdbc.update("update application_form_targets set normalized_form_url='https://fixture195y.invalid/apply', external_form_key='generic:https://fixture195y.invalid/apply' where id=?",target);
   entities.clear();
   TestTransaction.flagForCommit();
   TestTransaction.end();
   String retrySession=null;
   try{
    var root=Path.of(System.getProperty("user.dir")).toAbsolutePath().getParent();
    var log=java.nio.file.Files.createTempFile("195y-headed-", ".log");
    var browserTest=new ProcessBuilder(System.getenv("FIXTURE_NODE"),root.resolve("scripts/automatic-verification-controller.mjs").toString(),
        "http://127.0.0.1:"+port,app.toString(),System.getenv("FIXTURE_FORM_LOG"))
        .redirectErrorStream(true).redirectOutput(log.toFile()).start();
    try{
     assertThat(browserTest.waitFor(75,java.util.concurrent.TimeUnit.SECONDS)).as(log.toString()).isTrue();
     assertThat(browserTest.exitValue()).as(java.nio.file.Files.readString(log)).isZero();
    }finally{browserTest.destroyForcibly();}
    retrySession=supervised.active(app).sessionId();
    var next=humanFinalization.latest(app);
    assertThat(next.boundaryId()).isNotEqualTo(finalizationId);
    assertThat(next.finalSubmissionConsent()).isFalse();
    assertThat(humanFinalization.get(app,finalizationId).state()).isEqualTo("SUBMISSION_UNCERTAIN");
    assertThat(java.nio.file.Files.readAllLines(Path.of(System.getenv("FIXTURE_FORM_LOG"))))
        .containsExactly("fixture document served");
   }finally{
    var activeRetry=supervised.active(app);
    if(activeRetry!=null)supervised.state(activeRetry.sessionId(),"CANCELLED");
    TestTransaction.start();
   }
   return;
  }
  humanFinalization.hold(app,finalizationId,24);
  var retry=humanFinalization.prepareRetry(app,finalizationId,true);
  assertThat(retry.sessionId()).isNotEqualTo(browser.sessionId());
  assertThat(retry.automatedMutationAuthorized()).isFalse();
  assertThat(humanFinalization.prepareRetry(app,finalizationId,true).sessionId()).isEqualTo(retry.sessionId());
  var recreated=fixtureContext.getAutowireCapableBeanFactory()
      .createBean(com.chengukargbo.careeros.humanreview.HumanFinalizationService.class);
  assertThat(recreated.applicantContract(app,retry.sessionId())).isEqualTo(retry);
  assertThat(recreated.prepareRetry(app,finalizationId,true).sessionId()).isEqualTo(retry.sessionId());
  assertThat(humanFinalization.currentHold(app,finalizationId).returnAt()).isNull();
  assertThat(humanFinalization.get(app,finalizationId).state()).isEqualTo("SUBMISSION_UNCERTAIN");
  assertThat(jdbc.queryForObject("""
      select count(*) from human_intervention_events e join application_human_review_tasks t on t.id=e.human_review_task_id
      where t.application_id=? and e.event_type='APPLICANT_SUBMISSION_RETRY'
        and e.safe_metadata_json->>'priorBoundaryId'=cast(? as text)
      """,Integer.class,app,finalizationId)).isEqualTo(1);
  assertThat(jdbc.queryForObject("select count(*) from submission_authorizations where application_id=?",Integer.class,app)).isZero();

  supervised.state(retry.sessionId(),"ENDED");
  var held=humanFinalization.hold(app,finalizationId,72);
  assertThat(recreated.currentHold(app,finalizationId)).isEqualTo(held);
  humanFinalization.outcome(app,finalizationId,"YES_SUBMITTED");
  assertThat(nextBoundary.get(app).kind()).isEqualTo("APPLIED");
  assertThat(nextBoundary.get(app).actionableUserWork()).isFalse();
  assertThat(recreated.currentHold(app,finalizationId).returnAt()).isNull();
  assertThat(recreated.applicantEntry(app).available()).isFalse();

 }
 private void requireDisposableRecoveryDatabase(){
  assertThat(jdbc.queryForObject("select current_database()",String.class)).isEqualTo("career_os_dry_run_195x");
  assertThat(jdbc.queryForObject("select current_setting('data_directory')",String.class))
      .startsWith("/private/tmp/careeros-195x.").endsWith("/data");
 }

 @Test
 @org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named="FIXTURE_RECOVERY_RESTART_RECORDS",matches=".+")
 void committedRecoveryRecordsSurviveNewBackend() throws Exception {
  requireDisposableRecoveryDatabase();
  var client=java.net.http.HttpClient.newHttpClient();
  var json=new tools.jackson.databind.ObjectMapper();
  var records=java.nio.file.Files.readAllLines(Path.of(System.getenv("FIXTURE_RECOVERY_RESTART_RECORDS")));
  assertThat(records).hasSize(2);
  for(String line:records){
   var values=line.split("\\|",-1);
   long application=Long.parseLong(values[1]),boundary=Long.parseLong(values[2]);
   when(plans.get(application)).thenReturn(json.readValue(Base64.getDecoder().decode(values[5]),AtsPreparationPlanDtos.Response.class));
   String url="http://127.0.0.1:"+port+"/api/applications/"+application+"/human-finalization";
   var latest=client.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create(url+"/latest")).GET().build(),
       java.net.http.HttpResponse.BodyHandlers.ofString());
   assertThat(latest.statusCode()).isEqualTo(200);
   assertThat(json.readTree(latest.body()).get("state").asText()).isEqualTo("SUBMISSION_UNCERTAIN");
   if("hold".equals(values[0])){
    var response=client.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create(url+"/"+boundary+"/hold")).GET().build(),
        java.net.http.HttpResponse.BodyHandlers.ofString());
    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(java.time.OffsetDateTime.parse(json.readTree(response.body()).get("returnAt").asText()).toInstant())
        .isEqualTo(java.time.OffsetDateTime.parse(values[3]).toInstant());
    assertThat(nextBoundary.get(application).actionableUserWork()).isFalse();
    jdbc.update("""
        update human_intervention_events set safe_metadata_json=jsonb_set(safe_metadata_json,'{returnAt}',to_jsonb(now()-interval '1 second'))
        where event_type='SUBMISSION_RECOVERY_HOLD' and human_review_task_id=
          (select human_review_task_id from human_finalization_boundaries where id=?)
        """,boundary);
    assertThat(nextBoundary.get(application).actionableUserWork()).isTrue();
   }else{
    var response=client.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create(url+"/"+boundary+"/prepare-retry"))
        .header("Content-Type","application/json").POST(java.net.http.HttpRequest.BodyPublishers.ofString("{\"acknowledged\":true}")).build(),
        java.net.http.HttpResponse.BodyHandlers.ofString());
    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    assertThat(json.readTree(response.body()).get("sessionId").asText()).isEqualTo(values[4]);
    assertThat(json.readTree(response.body()).get("automatedMutationAuthorized").asBoolean()).isFalse();
   }
   assertThat(jdbc.queryForObject("select count(*) from submission_authorizations where application_id=?",Integer.class,application)).isZero();
  }
 }
 @Test void companionReadinessPrecedesLaunchAndCannotOverwriteCommands(){
  var browser=supervised.create(app,session);var gate=supervised.requireController(browser.sessionId(),app);
  assertThat(gate.accepted()).isFalse();assertThat(gate.present()).isFalse();assertThat(nextBoundary.get(app).kind()).isEqualTo("BROWSER_READINESS");
  assertThatThrownBy(()->supervised.claimControllerLaunch(browser.sessionId(),app)).hasMessageContaining("connected companion controller");
  supervised.controllerPresence(browser.sessionId(),app);supervised.controllerDecision(browser.sessionId(),app,false);entities.flush();assertThat(jdbc.queryForObject("select state from application_human_review_tasks where id=?",String.class,gate.taskId())).isEqualTo("PENDING");
  assertThat(supervised.controllerStatus(browser.sessionId(),app).accepted()).isFalse();supervised.controllerDecision(browser.sessionId(),app,true);assertThat(supervised.claimControllerLaunch(browser.sessionId(),app).launchClaimed()).isTrue();
  assertThatThrownBy(()->supervised.claimControllerLaunch(browser.sessionId(),app)).hasMessageContaining("connected companion controller");
  supervised.state(browser.sessionId(),"ACTIVE");supervised.controllerDecision(browser.sessionId(),app,false);assertThat(supervised.controllerStatus(browser.sessionId(),app).accepted()).isFalse();supervised.controllerDecision(browser.sessionId(),app,true);
  supervised.command(browser.sessionId(),"CANCEL",app,gate.taskId());long version=supervised.get(browser.sessionId()).commandVersion();supervised.controllerPresence(browser.sessionId(),app);supervised.heartbeat(browser.sessionId());assertThat(supervised.get(browser.sessionId()).command()).isEqualTo("CANCEL");assertThat(supervised.get(browser.sessionId()).commandVersion()).isEqualTo(version);
  assertThatThrownBy(()->supervised.controllerPresence(browser.sessionId(),app+1000000)).hasMessageContaining("does not own");
  assertThat(jdbc.queryForObject("select count(*) from human_intervention_events where human_review_task_id=? and event_type='SUPERVISED_LAUNCH_CLAIMED'",Integer.class,gate.taskId())).isEqualTo(1);
 }
 @Test void readOnlyInspectionCannotBeConvertedToSupervisedCompletion(){var browser=supervised.createInspection(app,session,UUID.randomUUID().toString());assertThatThrownBy(()->supervised.requireController(browser.sessionId(),app)).hasMessageContaining("does not own");assertThatThrownBy(()->supervised.controllerPresence(browser.sessionId(),app)).hasMessageContaining("does not own");assertThat(jdbc.queryForObject("select count(*) from human_intervention_events where supervised_browser_session_id=(select id from supervised_browser_sessions where opaque_id=?)",Integer.class,browser.sessionId())).isZero();}
 @Test void applicantLedEntryIsOwnedIdempotentAndStopsOnChangedDocuments(){
  approvedQuestions();var stopped=stoppedForm(false,true);doNothing().when(continuation).requireApplicantLedRuntime();doNothing().when(continuation).launchApplicantLed(anyLong(),anyString(),anyLong());
  var entered=humanFinalization.startApplicantLed(app,true);assertThat(humanFinalization.startApplicantLed(app,true).sessionId()).isEqualTo(entered.sessionId());assertThat(entered.applicantOwned()).isTrue();assertThat(entered.automatedMutationAuthorized()).isFalse();
  assertThatThrownBy(()->humanFinalization.applicantContract(app+1,entered.sessionId())).hasMessageContaining("invalid");
  jdbc.update("update career_materials set content_sha256=repeat('f',64) where id=?",resume);entities.clear();assertThatThrownBy(()->humanFinalization.applicantContract(app,entered.sessionId())).hasMessageContaining("current applicant-led preparation");
  assertThat(jdbc.queryForObject("select state from provider_upload_operations where id=?",String.class,stopped.operation().id())).isEqualTo("INDETERMINATE");assertThat(jdbc.queryForObject("select count(*) from submission_authorizations where application_id=?",Long.class,app)).isZero();
 }
 @Test void applicantLedEntryCannotConvertAnInspectionLifecycle(){
  approvedQuestions();jdbc.update("insert into approved_field_plans(session_id,generated_at) values(?,now())",session);var inspection=supervised.createInspection(app,session,"synthetic-inspection");assertThatThrownBy(()->humanFinalization.startApplicantLed(app,true)).hasMessageContaining("current applicant-led preparation");assertThat(jdbc.queryForObject("select count(*) from human_intervention_events e join application_human_review_tasks t on t.id=e.human_review_task_id where t.application_id=? and event_type='APPLICANT_LED_ENTRY'",Long.class,app)).isZero();
 }
 @Test void headedApplicantLedJourneyPreservesHistoricalOperation()throws Exception{
  approvedQuestions();var stopped=stoppedForm(false,true);
  // This employer fixture contains seven approved fields and three surveys, not the
  // parent upload fixture's Name control. Keep its saved observation consistent
  // with its form and plan; otherwise the controller correctly opens that question.
  jdbc.update("update observed_questions set active=false where snapshot_id=? and external_question_id='_systemfield_name'",snapshot);
  entities.clear();assertThat(review.get(app).unresolved()).isZero();entities.flush();entities.clear();String before=jdbc.queryForObject("select md5(to_jsonb(o)::text) from provider_upload_operations o where id=?",String.class,stopped.operation().id());
  doNothing().when(continuation).requireApplicantLedRuntime();doNothing().when(continuation).launchApplicantLed(anyLong(),anyString(),anyLong());
  assertThat(humanFinalization.applicantEntry(app).available()).isTrue();
  Long authorities=jdbc.queryForObject("select (select count(*) from preparation_execution_authorizations where application_id=?)+(select count(*) from material_upload_authorizations where application_id=?)+(select count(*) from submission_authorizations where application_id=?)",Long.class,app,app,app);
  TestTransaction.flagForCommit();TestTransaction.end();
  var directory=Path.of(System.getProperty("user.dir")).toAbsolutePath();if(directory.endsWith("backend"))directory=directory.getParent();
  var process=new ProcessBuilder(System.getenv().getOrDefault("CAREEROS_WORKER_NODE","node"),directory.resolve("scripts/applicant-led-completion-e2e.mjs").toString(),Integer.toString(port),app.toString()).directory(directory.toFile()).redirectError(ProcessBuilder.Redirect.INHERIT).start();
  try{assertThat(process.waitFor(150,java.util.concurrent.TimeUnit.SECONDS)).isTrue();String transcript=new String(process.getInputStream().readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);assertThat(process.exitValue()).as(transcript).isZero();assertThat(transcript).contains("VERIFIED_APPLICANT_LED_MANUAL_JOURNEY");
   assertThat(jdbc.queryForObject("select md5(to_jsonb(o)::text) from provider_upload_operations o where id=?",String.class,stopped.operation().id())).isEqualTo(before);
   assertThat(jdbc.queryForObject("select state from provider_upload_operations where id=?",String.class,stopped.operation().id())).isEqualTo("INDETERMINATE");
   assertThat(jdbc.queryForObject("select (select count(*) from preparation_execution_authorizations where application_id=?)+(select count(*) from material_upload_authorizations where application_id=?)+(select count(*) from submission_authorizations where application_id=?)",Long.class,app,app,app)).isEqualTo(authorities);
   assertThat(jdbc.queryForObject("select count(*) from human_intervention_events e join application_human_review_tasks t on t.id=e.human_review_task_id where t.application_id=? and event_type='MANUAL_COMPLETION_BLOCKER'",Long.class,app)).isEqualTo(3);
   assertThat(jdbc.queryForObject("select count(*) from human_intervention_events e join application_human_review_tasks t on t.id=e.human_review_task_id where t.application_id=? and event_type='MANUAL_SUBMISSION_OBSERVATION' and reason_code='ACCEPTED'",Long.class,app)).isEqualTo(1);
  }finally{process.descendants().forEach(ProcessHandle::destroy);process.destroyForcibly();if(!TestTransaction.isActive())TestTransaction.start();}
 }
 @Test void headedCompanionReadinessRefreshAndReopen()throws Exception{
  approvedQuestions();var browser=supervised.create(app,session);var gate=supervised.requireController(browser.sessionId(),app);TestTransaction.flagForCommit();TestTransaction.end();
  var directory=Path.of(System.getProperty("user.dir")).toAbsolutePath();if(directory.endsWith("backend"))directory=directory.getParent();
  var process=new ProcessBuilder(System.getenv().getOrDefault("CAREEROS_WORKER_NODE","node"),directory.resolve("scripts/supervised-controller-readiness-e2e.mjs").toString(),Integer.toString(port),app.toString(),browser.sessionId(),gate.taskId().toString()).directory(directory.toFile()).redirectError(ProcessBuilder.Redirect.INHERIT).start();
  try{assertThat(process.waitFor(120,java.util.concurrent.TimeUnit.SECONDS)).isTrue();String transcript=new String(process.getInputStream().readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);assertThat(process.exitValue()).as(transcript).isZero();assertThat(transcript).contains("VERIFIED_COMPANION_READINESS_REFRESH_REOPEN");assertThat(jdbc.queryForObject("select count(*) from submission_authorizations where application_id=?",Integer.class,app)).isZero();}finally{process.descendants().forEach(ProcessHandle::destroy);process.destroyForcibly();if(!TestTransaction.isActive())TestTransaction.start();}
 }
 @Test void concurrentHeartbeatCannotLoseHandBackCommand()throws Exception{
  var lifecycle=supervised.create(app,session);supervised.state(lifecycle.sessionId(),"WAITING_FOR_HUMAN");
  Long taskId=jdbc.queryForObject("insert into application_human_review_tasks(application_id,category,compact_status,explanation,state,preparation_session_id,created_at,updated_at) values(?,'FINAL_APPLICATION_REVIEW','REVIEW','Synthetic review','IN_PROGRESS',?,now(),now()) returning id",Long.class,app,session);
  TestTransaction.flagForCommit();TestTransaction.end();
  var entered=new java.util.concurrent.CountDownLatch(1);var release=new java.util.concurrent.CountDownLatch(1);
  try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)){
   var heartbeat=pool.submit(()->new org.springframework.transaction.support.TransactionTemplate(transactionManager).execute(status->{supervised.heartbeat(lifecycle.sessionId());entered.countDown();try{if(!release.await(5,java.util.concurrent.TimeUnit.SECONDS))throw new IllegalStateException("Fixture timeout");}catch(InterruptedException e){throw new RuntimeException(e);}return null;}));
   try{assertThat(entered.await(5,java.util.concurrent.TimeUnit.SECONDS)).isTrue();var command=pool.submit(()->supervised.command(lifecycle.sessionId(),"HAND_BACK",app,taskId));
    try{assertThatThrownBy(()->command.get(200,java.util.concurrent.TimeUnit.MILLISECONDS)).isInstanceOf(java.util.concurrent.TimeoutException.class);}finally{release.countDown();}
    heartbeat.get(5,java.util.concurrent.TimeUnit.SECONDS);assertThat(command.get(5,java.util.concurrent.TimeUnit.SECONDS).command()).isEqualTo("HAND_BACK");
    supervised.heartbeat(lifecycle.sessionId());supervised.acknowledge(lifecycle.sessionId(),0);assertThat(supervised.get(lifecycle.sessionId()).command()).isEqualTo("HAND_BACK");supervised.acknowledge(lifecycle.sessionId(),1);assertThat(supervised.get(lifecycle.sessionId()).command()).isEqualTo("NONE");
   }finally{release.countDown();}
  }finally{if(!TestTransaction.isActive())TestTransaction.start();}
 }

 @Test void retainedInspectionOwnsExistingSessionWithoutRenewingExecution(){
  var stopped=stoppedForm(false,true);var inspection=inspectFixture(stopped);String original=jdbc.queryForObject("select md5(to_jsonb(o)::text) from provider_upload_operations o where id=?",String.class,stopped.operation().id());
  assertThatThrownBy(()->formInspections.retainReview(app,inspection.id(),new ProviderFormDtos.Claim("d".repeat(64)))).hasMessageContaining("ownership");
  var retained=formInspections.retainReview(app,inspection.id(),new ProviderFormDtos.Claim(inspection.token()));
  assertThat(supervised.get(retained.sessionId()).state()).isEqualTo("INITIALIZED");
  assertThatThrownBy(()->formInspections.retainReview(app,inspection.id(),new ProviderFormDtos.Claim(inspection.token()))).hasMessageContaining("owns");
  assertThatThrownBy(()->supervised.create(app,session)).hasMessageContaining("already owns");
  supervised.state(retained.sessionId(),"WAITING_FOR_HUMAN");
  Long other=jdbc.queryForObject("insert into application_human_review_tasks(application_id,category,compact_status,explanation,state,preparation_session_id,created_at,updated_at) values(?,'REVIEW_REQUIRED_FIELDS','REVIEW','Other fixture','IN_PROGRESS',?,now(),now()) returning id",Long.class,app,session);
  assertThatThrownBy(()->supervised.command(retained.sessionId(),"HAND_BACK",app,other)).hasMessageContaining("inspection task");
  var focus=supervised.command(retained.sessionId(),"FOCUS",app,retained.taskId());supervised.heartbeat(retained.sessionId());
  assertThatThrownBy(()->supervised.command(retained.sessionId(),"HAND_BACK",app,retained.taskId())).hasMessageContaining("pending");
  supervised.acknowledge(retained.sessionId(),focus.commandVersion());assertThat(supervised.command(retained.sessionId(),"HAND_BACK",app,retained.taskId()).command()).isEqualTo("HAND_BACK");
  entities.flush();jdbc.update("update application_human_review_tasks set state='RESOLVED',resolved_at=now(),updated_at=now() where id=?",retained.taskId());entities.clear();
  assertThatThrownBy(()->supervised.create(app,session)).hasMessageContaining("already owns");
  supervised.terminal(retained.sessionId(),"CANCELLED","EXPLICIT_CANCELLATION","Inspection cancelled");entities.flush();
  assertThat(jdbc.queryForObject("select state from application_human_review_tasks where id=?",String.class,retained.taskId())).isEqualTo("RESOLVED");
  assertThat(jdbc.queryForObject("select md5(to_jsonb(o)::text) from provider_upload_operations o where id=?",String.class,stopped.operation().id())).isEqualTo(original);
  assertThat(jdbc.queryForObject("select count(*) from application_execution_operations where application_id=?",Long.class,app)).isZero();assertThat(jdbc.queryForObject("select count(*) from submission_authorizations where application_id=?",Long.class,app)).isZero();
 }
 @Test void inspectionWorkerExitClosesOwnedBrowserAndTask(){var stopped=stoppedForm(false,true);var inspection=inspectFixture(stopped);var retained=formInspections.retainReview(app,inspection.id(),new ProviderFormDtos.Claim(inspection.token()));formInspections.workerExited(app,inspection.id());entities.flush();assertThat(supervised.get(retained.sessionId()).state()).isEqualTo("FAILED");assertThat(jdbc.queryForObject("select state from application_human_review_tasks where id=?",String.class,retained.taskId())).isEqualTo("RESOLVED");assertThat(operations.latest(app).state()).isEqualTo("INDETERMINATE");}

 @Test void retainedInspectionHttpControllerReturn()throws Exception{retainedInspectionHttp("return");}
 @Test void retainedInspectionHttpControllerCancellation()throws Exception{retainedInspectionHttp("cancel");}
 private void retainedInspectionHttp(String mode)throws Exception{
  jdbc.update("update job_opportunities set application_url='https://jobs.ashbyhq.com/synthetic-inspection/requisition',normalized_application_url='https://jobs.ashbyhq.com/synthetic-inspection/requisition' where id=?",job);jdbc.update("update application_form_targets set normalized_form_url='https://jobs.ashbyhq.com/synthetic-inspection/requisition',external_form_key='ashby:synthetic-inspection:requisition',external_requisition_id='requisition' where id=?",target);entities.clear();var stopped=stoppedForm(false,true);var view=formInspections.view(app,stopped.operation().id());formInspections.authorize(app,stopped.operation().id(),new ProviderFormDtos.Consent(UUID.randomUUID(),view.scopeHash(),true));
  UUID id=jdbc.queryForObject("select id from provider_form_inspections where application_id=?",UUID.class,app);String token="c".repeat(64);jdbc.update("update provider_form_inspections set state='DISPATCHED',claim_token_hash=? where id=?",ProviderFormSafetyService.hash(token),id);
  String original=jdbc.queryForObject("select md5(to_jsonb(o)::text) from provider_upload_operations o where id=?",String.class,stopped.operation().id());TestTransaction.flagForCommit();TestTransaction.end();
  var directory=Path.of(System.getProperty("user.dir")).toAbsolutePath();if(directory.endsWith("backend"))directory=directory.getParent();
  var process=new ProcessBuilder(System.getenv().getOrDefault("CAREEROS_WORKER_NODE","node"),directory.resolve("scripts/retained-inspection-e2e.mjs").toString(),Integer.toString(port),app.toString(),id.toString(),token,mode).directory(directory.toFile()).redirectError(ProcessBuilder.Redirect.INHERIT).start();
  try{assertThat(process.waitFor(90,java.util.concurrent.TimeUnit.SECONDS)).isTrue();String output=new String(process.getInputStream().readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);assertThat(process.exitValue()).as(output).isZero();assertThat(output).contains("VERIFIED_RETAINED_INSPECTION:"+mode);
   assertThat(jdbc.queryForObject("select md5(to_jsonb(o)::text) from provider_upload_operations o where id=?",String.class,stopped.operation().id())).isEqualTo(original);
   assertThat(jdbc.queryForObject("select count(*) from supervised_browser_sessions where application_id=?",Long.class,app)).isEqualTo(1);assertThat(jdbc.queryForObject("select count(*) from application_execution_operations where application_id=?",Long.class,app)).isZero();assertThat(jdbc.queryForObject("select count(*) from submission_authorizations where application_id=?",Long.class,app)).isZero();
  }finally{process.descendants().forEach(ProcessHandle::destroy);process.destroyForcibly();if(!TestTransaction.isActive())TestTransaction.start();}
 }

 @org.junit.jupiter.params.ParameterizedTest @org.junit.jupiter.params.provider.ValueSource(strings={"INSPECTION_REVIEW_CHANGED","EXPLICIT_CANCELLATION"}) void retainedReviewRequiresFreshInspection(String reason){
  var stopped=stoppedForm(false,true);var inspection=inspectFixture(stopped);var retained=formInspections.retainReview(app,inspection.id(),new ProviderFormDtos.Claim(inspection.token()));supervised.terminal(retained.sessionId(),reason.equals("EXPLICIT_CANCELLATION")?"CANCELLED":"FAILED",reason,"Read-only review ended");entities.flush();
  var diagnostic=new ProviderFormDtos.Diagnostic(1,ProviderFormDtos.Stage.FORM_INSPECTION,ProviderFormDtos.Category.INSPECTION_HYDRATION_INCOMPLETE,null,ProviderFormDtos.ItemKind.FORM,null,ProviderFormDtos.Control.UNKNOWN,ProviderFormDtos.Control.UNKNOWN,null,null,null,null,null,null,true,true,true,null,List.of());
  var view=formInspections.complete(app,inspection.id(),new ProviderFormDtos.Result(inspection.token(),null,List.of(diagnostic),false,false));assertThat(view.action()).isEqualTo(ProviderFormDtos.Action.INSPECT_EMPLOYER_FORM);assertThat(view.canInspect()).isTrue();assertThat(view.historicalOutcomeResolved()).isFalse();
  assertThat(jdbc.queryForObject("select count(*) from provider_form_inspections where application_id=?",Long.class,app)).isEqualTo(1);formInspections.authorize(app,stopped.operation().id(),new ProviderFormDtos.Consent(UUID.randomUUID(),view.scopeHash(),true));assertThat(jdbc.queryForObject("select count(*) from provider_form_inspections where application_id=?",Long.class,app)).isEqualTo(2);
  assertThat(operations.latest(app).state()).isEqualTo("INDETERMINATE");assertThat(jdbc.queryForObject("select count(*) from application_execution_operations where application_id=?",Long.class,app)).isZero();
 }

}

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
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(WorkflowDryRunPostgresTest.Contracts.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class WorkflowDryRunPostgresTest extends ProviderUploadOperationPostgresTest {
 @LocalServerPort int port;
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
  @Bean GuardedSelectionProviderContract syntheticSelections(){return new GuardedSelectionProviderContract(){
   public boolean matches(QuestionContext c){return c.provider().equals("ASHBY")&&c.jobKey().equals("isolated-workflow-176");}
   public boolean liveVerified(){return true;} public String version(){return "SYNTHETIC_176_V1";}
   public boolean supports(String type){return type.equals("SINGLE_SELECT");}public boolean explicitOptionalSkipSupported(){return false;}
  };}
 }
 void approvedQuestions(){
  Long company=jdbc.queryForObject("insert into companies(name) values(?) returning id",Long.class,"Synthetic 176 "+UUID.randomUUID());jdbc.update("update job_opportunities set company_id=? where id=(select job_opportunity_id from applications where id=?)",company,app);entities.clear();
  var snapshotEntity=snapshots.findById(snapshot).orElseThrow();
  var all=new ArrayList<Item>();all.addAll(plan.items().stream().filter(i->i.kind()==ItemKind.UPLOAD).toList());
  for(int index=0;index<10;index++){
   boolean survey=index>=7;String path=survey?"selection-"+index:"answer-"+index;
   var context=new QuestionContext(survey?QuestionContext.FormClassification.SURVEY:QuestionContext.FormClassification.APPLICATION,"ASHBY","isolated-workflow-176",survey?"survey-"+index:"main","section","Synthetic",path,path,"SYNTHETIC_176_V1","VERIFIED");
   var q=new ObservedQuestion(snapshotEntity,context.canonicalIdentity(),"Synthetic question "+index,survey?QuestionEnums.AnswerType.SINGLE_SELECT:QuestionEnums.AnswerType.TEXT,!survey,true,index,Integer.toHexString(index+1).repeat(64));q.context(context);
   if(survey){q.add(new ObservedOption(q,"one","1","Synthetic choice",0,true));q.add(new ObservedOption(q,"two","2","Other choice",1,true));}
   entities.persist(q);entities.flush();var owned=surveyQueue.reconcileObserved(app,q,null,survey?QuestionEnums.Classification.SENSITIVE:QuestionEnums.Classification.CONTEXTUAL,false);
   String answer=survey?"1":"Synthetic approved "+index;
   surveyQueue.answer(owned.id(),answer,q.getQuestionFingerprint());surveyQueue.approve(owned.id(),q.getQuestionFingerprint());
   if(survey){var current=source.forApplication(app).stream().filter(v->v.externalId().equals(q.getExternalQuestionId())).findFirst().orElseThrow();var projected=selectionPlanning.question(q,current);assertThat(projected.selectionBinding()).as("Applicant-reviewed survey value must produce an exact executable binding").isNotNull();all.add(projected);}
   else all.add(new Item(ItemKind.QUESTION,q.getExternalQuestionId(),q.getQuestionText(),true,"TEXT","synthetic_"+index,QuestionMappingEnums.MappingState.CONFIRMED,"APPLICATION_APPROVED_ANSWER",ItemStatus.READY,false,answer,null,null,null,index));
  }
  // Match the real HTTP boundary: approvals bind database-normalized answer versions.
  entities.flush();entities.clear();
  var persisted=snapshots.findById(snapshot).orElseThrow();
  var owned=source.forApplication(app);
  all.replaceAll(item->{if(item.selectionBinding()==null)return item;var q=persisted.getQuestions().stream().filter(v->v.getExternalQuestionId().equals(item.externalId())).findFirst().orElseThrow();return selectionPlanning.question(q,owned.stream().filter(v->v.externalId().equals(item.externalId())).findFirst().orElseThrow());});
  plan=new Response(app,snapshot,plan.snapshotFingerprint(),all,new Summary(12,12,0,12,0,0,0,true,List.of()));when(plans.get(app)).thenReturn(plan);
  approval=approvals.approve(app,new PreparationApprovalDtos.ApproveRequest(approvals.currentPlanHash(app),true)).approvalId();entities.flush();
  assertThat(review.get(app).approved()).isEqualTo(10);
  assertThat(decisions.get(app).state()).as(decisions.get(app).details().toString()).isEqualTo(ApplicationContinuationService.State.READY_FOR_AUTHORIZATION);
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
   submissions.verify(app,result.resultId(),new SubmissionDtos.VerificationRequest("7".repeat(64),"ACCEPTED","8".repeat(64),true,OffsetDateTime.now()));applicationExecutions.reconcile(app,operation.id());
   assertThat(decisions.get(app).state()).isEqualTo(ApplicationContinuationService.State.SUBMITTED_VERIFIED);
   assertThat(jdbc.queryForObject("select count(*) from application_execution_operations where application_id=?",Integer.class,app)).isEqualTo(1);
   assertThat(jdbc.queryForObject("select count(*) from material_upload_authorizations where application_id=?",Integer.class,app)).isEqualTo(2);
   TestTransaction.flagForCommit();TestTransaction.end();input.println("VERIFIED");
   assertThat(process.waitFor(90,java.util.concurrent.TimeUnit.SECONDS)).isTrue();assertThat(process.exitValue()).isZero();
  }finally{process.destroyForcibly();if(!TestTransaction.isActive())TestTransaction.start();}
 }
}

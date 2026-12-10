package com.chengukargbo.careeros.preparation;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.*;
import java.nio.file.*;
import java.io.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.transaction.TestTransaction;
import com.chengukargbo.careeros.batch.*;
import com.chengukargbo.careeros.questions.*;
import static com.chengukargbo.careeros.preparation.AtsPreparationPlanDtos.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
class UnifiedEditorPostgresTest extends ProviderUploadOperationPostgresTest {
 @org.springframework.test.context.bean.override.mockito.MockitoBean com.chengukargbo.careeros.generation.JobContextAcquisitionService jobContexts;
 @LocalServerPort int port;
 @Autowired ApplicationBatchService applicationBatches;
 @Autowired com.chengukargbo.careeros.resume.StructuredResumeParser resumeParser;
 @Autowired tools.jackson.databind.ObjectMapper json;
 @Autowired com.chengukargbo.careeros.humanreview.HumanReviewService humans;
 @Autowired FormObservationSnapshotRepository snapshots;
 @Autowired org.springframework.context.ApplicationEventPublisher readiness;
 @Test void headedEditorUsesCanonicalUpdatesAndExistingSingleItemExecution()throws Exception{
  assertThat(jdbc.queryForObject("select current_database()",String.class)).startsWith("career_os_dry_run_");
  // Seed local synthetic context; never retrieve an employer posting.
  var availableContext=new com.chengukargbo.careeros.generation.JobContextAcquisitionService.Result("AVAILABLE",null,null,"Synthetic role","f".repeat(64),"Synthetic remote engineering role. Build and maintain a platform.","Existing synthetic job context");
  when(jobContexts.current(app)).thenReturn(availableContext);when(jobContexts.ensure(app)).thenReturn(availableContext);
  jdbc.update("delete from application_human_review_tasks where application_id=?",app);
  jdbc.update("update job_opportunities set application_url=null,normalized_application_url=null,job_description='Synthetic remote engineering role. Build and maintain a platform.' where id=?",job);
  Long previousDefault=jdbc.queryForObject("select default_resume_material_id from applicant_profiles where profile_key='PRIMARY'",Long.class);
  jdbc.update("update applicant_profiles set default_resume_material_id=? where profile_key='PRIMARY'",resume);
  var selectedCover=covers.current(app,"application/pdf",com.chengukargbo.careeros.materials.HumanCoverLetterService.MAXIMUM_BYTES);when(selectedCover.selected()).thenReturn(true);
  String materialHash=jdbc.queryForObject("select content_sha256 from career_materials where id=?",String.class,resume);
  // Controlled extraction evidence belongs only to the synthetic material, not an applicant artifact.
  String text="Synthetic Applicant\nSKILLS\nJava";
  var material=entities.find(com.chengukargbo.careeros.materials.CareerMaterial.class,resume);
  entities.persist(new com.chengukargbo.careeros.resume.ResumeExtraction(resume,materialHash,material.getUpdatedAt(),com.chengukargbo.careeros.resume.ResumeExtractionService.SCHEMA,text,json.writeValueAsString(resumeParser.parse(text))));entities.flush();
  TestTransaction.flagForCommit();TestTransaction.end();
  Path root=Path.of(System.getProperty("user.dir")).toAbsolutePath();if(root.endsWith("backend"))root=root.getParent();
  var process=new ProcessBuilder(System.getenv().getOrDefault("CAREEROS_WORKER_NODE","node"),root.resolve("scripts/unified-editor-e2e.mjs").toString(),Integer.toString(port),app.toString(),job.toString()).directory(root.toFile()).redirectError(ProcessBuilder.Redirect.INHERIT).start();
  try(var output=new BufferedReader(new InputStreamReader(process.getInputStream()));var input=new PrintWriter(process.getOutputStream(),true)){
   assertThat(read(output)).isEqualTo("STARTED");TestTransaction.start();entities.clear();
   assertThat(jdbc.queryForObject("select application_url from job_opportunities where id=?",String.class,job)).isEqualTo("https://jobs.ashbyhq.com/upload-fixture/requisition");
   assertThat(jdbc.queryForObject("select notes from applications where id=?",String.class,app)).isEqualTo("Synthetic applicant editor note");
   assertThat(jdbc.queryForObject("select job_opportunity_id from applications where id=?",Long.class,app)).isEqualTo(job);
   Long batch=jdbc.queryForObject("select batch_id from application_batch_items where application_id=?",Long.class,app);
   assertThat(jdbc.queryForObject("select count(*) from application_batch_events where batch_id=? and event_type='BATCH_SUBMISSION_AUTHORIZED'",Integer.class,batch)).isEqualTo(1);
   var claim=applicationBatches.claimNext(batch);assertThat(claim.item().applicationId()).isEqualTo(app);
   TestTransaction.flagForCommit();TestTransaction.end();
   assertThatThrownBy(()->applicationBatches.create(List.of(app),true,true)).hasMessageContaining("unfinished batch");
   input.println("CLAIMED");assertThat(read(output)).isEqualTo("PROGRESS");
   TestTransaction.start();entities.clear();
   var question=new ObservedQuestion(snapshots.findById(snapshot).orElseThrow(),"id:availability","Are you available to start within two weeks?",QuestionEnums.AnswerType.BOOLEAN,true,true,1,"d".repeat(64));entities.persist(question);entities.flush();
   surveyQueue.reconcileObserved(app,question,null,QuestionEnums.Classification.CONTEXTUAL,false);
   var items=new ArrayList<>(plan.items());items.add(new Item(ItemKind.QUESTION,"id:availability","Are you available to start within two weeks?",true,"BOOLEAN",null,null,"NO_TRUSTED_ANSWER",ItemStatus.NEEDS_ANSWER,true,null,null,null,"Applicant fact required",10));
   plan=new Response(app,snapshot,plan.snapshotFingerprint(),items,new Summary(4,4,0,3,1,0,0,false,List.of("Applicant fact required")));when(plans.get(app)).thenReturn(plan);
   var task=humans.queue(app,batch,com.chengukargbo.careeros.handoff.HumanActionRequest.Category.REVIEW_GENERATED_WRITTEN_RESPONSE,"Are you available to start within two weeks?","id:availability",session);
   applicationBatches.report(batch,claim.item().id(),new ApplicationBatchDtos.ReportRequest(claim.claimToken(),ApplicationBatchItem.State.WAITING_FOR_HUMAN,ApplicationBatchItem.CompactReason.QUESTION,"QUESTION_HUMAN_REVIEW_REQUIRED","CareerOS needs your answer to continue.",null));
   TestTransaction.flagForCommit();TestTransaction.end();input.println("{\"taskId\":"+task.id()+"}");
   assertThat(read(output)).isEqualTo("ASSISTANCE_SAVED");
   TestTransaction.start();entities.clear();
   var readyItems=new ArrayList<>(items);readyItems.set(readyItems.size()-1,new Item(ItemKind.QUESTION,"id:availability","Are you available to start within two weeks?",true,"BOOLEAN",null,null,"APPROVED_ANSWER",ItemStatus.READY,false,"true",null,null,"Applicant approved the current answer",10));
   plan=new Response(app,snapshot,plan.snapshotFingerprint(),readyItems,new Summary(4,4,0,4,0,0,0,true,List.of()));when(plans.get(app)).thenReturn(plan);
   readiness.publishEvent(com.chengukargbo.careeros.automation.PreparationReadinessChanged.application(app));TestTransaction.flagForCommit();TestTransaction.end();
   assertThat(applicationBatches.get(batch).state()).isEqualTo("RUNNING");
   assertThat(jdbc.queryForObject("select count(*) from application_batch_events where batch_id=? and event_type='BATCH_SUBMISSION_AUTHORIZED'",Integer.class,batch)).isEqualTo(1);
   input.println("RESUMED");
   assertThat(process.waitFor(90,java.util.concurrent.TimeUnit.SECONDS)).isTrue();String transcript=output.lines().collect(java.util.stream.Collectors.joining("\n"));assertThat(process.exitValue()).as(transcript).isZero();assertThat(transcript).contains("VERIFIED_HEADED_UNIFIED_EDITOR");
   assertThat(jdbc.queryForObject("select count(*) from application_batch_items where application_id=?",Integer.class,app)).isEqualTo(1);
   assertThat(jdbc.queryForObject("select count(*) from application_human_review_tasks where application_id=? and external_control_id='id:availability'",Integer.class,app)).isEqualTo(1);
   assertThat(jdbc.queryForObject("select count(*) from submission_authorizations where application_id=?",Integer.class,app)).isZero();
   assertThat(jdbc.queryForObject("select content_sha256 from career_materials where id=?",String.class,resume)).isEqualTo(materialHash);
   assertThat(jdbc.queryForObject("select count(*) from supervised_browser_sessions where application_id=?",Integer.class,app)).isZero();
  }finally{process.destroyForcibly();if(TestTransaction.isActive()){TestTransaction.flagForRollback();TestTransaction.end();}jdbc.update("update applicant_profiles set default_resume_material_id=? where profile_key='PRIMARY'",previousDefault);TestTransaction.start();}
 }
 private String read(BufferedReader reader)throws Exception{return java.util.concurrent.CompletableFuture.supplyAsync(()->{try{return reader.readLine();}catch(IOException e){throw new UncheckedIOException(e);}}).get(60,java.util.concurrent.TimeUnit.SECONDS);}
}

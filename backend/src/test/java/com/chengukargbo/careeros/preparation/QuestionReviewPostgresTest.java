package com.chengukargbo.careeros.preparation;

import static org.assertj.core.api.Assertions.*;
import java.util.*;
import java.util.concurrent.*;
import java.nio.file.Path;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.http.HttpMethod;
import com.sun.net.httpserver.HttpServer;
import com.chengukargbo.careeros.questions.*;

/** Isolated rollback records; browser requests are bridged to real controllers on the test transaction. */
@SpringBootTest @Transactional
class QuestionReviewPostgresTest {
 @Autowired JdbcTemplate jdbc;
 @Autowired QuestionReviewService review;
 @Autowired ApplicationContinuationService applicationContinuation;
 @Autowired AtsPreparationPlanService plans;
 @Autowired QuestionQueueService queue;
 @Autowired jakarta.persistence.EntityManager entities;
 Long app,snapshot,target;
 @BeforeEach void fixture(){
  Long company=jdbc.queryForObject("insert into companies(name) values(?) returning id",Long.class,"Turquoise Health — synthetic review "+UUID.randomUUID());
  Long job=jdbc.queryForObject("insert into job_opportunities(company_id,position_title,remote_type,salary_currency,priority,application_url,normalized_application_url,created_at,updated_at) values(?,'Turquoise review — synthetic fixture','REMOTE','USD',3,'https://jobs.ashbyhq.com/fixture/job','https://jobs.ashbyhq.com/fixture/job',now(),now()) returning id",Long.class,company);
  app=jdbc.queryForObject("insert into applications(job_opportunity_id,status,cover_letter_needed,created_at,updated_at) values(?,'SAVED',false,now(),now()) returning id",Long.class,job);
  target=jdbc.queryForObject("insert into application_form_targets(application_id,normalized_form_url,external_form_key,identity_source,last_confirmed_at,created_at,updated_at) values(?,'https://jobs.ashbyhq.com/fixture/job','ashby:fixture:job','ADAPTER',now(),now(),now()) returning id",Long.class,app);
  snapshot=jdbc.queryForObject("insert into form_observation_snapshots(form_target_id,sequence_number,snapshot_fingerprint,observed_at,created_at) values(?,1,repeat('c',64),now(),now()) returning id",Long.class,target);
  question("one","Synthetic architecture ownership?",true,"a".repeat(64),0);
  question("two","Synthetic authorization decision?",true,"b".repeat(64),1);
 }
 void question(String id,String text,boolean required,String fingerprint,int order){
  Long q=jdbc.queryForObject("insert into observed_questions(snapshot_id,external_question_id,question_text,answer_type,required,page_key,active,display_order,question_fingerprint) values(?,?,?,'BOOLEAN',?,'application',true,?,?) returning id",Long.class,snapshot,id,text,required,order,fingerprint);
  for(var choice:List.of(List.of("true","Yes"),List.of("false","No")))jdbc.update("insert into observed_options(observed_question_id,external_option_id,option_value,option_label,display_order,active) values(?,?,?,?,?,true)",q,choice.get(0),choice.get(1),choice.get(1),choice.get(0).equals("true")?0:1);
 }
 QuestionReviewService.Write write(QuestionReviewService.Item item,String answer){return new QuestionReviewService.Write(item.externalId(),item.fingerprint(),answer);}
 @Test void applicationsWithoutAnObservedScopeKeepTheirMaterialWorkflow(){jdbc.update("delete from observed_options where observed_question_id in(select id from observed_questions where snapshot_id=?)",snapshot);jdbc.update("delete from observed_questions where snapshot_id=?",snapshot);jdbc.update("delete from form_observation_snapshots where id=?",snapshot);entities.clear();assertThat(review.get(app).items()).isEmpty();}
 @Test void canonicalBooleanDraftApprovalAndPlanReadinessAdvanceIndependently(){
  var first=review.get(app).items().get(0);var request=write(first,"false");var draft=review.save(app,request);
  assertThat(draft.status().name()).isEqualTo("ANSWERED");assertThat(review.get(app).approved()).isZero();assertThat(review.get(app).items().get(0).state()).isEqualTo("DRAFT");
  assertThatThrownBy(()->review.approve(app,write(first,"true"))).hasMessageContaining("changed");
  review.approve(app,request);assertThat(review.get(app).approved()).isEqualTo(1);assertThat(review.get(app).items().get(1).state()).isEqualTo("UNANSWERED");
  assertThat(plans.get(app).items().get(0).safeValue()).isEqualTo("false");assertThat(plans.get(app).items().get(0).status().name()).isEqualTo("READY");
  var repeated=review.save(app,request);review.approve(app,request);assertThat(repeated.id()).isEqualTo(draft.id());assertThat(queue.all(app)).hasSize(1);
 }
 @Test void explicitLegacyBooleanSelectionIsReadableWithoutRewritingIt(){
  var first=review.get(app).items().get(0);review.save(app,write(first,"true"));review.approve(app,write(first,"true"));
  String legacy="{\"externalOptionId\":\"true\",\"value\":\"Yes\"}";
  jdbc.update("update application_questions set proposed_answer=?,approved_answer=? where application_id=?",legacy,legacy,app);entities.clear();
  assertThat(review.get(app).items().get(0).answer()).isEqualTo("true");assertThat(plans.get(app).items().get(0).safeValue()).isEqualTo("true");
  assertThat(jdbc.queryForObject("select approved_answer from application_questions where application_id=?",String.class,app)).isEqualTo(legacy);
 }
 @Test void proseAndStaleVersionsFailWithoutChangingUnrelatedApprovals(){
  var items=review.get(app).items();review.save(app,write(items.get(0),"true"));review.approve(app,write(items.get(0),"true"));
  assertThatThrownBy(()->review.save(app,write(items.get(1),"My projects suggest yes"))).hasMessageContaining("control");
  assertThatThrownBy(()->review.save(app,new QuestionReviewService.Write("two","f".repeat(64),"false"))).hasMessageContaining("version changed");
  assertThat(review.get(app).approved()).isEqualTo(1);
 }
 @Test void optionalSkipPersistsWithoutAnswerApproval(){
  jdbc.update("update observed_questions set required=false where snapshot_id=? and external_question_id='two'",snapshot);entities.clear();
  // Optional survey scope retains explicit context; ordinary optional profile fields stay outside this targeted scope.
  var context=new QuestionContext(QuestionContext.FormClassification.SURVEY,"ASHBY","fixture/job","survey","section:0","Synthetic voluntary section","two","two","V1","VERIFIED");
  String identity=context.canonicalIdentity();jdbc.update("update observed_questions set external_question_id=?,question_context=? where snapshot_id=? and external_question_id='two'",identity,new QuestionContextConverter().convertToDatabaseColumn(context),snapshot);entities.clear();
  var item=review.get(app).items().get(1);review.skip(app,write(item,null));assertThat(review.get(app).skipped()).isEqualTo(1);assertThat(review.get(app).approved()).isZero();assertThat(queue.all(app).get(0).approvedAnswer()).isNull();
 }
 @Test void newObservedVersionRequiresOnlyAffectedApprovalAndRejectsOldRequests(){
  var items=review.get(app).items();for(var item:items){review.save(app,write(item,"true"));review.approve(app,write(item,"true"));}
  Long latest=jdbc.queryForObject("insert into form_observation_snapshots(form_target_id,sequence_number,snapshot_fingerprint,observed_at,created_at) values(?,2,repeat('d',64),now(),now()) returning id",Long.class,target);
  snapshot=latest;question("one","Synthetic architecture ownership?",true,"a".repeat(64),0);question("two","Changed synthetic decision?",true,"d".repeat(64),1);entities.clear();
  var fresh=review.get(app);assertThat(fresh.items()).extracting(QuestionReviewService.Item::state).containsExactly("APPROVED","CHANGED");
  assertThatThrownBy(()->review.approve(app,write(items.get(1),"true"))).hasMessageContaining("version changed");
  assertThat(queue.all(app)).extracting(QuestionDtos.QuestionResponse::approvedAnswer).containsExactly("true","true");
  review.save(app,write(fresh.items().get(1),"true"));assertThat(review.get(app).approved()).isEqualTo(1);review.approve(app,write(fresh.items().get(1),"true"));assertThat(review.get(app).approved()).isEqualTo(2);assertThat(jdbc.queryForObject("select count(distinct observed_fingerprint) from application_question_answer_history where application_id=? and answer_status='APPROVED' and application_question_id in(select id from application_questions where application_id=? and external_question_key='two')",Long.class,app,app)).isEqualTo(2);
 }
 @Test void blockedQuestionCannotBeOverwrittenOrApprovedThroughReview(){var item=review.get(app).items().get(0);var saved=review.save(app,write(item,"true"));queue.block(saved.id(),true);assertThatThrownBy(()->review.save(app,write(item,"false"))).hasMessageContaining("blocked");assertThatThrownBy(()->review.approve(app,write(item,"true"))).hasMessageContaining("blocked");assertThat(queue.all(app).get(0).proposedAnswer()).isEqualTo("true");}
 @Test void continuationAndSaveForLaterPreserveApprovedLocalWork(){
  for(var item:review.get(app).items()){review.save(app,write(item,"true"));review.approve(app,write(item,"true"));}
  jdbc.update("insert into application_human_review_tasks(application_id,category,compact_status,explanation,state,external_control_id,created_at,updated_at) values(?,'REVIEW_GENERATED_WRITTEN_RESPONSE','QUESTION','Synthetic deferred activity','IN_PROGRESS','fixture-defer',now(),now())",app);
  var before=queue.all(app).stream().map(q->q.approvedAnswer()+q.observedFingerprint()).toList();var decision=applicationContinuation.get(app);assertThat(decision.preparationComplete()).isTrue();assertThat(decision.approvedQuestions()).isEqualTo(2);
  assertThat(applicationContinuation.saveForLater(app).saved()).isTrue();entities.flush();entities.clear();assertThat(queue.all(app).stream().map(q->q.approvedAnswer()+q.observedFingerprint()).toList()).isEqualTo(before);assertThat(jdbc.queryForObject("select state from application_human_review_tasks where application_id=? and external_control_id='fixture-defer'",String.class,app)).isEqualTo("PENDING");assertThat(jdbc.queryForObject("select count(*) from submission_authorizations where application_id=?",Long.class,app)).isZero();assertThat(jdbc.queryForObject("select count(*) from application_execution_operations where application_id=?",Long.class,app)).isZero();
 }
 @Autowired com.chengukargbo.careeros.profile.ApplicantProfileService profileService;
 @Autowired ApplicantClarificationService clarification;
 @Test void controlledBrowserPersistsApprovesAndAdvances()throws Exception{ browserJourney("ordinary"); }
 @Test void controlledCogAgeAndProfileUseExistingContracts()throws Exception{
  jdbc.update("update observed_questions set active=false where snapshot_id=?",snapshot);
  Long question=jdbc.queryForObject("insert into observed_questions(snapshot_id,external_question_id,question_text,answer_type,required,page_key,active,display_order,question_fingerprint) values(?,'id:question_7359940009','Are you 18 years of age or older?','SINGLE_SELECT',true,'application',true,0,repeat('e',64)) returning id",Long.class,snapshot);
  jdbc.update("insert into observed_question_field_evidence(observed_question_id,evidence_json) values(?,?)",question,"{\"accessibleLabel\":\"Are you 18 years of age or older?\",\"inputId\":\"question_7359940009\",\"inputType\":\"text\",\"autocomplete\":\"off\",\"instructions\":\"Select...\",\"interactionKind\":\"AUTOCOMPLETE\"}");
  entities.clear();browserJourney("age");assertThat(profileService.findCurrent().dateOfBirth()).isEqualTo(java.time.LocalDate.of(2000,2,29));assertThat(review.get(app).unresolved()).isZero();assertThat(review.get(app).interactionRequired()).isEqualTo(1);
 }
 void browserJourney(String mode)throws Exception{
  var controller=new QuestionReviewController(review);org.springframework.test.util.ReflectionTestUtils.setField(controller,"clarification",clarification);
  var mvc=MockMvcBuilders.standaloneSetup(controller,new com.chengukargbo.careeros.profile.ApplicantProfileController(profileService)).build();
  record Call(String method,String uri,byte[] body,CompletableFuture<org.springframework.mock.web.MockHttpServletResponse> response){}
  var calls=new LinkedBlockingQueue<Call>();var server=HttpServer.create(new java.net.InetSocketAddress("127.0.0.1",0),0);
  server.createContext("/api",exchange->{try{var result=new CompletableFuture<org.springframework.mock.web.MockHttpServletResponse>();calls.put(new Call(exchange.getRequestMethod(),exchange.getRequestURI().toString(),exchange.getRequestBody().readAllBytes(),result));var response=result.get(45,TimeUnit.SECONDS);byte[] body=response.getContentAsByteArray();exchange.getResponseHeaders().set("Content-Type","application/json");exchange.sendResponseHeaders(response.getStatus(),body.length);exchange.getResponseBody().write(body);}catch(Exception failure){exchange.sendResponseHeaders(500,-1);}finally{exchange.close();}});server.start();
  Path root=Path.of(System.getProperty("user.dir")).toAbsolutePath();if(root.endsWith("backend"))root=root.getParent();
  String node=System.getenv("CAREEROS_WORKER_NODE");assertThat(node).isNotBlank();
  var process=new ProcessBuilder(node,root.resolve("scripts/question-review-e2e.mjs").toString(),"http://127.0.0.1:"+server.getAddress().getPort(),app.toString(),mode).redirectErrorStream(true).redirectOutput(Path.of("/private/tmp/careeros-172-e2e.log").toFile()).start();
  try{long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(75);while(process.isAlive()&&System.nanoTime()<end){var call=calls.poll(100,TimeUnit.MILLISECONDS);if(call!=null)try{var result=mvc.perform(MockMvcRequestBuilders.request(HttpMethod.valueOf(call.method()),call.uri()).contentType("application/json").content(call.body())).andReturn().getResponse();call.response().complete(result);}catch(Exception failure){call.response().completeExceptionally(failure);}}
   assertThat(process.waitFor(1,TimeUnit.SECONDS)).as("Browser fixture finished; see /private/tmp/careeros-172-e2e.log").isTrue();assertThat(process.exitValue()).isZero();
   if(mode.equals("ordinary")){assertThat(review.get(app).approved()).isEqualTo(2);assertThat(queue.all(app)).extracting(QuestionDtos.QuestionResponse::approvedAnswer).containsExactly("true","false");}
   else {assertThat(queue.all(app)).extracting(QuestionDtos.QuestionResponse::approvedAnswer).containsExactly("true");}
   assertThat(jdbc.queryForObject("select count(*) from submission_authorizations where application_id=?",Long.class,app)).isZero();
  }finally{process.destroyForcibly();server.stop(0);}
 }
}

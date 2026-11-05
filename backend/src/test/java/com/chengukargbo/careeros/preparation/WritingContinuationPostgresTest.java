package com.chengukargbo.careeros.preparation;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.time.*;import java.util.*;import java.util.concurrent.*;import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.*;import org.junit.jupiter.params.ParameterizedTest;import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;import org.springframework.boot.test.context.SpringBootTest;import org.springframework.boot.test.context.TestConfiguration;import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;
import com.chengukargbo.careeros.intelligence.*;

@SpringBootTest(properties={"careeros.intelligence.provider=CLARIFICATION_FIXTURE","careeros.writing.fact-first.enabled=false","careeros.writing.continuation.enabled=false","careeros.writing.continuation.max-attempts=3"})
@Import({ApplicantClarificationPostgresTest.ProviderConfiguration.class,WritingContinuationPostgresTest.TimeConfiguration.class})
class WritingContinuationPostgresTest {
 static class MutableClock extends Clock {final AtomicReference<Instant> now=new AtomicReference<>(Instant.now());public ZoneId getZone(){return ZoneOffset.UTC;}public Clock withZone(ZoneId z){return this;}public Instant instant(){return now.get();}void advance(Duration d){now.updateAndGet(t->t.plus(d));}}
 @TestConfiguration static class TimeConfiguration {@Bean @Primary MutableClock controlledWritingClock(){return new MutableClock();}}
 @Autowired MutableClock clock;@Autowired JdbcTemplate jdbc;@Autowired ObjectMapper json;@Autowired org.springframework.context.ApplicationContext context;
 @Autowired WritingContinuationService continuation;@Autowired WritingIntelligenceService writer;@Autowired WritingIntelligenceStepService steps;
 @MockitoSpyBean com.chengukargbo.careeros.generation.ApplicantResumeContextResolver resumes;
 @MockitoSpyBean com.chengukargbo.careeros.resume.ResumeExtractionService extractions;
 @MockitoSpyBean ApplicantClarificationPostgresTest.FixtureProvider provider;
 ApplicantClarificationPostgresTest fixture;Long app;String external="javascript",fingerprint;
 @BeforeEach void seed(){
  clock.advance(Duration.ofHours(2));fixture=new ApplicantClarificationPostgresTest();context.getAutowireCapableBeanFactory().autowireBean(fixture);fixture.steps=steps;fixture.resumeContexts=resumes;fixture.resumeExtractions=extractions;
  new TransactionTemplate(fixture.transactionManager).execute(tx->{fixture.fixture();fixture.new FixtureController().contextRich();return null;});app=fixture.app;fingerprint=fixture.current().getQuestionFingerprint();
 }
 @AfterEach void clean(){
  assertThat(jdbc.queryForObject("select current_database()",String.class)).startsWith("career_os_dry_run_");
  jdbc.update("delete from writing_intelligence_steps where application_id=?",app);jdbc.update("delete from writing_intelligence_runs where application_id=?",app);
  jdbc.update("delete from applicant_knowledge_revisions where disposition='PROPOSED' and structured_meaning_json::jsonb->'usageContexts' @> ?::jsonb",json.writeValueAsString(List.of("APPLICATION:"+app)));
 }
 WritingContinuationService.Start command(boolean fresh){return new WritingContinuationService.Start("GENERAL",json.valueToTree(new ApplicantClarificationService.GeneralInput(external,fingerprint,"0",true,fresh,"PROFESSIONAL",fresh,"My current wording")),"My current wording");}
 WritingContinuationService.Status status(){return continuation.get(app,external,fingerprint);}
 void advanceToRetry(){var next=status().retryAt();assertThat(next).isNotNull();if(next.isAfter(clock.instant()))clock.advance(Duration.between(clock.instant(),next).plusSeconds(1));}
 void noApproval(){assertThat(fixture.review.get(app).approved()).isZero();fixture.noExecution();}
 @Test void oneClickUsesTheProductionPipelineAndReadOnlyStatusNeverInvokesIt(){var start=continuation.start(app,command(true));assertThat(start.state()).isEqualTo("QUEUED");assertThat(provider.calls).isEmpty();status();status();assertThat(provider.calls).isEmpty();continuation.runOnce(app,start.id());var done=status();assertThat(done.state()).isEqualTo("COMPLETED");assertThat(done.result().generated()).isTrue();assertThat(done.result().text()).contains("0 years","RESTful endpoints");assertThat(provider.calls).hasSize(2);status();continuation.runOnce(app,start.id());assertThat(provider.calls).hasSize(2);noApproval();}
 @ParameterizedTest @ValueSource(strings={"GENERATION","FIRST_CRITIC","REVISION","REVISION_CRITIC"})
 void automaticContinuationReusesEveryCompletedStageAndInitialGenerationIdentity(String failureStage){
  provider.incompleteFirst=true;provider.failStage=failureStage;var start=continuation.start(app,command(true));continuation.runOnce(app,start.id());var waiting=status();assertThat(waiting.state()).isEqualTo("WAITING");int calls=provider.calls.size();status();continuation.runOnce(app,start.id());assertThat(provider.calls).hasSize(calls);
  provider.failStage=null;advanceToRetry();continuation.runOnce(app,start.id());var done=status();assertThat(done.state()).isEqualTo("COMPLETED");assertThat(done.id()).isEqualTo(start.id());assertThat(done.result().generated()).isTrue();assertThat(provider.calls).hasSize(5);
  assertThat(jdbc.queryForObject("select count(distinct invocation_id) from writing_intelligence_steps where application_id=?",Integer.class,app)).isEqualTo(1);assertThat(jdbc.queryForObject("select count(*) from writing_intelligence_steps where application_id=? and purpose='FIRST_DRAFT' and output_json is not null",Integer.class,app)).isEqualTo(1);assertThat(jdbc.queryForObject("select count(*) from writing_intelligence_steps where application_id=? and purpose='SINGLE_REVISION' and output_json is not null",Integer.class,app)).isEqualTo(1);noApproval();
 }
 @Test void repeatedLimitsPauseAndExplicitResumeRetainsTheSameOperation(){provider.failStage="GENERATION";var start=continuation.start(app,command(true));for(int n=0;n<3;n++){continuation.runOnce(app,start.id());if(n<2)advanceToRetry();}assertThat(status().state()).isEqualTo("PAUSED");assertThat(provider.calls).hasSize(3);continuation.runOnce(app,start.id());assertThat(provider.calls).hasSize(3);provider.failStage=null;clock.advance(Duration.between(clock.instant(),steps.retryAt(provider.id(),provider.model()).toInstant()).plusSeconds(1));var resumed=continuation.start(app,command(false));assertThat(resumed.id()).isEqualTo(start.id());continuation.runOnce(app,start.id());assertThat(status().state()).isEqualTo("COMPLETED");noApproval();}
 WritingContinuationService rebuilt(int attempts,long seconds){return new WritingContinuationService(jdbc,json,fixture.clarification,writer,steps,clock,false,attempts,seconds,1);}
 @Test void cumulativeWaitBudgetPausesWithoutDiscardingTheInitialRequest(){provider.failStage="GENERATION";var start=continuation.start(app,command(true));try(var small=rebuilt(8,1)){small.runOnce(app,start.id());assertThat(status().state()).isEqualTo("PAUSED");assertThat(steps.answerInvocation(app,start.id()).first()).isNull();assertThat(provider.calls).hasSize(1);}noApproval();}
 @Test void restartReconstructsTheSamePendingReviewWithoutTheController(){provider.incompleteFirst=true;provider.failStage="FIRST_CRITIC";var start=continuation.start(app,command(true));continuation.runOnce(app,start.id());String original=steps.answerInvocation(app,start.id()).first().text();provider.failStage=null;advanceToRetry();try(var restarted=rebuilt(3,1800)){restarted.runOnce(app,start.id());}assertThat(status().state()).isEqualTo("COMPLETED");assertThat(steps.answerInvocation(app,start.id()).first().text()).isEqualTo(original);assertThat(provider.calls.stream().filter(r->r.capability()==WritingIntelligenceProvider.Capability.ANSWER_WRITER)).hasSize(2);noApproval();}
 @Test void twoWorkersAndMultipleObserversCannotDuplicateTheProviderCall()throws Exception{
  var start=continuation.start(app,command(true));var entered=new CountDownLatch(1);var release=new CountDownLatch(1);doAnswer(call->{if(((WritingIntelligenceProvider.Request)call.getArgument(0)).capability()==WritingIntelligenceProvider.Capability.ANSWER_WRITER){entered.countDown();release.await(10,TimeUnit.SECONDS);}return call.callRealMethod();}).when(provider).generate(any());
  var pool=Executors.newFixedThreadPool(2);try(var other=rebuilt(3,1800)){
   var first=pool.submit(()->continuation.runOnce(app,start.id()));assertThat(entered.await(5,TimeUnit.SECONDS)).isTrue();assertThat(status().stage()).isEqualTo("FIRST_DRAFT");assertThat(continuation.start(app,command(true)).id()).isEqualTo(start.id());pool.submit(()->other.runOnce(app,start.id())).get(5,TimeUnit.SECONDS);release.countDown();first.get(15,TimeUnit.SECONDS);assertThat(status().state()).isEqualTo("COMPLETED");assertThat(provider.calls).hasSize(2);
  }finally{release.countDown();pool.shutdownNow();doCallRealMethod().when(provider).generate(any());}noApproval();
 }
 @Test void changedQuestionCannotBeResumedByAnOldWritingCommand(){provider.failStage="GENERATION";var start=continuation.start(app,command(true));continuation.runOnce(app,start.id());new TransactionTemplate(fixture.transactionManager).execute(tx->{fixture.observe(fixture.refreshedDurationField("LEVER","[0-9]+"));return null;});provider.failStage=null;clock.advance(Duration.ofMinutes(2));continuation.runOnce(app,start.id());assertThat(provider.calls).hasSize(1);assertThat(jdbc.queryForObject("select outcome from writing_intelligence_steps where application_id=? and purpose like 'CONTINUATION_%' order by id desc limit 1",String.class,app)).isEqualTo("PAUSED");noApproval();}
 @ParameterizedTest @ValueSource(strings={"EXPERIENCE","CONTEXTUAL"})
 void existingExperienceAndContextualEntriesUseTheSameDurableWorker(String kind){
  new TransactionTemplate(fixture.transactionManager).execute(tx->{fixture.observe(kind.equals("EXPERIENCE")?fixture.contextualDurationField("LEVER","Azure"):fixture.question(external,"Describe your React projects",com.chengukargbo.careeros.questions.QuestionEnums.AnswerType.TEXT));return null;});fingerprint=fixture.current().getQuestionFingerprint();
  Object input=kind.equals("EXPERIENCE")?new ApplicantClarificationService.Input(external,fingerprint,java.math.BigDecimal.ZERO,"YEARS",false,null,null,"",null,null,"GLOBAL",null,null,true,true,"PROFESSIONAL",false,null):new ApplicantClarificationService.ContextDraft(external,fingerprint,true,"PROFESSIONAL",false,null);
  var start=continuation.start(app,new WritingContinuationService.Start(kind,json.valueToTree(input),""));continuation.runOnce(app,start.id());assertThat(status().state()).isEqualTo("COMPLETED");assertThat(provider.calls).hasSize(2);noApproval();
 }
 @Test void backgroundDispatcherResumesAfterAProviderWaitWithoutAFrontend()throws Exception{
  provider.incompleteFirst=true;provider.failStage="FIRST_CRITIC";var start=continuation.start(app,command(true));
  try(var automatic=new WritingContinuationService(jdbc,json,fixture.clarification,writer,steps,clock,true,3,1800,1)){
   automatic.dispatch();awaitState("WAITING");assertThat(provider.calls).hasSize(2);provider.failStage=null;advanceToRetry();automatic.dispatch();awaitState("COMPLETED");assertThat(status().id()).isEqualTo(start.id());assertThat(provider.calls).hasSize(5);
  }noApproval();
 }
 private void awaitState(String state)throws Exception{long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(10);while(System.nanoTime()<end&&!state.equals(status().state()))Thread.sleep(25);assertThat(status().state()).isEqualTo(state);}

 @Test void backendShutdownDuringVerificationLeavesTheOperationAutomaticallyRecoverable()throws Exception{
  var entered=new CountDownLatch(1);var interrupted=new CountDownLatch(1);var block=new java.util.concurrent.atomic.AtomicBoolean(true);
  doAnswer(call->{var request=(WritingIntelligenceProvider.Request)call.getArgument(0);if(request.capability()==WritingIntelligenceProvider.Capability.WRITING_CRITIC&&block.compareAndSet(true,false)){entered.countDown();try{Thread.sleep(10000);}catch(InterruptedException stopping){interrupted.countDown();Thread.currentThread().interrupt();throw new WritingIntelligenceProvider.Failure("INTELLIGENCE_GENERATION_FAILED","Controlled backend shutdown");}}return call.callRealMethod();}).when(provider).generate(any());
  var start=continuation.start(app,command(true));var original=new WritingContinuationService(jdbc,json,fixture.clarification,writer,steps,clock,true,3,1800,1);
  try{original.dispatch();assertThat(entered.await(5,TimeUnit.SECONDS)).isTrue();original.close();assertThat(interrupted.await(5,TimeUnit.SECONDS)).isTrue();assertThat(status().state()).isEqualTo("RUNNING");try(var restarted=rebuilt(3,1800)){long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);while(System.nanoTime()<end&&!status().state().equals("COMPLETED")){restarted.runOnce(app,start.id());Thread.sleep(25);}}assertThat(status().state()).isEqualTo("COMPLETED");assertThat(provider.calls.stream().filter(r->r.capability()==WritingIntelligenceProvider.Capability.ANSWER_WRITER)).hasSize(1);noApproval();
  }finally{original.close();doCallRealMethod().when(provider).generate(any());}
 }

 @Test void aLegacyDevAltusRevisionWaitRequiresExplicitEnrollmentAndKeepsItsOriginalJournal()throws Exception{
  new TransactionTemplate(fixture.transactionManager).execute(tx->{fixture.new FixtureController().relationshipContext();return null;});app=fixture.app;fingerprint=fixture.current().getQuestionFingerprint();provider.relationship=true;provider.failStage="REVISION";
  doAnswer(call->{try{return call.callRealMethod();}catch(WritingIntelligenceProvider.Failure limited){throw new WritingIntelligenceProvider.Failure(limited.code(),"Controlled historical token limit",new ProviderFailureDiagnostics(429,"tokens","rate_limit_exceeded","Controlled wait","fixture-request","ANSWER_WRITER",provider.id(),provider.model(),"RATE_LIMITED","AFTER_DELAY",true,null,null,null,21L));}}).when(provider).generate(any());
  try{
   var pending=fixture.clarification.generalDraft(app,json.treeToValue(command(false).input(),ApplicantClarificationService.GeneralInput.class));assertThat(pending.writingState()).isEqualTo("VERIFICATION_PENDING");var saved=steps.pendingAnswer(app,fixture.current().getQuestionText());var original=saved.invocation();Long max=jdbc.queryForObject("select max(id) from writing_intelligence_steps where application_id=?",Long.class,app);String hash=jdbc.queryForObject("select md5(string_agg(to_jsonb(s)::text,'' order by id)) from writing_intelligence_steps s where application_id=? and id<=?",String.class,app,max);assertThat(provider.calls).hasSize(3);assertThat(status()).isNull();
   try(var automatic=new WritingContinuationService(jdbc,json,fixture.clarification,writer,steps,clock,true,3,1800,1)){automatic.dispatch();Thread.sleep(50);assertThat(provider.calls).hasSize(3);}
   var enrolled=continuation.start(app,command(false));assertThat(enrolled.id()).isEqualTo(original);continuation.runOnce(app,original);assertThat(status().state()).isEqualTo("WAITING");assertThat(provider.calls).hasSize(3);provider.failStage=null;advanceToRetry();continuation.runOnce(app,original);assertThat(status().state()).isEqualTo("COMPLETED");assertThat(provider.calls).hasSize(5);
   assertThat(jdbc.queryForObject("select md5(string_agg(to_jsonb(s)::text,'' order by id)) from writing_intelligence_steps s where application_id=? and id<=?",String.class,app,max)).isEqualTo(hash);assertThat(jdbc.queryForObject("select count(*) from writing_intelligence_steps where application_id=? and purpose='FIRST_DRAFT' and output_json is not null",Integer.class,app)).isEqualTo(1);noApproval();
  }finally{doCallRealMethod().when(provider).generate(any());}
 }

}

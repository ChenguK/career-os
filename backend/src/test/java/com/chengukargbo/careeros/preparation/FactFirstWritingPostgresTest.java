package com.chengukargbo.careeros.preparation;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.time.*;import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;
import com.chengukargbo.careeros.intelligence.*;
import static com.chengukargbo.careeros.intelligence.WritingIntelligenceProvider.*;

@SpringBootTest(properties={"careeros.intelligence.provider=CLARIFICATION_FIXTURE","careeros.writing.fact-first.enabled=true","careeros.writing.continuation.enabled=false"})
@Import({ApplicantClarificationPostgresTest.ProviderConfiguration.class,WritingContinuationPostgresTest.TimeConfiguration.class})
class FactFirstWritingPostgresTest {
 @Autowired WritingContinuationPostgresTest.MutableClock clock;@Autowired JdbcTemplate jdbc;@Autowired ObjectMapper json;@Autowired org.springframework.context.ApplicationContext context;
 @Autowired WritingContinuationService continuation;@Autowired WritingIntelligenceService writer;@Autowired WritingIntelligenceStepService steps;
 @MockitoSpyBean com.chengukargbo.careeros.generation.ApplicantResumeContextResolver resumes;
 @MockitoSpyBean com.chengukargbo.careeros.resume.ResumeExtractionService extractions;
 @MockitoSpyBean ApplicantClarificationPostgresTest.FixtureProvider provider;
 ApplicantClarificationPostgresTest fixture;Long app;String external="javascript",fingerprint;List<Request> calls=new ArrayList<>();String mode="SAFE";boolean limited;
 @BeforeEach void seed(){clock.advance(Duration.ofHours(2));fixture=new ApplicantClarificationPostgresTest();context.getAutowireCapableBeanFactory().autowireBean(fixture);fixture.steps=steps;fixture.resumeContexts=resumes;fixture.resumeExtractions=extractions;new TransactionTemplate(fixture.transactionManager).execute(tx->{fixture.fixture();fixture.new FixtureController().contextRich();return null;});app=fixture.app;fingerprint=fixture.current().getQuestionFingerprint();doAnswer(call->reply(call.getArgument(0))).when(provider).generate(any());}
 Result reply(Request r){
  calls.add(r);if(mode.equals("CAP_ONE")&&calls.size()>1)throw new Failure("INTELLIGENCE_RATE_LIMITED","Controlled one-request capacity");if(mode.equals("LIMIT")&&!limited&&r.capability()==Capability.ANSWER_WRITER){limited=true;throw new Failure("INTELLIGENCE_RATE_LIMITED","Controlled editor cooldown");}

  var b=FactFirstAnswer.prepare(r);var direct=b.required().getFirst();var project=b.supporting().getFirst();
  String text="I have "+b.factualAnswer()+" "+project.realizations().getLast();
  if(mode.equals("NUMBER"))text=text.replace("0 years","5 years");
  if(mode.equals("IMPLICATION"))text+=" This makes me ready for AWS infrastructure responsibilities.";
  if(mode.equals("INVENTED"))text+=" I managed Kubernetes production clusters.";
  if(mode.equals("PARAPHRASE"))text="I have "+b.factualAnswer()+" My personal project involved building RESTful endpoints and React interfaces with Node.js and Express.";
  if(r.capability()==Capability.WRITING_CRITIC)text=r.priorDraft();
  String contextual=text.substring(text.indexOf(". ")+2);
  var claims=List.of(new Claim(direct.quote(),direct.evidenceId(),direct.quote()),new Claim(contextual,project.evidenceId(),project.quote()));
  boolean rejected=mode.equals("IMPLICATION")||mode.equals("INVENTED");
  return new Result(text,"Controlled editor",List.of(direct.evidenceId(),project.evidenceId()),claims,rejected?List.of("Unsupported platform-specific relationship; project evidence does not establish that responsibility"):List.of(),rejected,null,new QualityReview(!rejected,true,"",true,"INCLUDED",List.of(project.evidenceId())));
 }
 Result providerReply(Request r){return new Result(r.priorDraft()==null?"Legacy draft":r.priorDraft(),"legacy fixture",List.of(),List.of(),List.of(),false);}
 @AfterEach void clean(){doCallRealMethod().when(provider).generate(any());assertThat(jdbc.queryForObject("select current_database()",String.class)).startsWith("career_os_dry_run_");jdbc.update("delete from writing_intelligence_steps where application_id=?",app);jdbc.update("delete from writing_intelligence_runs where application_id=?",app);jdbc.update("delete from applicant_knowledge_revisions where disposition='PROPOSED' and structured_meaning_json::jsonb->'usageContexts' @> ?::jsonb",json.writeValueAsString(List.of("APPLICATION:"+app)));}
 WritingContinuationService.Start command(String style){return new WritingContinuationService.Start("GENERAL",json.valueToTree(new ApplicantClarificationService.GeneralInput(external,fingerprint,"0",true,true,style,false,null)),"Original applicant wording");}
 WritingContinuationService.Status run(String style){var start=continuation.start(app,command(style));continuation.runOnce(app,start.id());return continuation.get(app,external,fingerprint);}
 void noExecution(){assertThat(fixture.review.get(app).approved()).isZero();fixture.noExecution();}
 @Test void professionalEditingUsesOneCallAndPreservesClassifiedFacts(){var done=run("PROFESSIONAL");assertThat(done.state()).isEqualTo("COMPLETED");assertThat(done.result().text()).contains("0 years","personal","RESTful","Node.js");assertThat(calls).hasSize(1);assertThat(FactFirstAnswer.applies(calls.getFirst())).isTrue();assertThat(jdbc.queryForObject("select outcome_json::jsonb->'factFirst'->>'semanticReviewRequired' from writing_intelligence_runs where application_id=? order by id desc limit 1",String.class,app)).isEqualTo("false");assertThat(fixture.clarification.get(app,external,fingerprint).handling().factualAnswer()).isEqualTo("0 years of professional experience with Azure/AWS.");noExecution();}
 @Test void factualAnswerHasZeroExternalCalls(){var done=run("FACTUAL");assertThat(done.state()).isEqualTo("COMPLETED");assertThat(done.result().text()).isEqualTo("0 years of professional experience with Azure/AWS.");assertThat(calls).isEmpty();noExecution();}
 @Test void changedProtectedNumberIsRejectedWithoutAnotherModelCall(){mode="NUMBER";var done=run("PROFESSIONAL");assertThat(done.state()).isEqualTo("REJECTED");assertThat(done.result().text()).isEmpty();assertThat(calls).hasSize(1);assertThat(jdbc.queryForObject("select outcome_json::jsonb->'factuality'->'findings'->>0 from writing_intelligence_runs where application_id=? order by id desc limit 1",String.class,app)).isEqualTo("PROTECTED_FACT_CHANGED_OR_MISSING");noExecution();}
 @ParameterizedTest @ValueSource(strings={"IMPLICATION","INVENTED"}) void unsupportedWordingRequiresSemanticReviewAndIsNeverDelivered(String failure){mode=failure;var done=run("PROFESSIONAL");assertThat(done.state()).isEqualTo("REJECTED");assertThat(done.result().text()).isEmpty();assertThat(calls).hasSize(4);assertThat(calls.stream().filter(r->r.capability()==Capability.WRITING_CRITIC)).hasSize(2);assertThat(jdbc.queryForObject("select count(*) from writing_intelligence_steps where application_id=? and purpose='SEMANTIC_REVIEW_REQUIRED'",Integer.class,app)).isEqualTo(1);noExecution();}
 @Test void validNonEquivalentParaphraseUsesTheExistingSemanticCritic(){mode="PARAPHRASE";var done=run("PROFESSIONAL");assertThat(done.state()).isEqualTo("COMPLETED");assertThat(calls).hasSize(2);assertThat(jdbc.queryForObject("select outcome_json::jsonb->'factFirst'->>'semanticReviewRequired' from writing_intelligence_runs where application_id=? order by id desc limit 1",String.class,app)).isEqualTo("true");noExecution();}
 @Test void editorRateLimitSurvivesRebuiltDispatcherAndLeavesFactualAnswerAvailable(){mode="LIMIT";var started=continuation.start(app,command("PROFESSIONAL"));continuation.runOnce(app,started.id());var waiting=continuation.get(app,external,fingerprint);assertThat(waiting.state()).isEqualTo("WAITING");assertThat(waiting.factualAnswer()).isEqualTo("0 years of professional experience with Azure/AWS.");assertThat(fixture.clarification.get(app,external,fingerprint).handling().factualAnswer()).startsWith("0 years");assertThat(calls).hasSize(1);clock.advance(Duration.between(clock.instant(),waiting.retryAt()).plusSeconds(1));try(var rebuilt=new WritingContinuationService(jdbc,json,fixture.clarification,writer,steps,clock,false,8,1800,1)){rebuilt.runOnce(app,started.id());}assertThat(continuation.get(app,external,fingerprint).state()).isEqualTo("COMPLETED");assertThat(calls).hasSize(2);assertThat(jdbc.queryForObject("select count(distinct invocation_id) from writing_intelligence_steps where application_id=?",Integer.class,app)).isEqualTo(1);noExecution();}
 @Test void readOnlyObserversAndCompletedRecoveryCannotGenerateAgain(){var done=run("PROFESSIONAL");continuation.get(app,external,fingerprint);continuation.runOnce(app,done.id());assertThat(calls).hasSize(1);assertThat(steps.pendingAnswer(app,fixture.current().getQuestionText())).isNull();noExecution();}
 @Test void missingRequiredFactNeverBecomesAnAssumedZero(){assertThatThrownBy(()->fixture.clarification.generalDraft(app,new ApplicantClarificationService.GeneralInput(external,fingerprint,"",true,true,"PROFESSIONAL",false,null))).isInstanceOf(com.chengukargbo.careeros.common.exception.BusinessValidationException.class);assertThat(calls).isEmpty();noExecution();}
 @ParameterizedTest @ValueSource(strings={"LEVER","ASHBY","GREENHOUSE","GENERIC_HTML","FUTURE_PROVIDER"}) void formProviderDoesNotSelectADifferentWritingEngine(String providerId){new TransactionTemplate(fixture.transactionManager).execute(tx->{fixture.observe(fixture.contextualDurationField(providerId,"Azure/AWS"));return null;});fingerprint=fixture.current().getQuestionFingerprint();var done=run("PROFESSIONAL");assertThat(done.state()).isEqualTo("COMPLETED");assertThat(calls).hasSize(1);noExecution();}
 @Test void employerNoAiRestrictionBlocksEditingBeforeInference(){new TransactionTemplate(fixture.transactionManager).execute(tx->{fixture.observe(fixture.question(external,"Describe your experience. Do not use AI to write this response.",com.chengukargbo.careeros.questions.QuestionEnums.AnswerType.TEXT));return null;});fingerprint=fixture.current().getQuestionFingerprint();assertThatThrownBy(()->continuation.start(app,command("PROFESSIONAL"))).isInstanceOf(com.chengukargbo.careeros.common.exception.BusinessValidationException.class);assertThat(calls).isEmpty();noExecution();}
 @Test void queuedLegacyContractIsNotSilentlyReinterpreted(){var start=continuation.start(app,command("PROFESSIONAL"));jdbc.update("update writing_intelligence_steps set provider_request_metadata_json=(provider_request_metadata_json::jsonb-'writingContract')::text where application_id=? and invocation_id=? and purpose like 'CONTINUATION_%'",app,start.id());continuation.runOnce(app,start.id());assertThat(calls).hasSize(2);assertThat(calls).allSatisfy(r->assertThat(FactFirstAnswer.applies(r)).isFalse());assertThat(continuation.get(app,external,fingerprint).state()).isEqualTo("COMPLETED");noExecution();}
 @Test void equivalentRoutineEditingUsesFewerRequestsWithoutSkippingSemanticReviewForUnaccountedText(){
  long started=System.nanoTime();var done=run("PROFESSIONAL");long editorMillis=java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-started);assertThat(done.state()).isEqualTo("COMPLETED");var editor=calls.getFirst();
  var target=org.springframework.test.util.AopTestUtils.getUltimateTargetObject(writer);org.springframework.test.util.ReflectionTestUtils.setField(target,"factFirstEnabled",false);
  try{calls.clear();started=System.nanoTime();var legacy=run("PROFESSIONAL");long legacyMillis=java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-started);assertThat(legacy.state()).isEqualTo("COMPLETED");assertThat(calls).hasSize(2);
   var transport=new GroqWritingIntelligenceProvider("offline-only","openai/gpt-oss-120b",json);long newBytes=((Number)transport.requestMetadata(editor).get("bodyBytes")).longValue();long oldBytes=calls.stream().mapToLong(r->((Number)transport.requestMetadata(r).get("bodyBytes")).longValue()).sum();assertThat(newBytes).isLessThan(oldBytes);System.out.println("FACT_FIRST_CONTROLLED_COMPARISON: newCalls=1 legacyCalls=2 newBytes="+newBytes+" legacyTotalBytes="+oldBytes+" editorMilliseconds="+editorMillis+" legacyMilliseconds="+legacyMillis+" actualTokenUsage=unavailable; both results passed their applicable checks");
  }finally{org.springframework.test.util.ReflectionTestUtils.setField(target,"factFirstEnabled",true);}noExecution();
 }

 @Test void equalSimulatedRequestCapacityCompletesRoutineEditingWithoutWaitingForARedundantCritic(){mode="CAP_ONE";assertThat(run("PROFESSIONAL").state()).isEqualTo("COMPLETED");assertThat(calls).hasSize(1);var target=org.springframework.test.util.AopTestUtils.getUltimateTargetObject(writer);org.springframework.test.util.ReflectionTestUtils.setField(target,"factFirstEnabled",false);try{calls.clear();assertThat(run("PROFESSIONAL").state()).isEqualTo("WAITING");assertThat(calls).hasSize(2);assertThat(calls.getLast().capability()).isEqualTo(Capability.WRITING_CRITIC);}finally{org.springframework.test.util.ReflectionTestUtils.setField(target,"factFirstEnabled",true);}noExecution();}

}

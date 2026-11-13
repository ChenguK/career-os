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
  String text="I have "+b.factualAnswer()+" "+(project.realizations().isEmpty()?"My personal project work includes building RESTful endpoints and React interfaces with Node.js and Express.":project.realizations().getLast());
  if(mode.equals("CICD"))text="I have no professional experience with CI/CD tools. I've used CI/CD practices in personal software projects.";
  boolean pipeline=mode.startsWith("PIPELINE");
  String pipelineClaim=mode.equals("PIPELINE_BUILD")?"I implemented CI/CD pipelines in personal projects.":"I have worked with CI/CD pipelines in personal projects.";
  if(pipeline)text="I have "+b.factualAnswer().replaceFirst("[.]$","")+", though "+pipelineClaim;
  boolean docker=mode.startsWith("DOCKER");
  String dockerClaim="I used Docker Compose to run a PostgreSQL 17 container for my personal CareerOS project.";
  if(mode.equals("DOCKER_UNSUPPORTED"))dockerClaim+=" The project has never been deployed.";
  if(docker)text="I have "+b.factualAnswer()+" "+dockerClaim;
  if(mode.equals("NODE"))text="I have "+b.factualAnswer()+" While I have not held a paid role involving Node.js, I have built several applications using Node.js.";
  if(mode.equals("TESTIMONY"))text="I have "+b.factualAnswer()+" "+project.quote();
  if(mode.equals("LABEL"))text=text.replace("Azure/AWS","Azure or AWS");
  if(mode.equals("NUMBER"))text=text.replace("0 years","5 years");
  if(mode.equals("IMPLICATION"))text+=" This makes me ready for AWS infrastructure responsibilities.";
  if(mode.equals("INVENTED"))text+=" I managed Kubernetes production clusters.";
  if(mode.equals("PARAPHRASE"))text="I have "+b.factualAnswer()+" My personal project involved building RESTful endpoints and React interfaces with Node.js and Express.";
  if(r.capability()==Capability.WRITING_CRITIC)text=r.priorDraft();
  String disclaimer="While I have not held a paid role involving Node.js,";
  boolean criticChanged=mode.equals("NODE")&&r.capability()==Capability.WRITING_CRITIC;
  if(criticChanged)text=text.replace(disclaimer+" ","");
  String contextual=text.substring(text.indexOf(". ")+2);
  String directSpan=mode.equals("LABEL")?direct.quote().replace("Azure/AWS","Azure or AWS"):direct.quote();
  var claims=List.of(new Claim(directSpan,direct.evidenceId(),direct.quote()),new Claim(contextual,project.evidenceId(),project.quote()));
  if(mode.equals("CICD"))claims=List.of(new Claim("I have no professional experience with CI/CD tools.",direct.evidenceId(),direct.quote()),new Claim(contextual,project.evidenceId(),project.quote()));
  if(pipeline)claims=List.of(new Claim(direct.quote().replaceFirst("[.]$",""),direct.evidenceId(),direct.quote()),
      new Claim(pipelineClaim,project.evidenceId(),project.quote()));
  if(docker)claims=List.of(new Claim(direct.quote(),direct.evidenceId(),direct.quote()),
      new Claim(dockerClaim,project.evidenceId(),project.quote()));
  if(criticChanged)return new Result(text,"Controlled critic",List.of(direct.evidenceId(),project.evidenceId()),claims,
      List.of("The phrase \""+disclaimer+"\" is unsupported by any supplied evidence."),true,null,
      new QualityReview(true,true,"",true,"INCLUDED",List.of(project.evidenceId())));
  boolean rejected=mode.equals("IMPLICATION")||mode.equals("INVENTED")||mode.equals("PIPELINE_BUILD")||mode.equals("DOCKER_UNSUPPORTED");
  return new Result(text,"Controlled editor",List.of(direct.evidenceId(),project.evidenceId()),claims,rejected?List.of("Unsupported platform-specific relationship; project evidence does not establish that responsibility"):List.of(),rejected,null,new QualityReview(!rejected,true,"",true,"INCLUDED",mode.equals("TESTIMONY")?List.of(direct.evidenceId(),project.evidenceId()):List.of(project.evidenceId())));
 }
 Result providerReply(Request r){return new Result(r.priorDraft()==null?"Legacy draft":r.priorDraft(),"legacy fixture",List.of(),List.of(),List.of(),false);}
 @AfterEach void clean(){jdbc.update("delete from applicant_knowledge_revisions where structured_meaning_json::jsonb->\'usageContexts\' @> ?::jsonb",json.writeValueAsString(List.of("ORIGIN_APPLICATION:"+app)));doCallRealMethod().when(provider).generate(any());assertThat(jdbc.queryForObject("select current_database()",String.class)).startsWith("career_os_dry_run_");jdbc.update("delete from writing_intelligence_steps where application_id=?",app);jdbc.update("delete from writing_intelligence_runs where application_id=?",app);jdbc.update("delete from applicant_knowledge_revisions where disposition='PROPOSED' and structured_meaning_json::jsonb->'usageContexts' @> ?::jsonb",json.writeValueAsString(List.of("APPLICATION:"+app)));}
 WritingContinuationService.Start command(String style){return new WritingContinuationService.Start("GENERAL",json.valueToTree(new ApplicantClarificationService.GeneralInput(external,fingerprint,"0",true,true,style,false,null)),"Original applicant wording");}
 WritingContinuationService.Status run(String style){var start=continuation.start(app,command(style));continuation.runOnce(app,start.id());return continuation.get(app,external,fingerprint);}
 WritingContinuationService.Status runExperience(){
  var input=new ApplicantClarificationService.Input(external,fingerprint,java.math.BigDecimal.ZERO,"YEARS",true,
      null,null,"",null,null,"GLOBAL",null,null,true,true,"PROFESSIONAL",false,null);
  var start=continuation.start(app,new WritingContinuationService.Start("EXPERIENCE",json.valueToTree(input),"0"));
  continuation.runOnce(app,start.id());
  return continuation.get(app,external,fingerprint);
 }
 void noExecution(){assertThat(fixture.review.get(app).approved()).isZero();fixture.noExecution();}
 @Test void professionalEditingUsesOneCallAndPreservesClassifiedFacts(){var done=run("PROFESSIONAL");assertThat(done.state()).isEqualTo("COMPLETED");assertThat(done.result().text()).contains("0 years","personal","RESTful","Node.js");assertThat(calls).hasSize(1);assertThat(FactFirstAnswer.applies(calls.getFirst())).isTrue();assertThat(jdbc.queryForObject("select outcome_json::jsonb->'factFirst'->>'semanticReviewRequired' from writing_intelligence_runs where application_id=? order by id desc limit 1",String.class,app)).isEqualTo("false");assertThat(fixture.clarification.get(app,external,fingerprint).handling().factualAnswer()).isEqualTo("0 years of professional experience with Azure/AWS.");noExecution();}
 @Test void factualAnswerHasZeroExternalCalls(){var done=run("FACTUAL");assertThat(done.state()).isEqualTo("COMPLETED");assertThat(done.result().text()).isEqualTo("0 years of professional experience with Azure/AWS.");assertThat(calls).isEmpty();noExecution();}
 @Test void changedProtectedNumberIsRejectedWithoutAnotherModelCall(){mode="NUMBER";var done=run("PROFESSIONAL");assertThat(done.state()).isEqualTo("REJECTED");assertThat(done.result().text()).isEmpty();assertThat(done.draftReview().findings()).isEmpty();assertThat(done.draftReview().issues()).noneMatch(issue->issue.contains("PROTECTED_FACT_CHANGED_OR_MISSING"));assertThat(calls).hasSize(1);assertThat(jdbc.queryForObject("select outcome_json::jsonb->'factuality'->'findings'->>0 from writing_intelligence_runs where application_id=? order by id desc limit 1",String.class,app)).isEqualTo("PROTECTED_FACT_CHANGED_OR_MISSING");noExecution();}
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

 @Test void labeledProjectContributionsReachTheEditorAndReceiveSemanticReviewForNaturalParaphrasing(){
  new TransactionTemplate(fixture.transactionManager).execute(tx->{var resume=extractions.requireStructure(resumes.resolve(fixture.entities.find(com.chengukargbo.careeros.applications.Application.class,app)).getId());var original=resume.projects().getFirst();var labeled=new com.chengukargbo.careeros.resume.StructuredResume.Project(original.name(),"Feature Development: "+original.description(),original.startDate(),original.endDate(),original.technologies(),original.urls(),original.provenance());fixture.new FixtureController().installResume(new com.chengukargbo.careeros.resume.StructuredResume(resume.contact(),resume.summary(),resume.skills(),resume.employment(),resume.education(),List.of(labeled),resume.certifications()));return null;});
  var done=run("PROFESSIONAL");assertThat(done.state()).isEqualTo("COMPLETED");assertThat(calls).hasSize(2);assertThat(FactFirstAnswer.prepare(calls.getFirst()).supporting()).isNotEmpty();assertThat(FactFirstAnswer.prepare(calls.getFirst()).supporting().getFirst().quote()).startsWith("Feature Development:");assertThat(done.result().text()).contains("0 years","personal project","RESTful");noExecution();
 }

 @Test void queuedV1OperationRetainsItsRetrievalAndEditorialContractAcrossRetry(){mode="LIMIT";var start=continuation.start(app,command("PROFESSIONAL"));jdbc.update("update writing_intelligence_steps set provider_request_metadata_json=jsonb_set(provider_request_metadata_json::jsonb,'{writingContract}',to_jsonb(?::text))::text where application_id=? and invocation_id=? and purpose like 'CONTINUATION_%'",FactFirstAnswer.LEGACY_VERSION,app,start.id());continuation.runOnce(app,start.id());var wait=continuation.get(app,external,fingerprint);assertThat(wait.state()).isEqualTo("WAITING");assertThat(FactFirstAnswer.contract(calls.getFirst())).isEqualTo(FactFirstAnswer.LEGACY_VERSION);mode="SAFE";clock.advance(Duration.between(clock.instant(),wait.retryAt()).plusSeconds(1));continuation.runOnce(app,start.id());assertThat(continuation.get(app,external,fingerprint).state()).isEqualTo("COMPLETED");assertThat(calls).hasSize(2).allSatisfy(r->assertThat(FactFirstAnswer.contract(r)).isEqualTo(FactFirstAnswer.LEGACY_VERSION));assertThat(continuation.get(app,external,fingerprint).id()).isEqualTo(start.id());noExecution();}

 ApplicantKnowledgeService.View testimony(String topic,String text,ApplicantKnowledgeService.ExperienceContext category,boolean reusable,Long parent){return fixture.clarification.confirmTestimony(app,new ApplicantClarificationService.TestimonyInput(external,fingerprint,topic,text,category,reusable,true,parent));}
 @Test void personalAwsTestimonyNeedsNoResumeProofAndNeverChangesProfessionalZero(){
  var value=testimony("AWS","I used AWS in the Moods project.",ApplicantKnowledgeService.ExperienceContext.PERSONAL_PROJECT,true,null);mode="TESTIMONY";
  var done=run("PROFESSIONAL");assertThat(done.state()).isEqualTo("COMPLETED");assertThat(done.result().text()).contains("0 years of professional experience","AWS in the Moods project");
  var brief=FactFirstAnswer.prepare(calls.getFirst());assertThat(brief.supporting().getFirst().evidenceId()).isEqualTo("KNOWLEDGE:"+value.id());assertThat(brief.supporting().getFirst().classification()).isEqualTo("APPLICANT_CONFIRMED_PERSONAL_PROJECT");assertThat(brief.supporting().getFirst().quote()).doesNotContain("Lambda","S3","certification");assertThat(FactFirstAnswer.selection(calls.getFirst()).facts().getFirst().relevance().kind()).isEqualTo("DIRECT");noExecution();
 }
 @Test void educationalDjangoTestimonyOutranksComparableFrameworksWithoutInferringPaidWork(){
  new TransactionTemplate(fixture.transactionManager).execute(tx->{fixture.observe(fixture.contextualDurationField("LEVER","Django"));return null;});fingerprint=fixture.current().getQuestionFingerprint();
  var value=testimony("Django","I used Django in the Elephant Collector project.",ApplicantKnowledgeService.ExperienceContext.TRAINING_COURSEWORK,true,null);mode="TESTIMONY";var input=new ApplicantClarificationService.Input(external,fingerprint,java.math.BigDecimal.ZERO,"YEARS",false,ApplicantKnowledgeService.ExperienceContext.PROFESSIONAL_UNSPECIFIED,null,"",null,null,"GLOBAL",null,null,true,true,"PROFESSIONAL",false,null);var start=continuation.start(app,new WritingContinuationService.Start("EXPERIENCE",json.valueToTree(input),"Original applicant wording"));continuation.runOnce(app,start.id());var done=continuation.get(app,external,fingerprint);assertThat(done.state()).isEqualTo("COMPLETED");var selected=FactFirstAnswer.selection(calls.getFirst()).facts().getFirst();assertThat(selected.evidenceId()).isEqualTo("KNOWLEDGE:"+value.id());assertThat(selected.classification()).isEqualTo("APPLICANT_CONFIRMED_TRAINING_COURSEWORK");assertThat(selected.relevance().kind()).isEqualTo("DIRECT");noExecution();
 }
 @Test void applicationOnlyTestimonyDoesNotReachAnotherQuestionAndManualWordingDoesNotBecomeKnowledge(){
  var value=testimony("AWS","I used AWS in the Whale Collector project.",ApplicantKnowledgeService.ExperienceContext.PERSONAL_PROJECT,false,null);mode="TESTIMONY";assertThat(run("PROFESSIONAL").state()).isEqualTo("COMPLETED");assertThat(calls.getFirst().evidence()).anyMatch(e->e.id().equals("KNOWLEDGE:"+value.id()));
  new TransactionTemplate(fixture.transactionManager).execute(tx->{fixture.observe(fixture.contextualDurationField("ASHBY","AWS and deployment"));return null;});fingerprint=fixture.current().getQuestionFingerprint();calls.clear();run("PROFESSIONAL");assertThat(calls.getFirst().evidence()).noneMatch(e->e.id().equals("KNOWLEDGE:"+value.id()));
  int before=jdbc.queryForObject("select count(*) from applicant_knowledge_revisions",Integer.class);String manual="I used AWS in my own project; this is my wording.";var write=new QuestionReviewService.Write(external,fingerprint,manual);fixture.review.save(app,write);assertThat(fixture.review.get(app).items().getFirst().answer()).isEqualTo(manual);assertThat(jdbc.queryForObject("select count(*) from applicant_knowledge_revisions",Integer.class)).isEqualTo(before);noExecution();
 }
 @Test void explicitCorrectionPreservesTheOriginalTestimony(){
  var first=testimony("AWS","I used AWS in Moods.",ApplicantKnowledgeService.ExperienceContext.PERSONAL_PROJECT,true,null);
  var corrected=testimony("AWS","I used AWS in Moods and Whale Collector.",ApplicantKnowledgeService.ExperienceContext.PERSONAL_PROJECT,true,first.id());
  var knowledge=context.getBean(ApplicantKnowledgeService.class);assertThat(knowledge.history()).anyMatch(v->v.id().equals(first.id())&&v.originalLanguage().equals("I used AWS in Moods."));assertThat(knowledge.approvedFor("AWS")).anyMatch(v->v.id().equals(corrected.id())).noneMatch(v->v.id().equals(first.id()));mode="TESTIMONY";run("PROFESSIONAL");assertThat(calls.getFirst().evidence()).anyMatch(e->e.id().equals("KNOWLEDGE:"+corrected.id())).noneMatch(e->e.id().equals("KNOWLEDGE:"+first.id()));noExecution();
 }
 @Test void unconfirmedExperienceCannotBecomeReusableAndNoAiDoesNotBlockManualTestimony(){
  assertThatThrownBy(()->fixture.clarification.confirmTestimony(app,new ApplicantClarificationService.TestimonyInput(external,fingerprint,"AWS","I used AWS.",ApplicantKnowledgeService.ExperienceContext.PERSONAL_PROJECT,true,false,null))).isInstanceOf(com.chengukargbo.careeros.common.exception.BusinessValidationException.class);
  new TransactionTemplate(fixture.transactionManager).execute(tx->{fixture.observe(fixture.question(external,"Describe AWS experience. Do not use AI to write this response.",com.chengukargbo.careeros.questions.QuestionEnums.AnswerType.TEXT));return null;});fingerprint=fixture.current().getQuestionFingerprint();var fact=testimony("AWS","I used AWS in Moods.",ApplicantKnowledgeService.ExperienceContext.PERSONAL_PROJECT,false,null);assertThat(fact.disposition()).isEqualTo("APPROVED");var write=new QuestionReviewService.Write(external,fingerprint,"I used AWS in Moods.");fixture.review.save(app,write);fixture.review.approve(app,write);assertThat(calls).isEmpty();fixture.noExecution();
 }
 @Test void manualProfessionalDurationConflictNeedsCorrectionWithoutOverwritingTheAnswer(){
  var prepared=fixture.clarification.generalDraft(app,new ApplicantClarificationService.GeneralInput(external,fingerprint,"0",false));String manual="I have 3 years of professional experience with Azure/AWS.";
  assertThatThrownBy(()->fixture.clarification.confirm(app,new ApplicantClarificationService.Confirmation(external,fingerprint,prepared.knowledgeId(),manual,true))).isInstanceOf(com.chengukargbo.careeros.common.exception.BusinessValidationException.class).hasMessageContaining("duration");assertThat(calls).isEmpty();noExecution();
 }
 @Test void explicitLocalRecheckUsesSavedCriticWithoutRegenerationOrRewritingHistoricalRun(){
  mode="PARAPHRASE";var done=run("PROFESSIONAL");jdbc.update("update writing_intelligence_steps set provider_request_metadata_json=jsonb_set(provider_request_metadata_json::jsonb,'{state}',to_jsonb('REJECTED'::text))::text where application_id=? and invocation_id=? and purpose='CONTINUATION_COMPLETED'",app,done.id());
  String before=jdbc.queryForObject("select outcome_json from writing_intelligence_runs where application_id=? order by id desc limit 1",String.class,app);int count=calls.size();provider.unavailable=true;var rechecked=continuation.recheck(app,external,fingerprint);assertThat(rechecked.state()).isEqualTo("COMPLETED");assertThat(rechecked.result().message()).contains("without a new AI request");assertThat(calls).hasSize(count);assertThat(jdbc.queryForObject("select outcome_json from writing_intelligence_runs where application_id=? order by id desc limit 1",String.class,app)).isEqualTo(before);assertThat(jdbc.queryForObject("select count(*) from writing_intelligence_steps where application_id=? and purpose='LOCAL_RECHECK_ACCEPTED'",Integer.class,app)).isEqualTo(1);noExecution();
 }

 @Test void localRecheckRejectsChangedEvidenceWithoutAProviderCall(){
  mode="PARAPHRASE";var done=run("PROFESSIONAL");jdbc.update("update writing_intelligence_steps set provider_request_metadata_json=jsonb_set(provider_request_metadata_json::jsonb,'{state}',to_jsonb('REJECTED'::text))::text where application_id=? and invocation_id=? and purpose='CONTINUATION_COMPLETED'",app,done.id());int count=calls.size();testimony("AWS","I used AWS in Moods.",ApplicantKnowledgeService.ExperienceContext.PERSONAL_PROJECT,false,null);
  assertThatThrownBy(()->continuation.recheck(app,external,fingerprint)).isInstanceOfSatisfying(Failure.class,e->assertThat(e.code()).isEqualTo("WRITING_CONTEXT_CHANGED"));assertThat(calls).hasSize(count);noExecution();
 }

 @Test void bootcampTestimonyWithAnExtendedTopicReachesTheEditor(){
  var fact=testimony("AWS experience","0 professional experience, but I used AWS in my Boot Camp training and have lots of experience with similar storage software",ApplicantKnowledgeService.ExperienceContext.BOOTCAMP_PROJECT,true,null);
  mode="TESTIMONY";
  var done=run("PROFESSIONAL");
  var brief=FactFirstAnswer.prepare(calls.getFirst());
  assertThat(brief.required().getFirst().quote()).contains("0 years","Azure/AWS");
  assertThat(brief.supporting().getFirst().evidenceId()).isEqualTo("KNOWLEDGE:"+fact.id());
  assertThat(brief.supporting().getFirst().classification()).isEqualTo("APPLICANT_CONFIRMED_BOOTCAMP_PROJECT");
  assertThat(done.result().text()).contains("I used AWS in my Boot Camp training");
  noExecution();
 }

 @Test void savedRejectedLabelCanBeCorrectedWithoutInferenceOrApproval(){
  mode="LABEL";
  var done=run("PROFESSIONAL");
  assertThat(done.state()).isEqualTo("REJECTED");
  assertThat(done.result().text()).isEmpty();
  assertThat(done.draftReview().text()).contains("Azure or AWS");
  assertThat(done.draftReview().correction()).contains("Azure/AWS");
  int count=calls.size();
  var corrected=continuation.recheck(app,external,fingerprint,done.id());
  assertThat(corrected.result().text()).isEqualTo(done.draftReview().correction());
  assertThat(calls).hasSize(count);
  assertThat(jdbc.queryForObject("select count(*) from writing_intelligence_steps where invocation_id=? and purpose='VERIFICATION_REJECTED'",Integer.class,done.id())).isEqualTo(1);
  noExecution();
 }

 @Test void newTestimonyMakesACompletedDraftStaleWithoutChangingItsSnapshot(){
  mode="PARAPHRASE";
  var done=run("PROFESSIONAL");
  var original=calls.getFirst();
  testimony("Amazon Web Services experience","I used AWS in my training.",ApplicantKnowledgeService.ExperienceContext.BOOTCAMP_PROJECT,true,null);
  var stale=continuation.get(app,external,fingerprint);
  assertThat(stale.id()).isEqualTo(done.id());
  assertThat(stale.staleEvidence()).isTrue();
  assertThat(stale.draftReview().text()).isEqualTo(done.result().text());
  assertThat(original.evidence()).noneMatch(e->e.text().contains("I used AWS in my training."));
  assertThat(calls).hasSize(2);
  noExecution();
 }

 @Test void confirmedExactTopicCicdTestimonyReachesProfessionalEditorAndParaphrasePasses(){
  new TransactionTemplate(fixture.transactionManager).execute(tx->{fixture.observe(fixture.contextualDurationField("LEVER","CI/CD"));return null;});
  fingerprint=fixture.current().getQuestionFingerprint();
  var fact=testimony("CI/CD","I have experience with this in personal projects.",ApplicantKnowledgeService.ExperienceContext.UNSPECIFIED_EXPERIENCE,true,null);
  mode="CICD";
  var done=runExperience();
  assertThat(done.state()).isEqualTo("COMPLETED");
  assertThat(done.result().text()).contains("no professional experience with CI/CD tools","personal software projects");
  assertThat(FactFirstAnswer.prepare(calls.getFirst()).supporting()).anyMatch(item->item.evidenceId().equals("KNOWLEDGE:"+fact.id()));
  assertThat(calls).hasSize(2);
  noExecution();
 }
 @Test void changedNodeCriticRetainsUniqueFindingAndOnlyProposesTheDeletion(){
  new TransactionTemplate(fixture.transactionManager).execute(tx->{fixture.observe(fixture.contextualDurationField("LEVER","Node.js"));return null;});
  fingerprint=fixture.current().getQuestionFingerprint();
  testimony("Node.js","I have built several applications using Node.js.",ApplicantKnowledgeService.ExperienceContext.UNSPECIFIED_EXPERIENCE,true,null);
  mode="NODE";
  var done=runExperience();
  assertThat(done.state()).as("%s %s",done.message(),jdbc.queryForList(
      "select purpose,outcome from writing_intelligence_steps where application_id=? order by id",app)).isEqualTo("REJECTED");
  assertThat(done.result().text()).isEmpty();
  assertThat(done.draftReview().correction()).isNull();
  assertThat(done.draftReview().issues()).anyMatch(issue->issue.contains("reviewer changed"));
  var finding=done.draftReview().findings().getFirst();
  assertThat(done.draftReview().text().substring(finding.start(),finding.end())).isEqualTo(finding.quote());
  assertThat(finding.locallyProposed()).isTrue();
  assertThat(finding.suggestion()).isEqualTo("I have 0 years of professional experience with Node.js. I have built several applications using Node.js.");
  noExecution();
 }
 @Test void changedPersistedAnswerVersionKeepsCheckedWritingSeparate(){
  var done=run("PROFESSIONAL");
  assertThat(done.result().generated()).isTrue();
  assertThat(done.targetChanged()).isFalse();
  var write=new QuestionReviewService.Write(external,fingerprint,"I have 0 years of professional experience with Azure/AWS.");
  fixture.review.save(app,write);
  var afterEdit=continuation.get(app,external,fingerprint);
  assertThat(afterEdit.id()).isEqualTo(done.id());
  assertThat(afterEdit.targetChanged()).isTrue();
  fixture.review.approve(app,write);
  assertThat(continuation.get(app,external,fingerprint).targetChanged()).isTrue();
  assertThat(fixture.review.get(app).items().getFirst().answer()).isEqualTo(write.answer());
  fixture.noExecution();
 }
 @ParameterizedTest @ValueSource(strings={"PIPELINE_USE","PIPELINE_BUILD"})
 void commaContinuationReachesTheCriticAndPreservesPipelineUseScope(String scenario){
  new TransactionTemplate(fixture.transactionManager).execute(tx->{fixture.observe(fixture.contextualDurationField("LEVER","CI/CD"));return null;});
  fingerprint=fixture.current().getQuestionFingerprint();
  String projectUse="I have used CI/CD pipeline in personal projects.";
  var fact=testimony("CI/CD pipeline","I have 0 years of professional experience with CI/CD pipeline. "+projectUse,
      ApplicantKnowledgeService.ExperienceContext.UNSPECIFIED_EXPERIENCE,false,null);
  testimony("CI/CD","I have used CI/CD pipeline in personal projects.",
      ApplicantKnowledgeService.ExperienceContext.UNSPECIFIED_EXPERIENCE,false,null);
  mode=scenario;
  var done=runExperience();
  assertThat(calls).anyMatch(request->request.capability()==Capability.WRITING_CRITIC);
  var supporting=FactFirstAnswer.prepare(calls.getFirst()).supporting();
  assertThat(supporting).noneMatch(item->item.quote().contains("0 years of professional experience"));
  assertThat(supporting).filteredOn(item->item.quote().equals(projectUse)).singleElement()
      .satisfies(item->assertThat(item.classification()).isEqualTo("APPLICANT_CONFIRMED_UNSPECIFIED_EXPERIENCE"));
  assertThat(calls.getFirst().evidence()).anyMatch(item->item.id().equals("KNOWLEDGE:"+fact.id()));
  assertThat(done.state()).isEqualTo(scenario.equals("PIPELINE_BUILD")?"REJECTED":"COMPLETED");
  noExecution();
 }

 @ParameterizedTest @ValueSource(strings={"DOCKER_CONTRIBUTION","DOCKER_UNSUPPORTED"})
 void professionalDockerUsesConfirmedContributionsAndChecksDeploymentClaims(String scenario){
  new TransactionTemplate(fixture.transactionManager).execute(tx->{fixture.observe(fixture.contextualDurationField("LEVER","Docker"));return null;});
  fingerprint=fixture.current().getQuestionFingerprint();
  testimony("Docker","I have used Docker in a personal project.",ApplicantKnowledgeService.ExperienceContext.PERSONAL_PROJECT,false,null);
  var contribution=testimony("Docker / Docker Compose","I used Docker Compose to run a PostgreSQL 17 container for CareerOS.",
      ApplicantKnowledgeService.ExperienceContext.PERSONAL_PROJECT,false,null);
  mode=scenario;
  var done=runExperience();
  var brief=FactFirstAnswer.prepare(calls.getFirst());
  assertThat(brief.supporting().getFirst().evidenceId()).isEqualTo("KNOWLEDGE:"+contribution.id());
  assertThat(brief.supporting().getFirst().classification()).isEqualTo("APPLICANT_CONFIRMED_PERSONAL_PROJECT");
  assertThat(brief.factualAnswer()).isEqualTo("0 years of professional experience with Docker.");
  assertThat(FactFirstAnswer.editorInstructions(calls.getFirst())).contains("Omit even documented deployment status");
  assertThat(calls).anyMatch(request->request.capability()==Capability.WRITING_CRITIC);
  if(scenario.equals("DOCKER_CONTRIBUTION")){
   assertThat(done.state()).isEqualTo("COMPLETED");
   assertThat(done.result().text()).contains("Docker Compose to run a PostgreSQL 17 container").doesNotContain("deployed");
   assertThat(calls).hasSize(2);
  }else{
   assertThat(done.state()).isEqualTo("REJECTED");
   assertThat(done.result().text()).isEmpty();
  }
  noExecution();
 }
 @Test void professionalDockerWithGenericTestimonyKeepsDeploymentAdviceOptional(){
  new TransactionTemplate(fixture.transactionManager).execute(tx->{fixture.observe(fixture.contextualDurationField("LEVER","Docker"));return null;});
  fingerprint=fixture.current().getQuestionFingerprint();
  var fact=testimony("Docker","I used Docker in my personal CareerOS project. I have not deployed CareerOS.",
      ApplicantKnowledgeService.ExperienceContext.PERSONAL_PROJECT,false,null);
  String opening="0 years of professional experience with Docker.";
  String usage="I used Docker in my personal CareerOS project.";
  doAnswer(call->{
   Request request=call.getArgument(0);
   calls.add(request);
   boolean critic=request.capability()==Capability.WRITING_CRITIC;
   var brief=FactFirstAnswer.prepare(request);
   assertThat(brief.supporting()).noneMatch(item->item.quote().contains("PostgreSQL")||item.quote().contains("Docker Compose"));
   if(critic)assertThat(FactFirstAnswer.reviewInstructions(request)).contains("do not recommend a revision solely for a prose preference");
   return new Result(opening+" "+usage,"Controlled generic Docker",
       List.of("CLARIFIED:DURATION","KNOWLEDGE:"+fact.id()),
       List.of(new Claim(opening,"CLARIFIED:DURATION",opening),new Claim(usage,"KNOWLEDGE:"+fact.id(),usage)),
       List.of(),false,null,critic?new QualityReview(true,true,
           "Mention deployment only if the employer asks.",true,"INCLUDED",List.of("KNOWLEDGE:"+fact.id())):null);
  }).when(provider).generate(any());
  var done=runExperience();
  assertThat(done.state()).isEqualTo("COMPLETED");
  assertThat(done.result().text()).isEqualTo(opening+" "+usage);
  assertThat(calls).hasSize(2);
  noExecution();
 }
 @Test void confirmedMicroservicesTestimonyIsIdempotentAndKeepsItsScope(){
  new TransactionTemplate(fixture.transactionManager).execute(tx->{fixture.observe(fixture.contextualDurationField("LEVER","Microservices"));return null;});
  fingerprint=fixture.current().getQuestionFingerprint();
  String topic="Microservices architecture / Modular backend development";
  String statement="I've worked with concepts related to microservices in personal projects. I built RESTful APIs and modular backends. I have not established independent deployment.";
  var first=testimony(topic,statement,ApplicantKnowledgeService.ExperienceContext.UNSPECIFIED_EXPERIENCE,true,null);
  assertThat(testimony(topic,statement,ApplicantKnowledgeService.ExperienceContext.UNSPECIFIED_EXPERIENCE,true,null).id()).isEqualTo(first.id());
  var restored=fixture.clarification.get(app,external,fingerprint).handling().savedTestimony();
  assertThat(restored).singleElement().satisfies(record->{
   assertThat(record.statement()).isEqualTo(statement);
   assertThat(record.reusable()).isTrue();
  });
  mode="TESTIMONY";
  runExperience();
  assertThat(FactFirstAnswer.prepare(calls.getFirst()).supporting()).singleElement().satisfies(fact->{
   assertThat(fact.quote()).isEqualTo(statement);
   assertThat(fact.evidenceId()).isEqualTo("KNOWLEDGE:"+first.id());
  });
  assertThat(FactFirstAnswer.selection(calls.getFirst()).facts().getFirst().relevance().kind()).isEqualTo("RELATED");
  noExecution();
 }
 @Test void lowercaseMicroservicesOpeningReachesBoundedProfessionalRevision(){
  new TransactionTemplate(fixture.transactionManager).execute(tx->{fixture.observe(fixture.contextualDurationField("LEVER","Microservices"));return null;});
  fingerprint=fixture.current().getQuestionFingerprint();
  var fact=testimony("Microservices architecture / Modular backend development",
      "I have experience related to microservices through developing RESTful APIs in personal projects. I have not established independently deployable services.",
      ApplicantKnowledgeService.ExperienceContext.UNSPECIFIED_EXPERIENCE,false,null);
  String opening="I have 0 years of professional experience with microservices.";
  String contribution="I developed RESTful APIs in personal projects.";
  doAnswer(call->{
   Request request=call.getArgument(0);
   calls.add(request);
   String id="KNOWLEDGE:"+fact.id();
   boolean critic=request.capability()==Capability.WRITING_CRITIC;
   String text=critic?request.priorDraft():calls.size()==1?opening:opening+" "+contribution;
   boolean complete=text.contains(contribution);
   var claims=new ArrayList<Claim>();
   claims.add(new Claim(opening,"CLARIFIED:DURATION","0 years of professional experience with Microservices."));
   if(complete)claims.add(new Claim(contribution,id,fact.originalLanguage()));
   return new Result(text,"Fixture",complete?List.of("CLARIFIED:DURATION",id):List.of("CLARIFIED:DURATION"),
       claims,List.of(),critic&&!complete,null,critic?new QualityReview(true,complete,"",true,
           complete?"INCLUDED":"MISSING_CONTEXT",List.of(id)):null);
  }).when(provider).generate(any());
  var done=runExperience();
  assertThat(done.state()).isEqualTo("COMPLETED");
  assertThat(done.result().text()).isEqualTo(opening+" "+contribution);
  assertThat(calls).hasSize(4);
  assertThat(FactFirstAnswer.prepare(calls.getFirst()).supporting()).anyMatch(item->item.evidenceId().equals("KNOWLEDGE:"+fact.id()));
  noExecution();
 }
}

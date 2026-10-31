package com.chengukargbo.careeros.preparation;

import static org.assertj.core.api.Assertions.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import com.chengukargbo.careeros.questions.*;
import com.chengukargbo.careeros.questions.QuestionEnums.*;
import com.chengukargbo.careeros.preparation.ObservationDtos.*;

@SpringBootTest @Transactional
class ApplicantFactResolutionPostgresTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired FormObservationService observations;
    @Autowired ApplicantFactResolutionService facts;
    @Autowired AtsPreparationPlanService plans;
    @Autowired QuestionReviewService review;
    @Autowired QuestionQueueService queue;
    @Autowired ApplicationPreparationWorkflowService workflow;
    @Autowired com.chengukargbo.careeros.humanreview.HumanReviewService tasks;
    @Autowired jakarta.persistence.EntityManager entities;
    @Autowired com.chengukargbo.careeros.answers.ApprovedAnswerService approvedAnswers;
    Long app,target,session;
    @BeforeEach void fixture(){
        assertThat(jdbc.queryForObject("select current_database()",String.class)).startsWith("career_os_dry_run_");
        jdbc.update("insert into applicant_profiles(profile_key,first_name,last_name,email,phone,city,state_region,country,verified,last_verified_at) values('PRIMARY','Synthetic','Applicant','fixture194@example.invalid','+1 202 555 0100','Reading','PA','United States',true,now()) on conflict(profile_key) do update set first_name='Synthetic',last_name='Applicant',email='fixture194@example.invalid',phone='+1 202 555 0100',city='Reading',state_region='PA',country='United States',verified=true,last_verified_at=now()");
        Long company=jdbc.queryForObject("insert into companies(name) values(?) returning id",Long.class,"Synthetic 194 "+UUID.randomUUID());
        Long job=jdbc.queryForObject("insert into job_opportunities(company_id,position_title,remote_type,salary_currency,priority,application_url,job_description,created_at,updated_at) values(?,'Synthetic Engineer','REMOTE','USD',3,'https://jobs.lever.co/fixture194/job/apply','Responsibilities: Build accessible remote software. Qualifications: Verified engineering experience.',now(),now()) returning id",Long.class,company);
        app=jdbc.queryForObject("insert into applications(job_opportunity_id,status,cover_letter_needed,created_at,updated_at) values(?,'SAVED',false,now(),now()) returning id",Long.class,job);
        target=jdbc.queryForObject("insert into application_form_targets(application_id,normalized_form_url,external_form_key,identity_source,last_confirmed_at,created_at,updated_at) values(?,'https://jobs.lever.co/fixture194/job/apply','fixture194','ADAPTER',now(),now(),now()) returning id",Long.class,app);
        session=jdbc.queryForObject("insert into application_preparation_sessions(application_id,form_target_id,state,started_at,last_progress_at,created_at,updated_at) values(?,?,'WAITING_FOR_USER',now(),now(),now(),now()) returning id",Long.class,app,target);
    }
    QuestionInput field(String id,String text,int order){return new QuestionInput(id,text,AnswerType.TEXT,true,"application",order,List.of());}
    void observe(List<QuestionInput> fields){var snapshot=observations.reconcile(app,entities.find(ApplicationPreparationSession.class,session),new SnapshotInput(null,fields));jdbc.update("update application_preparation_sessions set checkpoint_snapshot_hash=? where id=?",snapshot.fingerprint(),session);entities.flush();entities.clear();}
    @ParameterizedTest @ValueSource(strings={"LEVER","ASHBY","GREENHOUSE","GENERIC_HTML","FUTURE_PROVIDER"})
    void sameProfileAuthorityAndMachineProvenanceAcrossProviders(String provider){
        String email=provider.equals("ASHBY")?"_systemfield_email":provider.equals("LEVER")?"name:email":"id:email";
        String phone=provider.equals("LEVER")?"name:phone":"id:phone";
        observe(List.of(field(email,provider.equals("LEVER")?email:"Contact Email",0),field(phone,provider.equals("LEVER")?phone:"Mobile Phone",1),field("reference","Reference email",2),field("motivation","Why this company?",3)));
        assertThat(plans.get(app).items().stream().filter(i->i.canonicalKey()!=null&&Set.of("email","phone").contains(i.canonicalKey())).toList()).hasSize(2).allSatisfy(i->assertThat(i.status()).isEqualTo(AtsPreparationPlanDtos.ItemStatus.READY));
        assertThat(review.get(app).items()).extracting(QuestionReviewService.Item::externalId).containsExactly("reference","motivation");
        assertThat(queue.all(app)).hasSize(2).allSatisfy(q->{assertThat(q.status()).isNotEqualTo(Status.APPROVED);assertThat(q.approvedAnswer()).isNull();assertThat(q.readiness()).isEqualTo(EffectiveReadiness.READY);});
        assertThat(jdbc.queryForObject("select count(*) from observed_question_mapping_history h join observed_question_mappings m on m.id=h.mapping_id where m.form_target_id=? and h.mapping_source='ADAPTER' and not h.user_confirmed",Integer.class,target)).isEqualTo(2);
        facts.reconcile(app);facts.reconcile(app);assertThat(queue.all(app)).hasSize(2);assertNoExecution();
    }
    @Test void metadataPersistsWithoutRewritingPreviousObservations(){
        observe(List.of(field("id:opaque","id:opaque",0)));String original=jdbc.queryForObject("select md5(to_jsonb(q)::text) from observed_questions q where snapshot_id=(select min(id) from form_observation_snapshots where form_target_id=?)",String.class,target);
        observe(List.of(new QuestionInput("id:opaque","id:opaque",AnswerType.TEXT,true,"application",0,List.of(),null,null,new ApplicantFieldEvidence(null,"opaque","opaque","email","email"))));
        assertThat(facts.get(app)).singleElement().satisfies(f->assertThat(f.canonicalKey()).isEqualTo("email"));
        assertThat(observations.latestQuestions(app).getFirst().fieldEvidence().autocomplete()).isEqualTo("email");
        assertThat(jdbc.queryForObject("select md5(to_jsonb(q)::text) from observed_questions q where snapshot_id=(select min(id) from form_observation_snapshots where form_target_id=?)",String.class,target)).isEqualTo(original);
    }
    @Test void currentProfileChangesFutureValuesWithoutChangingFrozenObservationOrManualHistory(){
        observe(List.of(field("name:phone","name:phone",0)));var first=facts.get(app).getFirst().verifiedValue();
        jdbc.update("update applicant_profiles set phone='+1 202 555 0111',last_verified_at=now() where profile_key='PRIMARY'");entities.clear();
        assertThat(facts.get(app).getFirst().verifiedValue()).isEqualTo("+1 202 555 0111");assertThat(first).isEqualTo("+1 202 555 0100");
        jdbc.update("update applicant_profiles set phone=null where profile_key='PRIMARY'");entities.clear();assertThat(facts.get(app).getFirst().requiresHumanConfirmation()).isTrue();assertThat(review.get(app).unresolved()).isEqualTo(1);assertNoExecution();
    }
    @Test void previouslyUnresolvedQuestionIsReconciledWithoutDuplicateOrManualApproval(){
        observe(List.of(field("name:phone","name:phone",0),field("decision","Describe your relevant experience",1)));
        Long id=queue.all(app).getFirst().id();
        jdbc.update("insert into application_human_review_tasks(application_id,preparation_session_id,category,compact_status,explanation,state,external_control_id,created_at,updated_at) values(?,?,'REVIEW_GENERATED_WRITTEN_RESPONSE','QUESTION','Telephone requested','PENDING','name:phone',now(),now())",app,session);
        tasks.reconcileQueue(app);entities.flush();
        assertThat(jdbc.queryForObject("select state from application_human_review_tasks where application_id=? and external_control_id='name:phone'",String.class,app)).isEqualTo("RESOLVED");
        assertThat(jdbc.queryForObject("select count(*) from human_intervention_events e join application_human_review_tasks t on t.id=e.human_review_task_id where t.application_id=? and e.event_type='SYSTEM_FACT_RESOLVED'",Integer.class,app)).isEqualTo(1);
        Long taskId=jdbc.queryForObject("select id from application_human_review_tasks where application_id=? and external_control_id='name:phone'",Long.class,app);
        assertThat(tasks.currentFactResolution(app,taskId,plans.get(app).snapshotFingerprint())).isTrue();assertThat(tasks.currentFactResolution(app,taskId,"stale")).isFalse();
        assertThat(queue.all(app)).singleElement().satisfies(q->{assertThat(q.id()).isEqualTo(id);assertThat(q.approvedAnswer()).isNull();});
        assertThat(review.get(app).items()).extracting(QuestionReviewService.Item::externalId).containsExactly("decision");assertNoExecution();
    }
    @Test void aNewObservationRebindsOnlyUnansweredExactFactsAndPreservesAuthoredAnswers(){
        observe(List.of(field("name:phone","name:phone",0),field("other","Why this company?",1)));
        Long id=queue.all(app).getFirst().id();
        observe(List.of(field("name:phone","Mobile phone",0),field("other","Why this company?",1)));
        assertThat(queue.all(app)).singleElement().satisfies(q->{assertThat(q.id()).isEqualTo(id);assertThat(q.questionText()).isEqualTo("Mobile phone");assertThat(q.approvedAnswer()).isNull();});
        assertThat(review.get(app).items()).extracting(QuestionReviewService.Item::externalId).containsExactly("other");
        queue.answer(id,"+1 202 555 0199");queue.approve(id);
        observe(List.of(field("name:phone","Phone number",0),field("other","Why this company?",1)));
        assertThat(queue.all(app).getFirst().approvedAnswer()).isEqualTo("+1 202 555 0199");assertThat(review.get(app).items()).anyMatch(q->q.externalId().equals("name:phone")&&q.state().equals("CHANGED"));assertNoExecution();
    }
    @Test void aKnownCountryUsesExactlyOneObservedProviderOption(){
        jdbc.update("update applicant_profiles set country='United States' where profile_key='PRIMARY'");entities.clear();
        observe(List.of(new QuestionInput("country","Country",AnswerType.SINGLE_SELECT,true,"application",0,List.of(new OptionInput("us","US","United States",0),new OptionInput("ca","CA","Canada",1)),null,null,new ApplicantFieldEvidence("Country","country","country","select","country-name"))));
        assertThat(plans.get(app).items()).singleElement().satisfies(i->{assertThat(i.status()).isEqualTo(AtsPreparationPlanDtos.ItemStatus.READY);assertThat(i.safeValue()).contains("us","US");});assertThat(review.get(app).unresolved()).isZero();assertNoExecution();
    }
    @Test void anExistingApprovedNumberResolvesItsExactExperienceQuestionWithoutAnotherApproval(){
        String wording="How many years of fixture React experience do you have?";
        var answer=approvedAnswers.create(new com.chengukargbo.careeros.answers.dto.ApprovedAnswerRequest("fixture_react_years",wording,com.chengukargbo.careeros.answers.AnswerType.NUMBER,null,null,new java.math.BigDecimal("4"),com.chengukargbo.careeros.answers.AnswerClassification.VERIFIED_REUSABLE,true,com.chengukargbo.careeros.answers.AnswerSource.MANUAL,null,null));approvedAnswers.approve(answer.id());
        observe(List.of(new QuestionInput("id:experience",wording,AnswerType.NUMBER,true,"application",0,List.of(),null,null,new ApplicantFieldEvidence(wording,"experience","experience","number",null))));
        assertThat(plans.get(app).items()).singleElement().satisfies(i->{assertThat(i.status()).isEqualTo(AtsPreparationPlanDtos.ItemStatus.READY);assertThat(i.authoritySource()).isEqualTo("APPROVED_ANSWER");assertThat(new java.math.BigDecimal(i.safeValue())).isEqualByComparingTo("4");});assertThat(review.get(app).unresolved()).isZero();assertThat(queue.all(app).getFirst().approvedAnswer()).isNull();
        observe(List.of(new QuestionInput("id:experience","How many years of fixture Python experience do you have?",AnswerType.NUMBER,true,"application",0,List.of())));
        assertThat(plans.get(app).items().getFirst().status()).isNotEqualTo(AtsPreparationPlanDtos.ItemStatus.READY);assertThat(review.get(app).unresolved()).isEqualTo(1);
        var current=review.get(app).items().getFirst();var write=new QuestionReviewService.Write(current.externalId(),current.fingerprint(),"9");review.save(app,write);review.approve(app,write);
        assertThat(queue.all(app).getFirst().canonicalQuestionKey()).isNull();assertThat(queue.reusableObserved(app,"id:experience")).isFalse();assertThat(plans.get(app).items().getFirst().canonicalKey()).isNull();assertThat(approvedAnswers.findAll().stream().filter(a->a.id().equals(answer.id())).findFirst().orElseThrow().resolvedNumberValue()).isEqualByComparingTo("4");assertNoExecution();
    }
    @Test void publicReinspectionPreservesApprovedAnswersUntilMeaningActuallyChanges(){
        observe(List.of(field("motivation","Why this company?",0),field("id:location-input","id:location-input",1)));
        var item=review.get(app).items().getFirst();var write=new QuestionReviewService.Write(item.externalId(),item.fingerprint(),"My exact employer-specific answer");review.save(app,write);review.approve(app,write);
        var expected=observations.reinspectionContext(app);
        var input=new SnapshotInput(new FormIdentityInput(expected.url(),null,null),List.of(field("motivation","Why this company?",0),new QuestionInput("id:location-input","Current location",AnswerType.TEXT,true,"application",1,List.of(),null,null,new ApplicantFieldEvidence("Current location","location","location-input","text",null,null,null,null,"PLAIN"))));
        observations.saveReinspection(app,expected,input);entities.flush();entities.clear();
        assertThat(review.get(app).items()).singleElement().satisfies(q->{assertThat(q.state()).isEqualTo("APPROVED");assertThat(q.answer()).isEqualTo("My exact employer-specific answer");});
        assertThat(facts.get(app)).anySatisfy(f->{assertThat(f.canonicalKey()).isEqualTo("city_state");assertThat(f.verifiedValue()).isEqualTo("Reading, Pennsylvania");assertThat(f.components()).hasSize(3);});
        assertThat(queue.all(app)).hasSize(2);assertThatThrownBy(()->observations.saveReinspection(app,expected,input)).hasMessageContaining("changed during refresh");
        var current=observations.reinspectionContext(app);observations.saveReinspection(app,current,new SnapshotInput(new FormIdentityInput(current.url(),null,null),List.of(field("motivation","Why this different position?",0),input.questions().get(1))));
        assertThat(review.get(app).items()).anyMatch(q->q.externalId().equals("motivation")&&!q.state().equals("APPROVED"));
        assertThat(jdbc.queryForObject("select count(*) from application_question_answer_history where application_id=? and answer_text='My exact employer-specific answer' and answer_status='APPROVED'",Integer.class,app)).isPositive();assertNoExecution();
    }
    @Test void structuredAutocompleteCannotBecomeReadyFromTypedProfileText(){
        observe(List.of(new QuestionInput("id:location-input","Current location",AnswerType.TEXT,true,"application",0,List.of(),null,null,new ApplicantFieldEvidence("Current location","location","location-input","text",null,null,null,null,"AUTOCOMPLETE"))));
        assertThat(plans.get(app).items().getFirst().status()).isEqualTo(AtsPreparationPlanDtos.ItemStatus.UNSUPPORTED);assertThat(review.get(app).items()).isEmpty();assertThat(review.get(app).automaticallyResolved()).isEqualTo(1);
        assertThat(facts.get(app).getFirst().requiresHumanConfirmation()).isTrue();
        assertThat(facts.referenceValue(facts.currentQuestion(app,"id:location-input").orElseThrow())).isEqualTo("Reading, Pennsylvania");
        assertThat(workflow.get(app).humanRequests()).isEmpty();
        assertThat(workflow.get(app).state()).isEqualTo(PreparationWorkflowDtos.WorkflowState.BLOCKED_UNSUPPORTED);
        assertThat(workflow.get(app).blockers()).singleElement().asString().contains("already has your answer","Browser assistance");assertNoExecution();
    }
    @ParameterizedTest @ValueSource(strings={"ASHBY","LEVER","GREENHOUSE","GENERIC_HTML"})
    void knownStructuredAnswerIsNotANewQuestionAcrossProviders(String provider){
        // The provider identity is deliberately not part of answer-collection policy.
        String locationId=provider.equals("ASHBY")?"_systemfield_location":provider.equals("LEVER")?"id:location-input":"location";
        observe(List.of(new QuestionInput(locationId,"Current location",AnswerType.TEXT,true,"application",0,List.of(),null,null,new ApplicantFieldEvidence("Current location","location",locationId,"text",null,null,null,null,"AUTOCOMPLETE")),field("motivation","Why this company?",1)));
        jdbc.update("insert into application_human_review_tasks(application_id,preparation_session_id,category,compact_status,explanation,state,external_control_id,created_at,updated_at) values(?,?,'REVIEW_GENERATED_WRITTEN_RESPONSE','QUESTION','Current location','PENDING',?,now(),now())",app,session,locationId);
        tasks.reconcileQueue(app);entities.flush();
        assertThat(jdbc.queryForObject("select state from application_human_review_tasks where application_id=? and external_control_id=?",String.class,app,locationId)).isEqualTo("RESOLVED");
        assertThat(jdbc.queryForObject("select e.safe_metadata_json->>'browserControlStillRequiresAssistance' from human_intervention_events e join application_human_review_tasks t on t.id=e.human_review_task_id where t.application_id=? and t.external_control_id=? and e.event_type='SYSTEM_FACT_RESOLVED'",String.class,app,locationId)).isEqualTo("true");
        assertThat(review.get(app).items()).extracting(QuestionReviewService.Item::externalId).containsExactly("motivation");
        assertThat(workflow.get(app).humanRequests()).extracting(PreparationWorkflowDtos.HumanRequest::requirementId).containsExactly("motivation");
        assertThat(workflow.get(app).state()).isEqualTo(PreparationWorkflowDtos.WorkflowState.WAITING_FOR_USER_INPUT);
        assertThat(plans.get(app).items().getFirst().status()).isEqualTo(AtsPreparationPlanDtos.ItemStatus.UNSUPPORTED);
        assertNoExecution();
    }
    @Test void missingStructuredFactStillNeedsAnAnswer(){
        jdbc.update("update applicant_profiles set city=null where profile_key='PRIMARY'");
        observe(List.of(new QuestionInput("location","Current location",AnswerType.TEXT,true,"application",0,List.of(),null,null,new ApplicantFieldEvidence("Current location","location","location","text",null,null,null,null,"AUTOCOMPLETE"))));
        assertThat(facts.knownAnswerAwaitingControl(app,"location")).isFalse();
        assertThat(review.get(app).unresolved()).isEqualTo(1);assertNoExecution();
    }
    @Test void explicitStructuredAnswerDraftIsNeverSilentlyReplaced(){
        observe(List.of(new QuestionInput("location","Current location",AnswerType.TEXT,true,"application",0,List.of(),null,null,new ApplicantFieldEvidence("Current location","location","location","text",null,null,null,null,"AUTOCOMPLETE"))));
        var q=facts.currentQuestion(app,"location").orElseThrow();
        var row=queue.reconcileObserved(app,q,null,Classification.CONTEXTUAL,false);
        queue.answer(row.id(),"My different current location",q.getQuestionFingerprint());
        assertThat(facts.knownAnswerAwaitingControl(app,"location")).isFalse();
        assertThat(review.get(app).items()).singleElement().satisfies(item->assertThat(item.answer()).isEqualTo("My different current location"));
        assertNoExecution();
    }
    @Test void exactNativeLocationOptionCanBeReadyWithoutClaimingAutocompleteSupport(){
        observe(List.of(new QuestionInput("location","City, State",AnswerType.SINGLE_SELECT,true,"application",0,List.of(new OptionInput("reading","r","Reading, Pennsylvania",0)),null,null,new ApplicantFieldEvidence("City, State","location","location","select",null,null,null,null,"NATIVE_SELECT"))));
        assertThat(plans.get(app).items().getFirst().status()).isEqualTo(AtsPreparationPlanDtos.ItemStatus.READY);assertThat(plans.get(app).items().getFirst().safeValue()).contains("reading");assertNoExecution();
    }
    @Test void headedRegisteredAdaptersAndCareerOSWorkspaceUsePersistedFacts()throws Exception{
        var fixtureController=new FixtureObservationController();
        var mvc=org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(new QuestionReviewController(review),fixtureController).build();
        record Call(String method,String uri,byte[] body,java.util.concurrent.CompletableFuture<org.springframework.mock.web.MockHttpServletResponse> response){}
        var calls=new java.util.concurrent.LinkedBlockingQueue<Call>();
        var server=com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/",exchange->{try{var result=new java.util.concurrent.CompletableFuture<org.springframework.mock.web.MockHttpServletResponse>();calls.put(new Call(exchange.getRequestMethod(),exchange.getRequestURI().toString(),exchange.getRequestBody().readAllBytes(),result));var response=result.get(40,java.util.concurrent.TimeUnit.SECONDS);byte[] body=response.getContentAsByteArray();exchange.getResponseHeaders().set("Content-Type","application/json");exchange.sendResponseHeaders(response.getStatus(),body.length);exchange.getResponseBody().write(body);}catch(Exception failure){exchange.sendResponseHeaders(500,-1);}finally{exchange.close();}});server.start();
        var root=java.nio.file.Path.of(System.getProperty("user.dir")).toAbsolutePath().getParent();
        var process=new ProcessBuilder(System.getenv("CAREEROS_WORKER_NODE"),root.resolve("scripts/applicant-facts-journey.mjs").toString(),"http://127.0.0.1:"+server.getAddress().getPort(),app.toString()).redirectErrorStream(true).redirectOutput(java.nio.file.Path.of("/private/tmp/careeros-194-headed.log").toFile()).start();
        try{long end=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(150);while(process.isAlive()&&System.nanoTime()<end){var call=calls.poll(100,java.util.concurrent.TimeUnit.MILLISECONDS);if(call!=null)try{call.response().complete(mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request(org.springframework.http.HttpMethod.valueOf(call.method()),call.uri()).contentType("application/json").content(call.body())).andReturn().getResponse());}catch(Exception failure){call.response().completeExceptionally(failure);}}
            assertThat(process.waitFor(1,java.util.concurrent.TimeUnit.SECONDS)).isTrue();assertThat(process.exitValue()).as(java.nio.file.Files.readString(java.nio.file.Path.of("/private/tmp/careeros-194-headed.log"))).isZero();assertNoExecution();
        }finally{process.destroyForcibly();server.stop(0);}
    }
    @org.springframework.web.bind.annotation.RestController
    class FixtureObservationController {
        @org.springframework.web.bind.annotation.PostMapping("/fixture/{id}/observation")
        public AtsPreparationPlanDtos.Response record(@org.springframework.web.bind.annotation.PathVariable Long id,@org.springframework.web.bind.annotation.RequestBody SnapshotInput input){assertThat(id).isEqualTo(app);observe(input.questions());return plans.get(app);}
    }
    void assertNoExecution(){for(String table:List.of("application_execution_operations","provider_upload_operations","submission_authorizations","preparation_execution_authorizations"))assertThat(jdbc.queryForObject("select count(*) from "+table+" where application_id=?",Integer.class,app)).as(table).isZero();}
}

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

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT) @Transactional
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
    @ParameterizedTest @ValueSource(strings={"LEVER","ASHBY","GREENHOUSE","GENERIC_HTML","FUTURE_PROVIDER"})
    void localBooleanReviewDoesNotRequireOrInventEmployerChoices(String provider){
        var evidence=new ApplicantFieldEvidence(null,null,null,"text",null,null,null,null,"AUTOCOMPLETE",null,null,null);
        observe(List.of(new QuestionInput(provider+":employment","Have you ever been employed by Example Foundation or a member organization?",AnswerType.SINGLE_SELECT,true,"application",0,List.of(),null,null,evidence),new QuestionInput(provider+":degree","Do you have a Bachelor’s degree in English, Computer Science or related field, or can substitute with 4 additional years of technical writing experience?",AnswerType.SINGLE_SELECT,true,"application",1,List.of(),null,null,evidence)));
        var packet=review.get(app);assertThat(packet.items()).allSatisfy(i->{assertThat(i.factualAnswerType()).isEqualTo("BOOLEAN");assertThat(i.options()).isEmpty();});
        for(var item:packet.items()){
            var write=new QuestionReviewService.Write(item.externalId(),item.fingerprint(),item.externalId().endsWith("employment")?"true":"false");
            review.save(app,write);review.approve(app,write);
        }
        assertThat(review.get(app).unresolved()).isZero();assertThat(review.get(app).interactionRequired()).isEqualTo(2);
        assertThat(plans.get(app).summary().automationReady()).isFalse();
        assertThat(jdbc.queryForObject("select count(*) from observed_options o join observed_questions q on q.id=o.observed_question_id where q.snapshot_id=(select max(id) from form_observation_snapshots where form_target_id=?)",Integer.class,target)).isZero();
        assertNoExecution();
        observe(List.of(new QuestionInput(provider+":unknown","Choose your highest degree",AnswerType.SINGLE_SELECT,true,"application",0,List.of())));
        var unknown=review.get(app).items().getFirst();assertThat(unknown.factualAnswerType()).isEqualTo("SINGLE_SELECT");
        assertThatThrownBy(()->review.save(app,new QuestionReviewService.Write(unknown.externalId(),unknown.fingerprint(),"true"))).hasMessageContaining("current employer control");
    }
    @Autowired com.chengukargbo.careeros.materials.CareerMaterialService savedMaterialLibrary;
    @Test void selectedResumeResolvesRelatedWritingThresholdWithoutApprovingOrExecuting()throws Exception{
        byte[] bytes;
        try(var document=new org.apache.poi.xwpf.usermodel.XWPFDocument();var output=new java.io.ByteArrayOutputStream()){
            for(String line:List.of("SYNTHETIC APPLICANT","PROFESSIONAL EXPERIENCE","EXAMPLE MEDICAL COLLEGE | Simulation Administrative Assistant | Nov. 2022 – Present","Documentation: Create procedural manuals and supporting materials for medical education programs.","EDUCATION","Example College","Associate of Science"))document.createParagraph().createRun().setText(line);
            document.write(output);bytes=output.toByteArray();
        }
        var material=savedMaterialLibrary.upload(new org.springframework.mock.web.MockMultipartFile("file","fixture-writing.docx","application/vnd.openxmlformats-officedocument.wordprocessingml.document",bytes),"Fixture writing",null,null,null,null);
        savedMaterialLibrary.setDefault(material.id());
        resumeSelection.select(app,new ApplicationResumeSelectionService.Select(material.id(),null,true));entities.flush();entities.clear();
        String text="Do you have three (3) years of professional experience as a technical writer or related writing experience?";
        observe(List.of(new QuestionInput("writing",text,AnswerType.SINGLE_SELECT,true,"application",0,List.of(),null,null,new ApplicantFieldEvidence(text,"writing","writing","text",null,null,null,null,"AUTOCOMPLETE",null,null,null))));
        assertThat(review.get(app).unresolved()).isZero();assertThat(review.get(app).interactionRequired()).isEqualTo(1);
        assertThat(review.get(app).items().getFirst().referenceAnswer()).isEqualTo("Yes");
        assertThat(facts.get(app).getFirst().components()).singleElement().satisfies(c->assertThat(c.authoritySource()).contains("VERIFIED_RESUME:"+material.id()));
        assertNoExecution();
        savedMaterialLibrary.rename(material.id(),"Renamed fixture writing");entities.flush();entities.clear();
        assertThat(review.get(app).unresolved()).isEqualTo(1);
        assertThat(((org.springframework.jdbc.datasource.ConnectionHolder)org.springframework.transaction.support.TransactionSynchronizationManager.getResource(jdbc.getDataSource())).isRollbackOnly()).isFalse();
        assertNoExecution();
    }
    void savedEligibility(String id,String question,String answer){jdbc.update("insert into application_questions(application_id,external_question_key,question_text,answer_type,required,classification,status,proposed_answer,approved_answer,source,reviewed_at,observed_active,observed_fingerprint,created_at,updated_at) values(?,?,?,'BOOLEAN',true,'CONTEXTUAL','APPROVED',?,?,'MANUAL',now(),true,repeat('b',64),now(),now())",app,id,question,answer,answer);}
    @ParameterizedTest @ValueSource(strings={"LEVER","ASHBY","GREENHOUSE","GENERIC_HTML","FUTURE_PROVIDER"})
    void savedEligibilityFactsAreReusedButMissingOptionsStillNeedBrowserVerification(String provider){
        savedEligibility("old-work","Are you legally authorized to work in the United States","true");
        savedEligibility("old-sponsor","Will you now, or in the future, require sponsorship for an employment visa?","false");
        var evidence=new ApplicantFieldEvidence(null,null,null,"text",null,null,null,null,"AUTOCOMPLETE",null,null,null);
        observe(List.of(new QuestionInput(provider+":work","Are you legally authorized to work in the United States? You will be required to provide proof of your identity and employment eligibility if you are hired.",AnswerType.SINGLE_SELECT,true,"application",0,List.of(),null,null,evidence),new QuestionInput(provider+":sponsor","Will you now or in the future require visa sponsorship?",AnswerType.SINGLE_SELECT,true,"application",1,List.of(),null,null,evidence)));
        assertThat(review.get(app).unresolved()).isZero();assertThat(review.get(app).interactionRequired()).isEqualTo(2);
        assertThat(review.get(app).items()).extracting(QuestionReviewService.Item::referenceAnswer).containsExactly("Yes","No");
        assertThat(facts.get(app)).allSatisfy(f->assertThat(f.components()).isNotEmpty());
        assertThat(plans.get(app).summary().automationReady()).isFalse();assertNoExecution();
        savedEligibility("conflict","Are you authorized to work in the United States?","false");entities.clear();
        assertThat(review.get(app).unresolved()).isEqualTo(1);assertNoExecution();
    }
    @Test void legalAnswerReuseRejectsChangedJurisdictionAndTimeScope(){
        savedEligibility("old-work","Are you authorized to work in Canada?","true");
        savedEligibility("old-sponsor","Do you require visa sponsorship?","false");
        assertThat(authority.savedEligibility("work_authorization","Are you authorized to work in the United States?").available()).isFalse();
        assertThat(authority.savedEligibility("sponsorship_required","Will you now or in the future require visa sponsorship?").available()).isFalse();
        assertThat(authority.savedEligibility("work_authorization","Do you certify that you are authorized to work in Canada?").available()).isFalse();assertNoExecution();
    }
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
    @ParameterizedTest @ValueSource(strings={"LEVER","ASHBY","GREENHOUSE","GENERIC_HTML","FUTURE_PROVIDER"})
    void knownFactWithoutDropdownOptionsNeedsControlAssistanceNotANewAnswer(String provider){
        String id=provider+":country";
        observe(List.of(new QuestionInput(id,"Country",AnswerType.SINGLE_SELECT,true,"application",0,List.of(),null,null,new ApplicantFieldEvidence("Country","country","country","select","country-name"))));
        var packet=review.get(app);
        assertThat(packet.unresolved()).isZero();
        assertThat(packet.interactionRequired()).isEqualTo(1);
        assertThat(packet.items()).singleElement().satisfies(i->{assertThat(i.state()).isEqualTo("INTERACTION_REQUIRED");assertThat(i.referenceAnswer()).isEqualTo("United States");});
        assertThat(plans.get(app).items().getFirst().status()).isNotEqualTo(AtsPreparationPlanDtos.ItemStatus.READY);
        assertNoExecution();
        jdbc.update("update applicant_profiles set country=null where profile_key='PRIMARY'");entities.clear();
        assertThat(review.get(app).unresolved()).isEqualTo(1);
        assertThat(review.get(app).interactionRequired()).isZero();
        assertNoExecution();
    }
    @Test void eligibilityRecognitionDoesNotPromoteApplicationApprovalOrCreateGenericAuthority(){
        String wording="Are you legally authorized to work in the United States? You will be required to provide proof of your identity and employment eligibility if you are hired.";
        jdbc.update("insert into application_questions(application_id,external_question_key,question_text,answer_type,required,classification,status,proposed_answer,approved_answer,source,created_at,updated_at) values(?,'previous-eligibility','Are you authorized to work in the United States?','BOOLEAN',true,'CONTEXTUAL','APPROVED','true','true','MANUAL',now(),now())",app);
        observe(List.of(new QuestionInput("eligibility",wording,AnswerType.SINGLE_SELECT,true,"application",0,List.of(new OptionInput("yes","yes","Yes",0),new OptionInput("no","no","No",1)))));
        assertThat(facts.identify(entities.find(ObservedQuestion.class,jdbc.queryForObject("select id from observed_questions where snapshot_id=(select max(id) from form_observation_snapshots where form_target_id=?) and external_question_id='eligibility'",Long.class,target))).canonicalKey()).isEqualTo("work_authorization");
        assertThat(review.get(app).unresolved()).isEqualTo(1);
        assertThat(plans.get(app).items().getFirst().status()).isNotEqualTo(AtsPreparationPlanDtos.ItemStatus.READY);
        assertThatThrownBy(()->approvedAnswers.create(new com.chengukargbo.careeros.answers.dto.ApprovedAnswerRequest("work_authorization",wording,com.chengukargbo.careeros.answers.AnswerType.BOOLEAN,null,true,null,com.chengukargbo.careeros.answers.AnswerClassification.VERIFIED_REUSABLE,true,com.chengukargbo.careeros.answers.AnswerSource.MANUAL,null,null))).hasMessageContaining("intentionally unsupported");
        assertNoExecution();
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
    @Autowired org.springframework.transaction.PlatformTransactionManager transactionManager;
    @Autowired com.chengukargbo.careeros.applications.ApplicationRepository applications;
    @Autowired PreparationAuthorityService authority;
    @Autowired ApplicationContinuationService applicationContinuation;
    @org.springframework.boot.test.web.server.LocalServerPort int fixturePort;
    @Autowired com.chengukargbo.careeros.materials.CareerMaterialStorage fixtureStorage;
    @Autowired ApplicationResumeSelectionService resumeSelection;
    @Autowired ObservationWorkerLaunchService fixtureWorker;
    @Autowired AutomaticFormVerification automaticVerification;

    @Test
    @org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named="PGDATABASE", matches="career_os_dry_run_195x")
    void committedVerificationFixturePreflight() throws Exception {
        assertThat(jdbc.queryForObject("select current_database()",String.class)).isEqualTo("career_os_dry_run_195x");
        assertThat(jdbc.queryForObject("select current_user",String.class)).isEqualTo("fixture195x");
        assertThat(jdbc.queryForObject("select current_setting('data_directory')",String.class))
            .startsWith("/private/tmp/careeros-195x.").endsWith("/data");
        boolean staleOpen="true".equals(System.getenv("FIXTURE_STALE_OPEN"));
        boolean scheduled="true".equals(System.getenv("FIXTURE_USE_SCHEDULED_TRIGGER"));
        var fields=java.util.stream.IntStream.range(0,11)
            .mapToObj(index->field("id:fixture-"+index,fixtureQuestion(index),index)).toList();
        var output=new java.io.ByteArrayOutputStream();
        try(var pdf=new org.apache.pdfbox.pdmodel.PDDocument()){
            pdf.addPage(new org.apache.pdfbox.pdmodel.PDPage());
            pdf.save(output);
        }
        byte[] bytes=output.toByteArray();
        String key=fixtureStorage.store(new java.io.ByteArrayInputStream(bytes));
        String hash=HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes));
        Long resume=jdbc.queryForObject("""
            insert into career_materials(applicant_profile_id,material_type,display_name,original_filename,
                storage_key,mime_type,file_size,active,content_sha256,created_at,updated_at)
            select id,'RESUME','Fixture resume','Fixture resume.pdf',?,'application/pdf',?,true,?,now(),now()
            from applicant_profiles where profile_key='PRIMARY' returning id
            """,Long.class,key,bytes.length,hash);
        jdbc.update("update applications set resume_material_id=? where id=?",resume,app);
        var snapshot=observations.reconcile(app,entities.find(ApplicationPreparationSession.class,session),
            new SnapshotInput(null,fields,List.of(new MaterialRequirementInput("id:resume",
                PreparationEnums.MaterialType.RESUME,"Resume",true,"application/pdf",11,"application"))));
        jdbc.update("update application_preparation_sessions set checkpoint_snapshot_hash=? where id=?",snapshot.fingerprint(),session);
        entities.clear();
        assertThat(resumeSelection.current(app).ready()).isTrue();
        for(var item:review.get(app).items()){
            var answer=new QuestionReviewService.Write(item.externalId(),item.fingerprint(),"Approved fixture response");
            review.save(app,answer);
            if(!scheduled||!item.externalId().equals("id:fixture-10"))review.approve(app,answer);
        }
        assertThat(review.get(app).approved()).isEqualTo(scheduled?10:11);
        org.springframework.test.context.transaction.TestTransaction.flagForCommit();
        org.springframework.test.context.transaction.TestTransaction.end();
        try(var connection=Objects.requireNonNull(jdbc.getDataSource()).getConnection();
            var statement=connection.prepareStatement("select count(*) from applications where id=?")){
            statement.setLong(1,app);
            try(var rows=statement.executeQuery()){
                assertThat(rows.next()).isTrue();
                assertThat(rows.getInt(1)).isEqualTo(1);
            }
        }
        assertThat(review.get(app).approved()).isEqualTo(scheduled?10:11);
        var html=java.nio.file.Path.of(System.getenv("FIXTURE_FORM_HTML"));
        java.nio.file.Files.writeString(html,"<form>"+java.util.stream.IntStream.range(0,11)
            .mapToObj(n->"<label for='fixture-"+n+"'>"+fixtureQuestion(n)+"</label><input required id='fixture-"+n+"'>")
            .collect(java.util.stream.Collectors.joining())+"<label for=resume>Resume</label><input id=resume type=file accept=application/pdf required></form>");
        if("true".equals(System.getenv("FIXTURE_OPTIONAL_COVER"))){
            java.nio.file.Files.writeString(html,java.nio.file.Files.readString(html).replace("</form>",
                "<label for=cover>Cover Letter</label><input id=cover type=file accept=application/pdf></form>"));
        }
        var context=observations.reinspectionContext(app);
        var scheduler=new AutomaticFormVerification(jdbc,transactionManager,applications,observations,
            fixtureWorker,tasks,review,plans,authority,true,app);
        assertThat(resumeSelection.current(app).selectedMaterialId()).isEqualTo(resume);
        org.springframework.test.util.ReflectionTestUtils.setField(automaticVerification,"enabled",true);
        org.springframework.test.util.ReflectionTestUtils.setField(automaticVerification,"activationApplication",app.longValue());
        if(staleOpen){
            assertThat(scheduled).isTrue();
            tasks.reconcileQueue(app);
            jdbc.update("update form_observation_snapshots set observed_at=now()-interval '2 hours' where id=?",context.snapshotId());
            org.springframework.test.util.ReflectionTestUtils.setField(automaticVerification,"needsYouMaxAge",java.time.Duration.ofHours(1));
        }else if(scheduled){
            assertThat(automaticVerification.status(app,context.snapshotId())).isNull();
            var last=review.get(app).items().stream().filter(item->item.externalId().equals("id:fixture-10")).findFirst().orElseThrow();
            review.approve(app,new QuestionReviewService.Write(last.externalId(),last.fingerprint(),"Approved fixture response"));
        }
        var root=java.nio.file.Path.of(System.getProperty("user.dir")).toAbsolutePath().getParent();
        var log=java.nio.file.Files.createTempFile("195x-controller-",".log");
        var process=new ProcessBuilder(System.getenv("FIXTURE_NODE"),root.resolve("scripts/automatic-verification-controller.mjs").toString(),
            "http://127.0.0.1:"+fixturePort,app.toString(),System.getenv("FIXTURE_FORM_LOG"))
            .redirectErrorStream(true).redirectOutput(log.toFile()).start();
        try(var executor=java.util.concurrent.Executors.newSingleThreadExecutor()){
            var dispatched=scheduled?null:executor.submit(scheduler::dispatch);
            if(scheduled){
                var requestLog=java.nio.file.Path.of(System.getenv("FIXTURE_FORM_LOG"));
                long deadline=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(20);
                while(!java.nio.file.Files.exists(requestLog)&&System.nanoTime()<deadline)Thread.sleep(50);
                assertThat(requestLog).exists();
                assertThat(scheduler.verify(app)).isFalse();
            }
            assertThat(process.waitFor(75,java.util.concurrent.TimeUnit.SECONDS)).as(log.toString()).isTrue();
            assertThat(process.exitValue()).as(java.nio.file.Files.readString(log)).isZero();
            if(dispatched!=null)dispatched.get(10,java.util.concurrent.TimeUnit.SECONDS);
        }finally{process.destroyForcibly();}
        var completed=jdbc.queryForList("""
            select t.id from application_human_review_tasks t
            join human_intervention_events e on e.human_review_task_id=t.id
            where t.application_id=? and e.event_type='FORM_VERIFICATION_SUCCEEDED'
            """,Long.class,app);
        assertThat(completed).hasSize(1);
        assertThat(resumeSelection.current(app).selectedMaterialId()).isEqualTo(resume);
        System.out.println("195X fixture verification task "+completed.getFirst()+" VERIFIED, successful outcomes="+completed.size());
        assertThat(scheduler.status(app,context.snapshotId())).isEqualTo("VERIFIED");
        if(staleOpen){
            assertThat(review.get(app).approved()).isEqualTo(10);
            assertThat(review.get(app).unresolved()).isEqualTo(1);
        }else{
        assertThat(applicationContinuation.get(app).action()).isEqualTo(ApplicationContinuationService.Action.REVIEW_APPLICATION);
        assertThat(applicationContinuation.get(app).state()).isIn(ApplicationContinuationService.State.FINAL_REVIEW_NEEDED,
            ApplicationContinuationService.State.READY_FOR_AUTHORIZATION);
        assertThat(review.get(app).approved()).isEqualTo(11);
        }
        if(!scheduled)scheduler.dispatch();
        assertThat(java.nio.file.Files.readAllLines(java.nio.file.Path.of(System.getenv("FIXTURE_FORM_LOG"))))
            .containsExactly("fixture document served");
    }

    private String fixtureQuestion(int index){
        return index==10?"Can you work weekends?":"Fixture application question "+index+"?";
    }

    @Test void connectedVerificationFixturePreflight() throws Exception {
        try(var connection=Objects.requireNonNull(jdbc.getDataSource()).getConnection();
            var statement=connection.prepareStatement("select exists(select 1 from applications where id=?)")){
            statement.setLong(1,app);
            try(var rows=statement.executeQuery()){
                assertThat(rows.next()).isTrue();
                assertThat(rows.getBoolean(1))
                    .as("Fixture application must be visible on the scheduler's separate database connection")
                    .isFalse();
            }
        }
    }

    @Test void automaticVerificationDeduplicatesAndPreservesApprovedAnswer(){
        var fields=List.of(field("motivation","Why this company?",0));
        observe(fields);
        var question=review.get(app).items().getFirst();
        var answer=new QuestionReviewService.Write(question.externalId(),question.fingerprint(),"My approved fixture answer");
        review.save(app,answer);review.approve(app,answer);
        var worker=org.mockito.Mockito.mock(ObservationWorkerLaunchService.class);
        var expected=observations.reinspectionContext(app);
        var verification=new AutomaticFormVerification(jdbc,transactionManager,applications,observations,
            worker,tasks,review,plans,authority,true,app);
        var competingDispatcher=new AutomaticFormVerification(jdbc,transactionManager,applications,observations,
            worker,tasks,review,plans,authority,true,app);
        org.mockito.Mockito.when(worker.reinspect(app,expected.url(),true))
            .thenAnswer(invocation->{
                assertThat(competingDispatcher.verify(app)).isFalse();
                throw new com.chengukargbo.careeros.common.exception.BusinessValidationException("Fixture timeout");
            })
            .thenReturn(new SnapshotInput(new FormIdentityInput(expected.url(),null,null),fields));
        assertThat(verification.verify(app)).isTrue();
        assertThat(verification.status(app,expected.snapshotId())).isEqualTo("COOLDOWN");
        assertThat(verification.verify(app)).isFalse();
        jdbc.update("""
            update human_intervention_events set created_at=now()-interval '3 minutes'
            where human_review_task_id in (select id from application_human_review_tasks
                where application_id=? and external_control_id like 'CAREEROS_FORM_VERIFICATION:%')
            """,app);
        var restarted=new AutomaticFormVerification(jdbc,transactionManager,applications,observations,
            worker,tasks,review,plans,authority,true,app);
        assertThat(restarted.verify(app)).isTrue();
        assertThat(restarted.status(app,expected.snapshotId())).isEqualTo("VERIFIED");
        assertThat(restarted.verify(app)).isFalse();
        assertThat(jdbc.queryForObject("""
            select count(*) from application_human_review_tasks
            where application_id=? and external_control_id like 'CAREEROS_FORM_VERIFICATION:%'
            """,Integer.class,app)).isEqualTo(1);
        assertThat(review.get(app).items().getFirst().answer()).isEqualTo("My approved fixture answer");
        assertThat(review.get(app).approved()).isEqualTo(1);
        var decision=applicationContinuation.get(app);
        assertThat(decision.state()).isIn(ApplicationContinuationService.State.FINAL_REVIEW_NEEDED,
            ApplicationContinuationService.State.READY_FOR_AUTHORIZATION);
        assertThat(decision.action()).isEqualTo(ApplicationContinuationService.Action.REVIEW_APPLICATION);
        assertNoExecution();
    }
    @Test void coverLetterReinspectionRequiresNewMandatoryFieldAndClearsRemovedBlocker(){
        var fields=List.of(field("motivation","Why this company?",0));
        observe(fields);
        var item=review.get(app).items().getFirst();
        var answer=new QuestionReviewService.Write(item.externalId(),item.fingerprint(),"Approved fixture answer");
        review.save(app,answer);
        review.approve(app,answer);
        var scope=observations.reinspectionContext(app);
        var identity=new FormIdentityInput(scope.url(),null,null);
        var optional=new MaterialRequirementInput("id:cover",PreparationEnums.MaterialType.COVER_LETTER,
            "Cover Letter",false,"application/pdf",1,"application");
        observations.saveReinspection(app,scope,new SnapshotInput(identity,fields,List.of(optional)));
        tasks.chooseCoverLetter(app,true);
        var required=new MaterialRequirementInput("id:cover",PreparationEnums.MaterialType.COVER_LETTER,
            "Cover Letter",true,"application/pdf",1,"application");
        observations.saveReinspection(app,observations.reinspectionContext(app),new SnapshotInput(identity,fields,List.of(required)));
        tasks.reconcileQueue(app);
        assertThat(tasks.coverLetterStep(app,plans.get(app)).skipped()).isFalse();
        assertThat(plans.get(app).items()).anyMatch(row->row.externalId().equals("id:cover")&&row.required()&&row.blocker());
        assertThat(applicationContinuation.get(app).preparationComplete()).isFalse();
        observations.saveReinspection(app,observations.reinspectionContext(app),new SnapshotInput(identity,fields));
        tasks.reconcileQueue(app);
        assertThat(plans.get(app).items()).noneMatch(row->row.externalId().equals("id:cover"));
        assertThat(applicationContinuation.get(app).preparationComplete()).isTrue();
        assertThat(review.get(app).approved()).isEqualTo(1);
        assertNoExecution();
    }

    @Test void staleExplicitOpeningQueuesOneCheckForUnansweredQuestions(){
        var fields=List.of(field("motivation","Why this company?",0));
        observe(fields);
        tasks.reconcileQueue(app);
        var scope=observations.reinspectionContext(app);
        var worker=org.mockito.Mockito.mock(ObservationWorkerLaunchService.class);
        var verification=new AutomaticFormVerification(jdbc,transactionManager,applications,observations,
            worker,tasks,review,plans,authority,true,app);
        org.springframework.test.util.ReflectionTestUtils.setField(verification,"needsYouMaxAge",java.time.Duration.ofHours(1));
        verification.requestOnOpen(app);
        assertThat(verification.status(app,scope.snapshotId())).isNull();
        jdbc.update("update form_observation_snapshots set observed_at=now()-interval '2 hours' where id=?",scope.snapshotId());
        verification.requestOnOpen(app);
        verification.requestOnOpen(app);
        assertThat(verification.status(app,scope.snapshotId())).isEqualTo("QUEUED");
        org.mockito.Mockito.when(worker.reinspect(app,scope.url(),true))
            .thenReturn(new SnapshotInput(new FormIdentityInput(scope.url(),null,null),fields));
        verification.dispatch();
        verification.dispatch();
        assertThat(verification.status(app,scope.snapshotId())).isEqualTo("VERIFIED");
        org.mockito.Mockito.verify(worker).reinspect(app,scope.url(),true);
        Long verifiedSnapshot=observations.reinspectionContext(app).snapshotId();
        for(int expected=2;expected<=3;expected++){
            verification.requestOnOpen(app);
            assertThat(verification.status(app,verifiedSnapshot)).isEqualTo("VERIFIED");
            jdbc.update("""
                update human_intervention_events set created_at=now()-interval '2 hours'
                where event_type='FORM_VERIFICATION_SUCCEEDED' and human_review_task_id in
                    (select id from application_human_review_tasks where application_id=?)
                """,app);
            verification.requestOnOpen(app);
            verification.requestOnOpen(app);
            assertThat(verification.status(app,verifiedSnapshot)).isEqualTo("QUEUED");
            verification.dispatch();
            assertThat(verification.status(app,verifiedSnapshot)).isEqualTo("VERIFIED");
            assertThat(observations.reinspectionContext(app).snapshotId()).isEqualTo(verifiedSnapshot);
            org.mockito.Mockito.verify(worker,org.mockito.Mockito.times(expected)).reinspect(app,scope.url(),true);
        }
        assertThat(review.get(app).unresolved()).isEqualTo(1);
        assertNoExecution();
    }

    @Test void automaticVerificationRejectsDisabledAndUnlistedWork(){
        var worker=org.mockito.Mockito.mock(ObservationWorkerLaunchService.class);
        var disabled=new AutomaticFormVerification(jdbc,transactionManager,applications,observations,
            worker,tasks,review,plans,authority,false,app);
        var listed=new AutomaticFormVerification(jdbc,transactionManager,applications,observations,
            worker,tasks,review,plans,authority,true,app);
        var missing=new AutomaticFormVerification(jdbc,transactionManager,applications,observations,
            worker,tasks,review,plans,authority,true,Long.MAX_VALUE);
        assertThat(disabled.verify(app)).isFalse();
        assertThat(listed.verify(Long.MAX_VALUE)).isFalse();
        assertThat(missing.verify(Long.MAX_VALUE)).isFalse();
        org.mockito.Mockito.verifyNoInteractions(worker);
    }

    @Test void lateVerificationResultCannotReplaceDurableSuccess(){
        var fields=List.of(field("motivation","Why this company?",0));
        observe(fields);
        var question=review.get(app).items().getFirst();
        var answer=new QuestionReviewService.Write(question.externalId(),question.fingerprint(),"Fixture answer");
        review.save(app,answer);
        review.approve(app,answer);
        var scope=observations.reinspectionContext(app);
        var identity=new FormIdentityInput(scope.url(),null,null);
        var worker=org.mockito.Mockito.mock(ObservationWorkerLaunchService.class);
        var recovery=new AutomaticFormVerification(jdbc,transactionManager,applications,observations,
            worker,tasks,review,plans,authority,true,app);
        org.mockito.Mockito.when(worker.reinspect(app,scope.url(),true))
            .thenAnswer(invocation->{
                jdbc.update("""
                    update human_intervention_events set created_at=now()-interval '3 minutes'
                    where event_type='FORM_VERIFICATION_STARTED' and human_review_task_id in
                      (select id from application_human_review_tasks where application_id=?)
                    """,app);
                assertThat(recovery.verify(app)).isTrue();
                return new SnapshotInput(identity,List.of(field("motivation","Superseded result?",0)));
            }).thenReturn(new SnapshotInput(identity,fields));
        assertThat(recovery.verify(app)).isTrue();
        var restarted=new AutomaticFormVerification(jdbc,transactionManager,applications,observations,
            worker,tasks,review,plans,authority,true,app);
        assertThat(restarted.verify(app)).isFalse();
        assertThat(restarted.status(app,scope.snapshotId())).isEqualTo("VERIFIED");
        assertThat(review.get(app).approved()).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
            select count(*) from human_intervention_events e join application_human_review_tasks t
              on e.human_review_task_id=t.id where t.application_id=? and e.event_type='FORM_VERIFICATION_SUCCEEDED'
            """,Integer.class,app)).isEqualTo(1);
        assertNoExecution();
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
        assertThat(plans.get(app).items().getFirst().status()).isEqualTo(AtsPreparationPlanDtos.ItemStatus.UNSUPPORTED);assertThat(review.get(app).interactionRequired()).isEqualTo(1);assertThat(review.get(app).unresolved()).isZero();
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
        assertThat(review.get(app).items().stream().filter(i->!i.employerSelectionRequired()).toList()).extracting(QuestionReviewService.Item::externalId).containsExactly("motivation");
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
    @Autowired com.chengukargbo.careeros.batch.ApplicationBatchService applicationBatches;
    @Autowired PreparationNextBoundaryService boundaries;
    @org.springframework.test.context.bean.override.mockito.MockitoBean com.chengukargbo.careeros.batch.ApplicationBatchProcessorService fixtureProcessors;
    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean
    com.chengukargbo.careeros.intelligence.WritingIntelligenceService fixtureWriting;
    @Autowired com.chengukargbo.careeros.humanreview.NeedsYouPacketService packets;

    @ParameterizedTest @ValueSource(strings={"CURRENT","EXPIRED","NO_WRITING_DELEGATION"})
    void handbackWithKnownControlsRoutesRequiredWritingThroughExistingOwnerAndExplicitRenewal(String scope) {
        boolean expired="EXPIRED".equals(scope);
        boolean renewal=expired || "NO_WRITING_DELEGATION".equals(scope);
        org.mockito.Mockito.doReturn(true).when(fixtureWriting).available();
        var snapshot=observations.reconcile(app,entities.find(ApplicationPreparationSession.class,session),
                new SnapshotInput(null,List.of(accessibleCountry("AUTOCOMPLETE",false)),
                        List.of(new MaterialRequirementInput("cover",PreparationEnums.MaterialType.COVER_LETTER,"Cover letter",true,"application/pdf",1,"application"))));
        jdbc.update("update application_preparation_sessions set checkpoint_snapshot_hash=? where id=?",snapshot.fingerprint(),session);
        entities.flush();entities.clear();
        Long batch=pausedPreparationOwner();tasks.reconcileQueue(app,batch);
        if(!"NO_WRITING_DELEGATION".equals(scope)){jdbc.update("insert into application_batch_events(batch_id,event_type,safe_message,occurred_at) values(?,'BATCH_WRITING_DELEGATED','Explicit fixture writing consent',now())",batch);}
        if(expired){jdbc.update("update application_batch_events set occurred_at=now()-interval '25 hours' where batch_id=?",batch);}
        entities.clear();
        assertThat(review.get(app).unresolved()).isZero();
        assertThat(review.get(app).interactionRequired()).isEqualTo(1);
        var boundary=boundaries.get(app);
        assertThat(boundary.kind()).isEqualTo("WRITING_GENERATION");
        assertThat(boundary.action().kind()).isEqualTo("CONTINUE");
        assertThat(boundary.action().freshAuthorization()).isEqualTo(renewal);
        long scopes=jdbc.queryForObject("select count(*) from application_batch_events where batch_id=? and event_type='BATCH_SUBMISSION_AUTHORIZED'",Long.class,batch);
        packets.reconcile(app);
        assertThat(jdbc.queryForObject("select count(*) from application_batch_events where batch_id=? and event_type='BATCH_SUBMISSION_AUTHORIZED'",Long.class,batch)).isEqualTo(scopes);
        assertThat(applicationBatches.get(batch).state()).isEqualTo(renewal?"PAUSED":"RUNNING");
        if(renewal){
            // This is the existing explicit renewal endpoint's service sequence, not handback.
            applicationBatches.acceptSubmissionScope(batch,true);
            assertThat(applicationBatches.resume(batch).state()).isEqualTo("RUNNING");
        }
        assertThat(jdbc.queryForObject("select count(*) from application_batch_items where application_id=?",Integer.class,app)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from writing_contents where application_id=?",Integer.class,app)).isZero();
        assertThat(review.get(app).interactionRequired()).isEqualTo(1);
        assertNoExecution();
    }

    Long pausedPreparationOwner() {
        jdbc.update("insert into application_locks(application_id,lock_state,changed_at,reason,created_at,updated_at) values(?,'NOT_SUBMITTED',now(),'fixture',now(),now()) on conflict(application_id) do nothing",app);
        jdbc.update("insert into application_automation(application_id,state,submission_mode,ats_type,approved_for_prep_at,created_at,updated_at) values(?,'APPROVED_FOR_PREP','PREPARE_ONLY','UNKNOWN',now(),now(),now()) on conflict(application_id) do update set state='APPROVED_FOR_PREP'",app);
        Long batch=jdbc.queryForObject("insert into automation_batches(status,human_availability_mode,created_at,updated_at) values('PAUSED','ASK_EACH_TIME',now(),now()) returning id",Long.class);
        jdbc.update("insert into application_batch_items(batch_id,application_id,queue_order,state,compact_reason,result_code,safe_reason,updated_at) values(?,?,1,'WAITING_FOR_HUMAN','MANUAL','APPLICATION_SAFETY_BLOCKED','Fixture readiness blocked',now())",batch,app);
        jdbc.update("insert into application_batch_events(batch_id,event_type,safe_message,occurred_at) values(?,'BATCH_SUBMISSION_AUTHORIZED','Explicit fixture full execution consent',now())",batch);
        entities.clear();return batch;
    }
    @Test void knownReadinessBlockersProjectOneReviewActionAndCannotResumePauseAgain() {
        observe(List.of(field("relationship","Are you related to an employee?",0),field("start","What is your desired start date?",1)));
        Long batch=pausedPreparationOwner();
        var stale=tasks.queue(app,batch,com.chengukargbo.careeros.handoff.HumanActionRequest.Category.PROVIDER_MANUAL_ACTION,"Old preparation fallback",null,null);
        var action=boundaries.get(app).action();
        assertThat(action.kind()).isEqualTo("REVIEW_PREPARATION");assertThat(action.label()).isEqualTo("Review remaining requirements");
        assertThat(action.reason()).contains("2 required answers");
        assertThat(applicationBatches.resume(batch).state()).isEqualTo("PAUSED");
        assertThat(applicationBatches.start(batch).state()).isEqualTo("PAUSED");
        assertThat(jdbc.queryForObject("select count(*) from application_batch_events where batch_id=? and event_type='BATCH_RESUMED'",Integer.class,batch)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from application_batch_events where batch_id=? and event_type='BATCH_SUBMISSION_AUTHORIZED'",Integer.class,batch)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select state from application_human_review_tasks where id=?",String.class,stale.id())).isEqualTo("RESOLVED");
        assertNoExecution();
    }
    QuestionInput accessibleCountry(String interaction, boolean options) {
        return new QuestionInput("id:country","Country",AnswerType.SINGLE_SELECT,true,"application",0,
            options?List.of(new OptionInput("id:country-us","United States","United States",0),new OptionInput("id:country-ca","Canada","Canada",1)):List.of(),null,null,
            new ApplicantFieldEvidence("Country",null,"country","text",null,null,null,null,interaction,null,null,null,
                new ApplicantFieldEvidence.Constraints(true,null,null,null,null,null,false)));
    }
    @Test void accessibleProviderOptionsReuseConfirmedCountryWithoutNewAnswerApproval() {
        observe(List.of(accessibleCountry("ACCESSIBLE_COMBOBOX",true),field("relationship","Are you related to an employee?",1)));
        assertThat(plans.get(app).items()).anySatisfy(item->{assertThat(item.externalId()).isEqualTo("id:country");assertThat(item.status()).isEqualTo(AtsPreparationPlanDtos.ItemStatus.READY);assertThat(item.safeValue()).contains("United States").contains("country-us");});
        assertThat(review.get(app).items()).extracting(QuestionReviewService.Item::externalId).doesNotContain("id:country").contains("relationship");
        assertNoExecution();
    }
    @Test void optionDiscoveryUsesExistingScopeOnceAndKeepsPriorSnapshot() {
        observe(List.of(accessibleCountry("AUTOCOMPLETE",false),field("relationship","Are you related to an employee?",1)));
        Long batch=pausedPreparationOwner();var scope=observations.reinspectionContext(app);
        var worker=org.mockito.Mockito.mock(ObservationWorkerLaunchService.class);
        var verification=new AutomaticFormVerification(jdbc,transactionManager,applications,observations,worker,tasks,review,plans,authority,false,0);
        org.mockito.Mockito.when(worker.reinspect(app,scope.url(),true)).thenReturn(new SnapshotInput(new FormIdentityInput(scope.url(),null,null),List.of(accessibleCountry("ACCESSIBLE_COMBOBOX",true),field("relationship","Are you related to an employee?",1))));
        assertThat(verification.discoverAuthorizedOptions(app)).isTrue();
        assertThat(verification.discoverAuthorizedOptions(app)).isFalse();
        org.mockito.Mockito.verify(worker,org.mockito.Mockito.times(1)).reinspect(app,scope.url(),true);
        assertThat(jdbc.queryForObject("select count(*) from form_observation_snapshots where form_target_id=?",Integer.class,target)).isEqualTo(2);
        assertThat(plans.get(app).items().getFirst().status()).isEqualTo(AtsPreparationPlanDtos.ItemStatus.READY);
        assertThat(applicationBatches.get(batch).state()).isEqualTo("PAUSED");assertNoExecution();
    }
    @ParameterizedTest @ValueSource(strings={"expired","user-pause","no-scope"})
    void optionDiscoveryDoesNotRenewOrInventAuthority(String condition) {
        observe(List.of(accessibleCountry("AUTOCOMPLETE",false)));Long batch=pausedPreparationOwner();
        if(condition.equals("expired"))jdbc.update("update application_batch_events set occurred_at=now()-interval '2 days' where batch_id=?",batch);
        if(condition.equals("user-pause"))jdbc.update("update automation_batches set pause_requested=true where id=?",batch);
        if(condition.equals("no-scope"))jdbc.update("delete from application_batch_events where batch_id=?",batch);
        var worker=org.mockito.Mockito.mock(ObservationWorkerLaunchService.class);
        var verification=new AutomaticFormVerification(jdbc,transactionManager,applications,observations,worker,tasks,review,plans,authority,false,0);
        assertThat(verification.discoverAuthorizedOptions(app)).isFalse();org.mockito.Mockito.verifyNoInteractions(worker);assertNoExecution();
    }

    @Test void completedAnswersMakeExistingOwnerRunnableWithoutNewConsentOrExecution() {
        observe(List.of(field("relationship","Are you related to an employee?",0),field("start","What is your desired start date?",1)));
        Long batch=pausedPreparationOwner();tasks.reconcileQueue(app,batch);
        assertThat(boundaries.get(app).action().kind()).isEqualTo("REVIEW_PREPARATION");
        for(var question:review.get(app).items()) {
            var answer=new QuestionReviewService.Write(question.externalId(),question.fingerprint(),"Explicit synthetic applicant response");
            review.save(app,answer);review.approve(app,answer);
        }
        assertThat(plans.get(app).summary().blockedRequired()).isZero();
        var processor=org.mockito.Mockito.mock(com.chengukargbo.careeros.batch.ApplicationBatchProcessorService.class);
        var continuation=new com.chengukargbo.careeros.batch.LocalAnswerBatchContinuationService(applicationBatches,processor);
        continuation.resume(List.of(batch));
        assertThat(applicationBatches.get(batch).state()).isEqualTo("RUNNING");
        org.mockito.Mockito.verify(processor).launch(batch);
        assertThat(jdbc.queryForObject("select count(*) from application_batch_events where batch_id=? and event_type='BATCH_SUBMISSION_AUTHORIZED'",Integer.class,batch)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from application_batch_items where application_id=?",Integer.class,app)).isEqualTo(1);
        assertNoExecution();
    }
    @Test void committedApplicantHelpAutomaticallyContinuesExistingScopeAfterCommit() {
        observe(List.of(field("relationship","Are you related to an employee?",0),field("start","What is your desired start date?",1)));
        Long batch=pausedPreparationOwner();tasks.reconcileQueue(app,batch);
        for(var question:review.get(app).items()) {
            var answer=new QuestionReviewService.Write(question.externalId(),question.fingerprint(),"Explicit synthetic applicant response");
            review.save(app,answer);review.approve(app,answer);
        }
        org.springframework.test.context.transaction.TestTransaction.flagForCommit();
        org.springframework.test.context.transaction.TestTransaction.end();
        assertThat(applicationBatches.get(batch).state()).isEqualTo("RUNNING");
        org.mockito.Mockito.verify(fixtureProcessors).launch(batch);
        assertThat(jdbc.queryForObject("select count(*) from application_batch_events where batch_id=? and event_type='BATCH_SUBMISSION_AUTHORIZED'",Integer.class,batch)).isEqualTo(1);
        assertNoExecution();
    }
    @Test void genericProviderBlockerIsNotSupersededWhenRequiredPreparationIsAlreadyReady() {
        observe(List.of(field("first_name","First name",0)));Long batch=pausedPreparationOwner();
        var task=tasks.queue(app,batch,com.chengukargbo.careeros.handoff.HumanActionRequest.Category.PROVIDER_MANUAL_ACTION,"Provider verification still needs assistance",null,null);
        assertThat(plans.get(app).summary().blockedRequired()).isZero();tasks.reconcileQueue(app,batch);
        assertThat(jdbc.queryForObject("select state from application_human_review_tasks where id=?",String.class,task.id())).isEqualTo("PENDING");assertNoExecution();
    }
    QuestionInput ageControl(String interaction, boolean observedOptions) {
        String label="Are you 18 years of age or older?";
        return new QuestionInput("id:question_7359940009",label,AnswerType.SINGLE_SELECT,true,"application",0,observedOptions?List.of(new OptionInput("yes-id","yes-value","Yes",0),new OptionInput("no-id","no-value","No",1)):List.of(),null,null,new ApplicantFieldEvidence(label,null,"question_7359940009","text","off",null,null,"Select...",interaction,null,null,null,new ApplicantFieldEvidence.Constraints(true,null,null,null,null,null,false)));
    }
    @Test void cogAgeMissingDobCanBeAnsweredLocallyBeforeEmployerSelection(){
        observe(List.of(ageControl("AUTOCOMPLETE",false)));var packet=review.get(app);assertThat(packet.unresolved()).isEqualTo(1);var item=packet.items().getFirst();assertThat(item.employerSelectionRequired()).isFalse();assertThat(item.factualAnswerType()).isEqualTo("BOOLEAN");var write=new QuestionReviewService.Write(item.externalId(),item.fingerprint(),"true");review.save(app,write);review.approve(app,write);assertThat(queue.all(app).getFirst().approvedAnswer()).isEqualTo("true");assertThat(review.get(app).interactionRequired()).isEqualTo(1);assertThat(review.get(app).unresolved()).isZero();assertThat(plans.get(app).items().getFirst().status()).isEqualTo(AtsPreparationPlanDtos.ItemStatus.UNSUPPORTED);assertNoExecution();
    }
    @Test void verifiedDobResolvesCogFactButDoesNotPretendAnUnobservedOptionWasSelected(){
        jdbc.update("update applicant_profiles set date_of_birth=date '2000-01-01' where profile_key='PRIMARY'");entities.clear();observe(List.of(ageControl("AUTOCOMPLETE",false)));var packet=review.get(app);assertThat(packet.unresolved()).isZero();assertThat(packet.interactionRequired()).isEqualTo(1);assertThat(packet.items().getFirst().referenceAnswer()).isEqualTo("true");assertThat(packet.items().getFirst().state()).isEqualTo("INTERACTION_REQUIRED");assertThat(queue.all(app)).noneMatch(q->q.approvedAnswer()!=null);assertNoExecution();
        observe(List.of(ageControl("ACCESSIBLE_COMBOBOX",true)));assertThat(plans.get(app).items().getFirst().status()).as(plans.get(app).items().getFirst().toString()+" facts="+facts.get(app)).isEqualTo(AtsPreparationPlanDtos.ItemStatus.READY);assertThat(plans.get(app).items().getFirst().safeValue()).contains("yes-id","yes-value").doesNotContain("2000-01-01");assertThat(review.get(app).items()).isEmpty();assertNoExecution();
    }
    @Test void correctingDobDoesNotRewriteAnEarlierApprovedAnswer(){
        observe(List.of(ageControl("AUTOCOMPLETE",false)));var item=review.get(app).items().getFirst();var write=new QuestionReviewService.Write(item.externalId(),item.fingerprint(),"false");review.save(app,write);review.approve(app,write);String before=jdbc.queryForObject("select md5(coalesce(string_agg(to_jsonb(h)::text, '' order by id),'')) from application_question_answer_history h where application_id=?",String.class,app);jdbc.update("update applicant_profiles set date_of_birth=date '2000-01-01' where profile_key='PRIMARY'");entities.clear();assertThat(review.get(app).items().getFirst().state()).isEqualTo("CHANGED");assertThat(queue.all(app).getFirst().approvedAnswer()).isEqualTo("false");assertThat(jdbc.queryForObject("select md5(coalesce(string_agg(to_jsonb(h)::text, '' order by id),'')) from application_question_answer_history h where application_id=?",String.class,app)).isEqualTo(before);assertNoExecution();
    }

    @Autowired com.chengukargbo.careeros.profile.ApplicantProfileService profileService;
    @Test void profileDobPersistsVersionsAndClearsWithoutChangingEmployerHistory()throws Exception {
        var json=new tools.jackson.databind.ObjectMapper();
        var input=(tools.jackson.databind.node.ObjectNode)json.valueToTree(profileService.findCurrent());input.put("dateOfBirth","2008-02-29");
        // Request uses the existing editable fields only; response-only fields are not update inputs.
        var request=new com.chengukargbo.careeros.profile.dto.ApplicantProfileRequest("Synthetic","Applicant",null,"fixture218@example.invalid",null,null,null,null,null,null,null,null,null,com.chengukargbo.careeros.jobs.RemoteType.UNKNOWN,null,"USD",null,null,null,com.chengukargbo.careeros.profile.ApplicantProfile.NarrativePolicy.ASK_ME,java.time.LocalDate.of(2008,2,29));
        long versions=jdbc.queryForObject("select count(*) from applicant_profile_versions",Long.class);var saved=profileService.save(request);entities.flush();entities.clear();assertThat(saved.dateOfBirth()).isEqualTo(java.time.LocalDate.of(2008,2,29));assertThat(profileService.findCurrent().dateOfBirth()).isEqualTo(saved.dateOfBirth());assertThat(saved.verified()).isTrue();assertThat(jdbc.queryForObject("select count(*) from applicant_profile_versions",Long.class)).isEqualTo(versions+1);
        var person=entities.find(com.chengukargbo.careeros.profile.ApplicantProfile.class,saved.id());person.setDateOfBirth(java.time.LocalDate.of(2009,2,28));assertThat(person.isVerified()).isFalse();entities.clear();assertNoExecution();
    }

}

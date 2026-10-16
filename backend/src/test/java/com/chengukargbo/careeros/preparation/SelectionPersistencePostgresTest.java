package com.chengukargbo.careeros.preparation;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import jakarta.persistence.EntityManager;
import com.chengukargbo.careeros.questions.*;
import static com.chengukargbo.careeros.questions.QuestionEnums.*;

/** Saves via the same review service as the applicant UI, then clears the persistence context. */
@SpringBootTest @Transactional
class SelectionPersistencePostgresTest {
 @Autowired JdbcTemplate jdbc;@Autowired EntityManager entities;@Autowired QuestionReviewService review;
 @Autowired ApplicationQuestionPlanSource source;@Autowired FormObservationSnapshotRepository snapshots;
 @MockitoBean AtsPreparationPlanService plans;
 Long app,snapshot;ObservedQuestion question;
 QuestionContext context=new QuestionContext(QuestionContext.FormClassification.SURVEY,"SYNTHETIC","fixture/job","survey","section","Synthetic","question","question","FIXTURE_V1","VERIFIED");
 GuardedSelectionProviderContract contract=new GuardedSelectionProviderContract(){public boolean matches(QuestionContext c){return c.provider().equals("SYNTHETIC");}public boolean liveVerified(){return true;}public String version(){return "SYNTHETIC_V1";}public boolean supports(String t){return t.equals("SINGLE_SELECT");}public boolean explicitOptionalSkipSupported(){return true;}};
 @BeforeEach void fixture(){
  Long job=jdbc.queryForObject("insert into job_opportunities(position_title,remote_type,salary_currency,priority,created_at,updated_at) values('Selection boundary fixture','REMOTE','USD',3,now(),now()) returning id",Long.class);
  app=jdbc.queryForObject("insert into applications(job_opportunity_id,status,cover_letter_needed,created_at,updated_at) values(?,'SAVED',false,now(),now()) returning id",Long.class,job);
  Long target=jdbc.queryForObject("insert into application_form_targets(application_id,normalized_form_url,external_form_key,identity_source,last_confirmed_at,created_at,updated_at) values(?,'https://fixture.invalid/job','synthetic:job','ADAPTER',now(),now(),now()) returning id",Long.class,app);
  Long session=jdbc.queryForObject("insert into application_preparation_sessions(application_id,form_target_id,state,started_at,last_progress_at,created_at,updated_at) values(?,?,'WAITING_FOR_USER',now(),now(),now(),now()) returning id",Long.class,app,target);
  snapshot=jdbc.queryForObject("insert into form_observation_snapshots(form_target_id,preparation_session_id,sequence_number,snapshot_fingerprint,observed_at,created_at) values(?,?,1,repeat('a',64),now(),now()) returning id",Long.class,target,session);
  when(plans.get(app)).thenReturn(new AtsPreparationPlanDtos.Response(app,snapshot,"a".repeat(64),List.of(),null));
  question=add(context,0);entities.flush();
 }
 ObservedQuestion add(QuestionContext ctx,int order){var q=new ObservedQuestion(snapshots.findById(snapshot).orElseThrow(),ctx.canonicalIdentity(),"Synthetic selection",AnswerType.SINGLE_SELECT,false,true,order,"b".repeat(64));q.context(ctx);q.add(new ObservedOption(q,"one","1","Same label",0,true));q.add(new ObservedOption(q,"two","2","Same label",1,true));entities.persist(q);entities.flush();return q;}
 void approve(String value){var write=new QuestionReviewService.Write(question.getExternalQuestionId(),question.getQuestionFingerprint(),value);review.save(app,write);review.approve(app,write);entities.flush();entities.clear();}
 AtsPreparationPlanDtos.Item resolve(){var q=entities.find(ObservedQuestion.class,question.getId());var owned=source.forApplication(app).stream().filter(v->v.externalId().equals(question.getExternalQuestionId())).findFirst().orElseThrow();return new GuardedSelectionPlanningService(List.of(contract)).question(q,owned);}
 @Test void actualPersistedValueProducesExactBinding(){approve("1");assertThat(source.forApplication(app).getFirst().approvedAnswer()).isEqualTo("1");var result=resolve();assertThat(result.selectionBinding()).isNotNull();assertThat(result.selectionBinding().selectedOptionId()).isEqualTo("one");assertThat(result.selectionBinding().selectedValue()).isEqualTo("1");assertThat(result.safeValue()).isEqualTo("{\"externalOptionId\":\"one\",\"value\":\"1\"}");assertThat(source.forApplication(app).getFirst().approvedAnswer()).isEqualTo("1");}
 @ParameterizedTest @ValueSource(strings={"missing","duplicate value","option id","option set","question identity","form identity","stale approval","stale fingerprint","unsupported type"})
 void changedOrAmbiguousScopeFailsClosed(String change){approve("1");
  if(change.equals("missing"))jdbc.update("delete from observed_options where observed_question_id=? and external_option_id='one'",question.getId());
  if(change.equals("duplicate value"))jdbc.update("update observed_options set option_value='1' where observed_question_id=?",question.getId());
  if(change.equals("option id"))jdbc.update("update observed_options set external_option_id='changed' where observed_question_id=? and external_option_id='one'",question.getId());
  if(change.equals("option set"))jdbc.update("update observed_options set option_value='3' where observed_question_id=? and external_option_id='two'",question.getId());
  if(change.equals("question identity"))jdbc.update("update observed_questions set external_question_id='changed' where id=?",question.getId());
  if(change.equals("form identity"))jdbc.update("update observed_questions set question_context=replace(question_context,?,?) where id=?", "\"sourceFormId\":\"survey\"", "\"sourceFormId\":\"changed\"",question.getId());
  if(change.equals("stale approval"))jdbc.update("update application_questions set status='ANSWERED' where application_id=?",app);
  if(change.equals("stale fingerprint"))jdbc.update("update observed_questions set question_fingerprint=repeat('e',64) where id=?",question.getId());
  if(change.equals("unsupported type"))jdbc.update("update observed_questions set answer_type='MULTI_SELECT' where id=?",question.getId());
  entities.clear();assertThat(resolve().selectionBinding()).as(change).isNull();
 }
 @Test void explicitOptionalSkipSurvivesReload(){review.skip(app,new QuestionReviewService.Write(question.getExternalQuestionId(),question.getQuestionFingerprint(),null));entities.flush();entities.clear();assertThat(resolve().selectionBinding().disposition()).isEqualTo("SKIP");}
 @Test void legacyStructuredAnswerIsValidatedAgainstCurrentOptions(){approve("1");jdbc.update("update application_questions set approved_answer=?,proposed_answer=? where application_id=?","{\"externalOptionId\":\"one\",\"value\":\"1\"}","{\"externalOptionId\":\"one\",\"value\":\"1\"}",app);entities.clear();assertThat(resolve().selectionBinding().selectedOptionId()).isEqualTo("one");}
 @Test void duplicateLabelsAcrossFormsDoNotCrossAnswerAuthority(){var other=new QuestionContext(QuestionContext.FormClassification.SURVEY,"SYNTHETIC","fixture/job","other-survey","section","Synthetic","question","question","FIXTURE_V1","VERIFIED");add(other,1);approve("1");assertThat(resolve().selectionBinding().context()).isEqualTo(context);assertThat(review.get(app).unresolved()).isEqualTo(1);}
 @Test void reorderedOptionsRetainExactIdentity(){approve("1");var before=resolve().selectionBinding();jdbc.update("update observed_options set display_order=10-display_order where observed_question_id=?",question.getId());entities.clear();assertThat(resolve().selectionBinding()).isEqualTo(before);}
 @Test void repeatedApprovalIsIdempotent(){approve("1");var before=resolve().selectionBinding();var write=new QuestionReviewService.Write(question.getExternalQuestionId(),question.getQuestionFingerprint(),"1");review.save(app,write);review.approve(app,write);entities.flush();entities.clear();assertThat(resolve().selectionBinding()).isEqualTo(before);}
}

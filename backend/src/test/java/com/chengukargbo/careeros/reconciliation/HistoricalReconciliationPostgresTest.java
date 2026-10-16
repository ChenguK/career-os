package com.chengukargbo.careeros.reconciliation;
import static org.assertj.core.api.Assertions.*;
import static com.chengukargbo.careeros.reconciliation.HistoricalEvidencePolicy.*;
import java.time.OffsetDateTime;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.mock.web.MockMultipartFile;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest @Transactional
class HistoricalReconciliationPostgresTest {
 @Autowired com.chengukargbo.careeros.applications.HistoricalSubmissionReconciliationService lifecycle;@Autowired JdbcTemplate jdbc;@Autowired ObjectMapper json;
 HistoricalReconciliationService service;Long app;UUID op=UUID.randomUUID();String token="test-only-independent-reviewer-credential";
 @BeforeEach void fixture(){service=new HistoricalReconciliationService(jdbc,json,System.getProperty("java.io.tmpdir")+"/careeros-reconciliation-tests",token,"INDEPENDENT_TEST_REVIEWER",lifecycle);
 Long job=jdbc.queryForObject("insert into job_opportunities(position_title,remote_type,salary_currency,priority,created_at,updated_at) values('Recovery fixture','REMOTE','USD',3,now(),now()) returning id",Long.class);
 app=jdbc.queryForObject("insert into applications(job_opportunity_id,status,cover_letter_needed,created_at,updated_at) values(?,'SAVED',false,now(),now()) returning id",Long.class,job);
 Long target=jdbc.queryForObject("insert into application_form_targets(application_id,normalized_form_url,identity_source,last_confirmed_at,created_at,updated_at) values(?,'https://fixture.invalid/job','USER',now(),now(),now()) returning id",Long.class,app);
 Long session=jdbc.queryForObject("insert into application_preparation_sessions(application_id,form_target_id,state,started_at,last_progress_at,created_at,updated_at) values(?,?,'FAILED',now(),now(),now(),now()) returning id",Long.class,app,target);
 Long snapshot=jdbc.queryForObject("insert into form_observation_snapshots(form_target_id,preparation_session_id,sequence_number,snapshot_fingerprint,observed_at,created_at) values(?,?,1,repeat('a',64),now(),now()) returning id",Long.class,target,session);
 Long approval=jdbc.queryForObject("insert into preparation_approvals(application_id,session_id,snapshot_id,snapshot_fingerprint,schema_version,plan_hash,version_number,approval_source,approved_at,created_at) values(?,?,?,repeat('a',64),'1',repeat('b',64),1,'USER',now(),now()) returning id",Long.class,app,session,snapshot);
 jdbc.update("insert into provider_upload_operations(id,application_id,preparation_approval_id,scope_hash,scope_json,state,expires_at,safe_message) values(?,?,?,repeat('c',64),?,'INDETERMINATE',now()-interval '1 day','Uncertain')",op,app,approval,"{\"provider\":\"FIXTURE\",\"destinationUrl\":\"https://fixture.invalid/job\",\"employer\":\"Fixture\"}");}
 HistoricalReconciliationService.Intake intake(Outcome outcome){return new HistoricalReconciliationService.Intake("EMPLOYER_SUPPORT",outcome,"Synthetic employer status response", "fixture-reference",OffsetDateTime.now().minusDays(1));}
 HistoricalReconciliationService.Event add(Outcome outcome)throws Exception{return service.intake(app,op,intake(outcome),null);}
 HistoricalReconciliationService.Event review(Outcome outcome,Verification verification){var events=service.view(app,op).events();return service.review(app,op,new HistoricalReconciliationService.Review(events.stream().filter(e->e.kind().equals("EVIDENCE")).map(HistoricalReconciliationService.Event::id).toList(),outcome,verification,"Independent fixture review",events.getLast().id(),java.time.LocalDate.now().minusDays(1)),token);}
 Verification trusted(){return new Verification(true,true,true,true,true,true,OffsetDateTime.now().minusDays(1),"Independent source authentication and complete historical risk review");}
 @Test void noEvidenceDoesNotClearOrCreateAuthority()throws Exception{service.intake(app,op,new HistoricalReconciliationService.Intake("NO_EVIDENCE",Outcome.UNRESOLVED,"No records available",null,null),null);assertThat(service.view(app,op).outcome()).isEqualTo("UNRESOLVED");assertThat(service.view(app,op).executionPermitted()).isFalse();assertOriginal();}
 @Test void suppliedScreenshotIsUnverifiedAndDeduplicated()throws Exception{var file=new MockMultipartFile("file","status.pdf","application/pdf","%PDF-synthetic".getBytes());var first=service.intake(app,op,intake(Outcome.CONFIRMED_SUBMITTED),file);assertThat(service.intake(app,op,intake(Outcome.CONFIRMED_SUBMITTED),file).id()).isEqualTo(first.id());assertThat(service.view(app,op).events()).hasSize(1);assertThat(service.view(app,op).outcome()).isEqualTo("UNRESOLVED");try(var bytes=service.download(app,op,first.id())){assertThat(bytes.content().readAllBytes()).isEqualTo("%PDF-synthetic".getBytes());}assertThatThrownBy(()->service.download(app+1,op,first.id())).isInstanceOf(RuntimeException.class);assertOriginal();}
 @Test void reviewerCredentialCannotBeApplicantControlled()throws Exception{add(Outcome.CONFIRMED_SUBMITTED);assertThatThrownBy(()->service.review(app,op,null,"applicant")).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);}
 @Test void positiveConfirmationBlocksSubmissionWithoutRewritingHistory()throws Exception{add(Outcome.CONFIRMED_SUBMITTED);assertThat(review(Outcome.CONFIRMED_SUBMITTED,trusted()).confirmedOutcome()).isEqualTo("CONFIRMED_SUBMITTED");assertThat(jdbc.queryForObject("select "+HistoricalReconciliationService.submissionBlock(),Boolean.class,app)).isTrue();assertThat(jdbc.queryForObject("select status from applications where id=?",String.class,app)).isEqualTo("APPLIED");assertThat(jdbc.queryForObject("select lock_state from application_locks where application_id=?",String.class,app)).isEqualTo("SUBMITTED");assertOriginal();}
 @Test void draftAndAttachmentsRequireFutureResumePath()throws Exception{add(Outcome.EXISTING_DRAFT_OR_ATTACHMENTS);review(Outcome.EXISTING_DRAFT_OR_ATTACHMENTS,trusted());assertThat(service.view(app,op).nextStep()).contains("Restarting or overwriting is blocked");assertOriginal();}
 @Test void noChangeStillRequiresNewInspectionAndFreshPermission()throws Exception{add(Outcome.VERIFIED_NO_APPLICATION_CHANGING_EFFECT);review(Outcome.VERIFIED_NO_APPLICATION_CHANGING_EFFECT,trusted());assertThat(jdbc.queryForObject("select "+HistoricalReconciliationService.unresolved("o")+" from provider_upload_operations o where id=?",Boolean.class,op)).isTrue();assertThat(service.view(app,op).nextStep()).contains("fresh authorization");assertOriginal();}
 @Test void weakEvidenceAndConflictsStayBlocked()throws Exception{add(Outcome.CONFIRMED_SUBMITTED);assertThat(review(Outcome.CONFIRMED_SUBMITTED,null).confirmedOutcome()).isEqualTo("UNRESOLVED");add(Outcome.EXISTING_DRAFT_OR_ATTACHMENTS);assertThat(review(Outcome.CONFIRMED_SUBMITTED,trusted()).confirmedOutcome()).isEqualTo("UNRESOLVED");assertOriginal();}
 @Test void supersedingEvidenceInvalidatesEarlierNoChange()throws Exception{add(Outcome.VERIFIED_NO_APPLICATION_CHANGING_EFFECT);var decision=review(Outcome.VERIFIED_NO_APPLICATION_CHANGING_EFFECT,trusted());var event=service.intake(app,op,new HistoricalReconciliationService.Intake("APPLICANT_OBSERVATION",Outcome.UNRESOLVED,"New unresolved observation",null,null),null);assertThat(event.supersedesId()).isEqualTo(decision.id());assertThat(service.view(app,op).outcome()).isEqualTo("UNRESOLVED");assertThat(service.view(app,op).events()).hasSize(3);}
 @Test void immutableAtDatabaseBoundary()throws Exception{var evidence=add(Outcome.UNRESOLVED);assertThatThrownBy(()->jdbc.update("update historical_reconciliation_events set description='changed' where id=?",evidence.id())).hasMessageContaining("append-only");}
 @Test void invalidFileAndCrossOperationAccessRejected()throws Exception{assertThatThrownBy(()->service.intake(app,op,intake(Outcome.UNRESOLVED),new MockMultipartFile("file","x.html","text/html","<script>bad</script>".getBytes()))).isInstanceOf(RuntimeException.class);assertThatThrownBy(()->service.view(app+1,op)).isInstanceOf(RuntimeException.class);}
 @Test void applicantEvidenceIsAlwaysUnresolvedAndSeparateFromAudit()throws Exception{
  var result=service.applicantIntake(app,op,new HistoricalReconciliationService.ApplicantIntake("EMPLOYER_EMAIL","Employer confirmation",null,null),null);
  assertThat(result.reviewStatus()).isEqualTo("PENDING");assertThat(result.evidence()).hasSize(1);
  var audit=service.view(app,op);assertThat(audit.events().getFirst().proposedOutcome()).isEqualTo(Outcome.UNRESOLVED);assertThat(audit.events().getFirst().confirmedOutcome()).isNull();assertThat(audit.executionPermitted()).isFalse();assertOriginal();
 }
 @Test void fileOnlyIntakeAndDisabledReviewRemainConservative()throws Exception{
  var disabled=new HistoricalReconciliationService(jdbc,json,System.getProperty("java.io.tmpdir")+"/careeros-reconciliation-tests","","",lifecycle);
  var result=disabled.applicantIntake(app,op,new HistoricalReconciliationService.ApplicantIntake("RECEIPT","",null,null),new MockMultipartFile("file","receipt.pdf","application/pdf","%PDF-fixture".getBytes()));
  assertThat(result.reviewStatus()).isEqualTo("UNAVAILABLE");assertThat(result.reviewMessage()).contains("authorized reviewer");assertThat(result.evidence().getFirst().attachment()).isTrue();assertThat(service.view(app,op).outcome()).isEqualTo("UNRESOLVED");assertOriginal();
 }
 void assertOriginal(){assertThat(jdbc.queryForObject("select state from provider_upload_operations where id=?",String.class,op)).isEqualTo("INDETERMINATE");assertThat(jdbc.queryForObject("select count(*) from preparation_execution_authorizations where application_id=?",Integer.class,app)).isZero();assertThat(jdbc.queryForObject("select count(*) from submission_authorizations where application_id=?",Integer.class,app)).isZero();}
}

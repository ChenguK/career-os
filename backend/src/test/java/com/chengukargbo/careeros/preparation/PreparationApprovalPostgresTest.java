package com.chengukargbo.careeros.preparation;

import static com.chengukargbo.careeros.preparation.AtsPreparationPlanDtos.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import jakarta.persistence.EntityManager;
import com.chengukargbo.careeros.preparation.QuestionMappingEnums.MappingState;

@SpringBootTest
class PreparationApprovalPostgresTest {
    @Autowired JdbcTemplate jdbc; @Autowired PreparationApprovalService service;
    @Autowired PreparationExecutionService execution;
    @Autowired ApprovedFieldPlanService fieldPlans; @Autowired PreparationCompletionService completion;
    @Autowired PreparationExecutionAttemptService executionAttempts;
    @Autowired LegacyPreparationExecutionReconciliationService legacyReconciliations;
    @Autowired ApplicationPreparationService preparation;
    @Autowired EntityManager entityManager;
    @MockitoBean AtsPreparationPlanService plans;
    @Test void immutableApprovalAndRevocationCommitThroughPostgresWithoutTouchingQuestionAnswers(){Fixture fixture=createFixture();try{when(plans.get(fixture.applicationId())).thenReturn(plan(fixture,"Sanitized Approved Value"));String hash=service.currentPlanHash(fixture.applicationId());var approved=service.approve(fixture.applicationId(),new PreparationApprovalDtos.ApproveRequest(hash,true));assertThat(approved.status()).isEqualTo(PreparationApprovalDtos.Status.CURRENT);assertThat(approved.approvedPlanHash()).matches("[0-9a-f]{64}");assertThat(jdbc.queryForObject("select count(*) from preparation_approvals where application_id=? and session_id=? and snapshot_id=? and plan_hash=?",Integer.class,fixture.applicationId(),fixture.sessionId(),fixture.snapshotId(),hash)).isEqualTo(1);assertThat(jdbc.queryForObject("select count(*) from preparation_approval_items where approval_id=?",Integer.class,approved.approvalId())).isEqualTo(2);assertThat(jdbc.queryForMap("select proposed_answer,approved_answer from application_questions where id=?",fixture.questionId())).containsEntry("proposed_answer",null).containsEntry("approved_answer",null);
        when(plans.get(fixture.applicationId())).thenReturn(plan(fixture,"Changed Sanitized Value"));assertThat(service.status(fixture.applicationId()).status()).isEqualTo(PreparationApprovalDtos.Status.STALE);assertThat(jdbc.queryForObject("select count(*) from preparation_approval_items where approval_id=?",Integer.class,approved.approvalId())).isEqualTo(2);assertThat(service.revoke(fixture.applicationId()).status()).isEqualTo(PreparationApprovalDtos.Status.REVOKED);assertThat(jdbc.queryForObject("select count(*) from preparation_approval_revocations where approval_id=?",Integer.class,approved.approvalId())).isEqualTo(1);
    }finally{deleteFixture(fixture);}}
    @Test void currentApprovalAuthorizesExactlyOnceAndBuildsFrozenContract(){Fixture fixture=createFixture();try{
        when(plans.get(fixture.applicationId())).thenReturn(plan(fixture,"Sanitized Approved Value"));
        String hash=service.currentPlanHash(fixture.applicationId());var approved=service.approve(fixture.applicationId(),new PreparationApprovalDtos.ApproveRequest(hash,true));
        assertThatThrownBy(()->execution.authorize(fixture.applicationId(),new PreparationExecutionDtos.ResumeRequest(fixture.sessionId(),approved.approvalId(),"b".repeat(64)))).hasMessageContaining("hash");
        assertThat(jdbc.queryForObject("select count(*) from preparation_execution_authorizations where session_id=? and result='REFUSED' and refusal_reason='PLAN_HASH_MISMATCH'",Integer.class,fixture.sessionId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("select state from application_preparation_sessions where id=?",String.class,fixture.sessionId())).isEqualTo("WAITING_FOR_USER");
        assertThat(jdbc.queryForObject("select count(*) from approved_field_plans where session_id=?",Integer.class,fixture.sessionId())).isZero();
        var request=new PreparationExecutionDtos.ResumeRequest(fixture.sessionId(),approved.approvalId(),hash);
        var contract=execution.authorize(fixture.applicationId(),request);
        assertThat(contract.expectedExecutableFieldCount()).isEqualTo(1);
        assertThat(contract.fields()).singleElement().satisfies(field->{assertThat(field.externalId()).isEqualTo("sanitized-name");assertThat(field.canonicalKey()).isEqualTo("full_name");assertThat(field.textValue()).isEqualTo("Sanitized Approved Value");assertThat(field.source()).isEqualTo(ApprovedFieldPlan.ValueSource.PREPARATION_APPROVAL);});
        assertThat(jdbc.queryForObject("select external_id from approved_field_plan_items where plan_id in(select id from approved_field_plans where session_id=?)",String.class,fixture.sessionId())).isEqualTo("sanitized-name");
        assertThat(contract.intentionallyUnmappedOptionalIds()).containsExactly("sanitized-optional");
        assertThat(contract.authorizationStatus()).isEqualTo(PreparationExecutionDtos.AuthorizationStatus.CURRENT);
        assertThat(contract.expiresAt()).isAfter(contract.authorizedAt());
        assertThat(contract.uploadAuthorized()).isFalse();assertThat(contract.submissionMode()).isEqualTo("PREPARE_ONLY");
        assertThat(jdbc.queryForObject("select state from application_preparation_sessions where id=?",String.class,fixture.sessionId())).isEqualTo("PREPARING_FIELDS");
        assertThat(jdbc.queryForObject("select count(*) from preparation_execution_authorizations where session_id=? and result='AUTHORIZED'",Integer.class,fixture.sessionId())).isEqualTo(1);
        assertThat(execution.authorize(fixture.applicationId(),request).planHash()).isEqualTo(hash);
        assertThat(jdbc.queryForObject("select count(*) from preparation_execution_authorizations where session_id=? and result='AUTHORIZED'",Integer.class,fixture.sessionId())).isEqualTo(1);
        var begun=execution.begin(fixture.applicationId(),contract.executionAuthorizationId(),new PreparationExecutionDtos.BeginRequest(fixture.sessionId(),approved.approvalId(),hash));
        assertThat(begun.status()).isEqualTo(PreparationExecutionDtos.AuthorizationStatus.CONSUMED);
        assertThat(begun.begunAt()).isNotNull();
        assertThatThrownBy(()->execution.begin(fixture.applicationId(),contract.executionAuthorizationId(),new PreparationExecutionDtos.BeginRequest(fixture.sessionId(),approved.approvalId(),hash))).hasMessageContaining("already consumed");
        assertThat(jdbc.queryForMap("select proposed_answer,approved_answer from application_questions where id=?",fixture.questionId())).containsEntry("proposed_answer",null).containsEntry("approved_answer",null);
    }finally{deleteFixture(fixture);}}
    @Test void executionContractCountsApplicationApprovedExternalIdentityOnlyFields(){Fixture fixture=createFixture();try{
        when(plans.get(fixture.applicationId())).thenReturn(planWithApplicationApprovedField(fixture));
        String hash=service.currentPlanHash(fixture.applicationId());
        var approved=service.approve(fixture.applicationId(),new PreparationApprovalDtos.ApproveRequest(hash,true));
        var contract=execution.authorize(fixture.applicationId(),
            new PreparationExecutionDtos.ResumeRequest(fixture.sessionId(),approved.approvalId(),hash));
        assertThat(contract.expectedExecutableFieldCount()).isEqualTo(2);
        assertThat(contract.fields()).extracting(FieldPreparationDtos.PlanItemResponse::externalId)
            .containsExactly("application-specific-acknowledgement","sanitized-name");
        assertThat(contract.fields()).filteredOn(field->field.externalId().equals("application-specific-acknowledgement"))
            .singleElement().satisfies(field->{
                assertThat(field.canonicalKey()).isNull();
                assertThat(field.textValue()).isEqualTo("Sanitized application-approved value");
                assertThat(field.source()).isEqualTo(ApprovedFieldPlan.ValueSource.PREPARATION_APPROVAL);
            });
    }finally{deleteFixture(fixture);}}
    @Test void authorizedPreparedResultsCompleteIdempotentlyIntoDurableManualReview(){Fixture fixture=createFixture();try{
        when(plans.get(fixture.applicationId())).thenReturn(plan(fixture,"Sanitized Approved Value"));
        String hash=service.currentPlanHash(fixture.applicationId());var approved=service.approve(fixture.applicationId(),new PreparationApprovalDtos.ApproveRequest(hash,true));
        var contract=execution.authorize(fixture.applicationId(),new PreparationExecutionDtos.ResumeRequest(fixture.sessionId(),approved.approvalId(),hash));
        execution.begin(fixture.applicationId(),contract.executionAuthorizationId(),new PreparationExecutionDtos.BeginRequest(fixture.sessionId(),approved.approvalId(),hash));
        var field=contract.fields().getFirst();fieldPlans.record(fixture.applicationId(),fixture.sessionId(),new FieldPreparationDtos.ResultsRequest(List.of(new FieldPreparationDtos.ResultInput(field.id(),FieldPreparationResult.Outcome.PREPARED,null,java.time.OffsetDateTime.now()))));
        var request=new PreparationCompletionDtos.CompleteRequest(fixture.sessionId(),approved.approvalId(),contract.executionAuthorizationId(),contract.approvedFieldPlanId(),hash,1,false,"PREPARE_ONLY");
        var eligibility=completion.eligibility(fixture.applicationId(),fixture.sessionId());assertThat(eligibility.eligible()).isTrue();assertThat(eligibility.alreadyCompleted()).isFalse();assertThat(eligibility.plannedCount()).isEqualTo(1);assertThat(eligibility.preparedCount()).isEqualTo(1);
        assertThat(jdbc.queryForObject("select state from application_preparation_sessions where id=?",String.class,fixture.sessionId())).isEqualTo("PREPARING_FIELDS");assertThat(jdbc.queryForObject("select count(*) from preparation_session_events where session_id=? and event_type='FIELD_PREPARATION_READY_FOR_REVIEW'",Integer.class,fixture.sessionId())).isZero();assertThat(jdbc.queryForObject("select state from application_automation where application_id=?",String.class,fixture.applicationId())).isEqualTo("APPROVED_FOR_PREP");
        var completed=completion.complete(fixture.applicationId(),fixture.sessionId(),contract.approvedFieldPlanId(),request);
        assertThat(completed.state()).isEqualTo("READY_FOR_REVIEW");assertThat(completed.preparedCount()).isEqualTo(1);assertThat(completed.failedCount()).isZero();assertThat(completed.skippedCount()).isZero();assertThat(completed.fields()).singleElement().satisfies(item->{assertThat(item.externalId()).isEqualTo("sanitized-name");assertThat(item.canonicalKey()).isEqualTo("full_name");});
        var repeated=completion.complete(fixture.applicationId(),fixture.sessionId(),contract.approvedFieldPlanId(),request);assertThat(repeated.state()).isEqualTo(completed.state());assertThat(repeated.approvedFieldPlanId()).isEqualTo(completed.approvedFieldPlanId());assertThat(repeated.completedAt().toInstant()).isEqualTo(completed.completedAt().toInstant());
        assertThat(jdbc.queryForObject("select state from application_preparation_sessions where id=?",String.class,fixture.sessionId())).isEqualTo("READY_FOR_REVIEW");
        assertThat(service.status(fixture.applicationId()).status()).isEqualTo(PreparationApprovalDtos.Status.EXECUTED);assertThat(service.status(fixture.applicationId()).integrity()).isEqualTo(PreparationApprovalDtos.Integrity.MATCHING);assertThat(service.status(fixture.applicationId()).executable()).isFalse();
        assertThatThrownBy(()->execution.authorize(fixture.applicationId(),new PreparationExecutionDtos.ResumeRequest(fixture.sessionId(),approved.approvalId(),hash))).hasMessageContaining("already consumed");
        assertThat(jdbc.queryForObject("select count(*) from preparation_execution_authorizations where session_id=? and result='AUTHORIZED'",Integer.class,fixture.sessionId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from preparation_session_events where session_id=? and event_type='FIELD_PREPARATION_READY_FOR_REVIEW'",Integer.class,fixture.sessionId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from preparation_session_events where session_id=? and safe_user_message like '%Sanitized Approved Value%'",Integer.class,fixture.sessionId())).isZero();
        assertThat(jdbc.queryForObject("select state from application_automation where application_id=?",String.class,fixture.applicationId())).isEqualTo("APPROVED_FOR_PREP");
    }finally{deleteFixture(fixture);}}
    @Test void expiredAuthorizationRecoversSessionAndRequiresANewImmutableAuthorization(){Fixture fixture=createFixture();try{
        when(plans.get(fixture.applicationId())).thenReturn(plan(fixture,"Sanitized Approved Value"));
        String hash=service.currentPlanHash(fixture.applicationId());var approved=service.approve(fixture.applicationId(),new PreparationApprovalDtos.ApproveRequest(hash,true));
        var first=execution.authorize(fixture.applicationId(),new PreparationExecutionDtos.ResumeRequest(fixture.sessionId(),approved.approvalId(),hash));
        jdbc.update("update preparation_execution_authorizations set occurred_at=now()-interval '10 minutes',expires_at=now()-interval '5 minutes' where id=?",first.executionAuthorizationId());entityManager.clear();
        assertThat(execution.status(fixture.applicationId(),first.executionAuthorizationId()).status()).isEqualTo(PreparationExecutionDtos.AuthorizationStatus.EXPIRED);
        assertThatThrownBy(()->execution.begin(fixture.applicationId(),first.executionAuthorizationId(),new PreparationExecutionDtos.BeginRequest(fixture.sessionId(),approved.approvalId(),hash))).hasMessageContaining("expired");
        assertThat(jdbc.queryForObject("select state from application_preparation_sessions where id=?",String.class,fixture.sessionId())).isEqualTo("WAITING_FOR_USER");
        assertThat(jdbc.queryForObject("select begun_at from preparation_execution_authorizations where id=?",java.time.OffsetDateTime.class,first.executionAuthorizationId())).isNull();
        assertThat(jdbc.queryForObject("select count(*) from approved_field_plans where session_id=?",Integer.class,fixture.sessionId())).isEqualTo(1);
        var fresh=execution.authorize(fixture.applicationId(),new PreparationExecutionDtos.ResumeRequest(fixture.sessionId(),approved.approvalId(),hash));
        assertThat(fresh.executionAuthorizationId()).isNotEqualTo(first.executionAuthorizationId());
        assertThat(jdbc.queryForObject("select count(*) from preparation_execution_authorizations where session_id=? and result='AUTHORIZED'",Integer.class,fixture.sessionId())).isEqualTo(2);
        assertThat(jdbc.queryForObject("select state from application_preparation_sessions where id=?",String.class,fixture.sessionId())).isEqualTo("PREPARING_FIELDS");
    }finally{deleteFixture(fixture);}}
    @Test void expirationAfterAtomicBeginDoesNotInterruptTheSingleBoundedExecution(){Fixture fixture=createFixture();try{
        when(plans.get(fixture.applicationId())).thenReturn(plan(fixture,"Sanitized Approved Value"));
        String hash=service.currentPlanHash(fixture.applicationId());var approved=service.approve(fixture.applicationId(),new PreparationApprovalDtos.ApproveRequest(hash,true));
        var contract=execution.authorize(fixture.applicationId(),new PreparationExecutionDtos.ResumeRequest(fixture.sessionId(),approved.approvalId(),hash));
        execution.begin(fixture.applicationId(),contract.executionAuthorizationId(),new PreparationExecutionDtos.BeginRequest(fixture.sessionId(),approved.approvalId(),hash));
        jdbc.update("update preparation_execution_authorizations set occurred_at=now()-interval '10 minutes',expires_at=now()-interval '5 minutes',begun_at=now()-interval '9 minutes' where id=?",contract.executionAuthorizationId());entityManager.clear();
        var field=contract.fields().getFirst();fieldPlans.record(fixture.applicationId(),fixture.sessionId(),new FieldPreparationDtos.ResultsRequest(List.of(new FieldPreparationDtos.ResultInput(field.id(),FieldPreparationResult.Outcome.PREPARED,null,java.time.OffsetDateTime.now()))));
        var request=new PreparationCompletionDtos.CompleteRequest(fixture.sessionId(),approved.approvalId(),contract.executionAuthorizationId(),contract.approvedFieldPlanId(),hash,1,false,"PREPARE_ONLY");
        assertThat(completion.complete(fixture.applicationId(),fixture.sessionId(),contract.approvedFieldPlanId(),request).state()).isEqualTo("READY_FOR_REVIEW");
        assertThat(execution.status(fixture.applicationId(),contract.executionAuthorizationId()).status()).isEqualTo(PreparationExecutionDtos.AuthorizationStatus.CONSUMED);
    }finally{deleteFixture(fixture);}}
    @Test void revokedOrDriftedApprovalCannotCrossTheBeginBoundary(){Fixture revoked=createFixture();try{
        when(plans.get(revoked.applicationId())).thenReturn(plan(revoked,"Sanitized Approved Value"));
        String hash=service.currentPlanHash(revoked.applicationId());var approved=service.approve(revoked.applicationId(),new PreparationApprovalDtos.ApproveRequest(hash,true));
        var contract=execution.authorize(revoked.applicationId(),new PreparationExecutionDtos.ResumeRequest(revoked.sessionId(),approved.approvalId(),hash));service.revoke(revoked.applicationId());
        assertThatThrownBy(()->execution.begin(revoked.applicationId(),contract.executionAuthorizationId(),new PreparationExecutionDtos.BeginRequest(revoked.sessionId(),approved.approvalId(),hash))).hasMessageContaining("no longer current");
        assertThat(jdbc.queryForObject("select begun_at from preparation_execution_authorizations where id=?",java.time.OffsetDateTime.class,contract.executionAuthorizationId())).isNull();
        assertThat(jdbc.queryForObject("select state from application_preparation_sessions where id=?",String.class,revoked.sessionId())).isEqualTo("WAITING_FOR_USER");
    }finally{deleteFixture(revoked);}
        Fixture drifted=createFixture();try{
        when(plans.get(drifted.applicationId())).thenReturn(plan(drifted,"Sanitized Approved Value"));
        String hash=service.currentPlanHash(drifted.applicationId());var approved=service.approve(drifted.applicationId(),new PreparationApprovalDtos.ApproveRequest(hash,true));
        var contract=execution.authorize(drifted.applicationId(),new PreparationExecutionDtos.ResumeRequest(drifted.sessionId(),approved.approvalId(),hash));when(plans.get(drifted.applicationId())).thenReturn(plan(drifted,"Changed Sanitized Value"));
        assertThatThrownBy(()->execution.begin(drifted.applicationId(),contract.executionAuthorizationId(),new PreparationExecutionDtos.BeginRequest(drifted.sessionId(),approved.approvalId(),hash))).hasMessageContaining("no longer current");
        assertThat(jdbc.queryForObject("select begun_at from preparation_execution_authorizations where id=?",java.time.OffsetDateTime.class,contract.executionAuthorizationId())).isNull();
        assertThat(jdbc.queryForObject("select state from application_preparation_sessions where id=?",String.class,drifted.sessionId())).isEqualTo("WAITING_FOR_USER");
    }finally{deleteFixture(drifted);}}
    @Test void historicalAuthorizationRemainsReadableAndNonExecutable(){Fixture fixture=createFixture();try{
        when(plans.get(fixture.applicationId())).thenReturn(plan(fixture,"Sanitized Approved Value"));
        String hash=service.currentPlanHash(fixture.applicationId());var approved=service.approve(fixture.applicationId(),new PreparationApprovalDtos.ApproveRequest(hash,true));
        var contract=execution.authorize(fixture.applicationId(),new PreparationExecutionDtos.ResumeRequest(fixture.sessionId(),approved.approvalId(),hash));
        jdbc.update("update preparation_execution_authorizations set expires_at=occurred_at,legacy_authorization=true,legacy_execution_evidence=true where id=?",contract.executionAuthorizationId());entityManager.clear();
        var historical=execution.status(fixture.applicationId(),contract.executionAuthorizationId());
        assertThat(historical.status()).isEqualTo(PreparationExecutionDtos.AuthorizationStatus.INACTIVE);
        assertThat(historical.executable()).isFalse();
        assertThat(jdbc.queryForObject("select result from preparation_execution_authorizations where id=?",String.class,contract.executionAuthorizationId())).isEqualTo("AUTHORIZED");
        assertThat(executionAttempts.evidence(fixture.applicationId(),contract.executionAuthorizationId()).recoveryEligibility()).isEqualTo(PreparationExecutionAttemptDtos.RecoveryEligibility.NOT_RECOVERABLE_LEGACY_UNKNOWN);
    }finally{deleteFixture(fixture);}}
    @Test void executionAttemptEvidenceIsOrderedIdempotentAndDurable(){Fixture fixture=createFixture();try{
        when(plans.get(fixture.applicationId())).thenReturn(plan(fixture,"Sanitized Approved Value"));
        String hash=service.currentPlanHash(fixture.applicationId());var approved=service.approve(fixture.applicationId(),new PreparationApprovalDtos.ApproveRequest(hash,true));
        var contract=execution.authorize(fixture.applicationId(),new PreparationExecutionDtos.ResumeRequest(fixture.sessionId(),approved.approvalId(),hash));
        execution.begin(fixture.applicationId(),contract.executionAuthorizationId(),new PreparationExecutionDtos.BeginRequest(fixture.sessionId(),approved.approvalId(),hash));
        assertThat(executionAttempts.evidence(fixture.applicationId(),contract.executionAuthorizationId()).recoveryEligibility()).isEqualTo(PreparationExecutionAttemptDtos.RecoveryEligibility.RECOVERABLE_NO_WORKER_ATTEMPT);
        var request=new PreparationExecutionAttemptDtos.StartRequest(fixture.sessionId(),fixture.snapshotId(),approved.approvalId(),contract.approvedFieldPlanId(),hash);
        var attempt=executionAttempts.start(fixture.applicationId(),contract.executionAuthorizationId(),request);
        assertThat(executionAttempts.start(fixture.applicationId(),contract.executionAuthorizationId(),request).attemptId()).isEqualTo(attempt.attemptId());
        assertThatThrownBy(()->executionAttempts.start(fixture.applicationId(),contract.executionAuthorizationId(),new PreparationExecutionAttemptDtos.StartRequest(fixture.sessionId(),fixture.snapshotId(),approved.approvalId(),contract.approvedFieldPlanId()+1,hash))).hasMessageContaining("inconsistent");
        assertThatThrownBy(()->executionAttempts.terminal(fixture.applicationId(),contract.executionAuthorizationId(),attempt.attemptId(),new PreparationExecutionAttemptDtos.TerminalRequest(PreparationExecutionAttemptDtos.TerminalStatus.COMPLETED,null))).hasMessageContaining("inconsistent");
        var provider=executionAttempts.providerStarted(fixture.applicationId(),contract.executionAuthorizationId(),attempt.attemptId());
        assertThat(executionAttempts.providerStarted(fixture.applicationId(),contract.executionAuthorizationId(),attempt.attemptId()).events()).hasSize(2);
        assertThat(provider.providerInteractionStartedAt()).isNotNull();
        var completed=executionAttempts.terminal(fixture.applicationId(),contract.executionAuthorizationId(),attempt.attemptId(),new PreparationExecutionAttemptDtos.TerminalRequest(PreparationExecutionAttemptDtos.TerminalStatus.COMPLETED,null));
        assertThat(completed.recoveryEligibility()).isEqualTo(PreparationExecutionAttemptDtos.RecoveryEligibility.NOT_RECOVERABLE_COMPLETED);
        entityManager.clear();var reloaded=executionAttempts.evidence(fixture.applicationId(),contract.executionAuthorizationId());
        assertThat(reloaded.attempt().terminalStatus()).isEqualTo(PreparationExecutionAttemptDtos.TerminalStatus.COMPLETED);
        assertThat(reloaded.attempt().events()).extracting(PreparationExecutionAttemptDtos.Event::type).containsExactly("EXECUTION_STARTED","PROVIDER_INTERACTION_STARTED","COMPLETED");
    }finally{deleteFixture(fixture);}}
    @Test void executionAttemptFailureEvidenceDistinguishesProviderBoundary(){Fixture before=createFixture();try{
        when(plans.get(before.applicationId())).thenReturn(plan(before,"Sanitized Approved Value"));String hash=service.currentPlanHash(before.applicationId());var approved=service.approve(before.applicationId(),new PreparationApprovalDtos.ApproveRequest(hash,true));
        var contract=execution.authorize(before.applicationId(),new PreparationExecutionDtos.ResumeRequest(before.sessionId(),approved.approvalId(),hash));execution.begin(before.applicationId(),contract.executionAuthorizationId(),new PreparationExecutionDtos.BeginRequest(before.sessionId(),approved.approvalId(),hash));
        var attempt=executionAttempts.start(before.applicationId(),contract.executionAuthorizationId(),new PreparationExecutionAttemptDtos.StartRequest(before.sessionId(),before.snapshotId(),approved.approvalId(),contract.approvedFieldPlanId(),hash));
        var failed=executionAttempts.terminal(before.applicationId(),contract.executionAuthorizationId(),attempt.attemptId(),new PreparationExecutionAttemptDtos.TerminalRequest(PreparationExecutionAttemptDtos.TerminalStatus.FAILED_BEFORE_PROVIDER,"LOCAL_SETUP_FAILED"));
        assertThat(failed.providerInteractionStartedAt()).isNull();assertThat(failed.recoveryEligibility()).isEqualTo(PreparationExecutionAttemptDtos.RecoveryEligibility.RECOVERABLE_FAILED_BEFORE_PROVIDER);
        assertThatThrownBy(()->executionAttempts.providerStarted(before.applicationId(),contract.executionAuthorizationId(),attempt.attemptId())).hasMessageContaining("inconsistent");
    }finally{deleteFixture(before);}
        Fixture after=createFixture();try{
        when(plans.get(after.applicationId())).thenReturn(plan(after,"Sanitized Approved Value"));String hash=service.currentPlanHash(after.applicationId());var approved=service.approve(after.applicationId(),new PreparationApprovalDtos.ApproveRequest(hash,true));
        var contract=execution.authorize(after.applicationId(),new PreparationExecutionDtos.ResumeRequest(after.sessionId(),approved.approvalId(),hash));execution.begin(after.applicationId(),contract.executionAuthorizationId(),new PreparationExecutionDtos.BeginRequest(after.sessionId(),approved.approvalId(),hash));
        var attempt=executionAttempts.start(after.applicationId(),contract.executionAuthorizationId(),new PreparationExecutionAttemptDtos.StartRequest(after.sessionId(),after.snapshotId(),approved.approvalId(),contract.approvedFieldPlanId(),hash));executionAttempts.providerStarted(after.applicationId(),contract.executionAuthorizationId(),attempt.attemptId());
        var failed=executionAttempts.terminal(after.applicationId(),contract.executionAuthorizationId(),attempt.attemptId(),new PreparationExecutionAttemptDtos.TerminalRequest(PreparationExecutionAttemptDtos.TerminalStatus.FAILED_AFTER_PROVIDER,"PROVIDER_RUN_FAILED"));
        assertThat(failed.recoveryEligibility()).isEqualTo(PreparationExecutionAttemptDtos.RecoveryEligibility.NOT_RECOVERABLE_PROVIDER_INTERACTION_STARTED);
    }finally{deleteFixture(after);}}
    @Test void refinedExecutionStagesDistinguishLocalContactAndMutationFailures(){
      Fixture local=createFixture();try{
        when(plans.get(local.applicationId())).thenReturn(plan(local,"Sanitized Approved Value"));String hash=service.currentPlanHash(local.applicationId());var approved=service.approve(local.applicationId(),new PreparationApprovalDtos.ApproveRequest(hash,true));
        var contract=execution.authorize(local.applicationId(),new PreparationExecutionDtos.ResumeRequest(local.sessionId(),approved.approvalId(),hash));execution.begin(local.applicationId(),contract.executionAuthorizationId(),new PreparationExecutionDtos.BeginRequest(local.sessionId(),approved.approvalId(),hash));
        var attempt=executionAttempts.start(local.applicationId(),contract.executionAuthorizationId(),new PreparationExecutionAttemptDtos.StartRequest(local.sessionId(),local.snapshotId(),approved.approvalId(),contract.approvedFieldPlanId(),hash));
        executionAttempts.stage(local.applicationId(),contract.executionAuthorizationId(),attempt.attemptId(),PreparationExecutionAttemptDtos.Stage.BROWSER_STARTED);
        executionAttempts.localStage(local.applicationId(),contract.executionAuthorizationId(),attempt.attemptId(),PreparationExecutionAttemptDtos.LocalStage.BROWSER_CONTEXT_CREATION);
        var failed=executionAttempts.terminal(local.applicationId(),contract.executionAuthorizationId(),attempt.attemptId(),new PreparationExecutionAttemptDtos.TerminalRequest(PreparationExecutionAttemptDtos.TerminalStatus.FAILED_LOCAL,"BROWSER_CONTEXT_FAILED",PreparationExecutionAttemptDtos.LocalStage.BROWSER_CONTEXT_CREATION,"BROWSER_CONTEXT_CREATION_FAILED"));
        assertThat(failed.providerContactStartedAt()).isNull();assertThat(failed.providerMutationStartedAt()).isNull();
        assertThat(failed.recoveryEligibility()).isEqualTo(PreparationExecutionAttemptDtos.RecoveryEligibility.RECOVERABLE_FAILED_BEFORE_PROVIDER);
      }finally{deleteFixture(local);}
      Fixture contact=createFixture();try{
        when(plans.get(contact.applicationId())).thenReturn(plan(contact,"Sanitized Approved Value"));String hash=service.currentPlanHash(contact.applicationId());var approved=service.approve(contact.applicationId(),new PreparationApprovalDtos.ApproveRequest(hash,true));
        var contract=execution.authorize(contact.applicationId(),new PreparationExecutionDtos.ResumeRequest(contact.sessionId(),approved.approvalId(),hash));execution.begin(contact.applicationId(),contract.executionAuthorizationId(),new PreparationExecutionDtos.BeginRequest(contact.sessionId(),approved.approvalId(),hash));
        var attempt=executionAttempts.start(contact.applicationId(),contract.executionAuthorizationId(),new PreparationExecutionAttemptDtos.StartRequest(contact.sessionId(),contact.snapshotId(),approved.approvalId(),contract.approvedFieldPlanId(),hash));
        executionAttempts.stage(contact.applicationId(),contract.executionAuthorizationId(),attempt.attemptId(),PreparationExecutionAttemptDtos.Stage.BROWSER_STARTED);
        executionAttempts.stage(contact.applicationId(),contract.executionAuthorizationId(),attempt.attemptId(),PreparationExecutionAttemptDtos.Stage.PROVIDER_CONTACT_STARTED);
        executionAttempts.localStage(contact.applicationId(),contract.executionAuthorizationId(),attempt.attemptId(),PreparationExecutionAttemptDtos.LocalStage.NAVIGATION_REQUEST);
        var failed=executionAttempts.terminal(contact.applicationId(),contract.executionAuthorizationId(),attempt.attemptId(),new PreparationExecutionAttemptDtos.TerminalRequest(PreparationExecutionAttemptDtos.TerminalStatus.FAILED_AFTER_CONTACT,"NAVIGATION_FAILED",PreparationExecutionAttemptDtos.LocalStage.NAVIGATION_REQUEST,"NAVIGATION_REQUEST_FAILED"));
        assertThat(failed.providerContactStartedAt()).isNotNull();assertThat(failed.providerMutationStartedAt()).isNull();
        assertThat(failed.recoveryEligibility()).isEqualTo(PreparationExecutionAttemptDtos.RecoveryEligibility.REQUIRES_RECONCILIATION_PROVIDER_CONTACT_NO_MUTATION);
      }finally{deleteFixture(contact);}
    }
    @Test void consumedPreV37ExecutionIsAbandonedUncertainWithoutRewritingHistoryAndCanStartFreshLineage(){Fixture fixture=createFixture();try{
        when(plans.get(fixture.applicationId())).thenReturn(plan(fixture,"Sanitized Approved Value"));
        String hash=service.currentPlanHash(fixture.applicationId());var approved=service.approve(fixture.applicationId(),new PreparationApprovalDtos.ApproveRequest(hash,true));
        var contract=execution.authorize(fixture.applicationId(),new PreparationExecutionDtos.ResumeRequest(fixture.sessionId(),approved.approvalId(),hash));
        execution.begin(fixture.applicationId(),contract.executionAuthorizationId(),new PreparationExecutionDtos.BeginRequest(fixture.sessionId(),approved.approvalId(),hash));
        var field=contract.fields().getFirst();fieldPlans.record(fixture.applicationId(),fixture.sessionId(),
            new FieldPreparationDtos.ResultsRequest(List.of(new FieldPreparationDtos.ResultInput(field.id(),
                FieldPreparationResult.Outcome.SKIPPED,"Sanitized historical result",java.time.OffsetDateTime.now()))));
        jdbc.update("update preparation_execution_authorizations set legacy_execution_evidence=true where id=?",contract.executionAuthorizationId());entityManager.clear();
        var request=new LegacyPreparationExecutionReconciliationDtos.Request(true);
        var value=legacyReconciliations.reconcile(fixture.applicationId(),contract.executionAuthorizationId(),request);
        assertThat(value.classification()).isEqualTo("LEGACY_EXECUTION_ABANDONED_UNCERTAIN");
        assertThat(value.authorizationConsumed()).isTrue();assertThat(value.executionAttemptFabricated()).isFalse();
        assertThat(value.observedFieldResultCount()).isEqualTo(1);assertThat(value.sessionState()).isEqualTo("ABANDONED_UNCERTAIN");
        assertThat(legacyReconciliations.reconcile(fixture.applicationId(),contract.executionAuthorizationId(),request).id()).isEqualTo(value.id());
        assertThat(jdbc.queryForObject("select begun_at is not null from preparation_execution_authorizations where id=?",Boolean.class,contract.executionAuthorizationId())).isTrue();
        assertThat(jdbc.queryForObject("select count(*) from preparation_execution_attempts where execution_authorization_id=?",Integer.class,contract.executionAuthorizationId())).isZero();
        assertThat(jdbc.queryForObject("select count(*) from field_preparation_results where plan_item_id=?",Integer.class,field.id())).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from preparation_session_events where session_id=? and event_type='LEGACY_EXECUTION_ABANDONED_UNCERTAIN'",Integer.class,fixture.sessionId())).isEqualTo(1);
        jdbc.update("update job_opportunities set application_url='https://example.test/approval',normalized_application_url='https://example.test/approval' where id=?",fixture.jobId());
        var fresh=preparation.retry(fixture.applicationId());assertThat(fresh.session().previousSessionId()).isEqualTo(fixture.sessionId());
        assertThat(fresh.session().state()).isEqualTo(PreparationEnums.SessionState.INITIALIZED);
        jdbc.update("delete from preparation_session_events where session_id=?",fresh.session().id());
        jdbc.update("delete from application_preparation_sessions where id=?",fresh.session().id());
    }finally{jdbc.update("delete from legacy_preparation_execution_reconciliations where application_id=?",fixture.applicationId());deleteFixture(fixture);}}
    @Test void v37AttemptEvidenceCannotBeReclassifiedAsLegacyUncertain(){Fixture fixture=createFixture();try{
        when(plans.get(fixture.applicationId())).thenReturn(plan(fixture,"Sanitized Approved Value"));
        String hash=service.currentPlanHash(fixture.applicationId());var approved=service.approve(fixture.applicationId(),new PreparationApprovalDtos.ApproveRequest(hash,true));
        var contract=execution.authorize(fixture.applicationId(),new PreparationExecutionDtos.ResumeRequest(fixture.sessionId(),approved.approvalId(),hash));
        execution.begin(fixture.applicationId(),contract.executionAuthorizationId(),new PreparationExecutionDtos.BeginRequest(fixture.sessionId(),approved.approvalId(),hash));
        executionAttempts.start(fixture.applicationId(),contract.executionAuthorizationId(),new PreparationExecutionAttemptDtos.StartRequest(
            fixture.sessionId(),fixture.snapshotId(),approved.approvalId(),contract.approvedFieldPlanId(),hash));
        assertThatThrownBy(()->legacyReconciliations.reconcile(fixture.applicationId(),contract.executionAuthorizationId(),
            new LegacyPreparationExecutionReconciliationDtos.Request(true))).hasMessageContaining("legacy-incomplete");
    }finally{deleteFixture(fixture);}}
    @Test void terminalFieldOnlyAttemptCanBeAbandonedWithoutRewritingAttemptEvidence(){Fixture fixture=createFixture();try{
        when(plans.get(fixture.applicationId())).thenReturn(plan(fixture,"Sanitized Approved Value"));
        String hash=service.currentPlanHash(fixture.applicationId());var approved=service.approve(fixture.applicationId(),new PreparationApprovalDtos.ApproveRequest(hash,true));
        var contract=execution.authorize(fixture.applicationId(),new PreparationExecutionDtos.ResumeRequest(fixture.sessionId(),approved.approvalId(),hash));
        execution.begin(fixture.applicationId(),contract.executionAuthorizationId(),new PreparationExecutionDtos.BeginRequest(fixture.sessionId(),approved.approvalId(),hash));
        var attempt=executionAttempts.start(fixture.applicationId(),contract.executionAuthorizationId(),new PreparationExecutionAttemptDtos.StartRequest(
            fixture.sessionId(),fixture.snapshotId(),approved.approvalId(),contract.approvedFieldPlanId(),hash));
        executionAttempts.stage(fixture.applicationId(),contract.executionAuthorizationId(),attempt.attemptId(),PreparationExecutionAttemptDtos.Stage.BROWSER_STARTED);
        executionAttempts.stage(fixture.applicationId(),contract.executionAuthorizationId(),attempt.attemptId(),PreparationExecutionAttemptDtos.Stage.PROVIDER_CONTACT_STARTED);
        executionAttempts.stage(fixture.applicationId(),contract.executionAuthorizationId(),attempt.attemptId(),PreparationExecutionAttemptDtos.Stage.PROVIDER_MUTATION_STARTED);
        var field=contract.fields().getFirst();fieldPlans.record(fixture.applicationId(),fixture.sessionId(),
            new FieldPreparationDtos.ResultsRequest(List.of(new FieldPreparationDtos.ResultInput(field.id(),
                FieldPreparationResult.Outcome.PREPARED,null,java.time.OffsetDateTime.now()))));
        executionAttempts.terminal(fixture.applicationId(),contract.executionAuthorizationId(),attempt.attemptId(),
            new PreparationExecutionAttemptDtos.TerminalRequest(PreparationExecutionAttemptDtos.TerminalStatus.COMPLETED,null,null,null));
        var value=legacyReconciliations.reconcile(fixture.applicationId(),contract.executionAuthorizationId(),
            new LegacyPreparationExecutionReconciliationDtos.Request(true));
        assertThat(value.classification()).isEqualTo("TERMINAL_FIELD_ONLY_EXECUTION_ABANDONED_UNCERTAIN");
        assertThat(value.sessionState()).isEqualTo("ABANDONED_UNCERTAIN");
        assertThat(jdbc.queryForObject("select count(*) from preparation_execution_attempt_events where attempt_id=? and event_type='COMPLETED'",Integer.class,attempt.attemptId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from field_preparation_results where plan_item_id=? and outcome='PREPARED'",Integer.class,field.id())).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from preparation_session_events where session_id=? and event_type='TERMINAL_FIELD_ONLY_EXECUTION_ABANDONED_UNCERTAIN'",Integer.class,fixture.sessionId())).isEqualTo(1);
    }finally{jdbc.update("delete from legacy_preparation_execution_reconciliations where application_id=?",fixture.applicationId());deleteFixture(fixture);}}
    @Test void submittedApplicationCannotUseLegacyUncertainReconciliation(){Fixture fixture=createFixture();try{
        when(plans.get(fixture.applicationId())).thenReturn(plan(fixture,"Sanitized Approved Value"));
        String hash=service.currentPlanHash(fixture.applicationId());var approved=service.approve(fixture.applicationId(),new PreparationApprovalDtos.ApproveRequest(hash,true));
        var contract=execution.authorize(fixture.applicationId(),new PreparationExecutionDtos.ResumeRequest(fixture.sessionId(),approved.approvalId(),hash));
        execution.begin(fixture.applicationId(),contract.executionAuthorizationId(),new PreparationExecutionDtos.BeginRequest(fixture.sessionId(),approved.approvalId(),hash));
        jdbc.update("update preparation_execution_authorizations set legacy_execution_evidence=true where id=?",contract.executionAuthorizationId());
        jdbc.update("update applications set status='APPLIED',application_date=current_date where id=?",fixture.applicationId());entityManager.clear();
        assertThatThrownBy(()->legacyReconciliations.reconcile(fixture.applicationId(),contract.executionAuthorizationId(),
            new LegacyPreparationExecutionReconciliationDtos.Request(true))).hasMessageContaining("lifecycle");
        assertThat(jdbc.queryForObject("select count(*) from legacy_preparation_execution_reconciliations where application_id=?",Integer.class,fixture.applicationId())).isZero();
    }finally{deleteFixture(fixture);}}
    private Response plan(Fixture f,String value){var items=List.of(new Item(ItemKind.QUESTION,"sanitized-name","Name",true,"TEXT","full_name",MappingState.CONFIRMED,"DERIVED_VERIFIED_VALUE",ItemStatus.READY,false,value,null,null,"Ready",0),new Item(ItemKind.QUESTION,"sanitized-optional","Optional",false,"BOOLEAN",null,MappingState.INTENTIONALLY_UNMAPPED,"NO_TRUSTED_ANSWER",ItemStatus.INTENTIONALLY_UNMAPPED,false,null,null,null,"Untouched",1));return new Response(f.applicationId(),f.snapshotId(),"a".repeat(64),items,new Summary(2,1,1,1,0,1,1,true,List.of()));}
    private Response planWithApplicationApprovedField(Fixture f){var items=List.of(
        new Item(ItemKind.QUESTION,"sanitized-name","Name",true,"TEXT","full_name",MappingState.CONFIRMED,"DERIVED_VERIFIED_VALUE",ItemStatus.READY,false,"Sanitized Approved Value",null,null,"Ready",0),
        new Item(ItemKind.QUESTION,"application-specific-acknowledgement","Application-specific acknowledgement",true,"TEXT",null,MappingState.CONFIRMED,"APPLICATION_APPROVED_ANSWER",ItemStatus.READY,false,"Sanitized application-approved value",null,null,"Ready",1),
        new Item(ItemKind.QUESTION,"sanitized-optional","Optional",false,"BOOLEAN",null,MappingState.INTENTIONALLY_UNMAPPED,"NO_TRUSTED_ANSWER",ItemStatus.INTENTIONALLY_UNMAPPED,false,null,null,null,"Untouched",2));
        return new Response(f.applicationId(),f.snapshotId(),"a".repeat(64),items,new Summary(3,2,1,2,0,2,1,true,List.of()));}
    private Fixture createFixture(){Long job=jdbc.queryForObject("insert into job_opportunities(position_title,remote_type,salary_currency,priority,created_at,updated_at) values('Approval fixture','REMOTE','USD',3,now(),now()) returning id",Long.class);Long app=jdbc.queryForObject("insert into applications(job_opportunity_id,status,cover_letter_needed,created_at,updated_at) values(?,'SAVED',false,now(),now()) returning id",Long.class,job);jdbc.update("insert into application_automation(application_id,state,submission_mode,ats_type,approved_for_prep_at,created_at,updated_at) values(?,'APPROVED_FOR_PREP','PREPARE_ONLY','ASHBY',now(),now(),now())",app);Long target=jdbc.queryForObject("insert into application_form_targets(application_id,normalized_form_url,identity_source,last_confirmed_at,created_at,updated_at) values(?,'https://example.test/approval','USER',now(),now(),now()) returning id",Long.class,app);Long session=jdbc.queryForObject("insert into application_preparation_sessions(application_id,form_target_id,state,started_at,last_progress_at,current_page,checkpoint,checkpoint_snapshot_hash,resume_state,paused_at,created_at,updated_at) values(?,?,'WAITING_FOR_USER',now(),now(),'application','questions-reviewed',repeat('a',64),'PREPARING_FIELDS',now(),now(),now()) returning id",Long.class,app,target);Long snapshot=jdbc.queryForObject("insert into form_observation_snapshots(form_target_id,preparation_session_id,sequence_number,snapshot_fingerprint,observed_at,created_at) values(?,?,1,repeat('a',64),now(),now()) returning id",Long.class,target,session);Long question=jdbc.queryForObject("insert into application_questions(application_id,external_question_key,canonical_question_key,question_text,answer_type,required,classification,status,source,created_at,updated_at) values(?,'sanitized-name','full_name','Name','TEXT',true,'VERIFIED_REUSABLE','UNANSWERED','ATS',now(),now()) returning id",Long.class,app);return new Fixture(job,app,target,session,snapshot,question);}
    private void deleteFixture(Fixture f){jdbc.update("delete from preparation_execution_attempt_events where attempt_id in(select id from preparation_execution_attempts where application_id=?)",f.applicationId());jdbc.update("delete from preparation_execution_attempts where application_id=?",f.applicationId());jdbc.update("delete from preparation_execution_authorizations where application_id=?",f.applicationId());jdbc.update("delete from field_preparation_results where plan_item_id in(select i.id from approved_field_plan_items i join approved_field_plans p on p.id=i.plan_id where p.session_id=?)",f.sessionId());jdbc.update("delete from approved_field_plan_items where plan_id in(select id from approved_field_plans where session_id=?)",f.sessionId());jdbc.update("delete from approved_field_plans where session_id=?",f.sessionId());jdbc.update("delete from preparation_session_events where session_id=?",f.sessionId());jdbc.update("delete from preparation_approval_revocations where approval_id in(select id from preparation_approvals where application_id=?)",f.applicationId());jdbc.update("delete from preparation_approval_items where approval_id in(select id from preparation_approvals where application_id=?)",f.applicationId());jdbc.update("delete from preparation_approvals where application_id=?",f.applicationId());jdbc.update("delete from application_questions where application_id=?",f.applicationId());jdbc.update("delete from form_observation_snapshots where id=?",f.snapshotId());jdbc.update("delete from application_preparation_sessions where id=?",f.sessionId());jdbc.update("delete from application_form_targets where id=?",f.targetId());jdbc.update("delete from application_automation_history where application_id=?",f.applicationId());jdbc.update("delete from application_automation where application_id=?",f.applicationId());jdbc.update("delete from applications where id=?",f.applicationId());jdbc.update("delete from job_opportunities where id=?",f.jobId());}
    private record Fixture(Long jobId,Long applicationId,Long targetId,Long sessionId,Long snapshotId,Long questionId){}
}

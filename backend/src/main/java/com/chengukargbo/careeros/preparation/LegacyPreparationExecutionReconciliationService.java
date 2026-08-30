package com.chengukargbo.careeros.preparation;

import static com.chengukargbo.careeros.preparation.LegacyPreparationExecutionReconciliationDtos.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.chengukargbo.careeros.applications.*;
import com.chengukargbo.careeros.applications.lock.*;
import com.chengukargbo.careeros.automation.*;
import com.chengukargbo.careeros.automation.AutomationEnums.SubmissionMode;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.preparation.PreparationEnums.*;

@Service
@Transactional
class LegacyPreparationExecutionReconciliationService {
    private final ApplicationRepository applications; private final ApplicationPreparationSessionRepository sessions;
    private final PreparationExecutionAuthorizationRepository authorizations; private final PreparationExecutionAttemptRepository attempts;
    private final ApprovedFieldPlanRepository plans; private final FieldPreparationResultRepository results;
    private final SubmissionAuthorizationRepository submissions; private final SubmissionAttemptResultRepository submissionResults;
    private final LegacyPreparationExecutionReconciliationRepository reconciliations;
    private final PreparationSessionEventRepository events; private final ApplicationLockGuard locks;
    private final ApplicationAutomationService automation;
    LegacyPreparationExecutionReconciliationService(ApplicationRepository applications,
        ApplicationPreparationSessionRepository sessions,PreparationExecutionAuthorizationRepository authorizations,
        PreparationExecutionAttemptRepository attempts,ApprovedFieldPlanRepository plans,
        FieldPreparationResultRepository results,SubmissionAuthorizationRepository submissions,
        SubmissionAttemptResultRepository submissionResults,
        LegacyPreparationExecutionReconciliationRepository reconciliations,PreparationSessionEventRepository events,
        ApplicationLockGuard locks,ApplicationAutomationService automation){this.applications=applications;this.sessions=sessions;
        this.authorizations=authorizations;this.attempts=attempts;this.plans=plans;this.results=results;
        this.submissions=submissions;this.submissionResults=submissionResults;this.reconciliations=reconciliations;
        this.events=events;this.locks=locks;this.automation=automation;}

    Response reconcile(Long applicationId,Long authorizationId,Request request){
        var existing=reconciliations.findByExecutionAuthorizationId(authorizationId).orElse(null);
        if(existing!=null){if(!existing.getApplicationId().equals(applicationId))fail("Reconciliation identity mismatch");return response(existing);}
        var authorization=authorizations.findForAttempt(authorizationId).orElseThrow(()->error("Execution authorization not found"));
        if(!authorization.getApplicationId().equals(applicationId))fail("Execution authorization identity mismatch");
        var application=applications.findById(applicationId).orElseThrow(()->new ApplicationNotFoundException(applicationId));
        if(authorization.getBegunAt()==null||!authorization.isLegacyExecutionEvidence()
            ||attempts.findByExecutionAuthorizationId(authorizationId).isPresent())
            fail("Only a consumed legacy-incomplete authorization without V37 attempt evidence can be reconciled");
        if(application.getStatus()!=ApplicationStatus.SAVED||application.getApplicationDate()!=null
            ||locks.state(applicationId)!=ApplicationLockState.NOT_SUBMITTED
            ||automation.get(applicationId).submissionMode()!=SubmissionMode.PREPARE_ONLY)
            fail("Application lifecycle does not permit legacy preparation reconciliation");
        var session=sessions.findForExecution(authorization.getSessionId(),applicationId)
            .orElseThrow(()->error("Preparation session not found"));
        if(session.getState()!=SessionState.PREPARING_FIELDS)fail("Legacy session is not stranded in field preparation");
        var plan=plans.findBySessionId(session.getId()).orElseThrow(()->error("Approved field plan not found"));
        if(submissions.existsBySession_Id(session.getId())||submissionResults.existsByApplicationIdAndStatus(
            applicationId,SubmissionAttemptResult.Status.SUBMISSION_VERIFIED))
            fail("Submission evidence prevents legacy preparation reconciliation");
        int resultCount=results.findByPlanItemPlanIdOrderByPlanItemDisplayOrderAscIdAsc(plan.getId()).size();
        var value=reconciliations.saveAndFlush(new LegacyPreparationExecutionReconciliation(applicationId,
            session.getId(),authorization.getAuthorizedApprovalId(),authorization.getId(),plan.getId(),resultCount));
        session.abandonUncertainLegacyExecution();sessions.saveAndFlush(session);
        events.saveAndFlush(new PreparationSessionEvent(session,EventType.LEGACY_EXECUTION_ABANDONED_UNCERTAIN,false,
            "Historical preparation execution abandoned without asserting provider interaction state",
            session.getCurrentPage(),session.getCurrentQuestion()));
        return response(value);
    }
    @Transactional(readOnly=true) Response get(Long applicationId,Long authorizationId){
        var value=reconciliations.findByExecutionAuthorizationId(authorizationId).orElseThrow(()->error("Legacy reconciliation not found"));
        if(!value.getApplicationId().equals(applicationId))fail("Reconciliation identity mismatch");return response(value);}
    private Response response(LegacyPreparationExecutionReconciliation value){var authorization=authorizations.findById(
        value.getExecutionAuthorizationId()).orElseThrow();var session=sessions.findById(value.getSessionId()).orElseThrow();
        return new Response(value.getId(),value.getApplicationId(),value.getSessionId(),value.getPreparationApprovalId(),
            value.getExecutionAuthorizationId(),value.getApprovedFieldPlanId(),value.getClassification().name(),
            value.getObservedFieldResultCount(),value.getAcknowledgedAt(),session.getState().name(),
            authorization.getBegunAt()!=null,false);}
    private static BusinessValidationException error(String message){return new BusinessValidationException(message);}
    private static void fail(String message){throw error(message);}
}

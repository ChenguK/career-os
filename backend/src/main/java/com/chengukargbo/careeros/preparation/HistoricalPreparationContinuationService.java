package com.chengukargbo.careeros.preparation;

import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.chengukargbo.careeros.applications.*;
import com.chengukargbo.careeros.applications.lock.*;
import com.chengukargbo.careeros.automation.*;
import com.chengukargbo.careeros.automation.AutomationEnums.*;
import com.chengukargbo.careeros.preparation.PreparationApprovalDtos.*;
import com.chengukargbo.careeros.preparation.PreparationWorkflowDtos.*;

/** Read-only decision separating immutable preparation evidence from authority for later continuation work. */
@Service @Transactional(readOnly=true)
public class HistoricalPreparationContinuationService {
    public enum Operation { MATERIAL }
    public enum AnchorMode { ACTIVE_EXECUTION,HISTORICAL_PREPARATION }
    public record Response(boolean eligible,String reasonCode,String reason,AnchorMode anchorMode,Long attemptId,
        Long applicationId,Long sessionId,Long snapshotId,Long preparationApprovalId,Long approvedFieldPlanId,String planHash){}
    private final ApplicationRepository applications;private final ApplicationPreparationSessionRepository sessions;
    private final FormObservationSnapshotRepository snapshots;private final PreparationApprovalService approvalState;
    private final PreparationExecutionAuthorizationRepository authorizations;private final PreparationExecutionAttemptRepository attempts;
    private final PreparationExecutionAttemptEventRepository events;private final ApprovedFieldPlanRepository plans;
    private final ApprovedFieldPlanItemRepository items;private final FieldPreparationResultRepository results;
    private final ApplicationPreparationWorkflowService workflow;private final ApplicationLockGuard locks;
    private final ApplicationAutomationService automation;private final SubmissionAttemptResultRepository submissions;
    HistoricalPreparationContinuationService(ApplicationRepository applications,ApplicationPreparationSessionRepository sessions,
        FormObservationSnapshotRepository snapshots,PreparationApprovalService approvalState,
        PreparationExecutionAuthorizationRepository authorizations,PreparationExecutionAttemptRepository attempts,
        PreparationExecutionAttemptEventRepository events,ApprovedFieldPlanRepository plans,ApprovedFieldPlanItemRepository items,
        FieldPreparationResultRepository results,ApplicationPreparationWorkflowService workflow,ApplicationLockGuard locks,
        ApplicationAutomationService automation,SubmissionAttemptResultRepository submissions){this.applications=applications;this.sessions=sessions;
        this.snapshots=snapshots;this.approvalState=approvalState;this.authorizations=authorizations;this.attempts=attempts;this.events=events;
        this.plans=plans;this.items=items;this.results=results;this.workflow=workflow;this.locks=locks;this.automation=automation;this.submissions=submissions;}

    public Response evaluate(Long applicationId,Long authorizationId,Operation operation){
        var authorization=authorizations.findById(authorizationId).orElse(null);if(authorization==null)return no("AUTHORIZATION_MISSING","Historical execution authorization is unavailable");
        var attempt=attempts.findByExecutionAuthorizationId(authorizationId).orElse(null);if(attempt==null)return no("ATTEMPT_MISSING","Historical preparation attempt is unavailable");
        var application=applications.findById(applicationId).orElse(null);if(application==null||!attempt.getApplicationId().equals(applicationId)||!authorization.getApplicationId().equals(applicationId))return no("APPLICATION_MISMATCH","Application identity does not match");
        if(application.getStatus()!=ApplicationStatus.SAVED||application.getApplicationDate()!=null||locks.state(applicationId)!=ApplicationLockState.NOT_SUBMITTED
            ||automation.get(applicationId).state()!=State.APPROVED_FOR_PREP||automation.get(applicationId).submissionMode()!=SubmissionMode.PREPARE_ONLY
            ||submissions.existsByApplicationIdAndStatus(applicationId,SubmissionAttemptResult.Status.SUBMISSION_VERIFIED))return no("APPLICATION_NOT_CONTINUABLE","Application lifecycle does not permit continuation");
        var session=sessions.findFirstByApplicationIdOrderByCreatedAtDescIdDesc(applicationId).orElse(null);
        if(session==null||!session.getId().equals(attempt.getSessionId())||session.getState()!=PreparationEnums.SessionState.READY_FOR_REVIEW)return no("SESSION_MISMATCH","Current preparation session does not permit continuation");
        var approval=approvalState.status(applicationId);if(approval.status()!=Status.EXECUTED||approval.integrity()!=Integrity.MATCHING||approval.executable()
            ||!Objects.equals(approval.approvalId(),attempt.getPreparationApprovalId())||!Objects.equals(approval.sessionId(),attempt.getSessionId())
            ||!Objects.equals(approval.snapshotId(),attempt.getSnapshotId())||!Objects.equals(approval.approvedPlanHash(),attempt.getPlanHash()))return no("APPROVAL_MISMATCH","Current approval lineage does not match historical preparation");
        var snapshot=snapshots.findFirstByFormTargetApplicationIdOrderBySequenceNumberDesc(applicationId).orElse(null);
        if(snapshot==null||!snapshot.getId().equals(attempt.getSnapshotId())||!Objects.equals(snapshot.getSnapshotFingerprint(),approval.snapshotFingerprint()))return no("SNAPSHOT_MISMATCH","Current snapshot lineage does not match historical preparation");
        var plan=plans.findBySessionId(session.getId()).orElse(null);if(plan==null||!plan.getId().equals(attempt.getFieldPlanId()))return no("PLAN_MISMATCH","Approved field plan does not match historical preparation");
        var latestAuthorization=authorizations.findFirstBySessionIdAndResultOrderByOccurredAtDescIdDesc(session.getId(),PreparationExecutionAuthorization.Result.AUTHORIZED).orElse(null);
        var orderedAttempts=attempts.findBySessionIdOrderByStartedAtDescIdDesc(session.getId());if(latestAuthorization==null||!latestAuthorization.getId().equals(authorizationId)||orderedAttempts.isEmpty()||!orderedAttempts.getFirst().getId().equals(attempt.getId()))return no("EVIDENCE_SUPERSEDED","Newer preparation evidence supersedes this attempt");
        var fieldItems=items.findByPlanIdOrderByDisplayOrderAscIdAsc(plan.getId());var fieldResults=results.findByPlanItemPlanIdOrderByPlanItemDisplayOrderAscIdAsc(plan.getId());
        if(fieldItems.isEmpty()||fieldResults.size()!=fieldItems.size()||fieldResults.stream().anyMatch(r->r.getOutcome()!=FieldPreparationResult.Outcome.PREPARED))return no("FIELDS_INCOMPLETE","Every approved field must have PREPARED evidence");
        var run=workflow.get(applicationId);if(operation!=Operation.MATERIAL||run.state()!=WorkflowState.WAITING_FOR_MATERIAL||run.nextAction()!=NextAction.MATERIAL_UPLOAD_AUTHORIZATION_REQUIRED)return no("WORKFLOW_MISMATCH","Current workflow does not permit material continuation");
        var history=events.findByAttemptIdOrderByOccurredAtAscIdAsc(attempt.getId());var terminal=history.stream().filter(e->Set.of(PreparationExecutionAttemptEvent.Type.COMPLETED,PreparationExecutionAttemptEvent.Type.FAILED_LOCAL,PreparationExecutionAttemptEvent.Type.FAILED_AFTER_CONTACT,PreparationExecutionAttemptEvent.Type.FAILED_AFTER_MUTATION,PreparationExecutionAttemptEvent.Type.FAILED_BEFORE_PROVIDER,PreparationExecutionAttemptEvent.Type.FAILED_AFTER_PROVIDER).contains(e.getEventType())).findFirst().orElse(null);
        if(terminal==null)return yes(AnchorMode.ACTIVE_EXECUTION,attempt,applicationId);
        boolean usable=terminal.getEventType()==PreparationExecutionAttemptEvent.Type.FAILED_AFTER_MUTATION
            &&"SUPERVISED_CONTINUATION_FAILED".equals(terminal.getSafeFailureClassification())
            &&has(history,PreparationExecutionAttemptEvent.Type.PROVIDER_CONTACT_STARTED)&&has(history,PreparationExecutionAttemptEvent.Type.PROVIDER_MUTATION_STARTED)
            &&has(history,PreparationExecutionAttemptEvent.Type.FIELD_PREPARATION_COMPLETED)&&!has(history,PreparationExecutionAttemptEvent.Type.MATERIAL_INTERACTION_STARTED);
        return usable?yes(AnchorMode.HISTORICAL_PREPARATION,attempt,applicationId):no("HISTORICAL_EVIDENCE_INELIGIBLE","Terminal attempt does not contain eligible completed preparation evidence");
    }
    private static boolean has(List<PreparationExecutionAttemptEvent> values,PreparationExecutionAttemptEvent.Type type){return values.stream().anyMatch(e->e.getEventType()==type);}
    private Response yes(AnchorMode mode,PreparationExecutionAttempt a,Long app){return new Response(true,null,null,mode,a.getId(),app,a.getSessionId(),a.getSnapshotId(),a.getPreparationApprovalId(),a.getFieldPlanId(),a.getPlanHash());}
    private Response no(String code,String reason){return new Response(false,code,reason,null,null,null,null,null,null,null,null);}
}

package com.chengukargbo.careeros.preparation;

import java.time.OffsetDateTime;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.chengukargbo.careeros.applications.*;
import com.chengukargbo.careeros.applications.lock.*;
import com.chengukargbo.careeros.automation.*;
import com.chengukargbo.careeros.automation.AutomationEnums.*;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.materials.*;
import com.chengukargbo.careeros.preparation.PreparationEnums.SessionState;

@Service @Transactional
public class MaterialUploadAuthorizationService {
    /** Produced only by a future provider-control diagnostic, never by an API request. */
    public record VerifiedUploadControl(String provider,String externalId) {}
    private final ApplicationRepository applications;private final ApplicationPreparationSessionRepository sessions;
    private final PreparationApprovalRepository approvals;private final CareerMaterialRepository materials;
    private final MaterialContentVerificationService verification;private final MaterialUploadAuthorizationRepository authorizations;
    private final ApplicationLockGuard locks;private final ApplicationAutomationService automation;
    public MaterialUploadAuthorizationService(ApplicationRepository applications,
        ApplicationPreparationSessionRepository sessions,PreparationApprovalRepository approvals,
        CareerMaterialRepository materials,MaterialContentVerificationService verification,
        MaterialUploadAuthorizationRepository authorizations,ApplicationLockGuard locks,
        ApplicationAutomationService automation){this.applications=applications;this.sessions=sessions;
        this.approvals=approvals;this.materials=materials;this.verification=verification;
        this.authorizations=authorizations;this.locks=locks;this.automation=automation;}

    MaterialUploadAuthorization authorize(Long applicationId,Long sessionId,Long approvalId,
        Long approvalItemId,Long materialId,VerifiedUploadControl control){
        Application application=applications.findById(applicationId).orElseThrow(()->error("Application not found"));
        if(application.getStatus()!=ApplicationStatus.SAVED||application.getApplicationDate()!=null)
            throw error("Only an unsubmitted SAVED application can authorize resume upload");
        if(locks.state(applicationId)!=ApplicationLockState.NOT_SUBMITTED)throw error("Application lock does not permit upload");
        var permission=automation.get(applicationId);if(permission.state()!=State.APPROVED_FOR_PREP
            ||permission.submissionMode()!=SubmissionMode.PREPARE_ONLY)throw error("Automation permission does not permit upload preparation");
        var session=sessions.findByIdAndApplicationId(sessionId,applicationId).orElseThrow(()->error("Preparation session not found"));
        if(session.getState()!=SessionState.READY_FOR_REVIEW)throw error("Session is not ready for manual-review continuation");
        var approval=approvals.findById(approvalId).orElseThrow(()->error("Preparation approval not found"));
        if(!approval.getApplication().getId().equals(applicationId)||!approval.getSession().getId().equals(sessionId))
            throw error("Preparation approval identity is invalid");
        var item=approval.getItems().stream().filter(i->i.getId().equals(approvalItemId)).findFirst()
            .orElseThrow(()->error("Approved material item not found"));
        if(!"UPLOAD".equals(item.getItemKind())||!"RESUME".equals(item.getMaterialType())
            ||!item.getMaterialId().equals(materialId)||!item.getExternalId().equals(control.externalId()))
            throw error("Approved material identity does not match upload control");
        CareerMaterial material=materials.findById(materialId).orElseThrow(()->error("Career material not found"));
        if(material.getContentSha256()==null)throw error("Career material requires a verified content digest");
        var verified=verification.verify(new MaterialContentVerificationService.Expected(materialId,
            material.getStorageKey(),material.getFileSize(),material.getContentSha256()));
        if(!verified.verified())throw error("Career material content identity could not be verified: "+verified.status());
        OffsetDateTime issued=OffsetDateTime.now();
        return authorizations.saveAndFlush(new MaterialUploadAuthorization(application,session,approval.getSnapshot(),
            approval,approvalItemId,session.getFormTarget(),control.provider(),control.externalId(),material,issued,issued.plusMinutes(10)));
    }
    private static BusinessValidationException error(String message){return new BusinessValidationException(message);}
}

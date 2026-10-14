package com.chengukargbo.careeros.preparation;

import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import com.chengukargbo.careeros.applications.ApplicationRepository;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.materials.CareerMaterialRepository;
import com.chengukargbo.careeros.materials.MaterialContentVerificationService;
import com.chengukargbo.careeros.writing.ApplicationCoverLetterSelectionService;

/** Disclosure is not permission. This projection never creates authority or starts a worker. */
@Service
@Transactional(readOnly=true)
public class ProviderUploadReadinessService {
    public record Document(Long materialId,String materialType,String filename,long bytes,String sha256,boolean verified) {}
    public record Blocker(String code,String message) {}
    public record Assessment(Long applicationId,String employer,String destinationUrl,String provider,
        Long preparationApprovalId,List<Document> documents,boolean canAuthorize,List<Blocker> blockers) {}
    private final ApplicationRepository applications;
    private final PreparationApprovalRepository approvals;
    private final PreparationApprovalService approvalStatus;
    private final CareerMaterialRepository materials;
    private final MaterialContentVerificationService verification;
    private final ApplicationCoverLetterSelectionService coverLetters;
    private final MaterialUploadAuthorizationService uploads;

    public ProviderUploadReadinessService(ApplicationRepository applications,PreparationApprovalRepository approvals,
        PreparationApprovalService approvalStatus,CareerMaterialRepository materials,
        MaterialContentVerificationService verification,ApplicationCoverLetterSelectionService coverLetters,
        MaterialUploadAuthorizationService uploads){this.applications=applications;this.approvals=approvals;
        this.approvalStatus=approvalStatus;this.materials=materials;this.verification=verification;
        this.coverLetters=coverLetters;this.uploads=uploads;}

    public Assessment get(Long applicationId){
        var application=applications.findById(applicationId).orElseThrow(()->new BusinessValidationException("Application not found"));
        var approval=approvals.findFirstByApplicationIdOrderByVersionNumberDescIdDesc(applicationId).orElse(null);
        var documents=new ArrayList<Document>();var blockers=new ArrayList<Blocker>();
        String destination=approval==null?null:approval.getSession().getFormTarget().getNormalizedFormUrl();
        // A host is disclosed as a host, not asserted to be an adapter identity.
        String provider=null;
        if(destination!=null)try{provider=java.net.URI.create(destination).getHost();}catch(IllegalArgumentException ignored){}
        if(approval==null)blockers.add(new Blocker("PREPARATION_APPROVAL_MISSING","CareerOS needs a current preparation approval before it can offer employer upload."));
        else {
            var status=approvalStatus.status(applicationId);
            if(status.status()!=PreparationApprovalDtos.Status.CURRENT&&status.status()!=PreparationApprovalDtos.Status.EXECUTED)
                blockers.add(new Blocker("PREPARATION_APPROVAL_NOT_CURRENT","The preparation approval needs reconciliation. Your saved answers and documents are preserved."));
            for(var item:approval.getItems().stream().filter(i->"UPLOAD".equals(i.getItemKind())&&i.getMaterialId()!=null).toList()){
                var material=materials.findById(item.getMaterialId()).orElse(null);
                if(material==null){blockers.add(new Blocker("MATERIAL_UNAVAILABLE","An approved document is no longer available. No upload was started."));continue;}
                boolean verified=material.isActive()&&material.getDeletedAt()==null
                    &&Objects.equals(item.getMaterialStorageKey(),material.getStorageKey())
                    &&Objects.equals(item.getMaterialFileSize(),material.getFileSize())
                    &&item.getMaterialUpdatedAt()!=null&&item.getMaterialUpdatedAt().toInstant().equals(material.getUpdatedAt().toInstant());
                String filename=material.getOriginalFilename();
                if("RESUME".equals(item.getMaterialType()))verified&=application.getResumeMaterial()!=null&&Objects.equals(application.getResumeMaterial().getId(),material.getId());
                else if("COVER_LETTER".equals(item.getMaterialType())){
                    var selected=coverLetters.current(applicationId,null,Math.max(1L,material.getFileSize()));
                    verified&=selected.ready()&&Objects.equals(selected.materialId(),material.getId());
                    if(Objects.equals(selected.materialId(),material.getId()))filename=selected.deliveryFilename();
                }else verified=false;
                verified&=verification.verify(new MaterialContentVerificationService.Expected(material.getId(),material.getStorageKey(),material.getFileSize(),material.getContentSha256())).verified();
                documents.add(new Document(material.getId(),item.getMaterialType(),filename,material.getFileSize(),material.getContentSha256(),verified));
                if(!verified)blockers.add(new Blocker("MATERIAL_CHANGED","An approved document no longer matches the current selection or stored file. Refresh and review the selection before authorizing upload."));
            }
        }
        if(documents.isEmpty())blockers.add(new Blocker("UPLOAD_SCOPE_EMPTY","No selected documents are available for employer upload."));
        var eligibility=uploads.eligibility(applicationId);
        if(!eligibility.eligible())blockers.add(new Blocker(eligibility.reasonCode(),explain(eligibility.reasonCode())));
        else provider=eligibility.provider();
        // Existing continuation mints restoration authority and uploads internally. It is not
        // an upload-only dispatcher. Never advertise it as a narrow applicant upload action.
        blockers.add(new Blocker("SCOPED_UPLOAD_DISPATCH_UNAVAILABLE","CareerOS cannot yet continue this preparation state using upload-only permission. Your documents remain ready in CareerOS. No upload has started; you do not need to repeat your answers or select the documents again."));
        return new Assessment(applicationId,application.getJobOpportunity().getCompany().getName(),destination,provider,
            approval==null?null:approval.getId(),List.copyOf(documents),false,List.copyOf(blockers));
    }
    static String explain(String code){return switch(code==null?"":code){
        case "AUTOMATION_PERMISSION" -> "CareerOS has not reconciled provider preparation with your completed local preparation. Upload is unavailable until CareerOS resolves that state.";
        case "SESSION_NOT_READY_FOR_REVIEW","EXECUTION_IDENTITY_MISSING","EXECUTION_NOT_BEGUN","FIELD_PREPARATION_INCOMPLETE" -> "The employer-side preparation session is not ready for document upload. CareerOS must establish that session without repeating your completed local work.";
        case "PROVIDER_CAPABILITY_UNSUPPORTED","PROVIDER_IDENTITY_MISSING" -> "CareerOS has not verified a supported upload path for this employer form.";
        default -> "CareerOS could not verify safe upload readiness. Your selected documents are preserved; no upload has started.";
    };}
}

@RestController
@RequestMapping("/api/applications/{applicationId}/needs-you/provider-upload")
class ProviderUploadReadinessController {
    private final ProviderUploadReadinessService service;
    ProviderUploadReadinessController(ProviderUploadReadinessService service){this.service=service;}
    @GetMapping ProviderUploadReadinessService.Assessment get(@PathVariable Long applicationId){return service.get(applicationId);}
}

package com.chengukargbo.careeros.preparation;

import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.context.ApplicationEventPublisher;
import com.chengukargbo.careeros.applications.*;
import com.chengukargbo.careeros.applications.lock.ApplicationLockGuard;
import com.chengukargbo.careeros.materials.*;
import com.chengukargbo.careeros.profile.*;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.automation.PreparationReadinessChanged;

/** Applicant selection over the existing application resume pointer, not a second inventory. */
@Service
@Transactional(readOnly=true)
public class ApplicationResumeSelectionService {
    public record Choice(Long id,String filename,String mimeType,long bytes,String source,
        java.time.OffsetDateTime createdAt,boolean selected,boolean eligible,String issue) {}
    public record Packet(Long applicationId,Long selectedMaterialId,boolean ready,
        String acceptedFormats,Long maximumBytes,List<Choice> choices) {}
    public record Select(Long materialId,Long expectedMaterialId,boolean confirmed) {}
    private final ApplicationRepository applications;
    private final ApplicantProfileRepository profiles;
    private final CareerMaterialRepository materials;
    private final MaterialContentVerificationService integrity;
    private final FormObservationSnapshotRepository snapshots;
    private final ObservedMaterialRequirementRepository requirements;
    private final ApplicationLockGuard locks;
    private final JdbcTemplate jdbc;
    private final ApplicationEventPublisher events;
    public ApplicationResumeSelectionService(ApplicationRepository a,ApplicantProfileRepository p,
        CareerMaterialRepository m,MaterialContentVerificationService i,FormObservationSnapshotRepository s,
        ObservedMaterialRequirementRepository r,ApplicationLockGuard l,JdbcTemplate j,ApplicationEventPublisher e){
        applications=a;profiles=p;materials=m;integrity=i;snapshots=s;requirements=r;locks=l;jdbc=j;events=e;
    }
    private List<ObservedMaterialRequirement> fields(Long app){return snapshots.findFirstByFormTargetApplicationIdOrderBySequenceNumberDesc(app)
        .map(s->requirements.findBySnapshotIdOrderByDisplayOrderAscExternalFieldIdAsc(s.getId()).stream()
            .filter(r->r.getMaterialType()==PreparationEnums.MaterialType.RESUME).toList()).orElse(List.of());}
    public Packet current(Long app){Application application=applications.findById(app).orElseThrow(()->new ApplicationNotFoundException(app));
        var profile=profiles.findByProfileKey(ApplicantProfile.PRIMARY_PROFILE_KEY).orElseThrow(()->new BusinessValidationException("Applicant profile is missing"));
        Long selected=application.getResumeMaterial()==null?null:application.getResumeMaterial().getId();
        var fields=fields(app);
        var choices=materials.findByApplicantProfileIdOrderByActiveDescDisplayNameAscIdAsc(profile.getId()).stream()
            .filter(m->m.getMaterialType()==CareerMaterial.MaterialType.RESUME)
            .filter(m->m.isActive()||Objects.equals(selected,m.getId()))
            .map(m->{String issue=issue(app,m,fields);return new Choice(m.getId(),m.getOriginalFilename(),m.getMimeType(),m.getFileSize(),"Applicant-provided résumé",m.getCreatedAt(),Objects.equals(selected,m.getId()),issue==null,issue);}).toList();
        String accepts=fields.stream().map(ObservedMaterialRequirement::getAcceptTypes).filter(Objects::nonNull).filter(v->!v.isBlank()).distinct().reduce((a,b)->a+"; "+b).orElse("PDF or DOCX (CareerOS library formats; employer restrictions not recorded)");
        return new Packet(app,selected,choices.stream().anyMatch(c->c.selected()&&c.eligible()),accepts,null,choices);
    }
    private String issue(Long app,CareerMaterial m,List<ObservedMaterialRequirement> fields){
        if(!m.isActive()||m.getDeletedAt()!=null)return "Résumé is archived or deleted.";
        if(m.getApplication()!=null&&!Objects.equals(app,m.getApplication().getId()))return "Résumé belongs to another application.";
        if(!Set.of("application/pdf","application/vnd.openxmlformats-officedocument.wordprocessingml.document").contains(m.getMimeType()))return "Unsupported résumé format.";
        if(fields.stream().anyMatch(f->!MaterialFileCompatibility.accepts(f.getAcceptTypes(),m.getOriginalFilename(),m.getMimeType())))return "File format does not meet the employer's résumé field requirements.";
        var verified=integrity.verify(new MaterialContentVerificationService.Expected(m.getId(),m.getStorageKey(),m.getFileSize(),m.getContentSha256()));
        return verified.verified()?null:"Stored résumé integrity could not be verified ("+verified.status()+").";
    }
    @Transactional
    public Packet select(Long app,Select request){
        var application=applications.lockForMaterialSelectionById(app).orElseThrow(()->new ApplicationNotFoundException(app));
        locks.requireMaterialChange(app);
        if(application.getStatus()!=ApplicationStatus.SAVED&&application.getStatus()!=ApplicationStatus.PREPARING)throw new BusinessValidationException("This application no longer accepts preparation material changes");
        Long previous=application.getResumeMaterial()==null?null:application.getResumeMaterial().getId();
        if(!Objects.equals(previous,request.expectedMaterialId()))throw new BusinessValidationException("Résumé selection changed. Refresh before confirming.");
        if(!request.confirmed())throw new BusinessValidationException("Confirm the résumé selection first");
        var choice=current(app).choices().stream().filter(c->Objects.equals(c.id(),request.materialId())).findFirst().orElseThrow(()->new BusinessValidationException("Résumé is not available for this applicant"));
        if(!choice.eligible())throw new BusinessValidationException(choice.issue());
        if(!Objects.equals(previous,request.materialId())){
            application.selectResumeMaterial(materials.findById(request.materialId()).orElseThrow());applications.saveAndFlush(application);
            jdbc.update("insert into application_resume_selection_events(application_id,previous_material_id,selected_material_id) values(?,?,?)",app,previous,request.materialId());
            events.publishEvent(PreparationReadinessChanged.application(app));
        }
        return current(app);
    }
}

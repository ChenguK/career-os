package com.chengukargbo.careeros.preparation;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.chengukargbo.careeros.applications.*;
import com.chengukargbo.careeros.materials.CareerMaterial;
import com.chengukargbo.careeros.profile.*;

@Service
@Transactional(readOnly = true)
public class ObservedMaterialReadinessService {
    private final FormObservationSnapshotRepository snapshots; private final ObservedMaterialRequirementRepository requirements;
    private final ApplicationRepository applications; private final ApplicantProfileRepository profiles;
    public ObservedMaterialReadinessService(FormObservationSnapshotRepository s,ObservedMaterialRequirementRepository r,ApplicationRepository a,ApplicantProfileRepository p){snapshots=s;requirements=r;applications=a;profiles=p;}
    public long unresolvedRequired(Long applicationId){return snapshots.findFirstByFormTargetApplicationIdOrderBySequenceNumberDesc(applicationId).map(snapshot->requirements.findBySnapshotIdOrderByDisplayOrderAscExternalFieldIdAsc(snapshot.getId()).stream().filter(ObservedMaterialRequirement::isRequired).filter(r->!available(applicationId,r)).count()).orElse(0L);}
    public MaterialAuthority authority(Long applicationId,ObservedMaterialRequirement requirement){if(requirement.getMaterialType()!=PreparationEnums.MaterialType.RESUME)return new MaterialAuthority(false,null,null,"NO_SUPPORTED_ARTIFACT");CareerMaterial selected=applications.findById(applicationId).map(Application::getResumeMaterial).filter(CareerMaterial::isActive).orElse(null);if(selected!=null)return new MaterialAuthority(true,selected.getId(),selected.getDisplayName(),"APPLICATION_SELECTION");CareerMaterial fallback=profiles.findByProfileKey(ApplicantProfile.PRIMARY_PROFILE_KEY).map(ApplicantProfile::getDefaultResumeMaterial).filter(CareerMaterial::isActive).orElse(null);return fallback==null?new MaterialAuthority(false,null,null,"NO_TRUSTED_ARTIFACT"):new MaterialAuthority(true,fallback.getId(),fallback.getDisplayName(),"PROFILE_DEFAULT");}
    private boolean available(Long applicationId,ObservedMaterialRequirement requirement){return authority(applicationId,requirement).available();}
    public record MaterialAuthority(boolean available,Long materialId,String displayName,String source) {}
}

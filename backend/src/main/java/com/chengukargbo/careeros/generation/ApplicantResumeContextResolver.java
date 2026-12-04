package com.chengukargbo.careeros.generation;

import com.chengukargbo.careeros.applications.Application;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.materials.CareerMaterial;
import com.chengukargbo.careeros.profile.*;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ApplicantResumeContextResolver {
    private final ApplicantProfileRepository profiles;
    private final com.chengukargbo.careeros.materials.CareerMaterialRepository materials;

    @org.springframework.beans.factory.annotation.Autowired
    public ApplicantResumeContextResolver(
            ApplicantProfileRepository p,
            com.chengukargbo.careeros.materials.CareerMaterialRepository m) {
        profiles = p;
        materials = m;
    }

    public ApplicantResumeContextResolver(ApplicantProfileRepository p) {
        this(p, null);
    }

    /** Factual authority is separate from a frozen application/upload material selection. */
    @Transactional(readOnly = true)
    public CareerMaterial resolve(Application app) {
        ApplicantProfile p =
                profiles.findByProfileKey(ApplicantProfile.PRIMARY_PROFILE_KEY)
                        .filter(ApplicantProfile::isVerified)
                        .orElseThrow(
                                () ->
                                        new BusinessValidationException(
                                                "A verified Applicant Profile is required"));
        CareerMaterial m = p.getDefaultResumeMaterial();
        if (m == null && materials != null) {
            var active =
                    materials
                            .findByApplicantProfileIdOrderByActiveDescDisplayNameAscIdAsc(p.getId())
                            .stream()
                            .filter(
                                    v ->
                                            v.isActive()
                                                    && v.getMaterialType()
                                                            == CareerMaterial.MaterialType.RESUME)
                            .toList();
            if (active.size() == 1) {
                m = active.getFirst();
            } else if (active.size() > 1) {
                throw new BusinessValidationException(
                        "Choose a profile-default résumé: multiple active résumé versions cannot establish one current authority");
            }
        }
        if (m == null) {
            m = app.getResumeMaterial();
        }
        if (m == null) {
            throw new BusinessValidationException(
                    "Select a profile-default resume for trusted applicant context");
        }
        if (m.getMaterialType() != CareerMaterial.MaterialType.RESUME
                || !m.isActive()
                || m.getContentSha256() == null
                || !m.getContentSha256().matches("[a-f0-9]{64}")) {
            throw new BusinessValidationException(
                    "The applicant-context resume must be active and digest-bound");
        }
        if (!m.getApplicantProfile().getId().equals(p.getId())) {
            throw new BusinessValidationException(
                    "The applicant-context resume does not belong to the verified profile");
        }
        return m;
    }
}

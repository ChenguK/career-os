package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.applications.*;
import com.chengukargbo.careeros.materials.*;
import com.chengukargbo.careeros.profile.*;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;

@Service
@Transactional
public class ObservedMaterialReadinessService {
    private final FormObservationSnapshotRepository snapshots;
    private final ObservedMaterialRequirementRepository requirements;
    private final ApplicationRepository applications;
    private final ApplicantProfileRepository profiles;
    private final GeneratedCoverLetterService coverLetters;
    private com.chengukargbo.careeros.writing.ApplicationCoverLetterSelectionService selections;
    private ApplicationResumeSelectionService resumes;

    @Autowired
    void setResumes(ApplicationResumeSelectionService value) {
        resumes = value;
    }

    @Autowired
    void setSelections(
            com.chengukargbo.careeros.writing.ApplicationCoverLetterSelectionService value) {
        selections = value;
    }

    @Autowired
    public ObservedMaterialReadinessService(
            FormObservationSnapshotRepository s,
            ObservedMaterialRequirementRepository r,
            ApplicationRepository a,
            ApplicantProfileRepository p,
            GeneratedCoverLetterService c) {
        snapshots = s;
        requirements = r;
        applications = a;
        profiles = p;
        coverLetters = c;
    }

    public ObservedMaterialReadinessService(
            FormObservationSnapshotRepository s,
            ObservedMaterialRequirementRepository r,
            ApplicationRepository a,
            ApplicantProfileRepository p) {
        this(s, r, a, p, null);
    }

    public boolean effectiveRequired(ObservedMaterialRequirement requirement) {
        return requirement.isRequired();
    }

    public long unresolvedRequired(Long applicationId) {
        return snapshots
                .findFirstByFormTargetApplicationIdOrderBySequenceNumberDesc(applicationId)
                .map(
                        snapshot ->
                                requirements
                                        .findBySnapshotIdOrderByDisplayOrderAscExternalFieldIdAsc(
                                                snapshot.getId())
                                        .stream()
                                        .filter(this::effectiveRequired)
                                        .filter(r -> !available(applicationId, r))
                                        .count())
                .orElse(0L);
    }

    public MaterialAuthority authority(
            Long applicationId, ObservedMaterialRequirement requirement) {
        if (requirement.getMaterialType() == PreparationEnums.MaterialType.COVER_LETTER) {
            return readinessAuthority(applicationId, requirement);
        }
        if (requirement.getMaterialType() != PreparationEnums.MaterialType.RESUME) {
            return new MaterialAuthority(false, null, null, "NO_SUPPORTED_ARTIFACT");
        }
        if (resumes != null) {
            var packet = resumes.current(applicationId);
            var selected =
                    packet.choices().stream()
                            .filter(ApplicationResumeSelectionService.Choice::selected)
                            .findFirst();
            return new MaterialAuthority(
                    packet.ready(),
                    packet.selectedMaterialId(),
                    selected.map(ApplicationResumeSelectionService.Choice::filename).orElse(null),
                    packet.selectedMaterialId() == null
                            ? "NO_APPLICATION_SELECTION"
                            : "APPLICATION_SELECTION");
        }
        CareerMaterial selected =
                applications
                        .findById(applicationId)
                        .map(Application::getResumeMaterial)
                        .filter(CareerMaterial::isActive)
                        .orElse(null);
        if (selected != null) {
            return new MaterialAuthority(
                    true, selected.getId(), selected.getDisplayName(), "APPLICATION_SELECTION");
        }
        CareerMaterial fallback =
                profiles.findByProfileKey(ApplicantProfile.PRIMARY_PROFILE_KEY)
                        .map(ApplicantProfile::getDefaultResumeMaterial)
                        .filter(CareerMaterial::isActive)
                        .orElse(null);
        return fallback == null
                ? new MaterialAuthority(false, null, null, "NO_TRUSTED_ARTIFACT")
                : new MaterialAuthority(
                        true, fallback.getId(), fallback.getDisplayName(), "PROFILE_DEFAULT");
    }

    /** Snapshot/readiness reconciliation must never perform generation or catch a poisoned
     * generation transaction. Execution-time generation remains a separate existing contract. */
    public MaterialAuthority readinessAuthority(
            Long applicationId, ObservedMaterialRequirement requirement) {
        if (requirement.getMaterialType() != PreparationEnums.MaterialType.COVER_LETTER) {
            return authority(applicationId, requirement);
        }
        if (selections != null) {
            var selected =
                    selections.current(
                            applicationId,
                            requirement.getAcceptTypes(),
                            HumanCoverLetterService.MAXIMUM_BYTES);
            return new MaterialAuthority(
                    selected.ready(),
                    selected.materialId(),
                    selected.deliveryFilename(),
                    selected.source());
        }
        if (coverLetters == null) {
            return new MaterialAuthority(false, null, null, "NO_SUPPORTED_ARTIFACT");
        }
        String accepts = requirement.getAcceptTypes();
        if (accepts != null
                && !accepts.isBlank()
                && Arrays.stream(accepts.split(","))
                        .map(String::trim)
                        .noneMatch(
                                v ->
                                        v.equalsIgnoreCase(".pdf")
                                                || v.equalsIgnoreCase("application/pdf")
                                                || v.equalsIgnoreCase(".docx")
                                                || v.equalsIgnoreCase(
                                                        "application/vnd.openxmlformats-officedocument.wordprocessingml.document")
                                                || v.equals("*/*"))) {
            return new MaterialAuthority(false, null, null, "BLOCKED_MATERIAL_CAPABILITY");
        }
        return coverLetters
                .currentArtifact(applicationId)
                .filter(
                        m ->
                                accepts == null
                                        || accepts.isBlank()
                                        || Arrays.stream(accepts.split(","))
                                                .map(String::trim)
                                                .anyMatch(
                                                        v ->
                                                                v.equals("*/*")
                                                                        || v.equalsIgnoreCase(
                                                                                m.getMimeType())
                                                                        || v.equalsIgnoreCase(
                                                                                "."
                                                                                        + m.getOriginalFilename()
                                                                                                .substring(
                                                                                                        m.getOriginalFilename()
                                                                                                                        .lastIndexOf(
                                                                                                                                '.')
                                                                                                                + 1))))
                .map(
                        m ->
                                new MaterialAuthority(
                                        true,
                                        m.getId(),
                                        m.getOriginalFilename(),
                                        "APPLICATION_GENERATED"))
                .orElseGet(
                        () ->
                                new MaterialAuthority(
                                        false, null, null, "NO_CURRENT_COVER_LETTER_ARTIFACT"));
    }

    private boolean available(Long applicationId, ObservedMaterialRequirement requirement) {
        return readinessAuthority(applicationId, requirement).available();
    }

    public record MaterialAuthority(
            boolean available, Long materialId, String displayName, String source) {}
}

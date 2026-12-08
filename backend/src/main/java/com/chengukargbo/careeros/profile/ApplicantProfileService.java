package com.chengukargbo.careeros.profile;

import com.chengukargbo.careeros.automation.PreparationReadinessChanged;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.jobs.RemoteType;
import com.chengukargbo.careeros.profile.dto.ApplicantProfileRequest;
import com.chengukargbo.careeros.profile.dto.ApplicantProfileResponse;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

@Service
@Transactional
public class ApplicantProfileService {

    private final ApplicantProfileRepository profileRepository;
    private final ApplicationEventPublisher events;
    private final ApplicantProfileVersionRepository versions;
    private final ObjectMapper objectMapper;

    @Autowired
    public ApplicantProfileService(
            ApplicantProfileRepository profileRepository,
            ApplicationEventPublisher events,
            ApplicantProfileVersionRepository versions,
            ObjectMapper objectMapper) {
        this.profileRepository = profileRepository;
        this.events = events;
        this.versions = versions;
        this.objectMapper = objectMapper;
    }

    public ApplicantProfileService(
            ApplicantProfileRepository repository, ApplicationEventPublisher events) {
        this(repository, events, null, new ObjectMapper());
    }

    @Transactional(readOnly = true)
    public ApplicantProfileResponse findCurrent() {
        return profileRepository
                .findByProfileKey(ApplicantProfile.PRIMARY_PROFILE_KEY)
                .map(ApplicantProfileResponse::from)
                .orElseGet(ApplicantProfileResponse::empty);
    }

    public ApplicantProfileResponse save(ApplicantProfileRequest request) {
        var today = java.time.LocalDate.now(java.time.ZoneOffset.UTC);
        if (request.dateOfBirth() != null
                && (request.dateOfBirth().isAfter(today)
                        || request.dateOfBirth().isBefore(today.minusYears(130)))) {
            throw new BusinessValidationException(
                    "Date of birth must be a valid date within the past 130 years.");
        }
        ApplicantProfile profile =
                profileRepository
                        .findByProfileKey(ApplicantProfile.PRIMARY_PROFILE_KEY)
                        .orElse(null);

        if (profile == null) {
            profile = create(request);
        } else {
            update(profile, request);
        }

        profile.setDateOfBirth(request.dateOfBirth());
        ApplicantProfile saved = verifyAndPersist(profile);
        ApplicantProfileResponse response = ApplicantProfileResponse.from(saved);
        preserveAuthorityVersion(saved, response);
        events.publishEvent(PreparationReadinessChanged.allApplications());
        return response;
    }

    private void preserveAuthorityVersion(
            ApplicantProfile profile, ApplicantProfileResponse response) {
        if (versions == null) {
            return;
        }
        try {
            String json = objectMapper.writeValueAsString(response);
            String hash =
                    HexFormat.of()
                            .formatHex(
                                    MessageDigest.getInstance("SHA-256")
                                            .digest(json.getBytes(StandardCharsets.UTF_8)));
            versions.save(
                    new ApplicantProfileVersion(
                            profile.getId(),
                            Math.toIntExact(
                                    versions.countByApplicantProfileId(profile.getId()) + 1),
                            hash,
                            json,
                            profile.getLastVerifiedAt()));
        } catch (Exception ex) {
            throw new IllegalStateException(
                    "Verified profile authority could not be versioned", ex);
        }
    }

    public record VerifiedVersion(Long id, int version, String authorityHash) {}

    @Transactional(readOnly = true)
    public java.util.Optional<String> verifiedAuthorityHash() {
        return profileRepository
                .findByProfileKey(ApplicantProfile.PRIMARY_PROFILE_KEY)
                .filter(ApplicantProfile::isVerified)
                .map(
                        p -> {
                            try {
                                return HexFormat.of()
                                        .formatHex(
                                                MessageDigest.getInstance("SHA-256")
                                                        .digest(
                                                                objectMapper
                                                                        .writeValueAsString(
                                                                                ApplicantProfileResponse
                                                                                        .from(p))
                                                                        .getBytes(
                                                                                StandardCharsets
                                                                                        .UTF_8)));
                            } catch (Exception e) {
                                throw new IllegalStateException(
                                        "Profile lineage cannot be inspected", e);
                            }
                        });
    }

    /** Version the already-verified facts without changing verification or timestamps. */
    public VerifiedVersion captureVerifiedVersion() {
        ApplicantProfile p =
                profileRepository
                        .findByProfileKey(ApplicantProfile.PRIMARY_PROFILE_KEY)
                        .filter(ApplicantProfile::isVerified)
                        .filter(v -> v.getLastVerifiedAt() != null)
                        .orElseThrow(
                                () ->
                                        new BusinessValidationException(
                                                "Verified Profile authority is required"));
        try {
            String body = objectMapper.writeValueAsString(ApplicantProfileResponse.from(p));
            String hash =
                    HexFormat.of()
                            .formatHex(
                                    MessageDigest.getInstance("SHA-256")
                                            .digest(body.getBytes(StandardCharsets.UTF_8)));
            ApplicantProfileVersion v =
                    versions.findFirstByApplicantProfileIdAndAuthorityHashOrderByVersionNumberDesc(
                                    p.getId(), hash)
                            .orElseGet(
                                    () ->
                                            versions.saveAndFlush(
                                                    new ApplicantProfileVersion(
                                                            p.getId(),
                                                            Math.toIntExact(
                                                                    versions
                                                                                    .countByApplicantProfileId(
                                                                                            p
                                                                                                    .getId())
                                                                            + 1),
                                                            hash,
                                                            body,
                                                            p.getLastVerifiedAt())));
            return new VerifiedVersion(v.getId(), v.getVersionNumber(), v.getAuthorityHash());
        } catch (Exception e) {
            throw new BusinessValidationException("Verified Profile lineage could not be captured");
        }
    }

    private ApplicantProfile verifyAndPersist(ApplicantProfile profile) {
        profile.verify();
        return profileRepository.saveAndFlush(profile);
    }

    public ApplicantProfileResponse verifyCurrent() {
        ApplicantProfile profile =
                profileRepository
                        .findByProfileKey(ApplicantProfile.PRIMARY_PROFILE_KEY)
                        .orElseThrow(
                                () ->
                                        new BusinessValidationException(
                                                "Save the applicant profile before verifying it"));
        ApplicantProfile saved = verifyAndPersist(profile);
        ApplicantProfileResponse response = ApplicantProfileResponse.from(saved);
        preserveAuthorityVersion(saved, response);
        events.publishEvent(PreparationReadinessChanged.allApplications());
        return response;
    }

    private ApplicantProfile create(ApplicantProfileRequest request) {
        return new ApplicantProfile(
                required(request.firstName()),
                required(request.lastName()),
                normalize(request.preferredName()),
                required(request.email()),
                normalize(request.phone()),
                normalize(request.city()),
                normalize(request.stateRegion()),
                normalize(request.country()),
                normalize(request.postalCode()),
                normalize(request.portfolioUrl()),
                normalize(request.githubUrl()),
                normalize(request.linkedinUrl()),
                normalize(request.defaultResumeVersion()),
                arrangement(request.preferredWorkArrangement()),
                request.minimumSalary(),
                currency(request.salaryCurrency()),
                request.willingToRelocate(),
                request.willingToTravel(),
                normalize(request.coverLetterInstructions()),
                policy(request.narrativePolicy()));
    }

    private void update(ApplicantProfile profile, ApplicantProfileRequest request) {
        profile.update(
                required(request.firstName()),
                required(request.lastName()),
                normalize(request.preferredName()),
                required(request.email()),
                normalize(request.phone()),
                normalize(request.city()),
                normalize(request.stateRegion()),
                normalize(request.country()),
                normalize(request.postalCode()),
                normalize(request.portfolioUrl()),
                normalize(request.githubUrl()),
                normalize(request.linkedinUrl()),
                normalize(request.defaultResumeVersion()),
                arrangement(request.preferredWorkArrangement()),
                request.minimumSalary(),
                currency(request.salaryCurrency()),
                request.willingToRelocate(),
                request.willingToTravel(),
                normalize(request.coverLetterInstructions()),
                policy(request.narrativePolicy()));
    }

    private RemoteType arrangement(RemoteType value) {
        return value == null ? RemoteType.UNKNOWN : value;
    }

    private ApplicantProfile.NarrativePolicy policy(ApplicantProfile.NarrativePolicy value) {
        return value == null ? ApplicantProfile.NarrativePolicy.ASK_ME : value;
    }

    private String currency(String value) {
        return required(value).toUpperCase();
    }

    private String required(String value) {
        return value.trim();
    }

    private String normalize(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}

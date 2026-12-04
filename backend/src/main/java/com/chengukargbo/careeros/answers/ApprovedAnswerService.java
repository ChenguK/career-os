package com.chengukargbo.careeros.answers;

import com.chengukargbo.careeros.answers.dto.ApprovedAnswerRequest;
import com.chengukargbo.careeros.answers.dto.ApprovedAnswerResponse;
import com.chengukargbo.careeros.automation.PreparationReadinessChanged;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.profile.ApplicantProfile;
import com.chengukargbo.careeros.profile.ApplicantProfileRepository;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;

@Service
@Transactional
public class ApprovedAnswerService {

    private static final String WORK_AUTHORIZATION = "work_authorization";
    private static final String SPONSORSHIP_REQUIRED = "sponsorship_required";

    private final ApprovedAnswerRepository answerRepository;
    private final ApplicantProfileRepository profileRepository;
    private final ApplicationEventPublisher events;
    private final ApprovedAnswerVersionRepository versions;
    private final ObjectMapper json;

    @Autowired
    public ApprovedAnswerService(
            ApprovedAnswerRepository answerRepository,
            ApplicantProfileRepository profileRepository,
            ApplicationEventPublisher events,
            ApprovedAnswerVersionRepository versions,
            ObjectMapper json) {
        this.answerRepository = answerRepository;
        this.profileRepository = profileRepository;
        this.events = events;
        this.versions = versions;
        this.json = json;
    }

    public ApprovedAnswerService(
            ApprovedAnswerRepository a, ApplicantProfileRepository p, ApplicationEventPublisher e) {
        this(a, p, e, null, new ObjectMapper());
    }

    @Transactional(readOnly = true)
    public List<ApprovedAnswerResponse> findAll() {
        ApplicantProfile profile = currentProfile();
        return answerRepository.findAllByOrderByCanonicalKeyAsc().stream()
                .filter(answer -> answer.getRemovedAt() == null)
                .map(answer -> response(answer, profile))
                .toList();
    }

    public ApprovedAnswerResponse create(ApprovedAnswerRequest request) {
        return create(request, "CareerOS");
    }

    public ApprovedAnswerResponse create(ApprovedAnswerRequest request, String firstFoundOn) {
        Values values = validateAndNormalize(request, null);
        ApprovedAnswer answer =
                new ApprovedAnswer(
                        values.canonicalKey(),
                        values.representativeQuestion(),
                        values.answerType(),
                        values.textValue(),
                        values.booleanValue(),
                        values.numberValue(),
                        values.classification(),
                        values.reusable(),
                        values.answerSource(),
                        values.profileField(),
                        values.notes());
        answer.recordFirstOrigin(firstFoundOn);
        autoApprove(answer, currentProfile());
        ApprovedAnswerResponse response =
                response(answerRepository.saveAndFlush(answer), currentProfile());
        preserve(response);
        changed();
        return response;
    }

    public ApprovedAnswerResponse update(Long id, ApprovedAnswerRequest request) {
        ApprovedAnswer answer = findEntity(id);
        Values values = validateAndNormalize(request, id);
        answer.update(
                values.canonicalKey(),
                values.representativeQuestion(),
                values.answerType(),
                values.textValue(),
                values.booleanValue(),
                values.numberValue(),
                values.classification(),
                values.reusable(),
                values.answerSource(),
                values.profileField(),
                values.notes());
        autoApprove(answer, currentProfile());
        ApprovedAnswerResponse response =
                response(answerRepository.saveAndFlush(answer), currentProfile());
        preserve(response);
        changed();
        return response;
    }

    public ApprovedAnswerResponse approve(Long id) {
        ApprovedAnswer answer = findEntity(id);
        if (answer.getClassification() == AnswerClassification.UNKNOWN) {
            throw new BusinessValidationException("Unknown answers cannot be approved");
        }
        ApplicantProfile profile = currentProfile();
        if (answer.getAnswerSource() == AnswerSource.APPLICANT_PROFILE
                && !profileAuthorityAvailable(answer, profile)) {
            throw new BusinessValidationException(
                    "Verify the Applicant Profile and provide the source value before approving this answer");
        }
        answer.approve();
        ApprovedAnswerResponse response = response(answerRepository.saveAndFlush(answer), profile);
        changed();
        return response;
    }

    public ApprovedAnswerResponse revoke(Long id) {
        ApprovedAnswer answer = findEntity(id);
        answer.revokeApproval();
        ApprovedAnswerResponse response =
                response(answerRepository.saveAndFlush(answer), currentProfile());
        changed();
        return response;
    }

    public void delete(Long id) {
        ApprovedAnswer answer = findEntity(id);
        answer.removeAnswer();
        answerRepository.saveAndFlush(answer);
        if (versions != null) {
            versions.findFirstByApprovedAnswerIdOrderByVersionNumberDesc(id)
                    .ifPresent(
                            v -> {
                                v.removed();
                                versions.save(v);
                            });
        }
        changed();
    }

    private void autoApprove(ApprovedAnswer answer, ApplicantProfile profile) {
        if (answer.getClassification() == AnswerClassification.VERIFIED_REUSABLE
                && answer.isReusable()
                && (answer.getAnswerSource() != AnswerSource.APPLICANT_PROFILE
                        || profileAuthorityAvailable(answer, profile))) {
            answer.approve();
        }
    }

    private void preserve(ApprovedAnswerResponse response) {
        if (versions == null || !response.userApproved()) {
            return;
        }
        try {
            String snapshot = json.writeValueAsString(response);
            String hash =
                    HexFormat.of()
                            .formatHex(
                                    MessageDigest.getInstance("SHA-256")
                                            .digest(snapshot.getBytes(StandardCharsets.UTF_8)));
            versions.save(
                    new ApprovedAnswerVersion(
                            response.id(),
                            Math.toIntExact(versions.countByApprovedAnswerId(response.id()) + 1),
                            snapshot,
                            hash,
                            response.approvedAt()));
        } catch (Exception e) {
            throw new IllegalStateException("Approved answer authority could not be versioned", e);
        }
    }

    private void changed() {
        events.publishEvent(PreparationReadinessChanged.allApplications());
    }

    private ApprovedAnswer findEntity(Long id) {
        return answerRepository
                .findById(id)
                .orElseThrow(() -> new ApprovedAnswerNotFoundException(id));
    }

    private Values validateAndNormalize(ApprovedAnswerRequest request, Long existingId) {
        String key = request.canonicalKey().trim().toLowerCase(Locale.ROOT);
        if (key.equals(WORK_AUTHORIZATION) || key.equals(SPONSORSHIP_REQUIRED)) {
            throw new BusinessValidationException(
                    "Generic work authorization and sponsorship answers are intentionally unsupported");
        }
        boolean duplicate =
                existingId == null
                        ? answerRepository.existsByCanonicalKey(key)
                        : answerRepository.existsByCanonicalKeyAndIdNot(key, existingId);
        if (duplicate) {
            throw new BusinessValidationException(
                    "An approved answer already uses canonical key " + key);
        }
        if (request.reusable()
                && request.classification() != AnswerClassification.VERIFIED_REUSABLE) {
            throw new BusinessValidationException(
                    "Only VERIFIED_REUSABLE answers may be marked reusable");
        }

        String textValue = normalize(request.textValue());
        Boolean booleanValue = request.booleanValue();
        BigDecimal numberValue = request.numberValue();
        ProfileAnswerField profileField = request.profileField();

        if (request.answerSource() == AnswerSource.APPLICANT_PROFILE) {
            validateProfileMapping(key, request.answerType(), profileField);
            if (textValue != null || booleanValue != null || numberValue != null) {
                throw new BusinessValidationException(
                        "Profile-backed answers must not store copied values");
            }
        } else {
            if (key.equals("willing_to_relocate")
                    || key.equals("willing_to_travel")
                    || key.equals("salary_expectation")) {
                throw new BusinessValidationException(
                        "This canonical key must reference the authoritative Applicant Profile value");
            }
            if (profileField != null) {
                throw new BusinessValidationException(
                        "Manual answers cannot reference an Applicant Profile field");
            }
            validateManualValue(request.answerType(), textValue, booleanValue, numberValue);
        }

        return new Values(
                key,
                request.representativeQuestion().trim(),
                request.answerType(),
                textValue,
                booleanValue,
                numberValue,
                request.classification(),
                request.reusable(),
                request.answerSource(),
                profileField,
                normalize(request.notes()));
    }

    private void validateProfileMapping(String key, AnswerType type, ProfileAnswerField field) {
        boolean valid =
                switch (key) {
                    case "willing_to_relocate" ->
                            field == ProfileAnswerField.WILLING_TO_RELOCATE
                                    && type == AnswerType.BOOLEAN;
                    case "willing_to_travel" ->
                            field == ProfileAnswerField.WILLING_TO_TRAVEL
                                    && type == AnswerType.BOOLEAN;
                    case "salary_expectation" ->
                            field == ProfileAnswerField.MINIMUM_SALARY && type == AnswerType.NUMBER;
                    default -> false;
                };
        if (!valid) {
            throw new BusinessValidationException("Unsupported Applicant Profile answer mapping");
        }
    }

    private void validateManualValue(
            AnswerType type, String text, Boolean bool, BigDecimal number) {
        boolean valid =
                switch (type) {
                    case TEXT -> text != null && bool == null && number == null;
                    case BOOLEAN -> text == null && bool != null && number == null;
                    case NUMBER -> text == null && bool == null && number != null;
                    case SINGLE_SELECT -> false;
                };
        if (!valid) {
            throw new BusinessValidationException(
                    "Provide exactly one value matching the selected answer type");
        }
    }

    private ApprovedAnswerResponse response(ApprovedAnswer answer, ApplicantProfile profile) {
        if (answer.getAnswerSource() == AnswerSource.MANUAL) {
            return ApprovedAnswerResponse.from(
                    answer,
                    true,
                    answer.getTextValue(),
                    answer.getBooleanValue(),
                    answer.getNumberValue(),
                    null);
        }

        Boolean bool = null;
        BigDecimal number = null;
        String currency = null;
        if (profile != null) {
            switch (answer.getProfileField()) {
                case WILLING_TO_RELOCATE -> bool = profile.getWillingToRelocate();
                case WILLING_TO_TRAVEL -> bool = profile.getWillingToTravel();
                case MINIMUM_SALARY -> {
                    number = profile.getMinimumSalary();
                    currency = profile.getSalaryCurrency();
                }
            }
        }
        return ApprovedAnswerResponse.from(
                answer, profileAuthorityAvailable(answer, profile), null, bool, number, currency);
    }

    private boolean profileAuthorityAvailable(ApprovedAnswer answer, ApplicantProfile profile) {
        if (profile == null || !profile.isVerified()) {
            return false;
        }
        return switch (answer.getProfileField()) {
            case WILLING_TO_RELOCATE -> profile.getWillingToRelocate() != null;
            case WILLING_TO_TRAVEL -> profile.getWillingToTravel() != null;
            case MINIMUM_SALARY -> profile.getMinimumSalary() != null;
        };
    }

    private ApplicantProfile currentProfile() {
        return profileRepository
                .findByProfileKey(ApplicantProfile.PRIMARY_PROFILE_KEY)
                .orElse(null);
    }

    private String normalize(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private record Values(
            String canonicalKey,
            String representativeQuestion,
            AnswerType answerType,
            String textValue,
            Boolean booleanValue,
            BigDecimal numberValue,
            AnswerClassification classification,
            boolean reusable,
            AnswerSource answerSource,
            ProfileAnswerField profileField,
            String notes) {}
}

package com.chengukargbo.careeros.questions;

import com.chengukargbo.careeros.preparation.PreparationAuthorityService;
import com.chengukargbo.careeros.preparation.QuestionMappingEnums.MappingState;
import com.chengukargbo.careeros.preparation.QuestionMappingReadService;
import com.chengukargbo.careeros.questions.QuestionEnums.EffectiveReadiness;
import com.chengukargbo.careeros.questions.QuestionEnums.Status;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class ApplicationQuestionEffectiveStateService {
    private final PreparationAuthorityService authority;
    private final QuestionMappingReadService mappings;

    public ApplicationQuestionEffectiveStateService(
            PreparationAuthorityService authority, QuestionMappingReadService mappings) {
        this.authority = authority;
        this.mappings = mappings;
    }

    private com.chengukargbo.careeros.preparation.ApplicantFactResolutionService facts;

    @org.springframework.beans.factory.annotation.Autowired
    void applicantFacts(
            @org.springframework.context.annotation.Lazy
                    com.chengukargbo.careeros.preparation.ApplicantFactResolutionService value) {
        facts = value;
    }

    public Assessment assess(ApplicationQuestion question) {
        MappingState mappingState =
                mappings.state(
                        question.getApplication().getId(), question.getExternalQuestionKey());
        boolean survey =
                question.getQuestionContext() != null && question.getQuestionContext().survey();
        PreparationAuthorityService.Authority resolved =
                question.getStatus() == Status.APPROVED
                        ? authority.applicationApproved(question.getApprovedAnswer())
                        : facts != null && question.getObservedFingerprint() != null
                                ? facts.resolveCurrent(
                                        question.getApplication().getId(),
                                        question.getExternalQuestionKey(),
                                        survey ? null : question.getCanonicalQuestionKey(),
                                        question.getObservedFingerprint())
                                : authority.resolve(
                                        survey ? null : question.getCanonicalQuestionKey(),
                                        question.getQuestionText());
        boolean ready =
                question.getStatus() != Status.BLOCKED
                        && mappingState != MappingState.REVOKED
                        && mappingState != MappingState.INTENTIONALLY_UNMAPPED
                        && (question.getQuestionContext() == null
                                || question.getQuestionContext().classification()
                                        != QuestionContext.FormClassification.UNKNOWN)
                        && (!survey || Boolean.TRUE.equals(question.getObservedActive()))
                        && (question.getStatus() == Status.APPROVED
                                || (!survey
                                        && question.getCanonicalQuestionKey() != null
                                        && resolved.available()));
        EffectiveReadiness readiness =
                question.getStatus() == Status.BLOCKED
                        ? EffectiveReadiness.BLOCKED
                        : ready ? EffectiveReadiness.READY : EffectiveReadiness.UNRESOLVED;
        boolean blocking =
                readiness == EffectiveReadiness.BLOCKED
                        || (question.isRequired() && readiness != EffectiveReadiness.READY);
        return new Assessment(mappingState, resolved.source(), readiness, blocking);
    }

    public record Assessment(
            MappingState mappingState,
            PreparationAuthorityService.Source authoritySource,
            EffectiveReadiness readiness,
            boolean blocking) {}
}

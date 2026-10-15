package com.chengukargbo.careeros.questions;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.chengukargbo.careeros.preparation.PreparationAuthorityService;
import com.chengukargbo.careeros.preparation.QuestionMappingEnums.MappingState;
import com.chengukargbo.careeros.preparation.QuestionMappingReadService;
import com.chengukargbo.careeros.questions.QuestionEnums.EffectiveReadiness;
import com.chengukargbo.careeros.questions.QuestionEnums.Status;

@Service
@Transactional(readOnly = true)
public class ApplicationQuestionEffectiveStateService {
    private final PreparationAuthorityService authority;
    private final QuestionMappingReadService mappings;

    public ApplicationQuestionEffectiveStateService(
        PreparationAuthorityService authority,
        QuestionMappingReadService mappings
    ) {
        this.authority = authority;
        this.mappings = mappings;
    }

    public Assessment assess(ApplicationQuestion question) {
        MappingState mappingState = mappings.state(
            question.getApplication().getId(), question.getExternalQuestionKey());
        boolean survey=question.getQuestionContext()!=null&&question.getQuestionContext().survey();
        PreparationAuthorityService.Authority resolved = question.getStatus() == Status.APPROVED
            ? authority.applicationApproved(question.getApprovedAnswer())
            : authority.resolve(survey?null:question.getCanonicalQuestionKey());
        boolean ready = question.getStatus() != Status.BLOCKED
            && (!survey||Boolean.TRUE.equals(question.getObservedActive()))
            && (question.getStatus() == Status.APPROVED
                || (!survey&&question.getCanonicalQuestionKey() != null && resolved.available()));
        EffectiveReadiness readiness = question.getStatus() == Status.BLOCKED
            ? EffectiveReadiness.BLOCKED
            : ready ? EffectiveReadiness.READY : EffectiveReadiness.UNRESOLVED;
        boolean blocking = readiness == EffectiveReadiness.BLOCKED
            || (question.isRequired() && readiness != EffectiveReadiness.READY);
        return new Assessment(mappingState, resolved.source(), readiness, blocking);
    }

    public record Assessment(
        MappingState mappingState,
        PreparationAuthorityService.Source authoritySource,
        EffectiveReadiness readiness,
        boolean blocking
    ) {}
}

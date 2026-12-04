package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.preparation.QuestionMappingEnums.MappingState;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class QuestionMappingReadService {
    private final ObservedQuestionMappingRepository mappings;

    public QuestionMappingReadService(ObservedQuestionMappingRepository mappings) {
        this.mappings = mappings;
    }

    public MappingState state(Long applicationId, String externalQuestionId) {
        if (externalQuestionId == null) {
            return null;
        }
        return mappings.findByFormTargetApplicationIdAndExternalQuestionId(
                        applicationId, externalQuestionId)
                .map(ObservedQuestionMapping::getMappingState)
                .orElse(MappingState.UNCONFIRMED);
    }
}

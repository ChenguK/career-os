package com.chengukargbo.careeros.questions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

import java.util.List;
import org.junit.jupiter.api.Test;
import com.chengukargbo.careeros.preparation.*;
import com.chengukargbo.careeros.questions.QuestionEnums.Status;

class QuestionReadinessServiceTest {
    private final ApplicationQuestionRepository questions = mock(ApplicationQuestionRepository.class);
    private final ObservedQuestionReadinessService observed = mock(ObservedQuestionReadinessService.class);
    private final ObservedMaterialReadinessService materials = mock(ObservedMaterialReadinessService.class);
    private final ApplicationQuestionEffectiveStateService effectiveState = mock(ApplicationQuestionEffectiveStateService.class);
    private final QuestionReadinessService service = new QuestionReadinessService(questions, observed, materials, effectiveState);

    @Test void requiredObservedQuestionsBlockUntilAnApplicationQuestionOwnsThemWithoutDoubleCounting() {
        ApplicationQuestion mapped = mock(ApplicationQuestion.class);
        when(mapped.getExternalQuestionKey()).thenReturn("ats-email");
        when(mapped.isRequired()).thenReturn(true);
        when(mapped.getStatus()).thenReturn(Status.NEEDS_REVIEW);
        when(effectiveState.assess(mapped)).thenReturn(new ApplicationQuestionEffectiveStateService.Assessment(
            QuestionMappingEnums.MappingState.CONFIRMED,
            PreparationAuthorityService.Source.NO_TRUSTED_ANSWER,
            QuestionEnums.EffectiveReadiness.UNRESOLVED, true));
        when(questions.findByApplicationIdOrderByIdAsc(9L)).thenReturn(List.of(mapped));
        when(observed.activeExternalIds(9L)).thenReturn(java.util.Set.of("ats-email"));
        when(observed.unresolvedRequired(9L, java.util.Set.of("ats-email"))).thenReturn(2L);

        var readiness = service.assess(9L);

        assertThat(readiness.requiredUnresolved()).isEqualTo(3);
        assertThat(readiness.needsReview()).isEqualTo(1);
        assertThat(readiness.ready()).isFalse();
        verify(observed).unresolvedRequired(9L, java.util.Set.of("ats-email"));
    }

    @Test void readinessUsesTheSameEffectiveQuestionAssessmentAsTheQueue() {
        ApplicationQuestion mapped = mock(ApplicationQuestion.class);
        when(mapped.getExternalQuestionKey()).thenReturn("ats-email");
        when(mapped.isRequired()).thenReturn(true);
        when(mapped.getStatus()).thenReturn(Status.UNANSWERED);
        when(questions.findByApplicationIdOrderByIdAsc(9L)).thenReturn(List.of(mapped));
        when(observed.activeExternalIds(9L)).thenReturn(java.util.Set.of("ats-email"));
        when(effectiveState.assess(mapped)).thenReturn(new ApplicationQuestionEffectiveStateService.Assessment(
            QuestionMappingEnums.MappingState.CONFIRMED,
            PreparationAuthorityService.Source.VERIFIED_APPLICANT_PROFILE,
            QuestionEnums.EffectiveReadiness.READY, false));

        assertThat(service.assess(9L).ready()).isTrue();
        verify(effectiveState).assess(mapped);
    }
}

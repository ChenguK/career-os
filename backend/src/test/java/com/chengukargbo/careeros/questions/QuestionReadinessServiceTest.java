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
    private final PreparationAuthorityService authority = mock(PreparationAuthorityService.class);
    private final QuestionReadinessService service = new QuestionReadinessService(questions, observed, materials, authority);

    @Test void requiredObservedQuestionsBlockUntilAnApplicationQuestionOwnsThemWithoutDoubleCounting() {
        ApplicationQuestion mapped = mock(ApplicationQuestion.class);
        when(mapped.getExternalQuestionKey()).thenReturn("ats-email");
        when(mapped.isRequired()).thenReturn(true);
        when(mapped.getStatus()).thenReturn(Status.NEEDS_REVIEW);
        when(questions.findByApplicationIdOrderByIdAsc(9L)).thenReturn(List.of(mapped));
        when(observed.activeExternalIds(9L)).thenReturn(java.util.Set.of("ats-email"));
        when(observed.unresolvedRequired(9L, java.util.Set.of("ats-email"))).thenReturn(2L);

        var readiness = service.assess(9L);

        assertThat(readiness.requiredUnresolved()).isEqualTo(3);
        assertThat(readiness.needsReview()).isEqualTo(1);
        assertThat(readiness.ready()).isFalse();
        verify(observed).unresolvedRequired(9L, java.util.Set.of("ats-email"));
    }
}

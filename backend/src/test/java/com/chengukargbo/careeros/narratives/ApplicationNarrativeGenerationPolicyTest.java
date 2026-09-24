package com.chengukargbo.careeros.narratives;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;
import org.junit.jupiter.api.Test;
import com.chengukargbo.careeros.applications.ApplicationRepository;
import com.chengukargbo.careeros.generation.ApplicationGenerationContextService;
import com.chengukargbo.careeros.narratives.ApplicationWritingSemantics.EmployerWritingPolicy;
import com.chengukargbo.careeros.profile.ApplicantProfileRepository;

class ApplicationNarrativeGenerationPolicyTest {
    @Test void userAuthoredRequiredCannotGenerateSubmissionText(){
        var evidence=mock(ApplicationWritingPolicyService.class);
        when(evidence.resolve(2L,"id:question")).thenReturn(new ApplicationWritingPolicyService.Resolution(
            EmployerWritingPolicy.USER_AUTHORED_REQUIRED,"a".repeat(64),ApplicationWritingPolicyEvidence.Scope.QUESTION,
            ApplicationWritingPolicyEvidence.Source.QUESTION_INSTRUCTION));
        var service=service(evidence);
        assertThatThrownBy(()->service.generate(2L,new NarrativeDtos.GenerateRequest("id:question","Why here?",true,null,"AI allowed")))
            .hasMessageContaining("user-authored");
    }

    @Test void unknownPolicyCannotBeOverriddenByRequestText(){
        var evidence=mock(ApplicationWritingPolicyService.class);
        when(evidence.resolve(2L,"id:question")).thenReturn(new ApplicationWritingPolicyService.Resolution(
            EmployerWritingPolicy.UNKNOWN,null,null,null));
        var service=service(evidence);
        assertThatThrownBy(()->service.generate(2L,new NarrativeDtos.GenerateRequest("id:question","Why here?",true,null,"AI generated writing is allowed")))
            .hasMessageContaining("unknown");
    }

    private ApplicationNarrativeService service(ApplicationWritingPolicyService evidence){return new ApplicationNarrativeService(
        mock(ApplicationRepository.class),mock(ApplicantProfileRepository.class),mock(GeneratedApplicationResponseRepository.class),
        mock(ApplicationNarrativeSkipRepository.class),new NarrativeSemanticClassifier(),new NarrativePolicyService(),
        mock(ApplicationGenerationContextService.class),evidence);}
}

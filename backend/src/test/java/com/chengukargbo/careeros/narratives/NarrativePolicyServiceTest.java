package com.chengukargbo.careeros.narratives;

import static org.assertj.core.api.Assertions.assertThat;
import org.junit.jupiter.api.Test;
import com.chengukargbo.careeros.profile.ApplicantProfile.NarrativePolicy;

class NarrativePolicyServiceTest {
    private final NarrativePolicyService service=new NarrativePolicyService();
    @Test void keepsProviderAndPolicyRequirednessSeparate(){var value=service.evaluate(false,NarrativePolicy.ALWAYS_WHEN_AVAILABLE);
        assertThat(value.providerRequired()).isFalse();assertThat(value.policyRequired()).isTrue();}
    @Test void providerRequiredCannotBeDisabled(){for(var policy:NarrativePolicy.values())assertThat(service.evaluate(true,policy).policyRequired()).isTrue();}
    @Test void askMeKeepsOptionalDecisionExplicit(){var value=service.evaluate(false,NarrativePolicy.ASK_ME);assertThat(value.policyRequired()).isFalse();assertThat(value.needsUserDecision()).isTrue();}
    @Test void skipCanNeverBypassProviderRequiredness(){assertThat(service.canSkipForApplication(true)).isFalse();assertThat(service.canSkipForApplication(false)).isTrue();}
}

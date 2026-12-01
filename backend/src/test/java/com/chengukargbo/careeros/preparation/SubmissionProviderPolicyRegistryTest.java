package com.chengukargbo.careeros.preparation;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.List;
import org.junit.jupiter.api.Test;

class SubmissionProviderPolicyRegistryTest {
    private final SubmissionProviderPolicy.Context context=mock(SubmissionProviderPolicy.Context.class);
    @Test void resolutionIsRegistrationDrivenAcrossProviders(){
        var ashby=policy("ASHBY",true);var greenhouse=policy("GREENHOUSE",false);var synthetic=policy("SYNTHETIC_REST",false);
        var registry=new SubmissionProviderPolicyRegistry(List.of(ashby,greenhouse,synthetic));
        assertThat(registry.authorize(context).provider()).isEqualTo("ASHBY");
        assertThat(registry.require("GREENHOUSE")).isSameAs(greenhouse);
    }
    @Test void unsupportedAndAmbiguousCapabilitiesFailClosed(){
        assertThatThrownBy(()->new SubmissionProviderPolicyRegistry(List.of(policy("GREENHOUSE",false))).authorize(context))
            .hasMessageContaining("does not support");
        assertThatThrownBy(()->new SubmissionProviderPolicyRegistry(List.of(policy("A",true),policy("B",true))).authorize(context))
            .hasMessageContaining("ambiguous");
        assertThatThrownBy(()->new SubmissionProviderPolicyRegistry(List.of()).require("MISSING"))
            .hasMessageContaining("unavailable");
    }
    @Test void observedIdentityRejectsDuplicateProviderRegistrations(){
        var one=mock(SubmissionProviderPolicy.class);var two=mock(SubmissionProviderPolicy.class);
        for(var policy:List.of(one,two)){
            when(policy.supports(any())).thenReturn(true);
            when(policy.authorize(any())).thenReturn(new SubmissionProviderPolicy.Descriptor("ASHBY","FINAL_SUBMISSION","ashby:submit",1));
        }
        assertThat(new SubmissionProviderPolicyRegistry(List.of(one)).observed(null,null).provider()).isEqualTo("ASHBY");
        assertThatThrownBy(()->new SubmissionProviderPolicyRegistry(List.of(one,two)).observed(null,null)).hasMessageContaining("Verify");
    }
    private SubmissionProviderPolicy policy(String provider,boolean supports){var policy=mock(SubmissionProviderPolicy.class);
        when(policy.provider()).thenReturn(provider);when(policy.supports(context)).thenReturn(supports);
        when(policy.authorize(context)).thenReturn(new SubmissionProviderPolicy.Descriptor(provider,"FINAL_SUBMISSION",provider.toLowerCase()+":submit",1));return policy;}
}

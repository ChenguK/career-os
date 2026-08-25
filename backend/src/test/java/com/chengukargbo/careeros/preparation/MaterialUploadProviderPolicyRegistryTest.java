package com.chengukargbo.careeros.preparation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import org.junit.jupiter.api.Test;

class MaterialUploadProviderPolicyRegistryTest {
    private final MaterialUploadProviderPolicy.AuthorizationContext context =
        mock(MaterialUploadProviderPolicy.AuthorizationContext.class);

    @Test void resolvesAnySingleMatchingProviderWithoutAProviderSwitch() {
        var observationOnly = policy("OBSERVATION_ONLY", false);
        var providerA = policy("PROVIDER_A", true);
        var providerB = policy("PROVIDER_B", false);
        var generic = policy("GENERIC_HTML", false);

        var result = new MaterialUploadProviderPolicyRegistry(
            List.of(observationOnly, providerA, providerB, generic)).authorize(context);

        assertThat(result.provider()).isEqualTo("PROVIDER_A");
        assertThat(result.capability()).isEqualTo("SINGLE_FILE_UPLOAD");
        assertThat(new MaterialUploadProviderPolicyRegistry(List.of(providerA)).require("PROVIDER_A"))
            .isSameAs(providerA);
    }

    @Test void unsupportedAndAmbiguousCapabilitiesFailClosed() {
        assertThatThrownBy(() -> new MaterialUploadProviderPolicyRegistry(
            List.of(policy("OBSERVATION_ONLY", false))).authorize(context))
            .hasMessageContaining("does not support");
        assertThatThrownBy(() -> new MaterialUploadProviderPolicyRegistry(
            List.of(policy("A", true), policy("B", true))).authorize(context))
            .hasMessageContaining("ambiguous");
        assertThatThrownBy(() -> new MaterialUploadProviderPolicyRegistry(List.of()).require("MISSING"))
            .hasMessageContaining("unavailable");
    }

    private MaterialUploadProviderPolicy policy(String provider, boolean supported) {
        var policy = mock(MaterialUploadProviderPolicy.class);
        when(policy.provider()).thenReturn(provider);
        when(policy.supports(context)).thenReturn(supported);
        when(policy.authorize(context)).thenReturn(new MaterialUploadProviderPolicy.AuthorizationDescriptor(
            provider, "SINGLE_FILE_UPLOAD", "id:resume-native", "FILE", 1));
        return policy;
    }
}

package com.chengukargbo.careeros.narratives;

import com.chengukargbo.careeros.profile.ApplicantProfile.NarrativePolicy;

import org.springframework.stereotype.Service;

@Service
public class NarrativePolicyService {
    public record Requiredness(
            boolean providerRequired, boolean policyRequired, boolean needsUserDecision) {}

    public Requiredness evaluate(boolean providerRequired, NarrativePolicy policy) {
        NarrativePolicy effective = policy == null ? NarrativePolicy.ASK_ME : policy;
        return switch (effective) {
            case ALWAYS_WHEN_AVAILABLE -> new Requiredness(providerRequired, true, false);
            case ONLY_WHEN_PROVIDER_REQUIRED ->
                    new Requiredness(providerRequired, providerRequired, false);
            case ASK_ME -> new Requiredness(providerRequired, providerRequired, !providerRequired);
            case NEVER -> new Requiredness(providerRequired, providerRequired, false);
        };
    }

    public boolean canSkipForApplication(boolean providerRequired) {
        return !providerRequired;
    }
}

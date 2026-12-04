package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.common.exception.BusinessValidationException;

import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class SubmissionProviderPolicyRegistry {
    private final List<SubmissionProviderPolicy> policies;

    public SubmissionProviderPolicyRegistry(List<SubmissionProviderPolicy> policies) {
        this.policies = List.copyOf(policies);
    }

    public SubmissionProviderPolicy.Descriptor authorize(SubmissionProviderPolicy.Context context) {
        var matches = policies.stream().filter(policy -> policy.supports(context)).toList();
        if (matches.size() != 1) {
            throw new BusinessValidationException(
                    matches.isEmpty()
                            ? "Provider does not support deterministic final submission"
                            : "Provider final-submission policy is ambiguous");
        }
        return matches.getFirst().authorize(context);
    }

    /** Exact existing destination contracts; upload selection is not provider identity. */
    public SubmissionProviderPolicy.Descriptor observed(
            ApplicationFormTarget target, FormObservationSnapshot snapshot) {
        var matches = new java.util.ArrayList<SubmissionProviderPolicy.Descriptor>();
        for (var policy : policies) {
            for (var ats : com.chengukargbo.careeros.automation.AutomationEnums.AtsType.values()) {
                var context = new SubmissionProviderPolicy.Context(ats, target, snapshot);
                if (policy.supports(context)) {
                    matches.add(policy.authorize(context));
                    break;
                }
            }
        }
        if (matches.size() != 1) {
            throw new BusinessValidationException(
                    "Verify the current employer form before automatic submission capability can be determined.");
        }
        return matches.getFirst();
    }

    public boolean registered(String provider) {
        return policies.stream().filter(p -> p.provider().equals(provider)).count() == 1;
    }

    public SubmissionProviderPolicy require(String provider) {
        var matches =
                policies.stream().filter(policy -> policy.provider().equals(provider)).toList();
        if (matches.size() != 1) {
            throw new BusinessValidationException(
                    matches.isEmpty()
                            ? "Authorized provider submission capability is unavailable"
                            : "Provider final-submission policy registration is ambiguous");
        }
        return matches.getFirst();
    }
}

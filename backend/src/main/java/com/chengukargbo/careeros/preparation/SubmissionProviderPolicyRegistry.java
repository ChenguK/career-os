package com.chengukargbo.careeros.preparation;

import java.util.List;
import org.springframework.stereotype.Component;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;

@Component
public class SubmissionProviderPolicyRegistry {
    private final List<SubmissionProviderPolicy> policies;
    public SubmissionProviderPolicyRegistry(List<SubmissionProviderPolicy> policies) {
        this.policies = List.copyOf(policies);
    }
    public SubmissionProviderPolicy.Descriptor authorize(SubmissionProviderPolicy.Context context) {
        var matches = policies.stream().filter(policy -> policy.supports(context)).toList();
        if (matches.size() != 1) throw new BusinessValidationException(matches.isEmpty()
            ? "Provider does not support deterministic final submission"
            : "Provider final-submission policy is ambiguous");
        return matches.getFirst().authorize(context);
    }
    public SubmissionProviderPolicy require(String provider) {
        var matches = policies.stream().filter(policy -> policy.provider().equals(provider)).toList();
        if (matches.size() != 1) throw new BusinessValidationException(matches.isEmpty()
            ? "Authorized provider submission capability is unavailable"
            : "Provider final-submission policy registration is ambiguous");
        return matches.getFirst();
    }
}

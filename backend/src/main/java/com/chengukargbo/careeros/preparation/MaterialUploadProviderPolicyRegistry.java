package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.common.exception.BusinessValidationException;

import org.springframework.stereotype.Component;

import java.util.*;

@Component
public class MaterialUploadProviderPolicyRegistry {
    private final List<MaterialUploadProviderPolicy> policies;

    public MaterialUploadProviderPolicyRegistry(List<MaterialUploadProviderPolicy> policies) {
        this.policies = List.copyOf(policies);
    }

    public MaterialUploadProviderPolicy.AuthorizationDescriptor authorize(
            MaterialUploadProviderPolicy.AuthorizationContext context) {
        var matches = policies.stream().filter(policy -> policy.supports(context)).toList();
        if (matches.size() != 1) {
            throw new BusinessValidationException(
                    matches.isEmpty()
                            ? "Provider does not support deterministic single-file upload authorization"
                            : "Provider upload authorization policy is ambiguous");
        }
        return matches.get(0).authorize(context);
    }

    public MaterialUploadProviderPolicy require(String provider) {
        var matches =
                policies.stream().filter(policy -> policy.provider().equals(provider)).toList();
        if (matches.size() != 1) {
            throw new BusinessValidationException(
                    matches.isEmpty()
                            ? "Authorized provider capability is unavailable"
                            : "Authorized provider capability registration is ambiguous");
        }
        return matches.getFirst();
    }

    /** Resolve using provider policy's exact observed form identity, not a guessed hostname. */
    public MaterialUploadProviderPolicy.AuthorizationDescriptor observed(
            ApplicationFormTarget target,
            FormObservationSnapshot snapshot,
            ObservedMaterialRequirement requirement,
            PreparationApprovalItem item) {
        var candidates =
                new LinkedHashMap<String, MaterialUploadProviderPolicy.AuthorizationDescriptor>();
        for (var ats : com.chengukargbo.careeros.automation.AutomationEnums.AtsType.values()) {
            var context =
                    new MaterialUploadProviderPolicy.AuthorizationContext(
                            ats, target, snapshot, requirement, item);
            for (var policy : policies) {
                if (policy.supports(context)) {
                    var value = policy.authorize(context);
                    candidates.put(value.provider(), value);
                }
            }
        }
        if (candidates.size() != 1) {
            throw new BusinessValidationException(
                    "Observed provider upload identity is unavailable or ambiguous");
        }
        return candidates.values().iterator().next();
    }

    public com.chengukargbo.careeros.automation.AutomationEnums.AtsType observedAtsType(
            ApplicationFormTarget target,
            FormObservationSnapshot snapshot,
            ObservedMaterialRequirement requirement,
            PreparationApprovalItem item,
            String provider) {
        for (var ats : com.chengukargbo.careeros.automation.AutomationEnums.AtsType.values()) {
            if (policies.stream()
                    .filter(p -> p.provider().equals(provider))
                    .anyMatch(
                            p ->
                                    p.supports(
                                            new MaterialUploadProviderPolicy.AuthorizationContext(
                                                    ats, target, snapshot, requirement, item)))) {
                return ats;
            }
        }
        throw new BusinessValidationException("Observed provider identity no longer matches");
    }
}

package com.chengukargbo.careeros.preparation;

import java.util.*;
import org.springframework.stereotype.Component;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;

@Component
public class MaterialUploadProviderPolicyRegistry {
    private final List<MaterialUploadProviderPolicy> policies;
    public MaterialUploadProviderPolicyRegistry(List<MaterialUploadProviderPolicy> policies){this.policies=List.copyOf(policies);}

    public MaterialUploadProviderPolicy.AuthorizationDescriptor authorize(
        MaterialUploadProviderPolicy.AuthorizationContext context){
        var matches=policies.stream().filter(policy->policy.supports(context)).toList();
        if(matches.size()!=1)throw new BusinessValidationException(matches.isEmpty()
            ?"Provider does not support deterministic single-file upload authorization"
            :"Provider upload authorization policy is ambiguous");
        return matches.get(0).authorize(context);
    }

    public MaterialUploadProviderPolicy require(String provider){var matches=policies.stream()
        .filter(policy->policy.provider().equals(provider)).toList();
        if(matches.size()!=1)throw new BusinessValidationException(matches.isEmpty()
            ?"Authorized provider capability is unavailable":"Authorized provider capability registration is ambiguous");
        return matches.getFirst();}
}

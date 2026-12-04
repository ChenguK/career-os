package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.common.exception.BusinessValidationException;

import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.List;

interface ReadOnlyProviderObservationPolicy {
    String provider();

    boolean supports(String url, String formKey);

    default String safetyContractVersion() {
        return ProviderFormDtos.SAFETY_PROTOCOL;
    }
}

@Component
final class AshbyReadOnlyObservationPolicy implements ReadOnlyProviderObservationPolicy {
    public String provider() {
        return "ASHBY";
    }

    public boolean supports(String url, String formKey) {
        try {
            var uri = URI.create(url);
            var parts = uri.getPath().split("/");
            return uri.getScheme().equals("https")
                    && uri.getHost().equals("jobs.ashbyhq.com")
                    && uri.getUserInfo() == null
                    && uri.getRawQuery() == null
                    && (uri.getPort() == -1 || uri.getPort() == 443)
                    && (parts.length == 3 || parts.length == 4 && parts[3].equals("application"))
                    && formKey != null
                    && formKey.equals("ashby:" + parts[1] + ":" + parts[2]);
        } catch (RuntimeException invalid) {
            return false;
        }
    }
}

@Component
final class ReadOnlyProviderObservationRegistry {
    private final List<ReadOnlyProviderObservationPolicy> policies;

    ReadOnlyProviderObservationRegistry(List<ReadOnlyProviderObservationPolicy> policies) {
        this.policies = List.copyOf(policies);
    }

    ReadOnlyProviderObservationPolicy require(String provider, String url, String formKey) {
        var matches =
                policies.stream()
                        .filter(p -> p.provider().equals(provider) && p.supports(url, formKey))
                        .toList();
        if (matches.size() != 1) {
            throw new BusinessValidationException(
                    "This provider does not support bounded read-only form inspection.");
        }
        return matches.getFirst();
    }
}

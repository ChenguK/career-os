package com.chengukargbo.careeros.intelligence;

/** Sanitized provider evidence, never raw headers, credentials, echoed prompts or generated error content. */
public record ProviderFailureDiagnostics(
        Integer httpStatus,
        String providerErrorType,
        String providerErrorCode,
        String safeMessage,
        String requestId,
        String capability,
        String provider,
        String model,
        String classification,
        String retryability,
        boolean retryableUnchanged,
        String parameter,
        Long tokenLimit,
        Long requestedTokens,
        Long retryAfterSeconds) {
    public ProviderFailureDiagnostics(
            Integer httpStatus,
            String providerErrorType,
            String providerErrorCode,
            String safeMessage,
            String requestId,
            String capability,
            String provider,
            String model,
            String classification,
            String retryability,
            boolean retryableUnchanged,
            String parameter,
            Long tokenLimit,
            Long requestedTokens) {
        this(
                httpStatus,
                providerErrorType,
                providerErrorCode,
                safeMessage,
                requestId,
                capability,
                provider,
                model,
                classification,
                retryability,
                retryableUnchanged,
                parameter,
                tokenLimit,
                requestedTokens,
                null);
    }

    public ProviderFailureDiagnostics withRetryAfter(Long seconds) {
        return new ProviderFailureDiagnostics(
                httpStatus,
                providerErrorType,
                providerErrorCode,
                safeMessage,
                requestId,
                capability,
                provider,
                model,
                classification,
                retryability,
                retryableUnchanged,
                parameter,
                tokenLimit,
                requestedTokens,
                seconds);
    }
}

package com.chengukargbo.careeros.intelligence;
/** Sanitized provider evidence, never raw headers, credentials, echoed prompts or generated error content. */
public record ProviderFailureDiagnostics(Integer httpStatus,String providerErrorType,String providerErrorCode,
 String safeMessage,String requestId,String capability,String provider,String model,
 String classification,String retryability,boolean retryableUnchanged,String parameter,Long tokenLimit,Long requestedTokens) {}

package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.automation.AutomationEnums.AtsType;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;

import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.Arrays;
import java.util.Locale;

@Component
final class AshbyMaterialUploadProviderPolicy implements MaterialUploadProviderPolicy {
    private static final java.util.regex.Pattern SENSITIVE_PATH =
            java.util.regex.Pattern.compile(
                    "(?:^|[-_/])(upload|attachment|file|resume)(?:[-_/]|$)",
                    java.util.regex.Pattern.CASE_INSENSITIVE);

    public String provider() {
        return "ASHBY";
    }

    public boolean supports(AuthorizationContext context) {
        if (context.atsType() != AtsType.ASHBY) {
            return false;
        }
        try {
            URI url = URI.create(context.formTarget().getNormalizedFormUrl());
            var segments =
                    Arrays.stream(url.getPath().split("/")).filter(v -> !v.isBlank()).toList();
            return "https".equalsIgnoreCase(url.getScheme())
                    && url.getUserInfo() == null
                    && "jobs.ashbyhq.com".equalsIgnoreCase(url.getHost())
                    && (segments.size() == 2
                            || segments.size() == 3 && segments.get(2).equals("application"))
                    && context.formTarget().getExternalFormKey() != null
                    && context.formTarget()
                            .getExternalFormKey()
                            .equals("ashby:" + segments.get(0) + ":" + segments.get(1));
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    public AuthorizationDescriptor authorize(AuthorizationContext context) {
        if (context.requirement().getMaterialType() != PreparationEnums.MaterialType.RESUME
                && context.requirement().getMaterialType()
                        != PreparationEnums.MaterialType.COVER_LETTER) {
            throw new BusinessValidationException("Observed Ashby upload identity is unsupported");
        }
        if (context.requirement().getMaterialType() == PreparationEnums.MaterialType.RESUME
                && !"_systemfield_resume".equals(context.requirement().getExternalFieldId())) {
            throw new BusinessValidationException("Observed Ashby upload identity is unsupported");
        }
        return new AuthorizationDescriptor(
                provider(),
                "SINGLE_FILE_UPLOAD",
                context.requirement().getExternalFieldId(),
                "FILE",
                1);
    }

    public void validateMutationObservation(
            MaterialUploadAuthorization authorization, String host, String sanitizedPath) {
        String value = host.toLowerCase(Locale.ROOT);
        if (!(value.equals("jobs.ashbyhq.com") || value.endsWith(".ashbyhq.com"))
                || SENSITIVE_PATH.matcher(sanitizedPath).find()) {
            throw new BusinessValidationException(
                    "Mutation observation is outside the authorized provider boundary");
        }
    }
}

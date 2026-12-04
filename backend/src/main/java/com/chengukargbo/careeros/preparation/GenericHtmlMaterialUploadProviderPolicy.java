package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.automation.AutomationEnums.AtsType;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;

import org.springframework.stereotype.Component;

import java.net.URI;

@Component
final class GenericHtmlMaterialUploadProviderPolicy implements MaterialUploadProviderPolicy {
    public String provider() {
        return "GENERIC_HTML";
    }

    public boolean supports(AuthorizationContext context) {
        if (context.atsType() != AtsType.CUSTOM && context.atsType() != AtsType.UNKNOWN) {
            return false;
        }
        try {
            URI url = URI.create(context.formTarget().getNormalizedFormUrl());
            String key = context.formTarget().getExternalFormKey();
            return "https".equalsIgnoreCase(url.getScheme())
                    && url.getUserInfo() == null
                    && key != null
                    && key.startsWith("generic:")
                    && exact(context.requirement().getExternalFieldId());
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    public AuthorizationDescriptor authorize(AuthorizationContext context) {
        return new AuthorizationDescriptor(
                provider(),
                "SINGLE_FILE_UPLOAD",
                context.requirement().getExternalFieldId(),
                "FILE",
                1);
    }

    public void validateMutationObservation(
            MaterialUploadAuthorization authorization, String host, String sanitizedPath) {
        String expected = URI.create(authorization.getFormNormalizedUrl()).getHost();
        if (expected == null || !expected.equalsIgnoreCase(host)) {
            throw new BusinessValidationException(
                    "Mutation observation is outside the authorized provider boundary");
        }
    }

    private static boolean exact(String value) {
        return value != null
                && (value.startsWith("id:") || value.startsWith("name:"))
                && value.indexOf(':') < value.length() - 1;
    }
}

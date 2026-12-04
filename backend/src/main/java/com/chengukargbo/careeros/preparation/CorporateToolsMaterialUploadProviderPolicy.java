package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.automation.AutomationEnums.AtsType;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;

import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.Objects;
import java.util.regex.Pattern;

/** Deterministic upload boundary for the provider-owned Corporate Tools application form. */
@Component
final class CorporateToolsMaterialUploadProviderPolicy implements MaterialUploadProviderPolicy {
    private static final String HOST = "www.corporatetools.com";
    private static final String PATH = "/jobs/apply/";
    private static final String KEY_PREFIX = "corporate-tools:application:";
    private static final String COVER_LETTER = "id:jobs-app-field-cover_letter";
    private static final Pattern IDENTIFIER =
            Pattern.compile(
                    "[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}", Pattern.CASE_INSENSITIVE);

    public String provider() {
        return "CORPORATE_TOOLS";
    }

    public boolean supports(AuthorizationContext context) {
        if (context.atsType() != AtsType.UNKNOWN) {
            return false;
        }
        try {
            URI url = URI.create(context.formTarget().getNormalizedFormUrl());
            String key = context.formTarget().getExternalFormKey();
            String identifier = applicationIdentifier(key);
            return "https".equalsIgnoreCase(url.getScheme())
                    && url.getUserInfo() == null
                    && HOST.equalsIgnoreCase(url.getHost())
                    && PATH.equals(url.getPath())
                    && identifier != null
                    && Objects.equals(identifier, queryIdentifier(url))
                    && COVER_LETTER.equals(context.requirement().getExternalFieldId())
                    && context.requirement().getMaterialType()
                            == PreparationEnums.MaterialType.COVER_LETTER
                    && COVER_LETTER.equals(context.approvalItem().getExternalId());
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    public AuthorizationDescriptor authorize(AuthorizationContext context) {
        if (!supports(context)) {
            throw new BusinessValidationException(
                    "Observed Corporate Tools upload identity is unsupported");
        }
        return new AuthorizationDescriptor(
                provider(), "SINGLE_FILE_UPLOAD", COVER_LETTER, "FILE", 1);
    }

    public void validateMutationObservation(
            MaterialUploadAuthorization authorization, String host, String sanitizedPath) {
        URI expected = URI.create(authorization.getFormNormalizedUrl());
        if (!HOST.equalsIgnoreCase(host)
                || !HOST.equalsIgnoreCase(expected.getHost())
                || !PATH.equals(expected.getPath())
                || !PATH.equals(sanitizedPath)) {
            throw new BusinessValidationException(
                    "Mutation observation is outside the authorized Corporate Tools boundary");
        }
    }

    private static String applicationIdentifier(String key) {
        if (key == null || !key.startsWith(KEY_PREFIX)) {
            return null;
        }
        String value = key.substring(KEY_PREFIX.length());
        return IDENTIFIER.matcher(value).matches()
                ? value.toLowerCase(java.util.Locale.ROOT)
                : null;
    }

    private static String queryIdentifier(URI url) {
        String query = url.getRawQuery();
        if (query == null) {
            return null;
        }
        String value = null;
        int matches = 0;
        for (String part : query.split("&", -1)) {
            int split = part.indexOf('=');
            if (split < 0 || !"id".equals(part.substring(0, split))) {
                continue;
            }
            matches++;
            value = part.substring(split + 1);
        }
        return matches == 1 && value != null && IDENTIFIER.matcher(value).matches()
                ? value.toLowerCase(java.util.Locale.ROOT)
                : null;
    }
}

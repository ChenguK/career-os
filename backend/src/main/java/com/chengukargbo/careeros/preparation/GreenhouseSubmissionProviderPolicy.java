package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.automation.AutomationEnums.AtsType;

import org.springframework.stereotype.Component;

import java.net.URI;

/** Hosted public forms only. DOM readiness and confirmation remain adapter obligations. */
@Component
final class GreenhouseSubmissionProviderPolicy implements SubmissionProviderPolicy {
    public String provider() {
        return "GREENHOUSE";
    }

    static boolean hosted(String value, String formKey) {
        try {
            var url = URI.create(value);
            var path = url.getPath();
            return "https".equalsIgnoreCase(url.getScheme())
                    && url.getUserInfo() == null
                    && (url.getPort() == -1 || url.getPort() == 443)
                    && ("boards.greenhouse.io".equalsIgnoreCase(url.getHost())
                            || "job-boards.greenhouse.io".equalsIgnoreCase(url.getHost()))
                    && path.matches("/[^/]+/jobs/[0-9]+/?")
                    && ("greenhouse:" + path.split("/")[3]).equals(formKey);
        } catch (RuntimeException invalid) {
            return false;
        }
    }

    public boolean supports(Context c) {
        return c.atsType() == AtsType.GREENHOUSE
                && hosted(
                        c.formTarget().getNormalizedFormUrl(), c.formTarget().getExternalFormKey());
    }

    public Descriptor authorize(Context c) {
        if (!supports(c)) {
            throw new IllegalArgumentException("Unsupported Greenhouse destination");
        }
        return new Descriptor(
                provider(), "FINAL_SUBMISSION", "greenhouse:public-applicant-submit", 1);
    }
}

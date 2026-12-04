package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.automation.AutomationEnums.AtsType;

import org.springframework.stereotype.Component;

import java.net.URI;

@Component
final class AshbySubmissionProviderPolicy implements SubmissionProviderPolicy {
    public String provider() {
        return "ASHBY";
    }

    public boolean supports(Context context) {
        if (context.atsType() != AtsType.ASHBY) {
            return false;
        }
        try {
            URI url = URI.create(context.formTarget().getNormalizedFormUrl());
            return "https".equalsIgnoreCase(url.getScheme())
                    && "jobs.ashbyhq.com".equalsIgnoreCase(url.getHost())
                    && context.formTarget().getExternalFormKey() != null
                    && context.formTarget().getExternalFormKey().startsWith("ashby:");
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    public Descriptor authorize(Context context) {
        return new Descriptor(provider(), "FINAL_SUBMISSION", "ashby:public-applicant-submit", 1);
    }
}

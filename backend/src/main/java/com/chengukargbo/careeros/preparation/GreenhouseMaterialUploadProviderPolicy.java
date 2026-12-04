package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.automation.AutomationEnums.AtsType;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;

import org.springframework.stereotype.Component;

@Component
final class GreenhouseMaterialUploadProviderPolicy implements MaterialUploadProviderPolicy {
    public String provider() {
        return "GREENHOUSE";
    }

    public boolean supports(AuthorizationContext context) {
        if (context.atsType() != AtsType.GREENHOUSE) {
            return false;
        }
        String external = context.requirement().getExternalFieldId();
        return GreenhouseSubmissionProviderPolicy.hosted(
                        context.formTarget().getNormalizedFormUrl(),
                        context.formTarget().getExternalFormKey())
                && ((context.requirement().getMaterialType() == PreparationEnums.MaterialType.RESUME
                                && ("id:resume".equals(external) || "name:resume".equals(external)))
                        || (context.requirement().getMaterialType()
                                        == PreparationEnums.MaterialType.COVER_LETTER
                                && ("id:cover_letter".equals(external)
                                        || "name:cover_letter".equals(external))));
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
        if (!(host.equalsIgnoreCase("boards.greenhouse.io")
                || host.equalsIgnoreCase("job-boards.greenhouse.io"))) {
            throw new BusinessValidationException(
                    "Mutation observation is outside the authorized Greenhouse boundary");
        }
    }
}

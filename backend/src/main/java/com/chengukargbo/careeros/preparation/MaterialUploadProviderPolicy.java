package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.automation.AutomationEnums.AtsType;

/** Provider edge for facts that generic material authorization cannot establish. */
public interface MaterialUploadProviderPolicy {
    String provider();

    boolean supports(AuthorizationContext context);

    AuthorizationDescriptor authorize(AuthorizationContext context);

    void validateMutationObservation(
            MaterialUploadAuthorization authorization, String host, String sanitizedPath);

    record AuthorizationContext(
            AtsType atsType,
            ApplicationFormTarget formTarget,
            FormObservationSnapshot snapshot,
            ObservedMaterialRequirement requirement,
            PreparationApprovalItem approvalItem) {}

    record AuthorizationDescriptor(
            String provider,
            String capability,
            String externalId,
            String expectedControlType,
            int maximumInteractions) {
        public AuthorizationDescriptor {
            if (provider == null
                    || provider.isBlank()
                    || capability == null
                    || capability.isBlank()
                    || externalId == null
                    || externalId.isBlank()
                    || expectedControlType == null
                    || expectedControlType.isBlank()
                    || maximumInteractions != 1) {
                throw new IllegalArgumentException(
                        "Invalid provider upload authorization descriptor");
            }
        }
    }
}

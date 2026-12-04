package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.automation.AutomationEnums.AtsType;

/** Provider edge for immutable final-submission facts that CareerOS Core cannot establish. */
public interface SubmissionProviderPolicy {
    String provider();

    boolean supports(Context context);

    Descriptor authorize(Context context);

    record Context(
            AtsType atsType, ApplicationFormTarget formTarget, FormObservationSnapshot snapshot) {}

    record Descriptor(
            String provider,
            String capability,
            String providerActionIdentity,
            int maximumInteractions) {
        public Descriptor {
            if (provider == null
                    || provider.isBlank()
                    || !"FINAL_SUBMISSION".equals(capability)
                    || providerActionIdentity == null
                    || providerActionIdentity.isBlank()
                    || maximumInteractions != 1) {
                throw new IllegalArgumentException("Invalid provider submission descriptor");
            }
        }
    }
}

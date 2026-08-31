package com.chengukargbo.careeros.handoff;

import java.time.Duration;
import java.util.List;

public record HumanActionRequest(
    Category category,
    String explanation,
    List<String> checklist,
    List<Revalidation> revalidateAfterContinue,
    boolean providerBrowserMustRemainOpen,
    Duration protectedOrientationPeriod,
    Duration overallTimeout
) {
    public static final Duration MINIMUM_ORIENTATION = Duration.ofSeconds(30);
    public static final Duration DEFAULT_OVERALL_TIMEOUT = Duration.ofMinutes(15);
    public enum Category { COMPLETE_HUMAN_CHALLENGE, VERIFY_REQUIRED_MATERIAL, VERIFY_OPTIONAL_MATERIAL,
        REVIEW_GENERATED_WRITTEN_RESPONSE, REVIEW_REQUIRED_FIELDS, FINAL_APPLICATION_REVIEW, PROVIDER_MANUAL_ACTION }
    public enum Revalidation { HUMAN_CHALLENGE_CLEARED, REQUIRED_FIELDS_SATISFIED, MATERIAL_OBSERVATION_RECORDED,
        GENERATED_RESPONSE_APPROVED, FINAL_REVIEW_ACKNOWLEDGED, PROVIDER_STATE_CHANGED }

    public HumanActionRequest {
        checklist = List.copyOf(checklist);
        revalidateAfterContinue = List.copyOf(revalidateAfterContinue);
        if (providerBrowserMustRemainOpen && protectedOrientationPeriod.compareTo(MINIMUM_ORIENTATION) < 0)
            throw new IllegalArgumentException("Human handoff orientation must be at least 30 seconds");
        if (overallTimeout.compareTo(protectedOrientationPeriod) < 0)
            throw new IllegalArgumentException("Overall timeout cannot end before protected orientation");
    }
}

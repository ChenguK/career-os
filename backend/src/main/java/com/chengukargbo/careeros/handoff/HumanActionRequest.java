package com.chengukargbo.careeros.handoff;

import java.util.List;

public record HumanActionRequest(
        Category category,
        String explanation,
        List<String> checklist,
        List<Revalidation> revalidateAfterContinue,
        boolean providerBrowserMustRemainOpen,
        Integer completionTimerSeconds) {
    public enum Category {
        COMPLETE_HUMAN_CHALLENGE,
        VERIFY_REQUIRED_MATERIAL,
        VERIFY_OPTIONAL_MATERIAL,
        REVIEW_GENERATED_WRITTEN_RESPONSE,
        REVIEW_REQUIRED_FIELDS,
        FINAL_APPLICATION_REVIEW,
        PROVIDER_MANUAL_ACTION,
        HUMAN_PROVIDER_INPUT_REQUIRED
    }

    public enum Revalidation {
        HUMAN_CHALLENGE_CLEARED,
        REQUIRED_FIELDS_SATISFIED,
        MATERIAL_OBSERVATION_RECORDED,
        GENERATED_RESPONSE_APPROVED,
        FINAL_REVIEW_ACKNOWLEDGED,
        PROVIDER_STATE_CHANGED
    }

    public HumanActionRequest {
        checklist = List.copyOf(checklist);
        revalidateAfterContinue = List.copyOf(revalidateAfterContinue);
        if (completionTimerSeconds != null) {
            throw new IllegalArgumentException("Accepted human tasks are untimed");
        }
    }
}

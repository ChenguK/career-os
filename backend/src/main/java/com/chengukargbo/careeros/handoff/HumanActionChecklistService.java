package com.chengukargbo.careeros.handoff;

import com.chengukargbo.careeros.handoff.HumanActionRequest.*;

import org.springframework.stereotype.Service;

import java.util.*;

@Service
public class HumanActionChecklistService {
    public record State(
            boolean challengePresent,
            boolean requiredMaterialNeedsHumanVerification,
            boolean optionalMaterialNeedsHumanVerification,
            boolean generatedNarrativeNeedsReview,
            boolean requiredFieldsNeedReview,
            boolean finalReview) {}

    public HumanActionRequest derive(State state) {
        List<String> items = new ArrayList<>();
        List<Revalidation> checks = new ArrayList<>();
        Category category;
        if (state.challengePresent()) {
            category = Category.COMPLETE_HUMAN_CHALLENGE;
            items.add("Complete the CAPTCHA or verification challenge.");
            checks.add(Revalidation.HUMAN_CHALLENGE_CLEARED);
        } else if (state.requiredMaterialNeedsHumanVerification()) {
            category = Category.VERIFY_REQUIRED_MATERIAL;
            items.add("Check whether the required attachment appears on the application.");
            checks.add(Revalidation.MATERIAL_OBSERVATION_RECORDED);
        } else if (state.optionalMaterialNeedsHumanVerification()) {
            category = Category.VERIFY_OPTIONAL_MATERIAL;
            items.add("Check whether the optional attachment appears on the application.");
            checks.add(Revalidation.MATERIAL_OBSERVATION_RECORDED);
        } else if (state.generatedNarrativeNeedsReview()) {
            category = Category.REVIEW_GENERATED_WRITTEN_RESPONSE;
            items.add("Review the generated application response.");
            checks.add(Revalidation.GENERATED_RESPONSE_APPROVED);
        } else {
            category =
                    state.finalReview()
                            ? Category.FINAL_APPLICATION_REVIEW
                            : Category.REVIEW_REQUIRED_FIELDS;
        }
        if (state.generatedNarrativeNeedsReview()
                && !items.contains("Review the generated application response.")) {
            items.add("Review the generated application response.");
        }
        if (state.requiredFieldsNeedReview() || state.finalReview()) {
            items.add("Review the prepared required fields.");
            checks.add(Revalidation.REQUIRED_FIELDS_SATISFIED);
        }
        if (state.finalReview()) {
            items.add("Review the prepared application. Nothing has been submitted.");
        }
        items.add("Return to CareerOS and choose Continue.");
        if (state.finalReview()) {
            checks.add(Revalidation.FINAL_REVIEW_ACKNOWLEDGED);
        }
        return new HumanActionRequest(
                category, "Action needed in the open application", items, checks, true, null);
    }
}

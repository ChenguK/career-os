export type HumanActionCategory =
  | "COMPLETE_HUMAN_CHALLENGE"
  | "VERIFY_REQUIRED_MATERIAL"
  | "VERIFY_OPTIONAL_MATERIAL"
  | "REVIEW_GENERATED_WRITTEN_RESPONSE"
  | "REVIEW_REQUIRED_FIELDS"
  | "FINAL_APPLICATION_REVIEW"
  | "PROVIDER_MANUAL_ACTION"
  | "HUMAN_PROVIDER_INPUT_REQUIRED";
export type HumanRevalidation =
  | "HUMAN_CHALLENGE_CLEARED"
  | "REQUIRED_FIELDS_SATISFIED"
  | "MATERIAL_OBSERVATION_RECORDED"
  | "GENERATED_RESPONSE_APPROVED"
  | "FINAL_REVIEW_ACKNOWLEDGED"
  | "PROVIDER_STATE_CHANGED";
export interface HumanActionRequest {
  category: HumanActionCategory;
  heading: "Action needed in the open application";
  explanation: string;
  checklist: readonly string[];
  revalidateAfterContinue: readonly HumanRevalidation[];
  providerBrowserMustRemainOpen: true;
  completionTimer: null;
}
export interface HumanActionState {
  challengePresent: boolean;
  requiredMaterialNeedsHumanVerification: boolean;
  optionalMaterialNeedsHumanVerification: boolean;
  generatedNarrativeNeedsReview: boolean;
  requiredFieldsNeedReview: boolean;
  finalReview: boolean;
}

export function deriveHumanActionRequest(state: HumanActionState): HumanActionRequest {
  const checklist: string[] = [],
    revalidate: HumanRevalidation[] = [];
  let category: HumanActionCategory;
  if (state.challengePresent) {
    category = "COMPLETE_HUMAN_CHALLENGE";
    checklist.push("Complete the CAPTCHA or verification challenge.");
    revalidate.push("HUMAN_CHALLENGE_CLEARED");
  } else if (state.requiredMaterialNeedsHumanVerification) {
    category = "VERIFY_REQUIRED_MATERIAL";
    checklist.push("Check whether the required attachment appears on the application.");
    revalidate.push("MATERIAL_OBSERVATION_RECORDED");
  } else if (state.optionalMaterialNeedsHumanVerification) {
    category = "VERIFY_OPTIONAL_MATERIAL";
    checklist.push("Check whether the optional attachment appears on the application.");
    revalidate.push("MATERIAL_OBSERVATION_RECORDED");
  } else if (state.generatedNarrativeNeedsReview) {
    category = "REVIEW_GENERATED_WRITTEN_RESPONSE";
    checklist.push("Review the generated application response.");
    revalidate.push("GENERATED_RESPONSE_APPROVED");
  } else {
    category = state.finalReview ? "FINAL_APPLICATION_REVIEW" : "REVIEW_REQUIRED_FIELDS";
  }
  if (
    state.generatedNarrativeNeedsReview &&
    !checklist.includes("Review the generated application response.")
  ) {
    checklist.push("Review the generated application response.");
  }
  if (state.requiredFieldsNeedReview || state.finalReview) {
    checklist.push("Review the prepared required fields.");
    revalidate.push("REQUIRED_FIELDS_SATISFIED");
  }
  if (state.finalReview) {
    checklist.push("Review the prepared application. Nothing has been submitted.");
    revalidate.push("FINAL_REVIEW_ACKNOWLEDGED");
  }
  checklist.push("Return to CareerOS and choose Continue.");
  return {
    category,
    heading: "Action needed in the open application",
    explanation: state.finalReview
      ? "CareerOS has completed the authorized preparation steps. Review the application in the open browser. Nothing has been submitted."
      : "CareerOS is waiting while you complete the applicable step in the open provider browser.",
    checklist,
    revalidateAfterContinue: revalidate,
    providerBrowserMustRemainOpen: true,
    completionTimer: null,
  };
}

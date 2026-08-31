import {describe,expect,it} from "vitest";
import {deriveHumanActionRequest} from "./HumanActionRequest.js";

describe("human action checklist",()=>{
  it("shows only applicable CAPTCHA and review actions",()=>{const value=deriveHumanActionRequest({challengePresent:true,
    requiredMaterialNeedsHumanVerification:false,optionalMaterialNeedsHumanVerification:false,
    generatedNarrativeNeedsReview:false,requiredFieldsNeedReview:true,finalReview:false});
    expect(value.category).toBe("COMPLETE_HUMAN_CHALLENGE");expect(value.orientationPeriodMs).toBe(30000);
    expect(value.checklist.join(" ")).toContain("CAPTCHA");expect(value.checklist.join(" ")).not.toContain("attachment");});
  it("does not invent CAPTCHA, resume, or narrative tasks at final review",()=>{const value=deriveHumanActionRequest({challengePresent:false,
    requiredMaterialNeedsHumanVerification:false,optionalMaterialNeedsHumanVerification:false,
    generatedNarrativeNeedsReview:false,requiredFieldsNeedReview:true,finalReview:true});
    expect(value.category).toBe("FINAL_APPLICATION_REVIEW");expect(value.checklist.join(" ")).not.toMatch(/CAPTCHA|attachment|generated/);
    expect(value.explanation).toContain("Nothing has been submitted");});
  it("requests optional attachment inspection only when genuinely needed",()=>{const value=deriveHumanActionRequest({challengePresent:false,
    requiredMaterialNeedsHumanVerification:false,optionalMaterialNeedsHumanVerification:true,
    generatedNarrativeNeedsReview:false,requiredFieldsNeedReview:false,finalReview:false});
    expect(value.category).toBe("VERIFY_OPTIONAL_MATERIAL");expect(value.checklist.join(" ")).toContain("optional attachment");});
});

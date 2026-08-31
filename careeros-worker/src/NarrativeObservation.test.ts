import {describe,expect,it} from "vitest";
import {collectNarrativeObservations} from "./NarrativeObservation.js";
import type {FormObservation} from "./domain.js";

const fixture=(questionText:string,externalQuestionId="provider:opaque",required=false):FormObservation=>({questions:[{
  externalQuestionId,questionText,answerType:"TEXT",required,pageKey:"application",displayOrder:0,options:[]}],materialRequirements:[]});
describe("provider-neutral narrative observation",()=>{
  it.each([["Paste your cover letter","COVER_LETTER"],["Anything else you'd like us to know?","ADDITIONAL_INFORMATION"],
    ["Why are you interested in this role?","WHY_THIS_ROLE"],["Why this company?","WHY_THIS_COMPANY"]])("classifies %s",(prompt,category)=>{
      expect(collectNarrativeObservations(fixture(prompt))[0]?.semanticCategory).toBe(category);});
  it("preserves provider identity independently of semantics",()=>{for(const id of ["ashby:field-7","greenhouse:question_2","id:generic-note"])
    expect(collectNarrativeObservations(fixture("Additional Information",id))[0]?.externalControlId).toBe(id);});
  it("does not turn an unrelated textarea into a cover letter",()=>expect(collectNarrativeObservations(fixture("Preferred start date details"))).toEqual([]));
  it("supports a provider with no narrative field",()=>expect(collectNarrativeObservations({questions:[],materialRequirements:[]})).toEqual([]));
});

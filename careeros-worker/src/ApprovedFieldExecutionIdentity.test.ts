import { describe, expect, it } from "vitest";
import { classifyApprovedFieldIdentity, hasApprovedFieldValue } from "./ApprovedFieldExecutionIdentity.js";
import type { ApprovedFieldPlanItem } from "./domain.js";

const field = (externalId:string,canonicalKey:string|null):ApprovedFieldPlanItem => ({
  id:1,externalId,canonicalKey,answerType:"TEXT",textValue:"approved",
  booleanValue:null,numberValue:null,source:"PREPARATION_APPROVAL",sourceRecordId:4,
  sourceVerifiedAt:"2026-09-24T00:00:00Z",
});

describe("approved field execution identity",()=>{
  it("keeps canonical semantics separate from provider targeting",()=>{
    expect(classifyApprovedFieldIdentity(field("id:name","full_name")))
      .toBe("CANONICAL_AND_EXTERNAL_IDENTITY");
    expect(classifyApprovedFieldIdentity(field("id:company-question",null)))
      .toBe("EXTERNAL_IDENTITY_ONLY");
  });

  it("never substitutes a canonical key for missing provider identity",()=>{
    expect(classifyApprovedFieldIdentity(field("","id:not-a-provider-fallback")))
      .toBe("INSUFFICIENT_EXECUTION_IDENTITY");
  });

  it("requires an approved value matching the capability value type",()=>{
    expect(hasApprovedFieldValue(field("id:text",null))).toBe(true);
    expect(hasApprovedFieldValue({...field("id:text",null),textValue:null})).toBe(false);
    expect(hasApprovedFieldValue({...field("id:bool",null),answerType:"BOOLEAN",textValue:null,booleanValue:false})).toBe(true);
    expect(hasApprovedFieldValue({...field("id:number",null),answerType:"NUMBER",textValue:null,numberValue:0})).toBe(true);
    const selection=JSON.stringify({externalOptionId:"opaque-option",value:"provider-value"});
    expect(hasApprovedFieldValue({...field("id:select",null),answerType:"SINGLE_SELECT",textValue:selection})).toBe(true);
    expect(hasApprovedFieldValue({...field("id:select",null),answerType:"SINGLE_SELECT",textValue:null})).toBe(false);
    expect(hasApprovedFieldValue({...field("id:select",null),answerType:"SINGLE_SELECT",textValue:"visible label"})).toBe(false);
    expect(hasApprovedFieldValue({...field("id:select",null),answerType:"SINGLE_SELECT",textValue:JSON.stringify({externalOptionId:"",value:"provider-value"})})).toBe(false);
  });
});

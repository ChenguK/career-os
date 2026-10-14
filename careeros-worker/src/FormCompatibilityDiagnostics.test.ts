import {describe,it,expect} from "vitest";
import {compareProviderForm,boundedFormFailure,formDiagnostic,mismatchCategories,FormCompatibilityError} from "./FormCompatibilityDiagnostics.js";
import type {FormObservation,ObservedQuestionRecord} from "./domain.js";
const question={externalQuestionId:"name",questionText:"Name",answerType:"TEXT" as const,required:true,pageKey:"application",displayOrder:0,options:[]};
const approved:ObservedQuestionRecord={...question,active:true,fingerprint:"a".repeat(64)};
const file={externalFieldId:"resume",materialType:"RESUME" as const,label:"Résumé",required:true,acceptTypes:".pdf",displayOrder:1,pageKey:"application"};
const surface:FormObservation={questions:[question],materialRequirements:[file]};
const docs=[{externalId:"resume",materialType:"RESUME",mime:"application/pdf",extension:".pdf",required:true}];
const compare=(observed:FormObservation=surface,questions=[approved],restored:string[]=[])=>compareProviderForm(observed,questions,docs,restored);
describe("bounded structural compatibility",()=>{
 it.each(mismatchCategories)("round trips safe category %s without arbitrary data",category=>{const raw={...formDiagnostic(category),answer:"secret-answer",cookie:"secret-cookie",rawHtml:"<secret>",requirementIdentityHash:"private-label"};const result=boundedFormFailure({formDiagnostic:raw});expect(result.category).toBe(category);expect(result.requirementIdentityHash).toBeNull();expect(JSON.stringify(result)).not.toMatch(/secret|private-label|rawHtml|cookie|answer/);});
 it("does not serialize provider error messages or unknown codes",()=>{expect(JSON.stringify(boundedFormFailure(Object.assign(new Error("applicant@example.test"),{code:"APPLICANT_SECRET"})))).not.toContain("APPLICANT");expect(boundedFormFailure(new Error("raw html" )).category).toBe("UNKNOWN_FORM_INCOMPATIBILITY");});
 it.each([
  ["REQUIRED_QUESTION_MISSING",{...surface,questions:[]}],
  ["QUESTION_IDENTITY_CHANGED",{...surface,questions:[{...question,externalQuestionId:"renamed"}]}],
  ["CONTROL_TYPE_CHANGED",{...surface,questions:[{...question,answerType:"NUMBER"}]}],
  ["QUESTION_MEANING_CHANGED",{...surface,questions:[{...question,questionText:"Salary"}]}],
  ["REQUIREDNESS_CHANGED",{...surface,questions:[{...question,required:false}]}],
  ["NEW_REQUIRED_QUESTION",{...surface,questions:[question,{...question,externalQuestionId:"new",questionText:"Office"}]}],
  ["REQUIRED_ATTESTATION_ADDED",{...surface,questions:[question,{...question,externalQuestionId:"new",questionText:"I certify these answers",required:false}]}],
  ["DOCUMENT_CONTROL_MISSING",{...surface,materialRequirements:[]}],
  ["DOCUMENT_FORMAT_UNSUPPORTED",{...surface,materialRequirements:[{...file,acceptTypes:".docx"}]}],
 ] as const)("identifies %s",(category,current)=>{const diagnostic=compare(current as FormObservation).find(d=>d.category===category);expect(diagnostic).toMatchObject({material:true,applicantInputRequired:true});expect(diagnostic?.requirementIdentityHash).toMatch(/^[0-9a-f]{64}$/);});
 it("allows cosmetic labels and order only; added harmless optional input is informational",()=>{const ds=compare({...surface,questions:[{...question,externalQuestionId:"optional",questionText:"Website",required:false},{...question,questionText:" NAME:* "}]});expect(ds).toHaveLength(1);expect(ds[0]).toMatchObject({category:"OPTIONAL_QUESTION_ADDED",material:false,applicantInputRequired:false});});
 it("missing optional restored answers remain material",()=>{const optional={...approved,externalQuestionId:"optional",questionText:"Website",required:false};expect(compare(surface,[approved,optional],["optional"])[0].category).toBe("OPTIONAL_QUESTION_MISSING");});
 it("compares select choices independently of display order and excludes inactive tombstones",()=>{const option={externalOptionId:"yes",value:"yes",label:"Yes",displayOrder:0};const select={...approved,answerType:"SINGLE_SELECT" as const,options:[option]};expect(compare({...surface,questions:[{...select,options:[{...option,label:"No"}]}]},[select])[0].category).toBe("ANSWER_CHOICE_UNAVAILABLE");expect(compare({...surface,questions:[select]},[{...select,options:[option,{...option,externalOptionId:"old",active:false}]}])).toEqual([]);});
 it("bounds diagnostics and retains hashes without question labels",()=>{const ds=compare({...surface,questions:Array.from({length:100},(_,i)=>({...question,externalQuestionId:`new${i}`,questionText:"Private test label"}))});expect(ds).toHaveLength(64);expect(JSON.stringify(ds)).not.toContain("Private test label");expect(boundedFormFailure(new FormCompatibilityError(ds[0]),"FINAL_FORM_VALIDATION").stage).toBe("FINAL_FORM_VALIDATION");});
});

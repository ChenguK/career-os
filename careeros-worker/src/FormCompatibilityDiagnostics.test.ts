import {describe,it,expect} from "vitest";
import {compareProviderForm,boundedFormFailure,formDiagnostic,mismatchCategories,FormCompatibilityError} from "./FormCompatibilityDiagnostics.js";
import type {FormObservation,ObservedQuestionRecord} from "./domain.js";
const question={externalQuestionId:"name",questionText:"Name",answerType:"TEXT" as const,required:true,pageKey:"application",displayOrder:0,options:[]};
const approved:ObservedQuestionRecord={...question,active:true,fingerprint:"a".repeat(64)};
const file={externalFieldId:"resume",materialType:"RESUME" as const,label:"Résumé",required:true,acceptTypes:".pdf",displayOrder:1,pageKey:"application"};
const surface:FormObservation={questions:[question],materialRequirements:[file]};
const docs=[{externalId:"resume",materialType:"RESUME",mime:"application/pdf",extension:".pdf",required:true}];
const compare=(observed:FormObservation=surface,questions=[approved],restored:string[]=["name"])=>compareProviderForm(observed,questions,docs,restored);
describe("bounded structural compatibility",()=>{
 const optionalSurvey:ObservedQuestionRecord={...approved,externalQuestionId:"survey:synthetic-gender",questionText:"Gender",answerType:"SINGLE_SELECT",required:false,
  context:{classification:"SURVEY",provider:"ASHBY",jobKey:"synthetic/job",sourceFormId:"survey-form",sectionId:"demographics",sectionLabel:"",providerQuestionId:"gender",fieldId:"gender",observationVersion:"ASHBY_FORM_CLASSIFICATION_V1",confidence:"VERIFIED"},
  options:["a","b","c"].map((id,displayOrder)=>({externalOptionId:id,value:id,label:`Synthetic choice ${id}`,displayOrder}))};
 const changedSurvey={...optionalSurvey,options:optionalSurvey.options.map((option,index)=>index===0?{...option,value:"changed-value"}:option)};
 it("retains an unexecuted optional survey choice mismatch without blocking approved application preparation",()=>{
  const diagnostics=compare({...surface,questions:[question,changedSurvey]},[approved,optionalSurvey],["name"]);
  expect(diagnostics).toEqual([expect.objectContaining({category:"ANSWER_CHOICE_UNAVAILABLE",itemKind:"QUESTION",expectedRequired:false,observedRequired:false,expectedOptionCount:3,observedOptionCount:3})]);
  expect(diagnostics.filter(d=>d.material||d.applicantInputRequired)).toEqual([]);
 });
 it("requires an explicit execution exclusion and preserves ambiguous or changed survey identity blockers",()=>{
  const observed={...surface,questions:[question,changedSurvey]};
  expect(compareProviderForm(observed,[approved,optionalSurvey],docs).some(d=>d.material)).toBe(true);
  expect(compare({...observed,questions:[question,changedSurvey,changedSurvey]},[approved,optionalSurvey],["name"]).some(d=>d.material&&d.category==="QUESTION_IDENTITY_CHANGED")).toBe(true);
  expect(compare({...observed,questions:[question,{...changedSurvey,context:{...optionalSurvey.context!,fieldId:"different"}}]},[approved,optionalSurvey],["name"]).some(d=>d.material&&d.category==="QUESTION_IDENTITY_CHANGED")).toBe(true);
  expect(compare({...observed,questions:[question,{...changedSurvey,required:true}]},[approved,optionalSurvey],["name"]).some(d=>d.material&&d.category==="REQUIREDNESS_CHANGED")).toBe(true);
 });
 it.each(["included in execution","required"])("still blocks changed survey choices when %s",scope=>{
  const required=scope==="required";
  const diagnostics=compare({...surface,questions:[question,{...changedSurvey,required}]},[approved,{...optionalSurvey,required}],required?["name"]:["name",optionalSurvey.externalQuestionId]);
  expect(diagnostics).toContainEqual(expect.objectContaining({category:"ANSWER_CHOICE_UNAVAILABLE",material:true,applicantInputRequired:true}));
 });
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
 it("detects known optional questions becoming required and missing frozen authority",()=>{const ids=["670a3ba1-90a9-4055-be41-c24e8e47e497","question_8004973006","question_8004974006","eb6310fc-9439-418a-bd78-75d4095d91c2"];const old=ids.map(id=>({...approved,externalQuestionId:id,answerType:"BOOLEAN" as const,required:false}));const now=old.map(q=>({...q,required:true}));const ds=compareProviderForm({questions:now,materialRequirements:[]},old,[],[]);expect(ds.filter(d=>d.category==="REQUIREDNESS_CHANGED")).toHaveLength(4);expect(ds.filter(d=>d.category==="MISSING_APPROVED_REQUIRED_ANSWER")).toHaveLength(4);expect(compareProviderForm({questions:now,materialRequirements:[]},old,[],ids).filter(d=>d.category==="MISSING_APPROVED_REQUIRED_ANSWER")).toHaveLength(0);});
 it("blocks unavailable required controls",()=>expect(compare({...surface,questions:[{...question,availability:"HIDDEN"}]}).some(d=>d.category==="QUESTION_NOT_OBSERVABLE")).toBe(true));
 it("blocks newly disclosed hidden required controls",()=>expect(compareProviderForm({questions:[{...question,externalQuestionId:"new-hidden",availability:"HIDDEN"}],materialRequirements:[]},[],[],[]).some(d=>d.category==="QUESTION_NOT_OBSERVABLE")).toBe(true));
 it("bounds diagnostics and retains hashes without question labels",()=>{const ds=compare({...surface,questions:Array.from({length:100},(_,i)=>({...question,externalQuestionId:`new${i}`,questionText:"Private test label"}))});expect(ds).toHaveLength(64);expect(JSON.stringify(ds)).not.toContain("Private test label");expect(boundedFormFailure(new FormCompatibilityError(ds[0]),"FINAL_FORM_VALIDATION").stage).toBe("FINAL_FORM_VALIDATION");});
});

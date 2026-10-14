import {describe,expect,it} from "vitest";
import {assertApprovedProviderSurface,assertUploadAccepts} from "./ApprovedFieldExecutionIdentity.js";
const question={externalQuestionId:"name",questionText:"Name",answerType:"TEXT" as const,required:true,pageKey:"application",displayOrder:0,options:[]};
const approved={...question,active:true,fingerprint:"a".repeat(64)};
const material={externalFieldId:"resume",materialType:"RESUME" as const,label:"Résumé",required:true,acceptTypes:".pdf,.docx",displayOrder:1,pageKey:"application"};
const observation={questions:[question],materialRequirements:[material]};
const contract={externalId:"resume",materialType:"RESUME",materialFilename:"Applicant.pdf",materialMimeType:"application/pdf"};
describe("scoped upload surface",()=>{
 it("accepts only the approved meaning and file field",()=>expect(()=>assertApprovedProviderSurface(observation,[approved],[{externalId:"resume",materialType:"RESUME"}])).not.toThrow());
 it("rejects reused identifiers with changed question wording before approved answers are restored",()=>expect(()=>assertApprovedProviderSurface({...observation,questions:[{...question,questionText:"Current employer"}]},[approved],[{externalId:"resume"}])).toThrow("question changed"));
 it("rejects changed control types and duplicate identities",()=>{for(const questions of [[{...question,answerType:"NUMBER" as const}],[question,question]])expect(()=>assertApprovedProviderSurface({...observation,questions},[approved],[{externalId:"resume"}])).toThrow("question changed");});
 it("rejects changed select-option meanings",()=>{const options=[{externalOptionId:"yes",value:"yes",label:"Yes",displayOrder:0}],select={...approved,answerType:"SINGLE_SELECT" as const,options};expect(()=>assertApprovedProviderSurface({...observation,questions:[{...select,options:[{...options[0],label:"No"}]}]},[select],[{externalId:"resume"}])).toThrow("question changed");});
 it("rejects a document field reassigned to another material type",()=>expect(()=>assertApprovedProviderSurface({...observation,materialRequirements:[{...material,materialType:"COVER_LETTER" as const}]},[approved],[{externalId:"resume",materialType:"RESUME"}])).toThrow("document field changed"));
 it("rechecks the actual provider accept list before sending stored bytes",()=>{expect(()=>assertUploadAccepts(observation,contract)).not.toThrow();expect(()=>assertUploadAccepts({...observation,materialRequirements:[{...material,acceptTypes:".docx"}]},contract)).toThrow("no upload was attempted");});
 it("permits benign whitespace, required markers, and newly optional questions",()=>expect(()=>assertApprovedProviderSurface({...observation,questions:[{...question,questionText:" Name * "},{...question,externalQuestionId:"optional",required:false}]},[approved],[{externalId:"resume"}])).not.toThrow());
});

it("validates optional questions whose approved answers will be restored",()=>{const optional={...approved,externalQuestionId:"optional",required:false};expect(()=>assertApprovedProviderSurface({...observation,questions:[question,{...optional,questionText:"Changed meaning"}]},[approved,optional],[{externalId:"resume"}],["optional"])).toThrow("question changed");expect(()=>assertApprovedProviderSurface(observation,[approved,optional],[{externalId:"resume"}],["optional"])).toThrow("question changed");});

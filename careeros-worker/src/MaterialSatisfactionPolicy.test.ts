import {describe,it,expect} from "vitest";
import {evaluateMaterialSatisfaction,optionalMaterialHumanConfirmation} from "./MaterialSatisfactionPolicy.js";
import type {ResumeUploadAttempt,ResumeUploadDiagnostic} from "./domain.js";

function attempt(overrides:Partial<ResumeUploadDiagnostic>={}):ResumeUploadAttempt{
  return {result:{status:"INTERACTION_COMPLETED_PENDING_PROVIDER_VERIFICATION",interactionAttempted:true,safeMessage:null},diagnostic:{
    outcome:"PROVIDER_STATE_INDETERMINATE",network:[{sequence:1,method:"POST",host:"provider.test",pathname:"/file",resourceType:"fetch",state:"COMPLETED",status:200,durationMs:1}],
    widget:{candidateCount:1,enabled:true,attachmentPresent:false,removeControlPresent:false,replaceControlPresent:false,statusRolePresent:false,progressPresent:false,errorState:false,successState:false,additionalActionPresent:false},
    timedOut:false,observationDurationMs:1,pendingRequestCount:0,uploadHandleCreated:true,uploadTargetPresent:true,
    directTransferAttempted:true,directTransferSucceeded:true,directTransferFailed:false,fileAssociationRecognized:true,
    targetFieldCorrelated:true,fileValueAttached:false,providerErrorsPresent:false,...overrides}};
}

describe("provider-neutral material satisfaction policy",()=>{
  it("provisionally satisfies a required material after a safe pipeline with unavailable readback",()=>{
    expect(evaluateMaterialSatisfaction(true,attempt(),1)).toBe("PROVISIONALLY_SATISFIED_FOR_SUBMISSION");
    expect(attempt().diagnostic.outcome).toBe("PROVIDER_STATE_INDETERMINATE");
  });
  it("keeps deterministic attachment verification distinct",()=>expect(evaluateMaterialSatisfaction(true,
    attempt({outcome:"PROVIDER_ACCEPTED"}),1)).toBe("VERIFIED_ATTACHED"));
  it.each([
    ["transfer failure",{directTransferSucceeded:false,directTransferFailed:true}],
    ["provider error",{providerErrorsPresent:true}],
    ["wrong association",{targetFieldCorrelated:false}],
    ["ambiguous control",{widget:{...attempt().diagnostic.widget,candidateCount:2}}],
  ] as const)("blocks %s",(_label,override)=>expect(evaluateMaterialSatisfaction(true,attempt(override),1)).toBe("NOT_SATISFIED"));
  it("does not infer an optional attachment from an indeterminate upload",()=>{
    expect(evaluateMaterialSatisfaction(false,attempt(),1)).toBe("NOT_SATISFIED");
    expect(optionalMaterialHumanConfirmation(false,true,"YES")).toBe("HUMAN_CONFIRMED");
    expect(optionalMaterialHumanConfirmation(false,true,"CANNOT_TELL")).toBe("NOT_SATISFIED");
  });
});

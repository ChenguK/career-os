import {describe,expect,it,vi} from "vitest";
import type {CareerOsClient} from "./backend/CareerOsClient.js";
import type {AtsAdapter,AtsCapabilities} from "./adapters/AtsAdapter.js";
import type {SubmissionExecutionContract} from "./domain.js";
import {runAuthorizedSubmission} from "./submissionWorker.js";

const contract=(provider="SYNTHETIC_REST"):SubmissionExecutionContract=>({authorizationId:3,applicationId:4,
  sessionId:5,snapshotId:6,snapshotFingerprint:"a".repeat(64),preparationApprovalId:7,
  executionAuthorizationId:8,approvedFieldPlanId:9,planHash:"b".repeat(64),formTargetId:10,
  normalizedFormUrl:"https://submit.synthetic.test/apply",provider,capability:"FINAL_SUBMISSION",
  providerActionIdentity:"synthetic:rest-finalize",maximumSubmissionInteractions:1,submissionAuthorized:true,
  fieldPreparationAuthorized:false,materialUploadAuthorized:false,contextualAnswerAuthorized:false,
  expiresAt:new Date(Date.now()+60_000).toISOString()});

describe("provider-neutral submission orchestration",()=>{
  it("consumes exactly once immediately before one provider interaction and records indeterminate evidence",async()=>{
    const order:string[]=[];const capability={submissionSupported:true as const,
      openApplicationForm:async()=>{order.push("open");},inspectFinalizationEvidence:async()=>({providerActionIdentity:"test",classification:"READY" as const,controlCount:1,visible:true,enabled:true,nativeFormValid:true,invalidRequiredControls:[],blockerCount:0,challengePresent:false,pendingProviderState:false,observedAt:new Date().toISOString()}),inspectSubmissionControl:async()=>{order.push("inspect");return "READY" as const;},
      finalizeOnce:async()=>{order.push("provider-rest-finalize");return {interactionAttempted:true,
        outcome:"INDETERMINATE" as const,confirmationStatePresent:false,providerSubmissionReferenceHash:null,safeMessage:"pending"};}};
    const adapter:AtsAdapter={provider:"SYNTHETIC_REST",canHandle:url=>url.hostname==="submit.synthetic.test",
      capabilities:{submission:capability}};
    const client={beginSubmissionInteraction:vi.fn(async()=>{order.push("consume");}),
      recordSubmissionResult:vi.fn(async()=>({resultId:11})),recordSubmissionVerification:vi.fn()} as unknown as CareerOsClient;
    const page={goto:vi.fn(),url:()=>contract().normalizedFormUrl};
    const context={newPage:vi.fn(async()=>page),close:vi.fn()};const browser={newContext:vi.fn(async()=>context),close:vi.fn()};
    await expect(runAuthorizedSubmission(contract(),{client,adapters:[adapter],launchBrowser:async()=>browser as never}))
      .resolves.toBe("INDETERMINATE");
    expect(order).toEqual(["open","inspect","consume","provider-rest-finalize"]);
    expect(client.beginSubmissionInteraction).toHaveBeenCalledTimes(1);
    expect(client.recordSubmissionVerification).toHaveBeenCalledWith(4,11,expect.objectContaining({outcome:"INDETERMINATE"}));
  });

  it("fails invalid permission contracts before adapter resolution or browser launch",async()=>{
    const launch=vi.fn();const invalid={...contract(),materialUploadAuthorized:true} as SubmissionExecutionContract;
    await expect(runAuthorizedSubmission(invalid,{client:{} as CareerOsClient,adapters:[],launchBrowser:launch}))
      .rejects.toThrow("permissions are invalid");
    expect(launch).not.toHaveBeenCalled();
  });

  it("does not consume authority or interact when the exact provider control is unsafe",async()=>{
    const capabilities:AtsCapabilities={submission:{submissionSupported:true,openApplicationForm:async()=>undefined,
      inspectFinalizationEvidence:async()=>({providerActionIdentity:"test",classification:"AMBIGUOUS" as const,controlCount:2,visible:false,enabled:false,nativeFormValid:null,invalidRequiredControls:[],blockerCount:0,challengePresent:false,pendingProviderState:false,observedAt:new Date().toISOString()}),inspectSubmissionControl:async()=>"AMBIGUOUS",finalizeOnce:vi.fn()}};
    const adapter:AtsAdapter={provider:"SYNTHETIC_REST",canHandle:()=>true,capabilities};
    const client={beginSubmissionInteraction:vi.fn(),recordSubmissionResult:vi.fn(async()=>({resultId:12}))} as unknown as CareerOsClient;
    const context={newPage:vi.fn(async()=>({goto:vi.fn()})),close:vi.fn()};const browser={newContext:vi.fn(async()=>context),close:vi.fn()};
    await expect(runAuthorizedSubmission(contract(),{client,adapters:[adapter],launchBrowser:async()=>browser as never}))
      .resolves.toBe("REFUSED");
    expect(client.beginSubmissionInteraction).not.toHaveBeenCalled();
    expect(capabilities.submission?.finalizeOnce).not.toHaveBeenCalled();
  });
});

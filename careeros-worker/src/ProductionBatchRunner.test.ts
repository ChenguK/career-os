import * as workerModule from "./worker.js";
import { describe, expect, it, vi } from "vitest";
import type { CareerOsClient } from "./backend/CareerOsClient.js";
import { HttpBatchQueue, ProductionApplicationWorkflow } from "./ProductionBatchRunner.js";
import type { WorkerDependencies } from "./worker.js";

function dependencies(client: Partial<CareerOsClient>): WorkerDependencies {
  return { client: client as CareerOsClient, adapters: [], launchBrowser: vi.fn() as never };
}

describe("production batch workflow", () => {
  it("prepares required writing under the existing claim before retaining genuinely unverified controls", async () => {
    const assistance={kind:"APPLICATION_QUESTIONS",owner:"USER",actionableUserWork:true,resultCode:"QUESTION_HUMAN_REVIEW_REQUIRED",safeReason:"Verify the employer selection"};
    const client={getPreparation:vi.fn().mockResolvedValue({session:{state:"OBSERVED"}}),getAutomation:vi.fn().mockResolvedValue({state:"APPROVED_FOR_PREP"}),batchExecuteApproved:vi.fn().mockResolvedValue({covered:true,state:"PREPARATION_REQUIREMENTS_PENDING",operationId:null,blockers:["Required writing and control verification"]}),getPreparationNextBoundary:vi.fn().mockResolvedValueOnce({kind:"WRITING_GENERATION",owner:"CAREEROS"}).mockResolvedValue(assistance),prepareBatchWriting:vi.fn().mockResolvedValue(assistance)};
    const deps=dependencies(client);
    expect(await new ProductionApplicationWorkflow(deps).process(8,{batchId:300,item:{id:2,applicationId:8},claimToken:"current"})).toMatchObject({state:"WAITING_FOR_HUMAN",resultCode:"QUESTION_HUMAN_REVIEW_REQUIRED"});
    expect(client.prepareBatchWriting).toHaveBeenCalledExactlyOnceWith(300,2,"current");
    expect(client.batchExecuteApproved).toHaveBeenCalledTimes(2);
    expect(deps.launchBrowser).not.toHaveBeenCalled();
  });

  it('uses the canonical CAPTCHA reason for a retained inspection instead of generic manual assistance', async () => {
    const boundary = {kind:'INSPECTION_VERIFICATION',owner:'USER',actionableUserWork:true,compactReason:'CAPTCHA',resultCode:'INSPECTION_ASSISTANCE_REQUIRED',safeReason:'Complete employer verification'};
    const client = {
      getPreparation:vi.fn().mockResolvedValue({session:{id:12,state:'OPENING'}}),
      getAutomation:vi.fn().mockResolvedValue({state:'APPROVED_FOR_PREP'}),
      getActiveSupervisedBrowserSession:vi.fn().mockResolvedValue({active:true,applicationId:8,preparationSessionId:12,state:'WAITING_FOR_HUMAN'}),
      getPreparationNextBoundary:vi.fn().mockResolvedValue(boundary),
    };
    expect(await new ProductionApplicationWorkflow(dependencies(client)).process(8)).toMatchObject({
      state:'WAITING_FOR_HUMAN',compactReason:'CAPTCHA',safeReason:boundary.safeReason,
    });
  });
  it.each(["PROVIDER_IDENTITY_UNKNOWN","MATERIAL_SCOPE_EMPTY"])("keeps %s separate from verified unsupported submission",async code=>{
    const client={getPreparation:vi.fn().mockResolvedValue({session:{state:"OBSERVED"}}),getAutomation:vi.fn().mockResolvedValue({state:"APPROVED_FOR_PREP"}),batchExecuteApproved:vi.fn().mockResolvedValue({covered:true,state:code,blockers:["Verify current form"]})};
    expect(await new ProductionApplicationWorkflow(dependencies(client)).process(8,{batchId:300,item:{id:2,applicationId:8},claimToken:"current"})).toMatchObject({state:"BLOCKED",resultCode:code});
  });
  it("preserves a dispatch reached after local preparation instead of overwriting it with review",async()=>{
    const client={getPreparation:vi.fn().mockResolvedValue({session:{state:"OBSERVED"}}),getAutomation:vi.fn().mockResolvedValue({state:"APPROVED_FOR_PREP"}),batchExecuteApproved:vi.fn().mockResolvedValueOnce({covered:true,operationId:null,blockers:["Materials not ready"]}).mockResolvedValue({covered:true,operationId:"root",state:"AUTHORIZED",blockers:[]}),getPreparationNextBoundary:vi.fn().mockResolvedValue({kind:"WRITING_GENERATION",owner:"CAREEROS"}),prepareBatchWriting:vi.fn().mockResolvedValue({kind:"FINAL_REVIEW",owner:"USER"})};
    expect(await new ProductionApplicationWorkflow(dependencies(client)).process(8,{batchId:300,item:{id:2,applicationId:8},claimToken:"current"})).toMatchObject({state:"READY_FOR_SUBMISSION",resultCode:"APPLICATION_EXECUTION_DISPATCHED"});expect(client.batchExecuteApproved).toHaveBeenCalledTimes(2);expect(client.prepareBatchWriting).toHaveBeenCalledOnce();
  });
  it("does not turn unsupported submission capability into an applicant approval",async()=>{
    const client={getPreparation:vi.fn().mockResolvedValue({session:{state:"OBSERVED"}}),getAutomation:vi.fn().mockResolvedValue({state:"APPROVED_FOR_PREP"}),batchExecuteApproved:vi.fn().mockResolvedValue({covered:true,state:"UNSUPPORTED",blockers:["Verified final submission is unavailable for this provider."]}),getPreparationNextBoundary:vi.fn()};
    expect(await new ProductionApplicationWorkflow(dependencies(client)).process(8,{batchId:300,item:{id:2,applicationId:8},claimToken:"current"})).toMatchObject({state:"BLOCKED",resultCode:"PROVIDER_SUBMISSION_UNSUPPORTED"});expect(client.getPreparationNextBoundary).not.toHaveBeenCalled();
  });
  it("fails a stalled local checkpoint without repeating context capture or creating review",async()=>{
    const boundary={kind:"JOB_CONTEXT_CAPTURE",owner:"CAREEROS",actionableUserWork:false};
    const client={getPreparation:vi.fn().mockResolvedValue({session:{state:"OBSERVED"},jobContextRequired:true}),getAutomation:vi.fn().mockResolvedValue({state:"APPROVED_FOR_PREP"}),getPreparationNextBoundary:vi.fn().mockResolvedValue(boundary),continueJobContext:vi.fn().mockResolvedValue(boundary)};
    expect(await new ProductionApplicationWorkflow(dependencies(client)).process(8,{batchId:300,item:{id:2,applicationId:8},claimToken:"current"})).toMatchObject({state:"FAILED",resultCode:"LOCAL_PREPARATION_STALLED"});expect(client.continueJobContext).toHaveBeenCalledOnce();
  });
  it("continues recovered job context into full execution using the same claim without review",async()=>{
    let recovered=false;
    const client={getPreparation:vi.fn().mockImplementation(async()=>({session:{state:"OBSERVED"},jobContextRequired:!recovered})),getAutomation:vi.fn().mockResolvedValue({state:"APPROVED_FOR_PREP"}),getPreparationNextBoundary:vi.fn().mockResolvedValue({kind:"JOB_CONTEXT_CAPTURE",owner:"CAREEROS"}),continueJobContext:vi.fn().mockImplementation(async()=>{recovered=true;return {kind:"FINAL_REVIEW",owner:"USER",actionableUserWork:true,resultCode:"FINAL_REVIEW_REQUIRED"};}),batchExecuteApproved:vi.fn().mockResolvedValue({covered:true,operationId:"fresh-root",state:"AUTHORIZED",blockers:[]})};
    const claim={batchId:300,item:{id:2,applicationId:8},claimToken:"current"};
    expect(await new ProductionApplicationWorkflow(dependencies(client)).process(8,claim)).toMatchObject({resultCode:"APPLICATION_EXECUTION_DISPATCHED"});expect(client.batchExecuteApproved).toHaveBeenCalledExactlyOnceWith(300,2,"current");
  });
  it("delegates full batch consent to existing execution without a second preparation or review approval",async()=>{
    const client={getPreparation:vi.fn().mockResolvedValue({session:{id:10,state:"READY_FOR_REVIEW"}}),getAutomation:vi.fn().mockResolvedValue({state:"APPROVED_FOR_PREP"}),batchExecuteApproved:vi.fn().mockResolvedValue({covered:true,operationId:"root",state:"AUTHORIZED",blockers:[]}),batchApprovedFields:vi.fn()};
    const result=await new ProductionApplicationWorkflow(dependencies(client)).process(8,{batchId:300,item:{id:2,applicationId:8},claimToken:"current"});
    expect(client.batchExecuteApproved).toHaveBeenCalledWith(300,2,"current");expect(client.batchApprovedFields).not.toHaveBeenCalled();expect(result).toMatchObject({state:"READY_FOR_SUBMISSION",resultCode:"APPLICATION_EXECUTION_DISPATCHED"});expect(result.safeReason).toContain("confirmation is still required");
  });
  it("routes exact full-execution blockers without falling back to preparation-only authority",async()=>{
    const client={getPreparation:vi.fn().mockResolvedValue({session:{state:"OBSERVED"}}),getAutomation:vi.fn().mockResolvedValue({state:"APPROVED_FOR_PREP"}),batchExecuteApproved:vi.fn().mockResolvedValue({covered:true,operationId:null,blockers:["Previous submission outcome is uncertain"]}),batchApprovedFields:vi.fn(),getPreparationNextBoundary:vi.fn().mockResolvedValue({kind:"SUBMISSION",owner:"USER",actionableUserWork:true})};
    const result=await new ProductionApplicationWorkflow(dependencies(client)).process(8,{batchId:300,item:{id:2,applicationId:8},claimToken:"current"});expect(result).toMatchObject({state:"WAITING_FOR_HUMAN",safeReason:"Previous submission outcome is uncertain"});expect(client.batchApprovedFields).not.toHaveBeenCalled();
  });
  it("uses the current batch claim to fill an approved plan and stops for review without submission",async()=>{
    const authority={sessionId:10,preparationApprovalId:20,planHash:"a".repeat(64)};
    const client={getPreparation:vi.fn().mockResolvedValueOnce({session:{id:10,state:"WAITING_FOR_USER"}}).mockResolvedValue({session:{id:10,state:"READY_FOR_REVIEW"}}),getAutomation:vi.fn().mockResolvedValue({state:"APPROVED_FOR_PREP"}),batchExecuteApproved:vi.fn().mockResolvedValue({covered:false,blockers:[]}),batchApprovedFields:vi.fn().mockResolvedValue(authority)};
    const run=vi.spyOn(workerModule,"runApplication").mockResolvedValue("SYNTHETIC");
    try{const deps=dependencies(client);const result=await new ProductionApplicationWorkflow(deps).process(8,{batchId:300,item:{id:2,applicationId:8},claimToken:"current"});expect(client.batchApprovedFields).toHaveBeenCalledWith(300,2,"current");expect(run).toHaveBeenCalledWith(8,deps,authority);expect(result).toMatchObject({state:"WAITING_FOR_HUMAN",resultCode:"FINAL_REVIEW_REQUIRED"});expect(deps.launchBrowser).not.toHaveBeenCalled();}finally{run.mockRestore();}
  });
  it("routes an existing safety blocker to assistance without contacting the provider or granting authority",async()=>{const client={getPreparation:vi.fn().mockResolvedValue({session:null}),getAutomation:vi.fn().mockResolvedValue({state:"BLOCKED"}),initializePreparation:vi.fn(),batchApprovedFields:vi.fn()};const deps=dependencies(client);expect(await new ProductionApplicationWorkflow(deps).process(8)).toMatchObject({state:"WAITING_FOR_HUMAN",compactReason:"MANUAL",resultCode:"APPLICATION_SAFETY_BLOCKED"});expect(client.initializePreparation).not.toHaveBeenCalled();expect(client.batchApprovedFields).not.toHaveBeenCalled();expect(deps.launchBrowser).not.toHaveBeenCalled();});
  it("does not manufacture applicant work while an existing execution owns progress",async()=>{const client={getPreparation:vi.fn().mockResolvedValue({session:{state:"OBSERVED"}}),getAutomation:vi.fn().mockResolvedValue({state:"APPROVED_FOR_PREP"}),getPreparationNextBoundary:vi.fn().mockResolvedValue({kind:"APPLICATION_EXECUTION",owner:"CAREEROS",actionableUserWork:false,resultCode:"APPLICATION_EXECUTION_PROCESSING",safeReason:"Existing execution is processing"})};const deps=dependencies(client);expect(await new ProductionApplicationWorkflow(deps).process(8)).toMatchObject({state:"BLOCKED",resultCode:"APPLICATION_EXECUTION_PROCESSING"});expect(deps.launchBrowser).not.toHaveBeenCalled();});
  it("recovers missing local context before attempting execution authority",async()=>{
    const client={getPreparation:vi.fn().mockResolvedValue({session:{state:"WAITING_FOR_USER"},jobContextRequired:true}),getAutomation:vi.fn().mockResolvedValue({state:"NEEDS_ANSWERS"}),getPreparationNextBoundary:vi.fn().mockResolvedValue({kind:"JOB_CONTEXT_CAPTURE",owner:"CAREEROS"}),continueJobContext:vi.fn().mockResolvedValue({kind:"APPLICATION_QUESTIONS",owner:"USER",actionableUserWork:true,compactReason:"QUESTION",resultCode:"QUESTION_HUMAN_REVIEW_REQUIRED"}),batchExecuteApproved:vi.fn()};
    expect(await new ProductionApplicationWorkflow(dependencies(client)).process(7)).toMatchObject({state:"WAITING_FOR_HUMAN",resultCode:"QUESTION_HUMAN_REVIEW_REQUIRED"});
    expect(client.continueJobContext).toHaveBeenCalledWith(7);expect(client.batchExecuteApproved).not.toHaveBeenCalled();
  });
  it("runs CareerOS-owned writing before pausing for the actual generated-draft review",async()=>{
    const client={getPreparation:vi.fn().mockResolvedValue({session:{state:"OBSERVED"}}),getAutomation:vi.fn().mockResolvedValue({state:"NEEDS_ANSWERS"}),getPreparationNextBoundary:vi.fn().mockResolvedValue({kind:"WRITING_GENERATION",owner:"CAREEROS",batchPolicy:"CONTINUE"}),prepareOwnedWork:vi.fn().mockResolvedValue({kind:"WRITING",owner:"USER",compactReason:"REVIEW",resultCode:"COVER_LETTER_WRITING_REVIEW_REQUIRED",safeReason:"Cover Letter"}),initializePreparation:vi.fn()};
    const deps=dependencies(client);const result=await new ProductionApplicationWorkflow(deps).process(8);
    expect(client.prepareOwnedWork).toHaveBeenCalledWith(8);expect(result).toMatchObject({state:"WAITING_FOR_HUMAN",resultCode:"COVER_LETTER_WRITING_REVIEW_REQUIRED"});expect(deps.launchBrowser).not.toHaveBeenCalled();expect(client.initializePreparation).not.toHaveBeenCalled();
  });
  it("routes writing-service exceptions to writing assistance without replaying execution",async()=>{
    const client={getPreparation:vi.fn().mockResolvedValue({session:{state:"OBSERVED"}}),getAutomation:vi.fn().mockResolvedValue({state:"NEEDS_ANSWERS"}),batchExecuteApproved:vi.fn().mockResolvedValue({covered:true,operationId:null,blockers:["Writing required"]}),getPreparationNextBoundary:vi.fn().mockResolvedValue({kind:"WRITING_GENERATION",owner:"CAREEROS"}),prepareBatchWriting:vi.fn().mockRejectedValue(new Error("Provider unavailable"))};
    expect(await new ProductionApplicationWorkflow(dependencies(client)).process(8,{batchId:300,item:{id:2,applicationId:8},claimToken:"current"})).toMatchObject({state:"WAITING_FOR_HUMAN",resultCode:"COVER_LETTER_WRITING_REVIEW_REQUIRED"});expect(client.batchExecuteApproved).toHaveBeenCalledOnce();expect(client.prepareBatchWriting).toHaveBeenCalledOnce();
  });
  it("ends cleanly when the backend pauses after all remaining items become Human Review", async () => {
    const request = vi.fn()
      .mockResolvedValueOnce(new Response("{}", { status: 400 }))
      .mockResolvedValueOnce(new Response(JSON.stringify({ state: "PAUSED" }), { status: 200 }));
    await expect(new HttpBatchQueue("http://localhost", request).claimNext(1)).resolves.toBeNull();
    expect(request).toHaveBeenCalledTimes(2);
  });

  it("queues existing final-review work without contacting the provider", async () => {
    const client = {
      getPreparation: vi.fn().mockResolvedValue({ capability: "READY_FOR_REVIEW", session: { id: 718, applicationId: 410, state: "READY_FOR_REVIEW", normalizedFormUrl: "https://jobs.ashbyhq.com/luminary/job" } }),
      getAutomation: vi.fn().mockResolvedValue({ state: "APPROVED_FOR_PREP", submissionMode: "PREPARE_ONLY" }),
      initializePreparation: vi.fn(),
    };
    const result = await new ProductionApplicationWorkflow(dependencies(client)).process(410);
    expect(result).toEqual(expect.objectContaining({ state: "WAITING_FOR_HUMAN", compactReason: "REVIEW" }));
    expect(client.initializePreparation).not.toHaveBeenCalled();
  });

  it("reports retained browser assistance instead of retrying a failed preparation", async () => {
    const client = {
      getPreparation: vi.fn().mockResolvedValue({session:{state:"FAILED"}}),
      getAutomation: vi.fn().mockResolvedValue({state:"APPROVED_FOR_PREP"}),
      getPreparationNextBoundary: vi.fn().mockResolvedValue({
        kind:"CAPTCHA", actionableUserWork:true, compactReason:"CAPTCHA",
        resultCode:"CAPTCHA_REQUIRED", safeReason:"Complete the challenge in the existing browser."
      }),
      initializePreparation: vi.fn()
    };
    const deps = dependencies(client);
    expect(await new ProductionApplicationWorkflow(deps).process(8)).toMatchObject({
      state:"WAITING_FOR_HUMAN", resultCode:"CAPTCHA_REQUIRED"
    });
    expect(client.initializePreparation).not.toHaveBeenCalled();
    expect(deps.launchBrowser).not.toHaveBeenCalled();
  });

  it("does not retry an existing failed preparation session", async () => {
    const client = {
      getPreparation: vi.fn().mockResolvedValue({ capability: "INSPECTION", session: { id: 2, applicationId: 8, state: "FAILED", normalizedFormUrl: "https://jobs.ashbyhq.com/simpleclosure/job" } }),
      getAutomation: vi.fn().mockResolvedValue({ state: "APPROVED_FOR_PREP", submissionMode: "PREPARE_ONLY" }),
      initializePreparation: vi.fn(),
      getPreparationNextBoundary: vi.fn().mockResolvedValue({kind:"BLOCKED",actionableUserWork:false}),
    };
    const result = await new ProductionApplicationWorkflow(dependencies(client)).process(8);
    expect(result).toEqual(expect.objectContaining({ state: "FAILED", resultCode: "PREPARATION_SESSION_FAILED" }));
    expect(client.initializePreparation).not.toHaveBeenCalled();
  });
});

it.each(['INITIALIZED','OPENING'])('uses the owned observation worker and releases a challenged batch item from %s',async state=>{
 const client={
  getPreparation:vi.fn().mockResolvedValue({session:{id:202,state}}),
  getAutomation:vi.fn().mockResolvedValue({state:'APPROVED_FOR_PREP'}),
  launchObservationWorker:vi.fn(),
  getPreparationNextBoundary:vi.fn().mockResolvedValue({compactReason:'CAPTCHA',resultCode:'INSPECTION_ASSISTANCE_REQUIRED',safeReason:'Complete employer verification'}),
  getActiveSupervisedBrowserSession:vi.fn().mockResolvedValue({active:true,applicationId:203,preparationSessionId:202,state:'WAITING_FOR_HUMAN'}),
 };
 const deps=dependencies(client as unknown as Partial<CareerOsClient>);
 const result=await new ProductionApplicationWorkflow(deps).process(203,{batchId:204,item:{id:205,applicationId:203},claimToken:'private'});
 expect(result).toMatchObject({state:'WAITING_FOR_HUMAN',resultCode:'INSPECTION_ASSISTANCE_REQUIRED'});
 expect(client.launchObservationWorker).toHaveBeenCalledTimes(state==='INITIALIZED'?1:0);
 expect(deps.launchBrowser).not.toHaveBeenCalled();
});

it('continues after the child saves a verified observation without a parent browser launch',async()=>{
 const client={
  getPreparation:vi.fn().mockResolvedValueOnce({session:{id:202,state:'INITIALIZED'}}).mockResolvedValue({session:{id:202,state:'WAITING_FOR_USER'}}),
  getAutomation:vi.fn().mockResolvedValue({state:'APPROVED_FOR_PREP'}),
  launchObservationWorker:vi.fn(),observationWorkerRunning:vi.fn().mockResolvedValueOnce(true).mockResolvedValue(false),getActiveSupervisedBrowserSession:vi.fn().mockResolvedValue(null),
  batchExecuteApproved:vi.fn().mockResolvedValue({covered:true,operationId:'owned-execution'}),
 };
 const deps=dependencies(client as unknown as Partial<CareerOsClient>);
 expect(await new ProductionApplicationWorkflow(deps).process(203,{batchId:204,item:{id:205,applicationId:203},claimToken:'private'})).toMatchObject({resultCode:'APPLICATION_EXECUTION_DISPATCHED'});
 expect(client.launchObservationWorker).toHaveBeenCalledOnce();expect(client.batchExecuteApproved).toHaveBeenCalledOnce();expect(deps.launchBrowser).not.toHaveBeenCalled();
});

it('retains the recorded failure category when an owned inspection stops',async()=>{
 const evidence={category:'APPLICATION_LISTING_CLOSED',providerMutated:false};
 const client={getPreparation:vi.fn().mockResolvedValueOnce({session:{id:202,state:'INITIALIZED'}}).mockResolvedValue({session:{id:202,state:'FAILED'}}),getAutomation:vi.fn().mockResolvedValue({state:'APPROVED_FOR_PREP'}),launchObservationWorker:vi.fn(),getActiveSupervisedBrowserSession:vi.fn().mockResolvedValue(null),getObservationFailure:vi.fn().mockResolvedValue(evidence)};
 const deps=dependencies(client as unknown as Partial<CareerOsClient>);
 await expect(new ProductionApplicationWorkflow(deps).process(203,{batchId:204,item:{id:205,applicationId:203},claimToken:'private'})).rejects.toMatchObject({evidence});
 expect(client.launchObservationWorker).toHaveBeenCalledOnce();
 expect(deps.launchBrowser).not.toHaveBeenCalled();
});

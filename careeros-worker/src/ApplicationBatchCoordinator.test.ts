import {BackendRequestError} from "./backend/CareerOsClient.js";
import{describe,it,expect,vi}from"vitest";import{ApplicationBatchCoordinator,type BatchClaim,type BatchItemOutcome}from"./ApplicationBatchCoordinator.js";
describe("ApplicationBatchCoordinator",()=>{it("runs mixed providers strictly sequentially and continues after human outcomes",async()=>{const claims:BatchClaim[]=[1,2,3,4,5,6].map(id=>({batchId:9,item:{id,applicationId:id},claimToken:`t${id}`}));let active=0,max=0;const outcomes:BatchItemOutcome[]=[{state:"COMPLETED",resultCode:"ASHBY_READY",safeReason:"ready"},{state:"WAITING_FOR_HUMAN",compactReason:"QUESTION",resultCode:"HUMAN_ONLY_RESPONSE_REQUIRED",safeReason:"question"},{state:"COMPLETED",resultCode:"GREENHOUSE_READY",safeReason:"ready"},{state:"WAITING_FOR_HUMAN",compactReason:"CAPTCHA",resultCode:"CHALLENGE",safeReason:"captcha"},{state:"COMPLETED",resultCode:"GENERIC_READY",safeReason:"ready"},{state:"COMPLETED",resultCode:"SYNTHETIC_READY",safeReason:"ready"}];const reports:unknown[]=[];const queue={claimNext:vi.fn(async()=>claims.shift()??null),report:vi.fn(async(...args:unknown[])=>{reports.push(args)})};const workflow={process:vi.fn(async(id:number)=>{active++;max=Math.max(max,active);await Promise.resolve();active--;return outcomes[id-1]})};expect(await new ApplicationBatchCoordinator(queue,workflow).run(9)).toBe(6);expect(max).toBe(1);expect(reports).toHaveLength(6);expect(workflow.process).toHaveBeenCalledTimes(6);});it("turns one application exception into bounded failure and keeps going",async()=>{const claims=[{batchId:1,item:{id:1,applicationId:1},claimToken:"a"},{batchId:1,item:{id:2,applicationId:2},claimToken:"b"}];const queue={claimNext:vi.fn(async()=>claims.shift()??null),report:vi.fn(async()=>{})};const workflow={process:vi.fn(async(id:number)=>{if(id===1)throw new Error("fixture changed");return{state:"COMPLETED",resultCode:"READY",safeReason:"ready"}as const})};expect(await new ApplicationBatchCoordinator(queue,workflow).run(1)).toBe(2);expect(queue.report).toHaveBeenCalledWith(1,1,expect.objectContaining({state:"FAILED",claimToken:"a"}));});});

it("classifies a verified eligibility conflict as a skip and continues eligible peers without retry",async()=>{const claims=[{batchId:1,item:{id:1,applicationId:1},claimToken:"a"},{batchId:1,item:{id:2,applicationId:2},claimToken:"b"}];const queue={claimNext:vi.fn(async()=>claims.shift()??null),report:vi.fn(async()=>{})};const workflow={process:vi.fn(async(id:number)=>{if(id===1)throw new BackendRequestError(409,"Five office days conflict with remote work",null,"JOB_ELIGIBILITY_CONFLICT");return {state:"COMPLETED",resultCode:"READY",safeReason:"ready"} as const;})};expect(await new ApplicationBatchCoordinator(queue,workflow).run(1)).toBe(2);expect(queue.report).toHaveBeenCalledWith(1,1,expect.objectContaining({state:"SKIPPED",resultCode:"JOB_ELIGIBILITY_CONFLICT"}));expect(workflow.process).toHaveBeenCalledTimes(2);});

import {CareerOsClient} from "./backend/CareerOsClient.js";

it("correlates an HTTP 500 with the failed item without logging request credentials", async () => {
  const claim = {batchId: 222, item: {id: 302, applicationId: 14948}, claimToken: "private-token"};
  const claimNext = vi.fn().mockResolvedValueOnce(claim).mockResolvedValueOnce(null);
  const report = vi.fn().mockResolvedValue(undefined);
  const client = new CareerOsClient("http://localhost", vi.fn().mockResolvedValue(new Response(null, {status: 500})));
  const log = vi.spyOn(console, "error").mockImplementation(() => {});
  try {
    const coordinator = new ApplicationBatchCoordinator({claimNext, report}, {
      async process() {
        await client.prepareBatchWriting(claim.batchId, claim.item.id, claim.claimToken);
        throw new Error("Unexpected success");
      },
    });
    expect(await coordinator.run(222)).toBe(1);
    expect(report).toHaveBeenCalledOnce();
    expect(report).toHaveBeenCalledWith(222, 302, expect.objectContaining({state: "FAILED"}));
    expect(JSON.parse(log.mock.calls[0][0])).toEqual({
      event: "application_workflow_backend_failure",
      batchId: 222, itemId: 302, applicationId: 14948,
      operation: "POST /api/application-batches/222/items/302/writing",
      status: 500, category: "UNCLASSIFIED_BACKEND_ERROR",
    });
  } finally {
    log.mockRestore();
  }
});

import {ObservationRunFailure, failureEvidence} from "./ObservationFailure.js";
import {ObservationContractError} from "./ObservationContract.js";

it.each([
 ["APPLICATION_DESTINATION_IDENTITY_UNVERIFIED","WAITING_FOR_HUMAN","APPLICATION_LINK_REVIEW_REQUIRED"],
 ["APPLICATION_LISTING_CLOSED","SKIPPED","JOB_CLOSED"],
] as const)("classifies recorded %s and continues independent peers",async(category,state,resultCode)=>{
 const claims=[{batchId:202,item:{id:1,applicationId:1},claimToken:"one"},{batchId:202,item:{id:2,applicationId:2},claimToken:"two"}];
 const queue={claimNext:vi.fn(async()=>claims.shift()??null),report:vi.fn(async()=>{})};
 const cause=new ObservationContractError(category);
 const evidence=failureEvidence(cause,{provider:"GENERIC_HTML",phase:"FORM_DISCOVERY",operation:"FORM_DISCOVERY",
  formDiscovered:false,collectionBegan:false,controlCount:null,normalizationBegan:false,persistenceBegan:false,
  persistenceCompleted:false,providerMutated:false,observedAt:new Date().toISOString()});
 const workflow={process:vi.fn(async(app:number)=>{
  if(app===1)throw new ObservationRunFailure(evidence,cause);
  return {state:"COMPLETED",resultCode:"FIXTURE_COMPLETED",safeReason:"Synthetic peer completed"} as const;
 })};
 expect(await new ApplicationBatchCoordinator(queue,workflow).run(202)).toBe(2);
 expect(queue.report).toHaveBeenCalledWith(202,1,expect.objectContaining({
  state,resultCode,
 }));
 expect(queue.report).toHaveBeenCalledWith(202,2,expect.objectContaining({state:"COMPLETED"}));
});

import {describe,expect,it,vi} from "vitest";
import type {CareerOsClient} from "./backend/CareerOsClient.js";
import {runContinuousSupervisedPreparation} from "./continuousSessionWorker.js";

describe("continuous supervised browser lifecycle",()=>{
  it("does not create a lifecycle when backend rejects historical continuation evidence",async()=>{
    const client={getPreparationExecutionEvidence:vi.fn().mockResolvedValue({attemptId:31,attempt:{terminalStatus:"FAILED_AFTER_MUTATION"}}),
      getPreparationContinuationEligibility:vi.fn().mockResolvedValue({eligible:false,reasonCode:"FIELDS_INCOMPLETE",attemptId:31}),
      createSupervisedBrowserSession:vi.fn()} as unknown as CareerOsClient;
    await expect(runContinuousSupervisedPreparation(7,{client},{sessionId:19,snapshotId:23,
      preparationApprovalId:29,executionAuthorizationId:30,approvedFieldPlanId:32,
      materials:[{materialId:33,materialType:"RESUME",externalId:"resume"}],planHash:"a".repeat(64),optionalExternalIds:[]}))
      .rejects.toThrow("FIELDS_INCOMPLETE");
    expect(client.createSupervisedBrowserSession).not.toHaveBeenCalled();
  });
  it("resolves restoration authority before creating a lifecycle or browser",async()=>{
    const setState=vi.fn().mockResolvedValue({});
    const client={
      getPreparationExecutionEvidence:vi.fn().mockResolvedValue({attemptId:31,attempt:{terminalStatus:null}}),
      getPreparationContinuationEligibility:vi.fn().mockResolvedValue({eligible:true,anchorMode:"ACTIVE_EXECUTION",attemptId:31}),
      createSupervisedBrowserSession:vi.fn().mockResolvedValue({sessionId:"synthetic-browser"}),
      getSnapshotQuestions:vi.fn().mockResolvedValue([]),
      authorizeTextRestoration:vi.fn().mockRejectedValue(new Error("synthetic authority selection failure")),
      setSupervisedBrowserSessionState:setState,
      finishPreparationExecutionAttempt:vi.fn().mockResolvedValue({}),
    } as unknown as CareerOsClient;
    await expect(runContinuousSupervisedPreparation(7,{client},{sessionId:19,snapshotId:23,
      preparationApprovalId:29,executionAuthorizationId:30,approvedFieldPlanId:32,
      materials:[{materialId:33,materialType:"RESUME",externalId:"resume"}],planHash:"a".repeat(64),optionalExternalIds:[]}))
      .rejects.toThrow("synthetic authority selection failure");
    expect(client.createSupervisedBrowserSession).not.toHaveBeenCalled();
    expect(setState).not.toHaveBeenCalled();
  });
});

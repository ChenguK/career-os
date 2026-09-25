import {describe,expect,it,vi} from "vitest";
import type {CareerOsClient} from "./backend/CareerOsClient.js";
import {runContinuousSupervisedPreparation} from "./continuousSessionWorker.js";

describe("continuous supervised browser lifecycle",()=>{
  it("does not create a lifecycle for a terminal field execution",async()=>{
    const client={getPreparationExecutionEvidence:vi.fn().mockResolvedValue({attemptId:31,attempt:{terminalStatus:"FAILED_AFTER_MUTATION"}}),
      createSupervisedBrowserSession:vi.fn()} as unknown as CareerOsClient;
    await expect(runContinuousSupervisedPreparation(7,{client},{sessionId:19,snapshotId:23,
      preparationApprovalId:29,executionAuthorizationId:30,approvedFieldPlanId:32,
      materials:[{materialId:33,materialType:"RESUME",externalId:"resume"}],planHash:"a".repeat(64),optionalExternalIds:[]}))
      .rejects.toThrow("Terminal preparation execution");
    expect(client.createSupervisedBrowserSession).not.toHaveBeenCalled();
  });
  it("terminalizes a newly created lifecycle when local setup fails before browser launch",async()=>{
    const setState=vi.fn().mockResolvedValue({});
    const client={
      getPreparationExecutionEvidence:vi.fn().mockResolvedValue({attemptId:31,attempt:{terminalStatus:null}}),
      createSupervisedBrowserSession:vi.fn().mockResolvedValue({sessionId:"synthetic-browser"}),
      getSnapshotQuestions:vi.fn().mockRejectedValue(new Error("synthetic setup failure")),
      setSupervisedBrowserSessionState:setState,
      finishPreparationExecutionAttempt:vi.fn().mockResolvedValue({}),
    } as unknown as CareerOsClient;
    await expect(runContinuousSupervisedPreparation(7,{client},{sessionId:19,snapshotId:23,
      preparationApprovalId:29,executionAuthorizationId:30,approvedFieldPlanId:32,
      materials:[{materialId:33,materialType:"RESUME",externalId:"resume"}],planHash:"a".repeat(64),optionalExternalIds:[]}))
      .rejects.toThrow("synthetic setup failure");
    expect(setState).toHaveBeenCalledWith("synthetic-browser","FAILED");
  });
});

import {describe,expect,it,vi} from "vitest";
import type {CareerOsClient} from "./backend/CareerOsClient.js";
import {assertApprovedSurface,runContinuousSupervisedPreparation} from "./continuousSessionWorker.js";

describe("continuous supervised browser lifecycle",()=>{
  it("accepts a current surface covered by the immutable approved identities",()=>expect(()=>assertApprovedSurface({questions:[{externalQuestionId:"approved",questionText:"Approved",answerType:"TEXT",required:true,pageKey:"application",displayOrder:0,options:[]}],materialRequirements:[{externalFieldId:"cover",materialType:"COVER_LETTER",label:"Cover",required:true,acceptTypes:"application/pdf",displayOrder:1,pageKey:"application"}]},[{externalQuestionId:"approved",questionText:"Approved",answerType:"TEXT",required:true,pageKey:"application",displayOrder:0,options:[],fingerprint:"a".repeat(64),active:true}],[{externalId:"cover"}])).not.toThrow());
  it("classifies a newly disclosed required question as stale before mutation",()=>expect(()=>assertApprovedSurface({questions:[{externalQuestionId:"new-required",questionText:"New",answerType:"TEXT",required:true,pageKey:"application",displayOrder:0,options:[]}],materialRequirements:[]},[],[])).toThrow("required fields that need review"));
  it("does not invalidate an approved plan for a newly disclosed optional question",()=>expect(()=>assertApprovedSurface({questions:[{externalQuestionId:"optional",questionText:"Optional",answerType:"TEXT",required:false,pageKey:"application",displayOrder:0,options:[]}],materialRequirements:[]},[],[])).not.toThrow());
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
  it("uses terminal historical lineage for completed-review reconstruction without retry eligibility",async()=>{
    const client={
      getPreparationExecutionEvidence:vi.fn().mockResolvedValue({attemptId:407,attempt:{terminalStatus:"FAILED_AFTER_MUTATION"}}),
      getPreparationContinuationEligibility:vi.fn(),
      getSnapshotQuestions:vi.fn().mockResolvedValue([]),
      authorizeTextRestoration:vi.fn().mockRejectedValue(new Error("stop before provider")),
      createSupervisedBrowserSession:vi.fn(),
    } as unknown as CareerOsClient;
    await expect(runContinuousSupervisedPreparation(2517,{client},{sessionId:4813,snapshotId:3980,preparationApprovalId:3392,
      executionAuthorizationId:3436,approvedFieldPlanId:2783,materials:[{materialId:360,materialType:"COVER_LETTER",externalId:"id:jobs-app-field-cover_letter"}],
      planHash:"a".repeat(64),optionalExternalIds:[]},undefined,true)).rejects.toThrow("stop before provider");
    expect(client.getPreparationContinuationEligibility).not.toHaveBeenCalled();
    expect(client.authorizeTextRestoration).toHaveBeenCalledOnce();
    expect(client.createSupervisedBrowserSession).not.toHaveBeenCalled();
  });
  it("rejects completed-review reconstruction when the historical execution is still active",async()=>{
    const client={getPreparationExecutionEvidence:vi.fn().mockResolvedValue({attemptId:407,attempt:{terminalStatus:null}}),
      getPreparationContinuationEligibility:vi.fn(),getSnapshotQuestions:vi.fn()} as unknown as CareerOsClient;
    await expect(runContinuousSupervisedPreparation(2517,{client},{sessionId:4813,snapshotId:3980,preparationApprovalId:3392,
      executionAuthorizationId:3436,approvedFieldPlanId:2783,materials:[{materialId:360,materialType:"COVER_LETTER",externalId:"id:jobs-app-field-cover_letter"}],
      planHash:"a".repeat(64),optionalExternalIds:[]},undefined,true)).rejects.toThrow("requires terminal historical execution evidence");
    expect(client.getPreparationContinuationEligibility).not.toHaveBeenCalled();
    expect(client.getSnapshotQuestions).not.toHaveBeenCalled();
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
  it("acknowledges the exact recovery owner before reconstruction and reuses its bound lifecycle",async()=>{
    const order:string[]=[];
    const client={
      getPreparationExecutionEvidence:vi.fn().mockResolvedValue({attemptId:407,attempt:{terminalStatus:"FAILED_AFTER_MUTATION"}}),
      getPreparationContinuationEligibility:vi.fn(),
      acknowledgeRecoveryDispatch:vi.fn().mockImplementation(async()=>{order.push("acknowledged");}),
      getSnapshotQuestions:vi.fn().mockResolvedValue([]),
      authorizeTextRestoration:vi.fn().mockImplementation(async()=>{order.push("authority");throw new Error("stop before provider");}),
      createSupervisedBrowserSession:vi.fn(),getSupervisedBrowserSession:vi.fn(),
    } as unknown as CareerOsClient;
    await expect(runContinuousSupervisedPreparation(2517,{client},{sessionId:4813,snapshotId:3980,preparationApprovalId:3392,
      executionAuthorizationId:3436,approvedFieldPlanId:2783,materials:[{materialId:360,materialType:"COVER_LETTER",externalId:"id:jobs-app-field-cover_letter"}],
      planHash:"a".repeat(64),optionalExternalIds:[],recovery:{dispatchId:"00000000-0000-0000-0000-000000000001",workerId:"worker-1",supervisedBrowserSessionId:"lifecycle-1"}})).rejects.toThrow("Recovery failed at AUTHORIZE_RESTORATION");
    expect(order).toEqual(["acknowledged","authority"]);expect(client.getPreparationContinuationEligibility).not.toHaveBeenCalled();expect(client.createSupervisedBrowserSession).not.toHaveBeenCalled();expect(client.getSupervisedBrowserSession).not.toHaveBeenCalled();
  });
});

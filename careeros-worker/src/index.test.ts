import { describe, expect, it, vi } from "vitest";

import type { CareerOsClient } from "./backend/CareerOsClient.js";
import { isMainModule, requiresPreparationExecution, startWorker } from "./index.js";

describe("worker startup", () => {
  it("job-context capture cannot borrow execution, upload or submission authority",async()=>{
    const launchBrowser=vi.fn(),client={} as CareerOsClient;
    for(const key of ['CAREEROS_BATCH_ID','CAREEROS_SUBMISSION_AUTHORIZATION_ID','CAREEROS_PREPARATION_APPROVAL_ID','CAREEROS_PROVIDER_UPLOAD_OPERATION_ID','CAREEROS_SUPERVISED_CONTINUATION'])await expect(startWorker({CAREEROS_APPLICATION_ID:'7',CAREEROS_JOB_CONTEXT_SESSION_ID:'13949',[key]:'1'},{client,launchBrowser})).rejects.toThrow('cannot include execution authority');
    expect(launchBrowser).not.toHaveBeenCalled();
  });
  it("answer continuation cannot borrow upload, submission, manual or inspection authority",async()=>{
    const launchBrowser=vi.fn(),client={} as CareerOsClient;
    for(const key of ['CAREEROS_APPLICANT_LED_SESSION_ID','CAREEROS_FORM_INSPECTION_OPERATION_ID','CAREEROS_PROVIDER_UPLOAD_OPERATION_ID','CAREEROS_SUBMISSION_AUTHORIZATION_ID','CAREEROS_APPLICATION_EXECUTION_OPERATION_ID','CAREEROS_MATERIAL_UPLOADS','CAREEROS_SUPERVISED_CONTINUATION'])await expect(startWorker({CAREEROS_APPLICATION_ID:'12',CAREEROS_FIELDS_ONLY_SESSION_ID:'00000000-0000-4000-8000-000000000001',[key]:'1'},{client,launchBrowser})).rejects.toThrow('cannot include');
    expect(launchBrowser).not.toHaveBeenCalled();
  });
  it("an older browser cannot own current approved-answer execution",async()=>{
    const launchBrowser=vi.fn(),resumeWithApproval=vi.fn();const client={getSupervisedBrowserSession:vi.fn().mockResolvedValue({applicationId:12,preparationSessionId:6,active:true,state:'INITIALIZED'}),resumeWithApproval} as unknown as CareerOsClient;
    await expect(startWorker({CAREEROS_APPLICATION_ID:'12',CAREEROS_FIELDS_ONLY_SESSION_ID:'00000000-0000-4000-8000-000000000001',CAREEROS_SESSION_ID:'7',CAREEROS_PREPARATION_APPROVAL_ID:'8',CAREEROS_APPROVED_PLAN_HASH:'a'.repeat(64)},{client,launchBrowser})).rejects.toThrow('does not own');
    expect(resumeWithApproval).not.toHaveBeenCalled();expect(launchBrowser).not.toHaveBeenCalled();
  });
  it("applicant-led entry rejects every automated and inspection authority before browser launch",async()=>{const launchBrowser=vi.fn(),client={} as CareerOsClient;for(const key of ['CAREEROS_FORM_INSPECTION_OPERATION_ID','CAREEROS_PROVIDER_UPLOAD_OPERATION_ID','CAREEROS_SUBMISSION_AUTHORIZATION_ID','CAREEROS_EXECUTION_AUTHORIZATION_ID','CAREEROS_RECOVERY_DISPATCH_ID','CAREEROS_SUPERVISED_CONTINUATION'])await expect(startWorker({CAREEROS_APPLICATION_ID:'12',CAREEROS_APPLICANT_LED_SESSION_ID:'00000000-0000-4000-8000-000000000001',[key]:'1'},{client,launchBrowser})).rejects.toThrow('cannot include');expect(launchBrowser).not.toHaveBeenCalled();});
  it("read-only inspection cannot borrow any changing or alternate execution mode",async()=>{
    const launchBrowser=vi.fn(),client={} as CareerOsClient;
    for(const key of ["CAREEROS_PROVIDER_UPLOAD_OPERATION_ID","CAREEROS_APPLICATION_EXECUTION_OPERATION_ID","CAREEROS_SUBMISSION_AUTHORIZATION_ID","CAREEROS_SUPERVISED_CONTINUATION","CAREEROS_BATCH_ID","CAREEROS_OBSERVATION_SESSION_ID","CAREEROS_MATERIAL_UPLOADS"])await expect(startWorker({CAREEROS_APPLICATION_ID:"12",CAREEROS_FORM_INSPECTION_OPERATION_ID:"00000000-0000-4000-8000-000000000001",CAREEROS_FORM_INSPECTION_CLAIM_TOKEN:"a".repeat(64),[key]:"1"},{client,launchBrowser})).rejects.toThrow("cannot be combined");
    expect(launchBrowser).not.toHaveBeenCalled();
  });
  it("scoped upload cannot borrow submission, batch, or observation execution",async()=>{for(const other of [{CAREEROS_SUBMISSION_AUTHORIZATION_ID:"99"},{CAREEROS_BATCH_ID:"8"},{CAREEROS_OBSERVATION_SESSION_ID:"7"}])await expect(startWorker({CAREEROS_APPLICATION_ID:"12",CAREEROS_SUPERVISED_CONTINUATION:"true",CAREEROS_PROVIDER_UPLOAD_OPERATION_ID:"00000000-0000-4000-8000-000000000001",...other})).rejects.toThrow("cannot be combined");});
  it("an unclaimable scoped operation never touches the provider",async()=>{const launchBrowser=vi.fn();const client={providerUploadOperation:vi.fn().mockRejectedValue(new Error("already claimed"))} as unknown as CareerOsClient;await expect(startWorker({CAREEROS_APPLICATION_ID:"12",CAREEROS_SUPERVISED_CONTINUATION:"true",CAREEROS_PROVIDER_UPLOAD_OPERATION_ID:"00000000-0000-4000-8000-000000000001",CAREEROS_SESSION_ID:"7",CAREEROS_PREPARATION_APPROVAL_ID:"8",CAREEROS_APPROVED_PLAN_HASH:"a".repeat(64)},{client,launchBrowser})).rejects.toThrow("already claimed");expect(client.providerUploadOperation).toHaveBeenCalledWith(12,"00000000-0000-4000-8000-000000000001","claim");expect(launchBrowser).not.toHaveBeenCalled();});
  it("full execution presents the current technical claim identity and a stale worker cannot start provider work",async()=>{const launchBrowser=vi.fn();const client={providerUploadOperation:vi.fn().mockRejectedValue(new Error("dispatch identity is stale"))} as unknown as CareerOsClient;await expect(startWorker({CAREEROS_APPLICATION_ID:"12",CAREEROS_SUPERVISED_CONTINUATION:"true",CAREEROS_PROVIDER_UPLOAD_OPERATION_ID:"00000000-0000-4000-8000-000000000001",CAREEROS_APPLICATION_EXECUTION_OPERATION_ID:"00000000-0000-4000-8000-000000000002",CAREEROS_SESSION_ID:"7",CAREEROS_SNAPSHOT_ID:"9",CAREEROS_PREPARATION_APPROVAL_ID:"8",CAREEROS_EXECUTION_AUTHORIZATION_ID:"10",CAREEROS_APPROVED_FIELD_PLAN_ID:"11",CAREEROS_MATERIAL_UPLOADS:"13|RESUME|resume",CAREEROS_APPROVED_PLAN_HASH:"a".repeat(64)},{client,launchBrowser})).rejects.toThrow("stale");expect(client.providerUploadOperation).toHaveBeenCalledWith(12,"00000000-0000-4000-8000-000000000001","claim",{executionAuthorizationId:10,approvedFieldPlanId:11,claimProtocol:"APPLICATION_EXECUTION_CLAIM_V1"});expect(launchBrowser).not.toHaveBeenCalled();});
  it("recognizes a stopped original operation and requests its recovery claim before browser work",async()=>{
    const root="00000000-0000-4000-8000-000000000002",upload="00000000-0000-4000-8000-000000000001",launchBrowser=vi.fn();
    const client={applicationExecutionCurrent:vi.fn().mockResolvedValue({id:root,state:"INDETERMINATE"}),providerUploadOperation:vi.fn().mockRejectedValue(new Error("submission evidence blocks recovery"))} as unknown as CareerOsClient;
    await expect(startWorker({CAREEROS_APPLICATION_ID:"12",CAREEROS_SUPERVISED_CONTINUATION:"true",CAREEROS_PROVIDER_UPLOAD_OPERATION_ID:upload,CAREEROS_APPLICATION_EXECUTION_OPERATION_ID:root,CAREEROS_SESSION_ID:"7",CAREEROS_SNAPSHOT_ID:"9",CAREEROS_PREPARATION_APPROVAL_ID:"8",CAREEROS_EXECUTION_AUTHORIZATION_ID:"10",CAREEROS_APPROVED_FIELD_PLAN_ID:"11",CAREEROS_MATERIAL_UPLOADS:"13|RESUME|resume",CAREEROS_APPROVED_PLAN_HASH:"a".repeat(64)},{client,launchBrowser})).rejects.toThrow("submission evidence");
    expect(client.providerUploadOperation).toHaveBeenCalledWith(12,upload,"claim",{executionAuthorizationId:10,approvedFieldPlanId:11,claimProtocol:"APPLICATION_EXECUTION_RECOVERY_V1",workerPid:process.pid});expect(launchBrowser).not.toHaveBeenCalled();
  });
  it("recognizes an entry path containing spaces as the main module", () => {
    expect(isMainModule(
      "file:///Users/example/GA%20Study%20Guides/career-os/careeros-worker/dist/index.js",
      "/Users/example/GA Study Guides/career-os/careeros-worker/dist/index.js",
    )).toBe(true);
  });

  it("starts safely idle without an assigned application", async () => {
    await expect(startWorker({})).resolves.toBe("idle");
  });

  it("skips preparation execution only for an explicitly completed review continuation",()=>{
    expect(requiresPreparationExecution({CAREEROS_SUPERVISED_CONTINUATION:"true"})).toBe(true);
    expect(requiresPreparationExecution({CAREEROS_SUPERVISED_CONTINUATION:"true",CAREEROS_COMPLETED_REVIEW_CONTINUATION:"true"})).toBe(false);
  });

  it("validates application identity before starting", async () => {
    await expect(startWorker({ CAREEROS_APPLICATION_ID: "invalid" }))
      .rejects.toThrow("positive integer");
  });

  it("validates batch identity before starting", async () => {
    await expect(startWorker({ CAREEROS_BATCH_ID: "invalid" }))
      .rejects.toThrow("CAREEROS_BATCH_ID must be a positive integer");
  });

  it("rejects partial execution identity before worker execution",async()=>{
    await expect(startWorker({CAREEROS_APPLICATION_ID:"12",CAREEROS_SESSION_ID:"7"}))
      .rejects.toThrow("incomplete or invalid");
  });

  it("rejects partial upload identity before constructing dependencies",async()=>{
    await expect(startWorker({CAREEROS_APPLICATION_ID:"12",CAREEROS_MATERIAL_UPLOAD_AUTHORIZATION_ID:"9"}))
      .rejects.toThrow("upload execution identity is incomplete");
  });

  it("runs an assigned application through injected worker dependencies", async () => {
    const client = {
      getPreparation: vi.fn().mockResolvedValue({
        capability: "INSPECTION",
        session: { id: 7, applicationId: 12, state: "INITIALIZED",
          normalizedFormUrl: "https://jobs.ashbyhq.com/acme/job-1" },
      }),
      getAutomation: vi.fn().mockResolvedValue({ state: "APPROVED_FOR_PREP",
        submissionMode: "PREPARE_ONLY" }),
      getLock: vi.fn().mockResolvedValue({ lockState: "NOT_SUBMITTED" }),
      markOpening: vi.fn(), markCollectingQuestions: vi.fn(),
      recordObservations: vi.fn(), markFailed: vi.fn(),
    } as unknown as CareerOsClient;
    const adapter = {
      provider: "ASHBY", canHandle: vi.fn().mockReturnValue(true),
      openApplicationForm: vi.fn(), inspectIdentity: vi.fn().mockResolvedValue({
        normalizedFormUrl: "https://jobs.ashbyhq.com/acme/job-1",
        externalRequisitionId: "job-1", externalFormKey: "ashby:acme:job-1" }),
      collectObservation: vi.fn().mockResolvedValue({ questions: [{ externalQuestionId: "email",
        questionText: "Email", answerType: "TEXT", required: true,
        pageKey: "application", displayOrder: 0, options: [] }], materialRequirements: [] }),
    };
    const page = { isClosed:()=>false,context:()=>({browser:()=>({isConnected:()=>true})}),evaluate:vi.fn().mockResolvedValue({frameHints:0,interstitial:false,possible:false,signIn:false,invalid:false,closed:false}),goto: vi.fn(), url: () => "https://jobs.ashbyhq.com/acme/job-1" };
    const context = { route: vi.fn(), newPage: vi.fn().mockResolvedValue(page), close: vi.fn() };
    const browser = { newContext: vi.fn().mockResolvedValue(context), close: vi.fn() };

    await expect(startWorker({ CAREEROS_APPLICATION_ID: "12" }, {
      client, adapters: [adapter], launchBrowser: async () => browser as never,
    })).resolves.toBe("completed");
  });
});

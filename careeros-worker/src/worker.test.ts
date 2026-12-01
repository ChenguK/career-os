vi.mock('./BrowserObservation.js', () => ({observeBrowser: vi.fn().mockResolvedValue({condition:'AVAILABLE',signals:[],visibleChallengeFrames:0})}));
import { describe, expect, it, vi } from "vitest";

import type { AtsAdapter } from "./adapters/AtsAdapter.js";
import { AshbyFormOpeningError } from "./adapters/AshbyAdapter.js";
import type { CareerOsClient } from "./backend/CareerOsClient.js";
import { runApplication } from "./worker.js";

const executionEvidence=()=>({
  startPreparationExecutionAttempt:vi.fn().mockResolvedValue({attemptId:6}),
  markPreparationExecutionStage:vi.fn().mockResolvedValue({attemptId:6}),
  markPreparationLocalExecutionStage:vi.fn().mockResolvedValue({attemptId:6}),
  finishPreparationExecutionAttempt:vi.fn().mockResolvedValue({attemptId:6}),
});

describe("runApplication", () => {
  it.each([false,true])("inspects and forwards the missing-job-context condition: %s", async captureJobContext => {
    const formUrl = "https://jobs.ashbyhq.com/acme/job-1";
    const adapter: AtsAdapter = {
      provider: "ASHBY",
      canHandle: vi.fn().mockReturnValue(true),
      openApplicationForm: vi.fn(),
      beforeObservationNavigation: vi.fn(),
      inspectIdentity: vi.fn().mockResolvedValue({ normalizedFormUrl: formUrl,
        externalRequisitionId: "job-1", externalFormKey: "ashby:acme:job-1" }),
      collectObservation: vi.fn().mockResolvedValue({ questions: [{ externalQuestionId: "email",
        questionText: "Email", answerType: "TEXT", required: true,
        pageKey: "application", displayOrder: 0, options: [] }], materialRequirements: [] }),
      prepareFields: vi.fn(),
    };
    const page = { goto: vi.fn(), url: () => formUrl };
    const context = { route: vi.fn(), newPage: vi.fn().mockResolvedValue(page), close: vi.fn() };
    const browser = { newContext: vi.fn().mockResolvedValue(context), close: vi.fn() };
    const client = {
      getPreparation: vi.fn().mockResolvedValue({
        capability: "INSPECTION", jobContextRequired:captureJobContext,
        session: { id: 7, applicationId: 12, state: "INITIALIZED",
          normalizedFormUrl: formUrl },
      }),
      getAutomation: vi.fn().mockResolvedValue({ state: "APPROVED_FOR_PREP",
        submissionMode: "PREPARE_ONLY" }),
      getLock: vi.fn().mockResolvedValue({ lockState: "NOT_SUBMITTED" }),
      markOpening: vi.fn(),
      markCollectingQuestions: vi.fn(),
      recordObservations: vi.fn(),
      markFailed: vi.fn(),
    } as unknown as CareerOsClient;

    await expect(runApplication(12, { client, adapters: [adapter],
      launchBrowser: async () => browser as never }))
      .resolves.toBe("ASHBY");

    expect(adapter.canHandle).toHaveBeenCalledTimes(2);
    expect(adapter.beforeObservationNavigation).toHaveBeenCalledWith(page);
    expect(vi.mocked(adapter.beforeObservationNavigation!).mock.invocationCallOrder[0])
      .toBeLessThan(page.goto.mock.invocationCallOrder[0]);
    expect(client.markOpening).toHaveBeenCalledWith(12, 7);
    expect(adapter.inspectIdentity).toHaveBeenCalledWith(page);
    expect(adapter.collectObservation).toHaveBeenCalledWith(page,expect.any(Function),{captureJobContext});
    expect(client.recordObservations).toHaveBeenCalledOnce();
    expect(context.close).toHaveBeenCalledOnce();
    expect(browser.close).toHaveBeenCalledOnce();
  });

  it.each(["ordinary","guarded","blocked"])("prepares approved fields using the %s loading contract", async mode => {
    const results = [1,2,3].map(planItemId=>({ planItemId, outcome: "PREPARED" as const,
      safeMessage: null, preparedAt: "2026-08-18T20:00:00Z" }));
    const adapter: AtsAdapter = { provider: "ASHBY", canHandle: () => true,
      openApplicationForm: vi.fn(), inspectIdentity: vi.fn(), collectObservation: vi.fn(),
      prepareFields: vi.fn().mockResolvedValue(results) };
    const page = { goto: vi.fn(), url: () => "https://jobs.ashbyhq.com/acme/1" };
    const context = { route: vi.fn(), newPage: vi.fn().mockResolvedValue(page), close: vi.fn() };
    const browser = { newContext: vi.fn().mockResolvedValue(context), close: vi.fn() };
    const fields = [{ id: 1, externalId: "_systemfield_name", canonicalKey: "full_name", answerType: "TEXT" as const,
        textValue: "Ada", booleanValue: null, numberValue: null,
        source: "PREPARATION_APPROVAL" as const, sourceRecordId: 3,
        sourceVerifiedAt: "2026-08-18T18:00:00Z" },
      { id: 2, externalId: "_systemfield_email", canonicalKey: "email", answerType: "TEXT" as const,
        textValue: "approved-email", booleanValue: null, numberValue: null,
        source: "PREPARATION_APPROVAL" as const, sourceRecordId: 3,
        sourceVerifiedAt: "2026-08-18T18:00:00Z" },
      { id: 3, externalId: "external-linkedin", canonicalKey: "linkedin_url", answerType: "TEXT" as const,
        textValue: "approved-link", booleanValue: null, numberValue: null,
        source: "PREPARATION_APPROVAL" as const, sourceRecordId: 3,
        sourceVerifiedAt: "2026-08-18T18:00:00Z" }];
    const hash="a".repeat(64);
    const contract={applicationId:12,sessionId:7,preparationApprovalId:3,executionAuthorizationId:4,approvedFieldPlanId:5,
      approvalVersion:1,schemaVersion:"1",planHash:hash,snapshotId:5,
      snapshotFingerprint:"b".repeat(64),normalizedFormUrl:"https://jobs.ashbyhq.com/acme/1",
      authorizedAt:"2026-08-18T19:00:00Z",expiresAt:"2099-01-01T00:00:00Z",authorizationStatus:"CURRENT",expectedExecutableFieldCount:3,fields,
      intentionallyUnmappedOptionalIds:["optional-contextual"],
      materials:[{externalId:"resume",required:true,materialId:8,materialType:"RESUME",
        fileSize:1200,materialUpdatedAt:"2026-08-18T18:00:00Z"}],
      uploadAuthorized:false as const,submissionMode:"PREPARE_ONLY" as const};
    const client = { getPreparation: vi.fn().mockResolvedValue({ capability: "FIELD_PREPARATION",
      session: { id: 7, applicationId: 12, state: "PREPARING_FIELDS",
        normalizedFormUrl: "https://jobs.ashbyhq.com/acme/1" } }),
      resumeWithApproval: vi.fn().mockResolvedValue(contract), beginPreparationExecution: vi.fn().mockResolvedValue({status:"CONSUMED",executable:false,uploadAuthorized:false,contextualAnswerAuthorized:false,submissionAuthorized:false,submissionMode:"PREPARE_ONLY"}),...executionEvidence(), recordFieldResults: vi.fn(),completeFieldPreparation:vi.fn(),
      markFailed: vi.fn() } as unknown as CareerOsClient;

    const ensureApplicationView=vi.fn(),awaitForm=vi.fn(),verifyInspectionRequests=vi.fn().mockImplementation(async()=>{if(mode==='blocked')throw new Error('Unverified response');});
    const questions=fields.map(f=>({externalQuestionId:f.externalId,questionText:f.externalId,answerType:f.answerType,required:true,active:true,options:[],pageKey:'application',displayOrder:0}));
    const scoped={safetyContractVersion:'NON_APPLICATION_CHANGING_OBSERVATION_V1',navigationUrl:(u:string)=>u,equivalentDestination:(a:string,b:string)=>a===b,providerDataRequest:()=>true,inspectEnvironment:vi.fn().mockResolvedValue('AVAILABLE'),ensureApplicationView,awaitForm,verifyInspectionRequests,inspectIdentity:vi.fn().mockResolvedValue({normalizedFormUrl:contract.normalizedFormUrl}),collectObservation:vi.fn().mockResolvedValue({questions,materialRequirements:[{externalFieldId:'resume',materialType:'RESUME',required:true}]}),submissionControlAvailable:vi.fn()};
    const inspectionSession=vi.fn().mockReturnValue(scoped);
    if(mode!=='ordinary'){adapter.capabilities={readOnlyObservation:{...scoped,inspectionSession,awaitForm:vi.fn().mockRejectedValue(new Error('Base loader has no session hydration'))} as never,fieldPreparation:adapter as never,observation:adapter as never};Object.assign(client,{declareProviderExecutionSafety:vi.fn(),getSnapshotQuestions:vi.fn().mockResolvedValue(questions),recordProviderFormDiagnostic:vi.fn()});}
    const run=()=>runApplication(12,{client,adapters:[adapter],launchBrowser:async()=>browser as never},{sessionId:7,preparationApprovalId:3,planHash:hash,...(mode==='ordinary'?{}:{uploadOperationId:'fixture-operation'})});
    if(mode==='blocked'){await expect(run()).rejects.toThrow('Approved field preparation failed');expect(adapter.prepareFields).not.toHaveBeenCalled();return;}
    await run();
    if(mode==='guarded'){expect(inspectionSession).toHaveBeenCalledWith(contract.normalizedFormUrl);expect(ensureApplicationView).toHaveBeenCalledWith(page);expect(awaitForm).toHaveBeenCalledWith(page);expect(verifyInspectionRequests).toHaveBeenCalledOnce();expect(scoped.collectObservation).toHaveBeenCalledWith(page);expect(verifyInspectionRequests.mock.invocationCallOrder[0]).toBeLessThan(vi.mocked(adapter.prepareFields!).mock.invocationCallOrder[0]);}
    expect(adapter.prepareFields).toHaveBeenCalledWith(page,fields);
    if(mode==='ordinary'){expect(adapter.openApplicationForm).toHaveBeenCalledWith(page);
    expect(vi.mocked(adapter.openApplicationForm).mock.invocationCallOrder[0])
      .toBeLessThan(vi.mocked(adapter.prepareFields).mock.invocationCallOrder[0] ?? 0);}
    expect(client.recordFieldResults).toHaveBeenCalledWith(12,7,results);
    expect(client.completeFieldPreparation).toHaveBeenCalledWith(12,contract);
    expect(client.beginPreparationExecution).toHaveBeenCalledOnce();
    expect(client.startPreparationExecutionAttempt).toHaveBeenCalledOnce();
    expect(client.markPreparationExecutionStage).toHaveBeenCalledWith(12,4,6,"BROWSER_STARTED");
    expect(client.markPreparationExecutionStage).toHaveBeenCalledWith(12,4,6,"FIELD_INTERACTION_STARTED");
    expect(client.markPreparationExecutionStage).toHaveBeenCalledWith(12,4,6,"PROVIDER_MUTATION_STARTED");
    expect(client.markPreparationExecutionStage).toHaveBeenCalledWith(12,4,6,"FIELD_PREPARATION_COMPLETED");
    expect(client.finishPreparationExecutionAttempt).not.toHaveBeenCalled();
    expect(vi.mocked(client.beginPreparationExecution).mock.invocationCallOrder[0])
      .toBeLessThan(vi.mocked(client.startPreparationExecutionAttempt).mock.invocationCallOrder[0] ?? 0);
    expect(vi.mocked(client.startPreparationExecutionAttempt).mock.invocationCallOrder[0])
      .toBeLessThan(vi.mocked(client.markPreparationExecutionStage).mock.invocationCallOrder[0] ?? 0);
    if(mode==='ordinary')expect(vi.mocked(client.markPreparationExecutionStage).mock.invocationCallOrder[0])
      .toBeLessThan(vi.mocked(adapter.openApplicationForm).mock.invocationCallOrder[0] ?? 0);
    expect(context.close).toHaveBeenCalledOnce();
    expect(browser.close).toHaveBeenCalledOnce();
  });

  it("passes distinct external-identity-only fields through unchanged orchestration to a synthetic second provider",async()=>{
    const hash="c".repeat(64),url="https://synthetic.example.test/apply";
    const fields=["id:company-acknowledgement","name:job-specific-response"].map((externalId,index)=>({
      id:index+1,externalId,canonicalKey:null,answerType:"TEXT" as const,textValue:`approved-${index}`,
      booleanValue:null,numberValue:null,source:"PREPARATION_APPROVAL" as const,sourceRecordId:23,
      sourceVerifiedAt:"2026-09-24T00:00:00Z",
    }));
    const results=fields.map(value=>({planItemId:value.id,outcome:"PREPARED" as const,
      safeMessage:null,preparedAt:"2026-09-24T00:01:00Z"}));
    const adapter:AtsAdapter={provider:"SYNTHETIC_SECOND",canHandle:()=>true,
      openApplicationForm:vi.fn(),prepareFields:vi.fn().mockResolvedValue(results)};
    const page={goto:vi.fn(),url:()=>url},context={route:vi.fn(),newPage:vi.fn().mockResolvedValue(page),close:vi.fn()},
      browser={newContext:vi.fn().mockResolvedValue(context),close:vi.fn()};
    const contract={applicationId:12,sessionId:7,preparationApprovalId:23,executionAuthorizationId:4,
      approvedFieldPlanId:5,approvalVersion:1,schemaVersion:"1",planHash:hash,snapshotId:6,
      snapshotFingerprint:"d".repeat(64),normalizedFormUrl:url,authorizedAt:"2026-09-24T00:00:00Z",
      expiresAt:"2099-01-01T00:00:00Z",authorizationStatus:"CURRENT" as const,
      expectedExecutableFieldCount:2,fields,intentionallyUnmappedOptionalIds:[],materials:[],
      uploadAuthorized:false as const,submissionMode:"PREPARE_ONLY" as const};
    const client={getPreparation:vi.fn().mockResolvedValue({capability:"FIELD_PREPARATION",
      session:{id:7,applicationId:12,state:"PREPARING_FIELDS",normalizedFormUrl:url}}),
      resumeWithApproval:vi.fn().mockResolvedValue(contract),beginPreparationExecution:vi.fn().mockResolvedValue({
        status:"CONSUMED",executable:false,uploadAuthorized:false,contextualAnswerAuthorized:false,
        submissionAuthorized:false,submissionMode:"PREPARE_ONLY"}),...executionEvidence(),
      recordFieldResults:vi.fn(),completeFieldPreparation:vi.fn(),markFailed:vi.fn()} as unknown as CareerOsClient;

    await runApplication(12,{client,adapters:[adapter],launchBrowser:async()=>browser as never},
      {sessionId:7,preparationApprovalId:23,planHash:hash});

    expect(adapter.prepareFields).toHaveBeenCalledWith(page,fields);
    expect(client.recordFieldResults).toHaveBeenCalledWith(12,7,results);
    expect(client.finishPreparationExecutionAttempt).toHaveBeenCalledWith(12,4,6,"COMPLETED",null);
  });

  it("does not automatically resume a paused session", async () => {
    const adapter: AtsAdapter = { provider: "ASHBY", canHandle: () => true,
      openApplicationForm: vi.fn(), inspectIdentity: vi.fn(), collectObservation: vi.fn(), prepareFields: vi.fn() };
    const client = { getPreparation: vi.fn().mockResolvedValue({ capability: "FIELD_PREPARATION",
      session: { id: 7, applicationId: 12, state: "WAITING_FOR_USER",
        normalizedFormUrl: "https://jobs.ashbyhq.com/acme/1", checkpoint: "field:email" } }) } as unknown as CareerOsClient;
    await expect(runApplication(12,{client,adapters:[adapter]}))
      .rejects.toThrow("requires session, approval, and plan hash");
    expect(adapter.prepareFields).not.toHaveBeenCalled();
  });

  it("opens the supported application form before preparation and closes resources when opening fails", async()=>{
    const hash="a".repeat(64),url="https://jobs.ashbyhq.com/acme/1";
    const field={id:1,externalId:"external-name",canonicalKey:"full_name",answerType:"TEXT" as const,
      textValue:"approved",booleanValue:null,numberValue:null,source:"PREPARATION_APPROVAL" as const,
      sourceRecordId:23,sourceVerifiedAt:"2026-08-20T18:51:10Z"};
    const contract={applicationId:12,sessionId:7,preparationApprovalId:23,executionAuthorizationId:4,approvedFieldPlanId:5,approvalVersion:2,
      schemaVersion:"1",planHash:hash,snapshotId:5,snapshotFingerprint:"b".repeat(64),
      normalizedFormUrl:url,authorizedAt:"2026-08-20T19:00:00Z",expiresAt:"2099-01-01T00:00:00Z",authorizationStatus:"CURRENT",
      expectedExecutableFieldCount:1,fields:[field],intentionallyUnmappedOptionalIds:[],materials:[],
      uploadAuthorized:false as const,submissionMode:"PREPARE_ONLY" as const};
    const adapter:AtsAdapter={provider:"ASHBY",canHandle:()=>true,
      openApplicationForm:vi.fn().mockRejectedValue(
        new AshbyFormOpeningError("ASHBY_FORM_ENTRY_NOT_FOUND")),
      inspectIdentity:vi.fn(),collectObservation:vi.fn(),prepareFields:vi.fn()};
    const page={goto:vi.fn(),url:()=>url};
    const context={route:vi.fn(),newPage:vi.fn().mockResolvedValue(page),close:vi.fn()};
    const browser={newContext:vi.fn().mockResolvedValue(context),close:vi.fn()};
    const client={getPreparation:vi.fn().mockResolvedValue({capability:"FIELD_PREPARATION",
      session:{id:7,applicationId:12,state:"PREPARING_FIELDS",normalizedFormUrl:url}}),
      resumeWithApproval:vi.fn().mockResolvedValue(contract),beginPreparationExecution:vi.fn().mockResolvedValue({status:"CONSUMED",executable:false,uploadAuthorized:false,contextualAnswerAuthorized:false,submissionAuthorized:false,submissionMode:"PREPARE_ONLY"}),...executionEvidence(),markFailed:vi.fn(),
      recordFieldResults:vi.fn()} as unknown as CareerOsClient;
    await expect(runApplication(12,{client,adapters:[adapter],launchBrowser:async()=>browser as never},
      {sessionId:7,preparationApprovalId:23,planHash:hash}))
      .rejects.toThrow("Approved field preparation failed");
    expect(adapter.openApplicationForm).toHaveBeenCalledWith(page);
    expect(adapter.prepareFields).not.toHaveBeenCalled();
    expect(client.recordFieldResults).not.toHaveBeenCalled();
    expect(client.markFailed).toHaveBeenCalledWith(12,7,
      "The Ashby application form could not be opened.",true,"ASHBY_FORM_ENTRY_NOT_FOUND");
    expect(context.close).toHaveBeenCalledOnce();expect(browser.close).toHaveBeenCalledOnce();
  });

  it("does not construct an adapter or launch a browser when the approval gate refuses", async()=>{
    const createAdapters=vi.fn();const launchBrowser=vi.fn();
    const client={getPreparation:vi.fn().mockResolvedValue({capability:"FIELD_PREPARATION",
      session:{id:7,applicationId:12,state:"WAITING_FOR_USER",
        normalizedFormUrl:"https://jobs.ashbyhq.com/acme/1"}}),
      resumeWithApproval:vi.fn().mockRejectedValue(new Error("Preparation approval is stale"))} as unknown as CareerOsClient;
    await expect(runApplication(12,{client,createAdapters,launchBrowser},
      {sessionId:7,preparationApprovalId:3,planHash:"a".repeat(64)}))
      .rejects.toThrow("stale");
    expect(createAdapters).not.toHaveBeenCalled();expect(launchBrowser).not.toHaveBeenCalled();
  });

  it("launches no adapter or browser when the atomic begin gate reports expiry",async()=>{
    const createAdapters=vi.fn(),launchBrowser=vi.fn(),hash="a".repeat(64);
    const contract={applicationId:12,sessionId:7,preparationApprovalId:3,executionAuthorizationId:4,
      approvedFieldPlanId:5,approvalVersion:1,schemaVersion:"1",planHash:hash,snapshotId:6,
      snapshotFingerprint:"b".repeat(64),normalizedFormUrl:"https://jobs.ashbyhq.com/acme/1",
      authorizedAt:"2026-08-18T19:00:00Z",expiresAt:"2026-08-18T19:05:00Z",authorizationStatus:"CURRENT" as const,
      expectedExecutableFieldCount:0,fields:[],intentionallyUnmappedOptionalIds:[],materials:[],
      uploadAuthorized:false as const,submissionMode:"PREPARE_ONLY" as const};
    const client={getPreparation:vi.fn().mockResolvedValue({capability:"FIELD_PREPARATION",
      session:{id:7,applicationId:12,state:"PREPARING_FIELDS",normalizedFormUrl:contract.normalizedFormUrl}}),
      resumeWithApproval:vi.fn().mockResolvedValue(contract),
      beginPreparationExecution:vi.fn().mockRejectedValue(new Error("Preparation execution authorization expired")),
      markFailed:vi.fn()} as unknown as CareerOsClient;
    await expect(runApplication(12,{client,createAdapters,launchBrowser},
      {sessionId:7,preparationApprovalId:3,planHash:hash})).rejects.toThrow("expired");
    expect(createAdapters).not.toHaveBeenCalled();expect(launchBrowser).not.toHaveBeenCalled();
    expect(client.markFailed).not.toHaveBeenCalled();
  });

  it("starts no provider when durable worker-start evidence cannot be persisted",async()=>{
    const createAdapters=vi.fn(),launchBrowser=vi.fn(),hash="a".repeat(64);
    const contract={applicationId:12,sessionId:7,preparationApprovalId:3,executionAuthorizationId:4,
      approvedFieldPlanId:5,approvalVersion:1,schemaVersion:"1",planHash:hash,snapshotId:6,
      snapshotFingerprint:"b".repeat(64),normalizedFormUrl:"https://jobs.ashbyhq.com/acme/1",
      authorizedAt:"2026-08-18T19:00:00Z",expiresAt:"2099-01-01T00:00:00Z",authorizationStatus:"CURRENT" as const,
      expectedExecutableFieldCount:0,fields:[],intentionallyUnmappedOptionalIds:[],materials:[],
      uploadAuthorized:false as const,submissionMode:"PREPARE_ONLY" as const};
    const client={getPreparation:vi.fn().mockResolvedValue({capability:"FIELD_PREPARATION",
      session:{id:7,applicationId:12,state:"PREPARING_FIELDS",normalizedFormUrl:contract.normalizedFormUrl}}),
      resumeWithApproval:vi.fn().mockResolvedValue(contract),
      beginPreparationExecution:vi.fn().mockResolvedValue({status:"CONSUMED",executable:false,uploadAuthorized:false,contextualAnswerAuthorized:false,submissionAuthorized:false,submissionMode:"PREPARE_ONLY"}),
      startPreparationExecutionAttempt:vi.fn().mockRejectedValue(new Error("attempt unavailable"))} as unknown as CareerOsClient;
    await expect(runApplication(12,{client,createAdapters,launchBrowser},
      {sessionId:7,preparationApprovalId:3,planHash:hash})).rejects.toThrow("attempt unavailable");
    expect(createAdapters).not.toHaveBeenCalled();expect(launchBrowser).not.toHaveBeenCalled();
  });

  it("records a local terminal failure when browser-start evidence cannot persist",async()=>{
    const adapter:AtsAdapter={provider:"SYNTHETIC",canHandle:()=>true,
      openApplicationForm:vi.fn(),prepareFields:vi.fn()};
    const browser={newContext:vi.fn(),close:vi.fn()};
    const createAdapters=vi.fn().mockReturnValue([adapter]);
    const launchBrowser=vi.fn().mockResolvedValue(browser),hash="a".repeat(64);
    const contract={applicationId:12,sessionId:7,preparationApprovalId:3,executionAuthorizationId:4,
      approvedFieldPlanId:5,approvalVersion:1,schemaVersion:"1",planHash:hash,snapshotId:6,
      snapshotFingerprint:"b".repeat(64),normalizedFormUrl:"https://jobs.ashbyhq.com/acme/1",
      authorizedAt:"2026-08-18T19:00:00Z",expiresAt:"2099-01-01T00:00:00Z",authorizationStatus:"CURRENT" as const,
      expectedExecutableFieldCount:0,fields:[],intentionallyUnmappedOptionalIds:[],materials:[],
      uploadAuthorized:false as const,submissionMode:"PREPARE_ONLY" as const};
    const finish=vi.fn().mockResolvedValue({attemptId:6});
    const client={getPreparation:vi.fn().mockResolvedValue({capability:"FIELD_PREPARATION",
      session:{id:7,applicationId:12,state:"PREPARING_FIELDS",normalizedFormUrl:contract.normalizedFormUrl}}),
      resumeWithApproval:vi.fn().mockResolvedValue(contract),
      beginPreparationExecution:vi.fn().mockResolvedValue({status:"CONSUMED",executable:false,uploadAuthorized:false,contextualAnswerAuthorized:false,submissionAuthorized:false,submissionMode:"PREPARE_ONLY"}),
      startPreparationExecutionAttempt:vi.fn().mockResolvedValue({attemptId:6}),
      markPreparationLocalExecutionStage:vi.fn().mockResolvedValue({attemptId:6}),
      markPreparationExecutionStage:vi.fn().mockRejectedValue(new Error("browser evidence unavailable")),
      finishPreparationExecutionAttempt:finish,markFailed:vi.fn()} as unknown as CareerOsClient;
    await expect(runApplication(12,{client,createAdapters,launchBrowser},
      {sessionId:7,preparationApprovalId:3,planHash:hash})).rejects.toThrow("Approved field preparation failed");
    expect(finish).toHaveBeenCalledWith(12,4,6,"FAILED_LOCAL","LOCAL_PRE_PROVIDER_FAILURE",
      "BROWSER_LAUNCH","BROWSER_LAUNCH_FAILED");
    expect(createAdapters).toHaveBeenCalledOnce();expect(launchBrowser).toHaveBeenCalledOnce();
  });

  it("rejects an approved field contract without frozen ATS external identity", async()=>{
    const createAdapters=vi.fn();const launchBrowser=vi.fn();const hash="a".repeat(64);
    const contract={applicationId:12,sessionId:7,preparationApprovalId:3,executionAuthorizationId:4,approvedFieldPlanId:5,
      approvalVersion:1,schemaVersion:"1",planHash:hash,snapshotId:5,
      snapshotFingerprint:"b".repeat(64),normalizedFormUrl:"https://jobs.ashbyhq.com/acme/1",
      authorizedAt:"2026-08-18T19:00:00Z",expiresAt:"2099-01-01T00:00:00Z",authorizationStatus:"CURRENT",expectedExecutableFieldCount:1,
      fields:[{id:1,externalId:"",canonicalKey:"id:not-a-provider-selector",
        answerType:"TEXT" as const,textValue:"Ada",booleanValue:null,numberValue:null,
        source:"PREPARATION_APPROVAL" as const,sourceRecordId:3,
        sourceVerifiedAt:"2026-08-18T18:00:00Z"}],intentionallyUnmappedOptionalIds:[],
      materials:[],uploadAuthorized:false as const,submissionMode:"PREPARE_ONLY" as const};
    const client={getPreparation:vi.fn().mockResolvedValue({capability:"FIELD_PREPARATION",
      session:{id:7,applicationId:12,state:"WAITING_FOR_USER",
        normalizedFormUrl:"https://jobs.ashbyhq.com/acme/1"}}),
      resumeWithApproval:vi.fn().mockResolvedValue(contract),beginPreparationExecution:vi.fn().mockResolvedValue({status:"CONSUMED",executable:false,uploadAuthorized:false,contextualAnswerAuthorized:false,submissionAuthorized:false,submissionMode:"PREPARE_ONLY"}),...executionEvidence(),markFailed:vi.fn()} as unknown as CareerOsClient;
    await expect(runApplication(12,{client,createAdapters,launchBrowser},
      {sessionId:7,preparationApprovalId:3,planHash:hash}))
      .rejects.toThrow("EXECUTABLE_FIELD_EXTERNAL_ID_MISSING");
    expect(createAdapters).not.toHaveBeenCalled();expect(launchBrowser).not.toHaveBeenCalled();
    expect(client.markFailed).toHaveBeenCalledOnce();
  });

  it.each([
    ["count mismatch", "EXECUTABLE_FIELD_COUNT_MISMATCH", { expectedExecutableFieldCount: 4 }],
    ["duplicate identity", "EXECUTABLE_FIELD_EXTERNAL_ID_DUPLICATE", { duplicate: true }],
    ["intentional-unmap leakage", "EXECUTION_CONTRACT_ITEM_LEAKAGE", { leakUnmapped: true }],
    ["material leakage", "EXECUTION_CONTRACT_ITEM_LEAKAGE", { leakMaterial: true }],
    ["unsupported type", "EXECUTABLE_FIELD_TYPE_UNSUPPORTED", { unsupported: true }],
  ])("refuses %s before adapter construction", async (_case, reason, change) => {
    const createAdapters=vi.fn();const launchBrowser=vi.fn();const hash="a".repeat(64);
    const fields=["external-name","external-email","external-linkedin"].map((externalId,index)=>({
      id:index+1,externalId,canonicalKey:["full_name","email","linkedin_url"][index]!,
      answerType:"TEXT" as "TEXT"|"BOOLEAN"|"NUMBER",textValue:"approved",
      booleanValue:null,numberValue:null,source:"PREPARATION_APPROVAL" as const,
      sourceRecordId:23,sourceVerifiedAt:"2026-08-20T18:51:10Z",
    }));
    if(change.duplicate)fields[2]!.externalId=fields[0]!.externalId;
    if(change.unsupported)fields[1]!.answerType="FILE" as never;
    const contract={applicationId:12,sessionId:7,preparationApprovalId:23,executionAuthorizationId:4,approvedFieldPlanId:5,
      approvalVersion:2,schemaVersion:"1",planHash:hash,snapshotId:5,
      snapshotFingerprint:"b".repeat(64),normalizedFormUrl:"https://jobs.ashbyhq.com/acme/1",
      authorizedAt:"2026-08-20T19:00:00Z",expiresAt:"2099-01-01T00:00:00Z",authorizationStatus:"CURRENT",
      expectedExecutableFieldCount:change.expectedExecutableFieldCount??3,fields,
      intentionallyUnmappedOptionalIds:change.leakUnmapped?[fields[0]!.externalId]:["optional"],
      materials:[{externalId:change.leakMaterial?fields[0]!.externalId:"resume",required:true,
        materialId:1,materialType:"RESUME",fileSize:1200,materialUpdatedAt:"2026-08-20T18:00:00Z"}],
      uploadAuthorized:false as const,submissionMode:"PREPARE_ONLY" as const};
    const client={getPreparation:vi.fn().mockResolvedValue({capability:"FIELD_PREPARATION",
      session:{id:7,applicationId:12,state:"WAITING_FOR_USER",
        normalizedFormUrl:"https://jobs.ashbyhq.com/acme/1"}}),
      resumeWithApproval:vi.fn().mockResolvedValue(contract),beginPreparationExecution:vi.fn().mockResolvedValue({status:"CONSUMED",executable:false,uploadAuthorized:false,contextualAnswerAuthorized:false,submissionAuthorized:false,submissionMode:"PREPARE_ONLY"}),...executionEvidence(),markFailed:vi.fn()} as unknown as CareerOsClient;
    await expect(runApplication(12,{client,createAdapters,launchBrowser},
      {sessionId:7,preparationApprovalId:23,planHash:hash})).rejects.toThrow(reason);
    expect(createAdapters).not.toHaveBeenCalled();expect(launchBrowser).not.toHaveBeenCalled();
    expect(client.markFailed).toHaveBeenCalledOnce();
  });

  it("revalidates lock and automation before browser launch", async () => {
    const launchBrowser = vi.fn();
    const adapter: AtsAdapter = { provider: "ASHBY", canHandle: () => true,
      openApplicationForm: vi.fn(), inspectIdentity: vi.fn(), collectObservation: vi.fn(),
      prepareFields: vi.fn() };
    const client = { getPreparation: vi.fn().mockResolvedValue({ capability: "INSPECTION",
      session: { id: 7, applicationId: 12, state: "INITIALIZED",
        normalizedFormUrl: "https://jobs.ashbyhq.com/acme/1" } }),
      getAutomation: vi.fn().mockResolvedValue({ state: "APPROVED_FOR_PREP" }),
      getLock: vi.fn().mockResolvedValue({ lockState: "SUBMITTED" }),
      markOpening: vi.fn() } as unknown as CareerOsClient;
    await expect(runApplication(12, { client, adapters: [adapter], launchBrowser }))
      .rejects.toThrow("lock does not permit");
    expect(client.markOpening).not.toHaveBeenCalled();
    expect(launchBrowser).not.toHaveBeenCalled();
  });

  it("revalidates lock after opening the form and before inspection", async () => {
    const url = "https://jobs.ashbyhq.com/acme/1";
    const adapter: AtsAdapter = { provider: "ASHBY", canHandle: () => true,
      openApplicationForm: vi.fn(), inspectIdentity: vi.fn(), collectObservation: vi.fn(),
      prepareFields: vi.fn() };
    const page = { goto: vi.fn(), url: () => url };
    const context = { route: vi.fn(), newPage: vi.fn().mockResolvedValue(page), close: vi.fn() };
    const browser = { newContext: vi.fn().mockResolvedValue(context), close: vi.fn() };
    const client = { getPreparation: vi.fn().mockResolvedValue({ capability: "INSPECTION",
      session: { id: 7, applicationId: 12, state: "INITIALIZED", normalizedFormUrl: url } }),
      getAutomation: vi.fn().mockResolvedValue({ state: "APPROVED_FOR_PREP" }),
      getLock: vi.fn().mockResolvedValueOnce({ lockState: "NOT_SUBMITTED" })
        .mockResolvedValueOnce({ lockState: "SUBMITTED" }),
      markOpening: vi.fn(), markFailed: vi.fn(),
    } as unknown as CareerOsClient;

    await expect(runApplication(12, { client, adapters: [adapter],
      launchBrowser: async () => browser as never })).rejects.toThrow("inspection failed");
    expect(adapter.openApplicationForm).toHaveBeenCalledOnce();
    expect(adapter.inspectIdentity).not.toHaveBeenCalled();
    expect(client.markFailed).toHaveBeenCalledWith(12, 7,
      "Application form inspection could not be completed", true, null);
    expect(context.close).toHaveBeenCalledOnce();
    expect(browser.close).toHaveBeenCalledOnce();
  });

  it("records a safe failure and closes context and browser", async () => {
    const url = "https://jobs.ashbyhq.com/acme/1";
    const adapter: AtsAdapter = { provider: "ASHBY", canHandle: () => true,
      openApplicationForm: vi.fn(), inspectIdentity: vi.fn().mockResolvedValue({
        normalizedFormUrl: url, externalRequisitionId: "1", externalFormKey: "ashby:acme:1" }),
      collectObservation: vi.fn().mockRejectedValue(new Error("private DOM detail")),
      prepareFields: vi.fn() };
    const page = { goto: vi.fn(), url: () => url };
    const context = { route: vi.fn(), newPage: vi.fn().mockResolvedValue(page), close: vi.fn() };
    const browser = { newContext: vi.fn().mockResolvedValue(context), close: vi.fn() };
    const client = { getPreparation: vi.fn().mockResolvedValue({ capability: "INSPECTION",
      session: { id: 7, applicationId: 12, state: "INITIALIZED", normalizedFormUrl: url } }),
      getAutomation: vi.fn().mockResolvedValue({ state: "APPROVED_FOR_PREP" }),
      getLock: vi.fn().mockResolvedValue({ lockState: "NOT_SUBMITTED" }),
      markOpening: vi.fn(), markCollectingQuestions: vi.fn(), markFailed: vi.fn(),
    } as unknown as CareerOsClient;
    await expect(runApplication(12, { client, adapters: [adapter],
      launchBrowser: async () => browser as never })).rejects.toThrow("inspection failed");
    expect(client.markFailed).toHaveBeenCalledWith(12, 7,
      "Application form inspection could not be completed", true, null);
    expect(context.close).toHaveBeenCalledOnce();
    expect(browser.close).toHaveBeenCalledOnce();
  });

  it("classifies trusted observation persistence failures without exposing details", async () => {
    const url = "https://jobs.ashbyhq.com/acme/1";
    const adapter: AtsAdapter = { provider: "ASHBY", canHandle: () => true,
      openApplicationForm: vi.fn(), inspectIdentity: vi.fn().mockResolvedValue({
        normalizedFormUrl: url, externalRequisitionId: "1", externalFormKey: "ashby:acme:1" }),
      collectObservation: vi.fn().mockResolvedValue({ questions: [], materialRequirements: [] }),
      prepareFields: vi.fn() };
    const page = { goto: vi.fn(), url: () => url };
    const context = { route: vi.fn(), newPage: vi.fn().mockResolvedValue(page), close: vi.fn() };
    const browser = { newContext: vi.fn().mockResolvedValue(context), close: vi.fn() };
    const client = { getPreparation: vi.fn().mockResolvedValue({ capability: "INSPECTION",
      session: { id: 7, applicationId: 12, state: "INITIALIZED", normalizedFormUrl: url } }),
      getAutomation: vi.fn().mockResolvedValue({ state: "APPROVED_FOR_PREP" }),
      getLock: vi.fn().mockResolvedValue({ lockState: "NOT_SUBMITTED" }),
      markOpening: vi.fn(), markCollectingQuestions: vi.fn(),
      recordObservations: vi.fn().mockRejectedValue(new Error("private database detail")),
      markFailed: vi.fn(),
    } as unknown as CareerOsClient;

    await expect(runApplication(12, { client, adapters: [adapter],
      launchBrowser: async () => browser as never })).rejects.toThrow("inspection failed");
    expect(client.markFailed).toHaveBeenCalledWith(12, 7,
      "Application form observation could not be saved.", true,
      null);
    expect(context.close).toHaveBeenCalledOnce();
    expect(browser.close).toHaveBeenCalledOnce();
  });

  it("records the stable Ashby opening failure safely and keeps it retryable", async () => {
    const url = "https://jobs.ashbyhq.com/acme/1";
    const adapter: AtsAdapter = { provider: "ASHBY", canHandle: () => true,
      openApplicationForm: vi.fn().mockRejectedValue(
        new AshbyFormOpeningError("ASHBY_FORM_ENTRY_NOT_FOUND")),
      inspectIdentity: vi.fn(), collectObservation: vi.fn(), prepareFields: vi.fn() };
    const page = { goto: vi.fn(), url: () => url };
    const context = { route: vi.fn(), newPage: vi.fn().mockResolvedValue(page), close: vi.fn() };
    const browser = { newContext: vi.fn().mockResolvedValue(context), close: vi.fn() };
    const client = { getPreparation: vi.fn().mockResolvedValue({ capability: "INSPECTION",
      session: { id: 7, applicationId: 12, state: "INITIALIZED", normalizedFormUrl: url } }),
      getAutomation: vi.fn().mockResolvedValue({ state: "APPROVED_FOR_PREP" }),
      getLock: vi.fn().mockResolvedValue({ lockState: "NOT_SUBMITTED" }),
      markOpening: vi.fn(), markFailed: vi.fn(),
    } as unknown as CareerOsClient;

    await expect(runApplication(12, { client, adapters: [adapter],
      launchBrowser: async () => browser as never })).rejects.toThrow("inspection failed");
    expect(client.markFailed).toHaveBeenCalledWith(12, 7,
      "The Ashby application form could not be opened.", true,
      "ASHBY_FORM_ENTRY_NOT_FOUND");
    expect(adapter.inspectIdentity).not.toHaveBeenCalled();
    expect(context.close).toHaveBeenCalledOnce();
    expect(browser.close).toHaveBeenCalledOnce();
  });

  it.each(["FAILED","SKIPPED"] as const)("does not request completion when a field is %s",async(outcome)=>{
    const hash="a".repeat(64),url="https://jobs.ashbyhq.com/acme/1";
    const fields=[{id:1,externalId:"external-name",canonicalKey:"full_name",answerType:"TEXT" as const,textValue:"approved",booleanValue:null,numberValue:null,source:"PREPARATION_APPROVAL" as const,sourceRecordId:3,sourceVerifiedAt:"2026-08-18T18:00:00Z"}];
    const contract={applicationId:12,sessionId:7,preparationApprovalId:3,executionAuthorizationId:4,approvedFieldPlanId:5,approvalVersion:1,schemaVersion:"1",planHash:hash,snapshotId:6,snapshotFingerprint:"b".repeat(64),normalizedFormUrl:url,authorizedAt:"2026-08-18T19:00:00Z",expiresAt:"2099-01-01T00:00:00Z",authorizationStatus:"CURRENT",expectedExecutableFieldCount:1,fields,intentionallyUnmappedOptionalIds:[],materials:[],uploadAuthorized:false as const,submissionMode:"PREPARE_ONLY" as const};
    const terminal=[{planItemId:1,outcome,safeMessage:"Safe result",preparedAt:null}];
    const adapter:AtsAdapter={provider:"ASHBY",canHandle:()=>true,openApplicationForm:vi.fn(),inspectIdentity:vi.fn(),collectObservation:vi.fn(),prepareFields:vi.fn().mockResolvedValue(terminal)};
    const page={goto:vi.fn(),url:()=>url},context={route:vi.fn(),newPage:vi.fn().mockResolvedValue(page),close:vi.fn()},browser={newContext:vi.fn().mockResolvedValue(context),close:vi.fn()};
    const client={getPreparation:vi.fn().mockResolvedValue({capability:"FIELD_PREPARATION",session:{id:7,applicationId:12,state:"PREPARING_FIELDS",normalizedFormUrl:url}}),resumeWithApproval:vi.fn().mockResolvedValue(contract),beginPreparationExecution:vi.fn().mockResolvedValue({status:"CONSUMED",executable:false,uploadAuthorized:false,contextualAnswerAuthorized:false,submissionAuthorized:false,submissionMode:"PREPARE_ONLY"}),...executionEvidence(),recordFieldResults:vi.fn(),completeFieldPreparation:vi.fn(),markFailed:vi.fn()} as unknown as CareerOsClient;
    await runApplication(12,{client,adapters:[adapter],launchBrowser:async()=>browser as never},{sessionId:7,preparationApprovalId:3,planHash:hash});
    expect(client.recordFieldResults).toHaveBeenCalledOnce();expect(client.completeFieldPreparation).not.toHaveBeenCalled();expect(context.close).toHaveBeenCalledOnce();expect(browser.close).toHaveBeenCalledOnce();
  });

  it("does not rerun preparation or relaunch the browser when backend completion fails",async()=>{
    const hash="a".repeat(64),url="https://jobs.ashbyhq.com/acme/1";
    const fields=[{id:1,externalId:"external-name",canonicalKey:"full_name",answerType:"TEXT" as const,textValue:"approved",booleanValue:null,numberValue:null,source:"PREPARATION_APPROVAL" as const,sourceRecordId:3,sourceVerifiedAt:"2026-08-18T18:00:00Z"}];
    const contract={applicationId:12,sessionId:7,preparationApprovalId:3,executionAuthorizationId:4,approvedFieldPlanId:5,approvalVersion:1,schemaVersion:"1",planHash:hash,snapshotId:6,snapshotFingerprint:"b".repeat(64),normalizedFormUrl:url,authorizedAt:"2026-08-18T19:00:00Z",expiresAt:"2099-01-01T00:00:00Z",authorizationStatus:"CURRENT",expectedExecutableFieldCount:1,fields,intentionallyUnmappedOptionalIds:[],materials:[],uploadAuthorized:false as const,submissionMode:"PREPARE_ONLY" as const};
    const terminal=[{planItemId:1,outcome:"PREPARED" as const,safeMessage:null,preparedAt:"2026-08-18T19:01:00Z"}];
    const adapter:AtsAdapter={provider:"ASHBY",canHandle:()=>true,openApplicationForm:vi.fn(),inspectIdentity:vi.fn(),collectObservation:vi.fn(),prepareFields:vi.fn().mockResolvedValue(terminal)};
    const page={goto:vi.fn(),url:()=>url},context={route:vi.fn(),newPage:vi.fn().mockResolvedValue(page),close:vi.fn()},browser={newContext:vi.fn().mockResolvedValue(context),close:vi.fn()},launchBrowser=vi.fn().mockResolvedValue(browser);
    const client={getPreparation:vi.fn().mockResolvedValue({capability:"FIELD_PREPARATION",session:{id:7,applicationId:12,state:"PREPARING_FIELDS",normalizedFormUrl:url}}),resumeWithApproval:vi.fn().mockResolvedValue(contract),beginPreparationExecution:vi.fn().mockResolvedValue({status:"CONSUMED",executable:false,uploadAuthorized:false,contextualAnswerAuthorized:false,submissionAuthorized:false,submissionMode:"PREPARE_ONLY"}),...executionEvidence(),recordFieldResults:vi.fn(),completeFieldPreparation:vi.fn().mockRejectedValue(new Error("completion refused")),markFailed:vi.fn()} as unknown as CareerOsClient;
    await expect(runApplication(12,{client,adapters:[adapter],launchBrowser:launchBrowser as never},{sessionId:7,preparationApprovalId:3,planHash:hash})).rejects.toThrow("manual review completion failed");
    expect(adapter.prepareFields).toHaveBeenCalledOnce();expect(client.recordFieldResults).toHaveBeenCalledOnce();expect(client.completeFieldPreparation).toHaveBeenCalledOnce();expect(launchBrowser).toHaveBeenCalledOnce();expect(client.markFailed).not.toHaveBeenCalled();expect(context.close).toHaveBeenCalledOnce();expect(browser.close).toHaveBeenCalledOnce();
  });

  it("does not request completion when terminal-result persistence fails",async()=>{
    const hash="a".repeat(64),url="https://jobs.ashbyhq.com/acme/1",fields=[{id:1,externalId:"external-name",canonicalKey:"full_name",answerType:"TEXT" as const,textValue:"approved",booleanValue:null,numberValue:null,source:"PREPARATION_APPROVAL" as const,sourceRecordId:3,sourceVerifiedAt:"2026-08-18T18:00:00Z"}];
    const contract={applicationId:12,sessionId:7,preparationApprovalId:3,executionAuthorizationId:4,approvedFieldPlanId:5,approvalVersion:1,schemaVersion:"1",planHash:hash,snapshotId:6,snapshotFingerprint:"b".repeat(64),normalizedFormUrl:url,authorizedAt:"2026-08-18T19:00:00Z",expiresAt:"2099-01-01T00:00:00Z",authorizationStatus:"CURRENT",expectedExecutableFieldCount:1,fields,intentionallyUnmappedOptionalIds:[],materials:[],uploadAuthorized:false as const,submissionMode:"PREPARE_ONLY" as const};
    const adapter:AtsAdapter={provider:"ASHBY",canHandle:()=>true,openApplicationForm:vi.fn(),inspectIdentity:vi.fn(),collectObservation:vi.fn(),prepareFields:vi.fn().mockResolvedValue([{planItemId:1,outcome:"PREPARED",safeMessage:null,preparedAt:"2026-08-18T19:01:00Z"}])};
    const page={goto:vi.fn(),url:()=>url},context={route:vi.fn(),newPage:vi.fn().mockResolvedValue(page),close:vi.fn()},browser={newContext:vi.fn().mockResolvedValue(context),close:vi.fn()};
    const client={getPreparation:vi.fn().mockResolvedValue({capability:"FIELD_PREPARATION",session:{id:7,applicationId:12,state:"PREPARING_FIELDS",normalizedFormUrl:url}}),resumeWithApproval:vi.fn().mockResolvedValue(contract),beginPreparationExecution:vi.fn().mockResolvedValue({status:"CONSUMED",executable:false,uploadAuthorized:false,contextualAnswerAuthorized:false,submissionAuthorized:false,submissionMode:"PREPARE_ONLY"}),...executionEvidence(),recordFieldResults:vi.fn().mockRejectedValue(new Error("persistence failed")),completeFieldPreparation:vi.fn(),markFailed:vi.fn()} as unknown as CareerOsClient;
    await expect(runApplication(12,{client,adapters:[adapter],launchBrowser:async()=>browser as never},{sessionId:7,preparationApprovalId:3,planHash:hash})).rejects.toThrow("field preparation failed");
    expect(client.completeFieldPreparation).not.toHaveBeenCalled();expect(adapter.prepareFields).toHaveBeenCalledOnce();expect(context.close).toHaveBeenCalledOnce();expect(browser.close).toHaveBeenCalledOnce();
  });
});

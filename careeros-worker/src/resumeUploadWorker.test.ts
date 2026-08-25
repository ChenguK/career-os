import {describe,expect,it,vi} from "vitest";
import type {CareerOsClient} from "./backend/CareerOsClient.js";
import type {ResumeUploadAdapter} from "./adapters/AtsAdapter.js";
import {runResumeUpload} from "./worker.js";

const url="https://jobs.ashbyhq.com/acme/job";
const contract={applicationId:12,sessionId:33,authorizationId:52,snapshotId:40,
 snapshotFingerprint:"a".repeat(64),provider:"ASHBY" as const,normalizedFormUrl:url,
 externalId:"_systemfield_resume",expectedControlType:"FILE" as const,materialId:1,
 materialType:"RESUME" as const,materialSize:4,materialMimeType:"application/pdf",materialFilename:"resume.pdf",
 byteCapability:"b".repeat(64),expiresAt:"2026-08-24T20:00:00Z",maximumUploadInteractions:1 as const,
 uploadAuthorized:true as const,refillAuthorized:false as const,contextualAnswerAuthorized:false as const,
 submissionAuthorized:false as const,submissionMode:"PREPARE_ONLY" as const};
const triggerBoundary={controlTransition:"CONTROL_STABLE" as const,controlSamples:[{point:"BEFORE_FILE_INTERACTION" as const,
 sequence:1,originalToken:1,eventTargetToken:null,currentExactToken:1,candidateCount:1,originalConnected:true,
 eventTargetIsOriginal:null,currentExactIsOriginal:true},{point:"OBSERVATION_ENDED" as const,sequence:2,
 originalToken:1,eventTargetToken:null,currentExactToken:1,candidateCount:1,originalConnected:true,
 eventTargetIsOriginal:null,currentExactIsOriginal:true}],mutationCandidates:[],timeline:[
 {sequence:1,type:"BEFORE_FILE_INTERACTION" as const,interactionPhase:"BEFORE_INPUT" as const},
 {sequence:2,type:"OBSERVATION_ENDED" as const,interactionPhase:"AFTER_RESOLVED" as const}]};

describe("resume upload worker",()=>{
 it("refuses invalid authorization before adapter or browser construction",async()=>{
  const createAdapters=vi.fn(),launchBrowser=vi.fn();
  const client={getResumeUploadContract:vi.fn().mockRejectedValue(new Error("Resume upload authorization is expired"))} as unknown as CareerOsClient;
  await expect(runResumeUpload(12,{client,createAdapters,launchBrowser},{sessionId:33,authorizationId:9}))
   .rejects.toThrow("expired");
  expect(createAdapters).not.toHaveBeenCalled();expect(launchBrowser).not.toHaveBeenCalled();
 });

 it("performs one exact upload interaction and no text contextual or submit actions",async()=>{
  const result={status:"INTERACTION_COMPLETED_PENDING_PROVIDER_VERIFICATION" as const,interactionAttempted:true,safeMessage:"pending"};
  const diagnostic={outcome:"PROVIDER_STATE_INDETERMINATE" as const,network:[],widget:{candidateCount:1,
   enabled:true,attachmentPresent:false,removeControlPresent:false,replaceControlPresent:false,
   statusRolePresent:false,progressPresent:false,errorState:false,successState:false,
   additionalActionPresent:false},timedOut:true,observationDurationMs:100,pendingRequestCount:0,triggerBoundary};
  const adapter={provider:"ASHBY",canHandle:vi.fn().mockReturnValue(true),openApplicationForm:vi.fn(),
   inspectIdentity:vi.fn(),collectObservation:vi.fn(),prepareFields:vi.fn(),
   inspectResumeUploadControl:vi.fn().mockResolvedValue("EMPTY"),prepareResumeUpload:vi.fn(),
   prepareResumeUploadWithDiagnostic:vi.fn().mockResolvedValue({result,diagnostic})} satisfies ResumeUploadAdapter;
  const page={goto:vi.fn(),url:()=>url};const context={route:vi.fn(),newPage:vi.fn().mockResolvedValue(page),close:vi.fn()};
  const browser={newContext:vi.fn().mockResolvedValue(context),close:vi.fn()};
  const client={getResumeUploadContract:vi.fn().mockResolvedValue(contract),
   getAuthorizedMaterial:vi.fn().mockResolvedValue(new Uint8Array([1,2,3,4])),beginResumeUploadInteraction:vi.fn(),
   recordResumeUploadResult:vi.fn().mockResolvedValue({resultId:7}),recordResumeUploadProviderVerification:vi.fn(),
   recordResumeUploadTriggerDiagnostic:vi.fn()} as unknown as CareerOsClient;
  const log=vi.spyOn(console,"log").mockImplementation(()=>undefined);
  await expect(runResumeUpload(12,{client,createAdapters:()=>[adapter],launchBrowser:async()=>browser as never},
   {sessionId:33,authorizationId:52})).resolves.toBe("ASHBY");log.mockRestore();
  expect(adapter.inspectResumeUploadControl).toHaveBeenCalledWith(page,"_systemfield_resume");
  expect(adapter.prepareResumeUploadWithDiagnostic).toHaveBeenCalledOnce();
  expect(adapter.prepareResumeUpload).not.toHaveBeenCalled();expect(adapter.prepareFields).not.toHaveBeenCalled();
  expect(client.getAuthorizedMaterial).toHaveBeenCalledOnce();expect(client.beginResumeUploadInteraction).toHaveBeenCalledWith(12,33,52);
  expect(vi.mocked(client.beginResumeUploadInteraction).mock.invocationCallOrder[0])
   .toBeLessThan(vi.mocked(adapter.prepareResumeUploadWithDiagnostic).mock.invocationCallOrder[0]??0);
  expect(client.recordResumeUploadResult).toHaveBeenCalledWith(12,52,result);
  expect(client.recordResumeUploadProviderVerification).toHaveBeenCalledWith(12,7,expect.objectContaining({
   outcome:"PROVIDER_STATE_INDETERMINATE",verificationKey:expect.stringMatching(/^[0-9a-f]{64}$/),
   evidence:expect.objectContaining({pendingRequestCount:0})}));
  expect(client.recordResumeUploadTriggerDiagnostic).toHaveBeenCalledWith(12,7,expect.objectContaining({
   diagnosticKey:expect.stringMatching(/^[0-9a-f]{64}$/),controlTransition:"CONTROL_STABLE",
   samples:expect.arrayContaining([expect.objectContaining({replacementDetected:false,ambiguityDetected:false})])}));
  expect(context.close).toHaveBeenCalledOnce();expect(browser.close).toHaveBeenCalledOnce();
 });

 it.each([["MISSING","FAILED_MISSING"],["AMBIGUOUS","FAILED_AMBIGUOUS"],["EXISTING_FILE_PRESENT","FAILED_EXISTING_FILE"]] as const)(
  "records %s without fetching bytes or attempting upload",async(state,status)=>{
   const adapter={provider:"ASHBY",canHandle:()=>true,openApplicationForm:vi.fn(),inspectIdentity:vi.fn(),collectObservation:vi.fn(),
    prepareFields:vi.fn(),inspectResumeUploadControl:vi.fn().mockResolvedValue(state),prepareResumeUpload:vi.fn()} satisfies ResumeUploadAdapter;
   const page={goto:vi.fn(),url:()=>url};const context={route:vi.fn(),newPage:vi.fn().mockResolvedValue(page),close:vi.fn()};
   const browser={newContext:vi.fn().mockResolvedValue(context),close:vi.fn()};
   const client={getResumeUploadContract:vi.fn().mockResolvedValue(contract),getAuthorizedMaterial:vi.fn(),recordResumeUploadResult:vi.fn()} as unknown as CareerOsClient;
   await runResumeUpload(12,{client,adapters:[adapter],launchBrowser:async()=>browser as never},{sessionId:33,authorizationId:52});
   expect(client.getAuthorizedMaterial).not.toHaveBeenCalled();expect(adapter.prepareResumeUpload).not.toHaveBeenCalled();
   expect(client.recordResumeUploadResult).toHaveBeenCalledWith(12,52,expect.objectContaining({status,interactionAttempted:false}));
 });

 it.each(["PROVIDER_ACCEPTED","PROVIDER_REJECTED","PROVIDER_PROCESSING_TIMEOUT","PROVIDER_STATE_INDETERMINATE"] as const)(
  "persists %s once after the conservative interaction result",async(outcome)=>{
   const result={status:"INTERACTION_COMPLETED_PENDING_PROVIDER_VERIFICATION" as const,interactionAttempted:true,safeMessage:"pending"};
   const diagnostic={outcome,network:outcome==="PROVIDER_REJECTED"?[{sequence:1,method:"POST" as const,host:"jobs.ashbyhq.com",
    pathname:"/api/file-upload",resourceType:"fetch" as const,state:"FAILED" as const,status:null,durationMs:20}]:[],
    widget:{candidateCount:1,enabled:true,attachmentPresent:outcome==="PROVIDER_ACCEPTED",removeControlPresent:false,
     replaceControlPresent:false,statusRolePresent:true,progressPresent:outcome==="PROVIDER_PROCESSING_TIMEOUT",
     errorState:outcome==="PROVIDER_REJECTED",successState:outcome==="PROVIDER_ACCEPTED",additionalActionPresent:false},
    timedOut:outcome==="PROVIDER_PROCESSING_TIMEOUT"||outcome==="PROVIDER_STATE_INDETERMINATE",
    observationDurationMs:100,pendingRequestCount:outcome==="PROVIDER_PROCESSING_TIMEOUT"?1:0,triggerBoundary};
   const adapter={provider:"ASHBY",canHandle:()=>true,openApplicationForm:vi.fn(),inspectIdentity:vi.fn(),collectObservation:vi.fn(),
    prepareFields:vi.fn(),inspectResumeUploadControl:vi.fn().mockResolvedValue("EMPTY"),prepareResumeUpload:vi.fn(),
    prepareResumeUploadWithDiagnostic:vi.fn().mockResolvedValue({result,diagnostic})} satisfies ResumeUploadAdapter;
   const page={goto:vi.fn(),url:()=>url};const context={route:vi.fn(),newPage:vi.fn().mockResolvedValue(page),close:vi.fn()};
   const browser={newContext:vi.fn().mockResolvedValue(context),close:vi.fn()};
   const client={getResumeUploadContract:vi.fn().mockResolvedValue(contract),getAuthorizedMaterial:vi.fn().mockResolvedValue(new Uint8Array([1,2,3,4])),
    beginResumeUploadInteraction:vi.fn(),recordResumeUploadResult:vi.fn().mockResolvedValue({resultId:7}),
    recordResumeUploadProviderVerification:vi.fn(),recordResumeUploadTriggerDiagnostic:vi.fn()} as unknown as CareerOsClient;
   await runResumeUpload(12,{client,adapters:[adapter],launchBrowser:async()=>browser as never},{sessionId:33,authorizationId:52});
   expect(client.recordResumeUploadResult).toHaveBeenCalledBefore(vi.mocked(client.recordResumeUploadProviderVerification));
   expect(client.recordResumeUploadProviderVerification).toHaveBeenCalledOnce();
   expect(client.recordResumeUploadTriggerDiagnostic).toHaveBeenCalledOnce();
   expect(adapter.prepareResumeUploadWithDiagnostic).toHaveBeenCalledOnce();expect(adapter.prepareFields).not.toHaveBeenCalled();
  });

 it("does not repeat the file interaction when provider-verification persistence fails",async()=>{
  const result={status:"INTERACTION_COMPLETED_PENDING_PROVIDER_VERIFICATION" as const,interactionAttempted:true,safeMessage:"pending"};
  const diagnostic={outcome:"PROVIDER_ACCEPTED" as const,network:[],widget:{candidateCount:1,enabled:true,attachmentPresent:true,
   removeControlPresent:true,replaceControlPresent:false,statusRolePresent:true,progressPresent:false,errorState:false,
   successState:true,additionalActionPresent:false},timedOut:false,observationDurationMs:50,pendingRequestCount:0,triggerBoundary};
  const adapter={provider:"ASHBY",canHandle:()=>true,openApplicationForm:vi.fn(),inspectIdentity:vi.fn(),collectObservation:vi.fn(),
   prepareFields:vi.fn(),inspectResumeUploadControl:vi.fn().mockResolvedValue("EMPTY"),prepareResumeUpload:vi.fn(),
   prepareResumeUploadWithDiagnostic:vi.fn().mockResolvedValue({result,diagnostic})} satisfies ResumeUploadAdapter;
  const page={goto:vi.fn(),url:()=>url};const context={route:vi.fn(),newPage:vi.fn().mockResolvedValue(page),close:vi.fn()};
  const browser={newContext:vi.fn().mockResolvedValue(context),close:vi.fn()};
  const client={getResumeUploadContract:vi.fn().mockResolvedValue(contract),getAuthorizedMaterial:vi.fn().mockResolvedValue(new Uint8Array([1,2,3,4])),
   beginResumeUploadInteraction:vi.fn(),recordResumeUploadResult:vi.fn().mockResolvedValue({resultId:7}),
   recordResumeUploadProviderVerification:vi.fn().mockRejectedValue(new Error("verification persistence failed"))} as unknown as CareerOsClient;
  await expect(runResumeUpload(12,{client,adapters:[adapter],launchBrowser:async()=>browser as never},{sessionId:33,authorizationId:52}))
   .rejects.toThrow("verification persistence failed");
  expect(adapter.prepareResumeUploadWithDiagnostic).toHaveBeenCalledOnce();expect(client.beginResumeUploadInteraction).toHaveBeenCalledOnce();
  expect(client.recordResumeUploadResult).toHaveBeenCalledOnce();expect(context.close).toHaveBeenCalledOnce();expect(browser.close).toHaveBeenCalledOnce();
 });

 it("does not repeat interaction or provider verification when trigger persistence fails",async()=>{
  const result={status:"INTERACTION_COMPLETED_PENDING_PROVIDER_VERIFICATION" as const,interactionAttempted:true,safeMessage:"pending"};
  const diagnostic={outcome:"PROVIDER_STATE_INDETERMINATE" as const,network:[],widget:{candidateCount:1,enabled:true,
   attachmentPresent:false,removeControlPresent:false,replaceControlPresent:false,statusRolePresent:false,
   progressPresent:false,errorState:false,successState:false,additionalActionPresent:false},timedOut:true,
   observationDurationMs:100,pendingRequestCount:0,triggerBoundary};
  const adapter={provider:"ASHBY",canHandle:()=>true,openApplicationForm:vi.fn(),inspectIdentity:vi.fn(),collectObservation:vi.fn(),
   prepareFields:vi.fn(),inspectResumeUploadControl:vi.fn().mockResolvedValue("EMPTY"),prepareResumeUpload:vi.fn(),
   prepareResumeUploadWithDiagnostic:vi.fn().mockResolvedValue({result,diagnostic})} satisfies ResumeUploadAdapter;
  const page={goto:vi.fn(),url:()=>url};const context={route:vi.fn(),newPage:vi.fn().mockResolvedValue(page),close:vi.fn()};
  const browser={newContext:vi.fn().mockResolvedValue(context),close:vi.fn()};
  const client={getResumeUploadContract:vi.fn().mockResolvedValue(contract),getAuthorizedMaterial:vi.fn().mockResolvedValue(new Uint8Array([1,2,3,4])),
   beginResumeUploadInteraction:vi.fn(),recordResumeUploadResult:vi.fn().mockResolvedValue({resultId:7}),
   recordResumeUploadProviderVerification:vi.fn(),recordResumeUploadTriggerDiagnostic:vi.fn()
    .mockRejectedValue(new Error("trigger persistence failed"))} as unknown as CareerOsClient;
  await expect(runResumeUpload(12,{client,adapters:[adapter],launchBrowser:async()=>browser as never},{sessionId:33,authorizationId:52}))
   .rejects.toThrow("trigger persistence failed");
  expect(adapter.prepareResumeUploadWithDiagnostic).toHaveBeenCalledOnce();expect(client.beginResumeUploadInteraction).toHaveBeenCalledOnce();
  expect(client.recordResumeUploadProviderVerification).toHaveBeenCalledOnce();expect(client.recordResumeUploadTriggerDiagnostic).toHaveBeenCalledOnce();
  expect(context.close).toHaveBeenCalledOnce();expect(browser.close).toHaveBeenCalledOnce();
 });
});

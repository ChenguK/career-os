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
   additionalActionPresent:false},timedOut:true,observationDurationMs:100};
  const adapter={provider:"ASHBY",canHandle:vi.fn().mockReturnValue(true),openApplicationForm:vi.fn(),
   inspectIdentity:vi.fn(),collectObservation:vi.fn(),prepareFields:vi.fn(),
   inspectResumeUploadControl:vi.fn().mockResolvedValue("EMPTY"),prepareResumeUpload:vi.fn(),
   prepareResumeUploadWithDiagnostic:vi.fn().mockResolvedValue({result,diagnostic})} satisfies ResumeUploadAdapter;
  const page={goto:vi.fn(),url:()=>url};const context={route:vi.fn(),newPage:vi.fn().mockResolvedValue(page),close:vi.fn()};
  const browser={newContext:vi.fn().mockResolvedValue(context),close:vi.fn()};
  const client={getResumeUploadContract:vi.fn().mockResolvedValue(contract),
   getAuthorizedMaterial:vi.fn().mockResolvedValue(new Uint8Array([1,2,3,4])),beginResumeUploadInteraction:vi.fn(),recordResumeUploadResult:vi.fn()} as unknown as CareerOsClient;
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
});

import {afterAll,beforeAll,describe,expect,it,vi} from "vitest";
import {chromium,type Browser} from "playwright";
import {AshbyAdapter} from "./adapters/AshbyAdapter.js";
import type {AtsAdapter} from "./adapters/AtsAdapter.js";
import type {CareerOsClient} from "./backend/CareerOsClient.js";
import {runMaterialRetentionVerification} from "./worker.js";

describe("provider-neutral material retention worker",()=>{
 const url="https://jobs.ashbyhq.com/acme/job";
 const contract={applicationId:410,sessionId:718,snapshotId:740,resultId:69,authorizationId:79,
  providerVerificationId:58,materialId:1,provider:"ASHBY",normalizedFormUrl:url,externalId:"_systemfield_resume",
  expectedControlType:"FILE" as const,readOnly:true as const,materialFetchAuthorized:false as const,
  uploadAuthorized:false as const,textMutationAuthorized:false as const,contextualAnswerAuthorized:false as const,
  submissionAuthorized:false as const};
 it("observes exact control, persists bounded evidence, and never invokes mutation APIs",async()=>{
  const observation={outcome:"ATTACHED_VERIFIED" as const,evidence:{candidateCount:1,controlConnected:true,
   controlEnabled:true,rawControlNonEmpty:false,attachmentIndicatorPresent:true,removeIndicatorPresent:true,
   replaceIndicatorPresent:false,statusIndicatorPresent:true,typedFileStatePresent:false,
   requirementSatisfied:true,observationDurationMs:25}};
  const capability={openApplicationForm:vi.fn(),inspectMaterialRetention:vi.fn().mockResolvedValue(observation)};
  const adapter={provider:"ASHBY",canHandle:()=>true,capabilities:{materialRetentionVerification:capability}} satisfies AtsAdapter;
  const page={goto:vi.fn(),url:()=>url};const context={route:vi.fn(),newPage:vi.fn().mockResolvedValue(page),close:vi.fn()};
  const browser={newContext:vi.fn().mockResolvedValue(context),close:vi.fn()};
  const client={getMaterialRetentionContract:vi.fn().mockResolvedValue(contract),recordMaterialRetention:vi.fn(),
   getAuthorizedMaterial:vi.fn(),beginResumeUploadInteraction:vi.fn(),recordResumeUploadResult:vi.fn()} as unknown as CareerOsClient;
  await expect(runMaterialRetentionVerification(410,{client,adapters:[adapter],launchBrowser:async()=>browser as never},{resultId:69})).resolves.toBe("ASHBY");
  expect(capability.inspectMaterialRetention).toHaveBeenCalledWith(page,"_systemfield_resume");
  expect(client.recordMaterialRetention).toHaveBeenCalledWith(410,69,expect.objectContaining({outcome:"ATTACHED_VERIFIED",
   verificationKey:expect.stringMatching(/^[0-9a-f]{64}$/)}));
  expect(client.getAuthorizedMaterial).not.toHaveBeenCalled();expect(client.beginResumeUploadInteraction).not.toHaveBeenCalled();
  expect(client.recordResumeUploadResult).not.toHaveBeenCalled();expect(context.close).toHaveBeenCalledOnce();expect(browser.close).toHaveBeenCalledOnce();
 });
 it("rejects excessive contract before adapter and browser construction",async()=>{const createAdapters=vi.fn(),launchBrowser=vi.fn();
  const client={getMaterialRetentionContract:vi.fn().mockResolvedValue({...contract,uploadAuthorized:true})} as unknown as CareerOsClient;
  await expect(runMaterialRetentionVerification(410,{client,createAdapters,launchBrowser},{resultId:69})).rejects.toThrow("exceeds read-only authority");
  expect(createAdapters).not.toHaveBeenCalled();expect(launchBrowser).not.toHaveBeenCalled();});
});

describe("Ashby material retention fixtures",()=>{
 let browser:Browser;beforeAll(async()=>{browser=await chromium.launch();});afterAll(async()=>{await browser.close();});
 async function inspect(body:string){const page=await browser.newPage();await page.setContent(body);const value=await new AshbyAdapter().inspectMaterialRetention(page,"_systemfield_resume");await page.close();return value;}
 it("maps provider-owned attached, remove, and replace evidence",async()=>{
  await expect(inspect(`<fieldset data-upload-state="attached"><input type="file" id="_systemfield_resume"><button data-action="remove-file"></button></fieldset>`))
   .resolves.toMatchObject({outcome:"ATTACHED_VERIFIED",evidence:{attachmentIndicatorPresent:true,removeIndicatorPresent:true,requirementSatisfied:true}});
  await expect(inspect(`<fieldset><input type="file" id="_systemfield_resume"><button data-testid="replace-file"></button></fieldset>`))
   .resolves.toMatchObject({outcome:"ATTACHED_VERIFIED",evidence:{replaceIndicatorPresent:true}});});
 it("distinguishes empty, missing, and ambiguous without mutation",async()=>{
  await expect(inspect(`<fieldset><input type="file" id="_systemfield_resume"></fieldset>`)).resolves.toMatchObject({outcome:"NOT_RETAINED"});
  await expect(inspect(`<fieldset></fieldset>`)).resolves.toMatchObject({outcome:"MISSING"});
  await expect(inspect(`<input type="file" id="_systemfield_resume"><input type="file" id="_systemfield_resume">`)).resolves.toMatchObject({outcome:"AMBIGUOUS"});});
});

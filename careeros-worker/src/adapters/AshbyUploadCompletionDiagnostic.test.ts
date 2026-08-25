import {chromium,type Browser,type Page} from "playwright";
import {afterAll,beforeAll,describe,expect,it} from "vitest";
import {AshbyAdapter} from "./AshbyAdapter.js";
import {ashbyTypedFileAssociationConfirmed,ashbyUploadOperation} from "./AshbyUploadCompletionDiagnostic.js";

describe("Ashby same-session upload completion diagnostic",()=>{
 let browser:Browser;
 beforeAll(async()=>{browser=await chromium.launch();});
 afterAll(async()=>{await browser.close();});

 async function fixture(script:string,responseStatus=200,responseDelay=0,
  hangingPaths:string[]=[]):Promise<Page>{
  const page=await browser.newPage();
  await page.route("https://jobs.ashbyhq.com/**",async route=>{
   const url=new URL(route.request().url());
   if(url.pathname.includes("file-upload")){
    if(hangingPaths.includes(url.pathname))await new Promise<void>(()=>undefined);
    if(responseDelay)await new Promise(resolve=>setTimeout(resolve,responseDelay));
    await route.fulfill({status:responseStatus,contentType:"application/json",body:"{}"});return;
   }
   if(url.pathname==="/api/background"){
    await route.fulfill({status:200,contentType:"application/json",body:"{}"});return;
   }
   await route.fulfill({status:200,contentType:"text/html",body:`<form data-ashby-application-form>
    <div data-testid="resume-widget" data-upload-state="idle">
      <input type="file" id="_systemfield_resume">
      <button type="button" data-action="confirm-upload">Confirm</button>
    </div>
    <input id="_systemfield_name" value="untouched">
    <button type="submit" onclick="window.submitClicks=(window.submitClicks||0)+1">Submit</button>
    <script>const widget=document.querySelector('[data-testid="resume-widget"]');
      const input=document.querySelector('#_systemfield_resume');${script}</script></form>`});
  });
  await page.goto("https://jobs.ashbyhq.com/acme/job");return page;
 }

 const payload={name:"synthetic.pdf",mimeType:"application/pdf",buffer:Buffer.from("synthetic bytes")};

 it("classifies only the allowlisted Ashby upload operations without retaining payloads",()=>{
  const request=(operationName:string,host="jobs.ashbyhq.com")=>({url:()=>`https://${host}/api/non-user-graphql`,
   method:()=>"POST",postDataJSON:()=>({operationName,variables:{filename:"private.pdf",token:"secret"}})});
  expect(ashbyUploadOperation(request("ApiCreateFileUploadHandle") as never)).toBe("ApiCreateFileUploadHandle");
  expect(ashbyUploadOperation(request("ApiSetFormValueToFile") as never)).toBe("ApiSetFormValueToFile");
  expect(ashbyUploadOperation(request("ApiSubmitApplication") as never)).toBeNull();
  expect(ashbyUploadOperation(request("ApiCreateFileUploadHandle","evil.example") as never)).toBeNull();
 });

 it("confirms typed file association only from the bounded provider result union",()=>{
  expect(ashbyTypedFileAssociationConfirmed({data:{setFormValueToFile:{sections:[{fieldEntries:[{
   fieldValue:{__typename:"File",id:"PRIVATE_SENTINEL",filename:"private.pdf"}}]}]}}})).toBe(true);
  expect(ashbyTypedFileAssociationConfirmed({errors:[{message:"PRIVATE_SENTINEL"}],data:{setFormValueToFile:{sections:[]}}})).toBe(false);
  expect(ashbyTypedFileAssociationConfirmed({data:{setFormValueToFile:{sections:[{fieldEntries:[{
   fieldValue:{__typename:"JSONBox",value:"PRIVATE_SENTINEL"}}]}]}}})).toBe(false);
 });

 it("observes async provider request followed by success widget",async()=>{
  const page=await fixture(`input.addEventListener('change',async()=>{widget.dataset.uploadState='uploading';
    await fetch('/api/file-upload',{method:'POST'});widget.dataset.uploadState='attached';});`);
  const attempt=await new AshbyAdapter({uploadDiagnosticTimeoutMs:500})
    .prepareResumeUploadWithDiagnostic(page,"_systemfield_resume",payload);
  expect(attempt.diagnostic.outcome).toBe("PROVIDER_ACCEPTED");
  expect(attempt.diagnostic.network).toEqual([expect.objectContaining({sequence:1,method:"POST",
    host:"jobs.ashbyhq.com",pathname:"/api/file-upload",state:"COMPLETED",status:200})]);
  await page.close();
 });

 it("observes provider request followed by deterministic error",async()=>{
  const page=await fixture(`input.addEventListener('change',async()=>{widget.dataset.uploadState='uploading';
    await fetch('/api/file-upload',{method:'POST'});widget.dataset.uploadState='error';});`,422);
  const attempt=await new AshbyAdapter({uploadDiagnosticTimeoutMs:500})
    .prepareResumeUploadWithDiagnostic(page,"_systemfield_resume",payload);
  expect(attempt.diagnostic.outcome).toBe("PROVIDER_REJECTED");
  expect(attempt.diagnostic.widget.errorState).toBe(true);await page.close();
 });

 it("keeps a successful request indeterminate when the widget has no terminal evidence",async()=>{
  const page=await fixture(`input.addEventListener('change',()=>fetch('/api/file-upload',{method:'POST'}));`);
  const attempt=await new AshbyAdapter({uploadDiagnosticTimeoutMs:600})
    .prepareResumeUploadWithDiagnostic(page,"_systemfield_resume",payload);
  expect(attempt.diagnostic.outcome).toBe("PROVIDER_STATE_INDETERMINATE");
  expect(attempt.diagnostic.timedOut).toBe(false);await page.close();
 });

 it("reports indeterminate after a bounded window when file selection triggers no request",async()=>{
  const page=await fixture(`input.addEventListener('change',()=>{widget.dataset.uploadState='idle';});`);
  const attempt=await new AshbyAdapter({uploadDiagnosticTimeoutMs:120})
    .prepareResumeUploadWithDiagnostic(page,"_systemfield_resume",payload);
  expect(attempt.diagnostic).toMatchObject({outcome:"PROVIDER_STATE_INDETERMINATE",timedOut:true,network:[]});
  await page.close();
 });

 it("waits for delayed provider success inside the bounded window",async()=>{
  const page=await fixture(`input.addEventListener('change',async()=>{widget.dataset.uploadState='processing';
    await fetch('/api/file-upload',{method:'POST'});setTimeout(()=>widget.dataset.uploadState='success',100);});`);
  const attempt=await new AshbyAdapter({uploadDiagnosticTimeoutMs:700})
    .prepareResumeUploadWithDiagnostic(page,"_systemfield_resume",payload);
  expect(attempt.diagnostic.outcome).toBe("PROVIDER_ACCEPTED");expect(attempt.diagnostic.timedOut).toBe(false);
  await page.close();
 });

 it("orders multiple provider requests for one interaction deterministically",async()=>{
  const page=await fixture(`input.addEventListener('change',async()=>{widget.dataset.uploadState='uploading';
    await Promise.all([fetch('/api/file-upload/prepare',{method:'POST'}),fetch('/api/file-upload/complete',{method:'PUT'})]);
    widget.dataset.uploadState='complete';});`);
  const attempt=await new AshbyAdapter({uploadDiagnosticTimeoutMs:700})
    .prepareResumeUploadWithDiagnostic(page,"_systemfield_resume",payload);
  expect(attempt.diagnostic.network.map(item=>item.sequence)).toEqual([1,2]);
  expect(attempt.diagnostic.outcome).toBe("PROVIDER_ACCEPTED");await page.close();
 });

 it("ignores unrelated background requests",async()=>{
  const page=await fixture(`input.addEventListener('change',()=>{fetch('/api/background',{method:'POST'});
    fetch('/api/file-upload',{method:'POST'});});`);
  const attempt=await new AshbyAdapter({uploadDiagnosticTimeoutMs:600})
    .prepareResumeUploadWithDiagnostic(page,"_systemfield_resume",payload);
  expect(attempt.diagnostic.network).toHaveLength(1);
  expect(attempt.diagnostic.network[0]?.pathname).toBe("/api/file-upload");await page.close();
 });

 it("classifies one bounded relevant in-flight request as processing timeout",async()=>{
  const page=await fixture(`input.addEventListener('change',()=>fetch('/api/file-upload/hang',{method:'POST'}));`,
   200,0,["/api/file-upload/hang"]);
  const listeners={request:page.listenerCount("request"),response:page.listenerCount("response"),
   failed:page.listenerCount("requestfailed")};
  const attempt=await new AshbyAdapter({uploadDiagnosticTimeoutMs:120})
   .prepareResumeUploadWithDiagnostic(page,"_systemfield_resume",payload);
  expect(attempt.diagnostic).toMatchObject({outcome:"PROVIDER_PROCESSING_TIMEOUT",timedOut:true,network:[]});
  expect(page.listenerCount("request")).toBe(listeners.request);
  expect(page.listenerCount("response")).toBe(listeners.response);
  expect(page.listenerCount("requestfailed")).toBe(listeners.failed);
  await page.close();
 });

 it("times out when one relevant request completes and another remains pending",async()=>{
  const page=await fixture(`input.addEventListener('change',()=>{fetch('/api/file-upload/complete',{method:'POST'});
    fetch('/api/file-upload/hang',{method:'POST'});});`,200,0,["/api/file-upload/hang"]);
  const attempt=await new AshbyAdapter({uploadDiagnosticTimeoutMs:150})
   .prepareResumeUploadWithDiagnostic(page,"_systemfield_resume",payload);
  expect(attempt.diagnostic.outcome).toBe("PROVIDER_PROCESSING_TIMEOUT");
  expect(attempt.diagnostic.network).toHaveLength(1);await page.close();
 });

 it("preserves deterministic widget success while a relevant request remains pending",async()=>{
  const page=await fixture(`input.addEventListener('change',()=>{fetch('/api/file-upload/hang',{method:'POST'});
    widget.dataset.uploadState='attached';});`,200,0,["/api/file-upload/hang"]);
  const attempt=await new AshbyAdapter({uploadDiagnosticTimeoutMs:150})
   .prepareResumeUploadWithDiagnostic(page,"_systemfield_resume",payload);
  expect(attempt.diagnostic.outcome).toBe("PROVIDER_ACCEPTED");
  expect(attempt.diagnostic.timedOut).toBe(false);await page.close();
 });

 it("detects an additional provider action without clicking it and leaks no applicant or file data",async()=>{
  const page=await fixture(`input.addEventListener('change',async()=>{await fetch('/api/file-upload',{method:'POST'});});`);
  const adapter=new AshbyAdapter({uploadDiagnosticTimeoutMs:500});
  const attempt=await adapter.prepareResumeUploadWithDiagnostic(page,"_systemfield_resume",payload);
  expect(attempt.diagnostic.widget.additionalActionPresent).toBe(true);
  expect(await page.locator('#_systemfield_resume').evaluate((input:HTMLInputElement)=>input.files?.length)).toBe(1);
  expect(await page.locator('#_systemfield_name').inputValue()).toBe("untouched");
  expect(await page.evaluate(()=>(window as typeof window&{submitClicks?:number}).submitClicks??0)).toBe(0);
  expect(JSON.stringify(attempt.diagnostic)).not.toContain(payload.name).not.toContain("synthetic bytes");
  await page.close();
 });
});

import {chromium,type Browser,type Page} from "playwright";
import {afterAll,beforeAll,describe,expect,it} from "vitest";
import {AshbyAdapter} from "./AshbyAdapter.js";
import {ashbyTypedFileAssociationConfirmed,ashbyUploadOperation,classifyHandleResponse,classifyAssociationResponse} from "./AshbyUploadCompletionDiagnostic.js";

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

 it.each([['complete',true],['selection only',false],['pending action',false],['processing',false],['error',false],['wrong filename',false],['visible error',false],['plain Upload action',false]])('uses employer-visible filename completion: %s',async(kind,accepted)=>{
  const page=await fixture(`input.addEventListener('change',()=>{
   if(${JSON.stringify(kind)}!=='pending action')widget.querySelector('button').remove();
   if(${JSON.stringify(kind)}==='plain Upload action')widget.insertAdjacentHTML('beforeend','<button type="button">Upload</button>');
   if(${JSON.stringify(kind)}!=='selection only'){const name=document.createElement('span');name.textContent=${JSON.stringify(kind)}==='wrong filename'?'another.pdf':input.files[0].name;widget.append(name);}
   if(${JSON.stringify(kind)}==='processing')widget.dataset.uploadState='uploading';
   if(${JSON.stringify(kind)}==='error')widget.dataset.uploadState='error';
   if(${JSON.stringify(kind)}==='visible error')widget.insertAdjacentHTML('beforeend','<p role="alert">Upload failed</p>');
  });`);
  const result=await new AshbyAdapter({uploadDiagnosticTimeoutMs:150}).prepareResumeUploadWithDiagnostic(page,'_systemfield_resume',payload);
  expect(result.diagnostic.outcome==='PROVIDER_ACCEPTED').toBe(accepted);await page.close();
 });
 it("classifies only the allowlisted Ashby upload operations without retaining payloads",()=>{
  const request=(operationName:string,host="jobs.ashbyhq.com")=>({url:()=>`https://${host}/api/non-user-graphql`,
   method:()=>"POST",postDataJSON:()=>({operationName,variables:{filename:"private.pdf",token:"secret"}})});
  expect(ashbyUploadOperation(request("ApiCreateFileUploadHandle") as never)).toBe("ApiCreateFileUploadHandle");
  expect(ashbyUploadOperation(request("ApiSetFormValueToFile") as never)).toBe("ApiSetFormValueToFile");
  expect(ashbyUploadOperation(request("ApiSubmitApplication") as never)).toBeNull();
  expect(ashbyUploadOperation(request("ApiCreateFileUploadHandle","evil.example") as never)).toBeNull();
 });

 it("confirms the historical typed File response only at the exact target",()=>{
  expect(ashbyTypedFileAssociationConfirmed({data:{setFormValueToFile:{sections:[{fieldEntries:[{
   field:"_systemfield_resume",fieldValue:{__typename:"File",id:"PRIVATE_SENTINEL",filename:"private.pdf"}}]}]}}})).toBe(true);
  expect(ashbyTypedFileAssociationConfirmed({errors:[{message:"PRIVATE_SENTINEL"}],data:{setFormValueToFile:{sections:[]}}})).toBe(false);
  expect(ashbyTypedFileAssociationConfirmed({data:{setFormValueToFile:{sections:[{fieldEntries:[{
   fieldValue:{__typename:"JSONBox",value:"PRIVATE_SENTINEL"}}]}]}}})).toBe(false);
 });

 it("observes async provider request followed by success widget",async()=>{
  const page=await fixture(`input.addEventListener('change',async()=>{widget.dataset.uploadState='uploading';
    await fetch('/api/file-upload',{method:'POST'});widget.querySelector('button')?.remove();widget.dataset.uploadState='attached';});`);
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
  expect(attempt.diagnostic.timedOut).toBe(true);await page.close();
 });

 it("classifies bounded handle and exact-target association evidence without returning secrets",()=>{
  const handle=classifyHandleResponse({data:{fileUploadHandle:{handle:"PRIVATE_HANDLE",url:"https://storage.example/upload",
   fields:JSON.stringify({token:"PRIVATE_TOKEN"})}}});
  expect(handle).toMatchObject({errorsPresent:false,handlePresent:true,targetPresent:true,metadataPresent:true});
  const accepted=classifyAssociationResponse({data:{setFormValueToFile:{sections:[{fieldEntries:[{field:"_systemfield_resume",
   fieldValue:{id:"PRIVATE_FILE",filename:"PRIVATE_FILENAME"}}]}]}}},"_systemfield_resume");
  expect(accepted).toEqual({errorsPresent:false,targetCorrelated:true,typedFileAtTarget:true});
  expect(JSON.stringify({handlePresent:handle.handlePresent,targetPresent:handle.targetPresent,metadataPresent:handle.metadataPresent,...accepted})).not.toContain("PRIVATE_");
 });

 it("recognizes only the current exact File-fragment shape and keeps all other association responses unaccepted",()=>{
  expect(classifyHandleResponse({errors:[{message:"PRIVATE"}],data:{fileUploadHandle:{handle:"x"}}}).errorsPresent).toBe(true);
  expect(classifyHandleResponse({data:{fileUploadHandle:{handle:"x",url:"https://storage.example/upload",fields:"not-json"}}}).metadataPresent).toBe(false);
  expect(classifyHandleResponse({data:{fileUploadHandle:{handle:"x",fields:"{}"}}}).targetPresent).toBe(false);
  expect(classifyHandleResponse({data:{unknownUploadResult:{ok:true}}})).toMatchObject({errorsPresent:false,
   handlePresent:false,targetPresent:false,metadataPresent:false,targetUrl:null});
  expect(classifyAssociationResponse({errors:[{message:"PRIVATE"}]},"_systemfield_resume").errorsPresent).toBe(true);
  expect(classifyAssociationResponse({data:{setFormValueToFile:{__typename:"FormRenderError"}}},"_systemfield_resume").errorsPresent).toBe(true);
  expect(classifyAssociationResponse({data:{setFormValueToFile:{formErrors:[{message:"PRIVATE"}],sections:[]}}},"_systemfield_resume").errorsPresent).toBe(true);
  expect(classifyAssociationResponse({data:{setFormValueToFile:{errorMessages:["PRIVATE"],sections:[]}}},"_systemfield_resume").errorsPresent).toBe(true);
  const wrong={data:{setFormValueToFile:{sections:[{fieldEntries:[{field:"other",fieldValue:{id:"PRIVATE",filename:"PRIVATE"}}]}]}}};
  expect(classifyAssociationResponse(wrong,"_systemfield_resume").typedFileAtTarget).toBe(false);
  const missing={data:{setFormValueToFile:{sections:[{fieldEntries:[{field:"_systemfield_resume",fieldValue:null}]}]}}};
  expect(classifyAssociationResponse(missing,"_systemfield_resume").typedFileAtTarget).toBe(false);
  const unrelated={data:{setFormValueToFile:{sections:[{fieldEntries:[{field:"_systemfield_resume",
   fieldValue:{__typename:"JSONBox",id:"PRIVATE",filename:"PRIVATE",value:"PRIVATE"}}]}]}}};
  expect(classifyAssociationResponse(unrelated,"_systemfield_resume").typedFileAtTarget).toBe(false);
  expect(classifyAssociationResponse({data:{setFormValueToFile:{sections:"unknown"}}},"_systemfield_resume")).toEqual({
   errorsPresent:false,targetCorrelated:false,typedFileAtTarget:false});
  const historical={data:{setFormValueToFile:{sections:[{fieldEntries:[{fieldPath:"_systemfield_resume",
   fieldValue:{__typename:"File",id:"PRIVATE",filename:"PRIVATE"}}]}]}}};
  expect(classifyAssociationResponse(historical,"_systemfield_resume").typedFileAtTarget).toBe(true);
 });

 it("accepts the current public-client alias, external fetch transfer, and exact FormRender association",async()=>{
  const page=await browser.newPage();await page.route("https://jobs.ashbyhq.com/**",async route=>{const request=route.request();if(request.url().includes("graphql")){
    const operation=(request.postDataJSON() as {operationName:string}).operationName;
    const body=operation==="ApiCreateFileUploadHandle"?{data:{fileUploadHandle:{handle:"PRIVATE",url:"https://storage.example/upload",fields:JSON.stringify({key:"PRIVATE"})}}}:
      {data:{setFormValueToFile:{sections:[{fieldEntries:[{field:"_systemfield_resume",fieldValue:{id:"PRIVATE",filename:"PRIVATE"}}]}]}}};
    await route.fulfill({status:200,contentType:"application/json",body:JSON.stringify(body)});return;}if(request.url().includes("storage-upload")){await route.fulfill({status:200,body:""});return;}
    await route.fulfill({status:200,contentType:"text/html",body:`<form data-ashby-application-form><div><input type="file" id="_systemfield_resume"></div><script>
    document.querySelector('input').addEventListener('change',async()=>{await fetch('/api/non-user-graphql',{method:'POST',headers:{'content-type':'application/json'},body:JSON.stringify({operationName:'ApiCreateFileUploadHandle'})});await fetch('https://storage.example/upload',{method:'POST',body:new FormData()});await fetch('/api/non-user-graphql',{method:'POST',headers:{'content-type':'application/json'},body:JSON.stringify({operationName:'ApiUnrelatedMutation'})});await fetch('/api/non-user-graphql',{method:'POST',headers:{'content-type':'application/json'},body:JSON.stringify({operationName:'ApiSetFormValueToFile',variables:{path:'_systemfield_resume'}})});});</script></form>`});});
  await page.route("https://storage.example/**",route=>route.fulfill({status:204,body:""}));
  await page.goto("https://jobs.ashbyhq.com/acme/job");const attempt=await new AshbyAdapter({uploadDiagnosticTimeoutMs:900}).prepareResumeUploadWithDiagnostic(page,"_systemfield_resume",payload);
  expect(attempt.diagnostic,JSON.stringify(attempt.diagnostic)).toMatchObject({outcome:"PROVIDER_ACCEPTED",uploadHandleCreated:true,uploadTargetPresent:true,directTransferAttempted:true,directTransferSucceeded:true,directTransferFailed:false,fileAssociationRecognized:true,targetFieldCorrelated:true,fileValueAttached:true,providerErrorsPresent:false});
  expect(attempt.diagnostic.triggerBoundary?.mutationCandidates).toEqual([expect.objectContaining({host:"jobs.ashbyhq.com",pathname:"/api/non-user-graphql",status:200})]);
  expect(JSON.stringify(attempt.diagnostic)).not.toContain("PRIVATE");await page.close();
 });

 it("rejects the current public-client sequence when the correlated external transfer fails",async()=>{
  const page=await browser.newPage();await page.route("https://jobs.ashbyhq.com/**",async route=>{const request=route.request();if(request.url().includes("graphql")){
   const operation=(request.postDataJSON() as {operationName:string}).operationName;
   const body=operation==="ApiCreateFileUploadHandle"?{data:{fileUploadHandle:{handle:"PRIVATE",url:"https://storage.example/upload",fields:"{}"}}}:
    {data:{setFormValueToFile:{sections:[{fieldEntries:[{field:"_systemfield_resume",fieldValue:{id:"PRIVATE",filename:"PRIVATE"}}]}]}}};
   await route.fulfill({status:200,contentType:"application/json",body:JSON.stringify(body)});return;}
   await route.fulfill({status:200,contentType:"text/html",body:`<form data-ashby-application-form><input type="file" id="_systemfield_resume"><script>
   document.querySelector('input').addEventListener('change',async()=>{await fetch('/api/non-user-graphql',{method:'POST',headers:{'content-type':'application/json'},body:JSON.stringify({operationName:'ApiCreateFileUploadHandle'})});await fetch('https://storage.example/upload',{method:'POST',body:new FormData()});await fetch('/api/non-user-graphql',{method:'POST',headers:{'content-type':'application/json'},body:JSON.stringify({operationName:'ApiSetFormValueToFile',variables:{path:'_systemfield_resume'}})});});</script></form>`});});
  await page.route("https://storage.example/**",route=>route.fulfill({status:503,body:""}));
  await page.goto("https://jobs.ashbyhq.com/acme/job");const attempt=await new AshbyAdapter({uploadDiagnosticTimeoutMs:900}).prepareResumeUploadWithDiagnostic(page,"_systemfield_resume",payload);
  expect(attempt.diagnostic).toMatchObject({outcome:"PROVIDER_REJECTED",directTransferAttempted:true,
   directTransferSucceeded:false,directTransferFailed:true});expect(JSON.stringify(attempt.diagnostic)).not.toContain("PRIVATE");await page.close();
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
    await fetch('/api/file-upload',{method:'POST'});setTimeout(()=>(widget.querySelector('button')?.remove(),widget.dataset.uploadState='success'),100);});`);
  const attempt=await new AshbyAdapter({uploadDiagnosticTimeoutMs:700})
    .prepareResumeUploadWithDiagnostic(page,"_systemfield_resume",payload);
  expect(attempt.diagnostic.outcome).toBe("PROVIDER_ACCEPTED");expect(attempt.diagnostic.timedOut).toBe(false);
  await page.close();
 });

 it("orders multiple provider requests for one interaction deterministically",async()=>{
  const page=await fixture(`input.addEventListener('change',async()=>{widget.dataset.uploadState='uploading';
    await Promise.all([fetch('/api/file-upload/prepare',{method:'POST'}),fetch('/api/file-upload/complete',{method:'PUT'})]);
    widget.querySelector('button')?.remove();widget.dataset.uploadState='complete';});`);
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
    widget.querySelector('button')?.remove();widget.dataset.uploadState='attached';});`,200,0,["/api/file-upload/hang"]);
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

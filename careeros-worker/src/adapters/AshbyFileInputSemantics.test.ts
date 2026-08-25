import {afterAll,beforeAll,describe,expect,it} from "vitest";
import {chromium,type Browser,type Page} from "playwright";
import {AshbyAdapter} from "./AshbyAdapter.js";

describe("Ashby file-input semantics characterization",()=>{
  type FixtureWindow=Window&typeof globalThis&{events:string[];handlerFiles:number[];
    requestStarted:boolean;submitClicks:number};
  let browser:Browser;
  beforeAll(async()=>{browser=await chromium.launch();});
  afterAll(async()=>{await browser.close();});

  const payload={name:"fixture.pdf",mimeType:"application/pdf",buffer:Buffer.from("fixture")};

  async function fixture(script:string):Promise<Page>{
    const page=await browser.newPage();
    await page.route("https://*.ashbyhq.com/**",async route=>{
      const request=route.request();
      if(request.resourceType()!=="document"){
        await route.fulfill({status:200,contentType:"application/json",
          headers:{"access-control-allow-origin":"*"},body:"{}"});return;
      }
      await route.fulfill({status:200,contentType:"text/html",body:`<form data-ashby-application-form>
        <div data-testid="resume-widget" data-upload-state="idle">
          <input type="file" id="_systemfield_resume">
        </div>
        <input id="_systemfield_name" value="untouched">
        <button type="submit" onclick="window.submitClicks=(window.submitClicks||0)+1">Submit</button>
        <script>window.events=[];window.handlerFiles=[];window.requestStarted=false;window.submitClicks=0;
          const widget=document.querySelector('[data-testid="resume-widget"]');
          const input=document.querySelector('#_systemfield_resume');${script}</script></form>`});
    });
    await page.goto("https://jobs.ashbyhq.com/acme/job");return page;
  }

  async function attempt(page:Page,timeoutMs=180){
    return new AshbyAdapter({uploadDiagnosticTimeoutMs:timeoutMs})
      .prepareResumeUploadWithDiagnostic(page,"_systemfield_resume",payload);
  }

  it("dispatches change for a native file input with the selected file available",async()=>{
    const page=await fixture(`input.addEventListener('change',event=>{
      window.events.push(event.type);window.handlerFiles.push(event.target.files.length);
    });`);
    const result=await attempt(page);
    expect(await page.evaluate(()=>{const fixture=window as unknown as FixtureWindow;
      return {events:fixture.events,files:fixture.handlerFiles};}))
      .toEqual({events:["change"],files:[1]});
    expect(result.diagnostic.outcome).toBe("PROVIDER_STATE_INDETERMINATE");
    await page.close();
  });

  it("dispatches input before change exactly once without synthetic duplicates",async()=>{
    const page=await fixture(`for(const type of ['input','change'])input.addEventListener(type,event=>{
      window.events.push(event.type);window.handlerFiles.push(event.target.files.length);
    });`);
    await attempt(page);
    expect(await page.evaluate(()=>(window as unknown as FixtureWindow).events)).toEqual(["input","change"]);
    expect(await page.evaluate(()=>(window as unknown as FixtureWindow).handlerFiles)).toEqual([1,1]);
    await page.close();
  });

  it("runs a framework-style delegated change handler and detects its provider request",async()=>{
    const page=await fixture(`document.addEventListener('change',async event=>{
      if(event.target.id!=='_systemfield_resume')return;
      window.events.push('framework-change');window.handlerFiles.push(event.target.files.length);
      window.requestStarted=true;widget.dataset.uploadState='uploading';
      await fetch('/api/file-upload',{method:'POST'});widget.dataset.uploadState='attached';
    });`);
    const result=await attempt(page,500);
    expect(await page.evaluate(()=>(window as unknown as FixtureWindow).events)).toEqual(["framework-change"]);
    expect(await page.evaluate(()=>(window as unknown as FixtureWindow).handlerFiles)).toEqual([1]);
    expect(result.diagnostic.network).toHaveLength(1);
    expect(result.diagnostic.outcome).toBe("PROVIDER_ACCEPTED");
    await page.close();
  });

  it("survives a framework rerender while revealing that the replacement control is empty",async()=>{
    const page=await fixture(`input.addEventListener('input',event=>{
      window.events.push(event.type);window.handlerFiles.push(event.target.files.length);
      const replacement=document.createElement('input');replacement.type='file';
      replacement.id='_systemfield_resume';input.replaceWith(replacement);
    });input.addEventListener('change',event=>{
      window.events.push(event.type);window.handlerFiles.push(event.target.files.length);
    });`);
    const result=await attempt(page);
    expect(await page.evaluate(()=>(window as unknown as FixtureWindow).events)).toEqual(["input","change"]);
    expect(await page.locator('#_systemfield_resume').evaluate((node:HTMLInputElement)=>node.files?.length)).toBe(0);
    expect(result.diagnostic).toMatchObject({outcome:"PROVIDER_STATE_INDETERMINATE",
      widget:{candidateCount:1,attachmentPresent:false}});
    await page.close();
  });

  it("assigns the file but remains indeterminate when no provider handler exists",async()=>{
    const page=await fixture("");
    const result=await attempt(page);
    expect(await page.locator('#_systemfield_resume').evaluate((node:HTMLInputElement)=>node.files?.length)).toBe(1);
    expect(result.diagnostic).toMatchObject({outcome:"PROVIDER_STATE_INDETERMINATE",network:[],timedOut:true});
    await page.close();
  });

  it("does not mistake an Ashby mutation without an upload path signal for upload evidence",async()=>{
    const page=await fixture(`input.addEventListener('change',()=>{
      window.requestStarted=true;fetch('/api/candidate',{method:'POST'});
    });`);
    const result=await attempt(page);
    expect(await page.evaluate(()=>(window as unknown as FixtureWindow).requestStarted)).toBe(true);
    expect(result.diagnostic.network).toEqual([]);
    expect(result.diagnostic.outcome).toBe("PROVIDER_STATE_INDETERMINATE");
    await page.close();
  });

  it("detects a bounded upload request on another Ashby-owned host",async()=>{
    const page=await fixture(`input.addEventListener('change',()=>{
      fetch('https://uploads.ashbyhq.com/api/file-upload',{method:'POST'});
    });`);
    const result=await attempt(page,500);
    expect(result.diagnostic.network).toEqual([expect.objectContaining({
      host:"uploads.ashbyhq.com",pathname:"/api/file-upload",resourceType:"fetch"})]);
    await page.close();
  });

  it("does not classify a document form navigation as upload traffic",async()=>{
    const page=await fixture(`input.addEventListener('change',()=>{
      const form=document.createElement('form');form.method='POST';form.action='/api/file-upload';
      document.body.append(form);form.submit();
    });`);
    const requests:{type:string;pathname:string}[]=[];
    page.on("request",request=>{if(request.method()==="POST")requests.push({
      type:request.resourceType(),pathname:new URL(request.url()).pathname});});
    const result=await attempt(page);
    expect(requests).toContainEqual({type:"document",pathname:"/api/file-upload"});
    expect(result.diagnostic.network).toEqual([]);
    await page.close();
  });

  it("does not click submit or any additional action and keeps applicant text untouched",async()=>{
    const page=await fixture(`input.addEventListener('change',()=>{});`);
    const result=await attempt(page);
    expect(await page.locator('#_systemfield_name').inputValue()).toBe("untouched");
    expect(await page.evaluate(()=>(window as unknown as FixtureWindow).submitClicks)).toBe(0);
    expect(result.diagnostic.widget.additionalActionPresent).toBe(false);
    expect(JSON.stringify(result.diagnostic)).not.toContain(payload.name).not.toContain("fixture");
    await page.close();
  });
});

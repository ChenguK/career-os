import {afterAll,beforeAll,describe,expect,it} from "vitest";
import {chromium,type Browser,type Page} from "playwright";
import {enforceSubmissionParticipation} from "../SubmissionParticipation.js";
import {AshbyAdapter} from "./AshbyAdapter.js";
import {ASHBY_SUBMISSION_OPERATION,isAshbySubmissionRequest} from "./AshbySubmissionVerification.js";

describe("Ashby deterministic public submission verification",()=>{
  let browser:Browser;
  beforeAll(async()=>{browser=await chromium.launch();});
  afterAll(async()=>{await browser.close();});

  async function fixture(response:unknown|"PENDING",html=readyForm(),status=200):Promise<Page>{
    const page=await browser.newPage();
    // Supply observable challenge evidence and keep this fixture fully offline.
    await page.route("https://captcha.example/**", route => route.fulfill({
      status: 200, contentType: "text/html", body: '<p>Verification challenge</p>',
    }));
    await page.route("https://jobs.ashbyhq.com/**",async route=>{
      const request=route.request();
      if(isAshbySubmissionRequest(request)){
        if(response==="PENDING")return new Promise<void>(()=>undefined);
        await route.fulfill({status,contentType:"application/json",body:JSON.stringify(response)});return;
      }
      await route.fulfill({status:200,contentType:"text/html",body:html});
    });
    await page.goto("https://jobs.ashbyhq.com/fixture/job");return page;
  }

  it("distinguishes new visible spam rejection from an uncertain submission without retrying",async()=>{
    const html=readyForm().replace(/<script>[\s\S]*?<\/script>/,'')+`<script>window.clicks=0;document.querySelector('button').onclick=()=>{window.clicks++;document.body.insertAdjacentHTML('beforeend','<p role="alert">Your application was not accepted because submission was blocked as spam.</p>');};</script>`;
    const page=await fixture({},html);const result=await new AshbyAdapter({submissionTimeoutMs:300}).finalizeOnce(page,'ashby:public-applicant-submit');expect(result).toMatchObject({outcome:'REJECTED',confirmationStatePresent:false,interactionAttempted:true});expect(await page.evaluate(()=>Reflect.get(window,'clicks'))).toBe(1);await page.close();
  });
  it("keeps conflicting visible rejection and success uncertain rather than authorizing a retry",async()=>{
    const html=readyForm().replace(/<script>[\s\S]*?<\/script>/,'')+`<script>document.querySelector('button').onclick=()=>{document.querySelector('form').remove();document.body.insertAdjacentHTML('beforeend','<h1>Thank you for applying!</h1><p role="alert">Your application was not accepted because submission was blocked as spam.</p>');};</script>`;
    const page=await fixture({},html);const result=await new AshbyAdapter({submissionTimeoutMs:300}).finalizeOnce(page,'ashby:public-applicant-submit');expect(result).toMatchObject({outcome:'INDETERMINATE',confirmationStatePresent:false});await page.close();
  });
  it.each(['removed form','empty form shell'])("accepts visible application success without any transport operation: %s",async mode=>{
    const html=readyForm().replace(/<script>[\s\S]*?<\/script>/,'')+`<script>window.submitRequests=0;document.querySelector('button').addEventListener('click',()=>{window.submitRequests++;const form=document.querySelector('form');if(${JSON.stringify(mode)}==='removed form')form.remove();else form.innerHTML='';document.body.insertAdjacentHTML('beforeend','<h1>Thank you for applying!</h1>');});</script>`;
    const page=await fixture({},html);
    const forms=[{formId:'main',classification:'APPLICATION' as const,disposition:'ANSWER' as const,required:true},{formId:'survey',classification:'SURVEY' as const,disposition:'SKIP' as const,required:false}];
    const result=await new AshbyAdapter({submissionTimeoutMs:150}).finalizeOnce(page,'ashby:public-applicant-submit',forms);
    expect(result).toMatchObject({interactionAttempted:true,outcome:'ACCEPTED',confirmationStatePresent:true,applicationConfirmationSource:'VISIBLE_APPLICATION_SUCCESS'});
    expect(result.formResults).toBeUndefined();
    expect(enforceSubmissionParticipation(result,forms).outcome).toBe('ACCEPTED');
    expect(await page.evaluate(()=>Reflect.get(window,'submitRequests'))).toBe(1);await page.close();
  });
  it.each(['stale success','generic success','hidden success','other application'])("rejects %s as a visible application receipt",async variant=>{
    const receipt=variant==='generic success'?'<h1>Success</h1>':`<h1 ${variant==='hidden success'?'hidden':''}>Thank you for applying!</h1>`;
    const before=variant==='stale success'?receipt:'';
    const after=variant==='stale success'?'':receipt;
    const html=readyForm()+before+`<script>document.querySelector('button').addEventListener('click',()=>{document.querySelector('form').remove();${variant==='other application'?"history.replaceState({},'', '/fixture/different-job');":''}document.body.insertAdjacentHTML('beforeend',${JSON.stringify(after)});});</script>`;
    const page=await fixture({},html);const result=await new AshbyAdapter({submissionTimeoutMs:100}).finalizeOnce(page,'ashby:public-applicant-submit');
    expect(result.outcome).not.toBe('ACCEPTED');await page.close();
  });
  it("does not accept uncorrelated survey successes or an incomplete result list",async()=>{
    const page=await fixture(success(2));const result=await new AshbyAdapter({submissionTimeoutMs:300})
      .finalizeOnce(page,"ashby:public-applicant-submit");
    expect(result).toMatchObject({interactionAttempted:true,outcome:"INDETERMINATE",confirmationStatePresent:false});
    expect(result.providerSubmissionReferenceHash).toBeNull();await page.close();
  });

  it("does not confirm surveys from an uncorrelated transport response",async()=>{
    const page=await fixture(success(0));const result=await new AshbyAdapter({submissionTimeoutMs:200}).finalizeOnce(page,"ashby:public-applicant-submit",[{formId:"synthetic-main",classification:"APPLICATION",disposition:"ANSWER",required:true},{formId:"synthetic-survey",classification:"SURVEY",disposition:"ANSWER",required:false}]);
    expect(result.interactionAttempted).toBe(true);expect(result.outcome).toBe("INDETERMINATE");expect(await page.evaluate(()=>Reflect.get(window,"submitRequests"))).toBe(1);await page.close();
  });
  it("does not accept an empty result list for unexpectedly requested surveys",async()=>{
    const html=readyForm().replace('surveyIdentifiers:[]','surveyIdentifiers:[{formRenderId:"synthetic-survey",actionIdentifier:"synthetic-action",sourceFormDefinitionId:"synthetic-definition"}]');
    const page=await fixture(success(0),html);const result=await new AshbyAdapter({submissionTimeoutMs:300}).finalizeOnce(page,"ashby:public-applicant-submit");expect(result.outcome).toBe("INDETERMINATE");expect(result.confirmationStatePresent).toBe(false);await page.close();
  });
  it.each([
    ["GraphQL error",{errors:[{message:"PRIVATE_SENTINEL applicant@example.test"}],data:null}],
    ["provider application validation",success(0,{__typename:"FormRender",id:"private-id"})],
    ["provider survey validation",{data:{submitMultipleFormsAction:{applicationFormResult:{__typename:"FormSubmitSuccess",_:true},
      surveyFormResults:[{__typename:"FormRender",id:"private-id"}],messages:{blockMessageForCandidateHtml:null}}}}],
  ])("classifies %s as rejected without leaking provider content",async(_label,response)=>{
    const page=await fixture(response);const result=await new AshbyAdapter({submissionTimeoutMs:300})
      .finalizeOnce(page,"ashby:public-applicant-submit");
    expect(result.outcome).toBe(_label==="provider survey validation"?"INDETERMINATE":"REJECTED");expect(JSON.stringify(result)).not.toContain("PRIVATE_SENTINEL").not.toContain("private-id");
    await page.close();
  });

  it.each([
    ["missing submit action result",{data:{submitMultipleFormsAction:null}}],
    ["unknown response union",success(0,{__typename:"FutureProviderState",privateValue:"PRIVATE_SENTINEL"})],
    ["HTTP 200 without provider data",{}],
  ])("keeps %s indeterminate",async(_label,response)=>{
    const page=await fixture(response);const result=await new AshbyAdapter({submissionTimeoutMs:300})
      .finalizeOnce(page,"ashby:public-applicant-submit");
    expect(result.outcome).toBe("INDETERMINATE");expect(JSON.stringify(result)).not.toContain("PRIVATE_SENTINEL");await page.close();
  });

  it("classifies one unresolved final operation as processing timeout",async()=>{
    const page=await fixture("PENDING");const result=await new AshbyAdapter({submissionTimeoutMs:80})
      .finalizeOnce(page,"ashby:public-applicant-submit");
    expect(result.outcome).toBe("PROCESSING_TIMEOUT");await page.close();
  });

  it.each([
    ["missing finalization control",`<form data-ashby-application-form><input required value="ready"></form>`,"MISSING"],
    ["ambiguous finalization control",readyForm(`<button>Submit</button><button>Submit</button>`),"AMBIGUOUS"],
    ["CAPTCHA",readyForm()+`<iframe title="Verification challenge" src="https://captcha.example/challenge"></iframe>`,"DISABLED"],
    ["authentication",readyForm()+`<input type="password">`,"DISABLED"],
    ["required text missing",readyForm(undefined,`<input id="required-name" required value="">`),"DISABLED"],
    ["required resume missing",readyForm(undefined,`<input id="required-resume" type="file" required>`),"DISABLED"],
  ])("refuses before interaction for %s",async(_label,html,expected)=>{
    const page=await fixture(success(0),html);const adapter=new AshbyAdapter({submissionTimeoutMs:100});
    expect(await adapter.inspectSubmissionControl(page,"ashby:public-applicant-submit")).toBe(expected);
    expect((await adapter.finalizeOnce(page,"ashby:public-applicant-submit")).interactionAttempted).toBe(false);
    expect(await page.evaluate(()=>(window as typeof window&{submitRequests?:number}).submitRequests??0)).toBe(0);await page.close();
  });

  it("recognizes bounded provider-owned attachment state for a required resume",async()=>{
    const page=await fixture(success(0),readyForm(undefined,`<fieldset data-upload-state="attached">
      <input id="required-resume" type="file" required></fieldset>`));
    const adapter=new AshbyAdapter({submissionTimeoutMs:300});
    expect(await adapter.inspectSubmissionControl(page,"ashby:public-applicant-submit")).toBe("READY");
    expect((await adapter.finalizeOnce(page,"ashby:public-applicant-submit")).outcome).toBe("ACCEPTED");await page.close();
  });

  it.each([
    ["unique enabled",readyForm(),"READY",1,true,true],
    ["unique disabled",readyForm(`<button disabled>Submit</button>`),"DISABLED_NO_BLOCKER",1,true,false],
    ["missing",`<form data-ashby-application-form></form>`,"MISSING",0,false,false],
    ["ambiguous",readyForm(`<button>One</button><button>Two</button>`),"AMBIGUOUS",2,false,false],
    ["hidden",readyForm(`<button hidden>Submit</button>`),"HIDDEN",1,false,true],
    ["invalid text",readyForm(`<button disabled>Submit</button>`,`<input id="required-name" required>`),"DISABLED_PROVIDER_VALIDATION",1,true,false],
    ["invalid select",readyForm(`<button disabled>Submit</button>`,`<select id="required-state" required><option value="">Choose</option></select>`),"DISABLED_PROVIDER_VALIDATION",1,true,false],
    ["conditional required",readyForm(`<button disabled>Submit</button>`,`<input id="conditional-detail" aria-required="true" aria-invalid="true">`),"DISABLED_PROVIDER_VALIDATION",1,true,false],
    ["required acknowledgement",readyForm(`<button disabled>Submit</button>`,`<input id="privacy-ack" type="checkbox" required>`),"DISABLED_PROVIDER_VALIDATION",1,true,false],
    ["challenge",readyForm(`<button disabled>Submit</button>`)+`<iframe title="Verification challenge" src="https://captcha.example/challenge"></iframe>`,"CHALLENGE_BLOCKED",1,true,false],
    ["pending",readyForm(`<button disabled>Submit</button>`,`<div data-state="pending"></div>`),"PENDING_PROVIDER_STATE",1,true,false],
  ])("records structured finalization evidence for %s",async(_label,html,classification,count,visible,enabled)=>{
    const page=await fixture(success(0),html);const evidence=await new AshbyAdapter().inspectFinalizationEvidence(page,"ashby:public-applicant-submit");
    expect(evidence).toMatchObject({classification,controlCount:count,visible,enabled,providerActionIdentity:"ashby:public-applicant-submit"});
    expect(JSON.stringify(evidence)).not.toContain("PRIVATE_SENTINEL");await page.close();
  });

  it("allows unanswered optional context while never filling or uploading anything",async()=>{
    const page=await fixture(success(0),readyForm(undefined,`<input id="optional-context" value="">`));
    const result=await new AshbyAdapter({submissionTimeoutMs:300}).finalizeOnce(page,"ashby:public-applicant-submit");
    expect(result.outcome).toBe("ACCEPTED");expect(await page.locator("#optional-context").inputValue()).toBe("");
    expect(await page.locator("#resume").evaluate((input:HTMLInputElement)=>input.files?.length??0)).toBe(0);await page.close();
  });

  it("recognizes only the exact Ashby host, endpoint, method, and operation",()=>{
    const request=(operation:string,host="jobs.ashbyhq.com",method="POST")=>({url:()=>`https://${host}/api/non-user-graphql?op=${operation}`,
      method:()=>method,postDataJSON:()=>({operationName:operation,variables:{private:"PRIVATE_SENTINEL"}})});
    expect(isAshbySubmissionRequest(request(ASHBY_SUBMISSION_OPERATION) as never)).toBe(true);
    expect(isAshbySubmissionRequest(request("ApiSetFormValue") as never)).toBe(false);
    expect(isAshbySubmissionRequest(request(ASHBY_SUBMISSION_OPERATION,"evil.example") as never)).toBe(false);
    expect(isAshbySubmissionRequest(request(ASHBY_SUBMISSION_OPERATION,"jobs.ashbyhq.com","GET") as never)).toBe(false);
  });
});

function success(surveys:number,applicationFormResult:unknown={__typename:"FormSubmitSuccess",_:true}){return {data:{submitMultipleFormsAction:{
  applicationFormResult,surveyFormResults:Array.from({length:surveys},()=>({__typename:"FormSubmitSuccess",_:true})),
  messages:{blockMessageForCandidateHtml:null}}}};}

function readyForm(buttons=`<button type="button">Submit Application</button>`,extra=""){return `<form data-ashby-application-form>
  <input id="name" required value="prepared"><input id="resume" type="file"><input id="optional" value="">${extra}
  <div class="ashby-application-form-submit-button">${buttons}</div>
  <script>window.submitRequests=0;document.querySelector('.ashby-application-form-submit-button')?.addEventListener('click',()=>{
    window.submitRequests++;void fetch('/api/non-user-graphql?op=${ASHBY_SUBMISSION_OPERATION}',{method:'POST',headers:{'content-type':'application/json'},
      body:JSON.stringify({operationName:'${ASHBY_SUBMISSION_OPERATION}',variables:{surveyIdentifiers:[]}})});});</script></form>`;}

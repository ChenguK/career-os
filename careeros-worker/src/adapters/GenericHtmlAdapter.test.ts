import { chromium, type Browser } from "playwright";
import { afterAll, beforeAll, expect, it, vi } from "vitest";
import { GenericHtmlAdapter } from "./GenericHtmlAdapter.js";

let browser: Browser;
beforeAll(async () => { browser = await chromium.launch({headless:process.env.CAREEROS_HEADED_FIXTURE!=="true"}); });
afterAll(async () => { await browser.close(); });

it("waits for an asynchronous application and excludes site search", async () => {
  const page = await browser.newPage();
  await page.setContent('<form role="search" method="get"><input id="search" required></form><script>setTimeout(()=>{document.body.insertAdjacentHTML("beforeend", \'<form method="post"><label for="email">Email</label><input id="email" required></form>\')},100)</script>');
  const observed = await new GenericHtmlAdapter().collectObservation(page);
  expect(observed.questions.map(q => q.externalQuestionId)).toEqual(["id:email"]);
  expect(observed.questions[0].required).toBe(true);
  await page.close();
});

it("rejects ambiguous application forms", async () => {
  const page = await browser.newPage();
  await page.setContent('<form><input id="a"></form><form><input id="b"></form>');
  await expect(new GenericHtmlAdapter().collectObservation(page)).rejects.toThrow("APPLICATION_FORM_AMBIGUOUS");
  await page.close();
});

it("fails closed for custom validation instead of inventing required state", async () => {
  const page = await browser.newPage();
  await page.setContent('<form novalidate><input id="a"></form>');
  expect((await new GenericHtmlAdapter().collectObservation(page)).questions).toHaveLength(1);
  await page.close();
});

it.each([
  ["id identity",'<input id="company-question">',"id:company-question"],
  ["name identity",'<input name="company-question">',"name:company-question"],
])("prepares an approved external-identity-only field using deterministic %s",async(_case,control,externalId)=>{
  const page=await browser.newPage();await page.setContent(`<form>${control}</form>`);
  const [result]=await new GenericHtmlAdapter().prepareFields(page,[{id:1,externalId,canonicalKey:null,
    answerType:"TEXT",textValue:"User-approved application answer",booleanValue:null,numberValue:null,
    source:"PREPARATION_APPROVAL",sourceRecordId:4,sourceVerifiedAt:"2026-09-24T00:00:00Z"}]);
  expect(result?.outcome).toBe("PREPARED");
  expect(await page.locator("input").inputValue()).toBe("User-approved application answer");
  await page.close();
});

it("does not use canonical identity as a selector fallback",async()=>{
  const page=await browser.newPage();await page.setContent('<form><input id="canonical-looking-key"></form>');
  const [result]=await new GenericHtmlAdapter().prepareFields(page,[{id:1,externalId:"",canonicalKey:"id:canonical-looking-key",
    answerType:"TEXT",textValue:"approved",booleanValue:null,numberValue:null,
    source:"PREPARATION_APPROVAL",sourceRecordId:4,sourceVerifiedAt:"2026-09-24T00:00:00Z"}]);
  expect(result?.outcome).toBe("FAILED");expect(await page.locator("input").inputValue()).toBe("");
  await page.close();
});

it("fails closed when an exact external identity resolves ambiguously",async()=>{
  const page=await browser.newPage();await page.setContent('<form><input name="duplicate"><input name="duplicate"></form>');
  const [result]=await new GenericHtmlAdapter().prepareFields(page,[{id:1,externalId:"name:duplicate",canonicalKey:null,
    answerType:"TEXT",textValue:"approved",booleanValue:null,numberValue:null,
    source:"PREPARATION_APPROVAL",sourceRecordId:4,sourceVerifiedAt:"2026-09-24T00:00:00Z"}]);
  expect(result?.outcome).toBe("FAILED");expect(result?.safeMessage).toContain("ambiguous");
  await page.close();
});

it("prepares a native select from an approved exact structured option identity",async()=>{
  const page=await browser.newPage();await page.setContent('<form><select id="eligibility"><option value="">Choose</option><option value="Yes">Yes</option><option value="No">No</option></select></form>');
  const [result]=await new GenericHtmlAdapter().prepareFields(page,[{id:1,externalId:"id:eligibility",canonicalKey:null,
    answerType:"SINGLE_SELECT",textValue:JSON.stringify({externalOptionId:"id:eligibility:value:Yes",value:"Yes"}),
    booleanValue:null,numberValue:null,source:"PREPARATION_APPROVAL",sourceRecordId:4,sourceVerifiedAt:"2026-09-24T00:00:00Z"}]);
  expect(result?.outcome).toBe("PREPARED");expect(await page.locator("select").inputValue()).toBe("Yes");
  await page.close();
});

it("refuses a structured native selection whose approved option identity drifted",async()=>{
  const page=await browser.newPage();await page.setContent('<form><select id="eligibility"><option value="">Choose</option><option value="Yes">Yes</option></select></form>');
  const [result]=await new GenericHtmlAdapter().prepareFields(page,[{id:1,externalId:"id:eligibility",canonicalKey:null,
    answerType:"SINGLE_SELECT",textValue:JSON.stringify({externalOptionId:"id:other:value:Yes",value:"Yes"}),
    booleanValue:null,numberValue:null,source:"PREPARATION_APPROVAL",sourceRecordId:4,sourceVerifiedAt:"2026-09-24T00:00:00Z"}]);
  expect(result?.outcome).toBe("FAILED");expect(await page.locator("select").inputValue()).toBe("");
  await page.close();
});

const approvedField={id:1,externalId:'id:answer',canonicalKey:null,answerType:'TEXT' as const,textValue:'Approved answer',booleanValue:null,numberValue:null,source:'PREPARATION_APPROVAL' as const,sourceRecordId:4,sourceVerifiedAt:'2026-10-16T00:00:00Z'};
it('does not report preparation success when the page rejects the entered value',async()=>{const page=await browser.newPage();await page.setContent('<form><input id="answer" oninput="this.value=\'Employer changed value\'"></form>');const [result]=await new GenericHtmlAdapter().prepareFields(page,[approvedField]);expect(result.outcome).toBe('FAILED');await page.close();});
it('reads the selected value after page change handlers run',async()=>{const page=await browser.newPage();await page.setContent('<form><select id="answer" onchange="this.value=\'no\'"><option value="">Choose</option><option value="yes">Same label</option><option value="no">Same label</option></select></form>');const [result]=await new GenericHtmlAdapter().prepareFields(page,[{...approvedField,answerType:'SINGLE_SELECT',textValue:'yes'}]);expect(result.outcome).toBe('FAILED');await page.close();});
it('stops when entering an answer reveals an unapproved conditional control',async()=>{const page=await browser.newPage();await page.setContent('<form><input id="answer" oninput="document.getElementById(\'conditional\').hidden=false"><input id="conditional" required hidden></form>');const [result]=await new GenericHtmlAdapter().prepareFields(page,[approvedField]);expect(result.outcome).toBe('FAILED');expect(await page.locator('#conditional').inputValue()).toBe('');await page.close();});
it.each([true,false])('verifies the actual checkbox state for approved %s',async booleanValue=>{const page=await browser.newPage();await page.setContent(`<form><input type="checkbox" id="answer" ${booleanValue?'':'checked'}></form>`);const [result]=await new GenericHtmlAdapter().prepareFields(page,[{...approvedField,answerType:'BOOLEAN',textValue:null,booleanValue}]);expect(result.outcome).toBe('PREPARED');expect(await page.locator('#answer').isChecked()).toBe(booleanValue);await page.close();});

it('reads a nested native label without using the technical name or required marker',async()=>{
 const page=await browser.newPage();await page.setContent('<form><label><div class="application-label">Email<span class="required">✱</span></div><div class="application-field"><input name="email" type="email" required></div></label><label>Full name *<input name="name" required></label><label>Referral email<input name="referral_email"></label></form>');
 const observed=await new GenericHtmlAdapter().collectObservation(page);expect(observed.questions.map(q=>[q.externalQuestionId,q.questionText])).toEqual([['name:email','Email'],['name:name','Full name'],['name:referral_email','Referral email']]);await page.close();
});
it('keeps a nameless field unresolved and excludes select options from its native label',async()=>{
 const page=await browser.newPage();await page.setContent('<form><input name="email"><label>Work authorization<select name="authorization"><option>Yes</option><option>No</option></select></label></form>');
 const observed=await new GenericHtmlAdapter().collectObservation(page);expect(observed.questions.map(q=>q.questionText)).toEqual(['name:email','Work authorization']);await page.close();
});

it("preserves nearby reference scope without assigning applicant meaning",async()=>{const page=await browser.newPage();try{await page.setContent('<form><fieldset><legend>References</legend><label for="q17">Email</label><input id="q17" type="email" autocomplete="email"></fieldset></form>');const value=await new GenericHtmlAdapter().collectObservation(page);expect(value.questions[0]?.fieldEvidence).toMatchObject({accessibleLabel:'Email',scopeLabel:'References'});}finally{await page.close();}});

it("observes exact native country options for canonical selection and readback",async()=>{const page=await browser.newPage();try{await page.setContent('<form><label for="country">Country</label><select id="country" autocomplete="country-name" required><option value="">Choose</option><option value="US">United States</option><option id="ca-option" value="CA">Canada</option><option value="disabled" disabled>Disabled</option></select></form>');const adapter=new GenericHtmlAdapter();const observation=await adapter.collectObservation(page);expect(observation.questions[0]?.options).toEqual([{externalOptionId:'id:country:value:US',value:'US',label:'United States',displayOrder:0},{externalOptionId:'id:ca-option',value:'CA',label:'Canada',displayOrder:1}]);const results=await adapter.prepareFields(page,[{id:194,externalId:'id:country',canonicalKey:'country',answerType:'SINGLE_SELECT',textValue:JSON.stringify({externalOptionId:'id:country:value:US',value:'US'}),booleanValue:null,numberValue:null,source:'PREPARATION_APPROVAL',sourceRecordId:194,sourceVerifiedAt:'2026-10-30T00:00:00Z'}]);expect(results[0]?.outcome).toBe('PREPARED');expect(await page.locator('#country').inputValue()).toBe('US');}finally{await page.close();}});

it('recovers nested card labels with exact section instructions and native choices',async()=>{
 const page=await browser.newPage();await page.setContent(`<form><div class="section"><h4>Please indicate how many years of professional experience you have with each technology:</h4><ul><li class="application-question custom-question"><div><div class="application-label"><div class="text">Full-stack development<span>✱</span></div></div><div class="application-field"><input name="cards[uuid][field0]" required></div></div></li></ul></div><label>Work authorization<select name="cards[other][field0]" required><option value="">Select</option><option value="Yes">Yes</option><option value="No">No</option></select></label></form>`);
 const observed=await new GenericHtmlAdapter().collectObservation(page);expect(observed.questions[0].questionText).toContain('professional experience');expect(observed.questions[0].questionText).toContain('Full-stack development');expect(observed.questions[0].externalQuestionId).toBe('name:cards[uuid][field0]');expect(observed.questions[0].fieldEvidence?.parentQuestionId).toBe('name:cards[uuid]');expect(observed.questions[1].answerType).toBe('SINGLE_SELECT');expect(observed.questions[1].options.map(o=>o.label)).toEqual(['Yes','No']);await page.close();
});
it('uses fieldset identity for grouped options and preserves separate follow-up controls',async()=>{
 const page=await browser.newPage();await page.setContent(`<form><fieldset id="permission"><legend>Do you require sponsorship?</legend><label><input type="radio" name="sponsorship" value="yes">Yes</label><label><input type="radio" name="sponsorship" value="no">No</label></fieldset><label>Explain your choice<input name="followup" style="display:none"></label><input id="unlabelled"></form>`);
 const observed=await new GenericHtmlAdapter().collectObservation(page);expect(observed.questions).toHaveLength(3);expect(observed.questions[0]).toMatchObject({externalQuestionId:'name:sponsorship',questionText:'Do you require sponsorship?',answerType:'SINGLE_SELECT'});expect(observed.questions[0].options.map(o=>o.label)).toEqual(['Yes','No']);expect(observed.questions[1]).toMatchObject({questionText:'Explain your choice',availability:'HIDDEN'});expect(observed.questions[2].questionText).toBe('id:unlabelled');await page.close();
});
it('separates current-location label from dropdown status and refuses unverified place selection',async()=>{
 const page=await browser.newPage();await page.setContent(`<form><label><div class="application-label">Current location ✱</div><div class="application-field"><input id="location-input" name="location" required><input type="hidden" name="selectedLocation"><div class="dropdown-results">Loading Java results</div></div></label></form>`);
 const adapter=new GenericHtmlAdapter();const observed=await adapter.collectObservation(page);expect(observed.questions[0].questionText).toBe('Current location');expect(observed.questions[0].fieldEvidence?.interactionKind).toBe('AUTOCOMPLETE');
 const result=await adapter.prepareFields(page,[{id:1,externalId:'id:location-input',canonicalKey:'city_state',answerType:'TEXT',textValue:'Reading, Pennsylvania',booleanValue:null,numberValue:null,source:'PREPARATION_APPROVAL',sourceRecordId:1,sourceVerifiedAt:'2026-10-30T00:00:00Z'}]);expect(result[0].outcome).toBe('FAILED');expect(await page.locator('#location-input').inputValue()).toBe('');await page.close();
});

it('preserves the actual employer length limit without treating a text field as an essay',async()=>{
 const page=await browser.newPage();
 try{
  await page.setContent('<form><label for="javascript">How many years of professional experience do you have with JavaScript?</label><input id="javascript" maxlength="4"><label for="explanation">Describe your professional JavaScript experience</label><textarea id="explanation" maxlength="500"></textarea></form>');
  const observed=await new GenericHtmlAdapter().collectObservation(page);
  expect(observed.questions.map(q=>q.fieldEvidence?.maxLength)).toEqual([4,500]);
  expect(observed.questions.map(q=>q.answerType)).toEqual(['TEXT','TEXT']);
 }finally{await page.close();}
});

it('observes native text constraints without submitting or claiming private employer acceptance',async()=>{
 const page=await browser.newPage();try{
  await page.setContent('<form><label>Years of experience<input name="years" type="text" pattern="[0-9]+" inputmode="numeric" maxlength="4" required></label><label>Describe work<textarea name="story" maxlength="120"></textarea></label><input name="range" type="number" min="0" max="20"></form>');
  const observation=await new GenericHtmlAdapter().collectObservation(page);
  expect(observation.questions[0].fieldEvidence).toMatchObject({inputType:'text',maxLength:4,constraints:{observed:true,pattern:'[0-9]+',inputMode:'numeric',min:null,max:null,customError:false}});
  expect(observation.questions[1].fieldEvidence).toMatchObject({inputType:'textarea',maxLength:120,constraints:{observed:true,pattern:null}});
  expect(observation.questions[2].fieldEvidence?.constraints).toMatchObject({min:'0',max:'20'});
  expect(await page.locator('input[name=years]').inputValue()).toBe('');
 }finally{await page.close();}
});

it.each([['<input id="answer" pattern="[0-9]+">','0 years'],['<input id="answer" type="number" min="1" max="4">','0']])('does not mark a native-invalid value prepared: %s',async (markup,value)=>{
 const page=await browser.newPage();try{await page.setContent(`<form>${markup}</form>`);const [result]=await new GenericHtmlAdapter().prepareFields(page,[{...approvedField,textValue:value,answerType:'TEXT'}]);expect(result.outcome).toBe('FAILED');}finally{await page.close();}
});

it('preserves associated numeric-only instructions instead of inferring restrictions from the question',async()=>{const page=await browser.newPage();try{await page.setContent('<form><div class="application-question"><label for="years">How many years of professional experience?</label><input id="years" aria-describedby="hint"><p id="hint">Digits only.</p><p class="application-description">No explanation in this field.</p></div></form>');const q=(await new GenericHtmlAdapter().collectObservation(page)).questions[0];expect(q.answerType).toBe('TEXT');expect(q.fieldEvidence?.instructions).toContain('Digits only.');expect(q.fieldEvidence?.instructions).toContain('No explanation in this field.');expect(q.fieldEvidence?.constraints?.observed).toBe(true);}finally{await page.close();}});

it("follows an unambiguous same-origin Apply link scoped to the current listing", async () => {
  const page = await browser.newPage();
  try {
    await page.route("https://fixture.example/**", route => route.fulfill({
      contentType:"text/html",
      body:new URL(route.request().url()).pathname.endsWith("/apply")
        ? '<form><label for="email">Email</label><input id="email" required></form>'
        : '<main><a href="/jobs/42/apply">Apply now</a></main>',
    }));
    const adapter=new GenericHtmlAdapter();
    adapter.canHandle(new URL("https://fixture.example/jobs/42"));
    await page.goto("https://fixture.example/jobs/42");
    await adapter.discoverApplicationForm(page);
    expect(page.url()).toBe("https://fixture.example/jobs/42/apply");
    expect((await adapter.collectObservation(page)).questions[0]?.externalQuestionId).toBe("id:email");
  } finally { await page.close(); }
});

it.each([
  ["/jobs/search","<main>Search results</main>","APPLICATION_SEARCH_RESULTS"],
  ["/jobs/42",'<form><input type="password"></form>',"APPLICATION_SIGN_IN_REQUIRED"],
  ["/jobs/42",'<iframe title="Verification challenge"></iframe>',"APPLICATION_VERIFICATION_REQUIRED"],
])("classifies %s with explicit observed page evidence", async (path,html,code) => {
  const page=await browser.newPage();
  try {
    await page.route("https://fixture.example/**",route=>route.fulfill({contentType:"text/html",body:html}));
    await page.goto("https://fixture.example"+path);
    await expect(new GenericHtmlAdapter().discoverApplicationForm(page)).rejects.toThrow(code);
  } finally { await page.close(); }
});

it("follows a verified external Apply anchor while retaining mutation boundaries",async()=>{
 const page=await browser.newPage();
 const adapter=new GenericHtmlAdapter();
 adapter.canHandle(new URL("https://listing.example/jobs/42"));
 try{
  await page.route("**/*",async route=>{
   const request=route.request();
   if(request.isNavigationRequest()&&!adapter.permitsObservationNavigation(request.url(),request.redirectedFrom()?.url()))return route.abort();
   return route.fulfill({contentType:"text/html",body:new URL(request.url()).hostname==="listing.example"
    ? '<h1>Software Engineer</h1><p>Fixture Company</p><a href="https://employer.example/applications/42?source=tracking" target="_blank">Apply now</a>'
    : '<h1>Software Engineer</h1><p>Fixture Company</p><form><label>Email<input id="email"></label></form>'});
  });
  await page.goto("https://listing.example/jobs/42");
  await adapter.discoverApplicationForm(page,page.url(),{company:"Fixture Company",title:"Software Engineer"});
  expect(page.url()).toBe("https://employer.example/applications/42?source=tracking");
  expect((await adapter.collectObservation(page)).questions[0].externalQuestionId).toBe("id:email");
  expect(await page.locator("#email").inputValue()).toBe("");
  expect(adapter.canHandle(new URL(page.url()))).toBe(false);
  expect(adapter.permitsObservationNavigation("https://employer.example/applications/other")).toBe(false);
 }finally{await page.close();}
});

it("rejects an unrelated destination before collecting its fields",async()=>{
 const page=await browser.newPage();const adapter=new GenericHtmlAdapter();
 adapter.canHandle(new URL("https://listing.example/jobs/42"));
 try{
  await page.route("**/*",route=>route.fulfill({contentType:"text/html",body:new URL(route.request().url()).hostname==="listing.example"
   ? '<h1>Software Engineer</h1><p>Fixture Company</p><a href="https://employer.example/apply">Apply</a>'
   : '<h1>Different role</h1><p>Different Company</p><form><input id="email"></form>'}));
  await page.goto("https://listing.example/jobs/42");
  await expect(adapter.discoverApplicationForm(page,page.url(),{company:"Fixture Company",title:"Software Engineer"}))
   .rejects.toThrow("APPLICATION_DESTINATION_IDENTITY_UNVERIFIED");
  expect(await page.locator("#email").inputValue()).toBe("");
 }finally{await page.close();}
});

it("requires canonical identity before following an external application",async()=>{
 const page=await browser.newPage();const adapter=new GenericHtmlAdapter();
 try{
  await page.route("**/*",route=>route.fulfill({contentType:"text/html",body:'<h1>Software Engineer</h1><p>Fixture Company</p><a href="https://employer.example/apply">Apply</a>'}));
  await page.goto("https://listing.example/jobs/42");
  await expect(adapter.discoverApplicationForm(page)).rejects.toThrow("APPLICATION_DESTINATION_IDENTITY_UNVERIFIED");
  expect(new URL(page.url()).hostname).toBe("listing.example");
 }finally{await page.close();}
});

it("bounds observation redirects without granting another origin mutation support",()=>{
 const adapter=new GenericHtmlAdapter();adapter.canHandle(new URL("https://tracking.example/job"));
 let source="https://tracking.example/job";
 for(let hop=1;hop<=4;hop++){
  const destination=`https://redirect-${hop}.example/job`;
  expect(adapter.permitsObservationNavigation(destination,source)).toBe(true);
  source=destination;
 }
 expect(adapter.permitsObservationNavigation("https://fifth.example/job",source)).toBe(false);
 expect(adapter.permitsObservationNavigation("http://insecure.example/job",source)).toBe(false);
 expect(adapter.permitsObservationNavigation("https://user:secret@unsafe.example/job",source)).toBe(false);
});

it("resolves a tracking redirect and follows the verified listing to its form",async()=>{
 const {createServer}=await import("node:https");
 const {mkdtempSync,readFileSync,rmSync}=await import("node:fs");
 const {tmpdir}=await import("node:os");
 const {join}=await import("node:path");
 const {execFileSync}=await import("node:child_process");
 const directory=mkdtempSync(join(tmpdir(),"careeros-navigation-"));
 execFileSync("openssl",["req","-x509","-newkey","rsa:2048","-nodes","-keyout",join(directory,"key"),"-out",join(directory,"cert"),"-days","1","-subj","/CN=localhost"],{stdio:"ignore"});
 let origin="";
 const methods:string[]=[];
 let providerMode=false;
 const server=createServer({key:readFileSync(join(directory,"key")),cert:readFileSync(join(directory,"cert"))},(request,response)=>{
  methods.push(request.method??"");
  if(request.url==="/start"){response.writeHead(302,{location:origin+"/listing"});response.end();return;}
  response.setHeader("content-type","text/html");
  response.end('<h1>Software Engineer</h1><p>Fixture Company</p>'+(request.url==="/listing"
   ? '<a href="/apply">Apply</a>' : `<form ${providerMode?"novalidate":""}><input id="email"></form>`));
 });
 await new Promise<void>(resolve=>server.listen(0,resolve));
 const port=(server.address() as import("node:net").AddressInfo).port;
 origin="https://localhost:"+port;
 const context=await browser.newContext({ignoreHTTPSErrors:true});
 const page=await context.newPage();const adapter=new GenericHtmlAdapter();
 const source="https://127.0.0.1:"+port+"/start";
 adapter.canHandle(new URL(source));
 try{
  const response=await page.goto(source);
  adapter.observeRedirects(response);
  await adapter.discoverApplicationForm(page,source,{company:"Fixture Company",title:"Software Engineer"});
  expect(page.url()).toBe(origin+"/apply");
  expect(await page.locator("#email").inputValue()).toBe("");
  const {runApplication}=await import("../worker.js");
  const client={
   getPreparation:vi.fn().mockResolvedValue({capability:"INSPECTION",jobIdentity:{company:"Fixture Company",title:"Software Engineer"},
    session:{id:202,applicationId:203,state:"INITIALIZED",normalizedFormUrl:source}}),
   getAutomation:vi.fn().mockResolvedValue({state:"APPROVED_FOR_PREP",submissionMode:"PREPARE_ONLY"}),
   getLock:vi.fn().mockResolvedValue({lockState:"NOT_SUBMITTED"}),
   markOpening:vi.fn(),markCollectingQuestions:vi.fn(),recordObservations:vi.fn(),markFailed:vi.fn(),
  };
  const workerBrowser=await chromium.launch();
  try{
   const workerAdapter=new GenericHtmlAdapter();
   expect(await runApplication(203,{client:client as unknown as import("../backend/CareerOsClient.js").CareerOsClient,
    adapters:[workerAdapter],launchBrowser:async()=>({
     newContext:(options:import("playwright").BrowserContextOptions)=>workerBrowser.newContext({...options,ignoreHTTPSErrors:true}),
     isConnected:()=>workerBrowser.isConnected(),close:()=>workerBrowser.close(),
    }) as never})).toBe("GENERIC_HTML");
   expect(client.recordObservations).toHaveBeenCalledWith(203,202,
    expect.objectContaining({normalizedFormUrl:origin+"/apply"}),
    expect.arrayContaining([expect.objectContaining({externalQuestionId:"id:email"})]),[],undefined,undefined);
   expect(client.markFailed).not.toHaveBeenCalled();
   expect(new Set(methods)).toEqual(new Set(["GET"]));
  }finally{await workerBrowser.close();}
  providerMode=true;
  client.recordObservations.mockClear();
  const provider={
   provider:"ASHBY",
   canHandle:(url:URL)=>url.hostname==="localhost"&&url.pathname==="/apply",
   beforeObservationNavigation:vi.fn(),
   openApplicationForm:vi.fn(async(surface:import("playwright").Page)=>{await surface.locator("form").waitFor();}),
   inspectIdentity:async(surface:import("playwright").Page)=>({normalizedFormUrl:surface.url(),externalRequisitionId:"42",externalFormKey:"fixture:42"}),
   collectObservation:async()=>({
    questions:[{externalQuestionId:"id:email",questionText:"Email",
     answerType:"TEXT" as const,required:false,pageKey:"application",displayOrder:0,options:[]}],materialRequirements:[],
   }),
  };
  const providerBrowser=await chromium.launch();
  try{
   expect(await runApplication(203,{client:client as unknown as import("../backend/CareerOsClient.js").CareerOsClient,
    adapters:[provider,new GenericHtmlAdapter()],launchBrowser:async()=>({
     newContext:(options:import("playwright").BrowserContextOptions)=>providerBrowser.newContext({...options,ignoreHTTPSErrors:true}),
     isConnected:()=>providerBrowser.isConnected(),close:()=>providerBrowser.close(),
    }) as never})).toBe("ASHBY");
   expect(provider.beforeObservationNavigation).toHaveBeenCalledOnce();
   expect(provider.openApplicationForm).toHaveBeenCalledOnce();
   expect(client.recordObservations).toHaveBeenCalledOnce();
   expect(new Set(methods)).toEqual(new Set(["GET"]));
  }finally{await providerBrowser.close();}


 }finally{
  await context.close();
  await new Promise<void>((resolve,reject)=>server.close(error=>error?reject(error):resolve()));
  rmSync(directory,{recursive:true,force:true});
 }
});


it("does not choose among multiple application destinations",async()=>{
 const page=await browser.newPage();const adapter=new GenericHtmlAdapter();
 try{
  await page.route("**/*",route=>route.fulfill({contentType:"text/html",body:'<h1>Software Engineer</h1><p>Fixture Company</p><a href="https://one.example/apply">Apply</a><a href="https://two.example/apply">Apply</a>'}));
  await page.goto("https://listing.example/jobs/42");
  await expect(adapter.discoverApplicationForm(page,page.url(),{company:"Fixture Company",title:"Software Engineer"}))
   .rejects.toThrow("APPLICATION_FORM_AMBIGUOUS");
  expect(page.url()).toBe("https://listing.example/jobs/42");
 }finally{await page.close();}
});

it("bounds repeated Apply traversal before any application interaction",async()=>{
 const page=await browser.newPage();const adapter=new GenericHtmlAdapter();
 const source="https://listing.example/jobs/42";
 adapter.canHandle(new URL(source));
 try{
  await page.route("**/*",route=>{
   const url=new URL(route.request().url());
   const step=Number(url.searchParams.get("step")??0);
   return route.fulfill({contentType:"text/html",body:`<h1>Software Engineer</h1><p>Fixture Company</p><a href="/jobs/42?step=${step+1}">Apply</a>`});
  });
  await page.goto(source);
  await expect(adapter.discoverApplicationForm(page,source,{company:"Fixture Company",title:"Software Engineer"}))
   .rejects.toThrow("APPLICATION_NAVIGATION_LIMIT");
  expect(new URL(page.url()).searchParams.get("step")).toBe("4");
 }finally{await page.close();}
});

it("checks the canonical job even when a replacement URL directly opens a form",async()=>{
 const page=await browser.newPage();const adapter=new GenericHtmlAdapter();
 try{
  await page.route("**/*",route=>route.fulfill({contentType:"text/html",body:'<h1>Different role</h1><p>Fixture Company</p><form><input id="email"></form>'}));
  await page.goto("https://employer.example/other-application");
  await expect(adapter.discoverApplicationForm(page,page.url(),{company:"Fixture Company",title:"Software Engineer"}))
   .rejects.toThrow("APPLICATION_DESTINATION_IDENTITY_UNVERIFIED");
  expect(await page.locator("#email").inputValue()).toBe("");
 }finally{await page.close();}
});

it("recognizes an explicitly closed listing without inferring closure from a missing form",async()=>{
 const page=await browser.newPage();
 try{
  await page.route("**/*",route=>route.fulfill({contentType:"text/html",body:'<h1>This position is no longer accepting applications</h1>'}));
  await page.goto("https://listing.example/jobs/42");
  await expect(new GenericHtmlAdapter().discoverApplicationForm(page)).rejects.toThrow("APPLICATION_LISTING_CLOSED");
 }finally{await page.close();}
});

it("keeps an employer application discoverable when the site also has a search box",async()=>{
 const page=await browser.newPage();
 try{
  await page.route("**/*",route=>route.fulfill({contentType:"text/html",body:'<form role="search" method="get"><input name="search"></form><h1>Software Engineer</h1><p>Fixture Company</p><form><input id="email"></form>'}));
  await page.goto("https://employer.example/application");
  await new GenericHtmlAdapter().discoverApplicationForm(page,page.url(),{company:"Fixture Company",title:"Software Engineer"});
  expect(await page.locator("#email").inputValue()).toBe("");
 }finally{await page.close();}
});

it.each([
 ['same tab',"window.location.href='https://application.example/apply'"],
 ['new tab',"window.open('https://application.example/apply','_blank')"],
])('follows a verified JavaScript Apply control in the %s',async(_mode,handler)=>{
 const context=await browser.newContext();const page=await context.newPage();const adapter=new GenericHtmlAdapter();
 adapter.canHandle(new URL('https://listing.example/jobs/42'));
 try{
  await context.route('**/*',route=>{
   const request=route.request();
   if(request.isNavigationRequest()&&!adapter.permitsObservationNavigation(request.url(),request.redirectedFrom()?.url()))return route.abort();
   return route.fulfill({contentType:'text/html',body:'<h1>Software Engineer</h1><p>Fixture Company</p>'+(new URL(request.url()).hostname==='listing.example'
    ? `<button type="button" onclick="${handler}">Apply now</button>`
    : '<form><input id="email"></form>')});
  });
  await page.goto('https://listing.example/jobs/42');
  const destination=await adapter.discoverApplicationForm(page,page.url(),{company:'Fixture Company',title:'Software Engineer'});
  expect(destination.url()).toBe('https://application.example/apply');
  expect(await destination.locator('#email').inputValue()).toBe('');
  expect((await adapter.collectObservation(destination)).questions[0].externalQuestionId).toBe('id:email');
  expect(context.pages()).toHaveLength(_mode==='new tab'?2:1);
 }finally{await context.close();}
});

it('opens an explicitly correlated local application section once',async()=>{
 const page=await browser.newPage();
 try{
  await page.route('**/*',route=>route.fulfill({contentType:'text/html',body:`<h1>Software Engineer</h1><p>Fixture Company</p><button type="button" aria-controls="application" onclick="document.getElementById('application').hidden=false">Apply</button><section id="application" hidden><form><input id="email"></form></section>`}));
  await page.goto('https://listing.example/jobs/42');
  await new GenericHtmlAdapter().discoverApplicationForm(page,page.url(),{company:'Fixture Company',title:'Software Engineer'});
  expect(await page.locator('#application').isVisible()).toBe(true);
  expect(await page.locator('#email').inputValue()).toBe('');
 }finally{await page.close();}
});

it.each([
 '<button type="submit" onclick="fetch(\'/submit\',{method:\'POST\'})">Apply</button>',
 '<button type="button" onclick="fetch(\'/submit\',{method:\'POST\'})">Apply</button>',
 '<button type="button">Apply</button>',
])('does not activate an Apply control without a verified navigational effect',async(control)=>{
 const page=await browser.newPage();const mutations:string[]=[];
 try{
  await page.route('**/*',route=>{if(route.request().method()==='POST')mutations.push(route.request().url());return route.fulfill({contentType:'text/html',body:'<h1>Software Engineer</h1><p>Fixture Company</p>'+control});});
  await page.goto('https://listing.example/jobs/42');
  await expect(new GenericHtmlAdapter().discoverApplicationForm(page,page.url(),{company:'Fixture Company',title:'Software Engineer'})).rejects.toThrow('APPLICATION_APPLY_ACTION_UNVERIFIED');
  expect(mutations).toEqual([]);
 }finally{await page.close();}
});

it('rejects unrelated popup windows rather than selecting an arbitrary new tab',async()=>{
 const context=await browser.newContext();const page=await context.newPage();const adapter=new GenericHtmlAdapter();
 adapter.canHandle(new URL('https://listing.example/jobs/42'));
 try{
  await context.route('**/*',route=>route.fulfill({contentType:'text/html',body:new URL(route.request().url()).pathname==='/jobs/42'
   ? `<h1>Software Engineer</h1><p>Fixture Company</p><script>const originalOpen=window.open.bind(window);window.open=function(){originalOpen('/advertisement','_blank');return originalOpen('https://application.example/apply','_blank');};</script><button type="button" onclick="window.open('https://application.example/apply','_blank')">Apply</button>`
   : '<h1>Different page</h1>'}));
  await page.goto('https://listing.example/jobs/42');
  // Popup arrival order can expose ambiguity before destination verification.
  // Neither path may adopt a popup or return an executable form.
  await expect(adapter.discoverApplicationForm(page,page.url(),{company:'Fixture Company',title:'Software Engineer'}))
   .rejects.toThrow(/APPLICATION_DESTINATION_IDENTITY_UNVERIFIED|APPLICATION_FORM_AMBIGUOUS|NAVIGATION_FAILED/);
  expect(page.url()).toBe('https://listing.example/jobs/42');
 }finally{await context.close();}
});

it('does not activate either of two visible application controls',async()=>{
 const page=await browser.newPage();
 try{
  await page.route('**/*',route=>route.fulfill({contentType:'text/html',body:`<h1>Software Engineer</h1><p>Fixture Company</p><a href="/first">Apply</a><button type="button" onclick="location.href='/second'">Apply</button>`}));
  await page.goto('https://listing.example/jobs/42');
  await expect(new GenericHtmlAdapter().discoverApplicationForm(page,page.url(),{company:'Fixture Company',title:'Software Engineer'})).rejects.toThrow('APPLICATION_FORM_AMBIGUOUS');
  expect(page.url()).toBe('https://listing.example/jobs/42');
 }finally{await page.close();}
});

async function accessibleFixture(mode='normal') {
 const page=await browser.newPage();
 await page.setContent(`<form><label for=country>Country *</label><div><input id=country role=combobox aria-expanded=false aria-controls=country-options><input required aria-hidden=true tabindex=-1 style="opacity:0"></div><div id=country-options role=listbox hidden><div id=country-us role=option aria-selected=false data-value="United States">United States</div><div id=country-ca role=option aria-selected=false data-value=Canada>Canada</div></div><label>Email<input id=email></label><button type=submit>Submit</button></form><script>
 const input=document.getElementById('country'), menu=document.getElementById('country-options');
 input.onclick=()=>{input.setAttribute('aria-expanded','true');menu.hidden=false;};
 input.onkeydown=e=>{if(e.key==='Escape'){input.setAttribute('aria-expanded','false');menu.hidden=true;}};
 for(const option of menu.children)option.onclick=()=>{if('${mode}'!=='no-readback'){for(const other of menu.children)other.setAttribute('aria-selected',String(other===option));}input.setAttribute('aria-expanded','false');menu.hidden=true;if('${mode}'!=='invalid-validation')document.querySelector('input[aria-hidden]').value=option.dataset.value;if('${mode}'==='conditional')document.querySelector('form').insertAdjacentHTML('beforeend','<input id=new-question required>');};
 window.submissions=0;document.querySelector('form').onsubmit=e=>{e.preventDefault();window.submissions++;};
 </script>`);
 return page;
}
const accessibleField=(externalOptionId='id:country-us',value='United States')=>({id:1,externalId:'id:country',canonicalKey:'country',answerType:'SINGLE_SELECT' as const,textValue:JSON.stringify({externalOptionId,value}),booleanValue:null,numberValue:null,source:'PREPARATION_APPROVAL',sourceRecordId:4,sourceVerifiedAt:'2026-12-04T00:00:00Z'});
it('discovers employer-owned options without selecting, then executes only the approved option and verifies selection',async()=>{
 const page=await accessibleFixture();try{
 const adapter=new GenericHtmlAdapter();const observation=await adapter.collectObservation(page);
 expect(observation.questions.find(q=>q.externalQuestionId==='id:country')).toMatchObject({required:true,options:[{externalOptionId:'id:country-us',value:'United States'},{externalOptionId:'id:country-ca',value:'Canada'}],fieldEvidence:{interactionKind:'ACCESSIBLE_COMBOBOX'}});
 expect(await page.locator('[aria-selected=true]').count()).toBe(0);expect(await page.locator('#country').getAttribute('aria-expanded')).toBe('false');
 expect((await adapter.prepareFields(page,[accessibleField()]))[0].outcome).toBe('PREPARED');
 expect(await page.locator('#country-us').getAttribute('aria-selected')).toBe('true');expect(await page.locator('#email').inputValue()).toBe('');
 expect(await page.evaluate(()=>(window as unknown as {submissions:number}).submissions)).toBe(0);
 }finally{await page.close();}
});
it.each(['no-readback','conditional','invalid-validation'])('stops when accessible selection %s cannot be safely verified',async mode=>{
 const page=await accessibleFixture(mode);try{expect((await new GenericHtmlAdapter().prepareFields(page,[accessibleField()]))[0].outcome).toBe('FAILED');expect(await page.evaluate(()=>(window as unknown as {submissions:number}).submissions)).toBe(0);}finally{await page.close();}
});
it('does not select a guessed or identity-mismatched accessible option',async()=>{
 const page=await accessibleFixture();try{expect((await new GenericHtmlAdapter().prepareFields(page,[accessibleField('id:country-ca','United States')]))[0].outcome).toBe('FAILED');expect(await page.locator('[aria-selected=true]').count()).toBe(0);}finally{await page.close();}
});
it('retains a specific read-only blocker when required options cannot be identified',async()=>{
 const page=await browser.newPage();try{await page.setContent('<form><label for=opaque>Employment preference *</label><input id=opaque role=combobox aria-expanded=false></form>');await expect(new GenericHtmlAdapter().collectObservation(page)).rejects.toMatchObject({inspection:{complete:false,issues:[{cause:'OPTIONS_UNAVAILABLE',label:'Employment preference'}]}});}finally{await page.close();}
});

it('keeps a telephone input distinct from its adjacent country-dialing list',async()=>{
 const page=await browser.newPage();try{
 await page.setContent('<form><label for="phone">Phone</label><div class="application-field"><input id="phone" type="tel" required><div role="listbox" hidden><div role="option">United States +1</div></div></div></form>');
 const adapter=new GenericHtmlAdapter();const observation=await adapter.collectObservation(page);expect(observation.questions[0].fieldEvidence?.interactionKind).toBe('PLAIN');
 const results=await adapter.prepareFields(page,[{id:215,externalId:'id:phone',canonicalKey:'phone',answerType:'TEXT',textValue:'+1 202 555 0100',booleanValue:null,numberValue:null,source:'PREPARATION_APPROVAL',sourceRecordId:215,sourceVerifiedAt:'2026-12-04T00:00:00Z'}]);
 expect(results[0].outcome).toBe('PREPARED');expect(await page.locator('#phone').inputValue()).toBe('+1 202 555 0100');
 }finally{await page.close();}
});

it('uses the existing accessible selection path for an approved age answer without exposing DOB or submitting',async()=>{
 const page=await accessibleFixture();try{
  await page.locator('label[for=country]').evaluate(e=>{e.textContent='Are you 18 years of age or older?';});
  await page.locator('#country-us').evaluate(e=>{e.textContent='Yes';(e as HTMLElement).dataset.value='Yes';});await page.locator('#country-ca').evaluate(e=>{e.textContent='No';(e as HTMLElement).dataset.value='No';});
  const adapter=new GenericHtmlAdapter();const before=await adapter.collectObservation(page);expect(before.questions.find(q=>q.externalQuestionId==='id:country')?.options.map(o=>o.label)).toEqual(['Yes','No']);expect(await page.locator('[aria-selected=true]').count()).toBe(0);
  const approved={...accessibleField('id:country-us','Yes'),canonicalKey:'age_at_least_18'};const result=await adapter.prepareFields(page,[approved]);expect(result[0].outcome).toBe('PREPARED');expect(await page.locator('#country-us').getAttribute('aria-selected')).toBe('true');expect(await page.content()).not.toContain('2000-02-29');expect(await page.evaluate(()=>(window as unknown as {submissions:number}).submissions)).toBe(0);
 }finally{await page.close();}
});

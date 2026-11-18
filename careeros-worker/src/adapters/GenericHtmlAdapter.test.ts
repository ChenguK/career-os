import { chromium, type Browser } from "playwright";
import { afterAll, beforeAll, expect, it } from "vitest";
import { GenericHtmlAdapter } from "./GenericHtmlAdapter.js";

let browser: Browser;
beforeAll(async () => { browser = await chromium.launch(); });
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
  await expect(new GenericHtmlAdapter().collectObservation(page)).rejects.toThrow("CUSTOM_VALIDATION_UNSUPPORTED");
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

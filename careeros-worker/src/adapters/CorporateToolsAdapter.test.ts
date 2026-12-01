import {chromium,type Browser,type Page} from "playwright";
import {beforeAll,afterAll,expect,it} from "vitest";
import {CorporateToolsAdapter} from "./CorporateToolsAdapter.js";
let browser:Browser;
beforeAll(async()=>{browser=await chromium.launch();});afterAll(async()=>{await browser.close();});
const url="https://www.corporatetools.com/jobs/apply/?id=11111111-2222-3333-4444-555555555555";
const schema = () => ({initialPublishingId:'11111111-2222-3333-4444-555555555555',canTestForm:false,
  skipCaptchaVerification:false,recaptchaSiteKey:'sanitized-public-key',states:[],positions:[],
  template:{id:'default',formType:'single',steps:[{id:'contact',isSystem:false,items:[
    {id:'first_name',kind:'field',type:'short_text',fieldKey:'first_name',required:true},
    {id:'extra',kind:'field',type:'long_text',fieldKey:'questions',required:false},
    {id:'cover_letter',kind:'field',type:'system_file',fieldKey:'cover_letter',required:true}]}]}});
type Config=ReturnType<typeof schema>;
async function fixture(change?:(config:Config)=>void):Promise<Page>{
  const page=await browser.newPage();const config=schema();change?.(config);
  await page.route('**/application-config?**',route=>route.fulfill({json:config}));
  await page.route(url,route=>route.fulfill({contentType:'text/html',body:`
    <form role="search" method="get"><input id="search" required></form>
    <div class="jobs-application-app" data-bootstrap='{"restRoot":"https://www.corporatetools.com/wp-json/frontend-toolbox-plugin/jobs/v1","nonce":"fixture","template":""}'></div>
    <script>setTimeout(async()=>{await fetch('/wp-json/frontend-toolbox-plugin/jobs/v1/application-config?publishing_id=11111111-2222-3333-4444-555555555555').then(r=>r.json());document.body.insertAdjacentHTML('beforeend',\`<form novalidate method="post" enctype="multipart/form-data">
    <label for="jobs-app-field-first_name">Applicant name</label><input id="jobs-app-field-first_name">
    <label for="jobs-app-field-extra">Optional detail</label><textarea id="jobs-app-field-extra"></textarea>
    <div class="jobs-application-form__field"><label for="jobs-app-field-cover_letter">Cover letter</label><input id="jobs-app-field-cover_letter" type="file" accept="application/pdf,.pdf"></div>
    <div class="jobs-application-form__captcha"></div><button type="submit" class="jobs-application-form__submit">Finalize</button></form>\`);},100)</script>`}));
  await new CorporateToolsAdapter().beforeObservationNavigation(page);
  await page.goto(url);return page;
}
const coverLetter={name:"approved-cover-letter.pdf",mimeType:"application/pdf",buffer:Buffer.alloc(19370,1)};
it("owns Corporate Tools native upload evidence and verifies exact browser-local attachment",async()=>{
  const page=await fixture();const a=new CorporateToolsAdapter();await a.openApplicationForm(page);
  expect(a.capabilities.singleFileUpload).toBe(a);
  const attempt=await a.prepareSingleFile(page,"id:jobs-app-field-cover_letter",coverLetter);
  expect(attempt.result).toMatchObject({status:"INTERACTION_COMPLETED_PENDING_PROVIDER_VERIFICATION",interactionAttempted:true});
  expect(attempt.result.safeMessage).toContain("transfer is deferred until submission");
  expect(attempt.diagnostic).toMatchObject({outcome:"PROVIDER_ACCEPTED",network:[],uploadTargetPresent:true,
    directTransferAttempted:false,directTransferSucceeded:false,fileAssociationRecognized:true,
    targetFieldCorrelated:true,fileValueAttached:true,providerErrorsPresent:false,
    widget:{candidateCount:1,enabled:true,attachmentPresent:true,successState:true,errorState:false}});
  expect(await page.locator('#jobs-app-field-cover_letter').evaluate((e:HTMLInputElement)=>({name:e.files?.[0]?.name,size:e.files?.[0]?.size,type:e.files?.[0]?.type})))
    .toEqual({name:coverLetter.name,size:coverLetter.buffer.length,type:coverLetter.mimeType});await page.close();
});
it("rejects a Corporate Tools file interaction whose exact file value is cleared",async()=>{
  const page=await fixture();const a=new CorporateToolsAdapter();await a.openApplicationForm(page);
  await page.locator('#jobs-app-field-cover_letter').evaluate((e:HTMLInputElement)=>e.addEventListener('change',()=>{e.value='';}));
  const attempt=await a.prepareSingleFile(page,"id:jobs-app-field-cover_letter",coverLetter);
  expect(attempt.diagnostic).toMatchObject({outcome:"PROVIDER_REJECTED",fileValueAttached:false,
    fileAssociationRecognized:false,directTransferAttempted:false,widget:{candidateCount:1,errorState:true,successState:false}});
  await page.close();
});
it.each([
  ["filename","different.pdf",coverLetter.buffer.length,coverLetter.mimeType],
  ["size",coverLetter.name,7,coverLetter.mimeType],
  ["MIME",coverLetter.name,coverLetter.buffer.length,"text/plain"],
] as const)("rejects Corporate Tools %s mismatch",async(_case,name,size,type)=>{
  const page=await fixture();const a=new CorporateToolsAdapter();await a.openApplicationForm(page);
  await page.locator('#jobs-app-field-cover_letter').evaluate((e:HTMLInputElement,replacement)=>e.addEventListener('change',()=>{
    const transfer=new DataTransfer();transfer.items.add(new File([new Uint8Array(replacement.size)],replacement.name,{type:replacement.type}));
    e.files=transfer.files;
  }),{name,size,type});
  const attempt=await a.prepareSingleFile(page,"id:jobs-app-field-cover_letter",coverLetter);
  expect(attempt.diagnostic).toMatchObject({outcome:"PROVIDER_REJECTED",fileValueAttached:false,
    fileAssociationRecognized:false,widget:{errorState:true,successState:false}});await page.close();
});
it("rejects multiple retained files and does not loosen the authorized field identity",async()=>{
  const page=await fixture();const a=new CorporateToolsAdapter();await a.openApplicationForm(page);
  await page.locator('#jobs-app-field-cover_letter').evaluate((e:HTMLInputElement)=>{e.multiple=true;e.addEventListener('change',()=>{
    const transfer=new DataTransfer();transfer.items.add(new File(['a'],'approved-cover-letter.pdf',{type:'application/pdf'}));
    transfer.items.add(new File(['b'],'other.pdf',{type:'application/pdf'}));e.files=transfer.files;
  });});
  const multiple=await a.prepareSingleFile(page,"id:jobs-app-field-cover_letter",coverLetter);
  expect(multiple.diagnostic.outcome).toBe("PROVIDER_REJECTED");
  const wrongField=await a.prepareSingleFile(page,"id:jobs-app-field-resume",coverLetter);
  expect(wrongField.result).toMatchObject({status:"FAILED_MISSING",interactionAttempted:false});await page.close();
});
it("rejects explicit field errors after Corporate Tools file selection",async()=>{
  const page=await fixture();const a=new CorporateToolsAdapter();await a.openApplicationForm(page);
  await page.locator('#jobs-app-field-cover_letter').evaluate((e:HTMLInputElement)=>e.addEventListener('change',()=>
    e.parentElement?.insertAdjacentHTML('beforeend','<div role="alert">File rejected</div>')));
  const attempt=await a.prepareSingleFile(page,"id:jobs-app-field-cover_letter",coverLetter);
  expect(attempt.diagnostic).toMatchObject({outcome:"PROVIDER_REJECTED",providerErrorsPresent:true,
    fileValueAttached:true,widget:{errorState:true,successState:false}});await page.close();
});
it("fails closed when the exact Corporate Tools file control is replaced or ambiguous",async()=>{
  const page=await fixture();const a=new CorporateToolsAdapter();await a.openApplicationForm(page);
  await page.locator('#jobs-app-field-cover_letter').evaluate((e:HTMLInputElement)=>e.addEventListener('change',()=>e.replaceWith(e.cloneNode(true))));
  const replaced=await a.prepareSingleFile(page,"id:jobs-app-field-cover_letter",coverLetter);
  expect(replaced.diagnostic).toMatchObject({outcome:"PROVIDER_STATE_INDETERMINATE",fileValueAttached:false,
    targetFieldCorrelated:false,directTransferAttempted:false});
  await page.locator('#jobs-app-field-cover_letter').evaluate(e=>e.after(e.cloneNode(true)));
  const ambiguous=await a.prepareSingleFile(page,"id:jobs-app-field-cover_letter",coverLetter);
  expect(ambiguous.result).toMatchObject({status:"FAILED_AMBIGUOUS",interactionAttempted:false});
  expect(ambiguous.diagnostic.widget.candidateCount).toBe(2);await page.close();
});
it("identifies only the exact official requisition destination",()=>{const adapter=new CorporateToolsAdapter();expect(adapter.canHandle(new URL(url))).toBe(true);expect(adapter.canHandle(new URL("https://www.corporatetools.com/jobs/"))).toBe(false);expect(adapter.canHandle(new URL(url.replace("www.corporatetools.com","attacker.example")))).toBe(false);});
it("ignores earlier search and consumes explicit JavaScript requiredness",async()=>{const page=await fixture();const o=await new CorporateToolsAdapter().collectObservation(page);expect(o.questions.map(q=>q.externalQuestionId)).toEqual(["id:jobs-app-field-first_name","id:jobs-app-field-extra"]);expect(o.questions.map(q=>q.required)).toEqual([true,false]);expect(o.materialRequirements[0].acceptTypes).toBe("application/pdf,.pdf");expect(o.materialRequirements[0].materialType).toBe("COVER_LETTER");expect(o.customContract?.controls.find(c=>c.externalId==='id:jobs-app-field-cover_letter')?.maxFileSize).toBe(5242880);await page.close();});
it("missing requiredness fails closed without devtools metadata",async()=>{const page=await fixture(c=>{delete (c.template.steps[0].items[1] as {required?:boolean}).required;});await expect(new CorporateToolsAdapter().collectObservation(page)).rejects.toThrow("CUSTOM_REQUIREDNESS_UNRESOLVED");await page.close();});
it.each(['malformed','conditional'])("%s requiredness fails closed",async mode=>{const page=await fixture(c=>{Object.assign(c.template.steps[0].items[1],mode==='malformed'?{required:'false'}:{condition:{field:'unknown'}});});await expect(new CorporateToolsAdapter().collectObservation(page)).rejects.toThrow("CUSTOM_REQUIREDNESS_UNRESOLVED");await page.close();});
it("conflicting exact DOM requiredness fails closed",async()=>{const page=await fixture();const a=new CorporateToolsAdapter();await a.openApplicationForm(page);await page.locator('#jobs-app-field-extra').evaluate(e=>e.setAttribute('aria-required','true'));await expect(a.collectObservation(page)).rejects.toThrow('CUSTOM_REQUIREDNESS_UNRESOLVED');await page.close();});
it("duplicate schema identity fails closed",async()=>{const page=await fixture(c=>c.template.steps[0].items.push({...c.template.steps[0].items[0]}));await expect(new CorporateToolsAdapter().collectObservation(page)).rejects.toThrow('CUSTOM_FIELD_IDENTITY_AMBIGUOUS');await page.close();});
it("rerender preserves exact identity",async()=>{const page=await fixture();const a=new CorporateToolsAdapter();await a.openApplicationForm(page);await page.locator('#jobs-app-field-extra').evaluate(e=>e.replaceWith(e.cloneNode(true)));expect((await a.collectObservation(page)).questions[1].externalQuestionId).toBe('id:jobs-app-field-extra');await page.close();});
it.each(['missing','ambiguous'])("%s finalization fails closed",async mode=>{const page=await fixture();const a=new CorporateToolsAdapter();await a.openApplicationForm(page);await page.locator('button[type=submit]').evaluate((e,mode)=>mode==='missing'?e.remove():e.after(e.cloneNode(true)),mode);await expect(a.collectObservation(page)).rejects.toThrow('APPLICATION_FORM_AMBIGUOUS');await page.close();});
it("challenge presence is observed without interaction",async()=>{const page=await fixture();const o=await new CorporateToolsAdapter().collectObservation(page);expect(o.customContract?.challengePresent).toBe(true);expect(o.customContract?.finalizationIdentity).toBe('corporate-tools:application-submit');await page.close();});
it("wrong file constraints fail closed",async()=>{const page=await fixture();const a=new CorporateToolsAdapter();await a.openApplicationForm(page);await page.locator('input[type=file]').evaluate(e=>e.setAttribute('accept','.docx'));await expect(a.collectObservation(page)).rejects.toThrow('CUSTOM_VALIDATION_UNSUPPORTED');await page.close();});
it("ambiguous application candidates fail",async()=>{const page=await fixture();const adapter=new CorporateToolsAdapter();await adapter.openApplicationForm(page);await page.evaluate(()=>document.body.insertAdjacentHTML("beforeend",'<form><input id="jobs-app-field-other"></form>'));await expect(adapter.collectObservation(page)).rejects.toThrow("APPLICATION_FORM_AMBIGUOUS");await page.close();});
it("missing stable identity fails rather than skipping the control",async()=>{const page=await fixture();const adapter=new CorporateToolsAdapter();await adapter.openApplicationForm(page);await page.evaluate(()=>document.querySelector("#jobs-app-field-extra")!.removeAttribute("id"));await expect(adapter.collectObservation(page)).rejects.toThrow("CUSTOM_FIELD_IDENTITY_MISSING");await page.close();});
it("positional project instance controls fail closed",async()=>{const page=await fixture();const adapter=new CorporateToolsAdapter();await adapter.openApplicationForm(page);await page.evaluate(()=>document.querySelector("#jobs-app-field-extra")!.parentElement!.classList.add("jobs-application-form__project"));await expect(adapter.collectObservation(page)).rejects.toThrow("CUSTOM_FIELD_IDENTITY_MISSING");await page.close();});
it.each(['valid','duplicate','mismatch'])("native schema choices: %s",async mode=>{
  const page=await fixture(c=>Object.assign(c.template.steps[0].items[1],{type:'single_choice',options:['Yes','No']}));
  const a=new CorporateToolsAdapter();await a.openApplicationForm(page);
  await page.locator('#jobs-app-field-extra').evaluate((e,mode)=>{
    const select=document.createElement('select');select.id=e.id;
    select.innerHTML=mode==='duplicate'?'<option value="">Choose</option><option value="Yes">A</option><option value="Yes">B</option>':
      mode==='mismatch'?'<option value="">Choose</option><option value="Yes">A</option><option value="Other">B</option>':
      '<option value="">Choose</option><option value="Yes">A</option><option value="No">B</option>';e.replaceWith(select);
  },mode);
  if(mode==='valid'){const o=await a.collectObservation(page);expect(o.questions[1].options.map(x=>[x.externalOptionId,x.value]))
    .toEqual([['id:jobs-app-field-extra:value:Yes','Yes'],['id:jobs-app-field-extra:value:No','No']]);}
  else await expect(a.collectObservation(page)).rejects.toThrow('CUSTOM_OPTION_IDENTITY_AMBIGUOUS');
  await page.close();
});
it("optional empty project section retains exact schema ownership without invented child identity",async()=>{
  const page=await fixture(c=>c.template.steps[0].items.push({id:'projects',kind:'field',type:'system_projects',fieldKey:'projects',required:false}));
  const a=new CorporateToolsAdapter();await a.openApplicationForm(page);
  await page.locator('form:not([role=search])').evaluate(e=>e.insertAdjacentHTML('beforeend','<button type="button" class="jobs-application-form__add-project">Add</button>'));
  expect((await a.collectObservation(page)).customContract?.groups).toEqual([{externalGroupId:'schema:projects',childExternalIds:[],repeatable:true}]);
  await page.close();
});
it("attests the class-only project action from authoritative schema without clicking it",async()=>{
  const page=await fixture(c=>c.template.steps[0].items.push({id:'projects',kind:'field',type:'system_projects',fieldKey:'projects',required:false}));
  const a=new CorporateToolsAdapter();await a.openApplicationForm(page);await page.locator('form:not([role=search])').evaluate(e=>e.insertAdjacentHTML('beforeend','<button type="button" class="jobs-application-form__add-project">Add Project</button>'));
  const candidates=await a.structuralDiscoveryCandidates(page,'corporate-tools:application:11111111-2222-3333-4444-555555555555');
  expect(candidates).toHaveLength(1);expect(candidates[0]).toMatchObject({externalGroupId:'schema:projects',createControlExternalId:'schema:projects:create',selector:'.jobs-application-form__add-project',automationDisposition:'HUMAN_PROVIDER_INPUT_REQUIRED',automationDispositionReason:'PROVIDER_REPEATABLE_INSTANCE_IDENTITY_POSITIONAL',attestation:{adapterIdentity:'CORPORATE_TOOLS',expectedAccessibleName:'Add Project',domSignature:'BUTTON|button|jobs-application-form__add-project|Add Project|||'}});
  expect(await page.locator('.jobs-application-form__project').count()).toBe(0);await page.close();
});
it("challenge-owned token control is not an applicant question and never read",async()=>{
  const page=await fixture();const a=new CorporateToolsAdapter();await a.openApplicationForm(page);
  await page.locator('.jobs-application-form__captcha').evaluate(e=>e.insertAdjacentHTML('beforeend','<iframe title="Verification challenge" srcdoc="Challenge"></iframe><textarea name="g-recaptcha-response"></textarea>'));
  expect((await a.collectObservation(page)).questions).toHaveLength(2);await page.close();
});
it("reports only exact provider-owned challenge state",async()=>{
  const page=await fixture();const a=new CorporateToolsAdapter();
  await page.locator('.jobs-application-form__captcha').evaluate(e=>e.insertAdjacentHTML('beforeend','<iframe title="Verification challenge" srcdoc="Challenge"></iframe><textarea name="g-recaptcha-response"></textarea>'));
  expect(await a.inspectHumanChallenge(page)).toBe('HUMAN_CHALLENGE_PRESENT');
  await page.locator('textarea[name="g-recaptcha-response"]').fill('verified-token');
  expect(await a.inspectHumanChallenge(page)).toBe('HUMAN_CHALLENGE_CLEARED');await page.close();
});
it("missing original response is unsupported, never refetched",async()=>{
  const page=await browser.newPage();await page.route(url,r=>r.fulfill({contentType:'text/html',body:'<div class="jobs-application-app" data-bootstrap=\'{"restRoot":"https://www.corporatetools.com/wp-json/frontend-toolbox-plugin/jobs/v1","nonce":"fixture","template":""}\'></div><form><input id="jobs-app-field-a"></form>'}));
  await page.goto(url);await expect(new CorporateToolsAdapter().collectObservation(page)).rejects.toThrow('CUSTOM_VALIDATION_UNSUPPORTED');await page.close();
});
it("complete production-shaped single-page matrix binds all 16 controls to validator schema",async()=>{
  const fields=[
    ['first_name','short_text',true],['last_name','short_text',true],['email','short_text',true],['phone','short_text',true],
    ['city-schema-key','short_text',true],['state','system_state',true],['publishing_id','system_position',true],
    ['why_want_to_work_here','long_text',false],['principles-schema-key','long_text',true],['how_hear_about_us','single_choice',false],
    ['cover_letter','system_file',true],['link_github','link',false],['link_codepen','link',false],['link_linkedin','link',false],
    ['capable_of_job','single_choice',true],['work_schedule','single_choice',true],['projects','system_projects',false],
  ].map(([id,type,required])=>({id:String(id),type:String(type),required,kind:'field',fieldKey:String(id),options:['Yes','No']}));
  const config={...schema(),states:[{value:'ST',label:'Sanitized state'}],positions:[{id:'position-id',title:'Sanitized position'}],
    template:{id:'default',formType:'single',steps:[{id:'step',isSystem:false,items:fields}]}};
  const html=fields.map(f=>{
    const id=`jobs-app-field-${f.id}`;
    if(f.type==='system_projects')return '<button type="button" class="jobs-application-form__add-project">Add</button>';
    const values=f.type==='system_state'?['ST']:f.type==='system_position'?['position-id']:f.options;
    const control=f.type==='long_text'?`<textarea id="${id}"></textarea>`:
      ['single_choice','system_state','system_position'].includes(f.type)?`<select id="${id}"><option value="">Choose</option>${values.map(v=>`<option value="${v}">${v}</option>`).join('')}</select>`:
      `<input id="${id}" type="${f.type==='system_file'?'file':f.type==='link'?'url':'text'}" ${f.type==='system_file'?'accept="application/pdf,.pdf"':''}>`;
    return `<div class="jobs-application-form__field"><label for="${id}">Sanitized ${f.id}</label>${control}</div>`;
  }).join('');
  const page=await browser.newPage();const a=new CorporateToolsAdapter();await a.beforeObservationNavigation(page);
  await page.route('**/application-config?**',r=>r.fulfill({json:config}));
  await page.route(url,r=>r.fulfill({contentType:'text/html',body:`<form role="search"><input></form><div class="jobs-application-app" data-bootstrap='{"restRoot":"https://www.corporatetools.com/wp-json/frontend-toolbox-plugin/jobs/v1","nonce":"fixture","template":""}'></div><script>fetch('/wp-json/frontend-toolbox-plugin/jobs/v1/application-config?publishing_id=11111111-2222-3333-4444-555555555555').then(r=>r.json()).then(()=>document.body.insertAdjacentHTML('beforeend',${JSON.stringify(`<form novalidate>${html}<div class="jobs-application-form__captcha"><textarea name="g-recaptcha-response"></textarea></div><button type="submit" class="jobs-application-form__submit">Finalize</button></form>`)}))</script>`}));
  await page.goto(url);const o=await a.collectObservation(page);
  expect(o.questions).toHaveLength(15);expect(o.materialRequirements).toHaveLength(1);
  expect(o.customContract?.controls.filter(c=>c.requiredness==='REQUIRED')).toHaveLength(11);
  expect(o.customContract?.controls.filter(c=>c.requiredness==='OPTIONAL')).toHaveLength(5);
  expect(o.questions.filter(q=>q.answerType==='SINGLE_SELECT')).toHaveLength(5);
  expect(o.customContract?.groups[0].childExternalIds).toEqual([]);await page.close();
});

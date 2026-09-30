import {afterAll,beforeAll,expect,it} from "vitest";
import {chromium,type Browser} from "playwright";
import {classifyRepeatableGroupAutomation,discoverRepeatableGroup,revealApplicationDisclosures,revealRequiredRepeatableGroups} from "./ProgressiveFormDiscovery.js";
import {GenericHtmlAdapter} from "./adapters/GenericHtmlAdapter.js";

let browser:Browser;
beforeAll(async()=>{browser=await chromium.launch();});
afterAll(async()=>{await browser.close();});
async function fixture(body:string,script=""){
  const page=await browser.newPage();await page.setContent(`<form>${body}</form><script>${script}</script>`);return page;
}

it("fails closed to human provider input unless automation safety is explicit",()=>{
  const base={externalGroupId:'provider:projects',selector:'#add',required:false,createControlExternalId:'add',instanceSelector:'.project',minimumInstances:0,maximumInstances:null};
  expect(classifyRepeatableGroupAutomation(base)).toBe('HUMAN_PROVIDER_INPUT_REQUIRED');
  expect(classifyRepeatableGroupAutomation({...base,automationDisposition:'AUTOMATION_SAFE'})).toBe('AUTOMATION_SAFE');
});

it("discovers initial and collapsed required fields through the canonical observation",async()=>{
  const page=await fixture('<label for="visible">Visible</label><input id="visible" required><button id="more" type="button" aria-expanded="false" aria-controls="drawer">More questions</button><section id="drawer" hidden><label for="hidden">Hidden</label><input id="hidden" required></section>',
    `more.onclick=()=>{more.setAttribute('aria-expanded','true');drawer.hidden=false}`);
  const observed=await new GenericHtmlAdapter().collectObservation(page);
  expect(observed.questions.map(q=>q.externalQuestionId)).toEqual(["id:visible","id:hidden"]);
  expect(observed.questions.every(q=>q.required)).toBe(true);await page.close();
});

it("discovers a required field inserted only after expansion",async()=>{
  const page=await fixture('<button id="more" type="button" aria-expanded="false" aria-controls="drawer">More questions</button><section id="drawer" hidden></section>',
    `more.onclick=()=>{more.setAttribute('aria-expanded','true');drawer.hidden=false;drawer.innerHTML='<label for="late">Late</label><input id="late" required>'}`);
  expect((await new GenericHtmlAdapter().collectObservation(page)).questions[0]?.externalQuestionId).toBe("id:late");await page.close();
});

it("opens nested disclosures and ignores an already-expanded disclosure",async()=>{
  const page=await fixture('<button id="outer" type="button" aria-expanded="false" aria-controls="one">Outer</button><section id="one" hidden><button id="inner" type="button" aria-expanded="false" aria-controls="two">Inner</button><section id="two" hidden><label for="deep">Deep</label><input id="deep"></section></section><button id="open" type="button" aria-expanded="true" aria-controls="existing">Open</button><section id="existing"></section>',
    `outer.onclick=()=>{outer.setAttribute('aria-expanded','true');one.hidden=false};inner.onclick=()=>{inner.setAttribute('aria-expanded','true');two.hidden=false}`);
  const result=await revealApplicationDisclosures(page,page.locator("form"));
  expect(result.opened).toBe(2);expect(result.openedIds).toHaveLength(2);await page.close();
});
it("opens a native details disclosure",async()=>{
  const page=await fixture('<details id="drawer"><summary id="summary">Additional questions</summary><label for="inside">Inside</label><input id="inside" required></details>');
  expect((await revealApplicationDisclosures(page,page.locator("form"))).opened).toBe(1);
  expect(await page.locator("#drawer").getAttribute("open")).not.toBeNull();await page.close();
});
it("opens a required dynamically inserted repeatable group with stable child identity",async()=>{
  const page=await fixture('<button id="add" type="button">Add item</button>',`add.onclick=()=>add.insertAdjacentHTML('beforebegin','<label for="project-a-name">Name</label><input id="project-a-name" required>')`);
  const result=await revealRequiredRepeatableGroups(page,page.locator("form"),[{externalGroupId:"provider:projects",selector:"#add",required:true}]);
  expect(result.openedIds).toEqual(["provider:projects"]);expect(await page.locator("#project-a-name").count()).toBe(1);await page.close();
});
it("does not instantiate an optional repeatable group",async()=>{
  const page=await fixture('<button id="add" type="button">Add item</button>',`add.onclick=()=>document.body.dataset.clicked='yes'`);
  expect(await revealRequiredRepeatableGroups(page,page.locator("form"),[{externalGroupId:"provider:projects",selector:"#add",required:false}])).toMatchObject({opened:0});
  expect(await page.locator("body").getAttribute("data-clicked")).toBeNull();await page.close();
});
it("supports nested disclosure then required repeatable creation",async()=>{
  const page=await fixture('<button id="drawer-button" type="button" aria-expanded="false" aria-controls="drawer">Open</button><section id="drawer" hidden><button id="add" type="button">Add item</button></section>',`const drawerButton=document.querySelector('#drawer-button');drawerButton.onclick=()=>{drawerButton.setAttribute('aria-expanded','true');drawer.hidden=false};add.onclick=()=>add.insertAdjacentHTML('beforebegin','<input id="nested-project-name" required>')`);
  await revealApplicationDisclosures(page,page.locator("form"));
  const result=await revealRequiredRepeatableGroups(page,page.locator("form"),[{externalGroupId:"provider:projects",selector:"#add",required:true}]);
  expect(result.opened).toBe(1);expect(await page.locator("#nested-project-name").count()).toBe(1);await page.close();
});

it("discovers and verifies reversal of one authorized stable repeatable instance",async()=>{
  const page=await fixture(`<button type="button" id="create-project">Add item</button><div id="items"></div>`,`createProject=document.querySelector('#create-project');createProject.addEventListener('click',()=>{document.querySelector('#items').insertAdjacentHTML('beforeend','<section class="instance" id="provider-project-a"><input id="provider-project-a-title"><button type="button" id="remove-provider-project-a" class="remove">Remove item</button></section>')});document.addEventListener('click',event=>{if(event.target.matches('.remove'))event.target.closest('.instance').remove()})`);
  const evidence=await discoverRepeatableGroup(page,page.locator('form'),{externalGroupId:'provider:projects',selector:'#create-project',required:false,createControlExternalId:'create-project',instanceSelector:'.instance',removeControlSelector:'.remove',minimumInstances:0,maximumInstances:null},{authorizedGroupIds:['provider:projects'],maximumStructuralInstantiations:1,answerMutationAuthorized:false,materialAccessAuthorized:false,captchaAuthorized:false,authenticationChangeAuthorized:false,submissionAuthorized:false});
  expect(evidence).toMatchObject({createdInstanceIdentity:'provider-project-a',childExternalIds:['provider-project-a-title'],revertedAndVerified:true,structuralMutationRetained:false});
});

it("records a retained blank structural mutation when no safe reversal contract exists",async()=>{
  const page=await fixture(`<button type="button" id="create-employment">Add item</button><div id="items"></div>`,`document.querySelector('#create-employment').addEventListener('click',()=>document.querySelector('#items').insertAdjacentHTML('beforeend','<section class="instance" data-instance-id="provider-employment-a"><input name="provider-employment-a-company"></section>'))`);
  const evidence=await discoverRepeatableGroup(page,page.locator('form'),{externalGroupId:'provider:employment',selector:'#create-employment',required:true,createControlExternalId:'create-employment',instanceSelector:'.instance',minimumInstances:1,maximumInstances:4},{authorizedGroupIds:['provider:employment'],maximumStructuralInstantiations:1,answerMutationAuthorized:false,materialAccessAuthorized:false,captchaAuthorized:false,authenticationChangeAuthorized:false,submissionAuthorized:false});
  expect(evidence).toMatchObject({reversible:false,revertedAndVerified:false,structuralMutationRetained:true});
});

it("fails closed for unstable child identity",async()=>{
  const page=await fixture(`<button type="button" id="create-reference">Add item</button><div id="items"></div>`,`document.querySelector('#create-reference').addEventListener('click',()=>document.querySelector('#items').insertAdjacentHTML('beforeend','<section class="instance" id="provider-reference-a"><input name="references[0]"></section>'))`);
  await expect(discoverRepeatableGroup(page,page.locator('form'),{externalGroupId:'provider:references',selector:'#create-reference',required:false,createControlExternalId:'create-reference',instanceSelector:'.instance',minimumInstances:0,maximumInstances:null},{authorizedGroupIds:['provider:references'],maximumStructuralInstantiations:1,answerMutationAuthorized:false,materialAccessAuthorized:false,captchaAuthorized:false,authenticationChangeAuthorized:false,submissionAuthorized:false})).rejects.toThrow('REPEATABLE_GROUP_CHILD_IDENTITY_UNSTABLE');
});

it("rejects the observed Corporate Tools class-only create control before interaction",async()=>{
  const page=await fixture(`<button type="button" class="jobs-application-form__add-project">Add Project</button><div id="projects"></div>`,`document.querySelector('.jobs-application-form__add-project').addEventListener('click',()=>document.body.dataset.clicked='yes')`);
  await expect(discoverRepeatableGroup(page,page.locator('form'),{externalGroupId:'schema:projects',selector:'.jobs-application-form__add-project',required:false,createControlExternalId:'schema:projects:create',instanceSelector:'.jobs-application-form__project',minimumInstances:0,maximumInstances:null},{authorizedGroupIds:['schema:projects'],maximumStructuralInstantiations:1,answerMutationAuthorized:false,materialAccessAuthorized:false,captchaAuthorized:false,authenticationChangeAuthorized:false,submissionAuthorized:false})).rejects.toThrow('REPEATABLE_GROUP_CONTROL_UNSAFE');
  expect(await page.locator('body').getAttribute('data-clicked')).toBeNull();await page.close();
});

it("accepts a class-only control only with exact adapter attestation and attributable effect",async()=>{
  const page=await fixture(`<section id="projects"><button type="button" class="provider-add-project">Add Project</button><div id="items"></div></section>`,`document.querySelector('.provider-add-project').addEventListener('click',()=>document.querySelector('#items').insertAdjacentHTML('beforeend','<section class="provider-project" data-instance-id="provider-project-a"><input id="provider-project-a-title"></section>'))`);
  const candidate={externalGroupId:'schema:projects',selector:'.provider-add-project',required:false,createControlExternalId:'schema:projects:create',instanceSelector:'.provider-project',minimumInstances:0,maximumInstances:null,
    attestation:{adapterIdentity:'FIXTURE',adapterVersion:'v1',authorizedFormExternalId:'form-1',externalGroupId:'schema:projects',semanticActionIdentity:'schema:projects:create',candidateSelector:'.provider-add-project',expectedTagName:'BUTTON' as const,expectedType:'button' as const,expectedClassTokens:['provider-add-project'],expectedAccessibleName:'Add Project',correlatedSectionSelector:'#projects',domSignature:'BUTTON|button|provider-add-project|Add Project|||',expectedInstanceSelector:'.provider-project'}};
  expect(await discoverRepeatableGroup(page,page.locator('form'),candidate,{authorizedGroupIds:['schema:projects'],maximumStructuralInstantiations:1,answerMutationAuthorized:false,materialAccessAuthorized:false,captchaAuthorized:false,authenticationChangeAuthorized:false,submissionAuthorized:false})).toMatchObject({createdInstanceIdentity:'provider-project-a',childExternalIds:['provider-project-a-title'],structuralMutationRetained:true});await page.close();
});
it("accepts a provider-derived composite instance identity when the container has no identity",async()=>{
  const page=await fixture(`<button type="button" id="create-project">Add item</button><div id="items"></div>`,`document.querySelector('#create-project').addEventListener('click',()=>document.querySelector('#items').insertAdjacentHTML('beforeend','<section class="provider-project"><input id="provider-project-alpha-title"><input id="provider-project-alpha-url"></section>'))`);
  const evidence=await discoverRepeatableGroup(page,page.locator('form'),{externalGroupId:'projects',selector:'#create-project',required:false,createControlExternalId:'create-project',instanceSelector:'.provider-project',minimumInstances:0,maximumInstances:null,compositeInstanceAttestation:{adapterIdentity:'FIXTURE',adapterVersion:'v1',providerNamespace:'fixture',externalGroupId:'projects',childIdentityPattern:'^provider-project-(?<instance>[a-z][a-z0-9-]+)-(?<field>title|url)$',requiredFieldKeys:['title','url']}},{authorizedGroupIds:['projects'],maximumStructuralInstantiations:1,answerMutationAuthorized:false,materialAccessAuthorized:false,captchaAuthorized:false,authenticationChangeAuthorized:false,submissionAuthorized:false});
  expect(evidence.createdInstanceIdentity).toBe('fixture:projects:alpha');await page.close();
});
it("attributes a composite instance from inserted provider children rather than creation order",async()=>{
  const page=await fixture(`<button type="button" id="create-project">Add item</button><div id="items"><section class="provider-project"><input id="provider-project-beta-title"><input id="provider-project-beta-url"></section></div>`,`document.querySelector('#create-project').addEventListener('click',()=>document.querySelector('#items').insertAdjacentHTML('afterbegin','<section class="provider-project"><input id="provider-project-alpha-title"><input id="provider-project-alpha-url"></section>'))`);
  const evidence=await discoverRepeatableGroup(page,page.locator('form'),{externalGroupId:'projects',selector:'#create-project',required:false,createControlExternalId:'create-project',instanceSelector:'.provider-project',minimumInstances:0,maximumInstances:null,compositeInstanceAttestation:{adapterIdentity:'FIXTURE',adapterVersion:'v1',providerNamespace:'fixture',externalGroupId:'projects',childIdentityPattern:'^provider-project-(?<instance>[a-z][a-z0-9-]+)-(?<field>title|url)$',requiredFieldKeys:['title','url']}},{authorizedGroupIds:['projects'],maximumStructuralInstantiations:1,answerMutationAuthorized:false,materialAccessAuthorized:false,captchaAuthorized:false,authenticationChangeAuthorized:false,submissionAuthorized:false});
  expect(evidence).toMatchObject({existingInstances:1,createdInstanceIdentity:'fixture:projects:alpha',childExternalIds:['provider-project-alpha-title','provider-project-alpha-url']});await page.close();
});

it.each([
  ['wrong group',{externalGroupId:'schema:employment'}],
  ['changed signature',{domSignature:'BUTTON|button|provider-add-project|Changed|||'}],
  ['adapter disagreement',{semanticActionIdentity:'schema:projects:other'}],
] as const)("rejects attestation: %s",async(_case,change)=>{
  const page=await fixture(`<section id="projects"><button type="button" class="provider-add-project">Add Project</button></section>`);
  const attestation={adapterIdentity:'FIXTURE',adapterVersion:'v1',authorizedFormExternalId:'form-1',externalGroupId:'schema:projects',semanticActionIdentity:'schema:projects:create',candidateSelector:'.provider-add-project',expectedTagName:'BUTTON' as const,expectedType:'button' as const,expectedClassTokens:['provider-add-project'],expectedAccessibleName:'Add Project',correlatedSectionSelector:'#projects',domSignature:'BUTTON|button|provider-add-project|Add Project|||',expectedInstanceSelector:'.provider-project',...change};
  await expect(discoverRepeatableGroup(page,page.locator('form'),{externalGroupId:'schema:projects',selector:'.provider-add-project',required:false,createControlExternalId:'schema:projects:create',instanceSelector:'.provider-project',minimumInstances:0,maximumInstances:null,attestation},{authorizedGroupIds:['schema:projects'],maximumStructuralInstantiations:1,answerMutationAuthorized:false,materialAccessAuthorized:false,captchaAuthorized:false,authenticationChangeAuthorized:false,submissionAuthorized:false})).rejects.toThrow();await page.close();
});

it("rejects multiple attested candidates and never clicks either",async()=>{
  const page=await fixture(`<section id="projects"><button type="button" class="provider-add-project">Add Project</button><button type="button" class="provider-add-project">Add Project</button></section>`,`document.querySelectorAll('button').forEach(b=>b.addEventListener('click',()=>document.body.dataset.clicked='yes'))`);
  const attestation={adapterIdentity:'FIXTURE',adapterVersion:'v1',authorizedFormExternalId:'form-1',externalGroupId:'schema:projects',semanticActionIdentity:'schema:projects:create',candidateSelector:'.provider-add-project',expectedTagName:'BUTTON' as const,expectedType:'button' as const,expectedClassTokens:['provider-add-project'],expectedAccessibleName:'Add Project',correlatedSectionSelector:'#projects',domSignature:'BUTTON|button|provider-add-project|Add Project|||',expectedInstanceSelector:'.provider-project'};
  await expect(discoverRepeatableGroup(page,page.locator('form'),{externalGroupId:'schema:projects',selector:'.provider-add-project',required:false,createControlExternalId:'schema:projects:create',instanceSelector:'.provider-project',minimumInstances:0,maximumInstances:null,attestation},{authorizedGroupIds:['schema:projects'],maximumStructuralInstantiations:1,answerMutationAuthorized:false,materialAccessAuthorized:false,captchaAuthorized:false,authenticationChangeAuthorized:false,submissionAuthorized:false})).rejects.toThrow('REPEATABLE_GROUP_CONTROL_AMBIGUOUS');expect(await page.locator('body').getAttribute('data-clicked')).toBeNull();await page.close();
});

it.each([
  ['missing effect',`document.querySelector('button').addEventListener('click',()=>{})`,'REPEATABLE_GROUP_ACTION_UNATTRIBUTABLE'],
  ['multiple instances',`document.querySelector('button').addEventListener('click',()=>document.querySelector('#items').insertAdjacentHTML('beforeend','<section class="provider-project" id="project-a"><input id="project-a-title"></section><section class="provider-project" id="project-b"><input id="project-b-title"></section>'))`,'REPEATABLE_GROUP_ACTION_UNATTRIBUTABLE'],
  ['unrelated editable mutation',`document.querySelector('button').addEventListener('click',()=>{document.querySelector('#items').insertAdjacentHTML('beforeend','<section class="provider-project" id="project-a"><input id="project-a-title"></section>');document.querySelector('form').insertAdjacentHTML('beforeend','<input id="unrelated">')})`,'REPEATABLE_GROUP_ACTION_UNATTRIBUTABLE'],
] as const)("rejects attested post-click %s",async(_case,script,error)=>{
  const page=await fixture(`<section id="projects"><button type="button" class="provider-add-project">Add Project</button><div id="items"></div></section>`,script);
  const attestation={adapterIdentity:'FIXTURE',adapterVersion:'v1',authorizedFormExternalId:'form-1',externalGroupId:'schema:projects',semanticActionIdentity:'schema:projects:create',candidateSelector:'.provider-add-project',expectedTagName:'BUTTON' as const,expectedType:'button' as const,expectedClassTokens:['provider-add-project'],expectedAccessibleName:'Add Project',correlatedSectionSelector:'#projects',domSignature:'BUTTON|button|provider-add-project|Add Project|||',expectedInstanceSelector:'.provider-project'};
  await expect(discoverRepeatableGroup(page,page.locator('form'),{externalGroupId:'schema:projects',selector:'.provider-add-project',required:false,createControlExternalId:'schema:projects:create',instanceSelector:'.provider-project',minimumInstances:0,maximumInstances:null,attestation},{authorizedGroupIds:['schema:projects'],maximumStructuralInstantiations:1,answerMutationAuthorized:false,materialAccessAuthorized:false,captchaAuthorized:false,authenticationChangeAuthorized:false,submissionAuthorized:false})).rejects.toThrow(error);await page.close();
});

it.each(['Submit application','Upload file','Sign in','Complete CAPTCHA'])('rejects attested dangerous action %s before click',async name=>{
  const page=await fixture(`<section id="projects"><button type="button" class="provider-add-project">${name}</button></section>`,`document.querySelector('button').addEventListener('click',()=>document.body.dataset.clicked='yes')`);
  const attestation={adapterIdentity:'FIXTURE',adapterVersion:'v1',authorizedFormExternalId:'form-1',externalGroupId:'schema:projects',semanticActionIdentity:'schema:projects:create',candidateSelector:'.provider-add-project',expectedTagName:'BUTTON' as const,expectedType:'button' as const,expectedClassTokens:['provider-add-project'],expectedAccessibleName:name,correlatedSectionSelector:'#projects',domSignature:`BUTTON|button|provider-add-project|${name}|||`,expectedInstanceSelector:'.provider-project'};
  await expect(discoverRepeatableGroup(page,page.locator('form'),{externalGroupId:'schema:projects',selector:'.provider-add-project',required:false,createControlExternalId:'schema:projects:create',instanceSelector:'.provider-project',minimumInstances:0,maximumInstances:null,attestation},{authorizedGroupIds:['schema:projects'],maximumStructuralInstantiations:1,answerMutationAuthorized:false,materialAccessAuthorized:false,captchaAuthorized:false,authenticationChangeAuthorized:false,submissionAuthorized:false})).rejects.toThrow('REPEATABLE_GROUP_CONTROL_UNSAFE');expect(await page.locator('body').getAttribute('data-clicked')).toBeNull();await page.close();
});

it.each([
  ['<button id="submit" type="submit" aria-expanded="false" aria-controls="x">Submit application</button>'],
  ['<button id="navigate" type="button" aria-expanded="false" aria-controls="x">Next page</button>'],
  ['<button id="delete" type="button" aria-expanded="false" aria-controls="x">Delete</button>'],
  ['<button type="button">More</button>'],
])("never clicks unsafe or ambiguous controls",async button=>{
  const page=await fixture(`${button}<section id="x" hidden></section>`,`document.querySelector('button').onclick=()=>document.body.dataset.clicked='yes'`);
  expect((await revealApplicationDisclosures(page,page.locator("form"))).opened).toBe(0);
  expect(await page.locator("body").getAttribute("data-clicked")).toBeNull();await page.close();
});

it("does not loop when a disclosure rerenders with the same stable identity",async()=>{
  const page=await fixture('<button id="more" type="button" aria-expanded="false" aria-controls="x">More</button><section id="x" hidden></section>',
    `more.onclick=()=>{const clone=more.cloneNode(true);clone.setAttribute('aria-expanded','true');more.replaceWith(clone);x.hidden=false}`);
  expect((await revealApplicationDisclosures(page,page.locator("form"))).opened).toBe(1);await page.close();
});

it("reports an unapproved required field during final required-state verification",async()=>{
  const page=await fixture('<label for="approved">Approved</label><input id="approved" required value="yes"><button id="more" type="button" aria-expanded="false" aria-controls="x">More</button><section id="x" hidden><label for="missed">Missed</label><input id="missed" required></section>',
    `more.onclick=()=>{more.setAttribute('aria-expanded','true');x.hidden=false}`);
  const result=await new GenericHtmlAdapter().inspectRequiredState(page,["id:approved"],[]);
  expect(result.unapprovedRequiredExternalIds).toEqual(["id:missed"]);await page.close();
});

it("discovers optional fields without classifying them as unapproved required",async()=>{
  const page=await fixture('<button id="more" type="button" aria-expanded="false" aria-controls="x">More</button><section id="x" hidden><label for="optional">Optional</label><input id="optional"></section>',
    `more.onclick=()=>{more.setAttribute('aria-expanded','true');x.hidden=false}`);
  const observed=await new GenericHtmlAdapter().collectObservation(page);
  expect(observed.questions[0]).toMatchObject({externalQuestionId:"id:optional",required:false});await page.close();
});

it("allows a provider selector to augment candidates without bypassing core safety",async()=>{
  const page=await fixture('<div id="more" role="button" aria-expanded="false" aria-controls="x" data-provider-disclosure>Questions</div><section id="x" hidden></section>',
    `more.onclick=()=>{more.setAttribute('aria-expanded','true');x.hidden=false}`);
  const result=await revealApplicationDisclosures(page,page.locator("form"),{additionalCandidateSelector:"[data-provider-disclosure]"});
  expect(result.opened).toBe(1);await page.close();
});

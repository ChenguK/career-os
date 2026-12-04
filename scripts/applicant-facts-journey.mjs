// Isolated real backend transaction + registered adapters + headed CareerOS question workspace.
import assert from 'node:assert/strict';
import {spawn} from 'node:child_process';
import {createRequire} from 'node:module';
import {fileURLToPath} from 'node:url';
import path from 'node:path';
const root=path.dirname(path.dirname(fileURLToPath(import.meta.url)));
const {chromium}=createRequire(new URL('../careeros-worker/package.json',import.meta.url))('playwright');
const {defaultDependencies}=await import('../careeros-worker/dist/worker.js');
const {AtsAdapterRegistry}=await import('../careeros-worker/dist/adapters/AtsAdapterRegistry.js');
const [bridge,app]=process.argv.slice(2);assert.match(app,/^\d+$/);
const ui='http://127.0.0.1:5196';
const vite=spawn(process.execPath,[path.join(root,'frontend/node_modules/vite/bin/vite.js'),'--host','127.0.0.1','--port','5196','--strictPort'],{cwd:path.join(root,'frontend'),stdio:'ignore'});
let browser;
async function call(route,body){const r=await fetch(bridge+route,{method:body?'POST':'GET',headers:{'Content-Type':'application/json'},body:body?JSON.stringify(body):undefined});const text=await r.text();assert(r.ok,text);return JSON.parse(text);}
try{
 for(let n=0;n<100;n++){try{if((await fetch(ui)).ok)break;}catch{}await new Promise(r=>setTimeout(r,100));}
 browser=await chromium.launch({headless:false});
 for(const provider of ['LEVER','ASHBY','GREENHOUSE','GENERIC_HTML']){
  const url=provider==='ASHBY'?'https://jobs.ashbyhq.com/fixture194/job/application':provider==='GREENHOUSE'?'https://job-boards.greenhouse.io/fixture194/jobs/194001':provider==='LEVER'?'https://jobs.lever.co/fixture194/job/apply':'https://fixture194.invalid/apply';
  const context=await browser.newContext({serviceWorkers:'block'});let employerMutations=0;
  const email=provider==='ASHBY'?'_systemfield_email':'email',name=provider==='ASHBY'?'_systemfield_name':'full_name';
  const inputs=`<label for="${name}">Full Name</label><input id="${name}" required><label for="${email}">Contact Email</label><input id="${email}" name="email" type="email" autocomplete="email" required><label for="phone">Mobile Phone</label><input id="phone" name="phone" type="tel" autocomplete="tel" required><label for="country">Country</label><select id="country" autocomplete="country-name" required><option value="">Choose</option><option value="US">United States</option><option value="CA">Canada</option></select><label for="location">Current location</label><input id="location" name="location" required><label for="reference">Reference email</label><input id="reference" type="email" required><label for="motivation">Why this company?</label><textarea id="motivation" required></textarea>`;
  const accessibleCountry=`<label for="country">Country</label><input id="country" role="combobox" aria-expanded="false" aria-controls="country-options" required readonly><div id="country-options" role="listbox" hidden><div id="country-us" role="option" data-value="US" aria-selected="false">United States</div><div id="country-ca" role="option" data-value="CA" aria-selected="false">Canada</div></div><script>const combo=document.getElementById('country'),list=document.getElementById('country-options');combo.addEventListener('click',()=>{list.hidden=false;combo.setAttribute('aria-expanded','true')});combo.addEventListener('keydown',e=>{if(e.key==='Escape'){list.hidden=true;combo.setAttribute('aria-expanded','false')}});list.addEventListener('click',e=>{const option=e.target.closest('[role=option]');if(!option)return;list.querySelectorAll('[role=option]').forEach(o=>o.setAttribute('aria-selected',String(o===option)));combo.value=option.dataset.value;list.hidden=true;combo.setAttribute('aria-expanded','false')});</script>`;
  const observedInputs=provider==='GREENHOUSE'?inputs.replace(/<label for="country">Country<\/label><select[^>]*>.*?<\/select>/,accessibleCountry):inputs;
  const html=provider==='ASHBY'?`<div id="form" role="tabpanel"><div class="ashby-application-form-container">${inputs}</div></div>`:`<form id="application-form">${observedInputs}</form>`;
  await context.route('**/*',async r=>{if(r.request().method()!=='GET')employerMutations++;await r.fulfill({contentType:'text/html',body:html});});
  const page=await context.newPage();await page.goto(url);
  const registry=new AtsAdapterRegistry(defaultDependencies(bridge).createAdapters());const adapter=registry.resolve(new URL(url));assert(adapter,provider);
  const observation=await adapter.capabilities.observation.collectObservation(page);
  assert(observation.questions.every(q=>q.fieldEvidence));
  const plan=await call(`/fixture/${app}/observation`,observation);
  const ready=plan.items.filter(i=>i.kind==='QUESTION'&&i.status==='READY');assert.equal(ready.length,5,provider);
  assert(ready.some(i=>i.canonicalKey==='email'&&i.safeValue==='fixture194@example.invalid'));
  assert(ready.some(i=>i.canonicalKey==='phone'&&i.safeValue==='+1 202 555 0100'));
  // Synthetic field plans only. No production execution authorization is created or consumed.
  const results=await adapter.capabilities.fieldPreparation.prepareFields(page,ready.map((i,n)=>({id:n+1,externalId:i.externalId,canonicalKey:i.canonicalKey,answerType:i.inputType,textValue:i.safeValue,booleanValue:null,numberValue:null,source:'PREPARATION_APPROVAL',sourceRecordId:194,sourceVerifiedAt:'2026-10-29T00:00:00Z'})));
  assert(results.every(r=>r.outcome==='PREPARED'),JSON.stringify(results));assert.equal(await page.locator(`#${email}`).inputValue(),'fixture194@example.invalid');assert.equal(await page.locator('#phone').inputValue(),'+1 202 555 0100');assert.equal(await page.locator('#country').inputValue(),'US');assert.equal(await page.locator('#location').inputValue(),'Reading, Pennsylvania');assert.equal(await page.locator('#reference').inputValue(),'');assert.equal(employerMutations,0);
  const packet=await call(`/api/applications/${app}/question-review`);assert.deepEqual(packet.items.map(i=>i.externalId),provider==='ASHBY'?['reference','motivation']:['id:reference','id:motivation']);
  await context.close();
 }
 const context=await browser.newContext({viewport:{width:420,height:680},serviceWorkers:'block'});
 await context.route('**/*',async route=>{const u=new URL(route.request().url());assert.equal(u.origin,ui);if(!u.pathname.startsWith('/api/'))return route.continue();assert.equal(route.request().method(),'GET');if(u.pathname.includes('/question-review')){const response=await route.fetch({url:bridge+u.pathname+u.search});return route.fulfill({response});}return route.fulfill({json:u.pathname.endsWith('/human-review')?[]:null});});
 const page=await context.newPage();await page.goto(`${ui}/questions?applicationId=${app}`);await page.getByRole('heading',{name:'Reference email',exact:true}).waitFor();assert.equal(await page.getByRole('heading',{name:'Mobile Phone',exact:true}).count(),0);assert.equal(await page.getByRole('heading',{name:'Contact Email',exact:true}).count(),0);assert.equal(await page.getByRole('button',{name:'Save & Continue',exact:true}).count(),1);assert.equal(await page.evaluate(()=>document.documentElement.scrollWidth>420),false);await page.screenshot({path:'/private/tmp/careeros-194-fact-reuse.png'});
 console.log('VERIFIED_194: four registered adapters → persisted shared fact resolution → verified synthetic field preparation → genuine Needs You only → headed CareerOS workspace; no employer mutations or authority creation.');
}finally{await browser?.close();vite.kill('SIGTERM');}

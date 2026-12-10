// Existing editor + real isolated database services. No employer network is permitted.
import assert from 'node:assert/strict';
import {spawn} from 'node:child_process';
import {createRequire} from 'node:module';
import {createInterface} from 'node:readline';
import path from 'node:path';
import {fileURLToPath} from 'node:url';
const root=path.dirname(path.dirname(fileURLToPath(import.meta.url)));
const {chromium}=createRequire(path.join(root,'careeros-worker/package.json'))('playwright');
const [port,app,job,mode]=process.argv.slice(2);for(const value of [port,app,job])assert.match(value,/^\d+$/);
const api=`http://127.0.0.1:${port}`,ui='http://127.0.0.1:5198';
const request=async p=>{const r=await fetch(api+p);assert(r.ok);return r.json();};
const row=await request(`/api/applications/tracker/jobs/${job}`);assert.equal(row.applicationId,Number(app));assert.match(row.companyName,/^(Scoped fixture |Synthetic failed observation |Synthetic context recovery |Synthetic blocked preparation )/);
const vite=spawn(process.execPath,[path.join(root,'frontend/node_modules/vite/bin/vite.js'),'--host','127.0.0.1','--port','5198','--strictPort'],{cwd:path.join(root,'frontend'),stdio:'ignore'});
let browser,closing=false,fixtureBatchId;const posts=[];
const input=createInterface({input:process.stdin});const lines=input[Symbol.asyncIterator]();
try{
 for(let i=0;i<100;i++){try{if((await fetch(ui)).ok)break;}catch{}await new Promise(r=>setTimeout(r,100));}
 browser=await chromium.launch({headless:false});const context=await browser.newContext({viewport:{width:1100,height:760}});
 await context.route('**/*',async route=>{const req=route.request(),url=new URL(req.url());try{
  assert.equal(url.origin,ui,'Employer contact is forbidden in this fixture');
  if(url.pathname==='/__editor')return route.fulfill({contentType:'text/html',body:`<html><body><div id="root"></div><script type="module">
import RefreshRuntime from '/@react-refresh';RefreshRuntime.injectIntoGlobalHook(window);window.$RefreshReg$=()=>{};window.$RefreshSig$=()=>type=>type;window.__vite_plugin_react_preamble_installed__=true;
</script><script>window.__CAREEROS_EDITOR_FIXTURE__=${JSON.stringify(row)}</script><script type="module" src="/src/test/UnifiedEditorFixture.tsx"></script></body></html>`});
  if(!url.pathname.startsWith('/api/'))return route.continue();
  if(req.method()!=='GET'){
   posts.push({path:url.pathname,method:req.method(),search:url.search,body:req.postDataJSON()});
   assert(url.pathname===`/api/jobs/${job}`||url.pathname===`/api/applications/${app}`||url.pathname==='/api/application-batches'||/^\/api\/application-batches\/\d+\/start$/.test(url.pathname)||url.pathname===`/api/applications/${app}/human-review/reconcile`||url.pathname===`/api/applications/${app}/needs-you/reconcile`||url.pathname===`/api/applications/${app}/needs-you/open`||(req.method()==='PUT'&&url.pathname===`/api/applications/${app}/question-review/answer`)||(req.method()==='POST'&&url.pathname===`/api/applications/${app}/question-review/approve`)||mode==='manual'&&url.pathname===`/api/applications/${app}/mark-applied`||mode==='materials'&&url.pathname===`/api/applications/${app}/resume-selection/resolve`||mode==='retry'&&url.pathname===`/api/applications/${app}/preparation/retry`||mode==='context'&&url.pathname===`/api/applications/${app}/preparation/next-boundary/continue-context`,'Unexpected mutation: '+req.method()+' '+url.pathname);
  }
  if(req.method()==='GET'&&url.pathname==='/api/application-batches'){const batches=fixtureBatchId?[await request(`/api/application-batches/${fixtureBatchId}`)]:[];return route.fulfill({json:batches});}
  const response=await route.fetch({url:api+url.pathname+url.search});if(req.method()==='POST'&&url.pathname==='/api/application-batches'&&response.ok())fixtureBatchId=(await response.json()).id;if(!response.ok())console.error("Fixture API failure",req.method(),url.pathname,response.status(),await response.text());await route.fulfill({response});
 }catch(error){if(closing&&req.method()==='GET')return;throw error;}});
 const page=await context.newPage();page.on('pageerror',error=>console.error('Editor fixture browser error:',error));console.error('editor fixture: opening existing editor');await page.goto(ui+'/__editor');await page.getByRole('button',{name:'Edit Application',exact:true}).click();
 await page.getByRole('heading',{name:'Job Details',exact:true}).waitFor();await page.getByRole('heading',{name:'Application Details',exact:true}).waitFor();await page.getByRole('button',{name:'Open Application Workspace',exact:true}).click();await page.getByRole('heading',{name:'Application Progress',exact:true}).waitFor();await page.getByRole('button',{name:'Expand',exact:true}).click();assert(await page.locator('.application-workspace').evaluate(e=>e.classList.contains('expanded')));await page.getByRole('button',{name:'Restore size',exact:true}).click();await page.keyboard.press('Escape');assert(await page.getByRole('button',{name:'Open Application Workspace'}).evaluate(e=>e===document.activeElement));await page.getByRole('button',{name:'Open Application Workspace'}).press('Enter');console.error('editor fixture: canonical fields displayed');
 await page.setViewportSize({width:420,height:760});assert(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth),'Unified editor fits a narrow viewport');await page.screenshot({path:'/private/tmp/careeros-183-editor.png',fullPage:true});await page.setViewportSize({width:1100,height:760});
 assert.equal(await page.getByText('Application Lock',{exact:true}).count(),0);assert.equal(await page.getByRole('heading',{name:'Needs You queue'}).count(),0);
 if(mode==='manual'){
  await page.getByRole('button',{name:'Mark as Applied',exact:true}).click();
  const date=page.getByLabel('Date applied',{exact:true});assert.equal(await date.inputValue(),'');
  assert.equal(await page.getByRole('button',{name:'Mark as Applied',exact:true}).isDisabled(),true);
  await date.fill('2026-11-30');await page.getByLabel('Confirmation details or notes (optional)').fill('Applicant reports confirmation after independently applying.');
  await page.getByRole('button',{name:'Mark as Applied',exact:true}).click();
  await page.getByRole('button',{name:'Open Application Workspace',exact:true}).click();await page.getByText('This application is recorded as Applied.',{exact:true}).waitFor();
  const saved=await request(`/api/applications/tracker/jobs/${job}`);assert.equal(saved.status,'APPLIED');assert.equal(saved.applicationDate,'2026-11-30');
  assert.equal(posts.filter(p=>p.path.endsWith('/mark-applied')).length,1);assert.equal(posts.filter(p=>p.path==='/api/application-batches').length,0);
  console.log('VERIFIED_FAILED_PREPARATION_MANUAL_OUTCOME_WITH_EXPLICIT_DATE');
 }else if(mode==='materials'){
  assert.equal(await page.getByRole('button',{name:'Start This Application',exact:true}).count(),0);
  await page.getByRole('button',{name:'Resolve Résumé Selection',exact:true}).click();
  await page.getByText('Résumé selector opened.',{exact:true}).waitFor();
  await page.getByText('Selected for application. Ready.',{exact:true}).waitFor();
  const selected=await request(`/api/applications/${app}/resume-selection`);assert(selected.selectedMaterialId);
  await page.getByRole('button',{name:'Start This Application',exact:true}).click();
  await page.getByText('CareerOS is working on this application.',{exact:true}).or(page.getByText('Waiting for the application worker.',{exact:true})).waitFor();await page.emulateMedia({reducedMotion:'reduce'});assert.equal(await page.locator('.application-activity').evaluate(e=>getComputedStyle(e).animationName),'none');await page.emulateMedia({reducedMotion:'no-preference'});
  assert.equal(posts.filter(p=>p.path==='/api/application-batches').length,1);
  const batch=await request(`/api/application-batches/${fixtureBatchId}`);assert.equal(batch.state,'RUNNING');
  assert.equal(await page.getByRole('button',{name:'Start This Application',exact:true}).count(),0);
  assert.equal(context.pages().length,1);
  assert.equal(await page.getByText(/Check the CareerOS companion window/).count(),0);
  console.log('VERIFIED_HEADED_MATERIAL_RECONCILIATION_AND_SINGLE_AUTHORIZED_START');
 }else if(mode==='context'){
  await page.getByText('Needs job details',{exact:true}).waitFor();
  await page.getByText('No cover letter selected',{exact:true}).waitFor();
  assert.equal(await page.getByText(/Material selection is saved in CareerOS/).count(),0);
  assert.equal(await page.getByRole('button',{name:'Refresh Progress',exact:true}).count(),0);
  await page.getByRole('button',{name:'Continue Application',exact:true}).click();
  await page.getByRole('button',{name:'Review Needs You',exact:true}).waitFor();
  const tasks=await request(`/api/applications/${app}/human-review`);
  assert(tasks.some(t=>t.state!=='RESOLVED'),'Recovery advanced to a persisted actionable applicant task');
  assert.equal(posts.filter(p=>p.path==='/api/application-batches').length,0);
  assert.equal(posts.filter(p=>p.path.endsWith('/continue-context')).length,1);
  assert.equal(context.pages().length,1);
  console.log('VERIFIED_SAVED_OBSERVATION_CONTEXT_RECOVERY_TO_ACTIONABLE_PREPARATION');
 }else if(mode==='retry'){
  assert.equal(await page.getByRole('button',{name:'Refresh Progress',exact:true}).count(),0);
  await page.getByRole('button',{name:'Start a New Attempt',exact:true}).waitFor();
  assert.equal(await page.getByRole('button',{name:'Review Needs You',exact:true}).count(),0);
  await page.getByText('No cover letter selected',{exact:true}).waitFor();
  await page.getByRole('button',{name:'Start a New Attempt',exact:true}).click();
  await page.getByText('CareerOS is working on this application.',{exact:true}).or(page.getByText('Waiting for the application worker.',{exact:true})).waitFor();await page.emulateMedia({reducedMotion:'reduce'});assert.equal(await page.locator('.application-activity').evaluate(e=>getComputedStyle(e).animationName),'none');await page.emulateMedia({reducedMotion:'no-preference'});
  await page.waitForFunction(()=>{
   const status=document.querySelector('#application-progress-heading')?.parentElement?.querySelector('[role="status"]');
   const bounds=status?.getBoundingClientRect();
   return status===document.activeElement&&bounds&&bounds.top>=0&&bounds.bottom<=innerHeight;
  });
  const beforePoll=await page.evaluate(()=>scrollY);
  await page.waitForResponse(response=>response.request().method()==='GET'&&
   new URL(response.url()).pathname===`/api/applications/tracker/jobs/${job}`);
  const progress=page.locator('section[aria-labelledby="application-progress-heading"]');
  assert.equal(await progress.getByRole('status').evaluate(status=>status===document.activeElement),true);
  assert.equal(await page.evaluate(()=>scrollY),beforePoll);
  assert.equal(await progress.getByRole('button',{name:'Start This Application',exact:true}).count(),0);
  const retries=posts.filter(p=>p.path.endsWith('/preparation/retry'));assert.equal(retries.length,0);
  const starts=posts.filter(p=>p.path==='/api/application-batches');assert.equal(starts.length,1);assert.deepEqual(starts[0].body,{applicationIds:[Number(app)],preparationAuthorized:true,submissionAuthorized:true,writingAuthorized:true,retryPreparation:true});
  assert.equal(context.pages().length,1);console.log('VERIFIED_FAILED_OBSERVATION_RETRY_WITH_FRESH_SCOPE_AND_NO_REFRESH_CONTROL');
 }else{
 await page.getByRole('button',{name:'Close workspace'}).click();
 await page.getByLabel('Application URL',{exact:true}).fill('https://jobs.ashbyhq.com/upload-fixture/requisition');await page.getByRole('button',{name:'Save Job Details',exact:true}).click();await page.getByText('Job details saved.',{exact:true}).waitFor();console.error('editor fixture: employer link saved');
 await page.getByLabel('Application Details editor').getByLabel('Notes',{exact:true}).fill('Synthetic applicant editor note');await page.getByRole('button',{name:'Save Application Details',exact:true}).click();await page.getByText('Application details saved.',{exact:true}).waitFor();console.error('editor fixture: application notes saved');
 await page.getByRole('button',{name:'Open Application Workspace',exact:true}).click();await page.getByRole('button',{name:'Start This Application',exact:true}).click();await page.getByText('CareerOS is working on this application.',{exact:true}).or(page.getByText('Waiting for the application worker.',{exact:true})).waitFor();await page.emulateMedia({reducedMotion:'reduce'});assert.equal(await page.locator('.application-activity').evaluate(e=>getComputedStyle(e).animationName),'none');await page.emulateMedia({reducedMotion:'no-preference'});
  await page.waitForFunction(()=>{
   const status=document.querySelector('#application-progress-heading')?.parentElement?.querySelector('[role="status"]');
   const bounds=status?.getBoundingClientRect();
   return status===document.activeElement&&bounds&&bounds.top>=0&&bounds.bottom<=innerHeight;
  });
 assert.equal(posts.filter(p=>p.path==='/api/application-batches').length,1);const consent=posts.find(p=>p.path==='/api/application-batches').body;assert.deepEqual(consent.applicationIds,[Number(app)]);assert.equal(consent.preparationAuthorized,true);assert.equal(consent.submissionAuthorized,true);
 console.log('STARTED');assert.equal((await lines.next()).value,'CLAIMED');await page.getByText('Preparing application',{exact:true}).waitFor();assert.equal(await page.getByRole('button',{name:'Start This Application',exact:true}).count(),0);console.log('PROGRESS');
 const task=JSON.parse((await lines.next()).value);const currentRow=await request(`/api/applications/tracker/jobs/${job}`);const review=page.getByRole('button',{name:currentRow.nextBoundary?.action?.label??'Review Needs You',exact:true});await review.waitFor();const popup=context.waitForEvent('page');await review.click();const controller=await popup;await controller.waitForURL(`**/human-review-controller?applicationId=${app}&taskId=${task.taskId}`);await controller.getByRole('heading',{name:row.companyName,exact:true}).waitFor().catch(async error=>{console.error('Controller fixture contents:',await controller.locator('body').innerText());await controller.screenshot({path:'/private/tmp/careeros-183-controller.png'});throw error;});
 await controller.getByText('Are you available to start within two weeks?',{exact:true}).first().waitFor();
 await controller.getByRole('radio',{name:'Yes',exact:true}).check();const approved=controller.waitForResponse(r=>r.request().method()==='POST'&&r.url().includes('/question-review/')&&r.url().endsWith('/approve'));await controller.getByRole('button',{name:'Save & Continue',exact:true}).click();assert((await approved).ok());console.log('ASSISTANCE_SAVED');assert.equal((await lines.next()).value,'RESUMED');await page.getByText('Waiting for the application worker.',{exact:true}).waitFor();assert.equal(posts.filter(p=>p.path.endsWith('/resume')).length,0);

 assert(context.pages().length>=1&&context.pages().length<=2);assert.equal(posts.filter(p=>p.path==='/api/application-batches').length,1);assert.equal(posts.filter(p=>p.path.endsWith('/execution/operations')).length,0);
 console.log('VERIFIED_HEADED_UNIFIED_EDITOR_CANONICAL_SAVE_SCOPED_START_PERSISTED_PROGRESS_AND_OWNED_NEEDS_YOU');
 }
}finally{closing=true;input.close();process.stdin.destroy();await browser?.close();vite.kill('SIGTERM');}

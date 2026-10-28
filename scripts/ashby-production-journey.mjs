// Disposable PostgreSQL + synthetic employer only. Browser traffic cannot reach a live provider.
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
import { createInterface } from 'node:readline';
import { createServer } from 'node:http';
import { createHash } from 'node:crypto';
import { readFileSync } from 'node:fs';
import {jobHydrationResponse,organizationHydrationResponse} from '../careeros-worker/dist/fixtures/ashbyHydrationContract.js';
import { spawn } from 'node:child_process';
import { fileURLToPath } from 'node:url';
import path from 'node:path';
import { CareerOsClient } from '../careeros-worker/dist/backend/CareerOsClient.js';
import { defaultDependencies } from '../careeros-worker/dist/worker.js';
const { chromium } = createRequire(new URL('../careeros-worker/package.json', import.meta.url))('playwright');
let [port, appText, batchText, dispatchMode, interruption] = process.argv.slice(2);
assert.match(port, /^\d+$/);
assert.match(appText, /^\d+$/);
const app = Number(appText), api = `http://127.0.0.1:${port}`;
const request = async (path, body) => { const r = await fetch(api + path, body === undefined ? {} : { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) }); if (!r.ok)
    throw new Error(`${path}: ${r.status} ${await r.text()}`); const text=await r.text();return text?JSON.parse(text):null; };
let review = await request(`/api/applications/${app}/execution/review`);
// Fail before authorization unless the isolated Java fixture owns this application.
assert.equal(review.applicationId, app);
assert.match(review.employer, /^Synthetic (176|190) /);
assert.equal(review.role, 'Scoped upload fixture');

// Missing-writing fixtures become authorizable only after the real delegated writing pipeline.


if(batchText==='0'){
 const root=path.dirname(path.dirname(fileURLToPath(import.meta.url)));
 const row=await request(`/api/applications/tracker/jobs/${(await request(`/api/applications/${app}`)).jobOpportunityId}`);
 assert.equal(row.applicationId,app);assert.match(row.companyName,/^Synthetic (176|190) /);
 const ui='http://127.0.0.1:5199';const vite=spawn(process.execPath,[path.join(root,'frontend/node_modules/vite/bin/vite.js'),'--host','127.0.0.1','--port','5199','--strictPort'],{cwd:path.join(root,'frontend'),stdio:'ignore'});
 let editor;
 try{
  for(let i=0;i<100;i++){try{if((await fetch(ui)).ok)break;}catch{}await new Promise(resolve=>setTimeout(resolve,100));}
  editor=await chromium.launch({headless:false});const context=await editor.newContext();let consent;
  await context.route('**/*',async route=>{
   const req=route.request(),url=new URL(req.url());assert.equal(url.origin,ui);
   if(url.pathname==='/__editor')return route.fulfill({contentType:'text/html',body:`<div id="root"></div><script type="module">import RefreshRuntime from '/@react-refresh';RefreshRuntime.injectIntoGlobalHook(window);window.$RefreshReg$=()=>{};window.$RefreshSig$=()=>type=>type;window.__vite_plugin_react_preamble_installed__=true;</script><script>window.__CAREEROS_EDITOR_FIXTURE__=${JSON.stringify(row)}</script><script type="module" src="/src/test/UnifiedEditorFixture.tsx"></script>`});
   if(!url.pathname.startsWith('/api/'))return route.continue();
   if(req.method()!=='GET'){
    assert(url.pathname==='/api/application-batches'||/^\/api\/application-batches\/\d+\/start$/.test(url.pathname));
    if(url.pathname==='/api/application-batches'){assert.equal(consent,undefined);consent=req.postDataJSON();assert.deepEqual(consent,{applicationIds:[app],preparationAuthorized:true,submissionAuthorized:true,writingAuthorized:true});}
   }
   if(req.method()==='GET'&&url.pathname==='/api/application-batches')return route.fulfill({json:batchText==='0'?[]:[await request(`/api/application-batches/${batchText}`)]});
   const response=await route.fetch({url:api+url.pathname+url.search});
   if(req.method()==='POST'&&url.pathname==='/api/application-batches'&&response.ok())batchText=String((await response.json()).id);
   return route.fulfill({response});
  });
  const page=await context.newPage();await page.goto(ui+'/__editor');await page.getByRole('button',{name:'Edit Application',exact:true}).click();
  await page.getByRole('button',{name:'Start This Application',exact:true}).click();
  await page.getByText(/already included in processing/).waitFor();assert(consent);assert.notEqual(batchText,'0');
  assert.equal(await page.getByRole('button',{name:/Authorize Preparation|Final Review/}).count(),0);
 }finally{await editor?.close();vite.kill('SIGTERM');}
}

const {runProductionBatch}=await import('../careeros-worker/dist/ProductionBatchRunner.js');
if(dispatchMode!=='dispatched')await runProductionBatch(Number(batchText),api,{...defaultDependencies(api),client:new CareerOsClient(api),launchBrowser:()=>{throw new Error('No browser before dispatch');}});
const operation=await request(`/api/applications/${app}/execution/operations`);
assert(operation,JSON.stringify({batch:await request(`/api/application-batches/${batchText}`),review:await request(`/api/applications/${app}/execution/review`)}));assert.equal(operation.state, 'AUTHORIZED');
assert.match(operation.review.destinationUrl,/^https:\/\/jobs\.ashbyhq\.com\/careeros-fixture\/(?:requisition|[0-9a-f-]{36})(?:\/application)?$/);
assert(operation.review.answers.length>=7);assert.equal(operation.review.documents.length,2);
review=operation.review;
console.log('AUTHORIZED');
const reader = createInterface({ input: process.stdin });
let identity;
for await (const line of reader) {
    identity = JSON.parse(line);
    break;
}
reader.close();
process.stdin.destroy();
assert.equal(identity.applicationId, app);
const client = new CareerOsClient(api), url = review.destinationUrl, origin = new URL(url).origin;
// Only transport and employer content are synthetic. Capabilities come unchanged
// from the same defaultDependencies registry used by the installed worker.
const questions = await client.getSnapshotQuestions(app, identity.snapshotId);
const surveyQuestions=questions.filter(q=>q.context?.classification==='SURVEY');
assert(surveyQuestions.every(q=>q.answerType==='SINGLE_SELECT'));
const escape = value => String(value).replaceAll('&','&amp;').replaceAll('"','&quot;').replaceAll('<','&lt;');
const controls = questions.filter(q=>q.context?.classification!=='SURVEY').map(q => `<div class="ashby-application-form-field-entry" data-field-path="${escape(q.externalQuestionId)}" data-field-entry-id="33333333-3333-4333-8333-333333333333_${escape(q.externalQuestionId)}"><label for="${escape(q.externalQuestionId)}">${escape(q.questionText)}</label><input id="${escape(q.externalQuestionId)}" required type="${q.answerType==='BOOLEAN'?'checkbox':'text'}"></div>`).join('');
const materials = identity.materials.map(m => `<fieldset data-state="empty"><label for="${escape(m.externalId)}">${m.materialType==='RESUME'?'Résumé':'Cover letter'}</label><input type="file" ${interruption==='recover-process-optional'&&m.materialType==='COVER_LETTER'?'':'required'} accept=".pdf" id="${escape(m.externalId)}"><span class="filename"></span><p role="status"></p></fieldset>`).join('');
let uploads = 0, submits = 0, escaped = 0,recoveryStopped=false;let browserHost;const recoveryChildren=new Set();const uploadedFields=new Set();
const expectedValues = identity.fields.map(f => f.answerType==='BOOLEAN'?f.booleanValue:f.textValue);
const surveys=surveyQuestions.map(q=>{const entry='22222222-2222-4222-8222-222222222222_'+q.context.fieldId;return `<div class="ashby-survey-form-container"><div class="ashby-application-form-container"><div class="ashby-application-form-section-container"><div data-field-path="${q.context.fieldId}" data-field-entry-id="${entry}"><fieldset class="ashby-application-form-input-radio-group"><label for="${q.context.fieldId}" class="ashby-application-form-question-title ${q.required?'fixture-required':''}">${escape(q.questionText)}</label>${q.options.map((o,i)=>`<div class="ashby-application-form-input-radio-group-option"><span data-disabled="false"><input type="radio" id="${entry}-labeled-radio-${i}" name="${entry}"></span><label for="${entry}-labeled-radio-${i}">${escape(o.label)}</label></div>`).join('')}</fieldset></div></div></div></div>`;}).join('');
const queries={ApiJobPosting:readFileSync(new URL('../careeros-worker/src/fixtures/ashbyPublicJobPosting.graphql',import.meta.url),'utf8'),ApiOrganizationFromHostedJobsPageName:readFileSync(new URL('../careeros-worker/src/fixtures/ashbyPublicOrganization.graphql',import.meta.url),'utf8')};
const jobId=new URL(url).pathname.split('/')[2];
const entry=(id,title,type,required,prefix)=>({__typename:'FormFieldEntry',id:prefix+'_'+id,field:{id,path:id,title,type},fieldValue:null,isRequired:required,descriptionHtml:null,isHidden:false});
const jobResponse=jobHydrationResponse();jobResponse.data.jobPosting.id=jobId;jobResponse.data.jobPosting.applicationForm.sourceFormDefinitionId='application-definition';jobResponse.data.jobPosting.applicationForm.sections[0].fieldEntries=[...questions.filter(q=>q.context?.classification!=='SURVEY').map(q=>entry(q.externalQuestionId,q.questionText,q.answerType==='BOOLEAN'?'Boolean':'String',q.required,'33333333-3333-4333-8333-333333333333')),...identity.materials.map(m=>entry(m.externalId,m.materialType==='RESUME'?'Résumé':'Cover letter','File',!(interruption==='recover-process-optional'&&m.materialType==='COVER_LETTER'),'33333333-3333-4333-8333-333333333333'))];
jobResponse.data.jobPosting.surveyForms=surveyQuestions.map(q=>({__typename:'FormRender',id:'22222222-2222-4222-8222-222222222222',sourceFormDefinitionId:q.context.sourceFormId,errorMessages:[],formErrors:[],formControls:[{__typename:'FormControl',identifier:'survey-submit',title:'Submit'}],sections:[{__typename:'FormSection',title:q.context.sectionLabel,descriptionHtml:null,isHidden:false,fieldEntries:[entry(q.context.fieldId,q.questionText,'ValueSelect',q.required,'22222222-2222-4222-8222-222222222222')]}]}));
const organizationResponse=organizationHydrationResponse();organizationResponse.data.organization.hostedJobsPageSlug='careeros-fixture';
const hydration=surveyQuestions.length?`Promise.all(${JSON.stringify(Object.keys(queries))}.map(operationName=>fetch('/api/non-user-graphql?op='+operationName,{method:'POST',headers:{'content-type':'application/json'},body:JSON.stringify({operationName,query:${JSON.stringify(queries)}[operationName],variables:operationName==='ApiJobPosting'?{organizationHostedJobsPageName:'careeros-fixture',jobPostingId:${JSON.stringify(jobId)}}:{organizationHostedJobsPageName:'careeros-fixture'}})})));`:'';
const html = `<!doctype html><style>.fixture-required::after{content:"*"}</style><form data-ashby-application-form>${controls}${materials}${surveys}<div class="ashby-application-form-submit-button"><button type="button">Submit Application</button></div></form><script>
${hydration}
for (const input of document.querySelectorAll('input[type=file]')) input.onchange=async()=>{
const region=input.closest('fieldset');region.dataset.state='uploading';
const r=await fetch('/upload/'+input.id,{method:'POST',body:input.files[0]});
if(!r.ok)throw new Error('Upload rejected');region.dataset.state='uploaded';
region.querySelector('.filename').textContent=input.files[0].name;
region.querySelector('[role=status]').textContent='Upload complete';};
document.querySelector('button').onclick=async()=>{const values=${JSON.stringify(identity.fields)}.map(f=>{if(f.selectionBinding){const b=f.selectionBinding;const node=document.querySelector('[data-field-path="'+b.context.fieldId+'"] input:checked');if(!node)return 'null';const label=node.labels[0].textContent.trim();const q=${JSON.stringify(surveyQuestions)}.find(q=>q.externalQuestionId===f.externalId);const o=q.options.find(o=>o.label===label);return JSON.stringify({externalOptionId:o.externalOptionId,value:o.value});}const node=document.getElementById(f.externalId);return node.type==='checkbox'?node.checked:node.value;});
const r=await fetch('/submit',{method:'POST',body:JSON.stringify({application:${app},values})});
if(r.ok)document.body.innerHTML='<h1>Your application was received</h1>';};</script>`;
const renderCurrentForm=()=>{
 if(!interruption?.startsWith('recover-process')||uploadedFields.size!==2||interruption==='recover-process-empty')return html;
 return html.replace('</script>',`for(const input of document.querySelectorAll('input[type=file]')){input.closest('fieldset').dataset.state=${JSON.stringify(interruption.startsWith('recover-process-pending')?'uploading':interruption==='recover-process-rejected'?'failed':interruption==='recover-process-label-only'?'':'uploaded')};input.closest('fieldset').querySelector('.filename').textContent=${JSON.stringify(review.documents)}.find(d=>d.materialId===${JSON.stringify(identity.materials)}.find(m=>m.externalId===input.id).materialId).filename;} ${interruption==='recover-process-ambiguous'?"for(const label of document.querySelectorAll('fieldset .filename'))label.textContent='Attachment.pdf';":''}</script>`);
};
const server = createServer(async(req,res)=>{
 res.setHeader('Connection','close');
 const chunks=[];for await(const chunk of req)chunks.push(chunk);const bytes=Buffer.concat(chunks);
 if(req.url==='/form'){res.setHeader('content-type','text/html');res.end(renderCurrentForm());return;}
 if(req.url.startsWith('/upload/')){
  const m=identity.materials.find(m=>m.externalId===decodeURIComponent(req.url.slice(8)));assert(m);
  assert.equal(createHash('sha256').update(bytes).digest('hex'),m.sha256);assert(interruption==='recover-process-empty'||!uploadedFields.has(m.externalId));uploadedFields.add(m.externalId);uploads++;
  assert(uploads<=(interruption==='recover-process-empty'?4:2));res.end('{}');
 }else if(req.url==='/submit'){
  assert.equal(uploads,interruption==='recover-process-empty'?4:2);assert.equal(submits++,0);const data=JSON.parse(bytes);
  assert.equal(data.application,app);assert.deepEqual(data.values,expectedValues);if(interruption==='lost-submission-response'){res.destroy();return;}res.end('{}');
 }else{res.writeHead(404);res.end();}
});
await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));
const employer=`http://127.0.0.1:${server.address().port}`;
let browser;
const launchBrowser=async()=>{
 browser=await chromium.launch({headless:false});const create=browser.newContext.bind(browser);
 browser.newContext=async options=>{
  const context=await create({...options,serviceWorkers:'block'});
  const responseFor=(requested)=>{
   assert.equal(new URL(requested).origin,origin);const target=new URL(requested);const graphql=target.pathname==='/api/non-user-graphql';assert(graphql||[new URL(url).pathname,new URL(url).pathname.replace(/\/application\/?$/,'')+'/application'].includes(target.pathname));
   const currentHtml=interruption==='recover-retained'&&uploadedFields.size===2?html.replace('</script>',`for(const input of document.querySelectorAll('input[type=file]')){input.closest('fieldset').dataset.state='uploaded';input.closest('fieldset').querySelector('.filename').textContent=${JSON.stringify(review.documents)}.find(d=>d.materialId===${JSON.stringify(identity.materials)}.find(m=>m.externalId===input.id).materialId).filename;}</script>`):html;
   const body=graphql?JSON.stringify(target.searchParams.get('op')==='ApiJobPosting'?jobResponse:organizationResponse):currentHtml;return {status:()=>200,headers:()=>({'content-type':graphql?'application/json':'text/html'}),url:()=>requested,body:async()=>Buffer.from(body),dispose:async()=>{}};
  };
  const register=context.route.bind(context);
  await register('**/*',async route=>{
   const requested=new URL(route.request().url());
   if(requested.origin!==origin){escaped++;return route.abort();}
   if([new URL(url).pathname,new URL(url).pathname.replace(/\/application\/?$/,'')+'/application'].includes(requested.pathname))return route.fulfill({contentType:'text/html',body:(await responseFor(route.request().url()).body()).toString()});
   if(requested.pathname.startsWith('/upload/')||requested.pathname==='/submit'){
    try{const response=await route.fetch({url:employer+requested.pathname});return route.fulfill({response});}catch(error){if(interruption==='lost-submission-response'&&requested.pathname==='/submit')return route.abort('connectionreset');throw error;}
   }
   escaped++;return route.abort();
  });
  // Guarded inspection intercepts use route.fetch. Supply only controlled bytes;
  // never let that inspection fetch escape to a real Ashby host.
  context.route=async(pattern,handler,settings)=>register(pattern,async(route,request)=>{
   const fetch=route.fetch.bind(route);
   route.fetch=async options=>options?.url?.startsWith(employer+'/')?fetch(options):responseFor(route.request().url());await handler(route,request);
  },settings);
  return context;
 };return browser;
};
try{
 const {startWorker}=await import('../careeros-worker/dist/index.js');
 const dependencies={...defaultDependencies(api),client,launchBrowser};

 if(interruption==='after-verified-uploads'||interruption==='recover-retained'){const stage=client.applicationExecutionStage.bind(client);client.applicationExecutionStage=async(...args)=>{const result=await stage(...args);if(args[2]==='UPLOADS_VERIFIED')throw new Error('Controlled interruption after verified uploads');return result;};}
 const environment={CAREEROS_API_URL:api,CAREEROS_APPLICATION_ID:String(app),CAREEROS_SUPERVISED_CONTINUATION:'true',CAREEROS_PROVIDER_UPLOAD_OPERATION_ID:identity.uploadOperationId,CAREEROS_APPLICATION_EXECUTION_OPERATION_ID:operation.id,CAREEROS_SESSION_ID:String(identity.sessionId),CAREEROS_SNAPSHOT_ID:String(identity.snapshotId),CAREEROS_PREPARATION_APPROVAL_ID:String(identity.preparationApprovalId),CAREEROS_EXECUTION_AUTHORIZATION_ID:String(identity.executionAuthorizationId),CAREEROS_APPROVED_FIELD_PLAN_ID:String(identity.approvedFieldPlanId),CAREEROS_APPROVED_PLAN_HASH:identity.planHash,CAREEROS_MATERIAL_UPLOADS:identity.materials.map(m=>[m.materialId,m.materialType,m.externalId].join('|')).join(';')};
 if(interruption?.startsWith('recover-process')){
  const config={url,api,employer,environment,jobResponse,organizationResponse};
  if(interruption==='recover-process-same-browser'){
   const portReservation=createServer();await new Promise(resolve=>portReservation.listen(0,'127.0.0.1',resolve));const debuggingPort=portReservation.address().port;await new Promise(resolve=>portReservation.close(resolve));
   browserHost=await chromium.launchServer({headless:false,args:[`--remote-debugging-port=${debuggingPort}`]});config.cdp=`http://127.0.0.1:${debuggingPort}`;
  }
  const launch=interrupt=>{const child=spawn(process.execPath,[fileURLToPath(new URL('./ashby-recovery-worker.mjs',import.meta.url))],{stdio:['pipe','inherit','inherit','ipc']});console.log('WORKER_PID:'+child.pid);recoveryChildren.add(child);child.once('exit',()=>recoveryChildren.delete(child));child.stdin.end(JSON.stringify({...config,interrupt})+'\n');return child;};
  const first=launch(true);
  await new Promise((resolve,reject)=>{first.once('message',message=>message.checkpoint==='UPLOADS_VERIFIED'?resolve():reject(new Error('Unexpected worker checkpoint')));first.once('exit',code=>reject(new Error('Worker exited before checkpoint: '+code)));});
  if(config.cdp){
   const observer=await chromium.connectOverCDP(config.cdp);const page=observer.contexts().flatMap(c=>c.pages()).find(p=>p.url().startsWith(origin+'/careeros-fixture/'));assert(page);
   assert.equal(await page.locator('input[type=file]').evaluateAll(nodes=>nodes.filter(n=>n.files?.length===1).length),2);
   config.expectedRetainedMarker='original-worker-'+operation.id;await page.locator('body').evaluate((body,marker)=>body.dataset.recoveryProof=marker,config.expectedRetainedMarker);await observer.close();
  }
  const exit=new Promise(resolve=>first.once('exit',resolve));first.kill('SIGKILL');await exit;
  // The existing owning launcher records worker exit through this production endpoint.
  await request(`/api/applications/${app}/needs-you/provider-upload/operations/${identity.uploadOperationId}/failed`,{});
  assert.equal((await request(`/api/applications/${app}/execution/operations`)).state,'INDETERMINATE');
  assert.equal(uploads,2);assert.equal(submits,0);
  if(interruption==='recover-process-revoked')await request(`/api/applications/${app}/execution/operations/${operation.id}/revoke`,{});
  const second=launch(false);
  if(['recover-process-pending-handback','recover-process-pending','recover-process-rejected','recover-process-ambiguous'].includes(interruption)){
   let task;for(let n=0;n<200;n++){task=(await request(`/api/applications/${app}/human-review`)).find(t=>t.explanation.startsWith('Check attachment:'));if(task)break;await new Promise(resolve=>setTimeout(resolve,100));}
   assert(task,'Expected a specific attachment review task');assert(task.explanation.includes('Hand Back'));assert.equal(submits,0);assert.equal(uploads,2);
   const decision=await request(`/api/applications/${app}/human-review/${task.id}/intervention`);assert.equal(decision.sameBrowserResumeAvailable,true);assert.equal(decision.startAllowed,true);
   if(interruption==='recover-process-pending-handback'){
    await request(`/api/applications/${app}/human-review/${task.id}/intervention/start`,{});
    const repaired=new Promise(resolve=>second.once('message',message=>{assert.equal(message.repaired,true);resolve();}));second.send({repairAttachments:identity.materials.map(m=>({...m,filename:review.documents.find(d=>d.materialId===m.materialId).filename}))});await repaired;
    await request(`/api/applications/${app}/human-review/${task.id}/intervention/hand-back`,{});
    await request(`/api/supervised-browser-sessions/${task.supervisedBrowserSessionId}/commands/hand-back`,{applicationId:app,taskId:task.id});
    assert.equal(await new Promise(resolve=>second.once('exit',resolve)),0);assert.equal(submits,1);assert.equal(uploads,2);assert.equal((await request(`/api/applications/${app}/human-review/${task.id}/completion`)).completed,true);
   }else{
   const stopped=new Promise(resolve=>second.once('exit',resolve));second.kill('SIGKILL');await stopped;await request(`/api/applications/${app}/needs-you/provider-upload/operations/${identity.uploadOperationId}/failed`,{});recoveryStopped=true;
   }
  }else if(interruption==='recover-process-revoked'){assert.notEqual(await new Promise(resolve=>second.once('exit',resolve)),0);assert.equal(submits,0);assert.equal(uploads,2);recoveryStopped=true;}
  else{
  assert.equal(await new Promise(resolve=>second.once('exit',resolve)),0);
  assert.equal(uploads,interruption==='recover-process-empty'?4:2);assert.equal(submits,1);const recovered=await request(`/api/applications/${app}/execution/operations`);assert.equal(recovered.id,operation.id);assert.equal(recovered.state,'CONFIRMED');
  console.log('VERIFIED_REAL_WORKER_PROCESS_RESTART_ORIGINAL_OPERATION_APPLIED');
  }
 }else if(interruption==='expired'){await assert.rejects(()=>startWorker(environment,dependencies));assert.equal(uploads,0);assert.equal(submits,0);assert.equal((await request(`/api/applications/${app}/execution/operations`)).canResume,false);console.log('VERIFIED_EXPIRED_AUTHORIZATION_NO_INTERACTION');}
 else if(interruption==='recover-retained'){await assert.rejects(()=>startWorker(environment,dependencies));client.applicationExecutionStage=CareerOsClient.prototype.applicationExecutionStage.bind(client);await startWorker(environment,dependencies);}
 else if(interruption==='after-verified-uploads')await assert.rejects(()=>startWorker(environment,dependencies));else await startWorker(environment,dependencies);
 if(interruption!=='expired'&&!recoveryStopped){assert.equal(uploads,interruption==='recover-process-empty'?4:2);assert.equal(escaped,0);
 if(interruption==='after-verified-uploads'||interruption==='lost-submission-response'){assert.equal(submits,interruption==='lost-submission-response'?1:0);const saved=await request(`/api/applications/${app}/execution/operations`);assert.equal(saved.state,'INDETERMINATE');assert.equal(saved.canResume,false);await assert.rejects(()=>startWorker(environment,dependencies));assert.equal(uploads,2);assert.equal(submits,interruption==='lost-submission-response'?1:0);console.log('VERIFIED_INTERRUPTION_WITHOUT_DUPLICATE_MUTATION');}else{assert.equal(submits,1);
 assert.equal((await request(`/api/applications/${app}/execution/operations`)).state,'CONFIRMED');
 console.log('VERIFIED_REGISTERED_ASHBY_JOURNEY: real default adapter, seven read-back answers, two visibly accepted uploads, one submission, application-specific confirmation.');}}
}finally{for(const child of recoveryChildren)child.kill('SIGKILL');await browser?.close();await browserHost?.close().catch(()=>undefined);server.closeAllConnections();await new Promise(resolve=>server.close(resolve));}

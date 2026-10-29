// Disposable PostgreSQL + synthetic employer only. Browser traffic cannot reach a live provider.
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
import { createInterface } from 'node:readline';
import { createServer } from 'node:http';
import { createHash } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { spawn,execFileSync } from 'node:child_process';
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
assert.match(operation.review.destinationUrl,/^https:\/\/job-boards\.greenhouse\.io\/careeros-fixture\/jobs\/[0-9]+$/);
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
const escape=v=>String(v).replaceAll('&','&amp;').replaceAll('"','&quot;').replaceAll('<','&lt;');
const controls=questions.map(q=>`<div class="field-wrapper"><label for="${escape(q.externalQuestionId.slice(3))}">${escape(q.questionText)}</label><input id="${escape(q.externalQuestionId.slice(3))}" type="${q.answerType==='BOOLEAN'?'checkbox':'text'}" aria-required="true"></div>`).join('');
const documents=identity.materials.map(m=>({...m,filename:review.documents.find(d=>d.materialId===m.materialId).filename,key:m.externalId.slice(3)}));
const groups=documents.map(d=>`<div class="file-upload" role="group" aria-labelledby="upload-label-${d.key}" aria-required="true"><div id="upload-label-${d.key}">${d.materialType==='RESUME'?'Resume/CV':'Cover Letter'}</div><div class="file-upload__wrapper"><div class="button-container"><button type="button">Attach</button><input type="file" id="${d.key}" accept=".pdf" style="position:absolute;width:1px;height:1px;overflow:hidden"></div></div></div>`).join('');
let uploads=0,submits=0,escaped=0;const retained=new Set(),children=new Set(),receipts=new Map(),counts=new Map();let recovering=false,stoppedForAssistance=false;
const html=()=>`<!doctype html><h1>Scoped upload fixture</h1><div class="job__description">${'Responsibilities: Build verified remote software. '.repeat(5)}</div><form id="application-form" method="get" action="${new URL(url).pathname}">${controls}${groups}<button type="submit">Submit application</button></form><script>
const docs=${JSON.stringify(documents)};
function attach(key,name){const g=document.querySelector('[aria-labelledby="upload-label-'+key+'"]');g.querySelector('.file-upload__wrapper').innerHTML='<div class="file-upload__filename"><p class="body body__secondary"></p><button type="button" aria-label="Remove file">×</button></div>';g.querySelector('.file-upload__filename > p').textContent=name;}
${(interruption==='recover-process-empty'&&recovering?[]:[...retained]).map(key=>`attach(${JSON.stringify(key)},docs.find(d=>d.key===${JSON.stringify(key)}).filename);`).join('')}
${recovering&&['recover-process-ambiguous','recover-process-pending','recover-process-rejected'].includes(interruption)?`for(const g of document.querySelectorAll('.file-upload')){${interruption==='recover-process-ambiguous'?"g.querySelector('p').textContent='other.pdf';":interruption==='recover-process-pending'?"g.insertAdjacentHTML('beforeend','<div role=progressbar></div>');":"g.insertAdjacentHTML('beforeend','<p class=helper-text--error>Upload rejected</p>');"}}`:''}
for(const input of document.querySelectorAll('input[type=file]'))input.onchange=async()=>{const f=input.files[0],key=input.id;const g=input.closest('.file-upload');g.insertAdjacentHTML('beforeend','<div role="progressbar"></div>');const r=await fetch('/upload/'+key,{method:'POST',body:f});g.querySelector('[role=progressbar]').remove();if(r.ok)attach(key,f.name);else g.insertAdjacentHTML('beforeend','<p class="helper-text--error">Upload failed</p>');};
document.querySelector('form').onsubmit=async e=>{e.preventDefault();const values=${JSON.stringify(identity.fields)}.map(f=>{const e=document.getElementById(f.externalId.slice(3));return e.type==='checkbox'?e.checked:e.value;});const r=await fetch('/submit',{method:'POST',body:JSON.stringify({application:${app},values})});if(r.ok)location.assign(location.pathname+'/confirmation');};</script>`;
const confirmation=`<div class="confirmation"><div class="confirmation__content"><h1>Thank you for applying!</h1><p>Your application has been received.</p><div class="confirmation__links"><a href="${url}">Back to job</a></div></div></div>`;
const server=createServer(async(req,res)=>{res.setHeader('Connection','close');const chunks=[];for await(const chunk of req)chunks.push(chunk);const bytes=Buffer.concat(chunks);
 if(req.url==='/form'){res.setHeader('content-type','text/html');res.end(html());return;}
 if(req.url==='/confirmation'){res.setHeader('content-type','text/html');res.end(confirmation);return;}
 if(req.url.startsWith('/upload/')){const key=decodeURIComponent(req.url.slice(8));const d=documents.find(d=>d.key===key);assert(d);const count=counts.get(key)??0;assert(count<(interruption==='recover-process-empty'?2:1));counts.set(key,count+1);assert.equal(createHash('sha256').update(bytes).digest('hex'),d.sha256);retained.add(key);uploads++;res.end('{}');return;}
 if(req.url==='/submit'){assert.equal(uploads,interruption==='recover-process-empty'?4:2);assert.equal(submits++,0);const body=JSON.parse(bytes);assert.equal(body.application,app);assert.deepEqual(body.values,identity.fields.map(f=>f.answerType==='BOOLEAN'?f.booleanValue:f.textValue));if(interruption==='lost-submission-response'){res.destroy();return;}res.end('{}');return;}
 res.writeHead(404);res.end();
});await new Promise(r=>server.listen(0,'127.0.0.1',r));const employer=`http://127.0.0.1:${server.address().port}`;
const environment={CAREEROS_API_URL:api,CAREEROS_APPLICATION_ID:String(app),CAREEROS_SUPERVISED_CONTINUATION:'true',CAREEROS_PROVIDER_UPLOAD_OPERATION_ID:identity.uploadOperationId,CAREEROS_APPLICATION_EXECUTION_OPERATION_ID:operation.id,CAREEROS_SESSION_ID:String(identity.sessionId),CAREEROS_SNAPSHOT_ID:String(identity.snapshotId),CAREEROS_PREPARATION_APPROVAL_ID:String(identity.preparationApprovalId),CAREEROS_EXECUTION_AUTHORIZATION_ID:String(identity.executionAuthorizationId),CAREEROS_APPROVED_FIELD_PLAN_ID:String(identity.approvedFieldPlanId),CAREEROS_APPROVED_PLAN_HASH:identity.planHash,CAREEROS_MATERIAL_UPLOADS:identity.materials.map(m=>[m.materialId,m.materialType,m.externalId].join('|')).join(';')};
const launch=interrupt=>{const child=spawn(process.execPath,[fileURLToPath(new URL('./greenhouse-fixture-worker.mjs',import.meta.url))],{stdio:['pipe','inherit','inherit','ipc']});console.log('WORKER_PID:'+child.pid);children.add(child);child.on('message',m=>{if(m.workerResult)receipts.set(child.pid,m);});child.once('exit',()=>children.delete(child));child.stdin.end(JSON.stringify({url,api,employer,environment,interrupt,stopStage:interruption==='after-fields'?'UPLOADING_DOCUMENTS':'UPLOADS_VERIFIED'})+'\n');return child;};
// A killed fixture worker cannot run finally; close only its observed child browser processes.
const stopWorker=async child=>{
 const rows=execFileSync('ps',['-axo','pid,ppid,command'],{encoding:'utf8'}).split('\n').map(line=>line.trim().split(/\s+/,3));const descendants=new Set([child.pid]);
 for(let n=0;n<8;n++)for(const row of rows)if(descendants.has(Number(row[1])))descendants.add(Number(row[0]));
 const exited=new Promise(resolve=>child.once('exit',(_code,signal)=>resolve(signal)));child.kill('SIGKILL');const signal=await exited;
 for(const row of rows)if(Number(row[0])!==child.pid&&descendants.has(Number(row[0]))){try{process.kill(Number(row[0]),'SIGTERM');}catch(error){if(error.code!=='ESRCH')throw error;}}
 return signal;
};
try{
 if(interruption==='after-fields'){
  const first=launch(true);await new Promise((resolve,reject)=>{first.once('message',m=>m.checkpoint==='UPLOADING_DOCUMENTS'?resolve():reject(new Error('Wrong field checkpoint')));first.once('exit',code=>reject(new Error('Premature exit '+code)));});assert.equal(await stopWorker(first),'SIGKILL');assert.equal(uploads,0);assert.equal(submits,0);await request(`/api/applications/${app}/needs-you/provider-upload/operations/${identity.uploadOperationId}/failed`,{});const retry=launch(false);assert.notEqual(await new Promise(r=>retry.once('exit',r)),0);assert.equal((await request(`/api/applications/${app}/execution/operations`)).canResume,false);stoppedForAssistance=true;
 }else if(interruption?.startsWith('recover-process')){const first=launch(true);await new Promise((resolve,reject)=>{first.once('message',m=>m.checkpoint==='UPLOADS_VERIFIED'?resolve():reject(new Error('Wrong checkpoint')));first.once('exit',code=>reject(new Error('Premature exit '+code)));});assert.equal(await stopWorker(first),'SIGKILL');assert.equal(submits,0);await request(`/api/applications/${app}/needs-you/provider-upload/operations/${identity.uploadOperationId}/failed`,{});recovering=true;const next=launch(false);assert.notEqual(next.pid,first.pid);
 if(['recover-process-ambiguous','recover-process-pending','recover-process-rejected'].includes(interruption)){
  let task;for(let n=0;n<200;n++){task=(await request(`/api/applications/${app}/human-review`)).find(t=>t.explanation.startsWith('Check attachment:'));if(task)break;await new Promise(r=>setTimeout(r,100));}assert(task,'An actionable attachment task must exist');assert.equal(submits,0);assert.equal(uploads,2);await stopWorker(next);await request(`/api/applications/${app}/needs-you/provider-upload/operations/${identity.uploadOperationId}/failed`,{});stoppedForAssistance=true;
 }else assert.equal(await new Promise(r=>next.once('exit',r)),0);}
 else{const child=launch(false);const status=await new Promise(r=>child.once('exit',r));const receipt=receipts.get(child.pid);assert.deepEqual(receipt,{workerResult:'completed',operationId:operation.id,operationState:interruption==='lost-submission-response'?'INDETERMINATE':'CONFIRMED'});assert.equal(status,0,'The worker must persist and report its exact disposition before exiting');}
 assert.equal(uploads,interruption==='after-fields'?0:interruption==='recover-process-empty'?4:2);assert.equal(submits,stoppedForAssistance?0:1);const root=await request(`/api/applications/${app}/execution/operations`);assert.equal(root.id,operation.id);
 if(stoppedForAssistance){assert.equal(root.state,'INDETERMINATE');}
 else if(interruption==='lost-submission-response'){assert.equal(root.state,'INDETERMINATE');assert.equal(root.canResume,false);const retry=launch(false);assert.notEqual(await new Promise(r=>retry.once('exit',r)),0);assert.equal(submits,1);}
 else assert.equal(root.state,'CONFIRMED');
 assert.equal(escaped,0);console.log('VERIFIED_REGISTERED_GREENHOUSE_PRODUCTION_JOURNEY');
}finally{for(const child of children)child.kill('SIGKILL');server.closeAllConnections();await new Promise(r=>server.close(r));}

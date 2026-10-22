// Synthetic employer only: current approvals -> existing scoped worker -> verified uploads -> review.
import assert from 'node:assert/strict';
import {createRequire} from 'node:module';
import {CareerOsClient} from '../careeros-worker/dist/backend/CareerOsClient.js';
import {GenericHtmlAdapter} from '../careeros-worker/dist/adapters/GenericHtmlAdapter.js';
import {observeAshbyUploadCompletion} from '../careeros-worker/dist/adapters/AshbyUploadCompletionDiagnostic.js';
import {startWorker} from '../careeros-worker/dist/index.js';
const {chromium}=createRequire(new URL('../careeros-worker/package.json',import.meta.url))('playwright');
const [port,appText]=process.argv.slice(2),app=Number(appText),api=`http://127.0.0.1:${port}`,prefix=`/api/applications/${app}`,client=new CareerOsClient(api);
const request=async(path,body)=>{const r=await fetch(api+path,{method:body===undefined?'GET':'POST',headers:{'content-type':'application/json'},body:body===undefined?undefined:JSON.stringify(body)});assert(r.ok,`${path}: ${r.status} ${r.ok?'':await r.text()}`);return r.status===204?null:r.json();};
const review=await request(`${prefix}/question-review`);assert.match(review.company,/^Synthetic 176 /);assert.equal(review.approved,7);
const decision=await request(`${prefix}/continuation`),scope=await request(`${prefix}/automation/preparation-approval`);
assert.equal(decision.action,'CONTINUE_APPLICATION');
const documents=decision.materials.filter(m=>m.ready&&m.id).map(m=>({id:m.id,filename:m.filename}));assert.equal(documents.length,2);
const denied=await fetch(api+`${prefix}/preparation/workflow/continue-answers`,{method:'POST',headers:{'content-type':'application/json'},body:JSON.stringify({expectedPlanHash:scope.currentPlanHash,acknowledged:true,prepareDocuments:true,documents:[{...documents[0],filename:'changed.pdf'}]})});assert.equal(denied.status,400);
const started=await request(`${prefix}/preparation/workflow/continue-answers`,{expectedPlanHash:scope.currentPlanHash,acknowledged:true,prepareDocuments:true,documents});
const approval=await request(`${prefix}/automation/preparation-approval`),plan=await request(`${prefix}/automation/preparation-plan`),operation=await request(`${prefix}/needs-you/provider-upload/operations`);
assert.equal(operation.state,'DISPATCHED');assert.notEqual(approval.approvalId,scope.approvalId);
const questions=await client.getSnapshotQuestions(app,plan.snapshotId),required=plan.items.filter(i=>i.kind==='QUESTION'&&i.required),materials=plan.items.filter(i=>i.kind==='UPLOAD');
const url='https://jobs.ashbyhq.com/upload-fixture/requisition',native=new GenericHtmlAdapter(),map=id=>id.includes(':')?id:'id:'+id;
let worker,failure,session,page;const browsers=[],uploads=new Map();let headed=0;
const adapter={provider:'ASHBY',canHandle:u=>u.toString()===url,capabilities:{...native.capabilities,
 observation:{openApplicationForm:native.openApplicationForm.bind(native),inspectIdentity:async p=>{assert.equal(p.url(),url);assert.equal(await p.locator('form').getAttribute('data-app'),String(app));return {normalizedFormUrl:url,externalFormKey:'ashby:upload-fixture:requisition'};},collectObservation:async()=>({questions,materialRequirements:materials.map(m=>({externalFieldId:m.externalId,materialType:m.inputType.replace('UPLOAD_',''),required:m.required,acceptTypes:'.pdf'}))})},
 fieldPreparation:{openApplicationForm:native.openApplicationForm.bind(native),prepareFields:(p,f)=>native.prepareFields(p,f.map(i=>({...i,externalId:map(i.externalId)})))},
 requiredStateVerification:{inspectRequiredState:async(p,ids,optional)=>{const mapped=ids.map(map),state=await native.inspectRequiredState(p,mapped,optional);return {...state,controls:state.controls.map(c=>({...c,externalId:ids[mapped.indexOf(c.externalId)]??c.externalId}))};}},
 singleFileUpload:{openApplicationForm:native.openApplicationForm.bind(native),inspectFileControl:(p,id)=>native.inspectFileControl(p,map(id)),prepareSingleFile:async(p,id,payload)=>{
  assert(!uploads.has(id),'Never repeat an upload');const input=p.locator(`[id="${id}"]`);
  const diagnostic=await observeAshbyUploadCompletion(p,input,async()=>{await input.setInputFiles(payload);const button=p.locator(`[data-upload-for="${id}"]`);if(await button.count())await button.click();},2000);
  assert.equal(diagnostic.outcome,'PROVIDER_ACCEPTED');assert.equal(await input.locator('..').innerText().then(t=>t.includes(payload.name)),true);uploads.set(id,payload.name);
  return {result:{status:'INTERACTION_COMPLETED_PENDING_PROVIDER_VERIFICATION',interactionAttempted:true,safeMessage:'Synthetic visible attachment completed'},diagnostic};
 }}
}};
const html=`<form data-app="${app}">${required.map((q,i)=>`<label for="${q.externalId.replace(/^id:/,'')}">Question ${i}</label><input id="${q.externalId.replace(/^id:/,'')}" type="${q.inputType==='BOOLEAN'?'checkbox':'text'}" required>`).join('')}${materials.map((m,i)=>`<div data-testid="${i?'cover':'resume'}-widget"><input type="file" id="${m.externalId}" accept=".pdf">${i?`<button type="button" data-upload-for="${m.externalId}">Upload</button>`:''}</div>`).join('')}${[0,1,2].map(i=>`<select id="survey-${i}"><option value="">Optional</option><option value="1">Choice</option></select>`).join('')}<button type="button" onclick="window.submitClicks++">Submit application</button></form><script>window.submitClicks=0;document.querySelectorAll('input[type=file]').forEach(input=>{const finish=()=>{const widget=input.parentElement;widget.querySelector('button')?.remove();const name=document.createElement('span');name.textContent=input.files[0].name;widget.append(name);};const button=input.parentElement.querySelector('button');if(button)button.onclick=finish;else input.onchange=finish;});</script>`;
try{
 worker=startWorker({CAREEROS_API_URL:api,CAREEROS_APPLICATION_ID:String(app),CAREEROS_SUPERVISED_CONTINUATION:'true',CAREEROS_PROVIDER_UPLOAD_OPERATION_ID:operation.id,CAREEROS_SESSION_ID:String(approval.sessionId),CAREEROS_SNAPSHOT_ID:String(plan.snapshotId),CAREEROS_PREPARATION_APPROVAL_ID:String(approval.approvalId),CAREEROS_EXECUTION_AUTHORIZATION_ID:String(started.executionAuthorizationId),CAREEROS_APPROVED_FIELD_PLAN_ID:String(started.approvedFieldPlanId),CAREEROS_APPROVED_PLAN_HASH:approval.approvedPlanHash,CAREEROS_MATERIAL_UPLOADS:materials.map(m=>`${m.artifactId}|${m.inputType.replace('UPLOAD_','')}|${m.externalId}`).join(';')},{client,adapters:[adapter],launchBrowser:async()=>{
  const isHeaded=browsers.length>0;if(isHeaded)headed++;const browser=await chromium.launch({headless:!isHeaded});browsers.push(browser);const create=browser.newContext.bind(browser);browser.newContext=async(...args)=>{const c=await create(...args);await c.route('**/*',r=>r.request().method()==='GET'&&r.request().url()===url?r.fulfill({contentType:'text/html',body:html}):r.abort());c.on('page',p=>{if(isHeaded)page=p;});return c;};return browser;
 }});void worker.catch(e=>{failure=e;console.error('Prepared fixture worker:',e,e.cause);});
 for(let i=0;i<200;i++){if(failure)throw failure;session=await request(`${prefix}/supervised-browser-session`);if(session)break;await new Promise(r=>setTimeout(r,100));}assert(session);assert.equal(headed,0);
 await request(`/api/supervised-browser-sessions/${session.sessionId}/controller/presence`,{applicationId:app});await request(`/api/supervised-browser-sessions/${session.sessionId}/controller/decision`,{applicationId:app,accepted:true});
 let task;for(let i=0;i<300;i++){if(failure)throw failure;await request(`/api/supervised-browser-sessions/${session.sessionId}/controller/presence`,{applicationId:app});task=(await request(`${prefix}/human-review`)).find(t=>t.category==='FINAL_APPLICATION_REVIEW'&&t.state!=='RESOLVED'&&t.supervisedBrowserSessionId===session.sessionId);if(task&&(await client.getSupervisedBrowserSession(session.sessionId)).state==='WAITING_FOR_HUMAN')break;await new Promise(r=>setTimeout(r,100));}
 assert(task,'Must pause for review after prepared answers and completed attachments');assert.equal(headed,1);assert.equal(uploads.size,2);
 for(const q of required){const input=page.locator(`[id="${q.externalId.replace(/^id:/,'')}"]`);if(q.inputType==='BOOLEAN')assert.equal(await input.isChecked(),q.safeValue==='true');else assert.equal(await input.inputValue(),q.safeValue);}
 for(let i=0;i<3;i++)assert.equal(await page.locator(`#survey-${i}`).inputValue(),'');assert.equal(await page.evaluate(()=>window.submitClicks),0);
 await client.setSupervisedBrowserSessionState(session.sessionId,'CANCELLED');await worker.catch(e=>assert.match(e.message,/cancel|ended/i));console.log('VERIFIED_PREPARED_SUPERVISED_APPLICATION');
}finally{if(session)await client.setSupervisedBrowserSessionState(session.sessionId,'CANCELLED').catch(()=>{});for(const b of browsers)await b.close();await worker?.catch(()=>{});}

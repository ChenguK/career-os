// Synthetic employer only: current approvals -> existing scoped worker -> verified uploads -> review.
import assert from 'node:assert/strict';
import {spawn} from 'node:child_process';
import {fileURLToPath} from 'node:url';
import path from 'node:path';
import {createHash} from 'node:crypto';
import {createRequire} from 'node:module';
import {CareerOsClient} from '../careeros-worker/dist/backend/CareerOsClient.js';
import {GenericHtmlAdapter} from '../careeros-worker/dist/adapters/GenericHtmlAdapter.js';
import {observeAshbyUploadCompletion} from '../careeros-worker/dist/adapters/AshbyUploadCompletionDiagnostic.js';
import {startWorker} from '../careeros-worker/dist/index.js';
const {chromium}=createRequire(new URL('../careeros-worker/package.json',import.meta.url))('playwright');
const [port,appText]=process.argv.slice(2),app=Number(appText),api=`http://127.0.0.1:${port}`,prefix=`/api/applications/${app}`,client=new CareerOsClient(api);
const request=async(path,body)=>{const r=await fetch(api+path,{method:body===undefined?'GET':'POST',headers:{'content-type':'application/json'},body:body===undefined?undefined:JSON.stringify(body)});assert(r.ok,`${path}: ${r.status} ${r.ok?'':await r.text()}`);const responseBody=await r.text();return responseBody?JSON.parse(responseBody):null;};
const review=await request(`${prefix}/question-review`);assert.match(review.company,/^Synthetic 176 /);assert.equal(review.approved,7);
const decision=await request(`${prefix}/continuation`),scope=await request(`${prefix}/automation/preparation-approval`);
assert.equal(decision.action,'CONTINUE_APPLICATION');
const documents=decision.materials.filter(m=>m.ready&&m.id).map(m=>({id:m.id,filename:m.filename}));assert.equal(documents.length,2);
const denied=await fetch(api+`${prefix}/preparation/workflow/continue-answers`,{method:'POST',headers:{'content-type':'application/json'},body:JSON.stringify({expectedPlanHash:scope.currentPlanHash,acknowledged:true,prepareDocuments:true,documents:[{...documents[0],filename:'changed.pdf'}]})});assert.equal(denied.status,400);
const root=path.dirname(path.dirname(fileURLToPath(import.meta.url))),ui='http://127.0.0.1:5194';
const vite=spawn(process.execPath,[path.join(root,'frontend/node_modules/vite/bin/vite.js'),'--host','127.0.0.1','--port','5194','--strictPort'],{cwd:path.join(root,'frontend'),stdio:'ignore'});
let controllerBrowser,controller,started;
let worker,failure,session,page;const browsers=[],uploads=new Map();let headed=0,preparedFocus=0,sessionLoaderUsed=false;
try{
for(let i=0;i<100;i++){try{if((await fetch(ui)).ok)break;}catch{}await new Promise(r=>setTimeout(r,100));}
controllerBrowser=await chromium.launch({headless:false});const context=await controllerBrowser.newContext({viewport:{width:420,height:680}});
await context.route('**/*',r=>new URL(r.request().url()).hostname==='127.0.0.1'?r.continue():r.abort());
await context.route(url=>url.pathname.startsWith('/api/'),async route=>{const req=route.request(),url=new URL(req.url());
 if(req.method()!=='GET')assert(/\/preparation\/workflow\/continue-answers$|\/controller\/(presence|decision|absence)$|\/human-finalization\/\d+\/(consent|outcome|feedback)$|\/commands\/(cancel|focus)$|\/human-review\/reconcile$|\/human-review\/\d+\/start$|\/needs-you\/reconcile$/.test(url.pathname),'Unexpected UI mutation '+url.pathname);
 if(url.pathname.endsWith('/needs-you-queue/completion'))return route.fulfill({json:[]});
 if(url.pathname.endsWith('/needs-you')||url.pathname.endsWith('/needs-you/reconcile'))return route.fulfill({json:{applicationId:app,company:review.company,role:'Synthetic Engineer',items:[],questionsComplete:true,nextBoundary:await request(`${prefix}/preparation/next-boundary`),continuation:await request(`${prefix}/continuation`),coverLetter:{selected:true,deliveryFilename:documents[1].filename}}});
 if(url.pathname.endsWith('/resume-selection'))return route.fulfill({json:{selectedMaterialId:documents[0].id,choices:[{id:documents[0].id,filename:documents[0].filename}]}});
 const response=await fetch(api+url.pathname+url.search,{method:req.method(),headers:{'content-type':'application/json'},body:req.postData()??undefined});const body=await response.text();if(url.pathname.endsWith('/preparation/workflow/continue-answers')&&req.method()==='POST'){if(response.ok)started=JSON.parse(body);else console.error('Synthetic preparation rejected:',response.status,body);}await route.fulfill({status:response.status,contentType:'application/json',body});
});
controller=await context.newPage();controller.on('pageerror',e=>console.error('Synthetic controller:',e.message));controller.setDefaultTimeout(30000);await controller.goto(`${ui}/human-review-controller?applicationId=${app}`);
await controller.getByRole('button',{name:'Continue to pre-filled application',exact:true}).click();
for(let i=0;i<200&&!started;i++)await new Promise(r=>setTimeout(r,50));assert(started,'The single visible continuation must authorize preparation');console.error('Prepared fixture: one-click authorization accepted');
assert.equal(await controller.getByRole('button',{name:'Authorize Preparation',exact:true}).count(),0);
const approval=await request(`${prefix}/automation/preparation-approval`),plan=await request(`${prefix}/automation/preparation-plan`),operation=await request(`${prefix}/needs-you/provider-upload/operations`);
assert.equal(operation.state,'DISPATCHED');assert.notEqual(approval.approvalId,scope.approvalId);
const questions=await client.getSnapshotQuestions(app,plan.snapshotId),required=plan.items.filter(i=>i.kind==='QUESTION'&&i.required),materials=plan.items.filter(i=>i.kind==='UPLOAD');
// Change only an optional survey outside the authorized field plan; never its applicant answer.
const excludedSurvey=questions.find(q=>q.context?.classification==='SURVEY'&&!q.required&&q.options.length&&!plan.items.some(i=>i.externalId===q.externalQuestionId&&i.required));
assert(excludedSurvey,'Fixture requires an optional survey');
const currentQuestions=questions.map(q=>q===excludedSurvey?{...q,options:q.options.map((o,i)=>i===0?{...o,value:o.value+'-fixture-variation'}:o)}:q);
const url='https://jobs.ashbyhq.com/upload-fixture/requisition',navigationUrl='https://jobs.ashbyhq.com/controlled-fixture/requisition',native=new GenericHtmlAdapter(),map=id=>id.includes(':')?id:'id:'+id;
const inspection={safetyContractVersion:'NON_APPLICATION_CHANGING_OBSERVATION_V1',navigationUrl:()=>navigationUrl,equivalentDestination:(a,b)=>[url,navigationUrl].includes(a)&&b===url,providerDataRequest:u=>[url,navigationUrl].includes(u),inspectEnvironment:async()=> 'AVAILABLE',ensureApplicationView:async p=>{await p.locator('form').waitFor();},awaitForm:async p=>{await p.locator('input[required]').first().waitFor();},verifyInspectionRequests:async()=>{},inspectIdentity:async()=>({normalizedFormUrl:url,externalFormKey:'ashby:upload-fixture:requisition'}),collectObservation:async()=>({questions:currentQuestions,materialRequirements:materials.map(m=>({externalFieldId:m.externalId,materialType:m.inputType.replace('UPLOAD_',''),required:m.required,acceptTypes:'.pdf'}))})};
const adapter={provider:'ASHBY',canHandle:u=>[url,navigationUrl].includes(u.toString()),capabilities:{...native.capabilities,readOnlyObservation:{...inspection,inspectionSession:authorized=>{assert.equal(authorized,url);sessionLoaderUsed=true;return inspection;},awaitForm:async()=>{throw new Error('Session loader was not selected');}},
 observation:{openApplicationForm:native.openApplicationForm.bind(native),inspectIdentity:async p=>{assert([url,navigationUrl].includes(p.url()));assert.equal(await p.locator('form').getAttribute('data-app'),String(app));return {normalizedFormUrl:url,externalFormKey:'ashby:upload-fixture:requisition'};},collectObservation:async()=>({questions:currentQuestions,materialRequirements:materials.map(m=>({externalFieldId:m.externalId,materialType:m.inputType.replace('UPLOAD_',''),required:m.required,acceptTypes:'.pdf'}))})},
 fieldPreparation:{openApplicationForm:native.openApplicationForm.bind(native),prepareFields:(p,f)=>{assert(!f.some(i=>i.externalId===excludedSurvey.externalQuestionId),"Excluded survey must never be executed");return native.prepareFields(p,f.map(i=>({...i,externalId:map(i.externalId)})));}},
 requiredStateVerification:{inspectRequiredState:async(p,ids,optional)=>{const mapped=ids.map(map),state=await native.inspectRequiredState(p,mapped,optional);return {...state,controls:state.controls.map(c=>({...c,externalId:ids[mapped.indexOf(c.externalId)]??c.externalId}))};}},
 submission:{submissionSupported:true,observeManualSubmission:async(p,signal)=>{await p.locator(`[data-confirmed-application="${app}"]`).waitFor({timeout:90000});if(signal.aborted)throw new Error('Session ended');return {interactionAttempted:true,outcome:'ACCEPTED',confirmationStatePresent:true,providerSubmissionReferenceHash:createHash('sha256').update(await p.locator(`[data-confirmed-application="${app}"]`).innerText()).digest('hex'),safeMessage:'Application-specific synthetic confirmation observed'};}},
 singleFileUpload:{openApplicationForm:native.openApplicationForm.bind(native),inspectFileControl:(p,id)=>native.inspectFileControl(p,map(id)),prepareSingleFile:async(p,id,payload)=>{
  assert(!uploads.has(id),'Never repeat an upload');const input=p.locator(`[id="${id}"]`);
  const diagnostic=await observeAshbyUploadCompletion(p,input,async()=>{await input.setInputFiles(payload);const button=p.locator(`[data-upload-for="${id}"]`);if(await button.count())await button.click();},2000);
  assert.equal(diagnostic.outcome,'PROVIDER_ACCEPTED');assert.equal(await input.locator('..').innerText().then(t=>t.includes(payload.name)),true);uploads.set(id,payload.name);
  return {result:{status:'INTERACTION_COMPLETED_PENDING_PROVIDER_VERIFICATION',interactionAttempted:true,safeMessage:'Synthetic visible attachment completed'},diagnostic};
 }}
}};
const html=`<form data-app="${app}">${required.map((q,i)=>`<label for="${q.externalId.replace(/^id:/,'')}">Question ${i}</label><input id="${q.externalId.replace(/^id:/,'')}" type="${q.inputType==='BOOLEAN'?'checkbox':'text'}" required>`).join('')}${materials.map((m,i)=>`<div data-testid="${i?'cover':'resume'}-widget"><input type="file" id="${m.externalId}" accept=".pdf">${i?`<button type="button" data-upload-for="${m.externalId}">Upload</button>`:''}</div>`).join('')}${[0,1,2].map(i=>`<select id="survey-${i}"><option value="">Optional</option><option value="1">Choice</option></select>`).join('')}<button type="button" onclick="window.submitClicks++;document.body.innerHTML='<h1 data-confirmed-application=${app}>Application ${app} received</h1>'">Submit application</button></form><script>window.submitClicks=0;document.querySelectorAll('input[type=file]').forEach(input=>{const finish=()=>{const widget=input.parentElement;widget.querySelector('button')?.remove();const name=document.createElement('span');name.textContent=input.files[0].name;widget.append(name);};const button=input.parentElement.querySelector('button');if(button)button.onclick=finish;else input.onchange=finish;});</script>`;
 worker=startWorker({CAREEROS_API_URL:api,CAREEROS_APPLICATION_ID:String(app),CAREEROS_SUPERVISED_CONTINUATION:'true',CAREEROS_PROVIDER_UPLOAD_OPERATION_ID:operation.id,CAREEROS_SESSION_ID:String(approval.sessionId),CAREEROS_SNAPSHOT_ID:String(plan.snapshotId),CAREEROS_PREPARATION_APPROVAL_ID:String(approval.approvalId),CAREEROS_EXECUTION_AUTHORIZATION_ID:String(started.executionAuthorizationId),CAREEROS_APPROVED_FIELD_PLAN_ID:String(started.approvedFieldPlanId),CAREEROS_APPROVED_PLAN_HASH:approval.approvedPlanHash,CAREEROS_MATERIAL_UPLOADS:materials.map(m=>`${m.artifactId}|${m.inputType.replace('UPLOAD_','')}|${m.externalId}`).join(';')},{client,adapters:[adapter],launchBrowser:async()=>{
  const isHeaded=browsers.length>0;if(isHeaded)headed++;const browser=await chromium.launch({headless:!isHeaded});browsers.push(browser);const create=browser.newContext.bind(browser);browser.newContext=async(...args)=>{const c=await create(...args);await c.route('**/*',r=>r.request().method()==='GET'&&[url,navigationUrl].includes(r.request().url())?r.fulfill({contentType:'text/html',body:html}):r.abort());c.on('page',p=>{if(isHeaded){page=p;const focus=p.bringToFront.bind(p);p.bringToFront=async()=>{preparedFocus++;await focus();};}});return c;};return browser;
 }});void worker.catch(e=>{failure=e;if(!/cancel|ended/i.test(e.message))console.error('Prepared fixture worker:',e.message);});
 for(let i=0;i<200;i++){if(failure)throw failure;session=await request(`${prefix}/supervised-browser-session`);if(session)break;await new Promise(r=>setTimeout(r,100));}assert(session);assert.equal(headed,0);
 // The UI continuation click also accepts readiness; no second consent in the fixture.
 let task;for(let i=0;i<300;i++){if(failure)throw failure;await request(`/api/supervised-browser-sessions/${session.sessionId}/controller/presence`,{applicationId:app});task=(await request(`${prefix}/human-review`)).find(t=>t.externalControlId==='HUMAN_FINALIZATION'&&t.state!=='RESOLVED'&&t.supervisedBrowserSessionId===session.sessionId);if(task&&(await client.getSupervisedBrowserSession(session.sessionId)).state==='WAITING_FOR_HUMAN')break;await new Promise(r=>setTimeout(r,100));}
 console.error('Prepared fixture: checking prepared review');assert(task,'Must pause for review after prepared answers and completed attachments');assert.equal(headed,1);assert.equal(preparedFocus,1);assert.equal(sessionLoaderUsed,true);assert.equal(uploads.size,2);
 for(const q of required){const input=page.locator(`[id="${q.externalId.replace(/^id:/,'')}"]`);if(q.inputType==='BOOLEAN')assert.equal(await input.isChecked(),q.safeValue==='true');else assert.equal(await input.inputValue(),q.safeValue);}
 for(let i=0;i<3;i++)assert.equal(await page.locator(`#survey-${i}`).inputValue(),'');assert.equal(await page.evaluate(()=>window.submitClicks),0);
 await controller.getByRole('heading',{name:'Review your pre-filled application',exact:true}).waitFor();console.error('Prepared fixture: review controller ready');assert(await controller.evaluate(()=>innerWidth===420&&innerHeight===680&&document.documentElement.scrollWidth<=innerWidth));
 assert.equal(await controller.getByRole('button',{name:'Authorize Preparation',exact:true}).count(),0);
 if(process.argv[4]==='preparation-only'){assert.equal((await client.getHumanFinalization(app)).finalSubmissionConsent,false);assert.equal(await page.evaluate(()=>window.submitClicks),0);await client.setSupervisedBrowserSessionState(session.sessionId,'CANCELLED');await worker.catch(e=>assert.match(e.message,/cancel|ended/i));console.log('VERIFIED_PREPARED_SUPERVISED_APPLICATION');}else{
 const boundary=await client.getHumanFinalization(app);assert.equal(boundary.finalSubmissionConsent,false);
 await controller.getByRole('textbox',{name:'Comments or problems (optional)'}).fill('Synthetic prepared review completed; attachments verified.');
 await controller.getByRole('button',{name:'Save comment',exact:true}).click();await controller.getByText('Your comment was saved in CareerOS.',{exact:true}).waitFor();
 await controller.getByRole('button',{name:"I'm ready to submit myself",exact:true}).click();
 for(let i=0;i<100&&!(await client.getHumanFinalization(app)).finalSubmissionConsent;i++)await new Promise(r=>setTimeout(r,50));
 assert.equal((await client.getHumanFinalization(app)).finalSubmissionConsent,true);
 await page.getByRole('button',{name:'Submit application',exact:true}).click();await page.locator(`[data-confirmed-application="${app}"]`).waitFor();
 assert.equal(await page.evaluate(()=>window.submitClicks),1);
 for(let i=0;i<100&&(await client.getHumanFinalization(app)).observedConfirmation!=='ACCEPTED';i++)await new Promise(r=>setTimeout(r,50));
 assert.equal((await client.getHumanFinalization(app)).observedConfirmation,'ACCEPTED');
 await controller.getByRole('heading',{name:'Activity complete',exact:true}).waitFor();
 await worker.catch(e=>assert.match(e.message,/cancel|ended/i));
 assert.equal((await client.getHumanFinalization(app)).state,'USER_CONFIRMED_SUBMITTED');
 assert.equal((await client.getHumanFinalization(app)).outcomeProvenance,'PROVIDER_OBSERVATION');
 assert.equal((await client.getSupervisedBrowserSession(session.sessionId)).active,false);
 assert.equal(browsers.at(-1).isConnected(),false);assert(!controller.isClosed());
 console.log('VERIFIED_PREPARED_SUPERVISED_APPLICATION');
}
}finally{if(session)await client.setSupervisedBrowserSessionState(session.sessionId,'CANCELLED').catch(()=>{});for(const b of browsers)await b.close();await worker?.catch(()=>{});await controllerBrowser?.close();vite.kill('SIGTERM');}

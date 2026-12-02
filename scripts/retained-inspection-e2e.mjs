import assert from 'node:assert/strict';
import {chromium} from '../careeros-worker/node_modules/playwright/index.mjs';
import {runApplication} from '../careeros-worker/dist/worker.js';
import {GenericHtmlAdapter} from '../careeros-worker/dist/adapters/GenericHtmlAdapter.js';
import {CareerOsClient} from '../careeros-worker/dist/backend/CareerOsClient.js';

const [port,application,preparation]=process.argv.slice(2).map(Number);
assert([port,application,preparation].every(Number.isSafeInteger));
const mode=process.argv[5]??"verification";
const api=`http://127.0.0.1:${port}`;
const ui='http://localhost:5173';
const source='https://inspection-fixture.example/application';
const client=new CareerOsClient(api);
const saved=await client.getPreparation(application);
assert.equal(saved.session.id,preparation);
assert.match(saved.jobIdentity.company,/^Synthetic failed observation /);
assert.equal(saved.session.normalizedFormUrl,source);
const escape=value=>value.replaceAll('&','&amp;').replaceAll('<','&lt;').replaceAll('>','&gt;').replaceAll('"','&quot;');
const identity=`<h1>${escape(saved.jobIdentity.title)}</h1><p>${escape(saved.jobIdentity.company)}</p>`;
let employerBrowser,controllerBrowser,controllerContext,controllerPage,task,browserSession,worker,workerOutcome;
let closing=false;
const controllerMutations=[];const launchEvents=[];let visibleLaunches=0;
async function request(path,body){
 const response=await fetch(api+path,body===undefined?undefined:{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(body)});
 assert(response.ok,`Fixture API ${path} returned ${response.status}`);
 return response.status===204?null:response.json();
}
try{
 worker=runApplication(application,{client,adapters:[new GenericHtmlAdapter()],launchBrowser:async options=>{
  if(!options.headless){
   const gate=await client.getSupervisedController(application,browserSession.sessionId);
   assert(gate.present&&gate.accepted&&gate.launchClaimed,'Visible employer browser requires the real connected controller and launch claim');
   assert(controllerPage&&!controllerPage.isClosed());launchEvents.push('CONTROLLER_READY_ACKNOWLEDGED');visibleLaunches++;
  }
  employerBrowser=await chromium.launch({headless:options.headless});
  if(!options.headless)launchEvents.push('VISIBLE_EMPLOYER_OPENED');
  const ownedBrowser=employerBrowser;
  return {newContext:async options=>{
   const context=await ownedBrowser.newContext(options);
   await context.route('**/*',route=>{
    const request=route.request(),url=new URL(request.url());
    assert.equal(url.origin,'https://inspection-fixture.example','Employer requests must stay within the synthetic site');
    if(request.method()==='POST'){
     assert.equal(mode,'journey');assert.equal(url.pathname,'/sign-in');
     return route.fulfill({contentType:'text/html',body:identity+"<script>location.replace('/choose')</script>"});
    }
    assert.equal(request.method(),'GET','The fixture permits no application writes');
    let body=identity;
    if(url.pathname==='/captcha')body='<p>Synthetic verification frame</p>';
    else if(url.pathname==='/login')body+='<form method="post" action="/sign-in"><label>Account<input name="username"></label><label>Password<input name="password" type="password"></label><button>Sign in</button></form>';
    else if(url.pathname==='/choose')body+=`<button type="button" onclick="location.href='/verification'">Apply</button>`;
    else if(url.pathname==='/application'&&mode==='journey')body+='<a href="/login">Continue to employer account</a>';
    else body+=`<iframe title="Verification challenge" src="/captcha"></iframe><button type="button" id="complete-verification" onclick="document.querySelector('iframe').remove();document.querySelector('#application-section').hidden=false">Complete synthetic verification</button><section id="application-section" hidden><form><label for="email">Email</label><input id="email" required></form></section>`;
    return route.fulfill({contentType:'text/html',body});
   });
   return context;
  },isConnected:()=>ownedBrowser.isConnected(),close:()=>ownedBrowser.close(),
 };}},undefined,preparation).then(provider=>({provider}),error=>({error})).then(outcome=>{workerOutcome=outcome;if(outcome.error)console.error('CONTROLLED_WORKER_FAILURE',outcome.error);return outcome;});
 const deadline=Date.now()+45000;
 while(Date.now()<deadline){
  if(workerOutcome?.error)throw workerOutcome.error;
  const tasks=await request(`/api/applications/${application}/human-review`);
  task=tasks.find(value=>value.externalControlId?.startsWith('CAREEROS_READ_ONLY_INSPECTION:INITIAL_OBSERVATION_'));
  if(task)break;
  await new Promise(resolve=>setTimeout(resolve,100));
 }
 assert(task,'A durable retained inspection task must be available');
 browserSession=await request(`/api/applications/${application}/supervised-browser-session`);
 assert.equal(browserSession.preparationSessionId,preparation);
 assert.equal(browserSession.state,'INITIALIZED');
 let employer=employerBrowser.contexts()[0].pages()[0];
 launchEvents.push("CONTROLLER_SESSION_ESTABLISHED");
 assert.equal(employer.url(),source);
 if(mode==='verification')assert.equal(await employer.locator('#email').inputValue(),'');
 controllerBrowser=await chromium.launch({headless:false});
 const context=controllerContext=await controllerBrowser.newContext({viewport:{width:420,height:680}});
 await context.route('**/*',async route=>{
  const req=route.request(),url=new URL(req.url());
  assert.equal(url.origin,ui,'Controller requests must stay within local CareerOS');
  // This committed fixture owns one application; unrelated dry-run queue entries are outside its scope.
  if (url.pathname === '/api/applications/tracker/needs-you-queue/completion') return route.fulfill({json:[]});
  if(!url.pathname.startsWith('/api/'))return route.continue();
  if(req.method()!=='GET'){
   controllerMutations.push(url.pathname);
   assert(!/\/submission|\/uploads|\/execution\//.test(url.pathname),'The controller must not authorize employer execution');
   const applicationPath=url.pathname.match(/^\/api\/applications\/(\d+)/);
   if(applicationPath)assert.equal(Number(applicationPath[1]),application);
  }
  try{
   const response=await route.fetch({url:api+url.pathname+url.search});
   await route.fulfill({response});
  }catch(error){
   if(closing)return;
   throw error;
  }
 });
 const controller=controllerPage=await context.newPage();launchEvents.push("CONTROLLER_OPENED");
 await controller.goto(`${ui}/human-review-controller?applicationId=${application}&taskId=${task.id}`);
 await controller.getByRole('heading',{name:saved.jobIdentity.company,exact:true}).waitFor();
 const open=controller.getByRole('button',{name:'Return to employer browser',exact:true});
 await open.waitFor();
 const revealDeadline=Date.now()+15000;
 while(Date.now()<revealDeadline&&(!visibleLaunches||!employerBrowser.contexts()[0]?.pages()[0]))await new Promise(resolve=>setTimeout(resolve,50));
 assert.equal(visibleLaunches,1);employer=employerBrowser.contexts()[0].pages()[0];await employer.waitForLoadState('domcontentloaded');
 assert.deepEqual(launchEvents,['CONTROLLER_SESSION_ESTABLISHED','CONTROLLER_OPENED','CONTROLLER_READY_ACKNOWLEDGED','VISIBLE_EMPLOYER_OPENED']);
 console.log('VERIFIED_CONTROLLER_BEFORE_EMPLOYER '+launchEvents.join(' -> '));
 await open.click();
 assert.equal(employer.url(),source);
 if(mode==='lost'){
  await employerBrowser.close();
  const outcome=await worker;assert(outcome.error);
  const lost=await client.getSupervisedBrowserSession(browserSession.sessionId);
  assert.equal(lost.state,'FAILED');assert.equal(lost.active,false);
  await controller.getByRole('link',{name:'Review Application',exact:true}).waitFor();
  assert.equal(await controller.getByRole('button',{name:'Continue with CareerOS',exact:true}).count(),0);
  await new Promise(resolve=>setTimeout(resolve,11000));
  assert.equal(controller.isClosed(),false);
  console.log('VERIFIED_RETAINED_INSPECTION_SESSION_LOSS');
 }else{
 if(mode==='journey'){
  await employer.getByRole('link',{name:'Continue to employer account'}).click();
  await employer.getByLabel('Account',{exact:true}).fill('synthetic-user');
  await employer.getByLabel('Password',{exact:true}).fill('synthetic-secret');
  await Promise.all([employer.waitForURL('**/choose'),employer.getByRole('button',{name:'Sign in',exact:true}).click()]);
  await employer.getByRole('button',{name:'Apply',exact:true}).click();
  await employer.locator('#complete-verification').waitFor();
  assert.equal(controller.isClosed(),false);assert.equal(employerBrowser.isConnected(),true);
 }
 const sameContext = employer.context();
 const retainedId = browserSession.sessionId;
 if (mode === 'verification') {
  await controller.getByRole('heading', {name:'Complete employer verification', exact:true}).waitFor();
  const [response] = await Promise.all([
   controller.waitForResponse(response => new URL(response.url()).pathname.endsWith('/commands/hand-back') && response.ok()),
   controller.getByRole('button', {name:'Continue with CareerOS', exact:true}).click(),
  ]);
  const handedBack = await response.json();
  let repeated;
  for (let attempt = 0; attempt < 100; attempt++) {
   repeated = await client.getSupervisedBrowserSession(retainedId);
   if (repeated.commandVersion >= handedBack.commandVersion && repeated.state === 'WAITING_FOR_HUMAN' && repeated.command === 'NONE') break;
   await new Promise(resolve => setTimeout(resolve, 50));
  }
  assert.equal(repeated.command, 'NONE');
  assert(repeated.commandVersion >= handedBack.commandVersion);
  assert.equal(await employer.locator('iframe').count(), 1);
  assert.equal(employer.context(), sameContext);
  assert.equal((await client.getSupervisedBrowserSession(retainedId)).state, 'WAITING_FOR_HUMAN');
 }
 await employer.locator('#complete-verification').click();
 const handback=controller.getByRole('button',{name:'Continue with CareerOS',exact:true});
 try { await handback.click({timeout:10000}); }
 catch (error) { console.error('CONTROLLED_CONTROLLER_STATE', await controller.locator('body').innerText()); console.error('CONTROLLED_WORKER_OUTCOME', workerOutcome); throw error; }
 const outcome=await worker;
 if(outcome.error)throw outcome.error;
 assert.equal(outcome.provider,'GENERIC_HTML');
 assert.equal(employerBrowser.isConnected(),false);
 const ended=await client.getSupervisedBrowserSession(browserSession.sessionId);
 assert.equal(ended.state,'ENDED');
 assert.equal(ended.active,false);
 assert(controllerMutations.some(path=>path.endsWith('/commands/focus')));
 assert(controllerMutations.some(path=>path.endsWith('/commands/hand-back')));
 assert.equal(controller.isClosed(),false);
 console.log('VERIFIED_RETAINED_INSPECTION_CONTROLLER_HAND_BACK');
 }
}finally{
 closing=true;
 if(!browserSession){browserSession=await request(`/api/applications/${application}/supervised-browser-session`).catch(()=>null);if(browserSession&&!task){const tasks=await request(`/api/applications/${application}/human-review`);task=tasks.find(t=>t.externalControlId?.startsWith('CAREEROS_READ_ONLY_INSPECTION:INITIAL_OBSERVATION_'));}}

 await controllerPage?.goto('about:blank').catch(()=>{});
 await controllerContext?.unrouteAll({behavior:'ignoreErrors'});
 if(browserSession){
  const current=await client.getSupervisedBrowserSession(browserSession.sessionId).catch(()=>null);
  if(current?.active&&task)await request(`/api/supervised-browser-sessions/${browserSession.sessionId}/commands/cancel`,{applicationId:application,taskId:task.id}).catch(()=>{});
 }
 await controllerBrowser?.close();
 await employerBrowser?.close();
 if(worker)await worker;
}

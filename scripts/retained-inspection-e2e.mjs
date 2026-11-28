import assert from 'node:assert/strict';
import {chromium} from '../careeros-worker/node_modules/playwright/index.mjs';
import {runApplication} from '../careeros-worker/dist/worker.js';
import {GenericHtmlAdapter} from '../careeros-worker/dist/adapters/GenericHtmlAdapter.js';
import {CareerOsClient} from '../careeros-worker/dist/backend/CareerOsClient.js';

const [port,application,preparation]=process.argv.slice(2).map(Number);
assert([port,application,preparation].every(Number.isSafeInteger));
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
const controllerMutations=[];
async function request(path,body){
 const response=await fetch(api+path,body===undefined?undefined:{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(body)});
 assert(response.ok,`Fixture API ${path} returned ${response.status}`);
 return response.status===204?null:response.json();
}
try{
 employerBrowser=await chromium.launch({headless:false});
 worker=runApplication(application,{client,adapters:[new GenericHtmlAdapter()],launchBrowser:async()=>({
  newContext:async options=>{
   const context=await employerBrowser.newContext(options);
   await context.route('**/*',route=>{
    const request=route.request(),url=new URL(request.url());
    assert.equal(url.origin,'https://inspection-fixture.example','Employer requests must stay within the synthetic site');
    assert.equal(request.method(),'GET','The verification fixture permits no employer writes');
    return route.fulfill({contentType:'text/html',body:url.pathname==='/captcha'?'<p>Synthetic verification frame</p>':identity+`<iframe title="Verification challenge" src="/captcha"></iframe><button type="button" id="complete-verification" onclick="document.querySelector('iframe').remove();document.querySelector('#application-section').hidden=false">Complete synthetic verification</button><section id="application-section" hidden><form><label for="email">Email</label><input id="email" required></form></section>`});
   });
   return context;
  },isConnected:()=>employerBrowser.isConnected(),close:()=>employerBrowser.close(),
 })},undefined,preparation).then(provider=>({provider}),error=>({error})).then(outcome=>{workerOutcome=outcome;return outcome;});
 const deadline=Date.now()+15000;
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
 assert.equal(browserSession.state,'WAITING_FOR_HUMAN');
 const employer=employerBrowser.contexts()[0].pages()[0];
 assert.equal(employer.url(),source);
 assert.equal(await employer.locator('#email').inputValue(),'');
 controllerBrowser=await chromium.launch({headless:false});
 const context=controllerContext=await controllerBrowser.newContext({viewport:{width:420,height:680}});
 await context.route('**/*',async route=>{
  const req=route.request(),url=new URL(req.url());
  assert.equal(url.origin,ui,'Controller requests must stay within local CareerOS');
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
   if(closing&&/closed|disposed|aborted/i.test(error.message))return;
   throw error;
  }
 });
 const controller=controllerPage=await context.newPage();
 await controller.goto(`${ui}/human-review-controller?applicationId=${application}&taskId=${task.id}`);
 await controller.getByRole('heading',{name:saved.jobIdentity.company,exact:true}).waitFor();
 const open=controller.getByRole('button',{name:'Open Employer Application',exact:true});
 await open.waitFor();
 await open.click();
 assert.equal(employer.url(),source);
 await employer.locator('#complete-verification').click();
 const handback=controller.getByRole('button',{name:'Hand Back to CareerOS',exact:true});
 await handback.click();
 const outcome=await worker;
 if(outcome.error)throw outcome.error;
 assert.equal(outcome.provider,'GENERIC_HTML');
 assert.equal(employerBrowser.isConnected(),false);
 const ended=await client.getSupervisedBrowserSession(browserSession.sessionId);
 assert.equal(ended.state,'ENDED');
 assert.equal(ended.active,false);
 assert(controllerMutations.some(path=>path.endsWith('/commands/focus')));
 assert(controllerMutations.some(path=>path.endsWith('/commands/hand-back')));
 console.log('VERIFIED_RETAINED_INSPECTION_CONTROLLER_HAND_BACK');
}finally{
 closing=true;
 await controllerPage?.goto('about:blank').catch(()=>{});
 await controllerContext?.unrouteAll({behavior:'wait'});
 if(browserSession){
  const current=await client.getSupervisedBrowserSession(browserSession.sessionId).catch(()=>null);
  if(current?.active&&task)await request(`/api/supervised-browser-sessions/${browserSession.sessionId}/commands/cancel`,{applicationId:application,taskId:task.id}).catch(()=>{});
 }
 await controllerBrowser?.close();
 await employerBrowser?.close();
 if(worker)await worker;
}

import {chromium,type Browser} from 'playwright';
import {createServer} from 'node:https';
import {mkdtempSync,readFileSync,rmSync} from 'node:fs';
import {tmpdir} from 'node:os';
import {join} from 'node:path';
import {execFileSync} from 'node:child_process';
import {afterAll,beforeAll,expect,it,vi} from 'vitest';
import {GenericHtmlAdapter} from './adapters/GenericHtmlAdapter.js';
import {runApplication} from './worker.js';
import {ObservationRunFailure} from './ObservationFailure.js';
import type {CareerOsClient,SupervisedBrowserSession} from './backend/CareerOsClient.js';
import {waitForCareerOsCommand} from './continuousSessionWorker.js';
let directory:string,origin:string,server:ReturnType<typeof createServer>;
const requests:{method:string;path:string}[]=[];
beforeAll(async()=>{
 directory=mkdtempSync(join(tmpdir(),'careeros-inspection-assistance-'));
 execFileSync('openssl',['req','-x509','-newkey','rsa:2048','-nodes','-keyout',join(directory,'key'),'-out',join(directory,'cert'),'-days','1','-subj','/CN=localhost'],{stdio:'ignore'});
 server=createServer({key:readFileSync(join(directory,'key')),cert:readFileSync(join(directory,'cert'))},(request,response)=>{
  requests.push({method:request.method??'',path:request.url??''});
  if(request.method==='POST'&&request.url==='/sign-in'){request.resume();response.writeHead(303,{location:'/application'});response.end();return;}
  const identity='<h1>Software Engineer</h1><p>Fixture Company</p>';
  const application='<form id="application"><label>Email<input id="email"></label></form>';
  response.setHeader('content-type','text/html');
  if(request.url==='/control')response.end(identity+'<form><label>Email<input id=email></label><label>Unmapped question<input aria-label="Unmapped question" required></label></form>');
  else if(request.url==='/empty')response.end(identity+'<a href="/application">Open the application</a>');
  else if(request.url==='/manualpopup')response.end(identity+`<button type="button" id="manual">Apply</button><script>document.getElementById('manual').addEventListener('click',()=>window.open('/application','_blank'))</script>`);
  else if(request.url==='/blocked')response.end(identity+`<script>window.openAttempts=0;window.open=()=>{window.openAttempts++;return null}</script><button type="button" onclick="window.open('/application','_blank')">Apply</button><a href="/application">Open the application</a>`);
  else if(request.url==='/popup')response.end(identity+`<button type="button" onclick="window.open('/verification','_blank')">Apply</button>`);
  else if(request.url==='/login')response.end(identity+'<form method="post" action="/sign-in"><input name="username" autocomplete="username"><input name="password" type="password"><button type="submit">Sign in</button></form>');
  else if(request.url==='/verification')response.end(identity+'<iframe title="Verification challenge" src="/captcha"></iframe><button type="button" id="complete-verification" onclick="document.querySelector(\'iframe\').remove();document.querySelector(\'#holder\').hidden=false">Complete synthetic verification</button><section id="holder" hidden>'+application+'</section>');
  else if(request.url==='/unrelated')response.end('<h1>Different job</h1><p>Other Company</p>'+application);
  else if(request.url==='/application')response.end(identity+application);
  else response.end('<p>Synthetic verification frame</p>');
 });
 await new Promise<void>(resolve=>server.listen(0,'127.0.0.1',resolve));
 origin='https://127.0.0.1:'+(server.address() as import('node:net').AddressInfo).port;
});
afterAll(async()=>{await new Promise<void>((resolve,reject)=>server.close(error=>error?reject(error):resolve()));rmSync(directory,{recursive:true,force:true});});

it.each(['verification','popup','login','cancel','lost','mismatch','empty','blocked','manualpopup','control'] as const)('retains and safely settles initial inspection assistance: %s',async mode=>{
 requests.length=0;
 const start=origin+(mode==='control'?'/control':mode==='login'?'/login':mode==='popup'?'/popup':mode==='empty'?'/empty':mode==='blocked'?'/blocked':mode==='manualpopup'?'/manualpopup':'/verification');
 let state:SupervisedBrowserSession['state']='WAITING_FOR_HUMAN';
 let command:SupervisedBrowserSession['command']='NONE';
 let preparationState='INITIALIZED';
 let workerBrowser:Browser|undefined;
 const view=()=>({sessionId:'owned-inspection',applicationId:203,preparationSessionId:202,state,command,commandVersion:1,active:!['ENDED','FAILED','CANCELLED'].includes(state),finalizationState:null});
 const client={
  requireSupervisedController:vi.fn(),getSupervisedController:vi.fn(async()=>({accepted:true,present:true,launchClaimed:false})),claimSupervisedControllerLaunch:vi.fn(),
  getPreparation:vi.fn(async()=>({capability:'INSPECTION',jobIdentity:{company:'Fixture Company',title:'Software Engineer',applicationUrl:start},session:{id:202,applicationId:203,state:preparationState,normalizedFormUrl:start}})),
  getAutomation:vi.fn(async()=>({state:'APPROVED_FOR_PREP',submissionMode:'PREPARE_ONLY'})),
  getLock:vi.fn(async()=>({lockState:'NOT_SUBMITTED'})),
  markOpening:vi.fn(async()=>{preparationState='OPENING';}),markCollectingQuestions:vi.fn(),
  recordObservationProgress:vi.fn(),
  recordObservations:vi.fn(async()=>{preparationState='WAITING_FOR_USER';}),
  recordObservationFailure:vi.fn(async()=>{preparationState='FAILED';}),
  retainObservationAssistance:vi.fn(async()=>{state='WAITING_FOR_HUMAN';return {sessionId:'owned-inspection',taskId:204};}),
  getSupervisedBrowserSession:vi.fn(async()=>view()),
  setSupervisedBrowserSessionState:vi.fn(async(_id:string,next:SupervisedBrowserSession['state'])=>{state=next;return view();}),
  acknowledgeSupervisedBrowserCommand:vi.fn(async()=>{command='NONE';return view();}),
  heartbeatSupervisedBrowserSession:vi.fn(async()=>view()),
  terminateSupervisedBrowserSession:vi.fn(async()=>{if(view().active)state='FAILED';return view();}),
  completeObservationAssistance:vi.fn(async()=>{expect(workerBrowser?.isConnected()).toBe(true);expect(state).toBe('REVALIDATING');state='ENDED';return view();}),
 };
 try{
  workerBrowser=await chromium.launch({headless:process.env.CAREEROS_HEADED_FIXTURE!=='true'});
  const browser=workerBrowser;
  const outcome=runApplication(203,{client:client as unknown as CareerOsClient,adapters:[new GenericHtmlAdapter()],launchBrowser:async()=>({newContext:(options:import('playwright').BrowserContextOptions)=>browser.newContext({...options,ignoreHTTPSErrors:true}),isConnected:()=>browser.isConnected(),close:()=>browser.close()}) as never},undefined,202).catch(error=>error as unknown);
  await vi.waitFor(()=>expect(client.getSupervisedBrowserSession.mock.calls.length).toBeGreaterThanOrEqual(2),{timeout:22000});
  const page=mode==='popup'?browser.contexts()[0].pages().find(page=>page.url()===origin+'/verification')!:browser.contexts()[0].pages()[0];
  expect(page).toBeDefined();
  expect(client.recordObservations).not.toHaveBeenCalled();
  expect(client.retainObservationAssistance).toHaveBeenCalledOnce();
  if(mode==='lost')await browser.close();
  else if(mode==='cancel')command='CANCEL';
  else{
   if(mode==='control'){
    expect(client.retainObservationAssistance).toHaveBeenCalledWith(203,202,'CONTROL',undefined);
    expect(client.recordObservationProgress.mock.calls.some(call=>JSON.stringify(call).includes('Unmapped question'))).toBe(true);
    command='HAND_BACK';
    await vi.waitFor(()=>expect(client.retainObservationAssistance.mock.calls).toHaveLength(2),{timeout:5000});
    expect(client.recordObservations).not.toHaveBeenCalled();
    await page.getByLabel('Unmapped question').evaluate(input=>input.id='verified-question');
   }else if(mode==='manualpopup'){
    for(let attempt=2;attempt<=5;attempt++){
     command='HAND_BACK';
     await vi.waitFor(()=>expect(client.retainObservationAssistance.mock.calls).toHaveLength(attempt),{timeout:5000});
     expect(browser.isConnected()).toBe(true);
    }
    const [popup]=await Promise.all([browser.contexts()[0].waitForEvent('page'),page.locator('#manual').click()]);
    await popup.waitForLoadState('domcontentloaded');
    await vi.waitFor(()=>expect(popup.url()).toBe(origin+'/application'));
   }else if(mode==='empty'||mode==='blocked'){
    expect(await page.evaluate(()=>fetch('/submit',{method:'POST'}).then(()=>true,()=>false))).toBe(false);
    if(mode==='blocked')expect(await page.evaluate(()=>(window as unknown as {openAttempts:number}).openAttempts)).toBe(1);
    expect(browser.contexts()[0].pages()).toHaveLength(1);
    await page.getByRole('link',{name:'Open the application',exact:true}).click();
   }else if(mode==='login'){
    await page.locator('[name=username]').fill('synthetic-user');
    await page.locator('[type=password]').fill('synthetic-secret');
    await Promise.all([page.waitForURL(origin+'/application'),page.getByRole('button',{name:'Sign in',exact:true}).click()]);
   }else if(mode==='mismatch')await page.goto(origin+'/unrelated');
   else await page.locator('#complete-verification').click();
   command='HAND_BACK';
  }
  const result=await outcome;
  if(mode==='control'||mode==='login'||mode==='verification'||mode==='popup'||mode==='empty'||mode==='blocked'||mode==='manualpopup'){
   expect(result).toBe('GENERIC_HTML');
   expect(state).toBe('ENDED');
   expect(client.completeObservationAssistance).toHaveBeenCalledExactlyOnceWith(203,202,'owned-inspection');
   expect(client.recordObservations).toHaveBeenCalledOnce();
   if(mode==='control')expect(client.markCollectingQuestions).toHaveBeenCalledOnce();
   const questions=client.recordObservations.mock.calls[0] as unknown[];
   expect(JSON.stringify(questions)).not.toContain('synthetic-secret');
   expect(JSON.stringify(questions)).not.toContain('synthetic-user');
  }else{
   expect(result).toBeInstanceOf(ObservationRunFailure);
   expect(view().active).toBe(false);
   expect(client.recordObservations).not.toHaveBeenCalled();
   expect(client.completeObservationAssistance).not.toHaveBeenCalled();
  }
  expect(requests.filter(request=>request.method==='POST')).toEqual(mode==='login'?[{method:'POST',path:'/sign-in'}]:[]);
  expect(browser.isConnected()).toBe(false);
 }finally{await workerBrowser?.close();}
},45000);

it('bounds inspection assistance without changing untimed completion sessions',async()=>{
 await expect(waitForCareerOsCommand({client:{} as CareerOsClient},'owned',()=>undefined,{maximumWaitMs:0})).rejects.toMatchObject({terminalClassification:'INSPECTION_ASSISTANCE_EXPIRED'});
});

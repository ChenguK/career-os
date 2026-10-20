// Isolated fixture database only. No employer network requests or execution authorizations.
import assert from 'node:assert/strict';
import {spawn} from 'node:child_process';
import {createRequire} from 'node:module';
import {fileURLToPath} from 'node:url';
import path from 'node:path';
import {CareerOsClient} from '../careeros-worker/dist/backend/CareerOsClient.js';
import {awaitSupervisedController,waitForCareerOsCommand} from '../careeros-worker/dist/continuousSessionWorker.js';
const root=path.dirname(path.dirname(fileURLToPath(import.meta.url)));
const {chromium}=createRequire(path.join(root,'careeros-worker/package.json'))('playwright');
const [port,appText,sessionId,taskText]=process.argv.slice(2),app=Number(appText),task=Number(taskText);
assert.match(port,/^\d+$/);assert(Number.isSafeInteger(app)&&Number.isSafeInteger(task));
const api=`http://127.0.0.1:${port}`,ui='http://127.0.0.1:5191',client=new CareerOsClient(api);
const request=async(url,body)=>{const response=await fetch(api+url,{method:body===undefined?'GET':'POST',headers:{'content-type':'application/json'},signal:AbortSignal.timeout(15000),body:body===undefined?undefined:JSON.stringify(body)});assert(response.ok,`${url}: ${response.status}`);return response.status===204?null:response.json();};
const plan=await request(`/api/applications/${app}/automation/preparation-plan`);assert.equal(plan.applicationId,app);assert(plan.items.some(i=>i.label.startsWith("Synthetic question")));
const vite=spawn(process.execPath,[path.join(root,'frontend/node_modules/vite/bin/vite.js'),'--host','127.0.0.1','--port','5191','--strictPort'],{cwd:path.join(root,'frontend'),stdio:'ignore'});
let controllerBrowser,employerBrowser,worker,controller,commandLoop,launches=0,focuses=0;
try{
 for(let i=0;i<100;i++){try{if((await fetch(ui)).ok)break;}catch{}await new Promise(resolve=>setTimeout(resolve,100));}
 controllerBrowser=await chromium.launch({headless:false});const context=await controllerBrowser.newContext({viewport:{width:420,height:680}});
 await context.route('**/*',route=>new URL(route.request().url()).hostname==='127.0.0.1'?route.continue():route.abort());
 await context.route(url=>url.pathname.startsWith('/api/'),async route=>{const req=route.request(),url=new URL(req.url());if(req.method()!=='GET')assert(/\/controller\/(presence|decision|absence)$|\/commands\/(cancel|focus)$|\/human-review\/reconcile$/.test(url.pathname),'Unexpected UI mutation '+url.pathname);if(url.pathname.endsWith('/needs-you'))return route.fulfill({json:{applicationId:app,company:'Synthetic Companion Employer',role:'Fixture Engineer',items:[],questionsComplete:true,nextBoundary:await request(`/api/applications/${app}/preparation/next-boundary`),continuation:await request(`/api/applications/${app}/continuation`),coverLetter:{selected:true,deliveryFilename:'Synthetic Letter.pdf'}}});if(url.pathname.endsWith('/resume-selection'))return route.fulfill({json:{selectedMaterialId:1,choices:[{id:1,filename:'Synthetic Resume.pdf'}]}});const response=await fetch(api+url.pathname+url.search,{method:req.method(),headers:{'content-type':'application/json'},body:req.postData()??undefined});await route.fulfill({status:response.status,contentType:'application/json',body:await response.text()});});
 const openController=async()=>{controller=await context.newPage();controller.setDefaultTimeout(15000);await controller.goto(`${ui}/human-review-controller?applicationId=${app}&taskId=${task}`);};
 console.error('companion fixture: opening controller');await openController();console.error('companion fixture: controller document loaded');
 worker=(async()=>{await awaitSupervisedController({client},app,sessionId,true,20);launches++;employerBrowser=await chromium.launch({headless:false});const employerContext=await employerBrowser.newContext();await employerContext.route('**/*',route=>new URL(route.request().url()).hostname!=='jobs.ashbyhq.com'?route.abort('blockedbyclient'):route.fulfill({contentType:'text/html',body:'<main><h1>Synthetic employer application</h1><label>Question<input id="answer"></label></main>'}));const employer=await employerContext.newPage();employer.on('framenavigated',frame=>{if(frame===employer.mainFrame())console.error('companion fixture: employer navigation',frame.url());});await employer.goto('https://jobs.ashbyhq.com/upload-fixture/requisition');await client.setSupervisedBrowserSessionState(sessionId,'ACTIVE');return employer;})();void worker.catch(()=>{});
 console.error('companion fixture: awaiting readiness prompt');await controller.getByRole('heading',{name:'CareerOS needs your help to complete this application. Are you ready?'}).waitFor().catch(async error=>{console.error('companion fixture controller:',(await controller.locator('body').innerText()).slice(0,1500));throw error;});assert.equal(launches,0);
 console.error('companion fixture: deferring');await controller.getByRole('button',{name:'Not Right Now',exact:true}).click();await controller.getByText(/pending step are preserved/).waitFor();assert.equal(launches,0);assert.equal((await client.getSupervisedController(app,sessionId)).accepted,false);
 await controller.getByRole('button',{name:"Yes, I'm Ready",exact:true}).click();console.error('companion fixture: accepted');const employer=await worker;console.error('companion fixture: employer browser opened');assert.equal(launches,1);await controller.getByRole('button',{name:'Open Employer Application'}).waitFor();
 await employer.locator('#answer').fill('Synthetic applicant edit');assert.equal(await employer.locator('#answer').inputValue(),'Synthetic applicant edit');
 const bringForward=employer.bringToFront.bind(employer);employer.bringToFront=async()=>{await bringForward();focuses++;};
 commandLoop=waitForCareerOsCommand({client},sessionId,()=>employer,{pollMs:20});void commandLoop.catch(()=>{});
 await controller.getByRole('button',{name:'Open Employer Application',exact:true}).click();
 for(let i=0;i<100&&focuses===0;i++)await employer.waitForTimeout(30);
 assert.equal(focuses,1,'Primary controller action must reach the real headed employer page');
 assert.equal(await controller.getByRole('button',{name:'Save for Later',exact:true}).count(),1);assert.equal(await controller.getByRole('button',{name:'Cancel Session',exact:true}).count(),1);
 assert(!/previous employer interaction|recovery evidence|earlier uncertainty|Returning.*authorize/i.test(await controller.locator('body').innerText()));
 for(let i=0;i<100&&(await client.getSupervisedBrowserSession(sessionId)).command!=='NONE';i++)await employer.waitForTimeout(20);
 const version=(await client.getSupervisedBrowserSession(sessionId)).commandVersion;
 assert.equal((await client.getSupervisedBrowserSession(sessionId)).command,'NONE');
 await controller.reload();await controller.getByRole('button',{name:'Open Employer Application'}).waitFor();assert.equal((await client.getSupervisedBrowserSession(sessionId)).commandVersion,version);assert.equal(launches,1);assert.equal(await employer.locator('#answer').inputValue(),'Synthetic applicant edit','Employer edit must survive controller refresh');
 console.error('companion fixture: closing controller');await controller.close();await employer.waitForTimeout(11000);assert.equal((await client.getSupervisedController(app,sessionId)).present,false);assert.equal(await employer.locator('#answer').inputValue(),'Synthetic applicant edit','Employer edit must survive controller closure');
 let resumed=false;const resume=awaitSupervisedController({client},app,sessionId,false,20).then(()=>{resumed=true;});await employer.waitForTimeout(100);assert.equal(resumed,false);
 console.error('companion fixture: reopening controller');await openController();await controller.getByRole('button',{name:'Open Employer Application'}).waitFor();await resume;assert.equal(launches,1);assert.equal(await employer.locator('#answer').inputValue(),'Synthetic applicant edit');assert(await controller.evaluate(()=>document.documentElement.scrollWidth<=innerWidth));
 console.error('companion fixture: cancellation');const waiting=commandLoop;await controller.getByRole('button',{name:'Cancel Session',exact:true}).click();assert.equal(await waiting,'CANCEL');await client.setSupervisedBrowserSessionState(sessionId,'CANCELLED');assert.equal(launches,1);
 console.log('VERIFIED_COMPANION_READINESS_REFRESH_REOPEN');
}finally{await client.setSupervisedBrowserSessionState(sessionId,'CANCELLED').catch(()=>{});await controllerBrowser?.close();await employerBrowser?.close();await worker?.catch(()=>{});vite.kill('SIGTERM');}

// Controlled canonical responses; real headed controller, navigation, countdown and window closure.
import assert from 'node:assert/strict';
import {spawn} from 'node:child_process';
import {createRequire} from 'node:module';
import {fileURLToPath} from 'node:url';
import path from 'node:path';
const root=path.dirname(path.dirname(fileURLToPath(import.meta.url))),{chromium}=createRequire(path.join(root,'careeros-worker/package.json'))('playwright');
const ui='http://127.0.0.1:5194',vite=spawn(process.execPath,[path.join(root,'frontend/node_modules/vite/bin/vite.js'),'--host','127.0.0.1','--port','5194','--strictPort'],{cwd:path.join(root,'frontend'),stdio:'ignore'});
let browser;try{
 for(let i=0;i<100;i++){try{if((await fetch(ui)).ok)break;}catch{}await new Promise(r=>setTimeout(r,100));}
 browser=await chromium.launch({headless:false});const context=await browser.newContext({viewport:{width:420,height:680}});let secondComplete=false,claims=0,queueReads=0;
 await context.route('**/*',async route=>{const url=new URL(route.request().url());assert.equal(url.origin,ui,'No employer or external requests allowed');if(!url.pathname.startsWith('/api/'))return route.continue();let json=null;const app=Number(url.pathname.match(/applications\/(\d+)/)?.[1]);
 if(url.pathname.endsWith('/needs-you-queue/completion')){queueReads++;json=secondComplete?[]:[{applicationId:990002,companyName:'Synthetic Next Employer',positionTitle:'Fixture Engineer',humanReviewDetail:'Answer a missing question',nextBoundary:{compactStatus:'Answer a question'}}];}
 else if(url.pathname.endsWith('/needs-you-queue/990002/claim')){assert.equal(route.request().method(),'POST');claims++;json={applicationId:990002,taskId:42};}
 else if(url.pathname.endsWith('/needs-you')||url.pathname.endsWith('/needs-you/reconcile'))json={applicationId:app,company:app===990001?'Synthetic Completed Employer':'Synthetic Next Employer',role:'Fixture Engineer',items:[],questionsComplete:true,coverLetter:{selected:false},nextBoundary:{kind:app===990001||secondComplete?'APPLIED':'APPLICATION_QUESTIONS',actionableUserWork:!secondComplete&&app!==990001},continuation:app===990001||secondComplete?null:{state:'PREPARATION_INCOMPLETE',currentStep:'Answer a question',message:'Complete this fixture question',preparationComplete:false,approvedQuestions:0,totalQuestions:1,skippedQuestions:0,unresolvedRequiredQuestions:1,materials:[],details:[],action:null}};
 else if(url.pathname.endsWith('/continuation'))json={state:'PREPARATION_INCOMPLETE',currentStep:'Answer a question',message:'Complete this fixture question',preparationComplete:false,approvedQuestions:0,totalQuestions:1,skippedQuestions:0,unresolvedRequiredQuestions:1,materials:[],details:[],action:null};
 else if(url.pathname.endsWith('/question-review'))json={items:[],unresolved:0,approved:0,total:0,skipped:0};
 else if(url.pathname.endsWith('/resume-selection'))json={choices:[],selectedMaterialId:null};
 else if(url.pathname.endsWith('/human-review'))json=[];
 else if(url.pathname.endsWith('/human-review/reconcile'))json=null;
 return route.fulfill({status:200,contentType:'application/json',body:JSON.stringify(json)});
 });
 const main=await context.newPage();await main.goto(ui);const popupPromise=context.waitForEvent('page');await main.evaluate(()=>window.open('/human-review-controller?applicationId=990001','careeros-human-review','popup,width=420,height=680'));const controller=await popupPromise;controller.on('pageerror',e=>console.error('Fixture controller error:',e.stack));
 await controller.getByRole('heading',{name:'Activity complete'}).waitFor();assert(await controller.evaluate(()=>innerWidth===420&&innerHeight===680&&document.documentElement.scrollWidth<=innerWidth&&document.documentElement.scrollHeight<=innerHeight),'Compact completion view fits 420 × 680');assert.equal(await controller.getByText('This controller will close in 10 seconds.').count(),1);const drawer=controller.locator('details');assert.equal(await drawer.getAttribute('open'),'');await controller.getByRole('button',{name:'Go to Next Needs You'}).click();await controller.waitForURL('**applicationId=990002&taskId=42');await controller.getByRole('heading',{name:'Synthetic Next Employer'}).waitFor({timeout:8000}).catch(async e=>{console.error(await controller.locator('body').innerText());throw e;});assert.equal(claims,1);await new Promise(r=>setTimeout(r,10500));assert(!controller.isClosed(),'Next selection cancels old countdown');assert(!main.isClosed());assert.equal(context.pages().length,2,'Same controller; no employer browser launches');
 secondComplete=true;await controller.getByRole('heading',{name:'Activity complete'}).waitFor({timeout:12000});assert.equal(await controller.locator('details').count(),0);const closed=controller.waitForEvent('close',{timeout:13000});await closed;assert(!main.isClosed(),'Main CareerOS window stays open');assert(queueReads>=2);console.log('VERIFIED_NEEDS_YOU_COMPLETION_HANDOFF_AND_TEN_SECOND_CLOSE');
}finally{await browser?.close();vite.kill('SIGTERM');}

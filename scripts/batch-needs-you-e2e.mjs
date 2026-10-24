// Real headed tracker and queue; isolated HTTP fixtures, no employer contact.
import assert from 'node:assert/strict';
import {spawn} from 'node:child_process';
import {createRequire} from 'node:module';
import {fileURLToPath} from 'node:url';
import path from 'node:path';
const root=path.dirname(path.dirname(fileURLToPath(import.meta.url)));
const {chromium}=createRequire(path.join(root,'careeros-worker/package.json'))('playwright');
const origin='http://127.0.0.1:5195';
const server=spawn(process.execPath,[path.join(root,'frontend/node_modules/vite/bin/vite.js'),'--host','127.0.0.1','--port','5195','--strictPort'],{cwd:path.join(root,'frontend'),stdio:'ignore'});
let browser;
try{
 for(let n=0;n<100;n++){try{if((await fetch(origin)).ok)break;}catch{}await new Promise(resolve=>setTimeout(resolve,100));}
 browser=await chromium.launch({headless:false});const context=await browser.newContext({viewport:{width:1100,height:680}});
 const job={id:1,companyId:1,companyName:'Synthetic Employer',positionTitle:'Fixture Engineer',priority:1,remoteType:'REMOTE',salaryCurrency:'USD',applicationUrl:'https://fixture.invalid/job',createdAt:'2026-10-24T10:00:00Z',updatedAt:'2026-10-24T10:00:00Z'};
 const application={id:101,jobOpportunityId:1,companyName:job.companyName,positionTitle:job.positionTitle,status:'SAVED',coverLetterNeeded:false};
 const row={...job,jobOpportunityId:1,applicationId:101,status:'SAVED',nextBoundary:{kind:'APPLICATION_QUESTIONS',actionableUserWork:true,compactStatus:'Answer a question'},pendingHumanReviewCount:1};
 const batch={id:300,state:'RUNNING',humanAvailabilityMode:'ASK_EACH_TIME',pauseRequested:false,progress:{total:2,queued:1,running:1,waitingForHuman:0,readyForSubmission:0,completed:0,submitted:0,skipped:0,blocked:0,failed:0},items:[{id:2,applicationId:102,state:'RUNNING'},{id:3,applicationId:103,state:'QUEUED'}]};
 let queueReads=0;const mutations=[];
 await context.route('**/*',async route=>{const url=new URL(route.request().url());assert.equal(url.origin,origin,'No external employer contact');if(!url.pathname.startsWith('/api/'))return route.continue();if(route.request().method()!=='GET')mutations.push(url.pathname);let json=[];
 if(url.pathname==='/api/jobs')json=[job];else if(url.pathname==='/api/applications')json=[application];else if(url.pathname==='/api/companies')json=[{id:1,name:job.companyName}];else if(url.pathname==='/api/application-batches')json=[batch];else if(url.pathname==='/api/application-batches/300')json=batch;else if(url.pathname.endsWith('/tracker/needs-you-queue')){queueReads++;json=[row];}else if(url.pathname==='/api/applications/tracker')json={content:[row],page:0,size:25,totalRows:1,totalPages:1};
 await route.fulfill({status:200,contentType:'application/json',body:JSON.stringify(json)});
 });
 const page=await context.newPage();await page.goto(origin+'/applications');const button=page.getByRole('button',{name:'Review Needs You queue'});await button.waitFor();await button.scrollIntoViewIfNeeded();await button.click();const heading=page.getByRole('heading',{name:'Needs You queue',exact:true});await heading.waitFor();await page.waitForFunction(()=>document.activeElement?.textContent==='Needs You queue');await page.waitForTimeout(600);const box=await heading.boundingBox();assert(box&&box.y>=0&&box.y<680,'Queue heading scrolled into viewport');await page.getByRole('button',{name:'Review required action'}).waitFor();await button.scrollIntoViewIfNeeded();await button.click();await page.waitForFunction(()=>document.activeElement?.id==='needs-you-queue-heading');const repeated=await heading.boundingBox();assert(repeated&&repeated.y>=0&&repeated.y<680,'Repeated queue clicks also bring existing work into view');assert(queueReads>0);assert.deepEqual(mutations,[],'Opening queue does not pause, cancel or change batch state');assert.equal(context.pages().length,1,'Queue transition does not duplicate controllers');assert(await page.getByRole('button',{name:'Start Application Batch',exact:true}).count());console.log('VERIFIED_HEADED_BATCH_TO_VISIBLE_FOCUSED_CANONICAL_QUEUE');
}finally{await browser?.close();server.kill('SIGTERM');}

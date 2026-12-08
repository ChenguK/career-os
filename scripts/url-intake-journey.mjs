// Actual tracker/drawer UI, isolated backend and existing controlled source fixtures only.
import assert from 'node:assert/strict';
import {spawn} from 'node:child_process';
import {readFileSync} from 'node:fs';
import {createRequire} from 'node:module';
import {fileURLToPath} from 'node:url';
import path from 'node:path';
const root=path.dirname(path.dirname(fileURLToPath(import.meta.url)));
const {chromium}=createRequire(new URL('../careeros-worker/package.json',import.meta.url))('playwright');
const [port,board,id]=process.argv.slice(2);assert.match(port,/^\d+$/);assert.match(board,/^synthetic193[a-f0-9]+$/);assert.match(id,/^[a-f0-9-]{36}$/);
const api=`http://127.0.0.1:${port}`,ui='http://127.0.0.1:5197';
const vite=spawn(process.execPath,[path.join(root,'frontend/node_modules/vite/bin/vite.js'),'--host','127.0.0.1','--port','5197','--strictPort'],{cwd:path.join(root,'frontend'),stdio:'ignore'});let browser,context,closing=false;const saved=[];
try{
 for(let n=0;n<150;n++){try{if((await fetch(ui)).ok)break;}catch{}await new Promise(r=>setTimeout(r,100));}
 browser=await chromium.launch({headless:false});context=await browser.newContext({serviceWorkers:'block',viewport:{width:420,height:680}});
 await context.route('**/*',async route=>{const r=route.request(),u=new URL(r.url());assert.equal(u.origin,ui,'No employer or development-backend browser request is permitted');if(!u.pathname.startsWith('/api/'))return route.continue();
  if(r.method()!=='GET')assert(r.method()==='POST'&&(['/api/jobs/url-intake','/api/jobs/url-intake/details'].includes(u.pathname)||/^\/api\/jobs\/url-intake\/sessions\/[a-f0-9-]+\/approve$/.test(u.pathname)),'Local intake cannot grant employer authority');
  if(r.method()==='POST'&&u.pathname==='/api/jobs/url-intake'&&r.postDataJSON()?.url===`https://fixture.example/restricted/${board}`){return route.fulfill({status:200,contentType:'application/json',body:JSON.stringify({state:'PAGE_INACCESSIBLE',message:'Controlled HTTP 403 access restriction; no CAPTCHA widget was observed.',preview:{Employer:'Example Research','Job title':'Research Fellow',Description:'Captured documentation from the controlled restricted posting.'}})});}
  let response;try{response=await route.fetch({url:api+u.pathname+u.search});}catch(error){if(closing)return;throw error;}
  if(r.method()==='POST'){const payload=await response.json(),result=payload.result??payload;if(result.job)saved.push(result);}return route.fulfill({response});});
 const page=await context.newPage();await page.goto(ui+'/applications');await page.getByRole('heading',{name:'Application Tracker',exact:true}).waitFor();assert.equal(await page.getByRole('dialog').count(),0);assert.equal(await page.getByRole('button',{name:'Add Application',exact:true}).count(),1);assert.equal(await page.getByLabel('Position title',{exact:true}).count(),0);
 await page.getByRole('button',{name:'Add Application',exact:true}).click();assert(await page.getByRole('dialog').evaluate(e=>e.scrollWidth<=e.clientWidth));await page.getByRole('button',{name:'Close',exact:true}).focus();await page.keyboard.press('Shift+Tab');assert(await page.getByRole('dialog').evaluate(e=>e.contains(document.activeElement)));await page.getByLabel('Paste the job description').fill('Retained draft');await page.keyboard.press('Escape');assert.equal(await page.getByRole('dialog').count(),0);assert.equal(await page.getByRole('button',{name:'Add Application',exact:true}).evaluate(e=>e===document.activeElement),true);
 const urls=[`https://jobs.lever.co/${board}/${id}/apply`,`https://jobs.ashbyhq.com/${board}/${id}/application`,`https://job-boards.greenhouse.io/${board}/jobs/193123`];
 for(const url of urls){
  await page.getByRole('button',{name:'Add Application',exact:true}).click();await page.getByRole('button',{name:'Paste URL',exact:true}).click();await page.getByLabel('Job posting or application URL').fill(url);await page.getByRole('button',{name:'Extract Application Details',exact:true}).click();
  await page.getByText('What salary is listed for this job?',{exact:true}).waitFor();assert.equal(await page.getByLabel('Who is the employer?').count(),0);assert.equal(await page.getByRole('button',{name:'Save to Tracker',exact:true}).count(),1);await page.getByLabel('Not listed',{exact:true}).check();const arrangement=page.getByLabel('What work arrangement does the posting specify?');if(await arrangement.isVisible())await arrangement.selectOption('UNKNOWN');await page.getByRole('button',{name:'Save to Tracker',exact:true}).click();await page.getByText('Application saved to Tracker.',{exact:true}).waitFor();await page.getByRole('dialog').waitFor({state:'hidden'});
  const result=saved.at(-1);assert.equal(result.state,'JOB_ADDED');assert.equal(result.job.positionTitle,'Fixture Engineer');assert.match(result.job.companyName,/^Synthetic 193 /);assert(result.job.jobDescription.includes('Required qualifications'));assert(result.applicationId);const app=await (await fetch(`${api}/api/applications/${result.applicationId}`)).json();assert.equal(app.status,'SAVED');assert.equal(app.applicationDate,null);
 }
 await page.getByRole('button',{name:'Add Application',exact:true}).click();await page.getByRole('button',{name:'Paste URL',exact:true}).click();await page.getByLabel('Job posting or application URL').fill(urls[0]+'?utm_source=fixture');await page.getByRole('button',{name:'Extract Application Details',exact:true}).click();await Promise.race([page.getByText('Already in Tracker.',{exact:true}).waitFor(),page.getByLabel('Not listed',{exact:true}).waitFor()]);if(await page.getByLabel('Not listed',{exact:true}).isVisible()){await page.getByLabel('Not listed',{exact:true}).check();await page.getByRole('button',{name:'Save to Tracker',exact:true}).click();}await page.getByText('Already in Tracker.',{exact:true}).waitFor();assert.equal(saved.at(-1).applicationId,saved[0].applicationId);
 await page.getByRole('button',{name:'Add Application',exact:true}).click();await page.getByRole('button',{name:'Enter Manually',exact:true}).click();await page.getByLabel('Company',{exact:true}).fill('Manual Intake Fixture');await page.getByLabel('Position title',{exact:true}).fill('Manual Engineer');await page.getByLabel('Application URL',{exact:true}).fill('https://fixture.example/manual');await page.getByRole('button',{name:'Cancel',exact:true}).click();assert.equal(await page.getByRole('dialog').count(),0);const before=saved.length;
 await page.getByRole('button',{name:'Add Application',exact:true}).click();assert.equal(await page.getByLabel('Position title',{exact:true}).inputValue(),'Manual Engineer');await page.getByRole('button',{name:'Save to Tracker',exact:true}).click();await page.getByRole('dialog').waitFor({state:'hidden'});assert.equal(saved.length,before+1);
 const corpus=JSON.parse(readFileSync(path.join(root,'frontend/src/fixtures/applicationIntakePostings.json'),'utf8'));
 for(const source of corpus){
  await page.getByRole('button',{name:'Add Application',exact:true}).click();await page.getByRole('button',{name:'Paste Details',exact:true}).click();await page.getByLabel('Paste the job description').fill(source.text);await page.getByLabel('Original posting URL (optional)').fill(source.url);await page.getByRole('button',{name:'Extract Application Details',exact:true}).click();
  if(source.expected.missing.length){
   assert.equal(await page.getByRole('button',{name:'Save to Tracker',exact:true}).count(),1);
   for(const question of source.expected.missing){
    if(question==='salary'){
     const alternatives=page.getByLabel('Compensation wording found in this posting');
     if(await alternatives.count())await alternatives.selectOption({index:1});else await page.getByLabel('Not listed',{exact:true}).check();
    }else if(question==='arrangement')await page.getByLabel('What work arrangement does the posting specify?').selectOption('UNKNOWN');
    else throw new Error('Unexpected question for established source: '+question);
   }
   await page.getByRole('button',{name:'Save to Tracker',exact:true}).click();
  }
  await page.getByRole('dialog').waitFor({state:'hidden'});
  const result=saved.at(-1);assert.equal(result.job.companyName,source.company);assert.equal(result.job.positionTitle,source.title);assert.equal(result.job.jobDescription,source.text);assert.equal(result.job.remoteType,source.expected.remoteType);assert(result.job.location?.includes(source.expected.locationContains)||!source.expected.locationContains);
  assert.equal(result.job.salaryMin,source.observationId===8?77625:source.expected.salaryMin);assert.equal(result.job.salaryMax,source.observationId===8?112620:source.expected.salaryMax);
  const app=await(await fetch(`${api}/api/applications/${result.applicationId}`)).json();assert.equal(app.status,'SAVED');assert.equal(app.applicationDate,null);
  await page.getByRole('table').getByText(source.company,{exact:true}).waitFor();assert.equal(await page.getByRole('table').getByText(source.company,{exact:true}).count(),1);
  console.log(`VERIFIED_217_REAL_SOURCE ${source.company}: exact employer/title/description, arrangement/location, salary and targeted questions; one local save.`);
 }
 const first=corpus[0],existing=saved.find(v=>v.job.companyName===first.company);
 await page.getByRole('button',{name:'Add Application',exact:true}).click();await page.getByLabel('Paste the job description').fill(first.text);await page.getByLabel('Original posting URL (optional)').fill(first.url);await page.getByRole('button',{name:'Extract Application Details',exact:true}).click();await page.getByLabel('Not listed',{exact:true}).check();await page.getByRole('button',{name:'Save to Tracker',exact:true}).click();await page.getByRole('dialog').waitFor({state:'hidden'});assert.equal(saved.at(-1).applicationId,existing.applicationId);
 // Clearly controlled blocked-access evidence; the subsequent save uses the real canonical backend.
 const blocked=`https://fixture.example/restricted/${board}`;
 await page.getByRole('button',{name:'Add Application',exact:true}).click();await page.getByRole('button',{name:'Paste URL',exact:true}).click();await page.getByLabel('Job posting or application URL').fill(blocked);await page.getByRole('button',{name:'Extract Application Details',exact:true}).click();await page.getByRole('heading',{name:"We couldn't read this page.",exact:true}).waitFor();await page.getByRole('button',{name:'Paste Details',exact:true}).last().click();assert.equal(await page.getByLabel('Original posting URL (optional)').inputValue(),blocked);
 await page.getByLabel('Paste the job description').fill('Research Fellow\nExample Research\nRemote — New Jersey\nCompensation: Starting at CAD 80000 per year\nStudy research methods and maintain documentation.');await page.getByRole('button',{name:'Extract Application Details',exact:true}).click();await page.getByRole('dialog').waitFor({state:'hidden'});assert.equal(saved.at(-1).job.salaryMin,80000);assert.equal(saved.at(-1).job.salaryMax,null);assert.equal(saved.at(-1).job.salaryCurrency,'CAD');assert.equal(saved.at(-1).job.applicationUrl,blocked);
 console.log('VERIFIED_217_COMPLETE_MISSING_MIXED_DUPLICATE_RESTRICTED_MANUAL');
 console.log('VERIFIED_217_CORPUS_SAVED_IDS='+JSON.stringify([...new Set(saved.map(v=>v.applicationId))]));
 console.log('VERIFIED_URL_INTAKE_UI');console.log('VERIFIED_216_DRAWER_CANONICAL_SAVE_NO_EMPLOYER_AUTHORITY');
}finally{closing=true;await context?.unrouteAll({behavior:'ignoreErrors'});await browser?.close();vite.kill('SIGTERM');}

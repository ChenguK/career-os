// Actual tracker/editor UI, isolated backend, controlled official HTTP responses only.
import assert from 'node:assert/strict';
import {spawn} from 'node:child_process';
import {createRequire} from 'node:module';
import {fileURLToPath} from 'node:url';
import path from 'node:path';
const root=path.dirname(path.dirname(fileURLToPath(import.meta.url)));
const {chromium}=createRequire(new URL('../careeros-worker/package.json',import.meta.url))('playwright');
const [port,board,id]=process.argv.slice(2);assert.match(port,/^\d+$/);assert.match(board,/^synthetic193[a-f0-9]+$/);assert.match(id,/^[a-f0-9-]{36}$/);
const api=`http://127.0.0.1:${port}`,ui='http://127.0.0.1:5197';
const vite=spawn(process.execPath,[path.join(root,'frontend/node_modules/vite/bin/vite.js'),'--host','127.0.0.1','--port','5197','--strictPort'],{cwd:path.join(root,'frontend'),stdio:'ignore'});let browser,context;let closing=false;const saved=[];let mutations=0;
try{
 for(let n=0;n<150;n++){try{if((await fetch(ui)).ok)break;}catch{}await new Promise(r=>setTimeout(r,100));}
 browser=await chromium.launch({headless:false});context=await browser.newContext({serviceWorkers:'block'});
 await context.route('**/*',async route=>{const r=route.request(),u=new URL(r.url());assert.equal(u.origin,ui,'No browser request may reach an employer or production backend');if(!u.pathname.startsWith('/api/'))return route.continue();
  if(r.method()!=='GET'){assert(r.method()==='POST'&&u.pathname==='/api/jobs/url-intake'||r.method()==='PUT'&&/^\/api\/jobs\/\d+$/.test(u.pathname),'Intake may not authorize, prepare, upload or submit');mutations++;}
  let response;try{response=await route.fetch({url:api+u.pathname+u.search});}catch(error){if(closing)return;throw error;}if(r.method()==='POST'&&u.pathname.endsWith('/url-intake'))saved.push(await response.json());return route.fulfill({response});});
 const page=await context.newPage();await page.goto(ui+'/applications');await page.getByRole('heading',{name:'Application Tracker',exact:true}).waitFor();await page.getByRole('button',{name:'Add Job by URL',exact:true}).click();
 const urls=[`https://jobs.lever.co/${board}/${id}/apply`,`https://jobs.ashbyhq.com/${board}/${id}/application`,`https://job-boards.greenhouse.io/${board}/jobs/193123`];
 for(const url of urls){await page.getByLabel('Job posting or application URL').fill(url);await page.getByRole('button',{name:'Add Job',exact:true}).click();await page.getByText('Job added. Review its details or start the application when ready.',{exact:true}).waitFor();await page.getByRole('button',{name:'Open Job',exact:true}).click();await page.getByRole('heading',{name:'Job Details',exact:true}).waitFor();const latest=saved.at(-1);assert.equal(latest.state,'JOB_ADDED');assert.equal(latest.job.positionTitle,'Fixture Engineer');assert.match(latest.job.companyName,/^Synthetic 193 /);assert(latest.job.jobDescription.includes('Required qualifications'));assert(latest.eligibility);assert(latest.sourceUrl);assert(latest.observedAt);assert(latest.applicationId);}
 await page.getByLabel('Job posting or application URL').fill(urls[0].replace('/apply','')+'?utm_source=fixture');await page.getByRole('button',{name:'Add Job',exact:true}).click();await page.getByText('Existing job found. Your saved details and application history were preserved.',{exact:true}).waitFor();assert.equal(saved.at(-1).job.id,saved[0].job.id);assert.equal(saved.at(-1).applicationId,saved[0].applicationId);assert.equal(mutations,4);console.log('VERIFIED_URL_INTAKE_UI');
}finally{closing=true;await context?.unrouteAll({behavior:'ignoreErrors'});await browser?.close();vite.kill('SIGTERM');}

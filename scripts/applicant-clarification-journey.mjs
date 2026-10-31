// Controlled frontend → real backend/database transaction; never a live employer or live inference.
import assert from 'node:assert/strict';
import {spawn} from 'node:child_process';
import {createRequire} from 'node:module';
import {fileURLToPath} from 'node:url';
import path from 'node:path';
const root=path.dirname(path.dirname(fileURLToPath(import.meta.url)));
const {chromium}=createRequire(new URL('../careeros-worker/package.json',import.meta.url))('playwright');
const [bridge,app]=process.argv.slice(2);assert.match(app,/^\d+$/);
const ui='http://127.0.0.1:5197';
const vite=spawn(process.execPath,[path.join(root,'frontend/node_modules/vite/bin/vite.js'),'--host','127.0.0.1','--port','5197','--strictPort'],{cwd:path.join(root,'frontend'),stdio:'ignore'});
let browser;
async function call(route,body={}){const response=await fetch(bridge+route,{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(body)});const text=await response.text();assert(response.ok,text);return JSON.parse(text);}
try{
 for(let n=0;n<100;n++){try{if((await fetch(ui)).ok)break;}catch{}await new Promise(r=>setTimeout(r,100));}
 browser=await chromium.launch({headless:false});
 const context=await browser.newContext({viewport:{width:420,height:680},serviceWorkers:'block'});
 const allowed=new Set(['GET','POST','PUT']);let employerRequests=0;
 await context.route('**/*',async route=>{const url=new URL(route.request().url());if(url.origin!==ui){employerRequests++;return route.abort();}if(!url.pathname.startsWith('/api/'))return route.continue();assert(allowed.has(route.request().method()));if(url.pathname.includes('/question-review')||url.pathname.includes('/needs-you')){const response=await route.fetch({url:bridge+url.pathname+url.search});return route.fulfill({response});}return route.fulfill({json:url.pathname.endsWith('/human-review')?[]:null});});
 const page=await context.newPage();await page.goto(`${ui}/questions?applicationId=${app}`);
 await page.getByRole('heading',{name:/tools\/technologies: — JavaScript/}).waitFor();
 await page.getByRole('spinbutton',{name:'Experience duration'}).fill('3');
 await page.getByRole('combobox',{name:'Experience context'}).selectOption('PAID_FREELANCE_CONTRACT');
 await page.getByLabel('Employer or client (optional)').fill('Synthetic jewelry client');
 await page.getByLabel('What did you do? (optional)').fill('I developed a website for a jewelry designer using JavaScript.');
 await page.getByRole('button',{name:'Use these details',exact:true}).click();
 await page.getByText(/Duration formatted for the employer control/).waitFor();
 await page.screenshot({path:'/private/tmp/careeros-195-headed-debug.png',fullPage:true});
 assert.equal(await page.getByRole('textbox',{name:'Your answer',exact:true}).inputValue(),'3');
 await page.getByRole('checkbox',{name:/I confirm these experience facts/}).check();
 await page.getByRole('button',{name:'Confirm facts & Save & Continue',exact:true}).click();
 await page.getByRole('heading',{name:'Local question review complete'}).waitFor();
 await call(`/api/applications/${app}/needs-you/reconcile`);
 const future=await call('/fixture/future');assert.equal(future.ready,true);assert.equal(future.unresolved,0);
 const narrative=await call('/fixture/narrative');await page.goto(`${ui}/questions?applicationId=${narrative.applicationId}`);
 await page.getByRole('heading',{name:'Describe your professional experience with JavaScript',exact:true}).waitFor();
 assert.equal(await page.getByRole('spinbutton',{name:'Experience duration'}).inputValue(),'3');
 assert.equal(await page.getByRole('combobox',{name:'Experience context'}).inputValue(),'PAID_FREELANCE_CONTRACT');
 await page.getByRole('button',{name:'Generate suggested answer',exact:true}).click();
 await page.getByText(/Suggested wording requires your review/).waitFor();
 const draft=await page.getByRole('textbox',{name:'Your answer',exact:true}).inputValue();assert(draft.includes('3 years')&&draft.includes('jewelry designer'));
 await page.getByRole('textbox',{name:'Your answer',exact:true}).fill('I developed a website for a jewelry designer using JavaScript.');
 assert.equal(await page.evaluate(()=>document.documentElement.scrollWidth>420),false);
 await page.screenshot({path:'/private/tmp/careeros-195-headed-clarification.png',fullPage:true});
 assert.equal(await page.getByRole('checkbox',{name:/I confirm these experience facts/}).count(),0);
 await page.getByRole('button',{name:'Approve Answer & Continue',exact:true}).click();
 await page.getByRole('heading',{name:'Local question review complete'}).waitFor();
 assert.equal(employerRequests,0);
 console.log('VERIFIED_195: actual employer wording → short duration/context clarification → durable fact and answer confirmation → Needs You reconciliation → future numeric reuse → controlled LLM narrative → editable applicant answer; 420×680 headed UI; no employer requests, authority, upload or submission.');
}finally{await browser?.close();vite.kill('SIGTERM');}

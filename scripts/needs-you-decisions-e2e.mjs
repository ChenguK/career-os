// Production Needs You queue -> controller. All API calls controlled; no employers/backend.
import assert from 'node:assert/strict';
import {spawn} from 'node:child_process';
import {createRequire} from 'node:module';
import path from 'node:path';
import {fileURLToPath} from 'node:url';
const root=path.dirname(path.dirname(fileURLToPath(import.meta.url)));
const {chromium}=createRequire(path.join(root,'careeros-worker/package.json'))('playwright');
const origin='http://127.0.0.1:5198';
const vite=spawn(process.execPath,[path.join(root,'frontend/node_modules/vite/bin/vite.js'),'--host','127.0.0.1','--port','5198','--strictPort'],{cwd:path.join(root,'frontend'),stdio:'ignore'});
let browser;
try{
 for(let i=0;i<100;i++){try{if((await fetch(origin)).ok)break;}catch{}await new Promise(r=>setTimeout(r,100));}
 browser=await chromium.launch({headless:false});
 for(const decision of ['OVERRIDE_THIS_APPLICATION','SKIP']){
  const context=await browser.newContext({viewport:{width:420,height:680}});let blocked=true,decisions=0,reviews=0;
  const boundary=()=>({kind:blocked?'ELIGIBILITY':'NONE',actionableUserWork:blocked,controllerType:'JOB_EDITOR',compactStatus:'Review required'});
  await context.route('**/*',async route=>{
   const request=route.request(),url=new URL(request.url());assert.equal(url.origin,origin,'No external/backend contact');
   if(['/__needs-you','/human-review-controller'].includes(url.pathname))return route.fulfill({contentType:'text/html',body:`<div id="root"></div><script type="module">import R from '/@react-refresh';R.injectIntoGlobalHook(window);window.$RefreshReg$=()=>{};window.$RefreshSig$=()=>type=>type;window.__vite_plugin_react_preamble_installed__=true;</script><script type="module" src="/src/test/NeedsYouFixture.tsx"></script>`});
   if(!url.pathname.startsWith('/api/'))return route.continue();
   let result=null;
   if(url.pathname.endsWith('/constraint/review')){reviews++;result={blocked,version:'verified-v1',message:'This role requires five office days.',requirements:['Five office days per week.']};}
   else if(url.pathname.endsWith('/constraint')){if(request.method()==='POST'){assert.equal(request.postDataJSON().decision,decision);assert.equal(request.postDataJSON().expectedVersion,'verified-v1');blocked=false;decisions++;}result={blocked,version:'verified-v1',message:'This role requires five office days.'};}
   else if(url.pathname.includes('needs-you')&&url.pathname.endsWith('/needs-you-queue'))result=[{applicationId:700000,companyName:'Fixture employer',positionTitle:'Engineer',nextBoundary:boundary()}];
   else if(url.pathname.endsWith('/needs-you'))result={applicationId:700000,company:'Fixture employer',role:'Engineer',items:[],coverLetter:{selected:false},nextBoundary:boundary()};
   else if(url.pathname.endsWith('/resume-selection'))result={selectedMaterialId:null,choices:[]};
   else if(url.pathname.includes('/completion'))result={completed:false};
   else if(url.pathname.endsWith('/human-review'))result=[];
   else if(request.method()==='POST'&&!url.pathname.endsWith('/reconcile'))throw new Error('Unexpected mutation '+url.pathname);
   return route.fulfill({json:result});
  });
  const page=await context.newPage();await page.goto(origin+'/__needs-you');await page.getByRole('button',{name:'Review required action'}).click();await page.getByRole('button',{name:'Review Job Requirements'}).click();await page.getByRole('region',{name:'Verified job requirements'}).waitFor();assert.equal(reviews,1);assert.equal(decisions,0);
  await page.getByRole('button',{name:decision==='SKIP'?'Skip This Application':'Make an Exception for This Job'}).click();await page.getByText(decision==='SKIP'?'Application skipped. Your saved work is preserved.':'Your decision was saved. CareerOS will recheck this application before continuing.',{exact:true}).waitFor();assert.equal(decisions,1);assert.equal(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth),true);await context.close();
 }
 console.log('PASS: headed queue-to-controller requirements review, scoped exception and skip; 420 x 680; no employer contact or execution authority.');
}finally{await browser?.close();vite.kill('SIGTERM');}

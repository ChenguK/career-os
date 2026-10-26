// Production writing component, controlled API/provider responses. Never uses the real backend.
import assert from 'node:assert/strict';
import {spawn} from 'node:child_process';
import {createRequire} from 'node:module';
import path from 'node:path';
import {fileURLToPath} from 'node:url';
const root=path.dirname(path.dirname(fileURLToPath(import.meta.url)));
const {chromium}=createRequire(path.join(root,'careeros-worker/package.json'))('playwright');
const ui='http://127.0.0.1:5197';
const vite=spawn(process.execPath,[path.join(root,'frontend/node_modules/vite/bin/vite.js'),'--host','127.0.0.1','--port','5197','--strictPort'],{cwd:path.join(root,'frontend'),stdio:'ignore'});
let browser,drafts=0,approvals=0,artifactCalls=0;let conflict=process.argv.includes("eligibility");
const eligibility=()=>({blocked:conflict,message:conflict?"In-office availability: 5 days/week in our New York or San Francisco office. Your job search requires remote work.":null,version:"fixture-context-v1",requirements:["In-office availability: 5 days/week in our New York or San Francisco office."]});
const source={kind:'RESUME_PROJECT',title:'Verified fixture project',text:'Built the fixture scheduling application.',sourceIdentity:null};
let workspace={id:700002,applicationId:700000,taskId:700001,requirementId:'fixture',title:'Cover Letter',employerInstruction:'Cover letter',aiPolicy:'AI_ALLOWED',requestType:'STANDARD_COVER_LETTER',aiGenerationAvailable:true,revisionId:700003,revisionNumber:1,content:'October 26, 2026\nDear Hiring Manager,\n\nBest,\nFixture Applicant',authorship:'USER',revisionStatus:'DRAFT',applicantFacts:[source,{...source,text:''}],companyContext:[{...source,title:'Employer requirements',text:'Build a scheduling application.'}],possibleStories:[],samples:[],checks:[],artifacts:[],source:{kind:'SYSTEM_TEMPLATE'}};
const draft='Dear Hiring Manager,\nI built the scheduling application described in my project evidence.\nBest,\nFixture Applicant';
try{
 for(let i=0;i<100;i++){try{if((await fetch(ui)).ok)break;}catch{}await new Promise(r=>setTimeout(r,100));}
 browser=await chromium.launch({headless:false});const context=await browser.newContext({viewport:{width:1100,height:800}});
 await context.route('**/*',async route=>{
  const request=route.request(),url=new URL(request.url());assert.equal(url.origin,ui,'External and real backend access is forbidden');
  if(url.pathname==='/__writing')return route.fulfill({contentType:'text/html',body:`<html><body><div id="root"></div><script type="module">import RefreshRuntime from '/@react-refresh';RefreshRuntime.injectIntoGlobalHook(window);window.$RefreshReg$=()=>{};window.$RefreshSig$=()=>type=>type;window.__vite_plugin_react_preamble_installed__=true;</script><script type="module" src="/src/test/WritingWorkspaceFixture.tsx"></script></body></html>`});
  if(!url.pathname.startsWith('/api/'))return route.continue();
  const pathname=url.pathname,post=request.method()==='POST';
  if(pathname.endsWith('/constraint')){if(post){const body=request.postDataJSON();assert.equal(body.decision,'OVERRIDE_THIS_APPLICATION');assert.equal(body.expectedVersion,'fixture-context-v1');assert.equal(drafts,0);conflict=false;}return route.fulfill({json:eligibility()});}
  if(pathname.endsWith('/constraint/review'))return route.fulfill({json:eligibility()});
  if(pathname.endsWith('/progress'))return route.fulfill({json:drafts===1?{state:'CRITIC_PENDING',firstDraft:{text:draft},message:'Your first draft was saved, but review reached the writing service rate limit. Resume later.'}:{state:'NONE'}});
  if(pathname.endsWith('/draft')&&post){drafts++;if(drafts===1)return route.fulfill({status:429,json:{message:'The writing service reached its rate limit. Your saved draft is preserved; resume later.'}});workspace={...workspace,revisionId:700004,revisionNumber:2,content:draft,authorship:'AI_GENERATED',source:{kind:'ASSISTED'}};return route.fulfill({json:workspace});}
  if(pathname.endsWith('/approve')&&post){assert.equal(workspace.content,draft);approvals++;workspace={...workspace,revisionStatus:'APPROVED'};return route.fulfill({json:workspace});}
  if(pathname.endsWith('/artifacts')&&post){assert.equal(approvals,1);artifactCalls++;workspace={...workspace,artifacts:[{id:700005,format:'PDF',filename:'Fixture.pdf',mimeType:'application/pdf',bytes:100,sha256:'a'.repeat(64),selected:false}]};return route.fulfill({json:workspace});}
  if(pathname.endsWith('/select')&&post){workspace={...workspace,artifacts:workspace.artifacts.map(a=>({...a,selected:true}))};return route.fulfill({json:workspace});}
  if(pathname.endsWith('/current-evidence')||pathname.endsWith('/revalidate-saved'))return route.fulfill({json:{revisionId:workspace.revisionId,authority:{state:'CURRENT'},draftIssues:[],proposals:[]}});
  if(pathname.endsWith('/semantic/preview'))return route.fulfill({json:{canGenerate:false,retryRequired:false,message:'No additional inference needed.'}});
  if(pathname.endsWith('/human-review'))return route.fulfill({json:[{id:700001,state:'PENDING'}]});
  if(pathname.includes('/review'))return route.fulfill({json:[]});
  assert(pathname.includes('/writing/'),'Unexpected API: '+pathname);return route.fulfill({json:workspace});
 });
 const page=await context.newPage();await page.goto(ui+'/__writing');await page.getByRole('region',{name:'Draft needs content'}).waitFor();assert(await page.getByRole('button',{name:'Review improvements',exact:true}).isDisabled());assert.equal(await page.getByText('Verified fixture project',{exact:true}).count(),1);assert(await page.getByText(source.text,{exact:true}).isVisible());assert.equal(await page.getByText(/Technical Details/).count(),0);assert.equal(drafts,0);
 if(conflict){await page.getByRole('button',{name:'Review Job Requirements',exact:true}).click();await page.getByRole('region',{name:'Verified job requirements'}).waitFor();assert.equal(drafts,0);await page.getByRole('button',{name:'Make an Exception for This Job',exact:true}).click();await page.getByRole('region',{name:'Work arrangement conflict'}).waitFor({state:'hidden'});}
 await page.getByRole('button',{name:'Generate Draft',exact:true}).click();await page.getByRole('alert').filter({hasText:'rate limit'}).waitFor();await page.waitForTimeout(250);assert.equal(drafts,1,'No automatic retry');
 await page.getByRole('button',{name:'Resume Saved Draft Review',exact:true}).click();await page.getByRole('button',{name:'Review improvements',exact:true}).click();await page.getByRole('button',{name:'Continue to Final Review',exact:true}).click();await page.getByRole('region',{name:'Final Review',exact:true}).waitFor();assert.equal(approvals,0);assert.equal(artifactCalls,0);await page.getByRole('button',{name:'Approve wording',exact:true}).click();await page.getByRole('button',{name:'Generate PDF',exact:true}).click();await page.getByRole('button',{name:'Use PDF for Application',exact:true}).click();await page.getByRole('button',{name:'Writing complete — return to Needs You',exact:true}).click();assert.equal(await page.locator('body').getAttribute('data-complete'),'true');assert.equal(drafts,2);assert.equal(approvals,1);assert.equal(artifactCalls,1);
 console.log('PASS: controlled writing readiness, visible evidence, recoverable rate limit, explicit resume, Final Review, approval and document selection; no real inference or employer access.');
}finally{await browser?.close();vite.kill('SIGTERM');}

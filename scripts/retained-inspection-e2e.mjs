// Disposable database only; real CareerOS APIs + controller, intercepted employer page.
import assert from 'node:assert/strict';
import {spawn} from 'node:child_process';
import {createRequire} from 'node:module';
import {fileURLToPath} from 'node:url';
import path from 'node:path';
import {runProviderFormInspection} from '../careeros-worker/dist/providerFormInspectionWorker.js';
import {AshbyAdapter} from '../careeros-worker/dist/adapters/AshbyAdapter.js';
import {CareerOsClient} from '../careeros-worker/dist/backend/CareerOsClient.js';
const root=path.dirname(path.dirname(fileURLToPath(import.meta.url)));
const {chromium}=createRequire(path.join(root,'careeros-worker/package.json'))('playwright');
const [port,appText,id,token,mode]=process.argv.slice(2);assert.match(port,/^\d+$/);assert.match(appText,/^\d+$/);assert(['return','cancel'].includes(mode));
const app=Number(appText),api=`http://127.0.0.1:${port}`,ui='http://127.0.0.1:5190',client=new CareerOsClient(api);
// Verify the isolated fixture identity before claiming read-only permission.
const packet=await (await fetch(api+`/api/applications/${app}/automation/preparation-plan`)).json();assert(packet.items.some(i=>i.label==='Name'));assert.equal(packet.applicationId,app);
const vite=spawn(process.execPath,[path.join(root,'frontend/node_modules/vite/bin/vite.js'),'--host','127.0.0.1','--port','5190','--strictPort'],{cwd:path.join(root,'frontend'),stdio:'ignore'});
let browser,work,context,requests=0,launches=0;const originalContext={};
const html='<form data-ashby-application-form><label>Name<input name="_systemfield_name" required></label><label for="_systemfield_resume">Resume</label><input type="file" id="_systemfield_resume" required accept=".pdf"><label for="cover">Cover Letter</label><input type="file" id="cover" required accept=".pdf"><button type="button">Submit Application</button></form>';
try{
 for(let i=0;i<100;i++){try{if((await fetch(ui)).ok)break;}catch{}await new Promise(r=>setTimeout(r,100));}
 work=runProviderFormInspection(app,id,token,{client,adapters:[new AshbyAdapter()],launchBrowser:async()=>{
  launches++;browser=await chromium.launch({headless:process.env.CAREEROS_HEADED_FIXTURE!=='1'});const create=browser.newContext.bind(browser);originalContext.create=create;
  browser.newContext=async options=>{const c=await create(options),register=c.route.bind(c);await register('**/*',route=>route.abort('blockedbyclient'));c.route=async(pattern,handler,opts)=>register(pattern,async(route,request)=>{route.fetch=async()=>{assert.equal(request.method(),'GET');requests++;return {status:()=>200,headers:()=>({'content-type':'text/html'}),url:()=>request.url(),body:async()=>Buffer.from(html),dispose:async()=>{}};};await handler(route,request);},opts);return c;};return browser;
 }},{retainForReview:true,commandPollMs:20});void work.catch(()=>{});
 let session;for(let i=0;i<300;i++){session=await (await fetch(api+`/api/applications/${app}/supervised-browser-session`)).json().catch(()=>null);if(session?.state==='WAITING_FOR_HUMAN')break;await new Promise(r=>setTimeout(r,50));}
 assert.equal(session?.state,'WAITING_FOR_HUMAN');assert(browser.isConnected());
 context=await originalContext.create({viewport:{width:420,height:680}});
 const posts=[];await context.route('**/*',async route=>{const req=route.request(),url=new URL(req.url());try{if(url.hostname!=='127.0.0.1')return route.abort();if(!url.pathname.startsWith('/api/'))return route.continue();
  assert(url.pathname.startsWith(`/api/applications/${app}/`)||url.pathname.startsWith(`/api/supervised-browser-sessions/${session.sessionId}`));
  if(req.method()!=='GET'){posts.push(url.pathname);assert(url.pathname.endsWith('/human-review/reconcile')||url.pathname.includes(`/supervised-browser-sessions/${session.sessionId}/commands/`));}
  if(url.pathname.endsWith('/needs-you'))return route.fulfill({json:{applicationId:app,company:'Synthetic Inspection Employer',role:'Fixture Engineer',items:[],errors:[],questionsComplete:true,nextBoundary:{kind:'PROVIDER_INTERACTION',actionableUserWork:true},continuation:{state:'HISTORICAL_UNCERTAINTY_BLOCKED'},coverLetter:{selected:true,deliveryFilename:'Synthetic Letter.pdf'}}});
  if(url.pathname.endsWith('/resume-selection'))return route.fulfill({json:{applicationId:app,selectedMaterialId:1,choices:[{id:1,filename:'Synthetic Resume.pdf'}],ready:true}});
  const response=await route.fetch({url:api+url.pathname+url.search});return await route.fulfill({response});
 }catch(error){if(req.method()==='GET'&&(/Request context disposed|Target page|Route is already handled|has been closed/.test(String(error))||browser?.isConnected()===false&&/Storage.getCookies.*Failed to find browser context/.test(String(error))))return;throw error;}
 });
 const page=await context.newPage();await page.goto(ui+`/human-review-controller?applicationId=${app}`);
 await page.getByRole('button',{name:'Open Employer Application',exact:true}).click();
 assert(!/INDETERMINATE|claim.token|scope.hash|fingerprint/i.test(await page.locator('body').innerText()));
 assert(await page.evaluate(()=>document.documentElement.scrollWidth<=window.innerWidth));
 if(mode==='return')await page.getByRole('button',{name:'Return Control to CareerOS',exact:true}).click();else await page.getByRole('button',{name:'Close Session',exact:true}).click();
 await work;const ended=await client.getSupervisedBrowserSession(session.sessionId);assert.equal(ended.state,mode==='return'?'ENDED':'CANCELLED');assert.equal(launches,1);assert.equal(browser.isConnected(),false);assert.equal(requests,1);assert(posts.some(p=>p.endsWith('/commands/focus')));assert(posts.some(p=>p.endsWith(mode==='return'?'/commands/hand-back':'/commands/cancel')));
 console.log('VERIFIED_RETAINED_INSPECTION:'+mode);
}finally{await browser?.close();await work?.catch(()=>{});vite.kill('SIGTERM');}

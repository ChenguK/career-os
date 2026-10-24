// Test-only disposable backend. Real review/approval/continuation/recovery contracts; shell metadata only is synthetic.
import {spawn} from 'node:child_process';
import {createRequire} from 'node:module';
import {fileURLToPath} from 'node:url';
import path from 'node:path';
import {createInterface} from 'node:readline';
const root=path.dirname(path.dirname(fileURLToPath(import.meta.url)));
const {chromium}=createRequire(path.join(root,'careeros-worker/package.json'))('playwright');
const [port,app,historical]=process.argv.slice(2);if(!/^\d+$/.test(port??'')||!/^\d+$/.test(app??''))throw new Error('Fixture server required');
const api=`http://127.0.0.1:${port}`,ui='http://127.0.0.1:5189';
const vite=spawn(process.execPath,[path.join(root,'frontend/node_modules/vite/bin/vite.js'),'--host','127.0.0.1','--port','5189','--strictPort'],{cwd:path.join(root,'frontend'),stdio:'ignore'});
let browser,context,closing=false;
try{
 for(let i=0;i<100;i++){try{if((await fetch(ui)).ok)break;}catch{}await new Promise(r=>setTimeout(r,100));}
 browser=await chromium.launch();context=await browser.newContext({viewport:{width:420,height:680}});const mutations=[];
 await context.route('**/*',async route=>{const req=route.request(),url=new URL(req.url());try{if(url.hostname!=='127.0.0.1')return route.abort('blockedbyclient');if(!url.pathname.startsWith('/api/'))return route.continue();
  if(url.pathname.endsWith('/tracker/needs-you-queue/completion'))return route.fulfill({json:[]});
  if(!url.pathname.startsWith(`/api/applications/${app}/`))throw new Error('Wrong application');
  if(url.pathname.includes('/needs-you')){const response=await fetch(`${api}/api/applications/${app}/continuation`);if(!response.ok)throw new Error('Continuation unavailable');return route.fulfill({json:{applicationId:Number(app),company:'Synthetic Workflow Employer',role:'Fixture Engineer',items:[],errors:[],questionsComplete:false,continuation:await response.json(),nextBoundary:{kind:'MATERIAL_UPLOAD_AUTHORITY',actionableUserWork:true},coverLetter:{selected:true,ready:true,deliveryFilename:'Disclosed_CoverLetter.pdf'}}});}
  if(url.pathname.endsWith('/resume-selection'))return route.fulfill({json:{applicationId:Number(app),selectedMaterialId:null,choices:[],ready:true}});
  if(url.pathname.includes('/human-review'))return route.fulfill({json:req.method()==='GET'?[]:null});
  if(req.method()!=='GET'){mutations.push(url.pathname);if(!url.pathname.includes('/question-review/'))throw new Error('Unexpected authorization/mutation');}
  const response=await route.fetch({url:api+url.pathname+url.search});await route.fulfill({response});
 }catch(error){if(req.method()==='GET'&&(closing||/Route is already handled|Request context disposed|Target page, context or browser has been closed/.test(String(error))))return;throw error;}
 });
 const main=await context.newPage();await main.goto(`${ui}/__fixture-main`);const event=main.waitForEvent('popup');await main.evaluate(app=>window.open(`/human-review-controller?applicationId=${app}&activity=preparation`,'careeros-human-review','popup,width=420,height=680'),app);const page=await event;
 await page.getByRole('heading',{name:'Synthetic recovery question?',exact:true}).waitFor();await page.getByRole('radio',{name:'No',exact:true}).check();await page.getByRole('button',{name:'Save & Continue',exact:true}).focus();await page.keyboard.press('Enter');
 await page.getByRole('heading',{name:'Activity complete',exact:true}).waitFor();console.log('APPROVED');
 const input=createInterface({input:process.stdin});for await(const line of input){if(line==='DEFECT_READY')break;}input.close();process.stdin.destroy();
 await page.reload();const decision=await (await fetch(`${api}/api/applications/${app}/continuation`)).json();await page.getByRole('heading',{name:`Current Step: ${decision.state==='HISTORICAL_RECOVERY_REQUIRED'?'Verify Attachments':decision.currentStep}`,exact:true}).waitFor();
 if(await page.getByRole('button',{name:/Start Fresh|Reset|Retry workflow/}).count())throw new Error('Internal repair exposed');
 if(historical==='true'&&await page.getByRole('button',{name:'Authorize & Submit',exact:true}).count())throw new Error('History bypassed');
 if(!await page.getByRole('button',{name:'Save for Later',exact:true}).isVisible()||!await page.getByRole('button',{name:'Return to CareerOS',exact:true}).isVisible())throw new Error('Exit actions missing');
 if(await page.locator('details button').count())throw new Error('Action disclosure');if(await page.evaluate(()=>document.documentElement.scrollWidth>innerWidth))throw new Error('Horizontal overflow');
 if(mutations.filter(p=>p.endsWith('/approve')).length!==1)throw new Error('Approval repeated');
 console.log('PASS: persisted applicant answer, automatic verified local repair, authoritative next activity and preserved historical gate at 420x680.');
}finally{closing=true;if(context)await context.route('**/*',route=>route.abort('blockedbyclient'));await browser?.close();vite.kill('SIGTERM');}

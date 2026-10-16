// Only used by disposable PostgreSQL integration tests. No employer network is allowed.
import {spawn} from 'node:child_process';
import {createRequire} from 'node:module';
import {fileURLToPath} from 'node:url';
import path from 'node:path';
import {createInterface} from 'node:readline';
const root=path.dirname(path.dirname(fileURLToPath(import.meta.url)));
const {chromium}=createRequire(path.join(root,'careeros-worker/package.json'))('playwright');
const [port,app,mode='execution',operation]=process.argv.slice(2);
if(!/^\d+$/.test(port??'')||!/^\d+$/.test(app??''))throw new Error('Disposable fixture required');
const api=`http://127.0.0.1:${port}`,ui='http://127.0.0.1:5188';
const vite=spawn(process.execPath,[path.join(root,'frontend/node_modules/vite/bin/vite.js'),'--host','127.0.0.1','--port','5188','--strictPort'],{cwd:path.join(root,'frontend'),stdio:'ignore'});
let browser,context,closing=false;
try{
 for(let i=0;i<100;i++){try{if((await fetch(ui)).ok)break;}catch{}await new Promise(r=>setTimeout(r,100));}
 browser=await chromium.launch();context=await browser.newContext({viewport:{width:420,height:680},permissions:['clipboard-read','clipboard-write']});const mutations=[];
 await context.route('**/*',async route=>{const req=route.request(),url=new URL(req.url());try{
  if(closing||url.hostname!=='127.0.0.1')return route.abort('blockedbyclient');
  if(!url.pathname.startsWith('/api/'))return route.continue();
  if(!url.pathname.startsWith(`/api/applications/${app}/`))throw new Error('Wrong application');
  if(url.pathname.includes('/needs-you'))return route.fulfill({json:{continuation:await (await fetch(`${api}/api/applications/${app}/continuation`)).json(),applicationId:Number(app),company:'Synthetic Workflow Employer',role:'Fixture Engineer',items:[],errors:[],questionsComplete:true,nextBoundary:{kind:'MATERIAL_UPLOAD_AUTHORITY',actionableUserWork:true},coverLetter:{selected:true,ready:true,deliveryFilename:'Disclosed_CoverLetter.pdf'}}});
  if(url.pathname.endsWith('/resume-selection'))return route.fulfill({json:{applicationId:Number(app),selectedMaterialId:null,choices:[],ready:true}});
  if(url.pathname.includes('/human-review'))return route.fulfill({json:[]});
  if(req.method()!=='GET'){mutations.push(url.pathname);if(!url.pathname.endsWith('/execution/operations')&&!url.pathname.endsWith('/applicant')&&!url.pathname.endsWith('/save-for-later'))throw new Error('Unexpected mutation');}
  const response=await route.fetch({url:api+url.pathname+url.search});await route.fulfill({response});
 }catch(error){if(req.method()==='GET'&&(closing||/Route is already handled|Request context disposed|Target page, context or browser has been closed/.test(String(error))))return;throw error;}
 });
 const main=await context.newPage();await main.goto(`${ui}/__fixture-main`);const popup=main.waitForEvent('popup');await main.evaluate(app=>window.open(`/human-review-controller?applicationId=${app}&activity=preparation`,'careeros-human-review','popup,width=420,height=680'),app);const page=await popup;
 await page.getByRole('button',{name:mode==='execution'?'Review Application':'Review Recovery Evidence',exact:true}).click();
 if(mode==='execution'){
  await page.getByText('7 approved application answers and 3 approved survey answers.',{exact:true}).waitFor();
  await page.getByRole('button',{name:'Authorize & Submit',exact:true}).focus();await page.keyboard.press('Enter');
  await page.getByText(/Permission recorded to complete and submit/).first().waitFor();console.log('AUTHORIZED');
  const input=createInterface({input:process.stdin});for await(const line of input){if(line==='VERIFIED')break;}input.close();process.stdin.destroy();
  await page.reload();await page.getByText('The employer confirmed receipt of your application.',{exact:true}).waitFor();
  if(mutations.filter(p=>p.endsWith('/execution/operations')).length!==1)throw new Error('Authorization duplicated');
 }else{
  await page.getByRole('heading',{name:'Verify the earlier application',exact:true}).waitFor();
  if(await page.getByRole('textbox').count())throw new Error('Intake shown before choice');
  const exit=await page.getByRole('button',{name:'Return to CareerOS',exact:true}).boundingBox();if(!exit||exit.y+exit.height>680)throw new Error('Default recovery does not fit compact controller');
  const text=await page.locator('body').innerText();if(/INDETERMINATE|execution_stage|SHA-256|submission=false|Known history/.test(text)||text.includes(operation))throw new Error('Technical audit leaked');
  await page.getByRole('button',{name:'I need to check with the employer',exact:true}).focus();await page.keyboard.press('Enter');
  await page.getByRole('button',{name:'Copy Employer Inquiry',exact:true}).click();
  if(!(await page.evaluate(()=>navigator.clipboard.readText())).includes('please confirm'))throw new Error('Inquiry not copied');
  await page.getByRole('button',{name:'I have confirmation or status information',exact:true}).click();
  await page.getByLabel('Description',{exact:true}).fill('Synthetic status information for independent review');
  await page.getByRole('button',{name:'Save Evidence for Review',exact:true}).click();
  await page.getByText('Evidence saved locally. It has not been independently verified.',{exact:true}).waitFor();
  await page.getByText(mode==='pending'?'Review pending':'Review unavailable',{exact:true}).waitFor();
  await page.reload();await page.getByRole('button',{name:'Review Recovery Evidence',exact:true}).click();await page.getByText('Saved information (1)',{exact:true}).waitFor();
  if(await page.getByRole('button',{name:'Authorize & Submit',exact:true}).count())throw new Error('Evidence granted authority');
  if(mutations.filter(p=>p.endsWith('/applicant')).length!==1)throw new Error('Intake duplicated');
 }
 for(const name of ['Save for Later','Return to CareerOS'])if(!await page.getByRole('button',{name,exact:true}).isVisible())throw new Error('Direct exit missing');
 if(await page.locator('details button').count())throw new Error('Hidden workflow action');
 if(await page.evaluate(()=>document.documentElement.scrollWidth>innerWidth))throw new Error('Horizontal overflow');
 console.log('PASS: controlled browser/backend persistence and outcome at 420x680');
}finally{closing=true;if(context)await context.route('**/*',route=>route.abort('blockedbyclient'));await browser?.close();vite.kill('SIGTERM');}

import assert from 'node:assert/strict';
import {createRequire} from 'node:module';
import {spawn} from 'node:child_process';
import {appendFileSync} from 'node:fs';
import {fileURLToPath} from 'node:url';
const {chromium}=createRequire(new URL('../careeros-worker/package.json',import.meta.url))('playwright');
const [backend,app,gate]=process.argv.slice(2);
assert.match(backend,/^http:\/\/127\.0\.0\.1:\d+$/);
const retry=process.env.FIXTURE_COMMITTED_RETRY==='true';
const ui='http://127.0.0.1:5197';
const frontend=fileURLToPath(new URL('../frontend/',import.meta.url));
const vite=spawn(process.execPath,['node_modules/vite/bin/vite.js','--host','127.0.0.1','--port','5197','--strictPort'],{cwd:frontend,stdio:'ignore'});
let browser,contextForTeardown;
try {
 for(let i=0;i<100;i++){try{if((await fetch(ui)).ok)break;}catch{}await new Promise(resolve=>setTimeout(resolve,100));}
 browser=await chromium.launch({headless:false});
 const context=contextForTeardown=await browser.newContext({viewport:{width:420,height:680},serviceWorkers:'block'});
 await context.route('**/*',async route=>{
  const url=new URL(route.request().url());
  if(url.origin!==ui)return route.abort();
  if(!url.pathname.startsWith('/api/'))return route.continue();
  const retryAction=retry&&(/\/human-finalization\/\d+\/prepare-retry$/.test(url.pathname)||/\/controller\/(presence|decision)$/.test(url.pathname)||url.pathname.endsWith('/human-review/reconcile'));
  if(!retryAction&&route.request().method()!=='GET'&&!url.pathname.endsWith('/needs-you/open')&&!url.pathname.endsWith('/needs-you/reconcile')&&!url.pathname.endsWith('/needs-you/cover-letter'))return route.abort();
  try{
   await route.fulfill({response:await route.fetch({url:backend+url.pathname+url.search,maxRedirects:0})});
  }catch(error){
   if(!String(error).includes('Route is already handled'))throw error;
  }
 });
 const page=await context.newPage();
 await page.goto(ui+'/human-review-controller?applicationId='+app);
 if(retry){
  await page.getByText('Did you receive a confirmation email from the employer?').waitFor();
  await page.getByRole('button',{name:'Try Submitting Again'}).click();
  await page.getByText(/could create a duplicate application/).waitFor();
  await page.getByRole('button',{name:'Prepare Another Attempt'}).click();
  await page.getByRole('region',{name:'Applicant-led completion'}).waitFor({timeout:25000});
  await page.getByRole('button',{name:'Authorize My Final Submission'}).waitFor();
  console.log('Retry authorization → isolated employer browser → separate final submission consent');
 }else{
 try { await page.getByRole('heading',{name:/Checking employer form/}).waitFor({timeout:20000}); } catch (error) {
  console.error(await page.locator('body').innerText());
  console.error(await (await fetch(backend+'/api/applications/'+app+'/continuation')).text());
  throw error;
 }
 appendFileSync(gate+'.continue','continue');
 if(process.env.FIXTURE_STALE_OPEN==='true'){
  const currentQuestion=page.getByRole('heading',{name:'Can you work weekends?',exact:true});
  await currentQuestion.waitFor({timeout:20000});
  await page.reload();
  await currentQuestion.waitFor({timeout:20000});
  console.log('Checking employer form → current question → reopened');
 }else{
 if(process.env.FIXTURE_OPTIONAL_COVER==='true'){
  await page.getByRole('heading',{name:'Cover letter recommended'}).waitFor({timeout:20000});
  assert.equal(await page.getByRole('button',{name:'Review Application',exact:true}).count(),0);
  await page.getByRole('button',{name:'Skip Cover Letter'}).click();
 }
 await page.getByRole('button',{name:'Review Application',exact:true}).click({timeout:20000});
 await page.getByRole('region',{name:'Application execution review'}).waitFor();
 await page.reload();
 await page.getByRole('button',{name:'Review Application',exact:true}).waitFor();
 console.log('Checking employer form → Review Application → Application execution review → reopened');
 }
 }
} catch(error) {
 console.error(await (await fetch(backend+'/api/applications/'+app+'/continuation')).text());
 throw error;
} finally {
 await contextForTeardown?.unrouteAll({behavior:"ignoreErrors"});
 await browser?.close();
 vite.kill('SIGTERM');
}

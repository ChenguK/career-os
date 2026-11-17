// Test-only entry point for the real reinspection worker.
import assert from 'node:assert/strict';
import {createRequire} from 'node:module';
import {appendFileSync, existsSync, readFileSync} from 'node:fs';

const {chromium}=createRequire(new URL('../careeros-worker/package.json',import.meta.url))('playwright');
const {startWorker}=await import('../careeros-worker/dist/index.js');
const {defaultDependencies}=await import('../careeros-worker/dist/worker.js');
assert.equal(process.env.PGDATABASE,'career_os_dry_run_195x');
assert.equal(process.env.PGUSER,'fixture195x');
const retry=process.env.CAREEROS_APPLICANT_LED_SESSION_ID;
const url=retry?'https://fixture195y.invalid/apply':'https://jobs.lever.co/fixture194/job/apply';
const api=retry?process.env.CAREEROS_API_URL:'http://127.0.0.1:8080';
if(retry){
 assert.match(api,/^http:\/\/127\.0\.0\.1:\d+$/);
 assert.notEqual(api,'http://127.0.0.1:8080');
}else{
 assert.equal(process.env.CAREEROS_PUBLIC_FORM_REINSPECTION_URL,url);
 assert.equal(process.env.CAREEROS_AUTOMATIC_FORM_REINSPECTION,'true');
}
const html=retry?'<form><label>Name <input name="name" required></label></form>':readFileSync(process.env.FIXTURE_FORM_HTML,'utf8');
const deps=defaultDependencies(api);
deps.launchBrowser=async()=>{
 const browser=await chromium.launch({headless:!retry,args:['--no-proxy-server','--host-resolver-rules=MAP * ~NOTFOUND']});
 const create=browser.newContext.bind(browser);
 browser.newContext=async options=>{
  const context=await create(options);
  await context.route('**/*',async route=>{
   if(route.request().url()!==url||route.request().method()!=='GET'){
    appendFileSync(process.env.FIXTURE_FORM_LOG,'unexpected request\n');
    return route.abort();
   }
   appendFileSync(process.env.FIXTURE_FORM_LOG,'fixture document served\n');
   if(process.env.FIXTURE_WAIT_FOR_CONTROLLER==='true'){
    for(let i=0;i<200&&!existsSync(process.env.FIXTURE_FORM_LOG+'.continue');i++)
     await new Promise(resolve=>setTimeout(resolve,100));
    assert(existsSync(process.env.FIXTURE_FORM_LOG+'.continue'),'Controller never released fixture');
   }
   return route.fulfill({contentType:'text/html',body:html});
  });
  return context;
 };
 return browser;
};
await startWorker(process.env,deps);

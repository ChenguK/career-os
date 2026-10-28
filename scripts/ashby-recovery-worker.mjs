// Isolated employer transport and fault injection; all execution/recovery logic is production code.
import assert from 'node:assert/strict';
import {createInterface} from 'node:readline';
import {createRequire} from 'node:module';
import {defaultDependencies} from '../careeros-worker/dist/worker.js';
import {startWorker} from '../careeros-worker/dist/index.js';
const {chromium}=createRequire(new URL('../careeros-worker/package.json',import.meta.url))('playwright');
const reader=createInterface({input:process.stdin});let config;
for await(const line of reader){config=JSON.parse(line);break;}reader.close();process.stdin.destroy();
assert.match(config.url,/^https:\/\/jobs\.ashbyhq\.com\/careeros-fixture\//);
assert.match(config.api,/^http:\/\/127\.0\.0\.1:\d+$/);
assert.match(config.employer,/^http:\/\/127\.0\.0\.1:\d+$/);
if(config.cdp)process.env.CAREEROS_BROWSER_CDP_URL=config.cdp;
const dependencies=defaultDependencies(config.api);
const ownedLaunch=dependencies.launchBrowser??(()=>chromium.launch({headless:false}));
if(config.expectedRetainedMarker){const adapters=dependencies.createAdapters;dependencies.createAdapters=()=>adapters().map(adapter=>{const observation=adapter.capabilities?.observation;if(observation){const inspect=observation.inspectIdentity.bind(observation);observation.inspectIdentity=async page=>{assert.equal(await page.locator('body').getAttribute('data-recovery-proof'),config.expectedRetainedMarker,'Recovery must inspect the original retained employer page');return inspect(page);};}return adapter;});}


const install=async context=>{
 const register=context.route.bind(context);
 const responseFor=async requested=>{
  const url=new URL(requested);assert.equal(url.origin,new URL(config.url).origin);
  if(url.pathname==='/api/non-user-graphql'){
   const body=JSON.stringify(url.searchParams.get('op')==='ApiJobPosting'?config.jobResponse:config.organizationResponse);
   return {status:()=>200,headers:()=>({'content-type':'application/json'}),url:()=>requested,body:async()=>Buffer.from(body),dispose:async()=>{}};
  }
  assert([new URL(config.url).pathname,new URL(config.url).pathname.replace(/\/application\/?$/,'')+'/application'].includes(url.pathname));
  const response=await fetch(config.employer+'/form');const body=await response.text();
  return {status:()=>200,headers:()=>({'content-type':'text/html'}),url:()=>requested,body:async()=>Buffer.from(body),dispose:async()=>{}};
 };
 await register('**/*',async route=>{
  const url=new URL(route.request().url());assert.equal(url.origin,new URL(config.url).origin);
  if(url.pathname.startsWith('/upload/')||url.pathname==='/submit'){
   const response=await route.fetch({url:config.employer+url.pathname});return route.fulfill({response});
  }
  const response=await responseFor(url.toString());return route.fulfill({contentType:response.headers()['content-type'],body:await response.body()});
 });
 context.route=async(pattern,handler,settings)=>register(pattern,async(route,request)=>{
  const original=route.fetch.bind(route);route.fetch=async options=>options?.url?.startsWith(config.employer+'/')?original(options):responseFor(route.request().url());
  await handler(route,request);
 },settings);
};
dependencies.reuseExistingPage=!!config.cdp;
let activeBrowser;
process.on('message',async message=>{if(!message.repairAttachments)return;const page=activeBrowser.contexts().flatMap(c=>c.pages()).find(p=>p.url().startsWith(new URL(config.url).origin+'/careeros-fixture/'));assert(page);for(const document of message.repairAttachments){const input=page.locator(`input[type="file"][id="${document.externalId}"]`);await input.evaluate((node,filename)=>{const region=node.closest('fieldset');region.dataset.state='uploaded';region.querySelector('.filename').textContent=filename;},document.filename);}process.send?.({repaired:true});});
dependencies.launchBrowser=async()=>{
 const browser=await ownedLaunch();activeBrowser=browser;
 for(const context of browser.contexts())await install(context);
 const create=browser.newContext.bind(browser);browser.newContext=async options=>{const context=await create({...options,serviceWorkers:'block'});await install(context);return context;};return browser;
};
if(config.interrupt){const stage=dependencies.client.applicationExecutionStage.bind(dependencies.client);dependencies.client.applicationExecutionStage=async(...args)=>{const result=await stage(...args);if(args[2]==='UPLOADS_VERIFIED'){process.send?.({checkpoint:'UPLOADS_VERIFIED'});await new Promise(()=>{});}return result;};}
try{await startWorker(config.environment,dependencies);process.send?.({completed:true});}
catch(error){console.error(error);process.exitCode=1;}

finally{process.disconnect?.();}

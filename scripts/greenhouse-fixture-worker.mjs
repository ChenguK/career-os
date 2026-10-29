// Controlled transport only: all execution, authorization, recovery and provider behavior is production code.
import assert from 'node:assert/strict';
import {createInterface} from 'node:readline';
import {createRequire} from 'node:module';
import {defaultDependencies} from '../careeros-worker/dist/worker.js';
import {startWorker} from '../careeros-worker/dist/index.js';
const {chromium}=createRequire(new URL('../careeros-worker/package.json',import.meta.url))('playwright');
const reader=createInterface({input:process.stdin});let config;for await(const line of reader){config=JSON.parse(line);break;}reader.close();process.stdin.destroy();
assert.match(config.url,/^https:\/\/job-boards\.greenhouse\.io\/careeros-fixture\/jobs\/\d+$/);assert.match(config.api,/^http:\/\/127\.0\.0\.1:\d+$/);assert.match(config.employer,/^http:\/\/127\.0\.0\.1:\d+$/);
const dependencies=defaultDependencies(config.api);let browser;
dependencies.launchBrowser=async()=>{browser=await chromium.launch({headless:false});const create=browser.newContext.bind(browser);browser.newContext=async options=>{const context=await create({...options,serviceWorkers:'block'});await context.route('**/*',async route=>{const u=new URL(route.request().url());assert.equal(u.origin,new URL(config.url).origin);const path=u.pathname===new URL(config.url).pathname?'/form':u.pathname===new URL(config.url).pathname+'/confirmation'?'/confirmation':u.pathname;if(path!=='/form'&&path!=='/confirmation'&&path!=='/submit'&&!path.startsWith('/upload/'))throw new Error('Fixture request outside controlled employer');try{const response=await route.fetch({url:config.employer+path});return route.fulfill({response});}catch{return route.abort('connectionreset');}});return context;};return browser;};
if(config.interrupt){const stage=dependencies.client.applicationExecutionStage.bind(dependencies.client);dependencies.client.applicationExecutionStage=async(...args)=>{const result=await stage(...args);if(args[2]===(config.stopStage??'UPLOADS_VERIFIED')){process.send?.({checkpoint:config.stopStage??'UPLOADS_VERIFIED'});await new Promise(()=>{});}return result;};}
try{const result=await startWorker(config.environment,dependencies);const operation=await dependencies.client.applicationExecutionCurrent(Number(config.environment.CAREEROS_APPLICATION_ID));process.send?.({workerResult:result,operationId:operation.id,operationState:operation.state});}catch(error){console.error(error);process.exitCode=1;}finally{await browser?.close();process.disconnect?.();}

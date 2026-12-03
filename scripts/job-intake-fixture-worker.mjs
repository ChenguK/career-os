import assert from 'node:assert/strict';
import {writeFileSync} from 'node:fs';
import {createServer} from 'node:net';
import {chromium} from '../careeros-worker/node_modules/playwright/index.mjs';
import {startWorker} from '../careeros-worker/dist/index.js';
import {CareerOsClient} from '../careeros-worker/dist/backend/CareerOsClient.js';
const [port,id,token,metadata]=process.argv.slice(2);const api=`http://127.0.0.1:${port}`;const client=new CareerOsClient(api);let launched=0;
await startWorker({CAREEROS_API_URL:api,CAREEROS_JOB_INTAKE_SESSION_ID:id,CAREEROS_INTAKE_WORKER_TOKEN:token},{client,launchBrowser:async options=>{
 let debugPort;const args=[];
 if(!options.headless){const owner=await client.getIntakeSession(id);assert(owner.controllerPresent&&owner.launchClaimed);const reservation=createServer();await new Promise(r=>reservation.listen(0,'127.0.0.1',r));debugPort=reservation.address().port;await new Promise(r=>reservation.close(r));args.push(`--remote-debugging-port=${debugPort}`);}
 const browser=await chromium.launch({...options,args});launched++;if(debugPort)writeFileSync(metadata,JSON.stringify({port:debugPort,controllerReady:true,launched}));
 const newContext=browser.newContext.bind(browser);browser.newContext=async options=>{
  const context=await newContext(options),route=context.route.bind(context);
  // Controlled fixtures replace external transport only. The separate HTTPS regression exercises guarded sockets.
  context.route=async(pattern,_handler,options)=>route(pattern,async r=>{const request=r.request();assert.equal(new URL(request.url()).hostname,'fixture.example');assert.equal(request.method(),'GET');return r.fulfill({status:403,contentType:'text/html',body:new URL(request.url()).pathname==='/captcha'?'<p>Synthetic verification frame</p>':'<h1>Synthetic Intake Writer</h1><div id=jobDescriptionText>'+('Write accessible documentation and verify technical product behavior. '.repeat(6))+'</div><iframe title="Verification challenge" src="/captcha"></iframe><button id=clear type=button onclick="document.querySelector(\'iframe\').remove()">Clear synthetic verification</button>'});},options);
  return context;
 };return browser;
}});

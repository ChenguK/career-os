import {it,expect} from 'vitest';
import {chromium} from 'playwright';
import {reinspectPublicForm,defaultDependencies} from './worker.js';
it('public form reinspection only observes via existing adapter and blocks write requests',async()=>{
 let writes=0;const browser=await chromium.launch({headless:false});
 const deps=defaultDependencies('http://127.0.0.1:8080');deps.launchBrowser=async()=>{const original=browser.newContext.bind(browser);browser.newContext=async options=>{const context=await original(options);await context.route('**/*',async r=>{if(r.request().method()!=='GET')writes++;await r.fulfill({contentType:'text/html',body:`<form><label>Current location<input name="location" required></label><script>fetch('/submit',{method:'POST'}).catch(()=>{})</script></form>`});});return context;};return browser;};
 const result=await reinspectPublicForm('https://public-fixture.invalid/application',deps,true);expect(result.questions[0].questionText).toBe('Current location');expect(writes).toBe(0);expect(browser.isConnected()).toBe(false);
},30000);
it('rejects unsafe public destinations before creating a browser',async()=>{await expect(reinspectPublicForm('http://127.0.0.1:8080/private',defaultDependencies('http://127.0.0.1:8080'))).rejects.toThrow('unsafe');});

it('rejects a general observation adapter without an automatic read-only capability before launching',async()=>{
 const deps=defaultDependencies('http://127.0.0.1:8080');
 deps.createAdapters=()=>[{provider:'FUTURE',canHandle:()=>true}];
 deps.launchBrowser=async()=>{throw new Error('Unexpected browser launch');};
 await expect(reinspectPublicForm('https://future.invalid/application',deps,true))
   .rejects.toThrow('Safe automatic observation is unavailable');
});

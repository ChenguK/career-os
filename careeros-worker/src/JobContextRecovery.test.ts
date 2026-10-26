import {describe,it,expect,vi} from 'vitest';
import {chromium} from 'playwright';
import {GreenhouseAdapter} from './adapters/GreenhouseAdapter.js';
import {recoverJobContext,type WorkerDependencies} from './worker.js';
const url='https://job-boards.greenhouse.io/fixture/jobs/12345';
const text='Responsibilities: Build reliable applications. Qualifications: TypeScript and React. '.repeat(3);
const contract={sessionId:13949,snapshotId:27,snapshotFingerprint:'a'.repeat(64),postingUrl:url,title:'Software Engineer',company:'Fixture',missing:true};
describe('saved observation job-context recovery',()=>{
 it('reads the existing posting without form entry, reobservation, uploads or submission',async()=>{
  const browser=await chromium.launch();const methods:string[]=[];
  const original=browser.newContext.bind(browser);
  const client={getJobContextRecovery:vi.fn().mockResolvedValue(contract),saveJobContextRecovery:vi.fn(),recordObservations:vi.fn(),batchExecuteApproved:vi.fn()};
  const launchBrowser=async()=>({newContext:async(options:Parameters<typeof browser.newContext>[0])=>{
   const context=await original(options);const route=context.route.bind(context);
   context.route=async(pattern,handler)=>{await route(pattern,async r=>{methods.push(r.request().method());if(r.request().method()==='GET')return r.fulfill({contentType:'text/html',body:`<h1>Software Engineer</h1><div class="job__description">${text}</div><form><input value="PRIVATE APPLICANT"><button>Submit</button></form><script>fetch('/save',{method:'POST'}).catch(()=>{});</script>`});if(typeof handler==='function')await handler(r,r.request());});};
   return context;
  },close:()=>browser.close()}) as never;
  await recoverJobContext(7,13949,{client,launchBrowser,adapters:[new GreenhouseAdapter()]} as unknown as WorkerDependencies);
  expect(client.saveJobContextRecovery).toHaveBeenCalledWith(7,{sessionId:13949,snapshotId:27,snapshotFingerprint:contract.snapshotFingerprint,posting:{sourceUrl:url,postingUrl:url,title:'Software Engineer',text:text.trim()}});
  expect(client.recordObservations).not.toHaveBeenCalled();expect(client.batchExecuteApproved).not.toHaveBeenCalled();expect(methods).toContain('POST');
 });
 it('skips the browser entirely when valid saved context already exists',async()=>{
  const client={getJobContextRecovery:vi.fn().mockResolvedValue({...contract,missing:false}),saveJobContextRecovery:vi.fn()};const launchBrowser=vi.fn();
  await recoverJobContext(7,13949,{client,launchBrowser,adapters:[new GreenhouseAdapter()]} as unknown as WorkerDependencies);
  expect(launchBrowser).not.toHaveBeenCalled();expect(client.saveJobContextRecovery).not.toHaveBeenCalled();
 });
 it('rejects changed session lineage before opening any browser',async()=>{
  const client={getJobContextRecovery:vi.fn().mockResolvedValue({...contract,sessionId:9})};const launchBrowser=vi.fn();
  await expect(recoverJobContext(7,13949,{client,launchBrowser} as unknown as WorkerDependencies)).rejects.toThrow('session changed');expect(launchBrowser).not.toHaveBeenCalled();
 });
});

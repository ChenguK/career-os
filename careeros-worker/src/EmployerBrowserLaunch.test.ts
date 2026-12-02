import {expect,it,vi} from 'vitest';
import {chromium,type Browser} from 'playwright';
import {launchEmployerBrowser} from './EmployerBrowserLaunch.js';
import type {WorkerDependencies} from './worker.js';
it('background inspection opens no controller and gets a headless browser',async()=>{const launch=vi.fn(async()=>({}) as Browser);await launchEmployerBrowser({launchBrowser:launch} as unknown as WorkerDependencies);expect(launch).toHaveBeenCalledExactlyOnceWith({headless:true});});
vi.setConfig({testTimeout:20000});
it.each(['initial-inspection','automated-execution-assistance'])('headed %s opens only after the real fixture controller is present and acknowledged',async()=>{
 const events:string[]=[];let present=false,claimed=false;const controller=await chromium.launch({headless:false});let employer:Browser|undefined;
 try{const page=await controller.newPage();await page.setContent('<h1>CareerOS companion</h1><p role=status>Ready to help</p>');
 const client={requireSupervisedController:async()=>{events.push('SESSION_ESTABLISHED');},getSupervisedBrowserSession:async()=>({state:'INITIALIZED',command:'NONE'}),getSupervisedController:async()=>({accepted:present,present,launchClaimed:claimed}),heartbeatSupervisedBrowserSession:async()=>{await page.getByRole('status').waitFor();present=true;events.push('CONTROLLER_READY');},claimSupervisedControllerLaunch:async()=>{expect(await page.getByRole('heading',{name:'CareerOS companion'}).isVisible()).toBe(true);claimed=true;events.push('READY_ACKNOWLEDGED');}};
 employer=await launchEmployerBrowser({client,launchBrowser:async options=>{expect(present&&claimed).toBe(true);expect(options?.headless).toBe(false);events.push('VISIBLE_EMPLOYER_LAUNCHED');return chromium.launch(options);}} as unknown as WorkerDependencies,{applicationId:1,sessionId:'fixture',pollMs:1});
 const employerPage=await employer.newPage();await employerPage.setContent('<h1>Synthetic employer application</h1>');expect(await employerPage.getByRole('heading').isVisible()).toBe(true);expect(events).toEqual(['SESSION_ESTABLISHED','CONTROLLER_READY','READY_ACKNOWLEDGED','VISIBLE_EMPLOYER_LAUNCHED']);
 }finally{await employer?.close();await controller.close();}
});
it('blocked controller cannot launch an orphaned employer window',async()=>{const launch=vi.fn();const client={requireSupervisedController:vi.fn(),getSupervisedBrowserSession:async()=>({state:'CANCELLED'}),getSupervisedController:vi.fn()};await expect(launchEmployerBrowser({client,launchBrowser:launch} as unknown as WorkerDependencies,{applicationId:1,sessionId:'fixture',pollMs:1})).rejects.toMatchObject({terminalClassification:'EXPLICIT_CANCELLATION'});expect(launch).not.toHaveBeenCalled();});

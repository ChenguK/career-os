import {describe,expect,it,vi} from 'vitest';
import {chromium,type Browser,type Page} from 'playwright';
import {runContinuousSupervisedApplicationSession} from './ContinuousSupervisedApplicationSession.js';
import {GenericHtmlAdapter} from './adapters/GenericHtmlAdapter.js';

describe('controlled observation-only review through existing continuous session',()=>{
 it.each(['CONTINUE','CANCEL'] as const)('retains a usable browser during review and closes after %s',async command=>{
  let browser!:Browser,current!:Page;let revalidated=0;const finish=vi.fn();
  const journey=()=>runContinuousSupervisedApplicationSession({normalizedFormUrl:'https://fixture.invalid/application',adapters:[new GenericHtmlAdapter()],requiredExternalIds:['id:synthetic'],optionalExternalIds:[],holdForFinalReview:true,
   launchHeadedBrowser:async()=>{browser=await chromium.launch({headless:process.env.CAREEROS_HEADED_FIXTURE!=='1'});const create=browser.newContext.bind(browser);browser.newContext=async()=>{const context=await create({serviceWorkers:'block'});const newPage=context.newPage.bind(context);context.newPage=async()=>{const page=await newPage();await page.route('**/*',r=>r.request().isNavigationRequest()?r.fulfill({contentType:'text/html',body:'<form><label>Synthetic<input id="synthetic" value="Preserved fixture answer" required></label><button type="button">Review only</button></form>'}):r.abort());return page;};return context;};return browser;},
   onProviderPageReady:async page=>{current=page;},executeTextRestoration:async()=>{},executeSingleFileUpload:async()=>{},
   onFinalReviewReady:async()=>{expect(browser.isConnected()).toBe(true);expect(current.isClosed()).toBe(false);},
   waitForContinue:async()=>{await current.bringToFront();expect(await current.locator('#synthetic').inputValue()).toBe('Preserved fixture answer');await new Promise(r=>setTimeout(r,80));expect(browser.isConnected()).toBe(true);return command;},
   onHumanHandBack:async page=>{expect(page).toBe(current);expect(await page.locator('#synthetic').inputValue()).toBe('Preserved fixture answer');revalidated++;},onReadyForFinalization:finish});
  if(command==='CANCEL')await expect(journey()).rejects.toThrow('cancelled');else expect((await journey()).browserCount).toBe(1);
  expect(browser.isConnected()).toBe(false);expect(current.isClosed()).toBe(true);expect(revalidated).toBe(command==='CONTINUE'?1:0);expect(finish).toHaveBeenCalledTimes(command==='CONTINUE'?1:0);
 });
});

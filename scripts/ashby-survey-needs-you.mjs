// Real applicant controller and answer services; only isolated backend traffic is allowed.
import assert from 'node:assert/strict';
import {createRequire} from 'node:module';
import {spawn} from 'node:child_process';
import {fileURLToPath} from 'node:url';
import path from 'node:path';
const {chromium}=createRequire(new URL('../careeros-worker/package.json',import.meta.url))('playwright');
const [port,app]=process.argv.slice(2);assert.match(port,/^\d+$/);assert.match(app,/^\d+$/);
const api=`http://127.0.0.1:${port}`,ui='http://127.0.0.1:5198',root=path.dirname(path.dirname(fileURLToPath(import.meta.url)));
const review=await (await fetch(`${api}/api/applications/${app}/execution/review`)).json();assert.match(review.employer,/^Synthetic 190 /);
const vite=spawn(process.execPath,[path.join(root,'frontend/node_modules/vite/bin/vite.js'),'--host','127.0.0.1','--port','5198','--strictPort'],{cwd:path.join(root,'frontend'),stdio:'ignore'});let browser,closing=false;
try{
 for(let n=0;n<100;n++){try{if((await fetch(ui)).ok)break;}catch{}await new Promise(r=>setTimeout(r,100));}
 browser=await chromium.launch({headless:false});const context=await browser.newContext();
 await context.route('**/*',async route=>{const req=route.request(),url=new URL(req.url());assert.equal(url.origin,ui);
  if(url.pathname==='/human-review-controller')return route.fulfill({contentType:'text/html',body:`<div id="root"></div><script type="module">import RefreshRuntime from '/@react-refresh';RefreshRuntime.injectIntoGlobalHook(window);window.$RefreshReg$=()=>{};window.$RefreshSig$=()=>type=>type;window.__vite_plugin_react_preamble_installed__=true;</script><script type="module" src="/src/test/NeedsYouFixture.tsx"></script>`});
  if(!url.pathname.startsWith('/api/'))return route.continue();
  // Other runs' disposable tasks are outside this application-scoped UI fixture.
  if(req.method()==='GET'&&url.pathname==='/api/applications/tracker/needs-you-queue/completion')return route.fulfill({json:[]});
  try{const response=await route.fetch({url:api+url.pathname+url.search});return await route.fulfill({response});}catch(error){if(!closing)throw error;}
 });
 const page=await context.newPage();await page.goto(`${ui}/human-review-controller?applicationId=${app}`);
 await page.getByRole('heading',{name:'Fixture choice',exact:true}).waitFor({timeout:20000});
 if(!await page.locator('.question-review-wizard select').count())console.error('CONTROLLED_SURVEY_VIEW',await page.locator('body').innerText());
 await page.locator('.question-review-wizard select').selectOption('Fixture B');const reconciled=page.waitForResponse(response=>response.url().endsWith(`/api/applications/${app}/needs-you/reconcile`)&&response.request().method()==='POST'&&response.ok());await page.getByRole('button',{name:'Save & Continue',exact:true}).click();
 await page.getByText(/Answers saved|Answer saved|Local question review complete|ready for its next step/).first().waitFor({timeout:15000});
 await reconciled;const packet=await (await fetch(`${api}/api/applications/${app}/question-review`)).json();assert.equal(packet.unresolved,0);assert.equal(packet.approved,8);const plan=await (await fetch(`${api}/api/applications/${app}/automation/preparation-plan`)).json();const selection=plan.items.find(item=>item.externalId.startsWith('survey:'));assert(selection?.selectionBinding,JSON.stringify(selection));
 console.log('SURVEY_ANSWER_APPROVED');
}finally{closing=true;await browser?.close();vite.kill('SIGTERM');}

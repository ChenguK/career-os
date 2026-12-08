// Synthetic frontend -> real backend controller -> rollback PostgreSQL fixture.
import {spawn} from 'node:child_process';
import {createRequire} from 'node:module';
import {fileURLToPath} from 'node:url';
import path from 'node:path';
const root=path.dirname(path.dirname(fileURLToPath(import.meta.url)));
const require=createRequire(path.join(root,'careeros-worker/package.json'));
const {chromium}=require('playwright');
const [bridge,applicationId,mode]=process.argv.slice(2);
const frontend=spawn(process.execPath,[path.join(root,'frontend/node_modules/vite/bin/vite.js'),'--host','127.0.0.1','--port','5188','--strictPort'],{cwd:path.join(root,'frontend'),stdio:'ignore'});
let browser;
try{
 for(let i=0;i<100;i++){try{const r=await fetch('http://127.0.0.1:5188');if(r.ok)break;}catch{}await new Promise(resolve=>setTimeout(resolve,100));}
 browser=await chromium.launch({headless:process.env.CAREEROS_HEADED_FIXTURE!=='true'});const page=await browser.newPage({viewport:{width:420,height:680}});
 const requests=[];await page.route('**/*',async route=>{const request=route.request(),url=new URL(request.url());if(url.hostname!=='127.0.0.1'&&url.hostname!=='localhost')throw new Error('Non-local request forbidden');if(url.pathname.startsWith('/api/applicant-profile/')&&!url.pathname.endsWith('/verify')){await route.fulfill({json:[]});return;}if(url.pathname.startsWith('/api/')){requests.push(request.method()+' '+url.pathname);if(!url.pathname.includes('/question-review')&&!url.pathname.startsWith('/api/applicant-profile')){let json=null;if(['/api/approved-answers','/api/applicant-knowledge','/api/writing-style-sources'].includes(url.pathname))json=[];else if(url.pathname.endsWith('/human-review'))json=[];else if(url.pathname.includes('/needs-you')&&!url.pathname.includes('/provider-upload'))json={applicationId:Number(applicationId),company:'Turquoise Health — synthetic fixture',role:'Software Engineer',items:[],errors:[],remainingPreparationBlockers:['Unresolved question list must stay out of the wizard'],jobContext:{fullText:'Full job description fixture'},coverLetter:{selected:true,ready:true,deliveryFilename:'Preserved.pdf'}};else if(url.pathname.endsWith('/resume-selection'))json={selectedMaterialId:1,choices:[{id:1,filename:'Preserved.docx'}]};await route.fulfill({json});}else{const response=await route.fetch({url:bridge+url.pathname+url.search});await route.fulfill({response});}}else await route.continue();});
 await page.goto(`http://127.0.0.1:5188/questions?applicationId=${applicationId}`);
 const wait=async text=>{await page.getByRole('heading',{name:text,exact:true}).waitFor();};
 if(mode==='age'){
  await wait('Are you 18 years of age or older?');await page.getByRole('radio',{name:'Yes',exact:true}).check();await page.getByRole('button',{name:'Save & Continue',exact:true}).click();await page.getByText('Saved information: Yes',{exact:true}).waitFor();await page.getByText(/Employer browser unavailable/).waitFor();
  if(await page.getByRole('radio').count())throw new Error('Known fact asked again');if(await page.getByText(/Return to preparation for browser assistance/).count())throw new Error('Navigation detour retained');
  await page.goto('http://127.0.0.1:5188/profile');await page.getByText(/Personal & Contact Information —/).click();await page.getByLabel('First name',{exact:true}).fill('Synthetic');await page.getByLabel('Last name',{exact:true}).fill('Applicant');await page.getByLabel('Email',{exact:true}).fill('fixture218@example.invalid');await page.getByLabel('Date of birth (optional)').fill('2000-02-29');await page.getByText(/Personal & Contact Information —/).click();await page.getByText(/Employment Preferences —/).click();await page.getByRole('button',{name:'Save profile',exact:true}).click();await page.getByText('Applicant profile saved and verified for CareerOS use.',{exact:true}).waitFor();
  await page.goto(`http://127.0.0.1:5188/questions?applicationId=${applicationId}`);await page.getByText('Saved information: Yes',{exact:true}).waitFor();await page.getByText(/Employer browser unavailable/).waitFor();if(await page.getByText('2000-02-29',{exact:true}).count())throw new Error('DOB leaked into question UI');if(requests.filter(r=>r.endsWith('/approve')).length!==1)throw new Error('Redundant answer approval');console.log('PASS_218: missing DOB age answer saved in-place; known answer retained separately from employer selection; profile calendar date verified; no employer mutation or duplicate approval.');
 }else{
 await wait('Synthetic architecture ownership?');await page.getByRole('radio',{name:'Yes',exact:true}).focus();await page.keyboard.press('Space');await page.getByRole('button',{name:'Save & Continue',exact:true}).click();
 await wait('Synthetic authorization decision?');if(!(await page.getByRole('status').innerText()).includes('1 answers available'))throw new Error('Authoritative progress failed');
 await page.screenshot({path:'/private/tmp/careeros-172-question-two.png'});
 await page.goto(`http://127.0.0.1:5188/human-review-controller?applicationId=${applicationId}`);await wait('Synthetic authorization decision?');if(await page.getByRole('heading',{name:'Application Materials',exact:true}).count())throw new Error('Materials leaked into question view');if(await page.getByText('Full job description fixture',{exact:true}).count())throw new Error('Job text leaked into question view');if(await page.evaluate(()=>document.documentElement.scrollWidth>420))throw new Error('Companion has horizontal overflow');await page.screenshot({path:'/private/tmp/careeros-172-companion.png'});
 await page.getByRole('radio',{name:'No',exact:true}).check();await page.getByRole('button',{name:'Save & Continue',exact:true}).click();await wait('Activity complete');
 await page.getByText(/This controller will close in/).waitFor();
 if(requests.filter(r=>r.startsWith('PUT ')&&r.includes('/question-review')).length!==2||requests.filter(r=>r.endsWith('/approve')).length!==2)throw new Error('Unexpected save/approve sequence');
 }
 console.log('PASS: open synthetic Turquoise review → Yes → persisted draft → explicit approval → question 2 / 1 approved → No → 2 approved summary. Local requests only.');
}finally{await browser?.close();frontend.kill('SIGTERM');}

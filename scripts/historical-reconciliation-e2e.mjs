// Synthetic browser acceptance only. Every API request is intercepted; employers are unreachable.
import {spawn} from 'node:child_process';
import {createRequire} from 'node:module';
import {fileURLToPath} from 'node:url';
import path from 'node:path';
const root=path.dirname(path.dirname(fileURLToPath(import.meta.url)));
const require=createRequire(path.join(root,'careeros-worker/package.json'));
const {chromium}=require('playwright');
const vite=spawn(process.execPath,[path.join(root,'frontend/node_modules/vite/bin/vite.js'),'--host','127.0.0.1','--port','5188','--strictPort'],{cwd:path.join(root,'frontend'),stdio:'ignore'});
let browser;
try{
 for(let i=0;i<100;i++){try{if((await fetch('http://127.0.0.1:5188')).ok)break;}catch{}await new Promise(r=>setTimeout(r,100));}
 browser=await chromium.launch({headless:true});const context=await browser.newContext({viewport:{width:420,height:680}});
 const items=Array.from({length:7},(_,i)=>({externalId:'synthetic-'+i,fingerprint:String(i+1).repeat(64),questionId:i+1,questionText:'Synthetic question '+(i+1)+'?',answerType:'BOOLEAN',required:i<4,context:i>=4?{classification:'SURVEY',sectionLabel:'Synthetic voluntary survey'}:null,options:[],state:i===6?'UNANSWERED':'APPROVED',answer:i===6?null:'true',reason:'Applicant-controlled decision'}));
 let deferred=0;const mutations=[];
 const decision=()=>({state:items.some(i=>i.state!=='APPROVED')?'PREPARATION_INCOMPLETE':'HISTORICAL_RECOVERY_REQUIRED',currentStep:'Resolve Previous Attempt',message:'Preparation is complete. No safe recovery action is currently available.',preparationComplete:items.every(i=>i.state==='APPROVED'),approvedQuestions:items.filter(i=>i.state==='APPROVED').length,totalQuestions:7,skippedQuestions:0,unresolvedRequiredQuestions:0,materials:[{id:1139,type:'RESUME',filename:'Synthetic resume.docx',ready:true},{id:923,type:'COVER_LETTER',filename:'Synthetic letter.pdf',ready:true}],action:items.every(i=>i.state==='APPROVED')?'RESOLVE_PREVIOUS_ATTEMPT':null,actionLabel:'Review Recovery Evidence',recoveryOperationId:'historical-fixture',recoveryAvailable:true,details:['The prior outcome remains uncertain. No pre-contact safety proof exists.']});
 await context.route('**/*',async route=>{const request=route.request(),u=new URL(request.url());if(u.hostname!=='127.0.0.1')throw new Error('External request forbidden');if(!u.pathname.startsWith('/api/'))return route.continue();let value=null;
  if(request.method()!=='GET')mutations.push(u.pathname);
  if(u.pathname.endsWith('/question-review'))value={applicationId:424242,company:'Synthetic Turquoise',role:'Engineer',items,approved:items.filter(i=>i.state==='APPROVED').length,skipped:0,unresolved:items.filter(i=>i.state!=='APPROVED').length,historicalUncertain:true};
  else if(u.pathname.includes('/question-review/')){const body=request.postDataJSON(),item=items.find(i=>i.externalId===body.externalId);if(!item)throw new Error('Wrong question identity');if(u.pathname.endsWith('/answer')){item.answer=body.answer;item.state='DRAFT';}else if(u.pathname.endsWith('/approve'))item.state='APPROVED';else throw new Error('Unexpected mutation');value={id:item.questionId,status:item.state==='APPROVED'?'APPROVED':'ANSWERED',observedFingerprint:item.fingerprint,proposedAnswer:item.answer,approvedAnswer:item.state==='APPROVED'?item.answer:null};}
  else if(u.pathname.endsWith('/continuation/save-for-later')){deferred++;value={saved:true};}
  else if(u.pathname.includes('/historical-reconciliation/')){if(request.method()==='POST'){if(request.postData()?.includes('NO_EVIDENCE')!==true)throw new Error('Wrong recovery intent');value={id:'no-evidence'};}else value={operationId:'historical-fixture',originalState:'INDETERMINATE',originalScope:'Restoration and upload; submission=false',provider:'FIXTURE',destination:'https://fixture.invalid/job',timeline:[{event_type:'FAILED_AFTER_CONTACT',occurred_at:'2026-10-14T14:21:39Z',execution_stage:'FIELD_EXECUTION',sanitized_error_code:'FIELD_OPERATION_FAILED'}],events:[],outcome:'UNRESOLVED',nextStep:'Obtain employer confirmation. Missing evidence does not establish non-submission.',inquiry:'Please confirm whether a draft or application exists for the fixture requisition.',executionPermitted:false};}
  else if(u.pathname.endsWith('/continuation'))value=decision();
  else if(u.pathname.endsWith('/human-review'))value=[{id:884,applicationId:424242,compactStatus:'REVIEW',taskKind:'LOCAL_MATERIAL',state:'IN_PROGRESS',externalControlId:'CAREEROS_PROVIDER_UPLOAD_AUTHORITY'}];
  else if(u.pathname.endsWith('/resume-selection'))value={applicationId:424242,selectedMaterialId:1139,ready:true,choices:[{id:1139,filename:'Synthetic resume.docx',mimeType:'application/vnd.openxmlformats-officedocument.wordprocessingml.document',bytes:100,createdAt:'2026-10-15',selected:true,eligible:true,source:'APPLICANT'}]};
  else if(u.pathname.includes('/needs-you')&&!u.pathname.includes('/provider-upload'))value={applicationId:424242,company:'Turquoise Health — synthetic fixture',role:'Engineer',items:[],errors:[],questionsComplete:true,continuation:decision(),nextBoundary:{kind:'PROVIDER_UPLOAD_RECOVERY',actionableUserWork:true},jobContext:{fullText:'Unrelated full job description'},coverLetter:{selected:true,ready:true,materialId:923,deliveryFilename:'Synthetic letter.pdf'}};
  else if(request.method()!=='GET'&&!u.pathname.endsWith('/human-review/reconcile'))throw new Error('Unexpected permission or employer action');
  await route.fulfill({json:value});
 });
 const main=await context.newPage();await main.goto('http://127.0.0.1:5188/__fixture-main');const popupEvent=main.waitForEvent('popup');await main.evaluate(()=>window.open('/human-review-controller?applicationId=424242&activity=preparation','careeros-human-review','popup,width=420,height=680'));const page=await popupEvent;
 await page.getByRole('heading',{name:'Synthetic question 7?',exact:true}).waitFor();await page.getByRole('radio',{name:'No',exact:true}).check();await page.getByRole('button',{name:'Save & Continue',exact:true}).click();
 await page.getByRole('heading',{name:'Current Step: Resolve Previous Attempt',exact:true}).waitFor();
 if(await page.getByRole('button',{name:/Save & Continue|Check Saved Status|Authorize & Submit|Resolve Previous Attempt/}).count())throw new Error('Misleading action after completed preparation');
 if(!(await page.getByText('7 of 7 questions approved',{exact:true}).isVisible()))throw new Error('Wrong completion count');
 if(await page.getByRole('heading',{name:'Application Materials',exact:true}).count()||await page.getByText('Unrelated full job description',{exact:true}).count())throw new Error('Unrelated content in continuation');
 if(!(await page.getByRole('button',{name:'Edit Answers',exact:true}).isVisible())||!(await page.getByRole('button',{name:'Edit Materials',exact:true}).isVisible()))throw new Error('Secondary actions hidden');
 await page.getByRole('button',{name:'Review Recovery Evidence',exact:true}).focus();await page.keyboard.press('Enter');
 await page.getByRole('heading',{name:'Review Recovery Evidence',exact:true}).waitFor();
 if(!await page.getByRole('heading',{name:'Review Recovery Evidence',exact:true}).evaluate(el=>el===document.activeElement))throw new Error('Recovery activity focus missing');
 if(await page.getByRole('button',{name:/Inspect Employer|Authorize.*Submit|Retry/}).count())throw new Error('Recovery triggered unsafe execution route');
 await page.getByRole('button',{name:"I don't have confirmation or status evidence",exact:true}).click();await page.getByText('Recorded. Missing evidence does not establish non-submission. Ask the employer for confirmation.',{exact:true}).waitFor();
 if(await page.evaluate(()=>document.documentElement.scrollWidth>window.innerWidth))throw new Error('Recovery overflows compact controller');
 await page.screenshot({path:'/private/tmp/careeros-174-recovery.png'});
 await page.getByRole('button',{name:'Return to Application',exact:true}).click();

 await page.getByRole('button',{name:'Edit Answers',exact:true}).click();await page.getByRole('button',{name:'Return to preparation',exact:true}).click();await page.getByText('7 of 7 questions approved',{exact:true}).waitFor();
 await page.getByRole('button',{name:'Edit Materials',exact:true}).click();if(await page.getByRole('button',{name:'Save & Continue',exact:true}).count())throw new Error('Misleading continuation in material editor');await page.getByRole('button',{name:'Return to Application',exact:true}).click();await page.getByText('7 of 7 questions approved',{exact:true}).waitFor();
 const closed=page.waitForEvent('close');await page.getByRole('button',{name:'Save for Later',exact:true}).focus();await page.keyboard.press('Enter');await closed;
 if(deferred!==1||items.some(i=>i.state!=='APPROVED')||mutations.some(p=>p.includes('/execution/')||p.includes('/provider-upload')))throw new Error('Unexpected authority or lost local work');
 console.log('PASS: 420 × 680 controller → keyboard Review Recovery Evidence opens actual evidence workflow with focus → no-evidence intake preserves uncertainty → direct edit actions → keyboard Save for Later. No employer requests or execution grants.');
}finally{await browser?.close();vite.kill('SIGTERM');}

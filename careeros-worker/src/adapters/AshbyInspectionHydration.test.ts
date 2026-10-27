import {createHash} from 'node:crypto';
import {readFileSync} from 'node:fs';
import {beforeAll,afterAll,it,expect,vi} from 'vitest';
import {chromium,type Browser,type Request,type APIResponse} from 'playwright';
import {matchAshbyRead,inspectAshbyReadResponse,validateAshbyReadResponse,ashbyReadHydration,ashbyReadDocuments} from './AshbyInspectionHydration.js';
import {hydrationJob,hydrationUrl as job,jobHydrationResponse,organizationHydrationResponse} from '../fixtures/ashbyHydrationContract.js';
import {ashbyTextIds,ashbyRequiredBooleanIds} from '../fixtures/ashbyCompleteInspection.js';
import {AshbyAdapter} from './AshbyAdapter.js';
import {runProviderFormInspection,type ProviderFormInspectionResult,type ProviderFormInspectionContract} from '../providerFormInspectionWorker.js';
import type {WorkerDependencies} from '../worker.js';
const queries={ApiJobPosting:readFileSync(new URL('../fixtures/ashbyPublicJobPosting.graphql',import.meta.url),'utf8'),ApiOrganizationFromHostedJobsPageName:readFileSync(new URL('../fixtures/ashbyPublicOrganization.graphql',import.meta.url),'utf8')};
type Op=keyof typeof queries;
function payload(operationName:Op){return {operationName,query:queries[operationName],variables:operationName==='ApiJobPosting'?{organizationHostedJobsPageName:'fixture',jobPostingId:hydrationJob}:{organizationHostedJobsPageName:'fixture'}};}
function request(op:Op='ApiJobPosting',override:{url?:string;body?:unknown;method?:string;contentType?:string;resource?:string}={}){return {url:()=>override.url??`https://jobs.ashbyhq.com/api/non-user-graphql?op=${op}`,method:()=>override.method??'POST',resourceType:()=>override.resource??'fetch',headers:()=>({'content-type':override.contentType??'application/json'}),postData:()=>typeof override.body==='string'?override.body:JSON.stringify(override.body??payload(op))} as Request;}
it.each(Object.keys(queries) as Op[])('matches only the exact public %s document and route-derived variables',op=>{const match=matchAshbyRead(request(op),job);expect(match.contract?.operation).toBe(op);expect(match.verification).toMatchObject({contractMatched:true,decision:'VERIFIED_INSPECTION_READ',condition:'VERIFIED_CONTRACT',responseReceived:false});expect(createHash('sha256').update(op+'|'+queries[op]).digest('hex')).toBe(ashbyReadDocuments[op]);});
it.each([
 {body:{...payload('ApiJobPosting'),query:'query ApiJobPosting { other }'}},
 {body:{...payload('ApiJobPosting'),operationName:'Unknown'}},
 {body:{...payload('ApiJobPosting'),query:'mutation Save { save }'}},
 {body:{...payload('ApiJobPosting'),query:'subscription Updates { updates }'}},
 {body:[payload('ApiJobPosting')]},{body:{extensions:{persistedQuery:{sha256Hash:'unknown'}}}},
 {body:{...payload('ApiJobPosting'),variables:{organizationHostedJobsPageName:'other',jobPostingId:hydrationJob}}},
 {body:{...payload('ApiJobPosting'),variables:{organizationHostedJobsPageName:'fixture',jobPostingId:'other'}}},
 {body:{...payload('ApiJobPosting'),variables:{...payload('ApiJobPosting').variables,applicant:'secret'}}},
 {url:'https://other.example/api/non-user-graphql?op=ApiJobPosting'},
 {url:'https://api.ashbyhq.com/api/non-user-graphql?op=ApiJobPosting'},
 {url:'https://jobs.ashbyhq.com/api/non-user-graphql?op=ApiJobPosting&session=x'},
 {url:'https://jobs.ashbyhq.com/api/other?op=ApiJobPosting'},
 {method:'GET'},{resource:'xhr'},{contentType:'text/plain'},{body:'bad'},{body:' '.repeat(65537)}
])('rejects contract drift without retaining raw payloads %j',override=>{const result=matchAshbyRead(request('ApiJobPosting',override),job);expect(result.contract).toBeUndefined();expect(result.verification.contractMatched).toBe(false);expect(JSON.stringify(result.verification)).not.toMatch(/secret|session=x|applicant/);});
it.each([undefined,null,'JobPosting'])('permits only verified organization context %s',searchContext=>{const p=payload('ApiOrganizationFromHostedJobsPageName');expect(matchAshbyRead(request('ApiOrganizationFromHostedJobsPageName',{body:{...p,variables:{...p.variables,searchContext}}}),job).contract).toBeDefined();});
it('rejects unknown organization context or caller-supplied application/session identity',()=>{for(const variables of [{organizationHostedJobsPageName:'fixture',searchContext:'Candidate'},{organizationHostedJobsPageName:'fixture',applicationId:'x'},{organizationHostedJobsPageName:'fixture',sessionId:'x'}])expect(matchAshbyRead(request('ApiOrganizationFromHostedJobsPageName',{body:{...payload('ApiOrganizationFromHostedJobsPageName'),variables}}),job).contract).toBeUndefined();});
it.each(['ApiJobPosting','ApiOrganizationFromHostedJobsPageName'] as Op[])('validates the documented synthetic %s response shape, not a claimed captured response',operation=>{const body=operation==='ApiJobPosting'?jobHydrationResponse():organizationHydrationResponse();expect(validateAshbyReadResponse(Buffer.from(JSON.stringify(body)),{operation,job:hydrationJob,slug:'fixture'})).toBe('RESPONSE_VALIDATED');});
it.each([
 null,{}, {data:null},{data:{jobPosting:null}},{errors:[{message:'private error'}],data:jobHydrationResponse().data},
 {data:{...jobHydrationResponse().data,unexpected:{}}},
 {data:{jobPosting:{...jobHydrationResponse().data.jobPosting,id:'other'}}},
 {data:{jobPosting:{...jobHydrationResponse().data.jobPosting,applicationForm:null}}},
 {data:{jobPosting:{...jobHydrationResponse().data.jobPosting,applicationId:'unexpected'}}},
 {data:{jobPosting:{...jobHydrationResponse().data.jobPosting,surveyForms:[{}]}}}
])('rejects errors, identity mismatches, partial and changed job response schemas',body=>expect(validateAshbyReadResponse(Buffer.from(JSON.stringify(body)),{operation:'ApiJobPosting',job:hydrationJob,slug:'fixture'})).not.toBe('RESPONSE_VALIDATED'));
it('rejects malformed/oversized responses and mismatched organization identity',()=>{for(const body of [Buffer.from('bad'),Buffer.alloc(2097153),Buffer.from(JSON.stringify({data:{organization:{...organizationHydrationResponse().data.organization,hostedJobsPageSlug:'other'}}}))])expect(validateAshbyReadResponse(body,{operation:'ApiOrganizationFromHostedJobsPageName',job:hydrationJob,slug:'fixture'})).not.toBe('RESPONSE_VALIDATED');});
it('rejects saved applicant files/values in what must be an anonymous initial form',()=>{for(const value of [{__typename:'File',id:'private',filename:'private'},{__typename:'JSONBox',value:'private-answer'}]){const response=jobHydrationResponse();(response.data.jobPosting.applicationForm.sections[0].fieldEntries[0] as {fieldValue:unknown}).fieldValue=value;expect(validateAshbyReadResponse(Buffer.from(JSON.stringify(response)),{operation:'ApiJobPosting',job:hydrationJob,slug:'fixture'})).toBe('RESPONSE_SCHEMA');}});
let browser:Browser;beforeAll(async()=>{browser=await chromium.launch();});afterAll(async()=>{await browser.close();});
function renderSyntheticForm(j:ReturnType<typeof jobHydrationResponse>){
 const style=document.createElement('style');style.textContent='.ashby-application-form-question-title[data-needed=yes]::after{content:"*"}';
 const root=document.createElement('div');root.id='form';root.setAttribute('role','tabpanel');
 const container=document.createElement('div');container.className='ashby-application-form-container';root.append(container);
 const forms=[{value:j.data.jobPosting.applicationForm,owner:container},...(j.data.jobPosting.surveyForms as typeof j.data.jobPosting.applicationForm[]).map(value=>{const owner=document.createElement('div');owner.className='ashby-survey-form-container';root.append(owner);return {value,owner};})];
 for(const form of forms)for(const section of form.value.sections)for(const e of section.fieldEntries.filter(e=>e.isHidden!==true)){
  const owner=document.createElement('div');owner.className='ashby-application-form-field-entry';owner.dataset.fieldEntryId=e.id;owner.dataset.fieldPath=e.field.path;
  const label=document.createElement('label');label.htmlFor=e.field.path;label.textContent=e.field.title;
  const input=document.createElement('input');input.name=e.field.path;
  if(e.field.type==='Boolean'){input.type='checkbox';label.className='ashby-application-form-question-title';label.dataset.needed=e.isRequired?'yes':'no';for(const text of ['Yes','No']){const button=document.createElement('button');button.type='button';button.textContent=text;owner.append(button);}}
  else{input.id=e.field.path;input.type=e.field.type==='File'?'file':e.field.type==='Number'?'number':'text';input.required=e.isRequired;if(input.type==='file')input.accept=e.field.path==='_systemfield_resume'?'.pdf,.docx':'.pdf';}
  owner.prepend(label,input);form.owner.append(owner);
 }
 const actions=document.createElement('div');actions.className='ashby-application-form-submit-button';const submit=document.createElement('button');submit.type='submit';submit.textContent='Submit Application';actions.append(submit);container.append(actions);document.body.replaceChildren(style,root);
}
interface Options {extraCrossOrigin?:boolean;delays?:Partial<Record<Op,number>>;renderDelay?:number;incomplete?:boolean;extraRequest?:boolean;responses?:Partial<Record<Op,unknown>>;blocked?:Op[];response?:unknown;status?:number;contentType?:string;redirect?:string;authorization?:boolean;cookieAndTelemetry?:boolean;}
async function inspect(options:Options={}){
 const id='33333333-3333-4333-8333-333333333333',token='b'.repeat(64),base='https://cdn.ashbyprd.com/frontend_non_user/'+'a'.repeat(40)+'/',manifest=base+'.vite/manifest.json';
 const starts=(Object.keys(queries) as Op[]).map(op=>`fetch('/api/non-user-graphql?op=${op}',{method:'POST',headers:{'content-type':'application/json'${options.authorization?',authorization:"secret"':''}${options.cookieAndTelemetry?',"x-untrusted-telemetry":"private-header"':''}},body:${JSON.stringify(JSON.stringify(payload(op)))}}).then(r=>r.json())`);
 // Synthetic browser renderer: requires both contracts to test asynchronous completion; it is NOT Ashby's full application implementation.
 const bundle=`document.body.innerHTML='<a id="job-overview" role="tab" aria-selected="false">Overview</a><a id="job-application-form" role="tab" aria-selected="true" aria-controls="form" href="${job}">Application</a>';Promise.all([${starts.join(',')}]).then(([j,o])=>{if(j.data.jobPosting.applicationForm&&o.data.organization){${options.incomplete?'j.data.jobPosting.applicationForm.sections[0].fieldEntries.splice(1);':''}setTimeout(()=>(${renderSyntheticForm.toString()})(j),${options.renderDelay??0});}}).catch(()=>{});${options.extraCrossOrigin?"fetch('https://unknown.example/events',{method:'POST',mode:'no-cors',body:'fixture'}).catch(()=>{});":''}${options.extraRequest?"fetch('/api/non-user-graphql?op=Unknown',{method:'POST',headers:{'content-type':'application/json'},body:'{}'}).catch(()=>{});":''}`;
 const html=`<link rel="preload" as="fetch" crossorigin href="${manifest}"><script>fetch('${manifest}').then(r=>r.json()).then(m=>{const s=document.createElement('script');s.type='module';s.crossOrigin='anonymous';s.integrity=m['index.html'].integrity;s.src='${base}'+m['index.html'].file;document.head.appendChild(s);});</script>`;
 const sent:{operation:string;headers:Record<string,string>}[]=[];let result:ProviderFormInspectionResult|undefined;
 const questions=[...ashbyTextIds.map((externalQuestionId,i)=>({externalQuestionId,questionText:`Question ${i}`,answerType:i===7?'NUMBER' as const:'TEXT' as const,required:i!==1&&i!==2})),...ashbyRequiredBooleanIds.map((externalQuestionId,i)=>({externalQuestionId,questionText:`Decision ${i}`,answerType:'BOOLEAN' as const,required:false}))].map((q,i)=>({...q,pageKey:'application',displayOrder:i,options:[],active:true,fingerprint:'a'.repeat(64)}));
 const contract:ProviderFormInspectionContract={inspectionId:id,applicationId:1,providerUploadOperationId:id,preparationApprovalId:2,preparationSessionId:3,snapshotId:4,scopeHash:'a'.repeat(64),provider:'ASHBY',identity:{normalizedFormUrl:job,externalRequisitionId:hydrationJob,externalFormKey:'ashby:fixture:'+hydrationJob},questions,documents:[{externalId:'_systemfield_resume',materialType:'RESUME',mime:'application/pdf',extension:'.pdf',required:true},{externalId:'cover_letter',materialType:'COVER_LETTER',mime:'application/pdf',extension:'.pdf',required:false}],restoredExternalIds:ashbyTextIds.filter((_,i)=>i!==1&&i!==2),inspectionPolicyVersion:'GUARDED_FORM_INSPECTION_V9',safetyContractVersion:'NON_APPLICATION_CHANGING_OBSERVATION_V1',maximumDurationMs:15000,readOnly:true,restoreAuthorized:false,uploadAuthorized:false,draftPersistenceAuthorized:false,submissionAuthorized:false};
 const adapter=new AshbyAdapter({hydrationTimeoutMs:600});const changing=vi.spyOn(adapter,'prepareFields'),upload=vi.spyOn(adapter,'prepareSingleFile'),submit=vi.spyOn(adapter,'finalizeOnce');
 await runProviderFormInspection(1,id,token,{client:{claimProviderFormInspection:async()=>contract,completeProviderFormInspection:async(_a:unknown,_i:unknown,r:ProviderFormInspectionResult)=>{result=r;}},adapters:[adapter],launchBrowser:async()=>{const context=await browser.newContext({serviceWorkers:'block'});if(options.cookieAndTelemetry)await context.addCookies([{name:'fixture-session',value:'private-cookie',url:job}]);
  await context.route('**/*',route=>route.request().url()===base+'assets/index.js'?route.fulfill({contentType:'application/javascript',headers:{'access-control-allow-origin':'*'},body:bundle}):route.abort());
  const register=context.route.bind(context);vi.spyOn(context,'route').mockImplementation(async(pattern,handler,settings)=>register(pattern,async(route,req)=>{
   vi.spyOn(route,'fetch').mockImplementation(async fetchOptions=>{expect(fetchOptions?.maxRedirects).toBe(0);const url=req.url();let responseBody:string,status=200,headers:Record<string,string>={'content-type':'text/html','access-control-allow-origin':'*'};
    if(url===job)responseBody=html;
    else if(url===manifest){responseBody=JSON.stringify({'index.html':{file:'assets/index.js',integrity:'sha256-'+createHash('sha256').update(bundle).digest('base64')}});headers['content-type']='application/json';}
    else if(new URL(url).pathname==='/api/non-user-graphql'){
     const op=new URL(url).searchParams.get('op') as Op;if(options.delays?.[op])await new Promise(resolve=>setTimeout(resolve,options.delays![op]));if(options.blocked?.includes(op))throw new Error('Fixture response unavailable');
     const h=fetchOptions?.headers??{};expect(h.cookie).toBe('');expect(h.referer).toBe(job);expect(h.authorization).toBe('');expect(h['proxy-authorization']).toBe('');expect(h['x-untrusted-telemetry']).toBeUndefined();expect(fetchOptions?.maxRetries).toBe(0);sent.push({operation:op,headers:h});status=options.status??200;headers={'content-type':options.contentType??'application/json',...(options.redirect?{location:options.redirect}:{})};responseBody=JSON.stringify(options.responses?.[op]??options.response??(op==='ApiJobPosting'?jobHydrationResponse():organizationHydrationResponse()));
    }else throw new Error('Unmocked request prohibited');
    return {status:()=>status,headers:()=>headers,url:()=>url,body:async()=>Buffer.from(responseBody),dispose:async()=>{}} as unknown as APIResponse;
   });await handler(route,req);
  },settings));
  return {newContext:async()=>context,close:async()=>{await context.close();}} as unknown as Browser;
 }} as unknown as WorkerDependencies);
 expect(changing).not.toHaveBeenCalled();expect(upload).not.toHaveBeenCalled();expect(submit).not.toHaveBeenCalled();return {result:result!,sent};
}
it('loads manifest/scripts and validated anonymous reads before adaptive readiness, complete extraction and required-answer comparison',async()=>{const {result,sent}=await inspect();expect(sent).toHaveLength(2);expect(result.observation?.questions).toHaveLength(12);expect(result.observation?.materialRequirements).toHaveLength(2);expect(result.diagnostics.filter(d=>d.category==='REQUIREDNESS_CHANGED')).toHaveLength(4);expect(result.diagnostics.filter(d=>d.category==='MISSING_APPROVED_REQUIRED_ANSWER')).toHaveLength(4);expect(result.diagnostics[0].inspectionEvidence?.discovery?.stage).toBe('COMPLETE');expect(result.diagnostics[0].inspectionEvidence?.requests.filter(r=>r.classification==='VERIFIED_READ_ONLY_HYDRATION').every(r=>r.verification?.condition==='RESPONSE_VALIDATED')).toBe(true);expect(JSON.stringify(result)).not.toContain('temporary-render');});
it.each([['ApiJobPosting'],['ApiOrganizationFromHostedJobsPageName'],['ApiJobPosting','ApiOrganizationFromHostedJobsPageName']] as Op[][])('does not claim hydration when fixture dependencies are unavailable: %j',async(...ops)=>{const {result}=await inspect({blocked:ops});expect(result.observation).toBeNull();});
it.each([{status:503},{status:302,redirect:'https://other.example'},{contentType:'text/html'},{response:{errors:[{message:'private-error'}]}},{response:{data:{jobPosting:{id:'other'}}}},{authorization:true}])('rejects response/credential failures before any successful observation: %j',async options=>{const {result}=await inspect(options);expect(result.observation).toBeNull();expect(JSON.stringify(result)).not.toContain('private-error');});
it('does not expose hydration permissions outside the scoped inspection session',()=>{const base=new AshbyAdapter().capabilities.readOnlyObservation!;expect(base.classifyRequest!(request(),job).permitted).toBe(false);const session=ashbyReadHydration(job);for(let i=0;i<3;i++){const ordinary=base.classifyRequest!(request(),job);const result=session.classify(request(),ordinary);expect(result.permitted).toBe(i<2);}});

it('scrubs browser cookies and noncontract telemetry instead of transmitting them',async()=>{const {result,sent}=await inspect({cookieAndTelemetry:true});expect(result.observation).not.toBeNull();expect(sent).toHaveLength(2);expect(JSON.stringify(sent)).not.toMatch(/private-cookie|private-header/);expect(JSON.stringify(result)).not.toMatch(/private-cookie|private-header/);});

const responseScope={operation:'ApiJobPosting' as const,job:hydrationJob,slug:'fixture'};
it('records structural paths, nullability and missing presence without retaining values or unknown keys',()=>{
 for(const [value,observed] of [[42,'NUMBER'],[undefined,'MISSING'],['private-answer','STRING']] as const){
  const response=jobHydrationResponse();(response.data.jobPosting.applicationForm.sections[0].fieldEntries[0] as {isHidden:unknown}).isHidden=value;
  const result=inspectAshbyReadResponse(Buffer.from(JSON.stringify(response)),responseScope);
  expect(result.condition).toBe('RESPONSE_SCHEMA');expect(result.evidence).toMatchObject({stage:'SCHEMA',path:'$.data.jobPosting.applicationForm.sections[].fieldEntries[].isHidden',rule:'TYPE',expected:'BOOLEAN',observed,identity:'NOT_CHECKED'});
  expect(JSON.stringify(result)).not.toMatch(/private-answer|temporary-render/);
 }
 const response={...jobHydrationResponse(),'private-secret-field':'private-value'};
 const result=inspectAshbyReadResponse(Buffer.from(JSON.stringify(response)),responseScope);
 expect(result.evidence).toMatchObject({stage:'ENVELOPE',path:'$',rule:'ALLOWED_KEYS',expected:'KNOWN_FIELDS',observed:'OBJECT'});expect(JSON.stringify(result)).not.toMatch(/private-secret|private-value/);
});
it('distinguishes parsing, unsupported variants, saved values, size, GraphQL errors and identity failures',()=>{
 const examples:[Buffer,string,string][]=[
  [Buffer.from('private malformed payload'),'JSON_PARSE','JSON_PARSE'],
  [Buffer.alloc(2097153),'BODY','SIZE'],
  [Buffer.from(JSON.stringify({errors:[{message:'private-error'}]})),'ENVELOPE','GRAPHQL_ERRORS']
 ];
 for(const [body,stage,rule] of examples){const result=inspectAshbyReadResponse(body,responseScope);expect(result.evidence).toMatchObject({stage,rule,responseBytes:body.length,schemaVersion:'ASHBY_RESPONSE_DIAGNOSTICS_V1'});expect(JSON.stringify(result)).not.toContain('private');}
 const response=jobHydrationResponse();response.data.jobPosting.id='wrong-job';
 expect(inspectAshbyReadResponse(Buffer.from(JSON.stringify(response)),responseScope)).toMatchObject({condition:'RESPONSE_IDENTITY',evidence:{path:'$.data.jobPosting.id',identity:'MISMATCH',rule:'ROUTE_IDENTITY'}});
 const saved=jobHydrationResponse();(saved.data.jobPosting.applicationForm.sections[0].fieldEntries[0] as {fieldValue:unknown}).fieldValue={__typename:'JSONBox',value:'private-answer'};
 expect(inspectAshbyReadResponse(Buffer.from(JSON.stringify(saved)),responseScope).evidence).toMatchObject({rule:'EMPTY_INITIAL_VALUE',observed:'STRING'});
 const variant=jobHydrationResponse();(variant.data.jobPosting as {__typename:string}).__typename='private-variant';
 expect(inspectAshbyReadResponse(Buffer.from(JSON.stringify(variant)),responseScope).evidence).toMatchObject({rule:'VARIANT',observed:'STRING'});
});
it('preserves successful organization validation and precise job rejection for partial hydration',async()=>{
 // Synthetic structural failure, not a reconstruction of the unavailable live body.
 const response=jobHydrationResponse();(response.data.jobPosting.applicationForm.sections[0].fieldEntries[0] as {isRequired:unknown}).isRequired=null;
 const {result}=await inspect({responses:{ApiJobPosting:response}});
 const requests=result.diagnostics[0].inspectionEvidence!.requests;
 expect(requests.find(r=>r.operationHash===ashbyReadDocuments.ApiJobPosting)?.verification).toMatchObject({condition:'RESPONSE_SCHEMA',responseEvidence:{rule:'TYPE',observed:'NULL'}});
 expect(requests.find(r=>r.operationHash===ashbyReadDocuments.ApiOrganizationFromHostedJobsPageName)?.verification?.condition).toBe('RESPONSE_VALIDATED');expect(result.observation).toBeNull();
});

it.each(['ApiJobPosting','ApiOrganizationFromHostedJobsPageName'] as Op[])('waits for %s arriving last before complete extraction',async op=>{const {result}=await inspect({delays:{[op]:100},renderDelay:100});expect(result.observation?.questions).toHaveLength(12);expect(result.diagnostics[0].inspectionEvidence?.requests.filter(r=>r.route==='GRAPHQL').every(r=>r.verification?.condition==='RESPONSE_VALIDATED')).toBe(true);});
it('does not accept valid responses followed by incomplete rendering',async()=>{const {result}=await inspect({incomplete:true});expect(result.observation).toBeNull();expect(result.diagnostics[0].inspectionEvidence?.readiness?.condition).not.toBe('READY');});
it('does not accept additional unverified data requests',async()=>{const {result}=await inspect({extraRequest:true});expect(result.observation).toBeNull();expect(result.diagnostics[0].inspectionEvidence?.requests.some(r=>r.route==='GRAPHQL'&&!r.permitted)).toBe(true);});

it.each([true,false,null])('accepts explicit application field visibility %s without coercion',value=>{
 const response=jobHydrationResponse(),entry=response.data.jobPosting.applicationForm.sections[0].fieldEntries[0] as {isHidden:unknown};entry.isHidden=value;
 expect(inspectAshbyReadResponse(Buffer.from(JSON.stringify(response)),responseScope)).toMatchObject({condition:'RESPONSE_VALIDATED',evidence:{identity:'MATCH'}});expect(entry.isHidden).toBe(value);
});
it.each([undefined,'false',0,1,{},[]])('rejects missing or invalid application field visibility %j',value=>{
 const response=jobHydrationResponse();(response.data.jobPosting.applicationForm.sections[0].fieldEntries[0] as {isHidden:unknown}).isHidden=value;
 expect(inspectAshbyReadResponse(Buffer.from(JSON.stringify(response)),responseScope)).toMatchObject({condition:'RESPONSE_SCHEMA',evidence:{path:'$.data.jobPosting.applicationForm.sections[].fieldEntries[].isHidden',rule:'TYPE'}});
});
it('accepts shared survey visibility while keeping unrelated Boolean contracts unchanged',()=>{
 const response=jobHydrationResponse();const survey=structuredClone(response.data.jobPosting.applicationForm);(survey.sections[0].fieldEntries[0] as {isHidden:unknown}).isHidden=null;
 (response.data.jobPosting.surveyForms as unknown[]).push(survey);
 expect(inspectAshbyReadResponse(Buffer.from(JSON.stringify(response)),responseScope)).toMatchObject({condition:'RESPONSE_VALIDATED'});
 for(const key of ['isListed','isConfidential']){const r=jobHydrationResponse();(r.data.jobPosting as unknown as Record<string,unknown>)[key]=null;expect(validateAshbyReadResponse(Buffer.from(JSON.stringify(r)),responseScope)).toBe('RESPONSE_SCHEMA');}
 const org=organizationHydrationResponse();(org.data.organization as {showCookieBanner:unknown}).showCookieBanner=null;
 expect(validateAshbyReadResponse(Buffer.from(JSON.stringify(org)),{...responseScope,operation:'ApiOrganizationFromHostedJobsPageName'})).toBe('RESPONSE_SCHEMA');
});
it('still checks job identity after nullable visibility passes schema validation',()=>{
 const response=jobHydrationResponse();(response.data.jobPosting.applicationForm.sections[0].fieldEntries[0] as {isHidden:unknown}).isHidden=null;response.data.jobPosting.id='wrong-job';
 expect(inspectAshbyReadResponse(Buffer.from(JSON.stringify(response)),responseScope)).toMatchObject({condition:'RESPONSE_IDENTITY',evidence:{stage:'IDENTITY',identity:'MISMATCH'}});
});
it('extracts a visible required null-visibility field through complete hydration and comparison',async()=>{
 const response=jobHydrationResponse();const entry=response.data.jobPosting.applicationForm.sections[0].fieldEntries[8];expect(entry.isRequired).toBe(true);(entry as {isHidden:unknown}).isHidden=null;
 const {result}=await inspect({responses:{ApiJobPosting:response}});
 expect(result.observation?.questions).toHaveLength(12);expect(result.observation?.materialRequirements).toHaveLength(2);
 expect(result.observation?.questions.find(q=>q.externalQuestionId===entry.field.path)?.required).toBe(true);
 expect(result.diagnostics.filter(d=>d.category==='REQUIREDNESS_CHANGED')).toHaveLength(4);expect(result.diagnostics.filter(d=>d.category==='MISSING_APPROVED_REQUIRED_ANSWER')).toHaveLength(4);
 expect(result.diagnostics[0].inspectionEvidence?.discovery?.stage).toBe('COMPLETE');
});

function surveyResponse(value:unknown){const response=jobHydrationResponse(),survey=structuredClone(response.data.jobPosting.applicationForm);survey.sections[0].fieldEntries.splice(1);(survey.sections[0].fieldEntries[0] as {isHidden:unknown}).isHidden=value;survey.sourceFormDefinitionId='survey_definition';survey.id='survey-render';survey.sections[0].fieldEntries[0].id='survey-entry';survey.sections[0].fieldEntries[0].field.path='survey_fixture';(response.data.jobPosting.surveyForms as unknown[]).push(survey);return response;}
it.each([true,false,null])('accepts verified survey field-entry visibility %s',value=>{expect(validateAshbyReadResponse(Buffer.from(JSON.stringify(surveyResponse(value))),responseScope)).toBe('RESPONSE_VALIDATED');});
it.each([undefined,'false',0,{},[]])('rejects missing or invalid survey visibility %j',value=>{expect(inspectAshbyReadResponse(Buffer.from(JSON.stringify(surveyResponse(value))),responseScope)).toMatchObject({condition:'RESPONSE_SCHEMA',evidence:{path:'$.data.jobPosting.surveyForms[].sections[].fieldEntries[].isHidden',rule:'TYPE'}});});
it('does not grant null visibility to an unverified root property',()=>{const response=jobHydrationResponse();Object.assign(response.data.jobPosting,{isHidden:null});expect(validateAshbyReadResponse(Buffer.from(JSON.stringify(response)),responseScope)).toBe('RESPONSE_SCHEMA');});
it('collects independent errors without accepting or leaking rejected data',async()=>{
 const response=jobHydrationResponse();Object.assign(response.data.jobPosting,{title:null,isListed:'private-value'});(response.data.jobPosting.applicationForm.sections[0].fieldEntries[0] as {isRequired:unknown}).isRequired=null;
 const result=inspectAshbyReadResponse(Buffer.from(JSON.stringify(response)),responseScope);expect(result.condition).toBe('RESPONSE_SCHEMA');expect(result.mismatches?.totalMismatchCount).toBe(3);expect(result.mismatches?.truncated).toBe(false);
 expect(result.mismatches?.items.map(e=>e.path)).toEqual(['$.data.jobPosting.title','$.data.jobPosting.isListed','$.data.jobPosting.applicationForm.sections[].fieldEntries[].isRequired']);expect(JSON.stringify(result)).not.toContain('private-value');expect(result.evidence.identity).toBe('NOT_CHECKED');
 const {result:inspection}=await inspect({responses:{ApiJobPosting:response}});expect(inspection.observation).toBeNull();expect(inspection.diagnostics[0].inspectionEvidence?.requests.find(r=>r.operationHash===ashbyReadDocuments.ApiJobPosting)?.verification?.responseMismatches?.items).toHaveLength(3);
});
it('skips malformed parents and continues valid independent branches without fabricated children',()=>{
 const response=jobHydrationResponse();(response.data.jobPosting as {applicationForm:unknown}).applicationForm=null;(response.data.jobPosting as {surveyForms:unknown}).surveyForms=[null];
 const result=inspectAshbyReadResponse(Buffer.from(JSON.stringify(response)),responseScope);expect(result.mismatches?.items.map(e=>e.path)).toEqual(['$.data.jobPosting.applicationForm','$.data.jobPosting.surveyForms[]']);
});
it('bounds collected errors and traversal work with explicit truncation',()=>{
 const response=jobHydrationResponse();for(const entry of response.data.jobPosting.applicationForm.sections[0].fieldEntries)Object.assign(entry,{isRequired:null,isHidden:'private-value'});
 const result=inspectAshbyReadResponse(Buffer.from(JSON.stringify(response)),responseScope);expect(result.condition).toBe('RESPONSE_SCHEMA');expect(result.mismatches?.items).toHaveLength(16);expect(result.mismatches?.totalMismatchCount).toBe(28);expect(result.mismatches?.truncated).toBe(true);
 const large=jobHydrationResponse(),template=large.data.jobPosting.applicationForm.sections[0].fieldEntries[0];large.data.jobPosting.applicationForm.sections[0].fieldEntries=Array.from({length:232},(_,i)=>({...structuredClone(template),id:'entry-'+i,isRequired:i===231?null:true})) as typeof large.data.jobPosting.applicationForm.sections[0]['fieldEntries'];
 (large.data.jobPosting.surveyForms as unknown[]).push(structuredClone(large.data.jobPosting.applicationForm));
 const bounded=inspectAshbyReadResponse(Buffer.from(JSON.stringify(large)),responseScope);expect(bounded.condition).toBe('RESPONSE_SCHEMA');expect(bounded.mismatches?.workUnits).toBeLessThanOrEqual(4096);expect(bounded.mismatches?.totalMismatchCount).toBeNull();expect(bounded.mismatches?.truncated).toBe(true);
});
it.each([false,null])('extracts visible survey %s into a distinct review identity',async visibility=>{const {result}=await inspect({responses:{ApiJobPosting:surveyResponse(visibility)}});expect(result.observation?.questions).toHaveLength(13);expect(result.observation?.questions.filter(q=>q.context?.classification==='SURVEY')).toHaveLength(1);expect(result.diagnostics.some(d=>d.category==='SURVEY_REVIEW_REQUIRED')).toBe(true);expect(result.diagnostics[0].inspectionEvidence?.requests.filter(r=>r.route==='GRAPHQL').every(r=>r.verification?.condition==='RESPONSE_VALIDATED')).toBe(true);});
it('excludes hidden survey entries while preserving complete application extraction',async()=>{const {result}=await inspect({responses:{ApiJobPosting:surveyResponse(true)}});expect(result.observation?.questions).toHaveLength(12);expect(result.observation?.materialRequirements).toHaveLength(2);});

it('blocks unknown cross-origin POSTs before transmission without assigning safe semantics',async()=>{const {result,sent}=await inspect({extraCrossOrigin:true});const request=result.diagnostics[0].inspectionEvidence?.requests.find(r=>r.method==='POST'&&r.origin==='OTHER');expect(request).toMatchObject({classification:'UNKNOWN_POST',permitted:false,hydration:'UNKNOWN'});expect(sent.every(r=>Object.hasOwn(ashbyReadDocuments,r.operation))).toBe(true);expect(JSON.stringify(result)).not.toContain('unknown.example');});

it('keeps repeated labels and field paths distinct across multiple survey forms and stable rerenders',async()=>{
 const response=surveyResponse(null);const first=response.data.jobPosting.surveyForms[0] as ReturnType<typeof jobHydrationResponse>['data']['jobPosting']['applicationForm'];
 const second=structuredClone(first);second.sourceFormDefinitionId='survey_definition_two';second.id='survey-render-2';second.sections[0].fieldEntries[0].id='survey-entry-2';(response.data.jobPosting.surveyForms as unknown[]).push(second);
 const a=(await inspect({responses:{ApiJobPosting:response}})).result;expect(a.observation?.questions).toHaveLength(14);
 const surveys=a.observation!.questions.filter(q=>q.context?.classification==='SURVEY');expect(surveys).toHaveLength(2);expect(new Set(surveys.map(q=>q.externalQuestionId)).size).toBe(2);expect(surveys[0].questionText).toBe(surveys[1].questionText);
 first.sections[0].fieldEntries[0].id='rerender-entry-one';second.sections[0].fieldEntries[0].id='rerender-entry-two';
 const b=(await inspect({responses:{ApiJobPosting:response}})).result;
 expect(b.observation?.questions.filter(q=>q.context?.classification==='SURVEY').map(q=>q.externalQuestionId)).toEqual(surveys.map(q=>q.externalQuestionId));
});
it('retains separate section provenance, requiredness and optional survey questions',async()=>{
 const response=surveyResponse(null),survey=response.data.jobPosting.surveyForms[0] as ReturnType<typeof jobHydrationResponse>['data']['jobPosting']['applicationForm'];
 const next=structuredClone(survey.sections[0]);(next as {title:string|null}).title='Synthetic optional section';next.fieldEntries[0].id='second-section-entry';next.fieldEntries[0].isRequired=false;survey.sections.push(next);
 const {result}=await inspect({responses:{ApiJobPosting:response}});const questions=result.observation!.questions.filter(q=>q.context?.classification==='SURVEY');expect(questions.map(q=>q.required)).toEqual([true,false]);expect(questions.map(q=>q.context?.sectionId)).toEqual(['section:0','section:1']);expect(questions[1].context?.sectionLabel).toBe('Synthetic optional section');
 expect(result.diagnostics.filter(d=>d.category==='SURVEY_REVIEW_REQUIRED')).toHaveLength(2);
});
it.each(['Date','Score','SocialLink'])('fails closed for unsupported survey field type %s',async type=>{
 const response=surveyResponse(null);const survey=response.data.jobPosting.surveyForms[0] as ReturnType<typeof jobHydrationResponse>['data']['jobPosting']['applicationForm'];survey.sections[0].fieldEntries[0].field.type=type;
 const {result}=await inspect({responses:{ApiJobPosting:response}});expect(result.observation).toBeNull();expect(result.diagnostics[0].providerObservationCode).toBe('ASHBY_SURVEY_FIELD_TYPE_UNSUPPORTED');
});
it('reports conditional survey behavior without deciding its state',async()=>{
 const response=surveyResponse(null);const survey=response.data.jobPosting.surveyForms[0] as ReturnType<typeof jobHydrationResponse>['data']['jobPosting']['applicationForm'];Object.assign(survey.sections[0].fieldEntries[0].field,{condition:{unverified:'fixture'}});
 const {result}=await inspect({responses:{ApiJobPosting:response}});expect(result.observation).toBeNull();expect(result.diagnostics[0].providerObservationCode).toBe('ASHBY_SURVEY_CONDITIONAL_UNSUPPORTED');
});
it('reports missing source identity rather than treating survey questions as application questions',async()=>{
 const response=surveyResponse(null);const survey=response.data.jobPosting.surveyForms[0] as ReturnType<typeof jobHydrationResponse>['data']['jobPosting']['applicationForm'];(survey as {sourceFormDefinitionId:unknown}).sourceFormDefinitionId=null;
 const {result}=await inspect({responses:{ApiJobPosting:response}});expect(result.observation).toBeNull();expect(result.diagnostics[0].providerObservationCode).toBe('ASHBY_SURVEY_IDENTITY_AMBIGUOUS');
});
it('rejects survey requiredness that is unknown before rendering',async()=>{
 const response=surveyResponse(null);const survey=response.data.jobPosting.surveyForms[0] as ReturnType<typeof jobHydrationResponse>['data']['jobPosting']['applicationForm'];(survey.sections[0].fieldEntries[0] as {isRequired:unknown}).isRequired=null;
 const {result}=await inspect({responses:{ApiJobPosting:response}});expect(result.observation).toBeNull();expect(result.diagnostics[0].inspectionEvidence?.requests.find(r=>r.operationHash===ashbyReadDocuments.ApiJobPosting)?.verification?.responseEvidence?.path).toBe('$.data.jobPosting.surveyForms[].sections[].fieldEntries[].isRequired');
});

it('supports a synthetic survey-only observation without classifying it as an application question',async()=>{
 const {classifiedQuestionIdentity}=await import('../QuestionContext.js');const page=await browser.newPage();
 const context={classification:'SURVEY' as const,provider:'ASHBY',jobKey:'fixture/job',sourceFormId:'survey-only',sectionId:'section:0',sectionLabel:'Synthetic survey',providerQuestionId:'survey_only',fieldId:'survey_only',observationVersion:'ASHBY_FORM_CLASSIFICATION_V1',confidence:'VERIFIED' as const};
 try{await page.setContent('<form data-ashby-application-form><div class="ashby-survey-form-container"><div class="ashby-application-form-field-entry" data-field-entry-id="entry" data-field-path="survey_only"><label for="survey_only">Synthetic question</label><input id="survey_only" name="survey_only" required></div></div></form>');const result=await new AshbyAdapter().collectObservation(page,[{context,canonicalId:classifiedQuestionIdentity(context),renderEntryId:'entry',required:true,visible:true,fieldType:'String'}]);expect(result.questions).toHaveLength(1);expect(result.questions[0].context?.classification).toBe('SURVEY');expect(result.questions[0].required).toBe(true);expect(result.materialRequirements).toHaveLength(0);
 const production=new AshbyAdapter();const manifest=[{context,canonicalId:classifiedQuestionIdentity(context),renderEntryId:'entry',required:true,visible:true,fieldType:'String'}];
 await expect(production.collectObservation(page)).rejects.toMatchObject({code:'ASHBY_SURVEY_CLASSIFICATION_UNSUPPORTED'});
 await production.capabilities.readOnlyObservation!.collectClassifiedObservation!(page,manifest);
 expect((await production.collectObservation(page)).questions).toEqual(result.questions);
 const markup=await page.content();await page.goto('data:text/html,'+encodeURIComponent(markup));
 await expect(production.collectObservation(page)).rejects.toMatchObject({code:'ASHBY_SURVEY_CLASSIFICATION_UNSUPPORTED'});
 await expect(new AshbyAdapter().collectObservation(page,[{context:{...context,classification:'UNKNOWN'},canonicalId:'unknown',renderEntryId:'entry',required:true,visible:true,fieldType:'String'}])).rejects.toMatchObject({code:'ASHBY_SURVEY_CLASSIFICATION_UNSUPPORTED'});
 }finally{await page.close();}
});

it('does not approve cross-form reuse and detects only the materially changed survey item',async()=>{
 const {compareProviderForm}=await import('../FormCompatibilityDiagnostics.js');const {result}=await inspect({responses:{ApiJobPosting:surveyResponse(null)}});const observation=result.observation!;
 const expected=observation.questions.map(q=>({...q,active:true,fingerprint:'a'.repeat(64)}));
 const survey=observation.questions.find(q=>q.context?.classification==='SURVEY')!;
 const documents=observation.materialRequirements.map(m=>({externalId:m.externalFieldId,materialType:m.materialType,mime:'application/pdf',extension:'.pdf',required:m.required}));
 const stable=compareProviderForm(observation,expected,documents,[]);expect(stable.some(d=>d.category==='MISSING_APPROVED_REQUIRED_ANSWER'&&d.requirementIdentityHash)).toBe(true);
 const changed={...observation,questions:observation.questions.map(q=>q===survey?{...q,required:false,questionText:'Changed synthetic question'}:q)};
 const differences=compareProviderForm(changed,expected,documents,expected.map(q=>q.externalQuestionId));expect(differences).toHaveLength(1);expect(differences[0].category).toBe('QUESTION_MEANING_CHANGED');
 const removed={...observation,questions:observation.questions.filter(q=>q!==survey)};expect(compareProviderForm(removed,expected,documents,expected.map(q=>q.externalQuestionId)).some(d=>d.category==='REQUIRED_QUESTION_MISSING'||d.category==='QUESTION_IDENTITY_CHANGED')).toBe(true);
});

// Synthetic DOM-only cases; no employer network requests are made.
it.each([
 ['duplicate choices','<select id="q" name="q" required><option value="a">First</option><option value="a">Second</option></select>','ValueSelect','ASHBY_SURVEY_IDENTITY_AMBIGUOUS'],
 ['inactive conditional control','<input id="q" name="q" required disabled>','String','ASHBY_SURVEY_CONDITIONAL_UNSUPPORTED'],
 ['missing visible entry','<input id="q" name="q" required>','String','ASHBY_SURVEY_EXTRACTION_INCOMPLETE'],
] as const)('fails closed for %s',async(kind,control,fieldType,code)=>{
 const {classifiedQuestionIdentity}=await import('../QuestionContext.js');const page=await browser.newPage();
 const context={classification:'SURVEY' as const,provider:'ASHBY',jobKey:'fixture/job',sourceFormId:'synthetic-survey',sectionId:'section:0',sectionLabel:'Synthetic',providerQuestionId:'q',fieldId:'q',observationVersion:'ASHBY_FORM_CLASSIFICATION_V1',confidence:'VERIFIED' as const};
 const field={context,canonicalId:classifiedQuestionIdentity(context),renderEntryId:'entry',required:true,visible:true,fieldType};
 try{await page.setContent(`<form data-ashby-application-form><div class="ashby-survey-form-container"><div class="ashby-application-form-field-entry" data-field-entry-id="entry" data-field-path="q"><label for="q">Synthetic question</label>${control}</div></div></form>`);
 const fields=kind==='missing visible entry'?[field,{...field,context:{...context,providerQuestionId:'missing',fieldId:'missing'},canonicalId:'survey:missing',renderEntryId:'missing'}]:[field];
 await expect(new AshbyAdapter().collectObservation(page,fields)).rejects.toMatchObject({code});}finally{await page.close();}
});

it('compares survey type, requiredness, choices and section changes independently',async()=>{
 const {compareProviderForm}=await import('../FormCompatibilityDiagnostics.js');const {result}=await inspect({responses:{ApiJobPosting:surveyResponse(null)}});const observation=result.observation!;
 const expected=observation.questions.map(q=>({...q,active:true,fingerprint:'a'.repeat(64)}));const survey=observation.questions.find(q=>q.context?.classification==='SURVEY')!;
 const documents=observation.materialRequirements.map(m=>({externalId:m.externalFieldId,materialType:m.materialType,mime:'application/pdf',extension:'.pdf',required:m.required}));
 for(const [patch,category] of [
  [{required:!survey.required},'REQUIREDNESS_CHANGED'],
  [{answerType:'NUMBER'},'CONTROL_TYPE_CHANGED'],
  [{options:[{externalOptionId:'synthetic',value:'synthetic',label:'Synthetic',displayOrder:0}]},'ANSWER_CHOICE_UNAVAILABLE'],
  [{context:{...survey.context!,sectionId:'section:99'}},'QUESTION_IDENTITY_CHANGED'],
 ] as const){const changed={...observation,questions:observation.questions.map(q=>q===survey?{...q,...patch}:q)};const differences=compareProviderForm(changed,expected,documents,expected.map(q=>q.externalQuestionId));expect(differences.map(d=>d.category)).toContain(category);expect(new Set(differences.map(d=>d.requirementIdentityHash)).size).toBe(1);}
});

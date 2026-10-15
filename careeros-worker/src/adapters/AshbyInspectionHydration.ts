import {createHash} from 'node:crypto';
import type {Request,Route} from 'playwright';
import type {InspectionRequestEvidence,ProviderDataVerificationEvidence} from './AtsAdapter.js';
export const ASHBY_HYDRATION_CONTRACT='ASHBY_PUBLIC_FORM_READ_V1';
export const ashbyReadDocuments=Object.freeze({ApiJobPosting:'1e47d74f4e2d5c51dc83e6d610d6815a0cb4dc1df6d0f0fbe8647cf75a188c99',ApiOrganizationFromHostedJobsPageName:'58bd8614bf5154e4b05ff753a39b4d9abce2337885fba7aa1a6794aa62b55b18'} as const);
type Operation=keyof typeof ashbyReadDocuments;
type Json=Record<string,unknown>;
const object=(x:unknown):x is Json=>!!x&&typeof x==='object'&&!Array.isArray(x);
const keys=(x:Json,allowed:readonly string[])=>Object.keys(x).every(k=>allowed.includes(k));
const text=(x:unknown,max=4096):x is string=>typeof x==='string'&&x.length>0&&x.length<=max;
const uuid=(x:unknown):x is string=>typeof x==='string'&&/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/.test(x);
export interface AshbyReadContract {operation:Operation;query:string;variables:Json;slug:string;job:string;url:string;verification:ProviderDataVerificationEvidence}
function scope(value:string){const u=new URL(value),p=u.pathname.split('/').filter(Boolean);if(u.origin!=='https://jobs.ashbyhq.com'||u.username||u.password||u.search||u.hash||p.length<2||p.length>3||p.length===3&&p[2]!=='application'||! /^[a-z0-9][a-z0-9-]{0,99}$/.test(p[0]!)||!uuid(p[1]))return null;return {slug:p[0]!,job:p[1]!};}
/** Identity, query roots and route-derived public variables establish an anonymous inspection read.
 * Temporary unfilled rendering state is incidental; no applicant/application/session identifiers are accepted.
 * This contract is used ONLY by a fresh guarded-inspection capability session. */
export function matchAshbyRead(request:Request,authorized:string):{contract?:AshbyReadContract;verification:ProviderDataVerificationEvidence}{
 const verification:ProviderDataVerificationEvidence={operationType:'UNKNOWN',knownDocument:false,contractMatched:false,responseReceived:false,condition:'DESTINATION_MISMATCH',contractVersion:ASHBY_HYDRATION_CONTRACT,decision:'INSUFFICIENT_EVIDENCE'};
 const reject=(condition:ProviderDataVerificationEvidence['condition'])=>({verification:{...verification,condition}});
 try{
  const expected=scope(authorized),u=new URL(request.url());
  if(!expected||u.origin!=='https://jobs.ashbyhq.com'||u.username||u.password||u.hash||u.pathname!=='/api/non-user-graphql')return reject('DESTINATION_MISMATCH');
  if(request.method()!=='POST'||request.resourceType()!=='fetch')return reject('METHOD_OR_RESOURCE');
  if((request.headers?.()['content-type']??'').split(';')[0]?.trim().toLowerCase()!=='application/json')return reject('CONTENT_TYPE');
  const raw=request.postData();if(!raw||Buffer.byteLength(raw)>65536)return reject('BODY_LIMIT');
  const body:unknown=JSON.parse(raw);if(!object(body)||!keys(body,['operationName','query','variables'])||!object(body.variables)||typeof body.operationName!=='string'||typeof body.query!=='string')return reject('MALFORMED_BODY');
  const operation=body.operationName as Operation;const hash=createHash('sha256').update(operation+'|'+body.query).digest('hex');
  verification.operationType='QUERY';verification.knownDocument=Object.hasOwn(ashbyReadDocuments,operation)&&ashbyReadDocuments[operation]===hash;
  if(!verification.knownDocument)return reject('UNVERIFIED_DOCUMENT');
  if(u.searchParams.size!==1||u.searchParams.get('op')!==operation)return reject('ENDPOINT_PARAMETERS');
  const v=body.variables;
  if(v.organizationHostedJobsPageName!==expected.slug)return reject('VARIABLE_MISMATCH');
  if(operation==='ApiJobPosting'?!keys(v,['organizationHostedJobsPageName','jobPostingId'])||v.jobPostingId!==expected.job:!keys(v,['organizationHostedJobsPageName','searchContext'])||v.searchContext!==undefined&&v.searchContext!==null&&v.searchContext!=='JobPosting')return reject('VARIABLE_MISMATCH');
  verification.contractMatched=true;verification.condition='VERIFIED_CONTRACT';verification.decision='VERIFIED_INSPECTION_READ';
  return {verification,contract:{...expected,operation,query:body.query,variables:v,url:u.toString(),verification}};
 }catch{return reject('MALFORMED_BODY');}
}
const jobFields=['__typename','id','title','departmentName','departmentExternalName','locationName','locationAddress','workplaceType','employmentType','descriptionHtml','isListed','isConfidential','teamNames','secondaryLocationNames','compensationTierSummary','compensationTiers','applicationDeadline','compensationTierGuideUrl','scrapeableCompensationSalarySummary','compensationPhilosophyHtml','applicationLimitCalloutHtml','shouldAskForTextingConsent','shouldAskForWhatsAppConsent','candidateTextingPrivacyPolicyUrl','candidateTextingTermsAndConditionsUrl','legalEntityNameForTextingConsent','automatedProcessingLegalNotice','applicationForm','surveyForms','recaptchaAction'];
const orgFields=['__typename','organizationId','name','publicWebsite','customJobsPageUrl','hostedJobsPageSlug','allowJobPostIndexing','isDemoOrg','theme','appConfirmationTrackingPixelHtml','recruitingPrivacyPolicyUrl','activeFeatureFlags','timezone','candidateScheduleCancellationReasonRequirementStatus','showCookieBanner'];
const themeFields=['__typename','colors','showJobFilters','showLocationAddress','showTeams','showAutofillApplicationsBox','logoWordmarkImageUrl','logoSquareImageUrl','applicationSubmittedSuccessMessage','jobBoardTopDescriptionHtml','jobBoardBottomDescriptionHtml','jobPostingBackUrl'];
function safeForm(value:unknown):boolean {
 if(!object(value)||value.__typename!=='FormRender'||!keys(value,['__typename','id','formControls','errorMessages','formErrors','sections','sourceFormDefinitionId'])||!text(value.id)||!Array.isArray(value.sections)||value.sections.length>64||!Array.isArray(value.formControls)||value.formControls.length!==1||!Array.isArray(value.errorMessages)||value.errorMessages.length||!Array.isArray(value.formErrors)||value.formErrors.length)return false;
 if(value.sourceFormDefinitionId!==null&&!text(value.sourceFormDefinitionId))return false;
 if(!value.formControls.every(c=>object(c)&&keys(c,['__typename','identifier','title'])&&text(c.identifier)&&text(c.title)))return false;
 let fields=0;const identities=new Set<string>();
 for(const s of value.sections){
  if(!object(s)||!keys(s,['__typename','title','descriptionHtml','fieldEntries','isHidden'])||s.isHidden!==null&&typeof s.isHidden!=='boolean'||!Array.isArray(s.fieldEntries))return false;
  for(const entry of s.fieldEntries){
   if(++fields>232||!object(entry)||!keys(entry,['__typename','id','field','fieldValue','isRequired','descriptionHtml','isHidden'])||!text(entry.id)||identities.has(entry.id)||typeof entry.isRequired!=='boolean'||typeof entry.isHidden!=='boolean'||!object(entry.field)||!text(entry.field.path)||!['String','Email','File','Date','Number','Boolean','LongText','ValueSelect','MultiValueSelect','Phone','Score','SocialLink'].includes(String(entry.field.type))||!text(entry.field.title))return false;
   identities.add(entry.id);
   // An anonymous initial form may contain empty/default JSON values, never saved files.
   if(entry.fieldValue!==null&&(!object(entry.fieldValue)||entry.fieldValue.__typename!=='JSONBox'||!keys(entry.fieldValue,['__typename','value'])||!Object.hasOwn(entry.fieldValue,'value')||!(entry.fieldValue.value===null||entry.fieldValue.value===''||Array.isArray(entry.fieldValue.value)&&entry.fieldValue.value.length===0)))return false;
  }
 }
 return fields>0;
}
export function validateAshbyReadResponse(body:Buffer,c:Pick<AshbyReadContract,'operation'|'job'|'slug'>):ProviderDataVerificationEvidence['condition']{
 try{
  if(body.length>2097152)return 'RESPONSE_BOUND';const envelope:unknown=JSON.parse(body.toString());
  if(!object(envelope)||!keys(envelope,['data','errors']))return 'RESPONSE_SCHEMA';
  if(envelope.errors!==undefined&&(!Array.isArray(envelope.errors)||envelope.errors.length>0))return 'GRAPHQL_ERROR';
  if(!object(envelope.data))return 'RESPONSE_SCHEMA';
  if(c.operation==='ApiJobPosting'){
   const j=envelope.data.jobPosting;
   if(!keys(envelope.data,['jobPosting'])||!object(j)||!keys(j,jobFields)||j.__typename!=='JobPostingDetails'||!text(j.title)||typeof j.isListed!=='boolean'||typeof j.isConfidential!=='boolean'||!Array.isArray(j.surveyForms)||j.surveyForms.length>16||!safeForm(j.applicationForm)||!j.surveyForms.every(safeForm))return 'RESPONSE_SCHEMA';
   if(j.id!==c.job)return 'RESPONSE_IDENTITY';
  }else{
   const org=envelope.data.organization;
   if(!keys(envelope.data,['organization'])||!object(org)||!keys(org,orgFields)||org.__typename!=='Organization'||!uuid(org.organizationId)||!text(org.name)||!Array.isArray(org.activeFeatureFlags)||org.activeFeatureFlags.length>500||!org.activeFeatureFlags.every(f=>text(f,256))||typeof org.showCookieBanner!=='boolean'||!object(org.theme)||!keys(org.theme,themeFields))return 'RESPONSE_SCHEMA';
   if(org.hostedJobsPageSlug!==c.slug)return 'RESPONSE_IDENTITY';
  }
  return 'RESPONSE_VALIDATED';
 }catch{return 'RESPONSE_SCHEMA';}
}
export function ashbyReadHydration(authorized:string){
 const contracts=new WeakMap<Request,AshbyReadContract>();const active:AshbyReadContract[]=[];let failed=false;
 function classify(request:Request,ordinary:InspectionRequestEvidence):InspectionRequestEvidence{
  if(ordinary.route!=='GRAPHQL'||ordinary.classification==='APPLICATION_MUTATION')return ordinary;
  const match=matchAshbyRead(request,authorized);
  if(match.contract&&!failed){if(active.filter(c=>c.operation===match.contract!.operation).length>=2)return {...ordinary,permitted:false,hydration:'YES',verification:{...match.verification,contractMatched:false,decision:'INSUFFICIENT_EVIDENCE',condition:'REQUEST_LIMIT'}};active.push(match.contract);contracts.set(request,match.contract);return {...ordinary,classification:'VERIFIED_READ_ONLY_HYDRATION',permitted:true,hydration:'YES',verification:match.verification};}
  return {...ordinary,permitted:false,hydration:'YES',verification:{...match.verification,knownDocument:match.verification.knownDocument||ordinary.verification?.knownDocument===true,operationType:ordinary.verification?.operationType??match.verification.operationType}};
 }
 async function intercept(route:Route):Promise<boolean>{
  const request=route.request(),c=contracts.get(request);if(!c){if(new URL(request.url()).pathname==='/api/non-user-graphql'){failed=true;await route.abort();return true;}return false;}
  let response:Awaited<ReturnType<Route['fetch']>>|undefined;
  const reject=async(condition:ProviderDataVerificationEvidence['condition'])=>{failed=true;c.verification.condition=condition;if(condition==='HEADER_MISMATCH'){c.verification.contractMatched=false;c.verification.decision='INSUFFICIENT_EVIDENCE';}await route.abort().catch(()=>undefined);return true;};
  try{
   const headers=await request.allHeaders();
   if(headers.authorization||headers['proxy-authorization'])return await reject('HEADER_MISMATCH');
   response=await route.fetch({maxRedirects:0,maxRetries:0,timeout:10000,headers:{'content-type':'application/json','accept':'application/json','origin':'https://jobs.ashbyhq.com','referer':`https://jobs.ashbyhq.com/${c.slug}/${c.job}/application`,'cookie':'','authorization':'','proxy-authorization':'','x-ashby-client-request-timestamp':new Date().toISOString()},postData:JSON.stringify({operationName:c.operation,query:c.query,variables:c.variables})});
   c.verification.responseReceived=true;
   if(response.status()>=300&&response.status()<400||response.url()!==c.url)return await reject('RESPONSE_REDIRECT');
   if(response.status()!==200)return await reject('RESPONSE_STATUS');
   const responseHeaders=response.headers();if((responseHeaders['content-type']??'').split(';')[0]?.trim().toLowerCase()!=='application/json')return await reject('RESPONSE_CONTENT_TYPE');
   if(Number(responseHeaders['content-length']??0)>2097152)return await reject('RESPONSE_BOUND');
   const body=await response.body(),condition=validateAshbyReadResponse(body,c);if(condition!=='RESPONSE_VALIDATED')return await reject(condition);
   c.verification.condition=condition;
   await route.fulfill({status:200,headers:{'content-type':'application/json'},body});return true;
  }catch{return await reject('RESPONSE_UNAVAILABLE');}finally{await response?.dispose().catch(()=>undefined);}
 }
 async function settled(){const deadline=Date.now()+10000;while(active.some(c=>c.verification.condition==='VERIFIED_CONTRACT')&&Date.now()<deadline)await new Promise(resolve=>setTimeout(resolve,25));for(const c of active)if(c.verification.condition==='VERIFIED_CONTRACT'){c.verification.condition='RESPONSE_UNAVAILABLE';failed=true;}}
 return {classify,intercept,settled,failed:()=>failed};
}

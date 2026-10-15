import {describe,it,expect} from 'vitest';
import type {Request} from 'playwright';
import {classifyAshbyInspectionRequest as classify} from './AshbyInspectionRequests.js';
const job='https://jobs.ashbyhq.com/fixture/job';
const request=(url:string,method='GET',body='',kind='fetch')=>({url:()=>url,method:()=>method,postData:()=>body,resourceType:()=>kind,isNavigationRequest:()=>kind==='document'}) as Request;
describe('Ashby inspection request semantics',()=>{
 it('allows exact job GET and static resources but not unrelated data',()=>{expect(classify(request(job+'/application','GET','','document'),job).permitted).toBe(true);expect(classify(request('https://cdn.example/style.css','GET','','stylesheet'),job).permitted).toBe(true);expect(classify(request('https://jobs.ashbyhq.com/other/job'),job).permitted).toBe(false);});
 it.each(['ApiSubmitMultipleFormsAction','ApiCreateFileUploadHandle','ApiSetFormValueToFile','ApiSetFormValue'])('blocks known mutation %s and excludes raw request information',operationName=>{const evidence=classify(request('https://jobs.ashbyhq.com/api/non-user-graphql','POST',JSON.stringify({operationName,variables:{answer:'secret'},query:'query Private { value }'})),job);expect(evidence).toMatchObject({classification:'APPLICATION_MUTATION',hydration:'NO',permitted:false});expect(JSON.stringify(evidence)).not.toMatch(/secret|Private|variables/);});
 it('does not mistake query syntax, persisted operations, or unknown POST for proven read-only semantics',()=>{for(const body of ['{"query":"query Form { form }"}','{"operationName":"Unknown","extensions":{"persistedQuery":{"sha256Hash":"x"}}}','bad'])expect(classify(request('https://jobs.ashbyhq.com/api/non-user-graphql','POST',body),job).permitted).toBe(false);});
 it.each(['http://jobs.ashbyhq.com/fixture/job','https://user:secret@jobs.ashbyhq.com/fixture/job','https://jobs.ashbyhq.com:444/fixture/job'])('blocks unsafe destination %s',url=>expect(classify(request(url),job).permitted).toBe(false));
});

// Public query documents, not captured request bodies. No applicant data or credentials.
it.each([
 ['ashbyPublicJobPosting.graphql','ApiJobPosting','1e47d74f4e2d5c51dc83e6d610d6815a0cb4dc1df6d0f0fbe8647cf75a188c99'],
 ['ashbyPublicOrganization.graphql','ApiOrganizationFromHostedJobsPageName','58bd8614bf5154e4b05ff753a39b4d9abce2337885fba7aa1a6794aa62b55b18']
])('recognizes %s by exact saved identity but never grants authority',async(file,operationName,hash)=>{
 const {readFile}=await import('node:fs/promises');const query=await readFile(new URL('../fixtures/'+file,import.meta.url),'utf8');
 const evidence=classify(request('https://jobs.ashbyhq.com/api/non-user-graphql?op='+operationName,'POST',JSON.stringify({operationName,query,variables:{organizationHostedJobsPageName:'fixture',jobPostingId:'job'}})),job);
 expect(evidence).toMatchObject({classification:'GRAPHQL_QUERY_UNVERIFIED',operationHash:hash,permitted:false,verification:{operationType:'QUERY',knownDocument:true,contractMatched:false,responseReceived:false,condition:'UNVERIFIED_SEMANTICS'}});
 expect(JSON.stringify(evidence)).not.toMatch(/organizationHostedJobsPageName|jobPostingId|FormRenderParts|fieldValue/);
 const substituted=classify(request('https://jobs.ashbyhq.com/api/non-user-graphql','POST',JSON.stringify({operationName,query:query+'\nquery Other { privateField }'})),job);
 expect(substituted.permitted).toBe(false);expect(substituted.verification?.knownDocument).toBe(false);
});
it.each([
 ['mutation Save { saveDraft }','MUTATION'],['subscription Events { events }','SUBSCRIPTION'],
 ['query Named { first: form second: form }','QUERY'],['query A { form } query B { form }','QUERY'],
 ['query Form { ...Unknown } fragment Unknown on Query { save }','QUERY']
])('never authorizes unverified syntax %s',(query,type)=>{const evidence=classify(request('https://jobs.ashbyhq.com/api/non-user-graphql','POST',JSON.stringify({query})),job);expect(evidence.permitted).toBe(false);expect(evidence.verification).toMatchObject({operationType:type,contractMatched:false,responseReceived:false});});
it.each([
 ['[]','BATCH_UNSUPPORTED'],['[{"query":"query A { form }"},{"query":"mutation Save { save }"}]','BATCH_UNSUPPORTED'],
 ['{"extensions":{"persistedQuery":{"sha256Hash":"unknown"}}}','PERSISTED_QUERY_UNVERIFIED'],
 ['bad','MALFORMED_BODY'],['null','MALFORMED_BODY'],[' '.repeat(65537),'BODY_LIMIT']
])('records bounded rejection condition %s',(body,condition)=>{const evidence=classify(request('https://jobs.ashbyhq.com/api/non-user-graphql','POST',body),job);expect(evidence.permitted).toBe(false);expect(evidence.verification?.condition).toBe(condition);expect(JSON.stringify(evidence).length).toBeLessThan(800);});
it.each(['https://other.example/api/non-user-graphql','https://api.ashbyhq.com/api/non-user-graphql','https://jobs.ashbyhq.com/other-graphql'])('does not widen endpoint permissions %s',url=>expect(classify(request(url,'POST','{"query":"query Form { form }"}'),job).permitted).toBe(false));

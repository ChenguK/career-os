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

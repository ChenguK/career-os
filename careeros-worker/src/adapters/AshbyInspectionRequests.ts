import {createHash} from 'node:crypto';
import type {Request} from 'playwright';
import type {InspectionRequestEvidence} from './AtsAdapter.js';

/** Classification is provider-owned; unverified query syntax is never a read permission. */
export function classifyAshbyInspectionRequest(request:Request,authorizedUrl:string):InspectionRequestEvidence {
 const method=request.method();const safeMethod=['GET','HEAD','POST','PUT','PATCH','DELETE','OPTIONS'].includes(method)?method as InspectionRequestEvidence['method']:'OTHER';
 const base:InspectionRequestEvidence={method:safeMethod,origin:'UNEXPECTED',route:'UNKNOWN',classification:'UNKNOWN_REQUEST',permitted:false,hydration:'UNKNOWN',operationHash:null};
 try {
  const u=new URL(request.url()),job=new URL(authorizedUrl);
  if(u.protocol!=='https:'||u.username||u.password||u.port&&u.port!=='443')return base;
  const provider=['jobs.ashbyhq.com','api.ashbyhq.com'].includes(u.hostname);
  const resource=['script','stylesheet','image','font','media'].includes(request.resourceType());
  base.origin=provider?'PROVIDER':resource?'ASSET':'OTHER';
  if(u.pathname==='/api/non-user-graphql') {
   base.route='GRAPHQL';
   if(!provider||u.hostname!==job.hostname||method!=='POST')return base;
   try {
    const raw=request.postData();if(!raw||raw.length>65536)return base;
    const body=JSON.parse(raw) as {query?:unknown;operationName?:unknown};
    const operation=typeof body.operationName==='string'?body.operationName:'';
    const query=typeof body.query==='string'?body.query:'';
    base.operationHash=createHash('sha256').update(operation+'|'+query).digest('hex');
    const knownMutation=['ApiSubmitMultipleFormsAction','ApiCreateFileUploadHandle','ApiSetFormValueToFile','ApiSetFormValue'];
    if(knownMutation.includes(operation)||/^\s*mutation\b/.test(query))return {...base,classification:'APPLICATION_MUTATION',hydration:'NO'};
    if(/^\s*query\b/.test(query))return {...base,classification:'GRAPHQL_QUERY_UNVERIFIED'};
   }catch{/* Neither the body nor parse error is persisted. */}
   return {...base,classification:'UNKNOWN_POST'};
  }
  if(/(?:^|[/_-])(upload|submit|save|draft)(?:[/_-]|$)/i.test(u.pathname))return {...base,route:'APPLICATION_ACTION',classification:'APPLICATION_MUTATION',hydration:'NO'};
  if(!['GET','HEAD'].includes(method))return {...base,classification:method==='POST'?'UNKNOWN_POST':'UNKNOWN_REQUEST'};
  if(resource)return {...base,route:'PUBLIC_ASSET',classification:'PUBLIC_RESOURCE_READ',permitted:true,hydration:'NO'};
  if(request.isNavigationRequest())return {...base,route:'APPLICATION_VIEW',classification:'PUBLIC_PAGE_READ',permitted:true,hydration:'YES'};
  // No data-read exceptions for foreign origins, persisted query ids, or unknown GraphQL.
  if(provider&&u.hostname===job.hostname&&!u.search&&[job.pathname,job.pathname.replace(/\/application\/?$/,'')+'/application'].includes(u.pathname))return {...base,route:'PROVIDER_DATA',classification:'PUBLIC_DATA_READ',permitted:true,hydration:'YES'};
  return base;
 }catch{return base;}
}

import {createHash} from "node:crypto";
import type {Page,Request,Response} from "playwright";
import type {SubmissionAttempt} from "./AtsAdapter.js";

export const ASHBY_SUBMISSION_OPERATION="ApiSubmitMultipleFormsAction";
export const ASHBY_SUBMISSION_TIMEOUT_MS=10_000;

type SubmitResult={__typename?:unknown};
type SafeShape={errors?:unknown;data?:{submitMultipleFormsAction?:{
  applicationFormResult?:SubmitResult;surveyFormResults?:unknown;
}}};

/** Observes one provider-owned finalization operation and retains only a fixed structural classification. */
export async function observeAshbySubmission(page:Page,interaction:()=>Promise<void>,timeoutMs=ASHBY_SUBMISSION_TIMEOUT_MS):Promise<SubmissionAttempt>{
  let requestCount=0;let matching:Request|null=null;let resolveResponse:(value:Response)=>void=()=>undefined;
  const responsePromise=new Promise<Response>(resolve=>{resolveResponse=resolve;});
  const onRequest=(request:Request)=>{if(isAshbySubmissionRequest(request)){requestCount++;matching=request;}};
  const onResponse=(response:Response)=>{if(matching===response.request())resolveResponse(response);};
  page.on("request",onRequest);page.on("response",onResponse);
  try{
    await interaction();
    const response=await Promise.race([responsePromise,page.waitForTimeout(timeoutMs).then(()=>null)]);
    if(response!==null)await page.waitForTimeout(25);
    if(requestCount===0)return indeterminate("Finalization interaction did not produce the expected Ashby operation");
    if(requestCount!==1)return indeterminate("Ashby finalization produced an ambiguous operation sequence");
    if(response===null)return {interactionAttempted:true,outcome:"PROCESSING_TIMEOUT",confirmationStatePresent:false,
      providerSubmissionReferenceHash:null,safeMessage:"Ashby finalization remained pending through the verification window"};
    if(response.status()<200||response.status()>=300)return {interactionAttempted:true,outcome:"REJECTED",
      confirmationStatePresent:false,providerSubmissionReferenceHash:null,safeMessage:"Ashby rejected the finalization request"};
    let body:SafeShape;try{body=await response.json() as SafeShape;}catch{return indeterminate("Ashby returned an unrecognized finalization response");}
    if(Array.isArray(body.errors)&&body.errors.length>0)return {interactionAttempted:true,outcome:"REJECTED",
      confirmationStatePresent:false,providerSubmissionReferenceHash:null,safeMessage:"Ashby returned a finalization error"};
    const result=body.data?.submitMultipleFormsAction;const application=result?.applicationFormResult;
    const surveys=Array.isArray(result?.surveyFormResults)?result.surveyFormResults as SubmitResult[]:null;
    if(application?.__typename==="FormRender"||surveys?.some(value=>value?.__typename==="FormRender"))
      return {interactionAttempted:true,outcome:"REJECTED",confirmationStatePresent:false,
        providerSubmissionReferenceHash:null,safeMessage:"Ashby returned provider validation state"};
    if(application?.__typename==="FormSubmitSuccess"&&surveys!==null
      &&surveys.every(value=>value?.__typename==="FormSubmitSuccess")){
      const signature=`ASHBY|${ASHBY_SUBMISSION_OPERATION}|FormSubmitSuccess|${surveys.length}`;
      return {interactionAttempted:true,outcome:"ACCEPTED",confirmationStatePresent:true,
        providerSubmissionReferenceHash:createHash("sha256").update(signature).digest("hex"),
        safeMessage:"Ashby confirmed application submission"};
    }
    return indeterminate("Ashby returned an unrecognized finalization state");
  }finally{page.off("request",onRequest);page.off("response",onResponse);}
}

export function isAshbySubmissionRequest(request:Pick<Request,"url"|"method"|"postDataJSON">):boolean{
  let url:URL;try{url=new URL(request.url());}catch{return false;}
  if(request.method()!=="POST"||url.hostname!=="jobs.ashbyhq.com"||url.pathname!=="/api/non-user-graphql")return false;
  try{return (request.postDataJSON() as {operationName?:unknown}).operationName===ASHBY_SUBMISSION_OPERATION;}catch{return false;}
}

function indeterminate(message:string):SubmissionAttempt{return {interactionAttempted:true,outcome:"INDETERMINATE",
  confirmationStatePresent:false,providerSubmissionReferenceHash:null,safeMessage:message};}

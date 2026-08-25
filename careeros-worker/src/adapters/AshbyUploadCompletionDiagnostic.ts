import type { Locator, Page, Request } from "playwright";
import type { ResumeUploadDiagnostic, UploadNetworkObservation,
  UploadProviderVerificationOutcome, UploadWidgetObservation } from "../domain.js";

export const ASHBY_UPLOAD_DIAGNOSTIC_TIMEOUT_MS=10_000;
const POLL_MS=50,SETTLE_MS=250,MAX_RELEVANT_REQUESTS=20;

export async function observeAshbyUploadCompletion(page:Page,input:Locator,
  interaction:()=>Promise<void>,timeoutMs=ASHBY_UPLOAD_DIAGNOSTIC_TIMEOUT_MS):Promise<ResumeUploadDiagnostic>{
  const started=new WeakMap<Request,{sequence:number;at:number}>();
  const network:UploadNetworkObservation[]=[];let sequence=0,pendingCount=0,interactionStarted=false;
  const onRequest=(request:Request)=>{if(interactionStarted&&isLikelyUploadRequest(request)
    &&sequence<MAX_RELEVANT_REQUESTS){started.set(request,{sequence:++sequence,at:Date.now()});pendingCount++;}};
  const onResponse=(response:import("playwright").Response)=>{const value=started.get(response.request());if(!value)return;
    started.delete(response.request());pendingCount--;
    network.push(observation(response.request(),value,"COMPLETED",response.status()));};
  const onFailed=(request:Request)=>{const value=started.get(request);if(!value)return;
    started.delete(request);pendingCount--;network.push(observation(request,value,"FAILED",null));};
  page.on("request",onRequest);page.on("response",onResponse);page.on("requestfailed",onFailed);
  const began=Date.now();
  try{
    interactionStarted=true;await interaction();
    let widget=await inspectUploadWidget(input),lastChange=Date.now(),signature=JSON.stringify(widget);
    while(Date.now()-began<timeoutMs){
      const next=await inspectUploadWidget(input),nextSignature=JSON.stringify(next);
      if(nextSignature!==signature){signature=nextSignature;lastChange=Date.now();widget=next;}
      if(widget.successState||widget.errorState)return diagnostic(outcome(widget,network,false),network,widget,false,began,pendingCount);
      const requestsStarted=sequence>0,requestsFinished=network.length===sequence;
      if(requestsFinished&&requestsStarted&&Date.now()-lastChange>=SETTLE_MS)
        return diagnostic(outcome(widget,network,false),network,widget,false,began,pendingCount);
      await page.waitForTimeout(Math.min(POLL_MS,Math.max(1,timeoutMs-(Date.now()-began))));
    }
    widget=await inspectUploadWidget(input);
    return diagnostic(outcome(widget,network,true,pendingCount),network,widget,true,began,pendingCount);
  }finally{
    page.off("request",onRequest);page.off("response",onResponse);page.off("requestfailed",onFailed);
    pendingCount=0;
  }
}

function isLikelyUploadRequest(request:Request):boolean{
  let url:URL;try{url=new URL(request.url());}catch{return false;}
  return (url.hostname==="jobs.ashbyhq.com"||url.hostname.endsWith(".ashbyhq.com"))
    &&["POST","PUT","PATCH"].includes(request.method())
    &&["fetch","xhr"].includes(request.resourceType())
    &&/(?:^|[-_/])(upload|attachment|file|resume)(?:[-_/]|$)/i.test(url.pathname);
}

function observation(request:Request,value:{sequence:number;at:number},state:"COMPLETED"|"FAILED",status:number|null):UploadNetworkObservation{
  const url=new URL(request.url());return {sequence:value.sequence,method:request.method() as "POST"|"PUT"|"PATCH",
    host:url.hostname,pathname:sanitizePath(url.pathname),resourceType:request.resourceType() as "fetch"|"xhr",
    state,status,durationMs:Math.max(0,Date.now()-value.at)};
}

function sanitizePath(pathname:string):string{return pathname.split("/").map(part=>{
  if(/^[0-9a-f]{8}-[0-9a-f-]{27,}$/i.test(part)||/^\d+$/.test(part)||part.length>48)return ":id";
  return part.replace(/[^a-zA-Z0-9._-]/g,"");
}).join("/").slice(0,120);}

async function inspectUploadWidget(input:Locator):Promise<UploadWidgetObservation>{
  const count=await input.count();if(count!==1)return emptyWidget(count);
  return input.evaluate((element:HTMLInputElement)=>{
    const scope=(element.closest('[data-upload-state],[data-state],[data-testid],fieldset')
      ??element.parentElement?.parentElement??element.parentElement) as HTMLElement|null;
    const controls=scope?Array.from(scope.querySelectorAll<HTMLElement>('button,[role="button"]')):[];
    const action=(control:HTMLElement)=>`${control.dataset.action??""} ${control.dataset.testid??""}`.toLowerCase();
    const states=scope?[scope,...Array.from(scope.querySelectorAll<HTMLElement>('[data-upload-state],[data-state],[data-status]'))]:[];
    const state=states.map(node=>`${node.dataset.uploadState??""} ${node.dataset.state??""} ${node.dataset.status??""}`).join(" ").toLowerCase();
    const remove=controls.some(control=>/(?:^|[-_])(remove|delete|clear)(?:[-_]|$)/.test(action(control)));
    const replace=controls.some(control=>/(?:^|[-_])(replace|change)(?:[-_]|$)/.test(action(control)));
    const success=/(uploaded|attached|complete|success)/.test(state)||remove||replace;
    const error=/(error|failed|rejected)/.test(state);
    const progress=/(uploading|processing|progress|pending)/.test(state)
      ||(scope?.querySelector('[role="progressbar"],[aria-busy="true"]')??null)!==null;
    const additional=controls.some(control=>/(?:^|[-_])(upload|attach|save|continue|confirm)(?:[-_]|$)/.test(action(control))
      &&control.getAttribute("type")!=="submit");
    return {candidateCount:1,enabled:!element.disabled,attachmentPresent:success,
      removeControlPresent:remove,replaceControlPresent:replace,
      statusRolePresent:(scope?.querySelector('[role="status"],[aria-live]')??null)!==null,
      progressPresent:progress,errorState:error,successState:success,additionalActionPresent:additional};
  });
}

function emptyWidget(candidateCount:number):UploadWidgetObservation{return {candidateCount,enabled:false,
  attachmentPresent:false,removeControlPresent:false,replaceControlPresent:false,statusRolePresent:false,
  progressPresent:false,errorState:false,successState:false,additionalActionPresent:false};}

function outcome(widget:UploadWidgetObservation,network:UploadNetworkObservation[],timedOut:boolean,pendingCount=0):UploadProviderVerificationOutcome{
  if(widget.successState)return "PROVIDER_ACCEPTED";if(widget.errorState||network.some(item=>item.state==="FAILED"||(item.status??0)>=400))return "PROVIDER_REJECTED";
  if(timedOut&&pendingCount>0)return "PROVIDER_PROCESSING_TIMEOUT";
  return "PROVIDER_STATE_INDETERMINATE";
}

function diagnostic(outcome:UploadProviderVerificationOutcome,network:UploadNetworkObservation[],widget:UploadWidgetObservation,
  timedOut:boolean,began:number,pendingRequestCount:number):ResumeUploadDiagnostic{return {outcome,
    network:[...network].sort((a,b)=>a.sequence-b.sequence),widget,timedOut,
    observationDurationMs:Math.max(0,Date.now()-began),pendingRequestCount};}

import {useCallback,useEffect,useRef,useState} from "react";
import {batchAction,createApplicationBatch,getApplicationBatches,type ApplicationBatch,type BatchItem} from "../api/applicationBatchesApi";
import {getActiveSupervisedBrowserSession,getApplicationExecutionOperation,getApplicationPreparation,getApplicationTrackerRow,getProviderUploadOperation,type ApplicationExecutionOperation,type ApplicationPreparation,type ProviderUploadOperation,type SupervisedBrowserSession} from "../api/applicationsApi";
import type {ApplicationTrackerRow} from "../types/applicationTracker";

const terminal=new Set(["COMPLETED","SUBMITTED","SKIPPED","BLOCKED","FAILED"]);
export interface ApplicationActivity {row:ApplicationTrackerRow;batch:ApplicationBatch|null;execution:ApplicationExecutionOperation|null;upload:ProviderUploadOperation|null;browser:SupervisedBrowserSession|null;preparation:ApplicationPreparation|null;outcome?:BatchItem}
function applicantReason(message:string|undefined,fallback:string){return message&&!/SQL|exception|transaction|[A-Z]{3,}_[A-Z_]+|fingerprint|checkpoint|scope.hash/i.test(message)?message:fallback;}
function applicationProgress(activity:ApplicationActivity){
 const {row,batch,execution,upload,browser,preparation,outcome}=activity;
 if(row.applicationDate&&row.status!=="SAVED"&&row.status!=="PREPARING"||execution?.state==="CONFIRMED")return {label:"Submitted",message:execution?.state==="CONFIRMED"?"Application submitted successfully.":"This application is recorded as Applied.",start:false};
 if(row.status==="CLOSED"||outcome?.resultCode==="JOB_CLOSED")return {label:"Unavailable",message:"This position is no longer accepting applications.",start:false};
 if(!row.applicationUrl)return {label:"Needs You",message:"This application needs a working employer application link.",start:false};
 if(execution?.state==="INDETERMINATE")return {label:"Needs You",message:"CareerOS couldn't confirm whether the employer received your application. Check its saved status before any further employer action.",start:false};
 if(upload?.state==="INDETERMINATE")return {label:"Needs You",message:"CareerOS couldn't verify the earlier document upload. Check its saved status before repeating an employer action.",start:false};
 if(browser?.state==="WAITING_FOR_HUMAN"||row.nextBoundary?.actionableUserWork&&!["PREPARATION_APPROVAL","PREPARATION_AUTHORITY","MATERIAL_UPLOAD_AUTHORITY","INITIALIZE_PREPARATION"].includes(row.nextBoundary.kind))return {label:"Needs You",message:"CareerOS needs your help to continue this application.",start:false};
 const stages:Record<string,string>={AUTHORIZED:"Preparing application",PREPARING:"Preparing application",FORM_INSPECTED:"Verifying application",RESTORING_ANSWERS:"Filling application",UPLOADING_DOCUMENTS:"Uploading documents",UPLOADS_VERIFIED:"Verifying application",FINAL_FORM_VALIDATED:"Verifying application",SUBMISSION_INITIATED:"Submitting"};
 if(execution){if(stages[execution.state])return {label:stages[execution.state],message:"CareerOS is processing this application under its existing authorization.",start:false};return {label:execution.state==="FAILED"?"Failed":"Needs You",message:applicantReason(execution.message,"CareerOS stopped processing this application. Review its current status before continuing."),start:false};}
 if(upload&&!['CONFIRMED','RECONCILED_NO_APPLICATION_CHANGE'].includes(upload.state))return {label:"Needs You",message:applicantReason(upload.message,"The earlier document operation needs a status check before further processing."),start:false};
 if(row.nextBoundary?.actionableUserWork&&!["PREPARATION_APPROVAL","PREPARATION_AUTHORITY","MATERIAL_UPLOAD_AUTHORITY","INITIALIZE_PREPARATION"].includes(row.nextBoundary.kind))return {label:"Needs You",message:"CareerOS needs your help to continue this application.",start:false};
 if(browser?.active)return {label:"Preparing application",message:"CareerOS is working in the existing application browser.",start:false};
 if(batch){const item=batch.items.find(i=>i.applicationId===row.applicationId);if(item?.state==="WAITING_FOR_HUMAN")return {label:"Needs You",message:"CareerOS needs your answer or assistance to continue.",start:false};return {label:batch.state==="CREATED"?"Ready to start":"Preparing application",message:batch.state==="CREATED"?"This application's existing authorization is saved, but processing has not started.":"This application is already included in processing. A second execution will not be started.",start:false};}
 if(outcome&&["FAILED","BLOCKED"].includes(outcome.state)&&outcome.resultCode!=="APPLICATION_URL_REQUIRED")return {label:"Failed",message:applicantReason(outcome.safeReason??undefined,"CareerOS could not complete this application. Review its current status for the next step."),start:false};
 if(preparation?.session?.state==="FAILED"||row.lockState==="ARCHIVED"||row.lockState==="TESTING")return {label:"Unavailable",message:"Automatic processing is unavailable for this application. Review its current status for the next step.",start:false};
 return {label:"Ready to start",message:"CareerOS will complete and submit this application using your approved information and documents. Anything requiring your attention will go to Needs You.",start:row.status==="SAVED"||row.status==="PREPARING"};
}
export default function ApplicationProgress({row,dirty,revision,onReview,onEditLink,onRemove}:{row:ApplicationTrackerRow;dirty:boolean;revision:number;onReview:(kind?:string)=>void;onEditLink:()=>void;onRemove:()=>void}){
 const [activity,setActivity]=useState<ApplicationActivity>({row,batch:null,execution:null,upload:null,browser:null,preparation:null});
 const [checkedRevision,setCheckedRevision]=useState(-1);
 const [loaded,setLoaded]=useState(false),[error,setError]=useState(""),[busy,setBusy]=useState(false);
 const pending=useRef(false),generation=useRef(0),alive=useRef(true),starting=useRef(false);
 const refresh=useCallback(async()=>{if(row.applicationId===null||pending.current)return;pending.current=true;const version=generation.current;
  try{const [current,batches,execution,upload,browser,preparation]=await Promise.all([getApplicationTrackerRow(row.jobOpportunityId),getApplicationBatches(),getApplicationExecutionOperation(row.applicationId),getProviderUploadOperation(row.applicationId),getActiveSupervisedBrowserSession(row.applicationId),getApplicationPreparation(row.applicationId)]);
   if(!alive.current||generation.current!==version)return;
   if(current.applicationId!==row.applicationId||current.jobOpportunityId!==row.jobOpportunityId)throw new Error("Application identity changed");
   const latest=batches.filter(b=>b.items.some(i=>i.applicationId===row.applicationId)).sort((a,b)=>b.id-a.id)[0];
   setActivity({row:current,outcome:latest?.items.find(i=>i.applicationId===row.applicationId),batch:batches.find(b=>b.items.some(i=>i.applicationId===row.applicationId&&!terminal.has(i.state)))??null,execution,upload,browser,preparation});setLoaded(true);setCheckedRevision(revision);setError("");
  }catch{if(alive.current){setLoaded(false);setError("Current progress is unavailable. Refresh to check this application before starting.");}}finally{pending.current=false;}
 },[row.applicationId,row.jobOpportunityId,revision]);
 useEffect(()=>{alive.current=true;const initial=setTimeout(()=>void refresh(),0);const timer=setInterval(()=>void refresh(),3000);window.addEventListener("focus",refresh);return()=>{alive.current=false;clearTimeout(initial);clearInterval(timer);window.removeEventListener("focus",refresh);};},[refresh,revision]);
 async function start(existing=false){if(starting.current||dirty||!loaded||checkedRevision!==revision||!existing&&!applicationProgress(activity).start)return;starting.current=true;generation.current++;setBusy(true);setError("");try{const batch=existing?activity.batch!:await createApplicationBatch([row.applicationId!]);setActivity(a=>({...a,batch}));const started=await batchAction(batch.id,"start",false);setActivity(a=>({...a,batch:started}));await refresh();}catch{setError("CareerOS couldn't start processing. Your information is saved. Refresh to check whether this application is already included before trying again.");}finally{starting.current=false;setBusy(false);}}
 const progress=applicationProgress(activity),current=activity.row,ready=loaded&&checkedRevision===revision;
 const needs=progress.label==="Needs You"||progress.label==="Unavailable"||progress.label==="Failed";
 const uncertain=activity.execution?.state==="INDETERMINATE"||activity.upload?.state==="INDETERMINATE";
 return <section aria-labelledby="application-progress-heading"><h2 id="application-progress-heading">Preparation &amp; Progress</h2>
 <p role="status"><strong>{ready?progress.label:"Checking application progress…"}</strong></p>{ready&&<p>{progress.message}</p>}
 {progress.label==="Submitted"&&current.applicationDate&&<p>Application date: {current.applicationDate}</p>}
 {ready&&progress.start&&<button type="button" disabled={busy||dirty} onClick={()=>void start()}>{busy?"Starting…":"Start This Application"}</button>}
 {ready&&activity.batch?.state==="CREATED"&&!activity.execution&&<button type="button" disabled={busy||dirty} onClick={()=>void start(true)}>Resume authorized processing</button>}
 {dirty&&<p>Save your changes before starting this application.</p>}
 {ready&&(current.status==="CLOSED"||activity.outcome?.resultCode==="JOB_CLOSED")?<button type="button" onClick={onRemove}>Remove from Active Applications</button>:ready&&!current.applicationUrl?<button type="button" onClick={onEditLink}>Edit Application Link</button>:ready&&needs&&<button type="button" onClick={()=>onReview(activity.execution||activity.upload?"APPLICATION_EXECUTION":current.nextBoundary?.kind)}>{uncertain?activity.execution?"Check Submission Status":"Check Attachment Status":"Review Needs You"}</button>}
 {ready&&activity.execution&&["UPLOADS_VERIFIED","FINAL_FORM_VALIDATED","SUBMISSION_INITIATED","CONFIRMED"].includes(activity.execution.state)&&<p>Employer attachment completion was verified for the documents used in this execution.</p>}
 {error&&<p role="alert">{error}</p>}<button type="button" disabled={busy} onClick={()=>void refresh()}>Refresh Progress</button>
 </section>;
}

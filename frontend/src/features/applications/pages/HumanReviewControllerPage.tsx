import { useEffect, useMemo, useState } from "react";
import { useSearchParams } from "react-router-dom";
import { getApplicationBatch, setBatchHumanAvailability, type ApplicationBatch } from "../api/applicationBatchesApi";
import { getApplications, getHumanReviewTasks, reconcileHumanReviewQueue, type HumanReviewTask } from "../api/applicationsApi";
import HumanAvailabilityPrompt from "../components/HumanAvailabilityPrompt";
import LocalNeedsYouPanel from "../components/LocalNeedsYouPanel";
import HumanReviewPanel from "../components/HumanReviewPanel";

export default function HumanReviewControllerPage() {
  const [localWorkStarted,setLocalWorkStarted]=useState(false);
  const [params] = useSearchParams();
  const batchId = Number(params.get("batchId"));
  const manualApplicationId = Number(params.get("applicationId"));
  const requestedTaskId = Number(params.get("taskId"));
  const [batch,setBatch]=useState<ApplicationBatch|null>(null),[labels,setLabels]=useState(new Map<number,{company:string|null;role:string}>());
  const [accepted,setAccepted]=useState<number|null>(null),[manualTasks,setManualTasks]=useState<HumanReviewTask[]>([]),[error,setError]=useState("");

  useEffect(()=>{let cancelled=false;void getApplications().then(apps=>{if(!cancelled)setLabels(new Map(apps.map(app=>[app.id,{company:app.companyName,role:app.positionTitle}])));});return()=>{cancelled=true;};},[]);
  useEffect(()=>{if(!Number.isSafeInteger(manualApplicationId)||manualApplicationId<=0)return;let cancelled=false;const load=()=>getHumanReviewTasks(manualApplicationId).then(tasks=>{if(!cancelled){setManualTasks(tasks.filter(task=>task.state!=="RESOLVED"));if(tasks.some(task=>task.state!=="RESOLVED"&&isLocalTask(task)))setLocalWorkStarted(true);setError("")}}).catch(e=>{console.error("Needs You tasks unavailable",e);if(!cancelled)setError("CareerOS couldn't continue this step. Nothing was submitted.")});void reconcileHumanReviewQueue(manualApplicationId).then(load).catch(e=>{console.error("Needs You reconciliation failed",e);void load()});const timer=window.setInterval(()=>void load(),1000);return()=>{cancelled=true;clearInterval(timer);};},[manualApplicationId]);
  useEffect(()=>{if(!Number.isSafeInteger(batchId)||batchId<=0)return;let cancelled=false;const load=()=>getApplicationBatch(batchId).then(next=>{if(!cancelled)setBatch(next);}).catch(e=>setError(e instanceof Error?e.message:"Attention channel could not load."));void load();const timer=window.setInterval(()=>void load(),1000);return()=>{cancelled=true;clearInterval(timer);};},[batchId]);
  const waiting=useMemo(()=>batch?.items.find(item=>item.state==="WAITING_FOR_HUMAN")??null,[batch]);
  async function decideBatch(value:"YES"|"SAVE_FOR_LATER"|"TIMEOUT"){try{await setBatchHumanAvailability(batchId,value);if(value==="YES"&&waiting)setAccepted(waiting.applicationId);else window.close();}catch(e){setError(e instanceof Error?e.message:"Availability decision failed.");}}
  if(Number.isSafeInteger(manualApplicationId)&&manualApplicationId>0){
    const selected=Number.isSafeInteger(requestedTaskId)&&requestedTaskId>0?manualTasks.filter(task=>task.id===requestedTaskId):manualTasks;
    const uploadRunning=manualTasks.some(task=>task.externalControlId==="CAREEROS_PROVIDER_UPLOAD_AUTHORITY"&&task.state==="IN_PROGRESS");
    const providerTasks=manualTasks.filter(task=>["CAPTCHA","PROVIDER_INTERACTION","FINAL_REVIEW"].includes(task.taskKind??""));
    const currentTasks=uploadRunning&&providerTasks.length?providerTasks:selected.length?selected:manualTasks;
    return <main className="human-review-controller">{localWorkStarted||currentTasks.length?<NeedsYouWork key={manualApplicationId} applicationId={manualApplicationId} tasks={currentTasks} taskId={uploadRunning&&providerTasks.length?providerTasks[0].id:selected.length?requestedTaskId:undefined} forceLocal={localWorkStarted&&currentTasks.length===0} onClose={()=>window.close()} onResolved={()=>setLocalWorkStarted(true)}/>:<>{error&&<p role="alert">{error}</p>}<p role="status">No Needs You task is currently available for this application.</p></>}</main>;
  }
  if(!Number.isSafeInteger(batchId)||batchId<=0)return <main className="human-review-controller"><p>No typed Needs You task is available.</p></main>;
  if(accepted!==null)return <main className="human-review-controller"><h1>CareerOS needs you</h1><AcceptedNeedsYou applicationId={accepted} onClose={()=>window.close()} onResolved={()=>setAccepted(null)}/></main>;
  const label=waiting?labels.get(waiting.applicationId):undefined;
  return <main className="human-review-controller"><h1>CareerOS needs you</h1>{error&&<p role="alert">{error}</p>}{waiting&&batch?.humanAvailabilityMode==="ASK_EACH_TIME"?<HumanAvailabilityPrompt kind={waiting.compactReason??"MANUAL"} company={label?.company} role={label?.role} onDecision={value=>void decideBatch(value)}/>:<p role="status">{batch?"Monitoring this batch for Needs You tasks…":"Connecting to CareerOS…"}</p>}</main>;
}

function isLocalTask(task:HumanReviewTask){if(task.externalControlId==="CAREEROS_RESUME_SELECTION")return true;if(task.taskKind==="PROVIDER_INTERACTION")return false;return task.taskKind==="APPLICANT_QUESTION"||task.taskKind==="HUMAN_ONLY_NARRATIVE"||task.taskKind==="LOCAL_MATERIAL"||task.externalControlId!==null&&(task.compactStatus==="QUESTION"||task.externalControlId==="HUMAN_COVER_LETTER_PDF");}
function NeedsYouWork({applicationId,tasks,taskId,forceLocal=false,onClose,onResolved}:{applicationId:number;tasks:HumanReviewTask[];taskId?:number;forceLocal?:boolean;onClose:()=>void;onResolved?:()=>void}){return forceLocal||tasks.some(isLocalTask)?<LocalNeedsYouPanel applicationId={applicationId} onClose={onClose} onResolved={onResolved}/>:<HumanReviewPanel applicationId={applicationId} taskId={taskId} onClose={onClose} onResolved={onResolved}/>;}
function AcceptedNeedsYou({applicationId,onClose,onResolved}:{applicationId:number;onClose:()=>void;onResolved:()=>void}){const[tasks,setTasks]=useState<HumanReviewTask[]|null>(null),[error,setError]=useState("");useEffect(()=>{let cancelled=false;void getHumanReviewTasks(applicationId).then(value=>{if(!cancelled)setTasks(value.filter(task=>task.state!=="RESOLVED"));}).catch(reason=>{console.error("Accepted Needs You task unavailable",reason);setError("CareerOS couldn't continue this step. Nothing was submitted.")});return()=>{cancelled=true;};},[applicationId]);if(error)return <p role="alert">{error}</p>;if(tasks===null)return <p role="status">Loading Needs You tasks…</p>;return <NeedsYouWork applicationId={applicationId} tasks={tasks} onClose={onClose} onResolved={onResolved}/>;}

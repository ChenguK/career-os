import SupervisedBrowserReadiness from '../components/SupervisedBrowserReadiness';
import ReadOnlyInspectionControls from '../components/ReadOnlyInspectionControls';
import { useEffect, useMemo, useState, type ReactNode } from "react";
import { useSearchParams } from "react-router-dom";
import { getApplicationBatch, setBatchHumanAvailability, type ApplicationBatch } from "../api/applicationBatchesApi";
import { getHumanReviewTasks, reconcileHumanReviewQueue, getNeedsYouPacket, getApplicationExecutionOperation, getProviderUploadOperation, type ProviderUploadAssessment, type NeedsYouPacket, type HumanReviewTask, getActiveSupervisedBrowserSession, presentSupervisedController, decideSupervisedReadiness, commandSupervisedBrowserSession, saveHumanReviewTask, type SupervisedBrowserSession } from "../api/applicationsApi";
import HumanAvailabilityPrompt from "../components/HumanAvailabilityPrompt";
import LocalNeedsYouPanel from "../components/LocalNeedsYouPanel";
import HumanReviewPanel from "../components/HumanReviewPanel";
import {apiRequest} from "../../../shared/api/apiClient";
import type {ResumePacket} from "../components/ResumeSelection";
import {returnToCareerOS} from "../components/needsYouPresentation";

export default function HumanReviewControllerPage() {
  const [params] = useSearchParams();
  const batchId = Number(params.get("batchId"));
  const manualApplicationId = Number(params.get("applicationId"));
  const requestedTaskId = Number(params.get("taskId"));
  const preparationReview = params.get("activity") === "preparation";
  const [batch,setBatch]=useState<ApplicationBatch|null>(null);
  const [accepted,setAccepted]=useState<number|null>(null),[manualTasks,setManualTasks]=useState<HumanReviewTask[]|null>(null),[error,setError]=useState("");

  useEffect(()=>{if(!Number.isSafeInteger(manualApplicationId)||manualApplicationId<=0)return;let cancelled=false;const load=()=>getHumanReviewTasks(manualApplicationId).then(tasks=>{if(!cancelled){setManualTasks(tasks.filter(task=>task.state!=="RESOLVED"));setError("")}}).catch(e=>{console.error("Needs You tasks unavailable",e);if(!cancelled)setError("CareerOS couldn't continue this step. Nothing was submitted.")});void reconcileHumanReviewQueue(manualApplicationId).then(load).catch(e=>{console.error("Needs You reconciliation failed",e);void load()});const timer=window.setInterval(()=>void load(),1000);return()=>{cancelled=true;clearInterval(timer);};},[manualApplicationId]);
  useEffect(()=>{if(!Number.isSafeInteger(batchId)||batchId<=0)return;let cancelled=false;const load=()=>getApplicationBatch(batchId).then(next=>{if(!cancelled)setBatch(next);}).catch(e=>setError(e instanceof Error?e.message:"Attention channel could not load."));void load();const timer=window.setInterval(()=>void load(),1000);return()=>{cancelled=true;clearInterval(timer);};},[batchId]);
  const waiting=useMemo(()=>batch?.items.find(item=>item.state==="WAITING_FOR_HUMAN")??null,[batch]);
  async function decideBatch(value:"YES"|"SAVE_FOR_LATER"|"TIMEOUT"){try{await setBatchHumanAvailability(batchId,value);if(value==="YES"&&waiting)setAccepted(waiting.applicationId);else window.close();}catch(e){setError(e instanceof Error?e.message:"Availability decision failed.");}}
  if(Number.isSafeInteger(manualApplicationId)&&manualApplicationId>0){
    if(manualTasks===null)return <main className="human-review-controller"><p role={error?"alert":"status"}>{error||"Checking the current application step…"}</p><ReturnToCareerOS/></main>;
    const selected=Number.isSafeInteger(requestedTaskId)&&requestedTaskId>0?manualTasks.filter(task=>task.id===requestedTaskId):manualTasks;
    const uploadRunning=manualTasks.some(task=>task.externalControlId==="CAREEROS_PROVIDER_UPLOAD_AUTHORITY"&&task.state==="IN_PROGRESS");
    const providerTasks=manualTasks.filter(task=>task.externalControlId!=="CAREEROS_SUPERVISED_READINESS"&&["CAPTCHA","PROVIDER_INTERACTION","FINAL_REVIEW"].includes(task.taskKind??""));
    const inspectionTask=manualTasks.find(task=>task.externalControlId?.startsWith("CAREEROS_READ_ONLY_INSPECTION:"));
    const continuationTask=providerTasks.find(task=>task.externalControlId==='CAREEROS_ATTACHMENT_CHECK');
    const readiness=manualTasks.find(task=>task.externalControlId==='CAREEROS_SUPERVISED_READINESS');
    const currentTasks=inspectionTask?[inspectionTask]:continuationTask?[continuationTask]:readiness&&!providerTasks.length?[readiness]:(uploadRunning||manualTasks.some(t=>t.externalControlId==="CAREEROS_SUPERVISED_READINESS"))&&providerTasks.length?providerTasks:selected.length?selected:manualTasks;
    return <main className="human-review-controller"><NeedsYouWork key={manualApplicationId} applicationId={manualApplicationId} tasks={currentTasks} taskId={currentTasks[0]?.id} forceLocal={preparationReview||currentTasks.length===0} preparationReview={preparationReview} onClose={()=>window.close()} onResolved={()=>undefined}/>{error&&<p role="alert">{error}</p>}</main>;
  }
  if(!Number.isSafeInteger(batchId)||batchId<=0)return <main className="human-review-controller"><p>No application step is available.</p><ReturnToCareerOS/></main>;
  if(accepted!==null)return <main className="human-review-controller"><AcceptedNeedsYou applicationId={accepted} onClose={()=>window.close()} onResolved={()=>setAccepted(null)}/></main>;
  return <main className="human-review-controller">{error&&<p role="alert">{error}</p>}{waiting&&batch?.humanAvailabilityMode==="ASK_EACH_TIME"?<NeedsYouWork key={waiting.applicationId} applicationId={waiting.applicationId} tasks={[]} onClose={()=>window.close()}><HumanAvailabilityPrompt kind={waiting.compactReason??"MANUAL"} onDecision={value=>void decideBatch(value)}/></NeedsYouWork>:<><h1>CareerOS</h1><p role="status">{batch?"Monitoring this batch for Needs You tasks…":"Connecting to CareerOS…"}</p><ReturnToCareerOS/></>}</main>;
}

function isLocalTask(task:HumanReviewTask){if(task.externalControlId==="CAREEROS_RESUME_SELECTION")return true;if(task.taskKind==="PROVIDER_INTERACTION")return false;return task.taskKind==="APPLICANT_QUESTION"||task.taskKind==="HUMAN_ONLY_NARRATIVE"||task.taskKind==="LOCAL_MATERIAL"||task.externalControlId!==null&&(task.compactStatus==="QUESTION"||task.externalControlId==="HUMAN_COVER_LETTER_PDF");}
function NeedsYouWork({applicationId,tasks,taskId,forceLocal=false,preparationReview=false,onClose,onResolved,children}:{applicationId:number;tasks:HumanReviewTask[];taskId?:number;forceLocal?:boolean;preparationReview?:boolean;onClose:()=>void;onResolved?:()=>void;children?:ReactNode}) {
 const [packet,setPacket]=useState<NeedsYouPacket|null>(null),[resume,setResume]=useState<ResumePacket|null>(null),[metadataError,setMetadataError]=useState(false),[executionState,setExecutionState]=useState<string|null>(null),[executionMessage,setExecutionMessage]=useState<string|null>(null),[authorizedDocuments,setAuthorizedDocuments]=useState<ProviderUploadAssessment["documents"]|null>(null);
 useEffect(()=>{let active=true,inFlight=false;
  const load=async()=>{if(inFlight)return;inFlight=true;try{const results=await Promise.allSettled([getNeedsYouPacket(applicationId),apiRequest<ResumePacket>(`/api/applications/${applicationId}/resume-selection`),getApplicationExecutionOperation(applicationId),getProviderUploadOperation(applicationId)]);if(active){const [next,materials,executionResult,uploadResult]=results;if(next.status==="fulfilled")setPacket(next.value);if(materials.status==="fulfilled")setResume(materials.value);const execution=executionResult.status==="fulfilled"?executionResult.value:null,upload=uploadResult.status==="fulfilled"?uploadResult.value:null;const currentUpload=upload?.state==="RECONCILED_NO_APPLICATION_CHANGE"?null:upload;setExecutionState(execution?.state??currentUpload?.state??null);setExecutionMessage(execution?.message??currentUpload?.message??null);setAuthorizedDocuments(execution?.review.documents??currentUpload?.scope?.documents??null);setMetadataError(results.some(result=>result.status==="rejected"));}}catch{if(active)setMetadataError(true);}finally{inFlight=false;}};
  void load();const timer=window.setInterval(()=>void load(),2000);return()=>{active=false;window.clearInterval(timer);};
 },[applicationId]);
 const [companionSession,setCompanionSession]=useState<SupervisedBrowserSession|null>(null),[companionPaused,setCompanionPaused]=useState(false),[companionError,setCompanionError]=useState('');
 useEffect(()=>{const id=companionSession?.sessionId;if(!id)return;const depart=()=>{navigator.sendBeacon?.(`/api/supervised-browser-sessions/${id}/controller/absence`,new Blob([JSON.stringify({applicationId})],{type:'application/json'}));};window.addEventListener('pagehide',depart);return()=>window.removeEventListener('pagehide',depart);},[applicationId,companionSession?.sessionId]);
 async function companionAction(action:'pause'|'resume'|'cancel'){if(!companionSession)return;try{if(action==='cancel'){const current=tasks.find(t=>t.state!=='RESOLVED');if(!current)throw new Error('No current task');await commandSupervisedBrowserSession(companionSession.sessionId,applicationId,current.id,'cancel');}else{await decideSupervisedReadiness(applicationId,companionSession.sessionId,action==='resume');setCompanionPaused(action==='pause');if(action==='pause'){const current=tasks.find(t=>t.state!=='RESOLVED');if(current)await saveHumanReviewTask(applicationId,current.id);}}setCompanionError('');}catch{setCompanionError('CareerOS could not confirm that session action. Check the current browser before retrying.');}}
 useEffect(()=>{if(tasks.some(t=>t.externalControlId?.startsWith('CAREEROS_READ_ONLY_INSPECTION:')))return;let stopped=false,inFlight=false;const pulse=async()=>{if(inFlight||document.visibilityState==='hidden')return;inFlight=true;try{const session=await getActiveSupervisedBrowserSession(applicationId);if(!stopped&&session?.active&&session.applicationId===applicationId){const gate=await presentSupervisedController(applicationId,session.sessionId);if(!stopped){setCompanionSession(gate?session:null);setCompanionPaused(Boolean(gate?.launchClaimed&&!gate.accepted));}}else if(!stopped){setCompanionSession(null);setCompanionPaused(false);}}catch{/* The readiness panel reports connection failures; do not turn UI presence into execution permission. */}finally{inFlight=false;}};void pulse();const timer=window.setInterval(()=>void pulse(),2000);return()=>{stopped=true;window.clearInterval(timer);};},[applicationId,tasks]);
 const [questionReview,setQuestionReview]=useState(false);
 const inspectionTask=tasks.find(task=>task.externalControlId?.startsWith("CAREEROS_READ_ONLY_INSPECTION:"));
 const currentPreparationRequested=packet?.continuation?.action==='CONTINUE_APPLICATION';
 const readinessTask=!currentPreparationRequested&&tasks.find(task=>task.externalControlId==="CAREEROS_SUPERVISED_READINESS");
 const ownedProviderTask=!currentPreparationRequested&&tasks.some(task=>task.supervisedBrowserSessionId===companionSession?.sessionId&&task.preparationSessionId===companionSession?.preparationSessionId&&companionSession?.active&&['CAPTCHA','PROVIDER_INTERACTION','FINAL_REVIEW'].includes(task.taskKind??''));
 const selectedResume=resume?.choices.find(choice=>choice.id===resume.selectedMaterialId);
 const cover=packet?.coverLetter;
 const submitted=packet?.nextBoundary?.kind==="APPLIED";
 const processing=executionState!==null&&["AUTHORIZED","DISPATCHED","RUNNING","PREPARING","FORM_INSPECTED","RESTORING_ANSWERS","UPLOADING_DOCUMENTS","UPLOAD_ATTEMPTED","UPLOADS_VERIFIED","FINAL_FORM_VALIDATED","SUBMISSION_INITIATED"].includes(executionState);
 const status=inspectionTask?"Read-only review":submitted?"Submitted":processing?"In progress":packet?.nextBoundary?.actionableUserWork||tasks.length?"Needs attention":"Checking";
 return <div className="application-controller">
  <header className="controller-heading"><div><h1>{packet?.company??"Application"}</h1><p>{packet?.role??"Checking application details…"}</p></div><span className="controller-status">{status}</span></header>
  {!questionReview&&<p className="controller-explanation" role="status">{inspectionTask?"Review the employer form without changing your application.":metadataError?"CareerOS couldn't confirm the current application state. Check its status before continuing.":executionMessage??(submitted?"CareerOS has recorded this application as submitted.":packet?.items.length?"Your application needs your input before CareerOS can continue.":"Review your application materials and the next step.")}</p>}
  {!questionReview&&<section className="controller-materials" aria-labelledby="controller-materials-heading"><h2 id="controller-materials-heading">Application Materials</h2>
   <dl><div><dt>Résumé</dt><dd>{authorizedDocuments?.find(d=>d.materialType==="RESUME")?.filename??selectedResume?.filename??(resume?"No résumé selected":"Checking selected résumé…")}</dd></div><div><dt>Cover letter</dt><dd>{authorizedDocuments?.find(d=>d.materialType==="COVER_LETTER")?.filename??(cover?.selected?cover.deliveryFilename??cover.originalFilename??"Selected document":packet?"No cover letter selected":"Checking selected cover letter…")}</dd></div></dl>

  </section>}
  <section className="controller-next-step" aria-labelledby="controller-next-step-heading"><h2 id="controller-next-step-heading" className={questionReview?"visually-hidden":undefined}>{questionReview?"Current application activity":"Next Step"}</h2>
   <fieldset className="controller-step" aria-label="Current application step" disabled={!ownedProviderTask&&!readinessTask&&!inspectionTask&&!children&&(!packet||!questionReview&&(metadataError||!resume))}>{children??(readinessTask?<SupervisedBrowserReadiness applicationId={applicationId} task={readinessTask}/>:inspectionTask?<ReadOnlyInspectionControls applicationId={applicationId} task={inspectionTask} onClose={onClose}/>:forceLocal||!ownedProviderTask&&packet?.continuation&&packet.continuation.state!=="PROVIDER_ACTIVITY"||!ownedProviderTask&&tasks.some(isLocalTask)?<LocalNeedsYouPanel applicationId={applicationId} onClose={onClose} onResolved={onResolved} onQuestionReviewChange={setQuestionReview} preparationReview={preparationReview}/>:<HumanReviewPanel key={tasks.map(t=>t.id).join(',')} applicationId={applicationId} taskId={taskId} onClose={onClose} onResolved={onResolved}/>)}</fieldset>
  </section>
  {companionSession?.active&&!readinessTask&&!inspectionTask&&<section aria-label="Companion session controls">{companionPaused?<><p role="status">Saved for later. Your pending step is preserved.</p><button type="button" onClick={()=>void companionAction('resume')}>Resume this supervised step</button></>:<button type="button" onClick={()=>void companionAction('pause')}>Save for Later</button>}<button type="button" onClick={()=>void companionAction('cancel')}>Cancel Session</button>{companionError&&<p role="alert">{companionError}</p>}</section>}
  <ReturnToCareerOS/>
 </div>;
}
function ReturnToCareerOS() {
 const [blocked,setBlocked]=useState(false);
 return <footer className="controller-return"><button type="button" onClick={()=>setBlocked(!returnToCareerOS())}>Return to CareerOS</button>{blocked&&<p role="status">Your browser couldn't focus the main tab. <a href="/applications" target="_blank" rel="noopener noreferrer">Open CareerOS in a main tab</a>, or switch to the existing CareerOS tab.</p>}</footer>;
}
function AcceptedNeedsYou({applicationId,onClose,onResolved}:{applicationId:number;onClose:()=>void;onResolved:()=>void}){const[tasks,setTasks]=useState<HumanReviewTask[]|null>(null),[error,setError]=useState("");useEffect(()=>{let cancelled=false;void getHumanReviewTasks(applicationId).then(value=>{if(!cancelled)setTasks(value.filter(task=>task.state!=="RESOLVED"));}).catch(reason=>{console.error("Accepted Needs You task unavailable",reason);setError("CareerOS couldn't continue this step. Nothing was submitted.")});return()=>{cancelled=true;};},[applicationId]);if(error)return <p role="alert">{error}</p>;if(tasks===null)return <p role="status">Loading Needs You tasks…</p>;return <NeedsYouWork applicationId={applicationId} tasks={tasks} onClose={onClose} onResolved={onResolved}/>;}

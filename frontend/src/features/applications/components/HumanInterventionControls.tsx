import{useEffect,useState}from"react";
import{commandSupervisedBrowserSession,getHumanInterventionDecision,humanInterventionAction,startRecoverableHumanIntervention,type HumanInterventionDecision,type HumanInterventionRecoveryOperation,type HumanReviewTask}from"../api/applicationsApi";

export default function HumanInterventionControls({applicationId,task}:{applicationId:number;task:HumanReviewTask}){
 const[decision,setDecision]=useState<HumanInterventionDecision|null>(null),[recovery,setRecovery]=useState<HumanInterventionRecoveryOperation|null>(null),[busy,setBusy]=useState(false),[error,setError]=useState(""),[message,setMessage]=useState("");
 const load=()=>getHumanInterventionDecision(applicationId,task.id).then(setDecision);
 useEffect(()=>{let active=true;void getHumanInterventionDecision(applicationId,task.id).then(value=>{if(active)setDecision(value)}).catch(reason=>{if(active)setError(reason instanceof Error?reason.message:"Needs You state is unavailable.")});return()=>{active=false};},[applicationId,task.id]);
 async function control(action:"start"|"continue") {if(!decision?.lifecycleOpaqueId)return;setBusy(true);setError("");try{const next=await humanInterventionAction(applicationId,task.id,action);await commandSupervisedBrowserSession(next.lifecycleOpaqueId!,applicationId,task.id,"focus");setDecision(next);setMessage("The existing supervised browser is ready for you.");}catch(reason){setError(reason instanceof Error?reason.message:"The supervised browser is no longer available.");await load().catch(()=>undefined);}finally{setBusy(false)}}
 async function handBack(){if(!decision?.lifecycleOpaqueId)return;setBusy(true);setError("");try{const next=await humanInterventionAction(applicationId,task.id,"hand-back");await commandSupervisedBrowserSession(next.lifecycleOpaqueId!,applicationId,task.id,"hand-back");setDecision(next);setMessage("CareerOS is resuming in the same browser and will verify the challenge.");}catch(reason){setError(reason instanceof Error?reason.message:"CareerOS could not resume this browser.");await load().catch(()=>undefined);}finally{setBusy(false)}}
 async function startRecoverable(){if(busy)return;setBusy(true);setError("");try{const started=await startRecoverableHumanIntervention(applicationId,task.id,`human-task-${task.id}`);setRecovery(started);setMessage("CareerOS is reopening the application and restoring the approved information for your task.");}catch(reason){console.error("Human-intervention start failed",reason);setError("CareerOS couldn't continue this step. Nothing was submitted.");await load().catch(()=>undefined);}finally{setBusy(false)}}
 if(!decision)return <p role="status">Loading intervention state…</p>;
 const state=decision.interventionState;
 return <section aria-label="Human intervention controls"><h3>{state==="RECOVERY_REQUIRED"&&task.compactStatus==="CAPTCHA"?"Needs You: CAPTCHA":state==="USER_IN_CONTROL"?"You're in control":state==="HAND_BACK_REQUESTED"||state==="RESUMING"?"Resuming":state==="COMPLETED"?"Completed":"Needs your action"}</h3>
  {task.compactStatus==="CAPTCHA"&&state!=="RECOVERY_REQUIRED"&&<p>Complete the CAPTCHA in the supervised browser, then return control to CareerOS.</p>}
  {state==="RECOVERY_REQUIRED"&&decision.recoverEligible&&<p>CareerOS needs to reopen this application and restore the information and file you already approved before you can complete the CAPTCHA. Your application will not be submitted.</p>}
  {state==="RECOVERY_REQUIRED"&&!decision.recoverEligible&&<p>CareerOS cannot safely start this task because the approved application state is no longer available.</p>}
  {decision.startAllowed&&<button disabled={busy} onClick={()=>void control("start")}>Start</button>}
  {decision.continueAllowed&&state!=="USER_IN_CONTROL"&&<button disabled={busy} onClick={()=>void control("continue")}>Continue</button>}
  {state==="USER_IN_CONTROL"&&decision.continueAllowed&&<button disabled={busy} onClick={()=>void handBack()}>Hand Back</button>}
  {state==="RECOVERY_REQUIRED"&&decision.recoverEligible&&!recovery&&<button disabled={busy} onClick={()=>void startRecoverable()}>{busy?"Starting…":"Start"}</button>}
  {recovery&&<p role="status">CareerOS is preparing the application for this task.</p>}
  {(state==="HAND_BACK_REQUESTED"||state==="RESUMING")&&<p role="status">CareerOS is checking the same supervised browser. No new run is being started.</p>}
  {message&&<p role="status">{message}</p>}{error&&<p role="alert">{error}</p>}
 </section>;
}

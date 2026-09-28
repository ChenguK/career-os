import{useEffect,useState}from"react";
import{commandSupervisedBrowserSession,getHumanInterventionDecision,humanInterventionAction,type HumanInterventionDecision,type HumanReviewTask}from"../api/applicationsApi";

export default function HumanInterventionControls({applicationId,task}:{applicationId:number;task:HumanReviewTask}){
 const[decision,setDecision]=useState<HumanInterventionDecision|null>(null),[busy,setBusy]=useState(false),[error,setError]=useState(""),[message,setMessage]=useState("");
 const load=()=>getHumanInterventionDecision(applicationId,task.id).then(setDecision);
 useEffect(()=>{let active=true;void getHumanInterventionDecision(applicationId,task.id).then(value=>{if(active)setDecision(value)}).catch(reason=>{if(active)setError(reason instanceof Error?reason.message:"Needs You state is unavailable.")});return()=>{active=false};},[applicationId,task.id]);
 async function control(action:"start"|"continue") {if(!decision?.lifecycleOpaqueId)return;setBusy(true);setError("");try{const next=await humanInterventionAction(applicationId,task.id,action);await commandSupervisedBrowserSession(next.lifecycleOpaqueId!,applicationId,task.id,"focus");setDecision(next);setMessage("The existing supervised browser is ready for you.");}catch(reason){setError(reason instanceof Error?reason.message:"The supervised browser is no longer available.");await load().catch(()=>undefined);}finally{setBusy(false)}}
 async function handBack(){if(!decision?.lifecycleOpaqueId)return;setBusy(true);setError("");try{const next=await humanInterventionAction(applicationId,task.id,"hand-back");await commandSupervisedBrowserSession(next.lifecycleOpaqueId!,applicationId,task.id,"hand-back");setDecision(next);setMessage("CareerOS is resuming in the same browser and will verify the challenge.");}catch(reason){setError(reason instanceof Error?reason.message:"CareerOS could not resume this browser.");await load().catch(()=>undefined);}finally{setBusy(false)}}
 async function recover(){setBusy(true);setError("");try{await humanInterventionAction(applicationId,task.id,"recover");setMessage("Fresh recovery authorization is required. No browser or provider action has been started.");await load();}catch(reason){setError(reason instanceof Error?reason.message:"Recovery is unavailable.");}finally{setBusy(false)}}
 if(!decision)return <p role="status">Loading intervention state…</p>;
 const state=decision.interventionState;
 return <section aria-label="Human intervention controls"><h3>{state==="RECOVERY_REQUIRED"?"Recovery required":state==="USER_IN_CONTROL"?"You're in control":state==="HAND_BACK_REQUESTED"||state==="RESUMING"?"Resuming":state==="COMPLETED"?"Completed":"Needs your action"}</h3>
  {task.compactStatus==="CAPTCHA"&&state!=="RECOVERY_REQUIRED"&&<p>Complete the CAPTCHA in the supervised browser, then return control to CareerOS.</p>}
  {state==="RECOVERY_REQUIRED"&&<p>The browser used for this CAPTCHA is no longer active. CareerOS needs permission to safely rebuild the application state before you can try again.</p>}
  {decision.startAllowed&&<button disabled={busy} onClick={()=>void control("start")}>Start</button>}
  {decision.continueAllowed&&state!=="USER_IN_CONTROL"&&<button disabled={busy} onClick={()=>void control("continue")}>Continue</button>}
  {state==="USER_IN_CONTROL"&&decision.continueAllowed&&<button disabled={busy} onClick={()=>void handBack()}>Hand Back</button>}
  {decision.recoverEligible&&<button disabled={busy} onClick={()=>void recover()}>Recover</button>}
  {(state==="HAND_BACK_REQUESTED"||state==="RESUMING")&&<p role="status">CareerOS is checking the same supervised browser. No new run is being started.</p>}
  {message&&<p role="status">{message}</p>}{error&&<p role="alert">{error}</p>}
 </section>;
}

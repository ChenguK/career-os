import {useEffect,useState} from "react";
import {apiRequest} from "../../../shared/api/apiClient";
interface Constraint {blocked:boolean;message:string|null}
export default function ApplicationConstraint({applicationId,onSkip}:{applicationId:number;onSkip:()=>void}){
 const [value,setValue]=useState<Constraint|null>(null),[busy,setBusy]=useState(false),[error,setError]=useState("");
 useEffect(()=>{let active=true;void apiRequest<Constraint>(`/api/applications/${applicationId}/preparation/constraint`).then(result=>{if(active)setValue(result);}).catch(()=>{});return()=>{active=false;};},[applicationId]);
 async function decide(decision:string){setBusy(true);setError("");try{setValue(await apiRequest<Constraint>(`/api/applications/${applicationId}/preparation/constraint`,{method:"POST",headers:{"Content-Type":"application/json"},body:JSON.stringify({decision})}));if(decision==="SKIP")onSkip();}catch(reason){setError(reason instanceof Error?reason.message:"Your choice was not saved. Please try again.");}finally{setBusy(false);}}
 if(!value?.blocked)return null;
 return <section aria-label="Work arrangement conflict"><h4>This role conflicts with your remote-only requirement</h4><p>{value.message}</p><p>No further assisted writing or automated submission can proceed until you decide.</p><button disabled={busy} onClick={()=>void decide("SKIP")}>Skip This Application</button><button disabled={busy} onClick={()=>void decide("OVERRIDE_THIS_APPLICATION")}>Make an Exception for This Application</button>{error&&<p role="alert">{error}</p>}</section>;
}

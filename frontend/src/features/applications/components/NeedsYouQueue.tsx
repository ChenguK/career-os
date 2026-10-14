import {useEffect,useState} from "react";
import {getNeedsYouQueue} from "../api/applicationsApi";
import type {ApplicationTrackerRow} from "../types/applicationTracker";
/** Progress is confirmed by the authoritative query, never by window.closed. */
export default function NeedsYouQueue({onReview,onClose}:{onReview:(id:number)=>void;onClose:()=>void}){
 const [rows,setRows]=useState<ApplicationTrackerRow[]|null>(null),[error,setError]=useState("");
 useEffect(()=>{let live=true,pending=false;async function refresh(){if(pending)return;pending=true;try{const result=await getNeedsYouQueue();if(live){setRows(result);setError("");}}catch{if(live)setError("Couldn't refresh the queue. Your work is unchanged.");}finally{pending=false;}}void refresh();const timer=window.setInterval(()=>void refresh(),2000);window.addEventListener("focus",refresh);return()=>{live=false;clearInterval(timer);window.removeEventListener("focus",refresh);};},[]);
 const next=rows?.[0];
 return <section className="needs-you-summary" aria-label="Needs You queue"><h2>Needs You queue</h2>{error&&<p role="alert">{error}</p>}{rows===null?<p>Checking current work…</p>:next?<><p>{rows.length} applications currently need you. Ordered by earliest outstanding task.</p><h3>{next.companyName} — {next.positionTitle}</h3><p>{next.nextBoundary?.compactStatus??next.humanReviewDetail}</p><button onClick={()=>next.applicationId&&onReview(next.applicationId)}>Review required action</button><p>This application stays in the queue until CareerOS confirms its work is no longer actionable. Closing a window does not complete it.</p></>:<p role="status">You're all caught up. No applicant-owned actions remain. This does not mean applications were submitted.</p>}<button onClick={onClose}>Return to tracker</button></section>;
}

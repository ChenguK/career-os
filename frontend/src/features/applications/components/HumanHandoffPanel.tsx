import {useEffect,useState} from "react";
export interface HumanHandoff {explanation:string;checklist:readonly string[];orientationPeriodMs:number;overallTimeoutMs:number;browserActive:boolean;finalReview:boolean;}
export default function HumanHandoffPanel({request,onContinue,onCancel}:{request:HumanHandoff;onContinue:()=>void;onCancel:()=>void}){
  const [elapsed,setElapsed]=useState(0);useEffect(()=>{const started=Date.now(),timer=setInterval(()=>setElapsed(Date.now()-started),250);return()=>clearInterval(timer);},[request]);
  const orientation=Math.max(0,Math.ceil((request.orientationPeriodMs-elapsed)/1000)),overall=Math.max(0,Math.ceil((request.overallTimeoutMs-elapsed)/1000));
  return <section role="dialog" aria-modal="true" aria-labelledby="human-handoff-heading" className="human-handoff"><h2 id="human-handoff-heading">Action needed in the open application</h2>
    <p>{request.explanation}</p>{request.finalReview&&<p><strong>CareerOS has prepared the application. Nothing has been submitted.</strong></p>}
    <ul>{request.checklist.map(item=><li key={item}>{item}</li>)}</ul><p>Provider browser: {request.browserActive?"Active":"Closed"}</p>
    <p>{orientation>0?`Protected orientation period: ${orientation}s`:`Orientation period complete`} • Overall timeout: {Math.floor(overall/60)}:{String(overall%60).padStart(2,"0")}</p>
    <div><button type="button" onClick={onContinue}>Continue</button><button type="button" onClick={onCancel}>Cancel</button></div></section>;}

import{useEffect,useMemo,useState}from"react";
import{useSearchParams}from"react-router-dom";
import{getApplicationBatch,setBatchHumanAvailability,type ApplicationBatch}from"../api/applicationBatchesApi";
import{getApplications}from"../api/applicationsApi";
import HumanAvailabilityPrompt from"../components/HumanAvailabilityPrompt";
import HumanReviewPanel from"../components/HumanReviewPanel";

export default function HumanReviewControllerPage(){
 const[params]=useSearchParams(),batchId=Number(params.get("batchId")),manualApplicationId=Number(params.get("applicationId"));const[batch,setBatch]=useState<ApplicationBatch|null>(null),[labels,setLabels]=useState(new Map<number,{company:string|null;role:string}>()),[accepted,setAccepted]=useState<number|null>(null),[error,setError]=useState("");
 useEffect(()=>{if(!Number.isSafeInteger(batchId)||batchId<=0)return;let cancelled=false;const load=()=>Promise.all([getApplicationBatch(batchId),getApplications()]).then(([next,apps])=>{if(cancelled)return;setBatch(next);setLabels(new Map(apps.map(app=>[app.id,{company:app.companyName,role:app.positionTitle}])));}).catch(e=>setError(e instanceof Error?e.message:"Attention channel could not load."));void load();const timer=window.setInterval(()=>void load(),1000);return()=>{cancelled=true;clearInterval(timer);};},[batchId]);
 const waiting=useMemo(()=>batch?.items.find(item=>item.state==="WAITING_FOR_HUMAN")??null,[batch]);
 async function decide(value:"YES"|"SAVE_FOR_LATER"|"TIMEOUT"){try{await setBatchHumanAvailability(batchId,value);if(value==="YES"&&waiting)setAccepted(waiting.applicationId);else window.close();}catch(e){setError(e instanceof Error?e.message:"Availability decision failed.");}}
 if(Number.isSafeInteger(manualApplicationId)&&manualApplicationId>0)return <main className="human-review-controller"><h1>CareerOS needs you</h1><HumanReviewPanel applicationId={manualApplicationId} autoStartFirst onClose={()=>window.close()}/></main>;
 if(!Number.isSafeInteger(batchId)||batchId<=0)return <main className="human-review-controller"><h1>CareerOS needs you</h1><p>Waiting for the Human Review task to initialize…</p></main>;
 if(accepted!==null)return <main className="human-review-controller"><HumanReviewPanel applicationId={accepted} autoStartBatchId={batchId} onClose={()=>window.close()} onResolved={()=>setAccepted(null)}/></main>;
 const label=waiting?labels.get(waiting.applicationId):undefined;
 return <main className="human-review-controller"><h1>CareerOS needs you</h1>{error&&<p role="alert">{error}</p>}{waiting&&batch?.humanAvailabilityMode==="ASK_EACH_TIME"?<HumanAvailabilityPrompt kind={waiting.compactReason??"MANUAL"} company={label?.company} role={label?.role} onDecision={value=>void decide(value)}/>:<p role="status">{batch?"Monitoring this batch for Human Review…":"Connecting to CareerOS…"}</p>}</main>;
}

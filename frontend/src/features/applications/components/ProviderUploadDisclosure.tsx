import {useEffect,useState} from "react";
import {getProviderUploadAssessment,type ProviderUploadAssessment} from "../api/applicationsApi";

/** Read-only capability checkpoint. No authority is inferred from opening this view. */
export default function ProviderUploadDisclosure({applicationId}:{applicationId:number}){
 const [assessment,setAssessment]=useState<ProviderUploadAssessment|null>(null);
 const [error,setError]=useState("");const [retry,setRetry]=useState(0);
 useEffect(()=>{let active=true;
  const timer=window.setTimeout(()=>{setAssessment(null);setError("");
   void getProviderUploadAssessment(applicationId).then(value=>{if(active)setAssessment(value);}).catch(()=>{if(active)setError("CareerOS couldn't check employer upload readiness. No upload was started.");});
  },0);
  return()=>{active=false;window.clearTimeout(timer);};
 },[applicationId,retry]);
 return <section aria-label="Employer document upload">
  <h3>{assessment?.documents.length&&assessment.documents.every(document=>document.verified)?"Your documents are ready":"Employer document upload"}</h3>
  {error?<p role="alert">{error}</p>:!assessment?<p role="status">Checking employer upload readiness…</p>:<>
   <p>Destination: {assessment.employer} · {assessment.provider??"Provider not verified"}</p>
   {assessment.destinationUrl&&<p>Employer application address: {assessment.destinationUrl}</p>}
   <ul>{assessment.documents.map(document=><li key={document.materialId}>{document.materialType==="RESUME"?"Résumé":"Cover letter"}: {document.filename} · {document.verified?"Ready":"Needs reconciliation"}</li>)}</ul>
   <p>Uploading sends these documents outside CareerOS to the employer's application system. It does not submit your application.</p>
   <p><strong>Employer upload is not available yet.</strong></p>
   {assessment.blockers.map((blocker,index)=><p key={`${blocker.code}-${index}`}>{blocker.message}</p>)}
  </>}
  <button type="button" onClick={()=>setRetry(value=>value+1)}>Check upload readiness again</button>
 </section>;
}

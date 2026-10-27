import {useState} from "react";
import {type HumanReviewTask} from "../api/applicationsApi";
import {batchAction,createApplicationBatch,getApplicationBatch} from "../api/applicationBatchesApi";

export default function PreparationApprovalPanel({task,onClose,onResolved}:{task:HumanReviewTask;onClose:()=>void;onResolved?:()=>void}){
 const [busy,setBusy]=useState(false),[error,setError]=useState("");
 async function approve(){setBusy(true);setError("");try{const existing=task.batchId===null?null:await getApplicationBatch(task.batchId);if(existing?.state==="RUNNING")throw new Error("CareerOS is already processing this application. Return to its progress view; no duplicate run was started.");const batch=existing&&["CREATED","PAUSED"].includes(existing.state)?existing:await createApplicationBatch([task.applicationId]);await batchAction(batch.id,batch.state==="PAUSED"?"resume":"start");if(onResolved)onResolved();else onClose();}catch(reason){setError(reason instanceof Error?reason.message:"CareerOS could not continue preparation.");}finally{setBusy(false);}}
 return <section role="dialog" aria-labelledby="preparation-approval-heading"><h2 id="preparation-approval-heading">Start This Application</h2><p>CareerOS will complete and submit this application using your approved information and documents. Anything requiring your attention will go to Needs You.</p>{error&&<p role="alert">{error}</p>}<button className="primary-action" disabled={busy} onClick={()=>void approve()}>{busy?"Starting…":"Start This Application"}</button><button disabled={busy} onClick={onClose}>Save for Later</button></section>;
}

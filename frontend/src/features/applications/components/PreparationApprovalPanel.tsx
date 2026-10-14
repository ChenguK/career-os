import {useState} from "react";
import {automationAction,getApplicationAutomation,type HumanReviewTask} from "../api/applicationsApi";
import {batchAction} from "../api/applicationBatchesApi";

export default function PreparationApprovalPanel({task,onClose,onResolved}:{task:HumanReviewTask;onClose:()=>void;onResolved?:()=>void}){
 const [busy,setBusy]=useState(false),[error,setError]=useState("");
 async function approve(){setBusy(true);setError("");try{const current=await getApplicationAutomation(task.applicationId);if(current.state==="NOT_APPROVED")await automationAction(task.applicationId,"approve-prep");if(task.batchId!==null)await batchAction(task.batchId,"resume");onResolved?.();onClose();}catch(reason){setError(reason instanceof Error?reason.message:"CareerOS could not continue preparation.");}finally{setBusy(false);}}
 return <section role="dialog" aria-labelledby="preparation-approval-heading"><h2 id="preparation-approval-heading">Approve application preparation</h2><p>{task.explanation}</p><p>CareerOS will inspect the application requirements and prepare answers and materials for your review.</p><p role="note">This permission does not authorize submission. Provider field changes and uploads require their existing approvals.</p>{error&&<p role="alert">{error}</p>}<button className="primary-action" disabled={busy} onClick={()=>void approve()}>{busy?"Starting preparation…":"Approve for Preparation & Continue"}</button><details><summary>Save this work for later</summary><button disabled={busy} onClick={onClose}>Save for Later</button></details></section>;
}

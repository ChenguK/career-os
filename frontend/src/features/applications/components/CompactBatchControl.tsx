import type {ApplicationBatch} from "../api/applicationBatchesApi";
export default function CompactBatchControl({batch,batches,onSelect,onAction,onQueue,onStart,startDisabled,selected}:{batch:ApplicationBatch|null;batches:ApplicationBatch[];onSelect:(batch:ApplicationBatch)=>void;onAction:(action:"start"|"pause"|"resume"|"cancel")=>void;onQueue:()=>void;onStart:()=>void;startDisabled:boolean;selected:number}){
 const active=batch&&["CREATED","RUNNING","PAUSED"].includes(batch.state);
 const needs=batch?.items.filter(i=>!["COMPLETED","SUBMITTED","SKIPPED","BLOCKED","FAILED"].includes(i.state)&&(i.nextBoundary?.actionableUserWork??i.state==="WAITING_FOR_HUMAN")).length??0;
 const p=batch?.progress;const processed=p?p.completed+p.submitted+p.skipped+p.blocked:0;const remaining=p?Math.max(0,p.total-processed-p.failed-needs):0;
 return <div className="compact-batch-control" aria-label="Batch control">
 {batches.length>1&&<details><summary>Other batches</summary><label>Current batch<select value={batch?.id??""} onChange={e=>{const chosen=batches.find(b=>b.id===Number(e.target.value));if(chosen)onSelect(chosen);}}><option value="">Choose a batch</option>{batches.map(b=><option key={b.id} value={b.id}>Batch {b.id} — {b.state.toLowerCase()}</option>)}</select></label></details>}
 {batch&&<><span role="status">Batch {batch.id} · {batch.state==="PAUSED"&&!batch.pauseRequested&&needs>0?"waiting for assistance":batch.state.toLowerCase()} · Submitted {p?.submitted??0} · Needs You {needs} · Remaining {remaining}{p&&p.failed>0?` · Failed ${p.failed}`:""}</span>{active&&<><button onClick={()=>onAction(batch.state==="CREATED"?"start":batch.state==="RUNNING"?"pause":"resume")}>{batch.state==="CREATED"?"Start batch":batch.state==="RUNNING"?"Pause":"Resume"}</button><button onClick={()=>onAction("cancel")}>Cancel batch</button></>}</>}
 <button onClick={onQueue}>Review Needs You queue</button>
 <p>CareerOS will complete and submit eligible applications using your approved information and documents, including automatically preparing and selecting evidence-supported writing where the employer permits it. Anything requiring your attention will go to Needs You. Batch consent lasts 24 hours; changed or uncertain actions require review.</p>
 <button disabled={startDisabled} onClick={onStart}>Start Application Batch{selected>0?` (${selected})`:""}</button>
 </div>;
}

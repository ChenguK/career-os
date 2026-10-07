import {useState} from "react";
export interface EvidenceReview {revisionId:number;evidenceReviewId?:number;authority:{materialId:number;version:string|null;checksum:string;extractionId:number;state:string};fingerprint:string;draftIssues:Array<{passage:string;status:string;explanation:string}>;proposals:Array<{key:string;suggestionId:number|null;category:string;original:string;anchoredOriginal:string|null;replacement:string;reason:string;provider:string;model:string;anchorState:string;validationStatus:string;actionable:boolean;claims:Array<{text:string;status:string;kind:string;explanation:string}>;evidence:string[];technicalRecord:string}>}
function explanation(status:string){return status==="SUPERSEDED"?"This passage no longer matches your current résumé.":status==="PARTIALLY_SUPPORTED"?"This passage makes claims your current evidence does not fully establish.":"Review this passage for factual accuracy.";}
export default function CurrentWritingEvidence({review,busy,onRecover,onDecision,onEdit}:{review:EvidenceReview;busy:boolean;onRecover:()=>void;onDecision:(id:number,disposition:string,edited?:string)=>void;onEdit?:()=>void}){
 const active=review.proposals.filter(p=>p.actionable);
 const matches=(passage:string,p:EvidenceReview["proposals"][number])=>passage.includes(p.anchoredOriginal??p.original)||(p.anchoredOriginal??p.original).includes(passage);
 const extra=active.filter(p=>!review.draftIssues.some(issue=>matches(issue.passage,p)));
 const count=review.draftIssues.length+extra.length;
 return <section aria-label="Current improvements"><p>{count?count+" passages need your review.":"Improvements complete. Your writing is ready for Final Draft."}</p>
  {review.draftIssues.map((issue,index)=>{const candidate=active.find(p=>matches(issue.passage,p));return <Issue key={index} passage={issue.passage} attention={issue.explanation.startsWith("Your project evidence")?issue.explanation:explanation(issue.status)} candidate={candidate} busy={busy} onDecision={onDecision} onEdit={onEdit}/>;})}
  {extra.map(p=><Issue key={p.key} passage={p.anchoredOriginal??p.original} attention="Review this suggested improvement." candidate={p} busy={busy} onDecision={onDecision} onEdit={onEdit}/>)}
  <details><summary>Technical Details — current evidence</summary><button disabled={busy} onClick={onRecover}>Revalidate saved suggestions — no model call</button><pre style={{whiteSpace:"pre-wrap"}}>{JSON.stringify(review,null,2)}</pre></details>
 </section>;
}
function Issue({passage,attention,candidate:p,busy,onDecision,onEdit}:{passage:string;attention:string;candidate?:EvidenceReview["proposals"][number];busy:boolean;onDecision:(id:number,disposition:string,edited?:string)=>void;onEdit?:()=>void}){
 const [edit,setEdit]=useState(false),[text,setText]=useState(p?.replacement??passage);
 return <article className="writing-improvement-card"><h5>What needs attention</h5><p>{attention}</p><strong>Current wording</strong><blockquote>{passage}</blockquote>
  {p&&<><strong>Suggested wording</strong><blockquote>{p.replacement}</blockquote><strong>Why</strong><p>{p.reason}</p><button disabled={busy||!p.suggestionId} onClick={()=>onDecision(p.suggestionId!,"ACCEPTED")}>Use suggestion</button></>}
  {!p&&<p>Why: No fully verified replacement is available. Edit this passage in your own words.</p>}
  <button disabled={busy} onClick={()=>p?setEdit(true):onEdit?.()}>Edit</button>
  {edit&&p&&<><label>Your replacement<textarea value={text} onChange={e=>setText(e.target.value)}/></label><button disabled={busy||!p.suggestionId} onClick={()=>onDecision(p.suggestionId!,"EDITED",text)}>Use my edited suggestion</button></>}
 </article>;
}

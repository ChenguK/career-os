import type { WritingWorkspace } from "../api/applicationsApi";

export default function WritingRevisionSource({data,unsaved}:{data:WritingWorkspace;unsaved:boolean}){
 const source=data.source;
 const title=source?.kind==="ASSISTED"?(source.userEdited?"Your edited assisted draft":"Assisted draft"):
  source?.kind==="BASIC"?(source.userEdited?"Your edited Basic CareerOS draft":"Basic CareerOS draft"):
  source?.kind==="USER_AUTHORED"?"Your writing":source?.kind==="IMPORTED"?"Imported writing":"Writing source not verified";
 return <section aria-label="Current writing source">
  <h4>{title}</h4>
  <p>Workspace {data.id} · Revision {data.revisionNumber} · Revision ID {data.revisionId}</p>
  {source?.kind==="ASSISTED"&&<>
   <p>Written with {source.provider} ({source.model}) · {data.authorship==="AI_ASSISTED"?"User-chosen AI-assisted passage edits":source.automaticRevision?"AI-revised":"AI-generated"}</p>
   <p>{data.authorship==="AI_ASSISTED"?"Original writing includes a user-chosen assisted semantic replacement":"AI-generated"}{source.automaticRevision?" and automatically revised":""} · {data.revisionStatus==="APPROVED"?"wording approved":unsaved?"your unsaved edits are retained":"awaiting your review"}</p>
   <p>{data.authorship==="AI_ASSISTED"?`Earlier writing remains in parent revision ID ${source.parentRevisionId}; the semantic decision history identifies the exact assisted passage.`:source.userEdited?`Started from ${source.provider} revision ${source.originRevisionNumber} (ID ${source.originRevisionId}) and edited by you.`:"No subsequent user edits are recorded for this revision."}</p>
  </>}
  {source?.kind==="BASIC"&&<p>Created by CareerOS’s deterministic composer. No AI writing model was used for this draft.{source.userEdited?` You edited the draft from revision ${source.originRevisionNumber}.`:""}</p>}
  {(!source||source.kind==="UNKNOWN")&&<p>Durable source evidence is missing or incomplete. Authorship label alone does not establish which writing system produced this text.</p>}
  {source?.kind==="USER_AUTHORED"&&<p>Recorded as user-authored writing.</p>}
  {source?.kind==="IMPORTED"&&<p>Copied from a selected writing source. Model authorship is not inferred from the previous editor revision.</p>}
  {unsaved&&<p>Your edits are being saved; the source above identifies the last durable revision.</p>}
  <details><summary>Revision lineage and durable authorship</summary><p>Authorship: {data.authorship} · Parent revision ID: {source?.parentRevisionId??"none recorded"} · Source revision ID: {source?.originRevisionId??"unknown"}</p></details>
 </section>;
}

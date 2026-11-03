import type {ClarificationDecision} from './applicantClarificationApi';
import ApplicantClarification,{type ClarificationHandle} from './ApplicantClarification';
import {useCallback} from 'react';
import {apiRequest} from '../../shared/api/apiClient';
import {useEffect,useRef,useState,type ReactNode} from 'react';
import {getQuestionReview,saveReviewAnswer,approveReviewAnswer,skipReviewQuestion,type ReviewItem,type ReviewPacket} from './questionReviewApi';

const unresolved=(q:ReviewItem)=>!['APPROVED','SKIPPED'].includes(q.state);
const key=(q:ReviewItem)=>q.externalId+'@'+q.fingerprint;
export default function ApplicationQuestionWizard({applicationId,initial,onChanged,onExit,evidence,showEmployer=true}:{applicationId:number;initial?:ReviewPacket;showEmployer?:boolean;onChanged?:(packet:ReviewPacket)=>void;onExit?:()=>void;evidence?:(externalId:string)=>ReactNode}){
 const [packet,setPacket]=useState<ReviewPacket|null>(initial??null),[index,setIndex]=useState<number|null>(()=>initial?(initial.items.findIndex(unresolved)<0?null:initial.items.findIndex(unresolved)):0);
 const [drafts,setDrafts]=useState<Record<string,string>>({}),[error,setError]=useState(''),[busy,setBusy]=useState(false),[pending,setPending]=useState<number|null|undefined>(undefined);
 const [guidance,setGuidance]=useState<Record<string,ClarificationDecision|null>>({});
 const receivedGuidance=useCallback((id:string,value:ClarificationDecision|null)=>setGuidance(state=>({...state,[id]:value})),[]);
 const [clarificationPending,setClarificationPending]=useState(false),[clarificationDirty,setClarificationDirty]=useState(false);
 const pendingClarification=useCallback((pending:boolean)=>setClarificationPending(pending),[]);
 const unsavedClarification=useCallback((dirty:boolean)=>setClarificationDirty(dirty),[]);
 const clarification=useRef<ClarificationHandle>(null);
 const sending=useRef(false),heading=useRef<HTMLHeadingElement>(null);
 const [refreshing,setRefreshing]=useState(false);
 const current=index===null?null:packet?.items[index]??null;
 const value=current?drafts[key(current)]??current.answer??'':'';
 const format=current?guidance[key(current)]?.handling?.format??(guidance[key(current)]?.topic?(guidance[key(current)]?.narrative?'NARRATIVE':'NUMBER'):(current.answerType==='TEXT'?null:current.answerType)):null;
 const invalidNumeric=format==='NUMBER'&&(!value.trim()||!Number.isFinite(Number(value)));
 const legacyNumeric=!!current?.answer&&format==='NUMBER'&&!Number.isFinite(Number(current.answer));
 const guidanceBlocked=current?.answerType==='TEXT'&&(format===null||format==='UNKNOWN'||format==='BROWSER');
 const unidentified=!!current&&(/^(?:name|id):/.test(current.questionText)||current.questionText==='Question text could not be identified.');
 const dirty=clarificationDirty||!!current&&value!==(current.answer??'');
 useEffect(()=>{if(initial)return;let active=true;getQuestionReview(applicationId).then(p=>{if(active){setPacket(p);setIndex(p.items.findIndex(unresolved)<0?null:p.items.findIndex(unresolved));}}).catch(e=>{if(active)setError(e instanceof Error?e.message:'Question review could not load.');});return()=>{active=false;};},[applicationId,initial]);
 useEffect(()=>{if(!dirty)return;const guard=(e:BeforeUnloadEvent)=>{e.preventDefault();e.returnValue='';};window.addEventListener('beforeunload',guard);return()=>window.removeEventListener('beforeunload',guard);},[dirty]);
 useEffect(()=>{heading.current?.focus();},[index]);
 function accept(p:ReviewPacket){setPacket(p);onChanged?.(p);}
 function move(next:number|null){if(busy||clarificationPending)return;if(dirty){setPending(next);return;}setIndex(next);setError('');}
 function advance(p:ReviewPacket,from:number){const next=p.items.findIndex((q,i)=>i>from&&unresolved(q));const earlier=p.items.findIndex(unresolved);setIndex(next>=0?next:earlier>=0?earlier:null);}
 async function save(destination?:number|null){if(!packet||!current||sending.current)return;sending.current=true;setBusy(true);setError('');let persisted=false;
  try{
   const clarified=await clarification.current?.save();
   if(!clarified&&(current.state!=='APPROVED'||dirty)){const saved=await saveReviewAnswer(applicationId,current,value);if(saved.observedFingerprint!==current.fingerprint||!['ANSWERED','APPROVED'].includes(saved.status))throw new Error('CareerOS could not confirm the saved question version.');persisted=true;
    setPacket(p=>p?{...p,items:p.items.map(q=>q.externalId===current.externalId?{...q,questionId:saved.id,state:saved.status==='APPROVED'?'APPROVED':'DRAFT',answer:value}:q)}:p);
    const approved=await approveReviewAnswer(applicationId,current,value);if(approved.status!=='APPROVED'||approved.observedFingerprint!==current.fingerprint)throw new Error('CareerOS could not confirm approval.');
   }
   const fresh=clarified??await getQuestionReview(applicationId);const confirmed=fresh.items.find(q=>q.externalId===current.externalId);if(!confirmed||confirmed.fingerprint!==current.fingerprint||confirmed.state!=='APPROVED')throw new Error('Approval could not be confirmed in the current review. Reload and retry.');accept(fresh);setDrafts(d=>{const next={...d};delete next[key(current)];return next;});setClarificationDirty(false);setPending(undefined);if(destination!==undefined)setIndex(destination);else advance(fresh,index??0);return true;
  }catch(e){setError(`${persisted?'Answer saved. Approval still needs confirmation. ':''}${e instanceof Error?e.message:'The answer could not be saved. Please retry.'}`);return false;}finally{sending.current=false;setBusy(false);}
 }
 async function skip(){if(!packet||!current||sending.current)return;if(dirty){setError('Save your edited answer or discard it before skipping.');return;}sending.current=true;setBusy(true);setError('');try{const fresh=await skipReviewQuestion(applicationId,current);accept(fresh);advance(fresh,index??0);}catch(e){setError(e instanceof Error?e.message:'The skip could not be saved.');}finally{sending.current=false;setBusy(false);}}
 async function refreshForm(){if(busy||sending.current)return;if(dirty){setError('Save or discard your edited answer before refreshing the employer form.');return;}sending.current=true;setBusy(true);setRefreshing(true);setError('');try{await apiRequest(`/api/applications/${applicationId}/preparation/observations/reinspect`,{method:'POST'});const fresh=await getQuestionReview(applicationId);accept(fresh);setIndex(fresh.items.findIndex(unresolved)<0?null:fresh.items.findIndex(unresolved));}catch(e){setError(e instanceof Error?e.message:'The employer form could not be refreshed. Your saved work is unchanged.');}finally{sending.current=false;setBusy(false);setRefreshing(false);}}
 function exit(){if(busy||clarificationPending)return;if(dirty){setPending(-1);return;}onExit?.();}
 if(!packet)return <section aria-label="Question review">{error?<p role="alert">{error}</p>:<p role="status">Loading current questions…</p>}</section>;
 const summary=<p role="status">{packet.approved} of {packet.items.length} approved{packet.skipped?` · ${packet.skipped} optional skipped`:''} · {packet.unresolved} need review</p>;
 return <section className="question-review-wizard" aria-label="Application question review">
  <header>{showEmployer&&<><h1>{packet.company}</h1><p>{packet.role}</p></>}<h2 ref={heading} tabIndex={-1}>Current Step: Application Questions</h2>{summary}</header>
  {(packet.automaticallyResolved??0)>0&&<p><span>{packet.automaticallyResolved} answers ready from your saved information. No new approval needed.</span> These are separate from the questions under review.</p>}
  {packet.historicalUncertain&&<p className="review-safety">Earlier employer outcome uncertain. Local review does not authorize execution.</p>}
  {current?<article key={key(current)}>
   <p className="review-position">Question {(index??0)+1} of {packet.items.length} · {current.context?.classification==='SURVEY'?'Employer survey':'Application'} · {current.required?'Required':'Optional'}</p>
   <h3>{/^(?:name|id):/.test(current.questionText)?'Question text could not be identified.':current.questionText}</h3>{current.context?.sectionLabel&&<p>{current.context.sectionLabel}</p>}
   <p>{current.state==='APPROVED'?'Approved for this question version':current.state==='DRAFT'?'Draft saved; approval needed':current.state==='CHANGED'?'Question or answer changed; renewed approval needed':current.state==='SKIPPED'?'Optional question deliberately skipped':'Your answer is required only when marked required.'}</p>
   {current.employerSelectionRequired&&<><p>This employer field requires choosing and verifying an option in its browser. Typing saved text alone does not complete it.</p>{current.referenceAnswer&&<p>Saved information: {current.referenceAnswer}</p>}<p>Return to preparation for browser assistance.</p></>}
   <ApplicantClarification ref={clarification} key={key(current)} applicationId={applicationId} item={current} answer={value} onHandling={receivedGuidance} onPending={pendingClarification} onUnsaved={unsavedClarification} onDraft={text=>setDrafts(d=>({...d,[key(current)]:text}))}/>
   {(legacyNumeric||guidanceBlocked&&current.answer)&&<section aria-label="Previously saved answer"><h4>Previously saved answer</h4><p>{current.answer}</p><p>{guidanceBlocked?"Your saved answer is unchanged. Verify the current field requirements before editing it.":"The current employer field expects a number. Your earlier answer remains saved; enter a number only if you want to approve a replacement for this field."}</p></section>}
   <fieldset hidden={current.employerSelectionRequired||guidanceBlocked} disabled={busy||unidentified||current.employerSelectionRequired||current.state==='BLOCKED'||current.context?.classification==='UNKNOWN'}><legend className="visually-hidden">Your answer</legend>
   {current.answerType==='BOOLEAN'?<fieldset><legend>Your answer</legend>{['true','false'].map(choice=><label key={choice}><input type="radio" name={key(current)} value={choice} checked={value===choice} onChange={()=>setDrafts(d=>({...d,[key(current)]:choice}))}/>{choice==='true'?'Yes':'No'}</label>)}</fieldset>:current.answerType==='SINGLE_SELECT'?<label>Your answer<select value={value} onChange={e=>setDrafts(d=>({...d,[key(current)]:e.target.value}))}><option value="">Choose an answer</option>{current.options.map(o=><option key={o.value} value={o.value}>{o.label}</option>)}</select></label>:current.answerType==='MULTI_SELECT'?<label>Your answer<select multiple value={(()=>{try{return JSON.parse(value||'[]') as string[];}catch{return [];}})()} onChange={e=>setDrafts(d=>({...d,[key(current)]:JSON.stringify(Array.from(e.target.selectedOptions,o=>o.value))}))}>{current.options.map(o=><option key={o.value} value={o.value}>{o.label}</option>)}</select></label>:<label>Your answer{format==='NUMBER'||format==='DATE'||format==='SHORT_TEXT'?<input aria-label="Your answer" type={format==='NUMBER'?'number':format==='DATE'?'date':'text'} step="any" value={format==='NUMBER'&&invalidNumeric?'':value} onChange={e=>setDrafts(d=>({...d,[key(current)]:e.target.value}))}/>:<textarea aria-label="Your answer" value={value} onChange={e=>setDrafts(d=>({...d,[key(current)]:e.target.value}))}/>}</label>}
   </fieldset>
   {evidence&&<details><summary>Evidence and help</summary>{evidence(current.externalId)}</details>}
   {error&&<p role="alert">{error}</p>}
   <div className="review-navigation"><button type="button" disabled={busy||clarificationPending||index===0} onClick={()=>move((index??0)-1)}>Previous</button><button className="primary-action" type="button" disabled={busy||guidanceBlocked||clarificationPending||invalidNumeric||unidentified||current?.employerSelectionRequired||!value.trim()||value==='[]'||current.state==='BLOCKED'||current.context?.classification==='UNKNOWN'} onClick={()=>void save()}>{busy&&!refreshing?'Saving…':'Save & Continue'}</button><button type="button" disabled={busy||clarificationPending} onClick={()=>move((index??0)+1<packet.items.length?(index??0)+1:null)}>Next</button></div>
   <p className="review-safety">Save &amp; Continue saves and approves your selected answer in CareerOS only.</p>
   {!current.required&&current.state!=='APPROVED'&&<button type="button" disabled={busy||unidentified||current.employerSelectionRequired||current.state==='BLOCKED'||current.context?.classification==='UNKNOWN'} onClick={()=>void skip()}>Skip optional question</button>}
  </article>:<section aria-label="Question review summary"><h3>{packet.unresolved?'Question review paused':'Local question review complete'}</h3><p>Your answers are saved. CareerOS will check current permissions and any remaining requirements before continuing.</p>{packet.unresolved>0&&<button type="button" onClick={()=>setIndex(packet.items.findIndex(unresolved))}>Resume unresolved questions</button>}{packet.items.length>0&&<button type="button" onClick={()=>setIndex(0)}>Review saved answers</button>}</section>}
  <button type="button" disabled={busy} onClick={()=>void refreshForm()}>{refreshing?'Reading employer form…':'Refresh Employer Form'}</button><p>This reads the employer’s current form without filling answers, uploading files, or submitting.</p>
  {onExit&&<button type="button" disabled={busy} onClick={exit}>Return to preparation</button>}
  {pending!==undefined&&<section role="dialog" aria-label="Unsaved answer"><p>{clarificationDirty?"Your clarification has unsaved details. Save and approve the answer with these facts, or discard this edit.":"Save and approve this answer before leaving, or discard this edit?"}</p><button disabled={busy||guidanceBlocked||clarificationPending||invalidNumeric||unidentified||current?.employerSelectionRequired||!value.trim()} onClick={()=>void save(pending===-1?undefined:pending).then(success=>{if(success&&pending===-1)onExit?.();})}>Save &amp; approve</button><button disabled={busy} onClick={()=>{if(current)setDrafts(d=>({...d,[key(current)]:current.answer??''}));const next=pending;setPending(undefined);if(next===-1)onExit?.();else setIndex(next);}}>Discard edit</button><button disabled={busy} onClick={()=>setPending(undefined)}>Stay here</button></section>}
 </section>;
}

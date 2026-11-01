import {useEffect,useState} from 'react';
import type {ReviewItem,ReviewPacket} from './questionReviewApi';
import {getClarification,suggestClarification,confirmClarification,suggestContextualAnswer,suggestGeneralAnswer,type ClarificationDecision,type ClarificationSuggestion,type ExperienceContext} from './applicantClarificationApi';

const contexts:{value:ExperienceContext;label:string}[]=[
 {value:'PROFESSIONAL_UNSPECIFIED',label:'Professional experience; details not specified'},
 {value:'UNSPECIFIED_EXPERIENCE',label:'General experience; details not specified'},
 {value:'PAID_EMPLOYMENT',label:'Paid employment'},
 {value:'PAID_FREELANCE_CONTRACT',label:'Paid freelance or contract work'},
 {value:'UNPAID_PROFESSIONAL',label:'Unpaid professional engagement'},
 {value:'PERSONAL_PROJECT',label:'Personal project'},
 {value:'OPEN_SOURCE',label:'Open-source contributions'},
 {value:'BOOTCAMP_PROJECT',label:'Bootcamp projects'},
 {value:'INDEPENDENT_LEARNING',label:'Independent learning'},
 {value:'HANDS_ON_TOTAL',label:'Total hands-on experience'},
 {value:'COMMERCIAL_PRODUCTION',label:'Commercial or production experience'},
 {value:'TRAINING_COURSEWORK',label:'Training or coursework'},
 {value:'VOLUNTEER',label:'Volunteer experience'},
];
/** Part of the existing wizard; fact confirmation is separate from employer execution. */
export default function ApplicantClarification({applicationId,item,answer,onDraft,onConfirmed,onPending,onUnsaved,onHandling}:{applicationId:number;item:ReviewItem;answer:string;onDraft:(text:string)=>void;onConfirmed:(packet:ReviewPacket)=>void;onPending:(pending:boolean)=>void;onUnsaved?:(dirty:boolean)=>void;onHandling?:(key:string,value:ClarificationDecision|null)=>void}){
 const externalId=item.externalId,fingerprint=item.fingerprint;
 const [decision,setDecision]=useState<ClarificationDecision|null>(null),[duration,setDuration]=useState(''),[context,setContext]=useState<ExperienceContext|''>('');
 const [approximate,setApproximate]=useState(true),[description,setDescription]=useState(''),[organization,setOrganization]=useState(''),[engagement,setEngagement]=useState('');
 const [notes,setNotes]=useState(''),[loadError,setLoadError]=useState(''),[reload,setReload]=useState(0);
 const [contextMessage,setContextMessage]=useState('');
 const [suggestion,setSuggestion]=useState<ClarificationSuggestion|null>(null),[confirmed,setConfirmed]=useState(false),[busy,setBusy]=useState(false),[error,setError]=useState('');
 useEffect(()=>{let active=true;Promise.resolve(getClarification(applicationId,{externalId,fingerprint})).then(value=>{
  if(!active)return;if(!value)throw new Error('Question guidance unavailable');setDecision(value);onHandling?.(externalId+'@'+fingerprint,value);
  if(value.handling?.savedNotes)setNotes(value.handling.savedNotes);
  if(value.handling?.savedDraft&&!item.answer){onDraft(value.handling.savedDraft);if(value.handling.proposedFactId)setSuggestion({knowledgeId:value.handling.proposedFactId,text:value.handling.savedDraft,message:'Saved suggested answer. Review your factual notes and answer before confirming.',generated:true,provider:null,model:null,requiresFactConfirmation:true});}
  if(value.experience){setDuration(String(value.experience.duration));setContext(value.experience.context);setApproximate(value.experience.approximate);setDescription(value.experience.workDescription??'');setOrganization(value.experience.organization??'');setEngagement(value.experience.engagementRevisionId?String(value.experience.engagementRevisionId):'');}
 }).catch(()=>{if(active){setDecision(null);onHandling?.(externalId+'@'+fingerprint,null);setLoadError('CareerOS could not load question guidance. Your saved answer is unchanged. Retry guidance before preparing this answer.');}});return()=>{active=false;};
 // Draft updates stay in the wizard; a guidance refresh must not rerun when it changes.
 // eslint-disable-next-line react-hooks/exhaustive-deps
 },[applicationId,externalId,fingerprint,reload,onHandling]);
 useEffect(()=>{onPending(busy||suggestion?.knowledgeId!=null);return()=>onPending(false);},[busy,suggestion,onPending]);
 useEffect(()=>()=>onUnsaved?.(false),[onUnsaved]);
 function changed(){onUnsaved?.(true);setSuggestion(null);setConfirmed(false);setError('');}
 async function suggest(){if(!decision||!duration.trim())return;setBusy(true);setError('');try{const value=await suggestClarification(applicationId,{externalId:item.externalId,expectedFingerprint:item.fingerprint,duration:Number(duration),unit:decision.experience?.unit??(/months/i.test(item.questionText)?'MONTHS':'YEARS'),approximate,context:context||null,organization:organization||null,workDescription:description,scope:decision.experience?.scope??'GLOBAL',startDate:decision.experience?.startDate??null,endDate:decision.experience?.endDate??null,engagementRevisionId:engagement?Number(engagement):null,parentRevisionId:decision.knowledgeId});setSuggestion(value);onUnsaved?.(false);onDraft(value.text);setConfirmed(false);}catch(reason){setError(reason instanceof Error?reason.message:'Your clarification could not be saved. Your entries remain here.');}finally{setBusy(false);}}
 async function confirm(){if(!suggestion||suggestion.knowledgeId===null||(suggestion.requiresFactConfirmation!==false&&!confirmed))return;setBusy(true);setError('');try{const packet=await (suggestion.requiresFactConfirmation===false?confirmClarification(applicationId,item,suggestion.knowledgeId,answer,false):confirmClarification(applicationId,item,suggestion.knowledgeId,answer));setSuggestion(null);onPending(false);onConfirmed(packet);}catch(reason){setError(reason instanceof Error?reason.message:'The facts and answer could not be confirmed.');}finally{setBusy(false);}}
 async function enrich(){setBusy(true);setError('');try{const result=await suggestContextualAnswer(applicationId,item);setContextMessage(result.message);if(result.text)onDraft(result.text);}catch(reason){setError(reason instanceof Error?reason.message:'Suggested wording is unavailable. Your approved answer is unchanged.');}finally{setBusy(false);}}
 async function prepareGeneral(){setBusy(true);setError('');try{const result=await suggestGeneralAnswer(applicationId,item,notes);setSuggestion(result);onUnsaved?.(false);if(result.text)onDraft(result.text);}catch(reason){setError(reason instanceof Error?reason.message:'Your notes could not be saved. They remain here.');}finally{setBusy(false);}}
 if(!decision)return <section aria-label="Question guidance">{loadError?<><p>{loadError}</p><button type="button" onClick={()=>{setLoadError('');setReload(v=>v+1);}}>Retry question guidance</button></>:<p>Checking saved facts and question requirements…</p>}</section>;
 if(!decision.topic||['BROWSER_INTERACTION','EXPLICIT_DISCLOSURE','UNCLEAR'].includes(decision.kind)){
  const handling=decision.handling,format=handling?.format??item.answerType;
  const choice=['BOOLEAN','SINGLE_SELECT','MULTI_SELECT'].includes(format);
  const narrative=format==='NARRATIVE';
  const direct=choice||['ANSWER_KNOWN','APPLICANT_DECISION','EXPLICIT_DISCLOSURE','BROWSER_INTERACTION','UNCLEAR'].includes(decision.kind)||item.state==='APPROVED';
  return <section aria-label="Question guidance">
   <h4>{decision.kind==='BROWSER_INTERACTION'?'Browser assistance':decision.kind==='UNCLEAR'?'Question identification needed':decision.kind==='EXPLICIT_DISCLOSURE'?'Your explicit choice':decision.kind==='APPLICANT_DECISION'?'Your decision':narrative?'Prepare your response':'Missing information'}</h4>
   <p>{handling?.prompt??decision.prompt}</p>
   {(handling?.known??decision.known).length>0&&<><h4>Relevant saved information</h4><ul>{(handling?.known??decision.known).map(text=><li key={text}>{text}</li>)}</ul></>}
   {handling?.message&&<p>{handling.message}</p>}
   {decision.kind==='UNCLEAR'&&<p>Use Refresh Employer Form below, or return to CareerOS for help identifying the question. No answer will be guessed.</p>}
   {choice&&<p>Choose one of the employer’s actual options below. No generated paragraph or inferred consent is used.</p>}
   {!direct&&<>
    <label>{narrative?'Missing factual details (optional)':'Missing value'}{format==='NUMBER'||format==='DATE'?<input type={format==='DATE'?'date':'number'} step="any" value={notes} onChange={e=>{setNotes(e.target.value);changed();}}/>:<textarea value={notes} maxLength={3000} onChange={e=>{setNotes(e.target.value);changed();}}/>}</label>
    <p>{narrative?'Short plain-language notes are enough. Leave this empty when the saved evidence already answers the question.':'Provide only the requested fact. CareerOS will preserve the employer’s answer format.'}</p>
    <button type="button" disabled={busy||(!narrative&&!notes.trim())||(narrative&&!handling?.writingEligible&&!notes.trim())} onClick={()=>void prepareGeneral()}>{busy?'Preparing answer…':narrative&&decision.aiAllowed&&decision.writingAvailable?'Generate suggested answer':narrative?'Save factual notes':'Use this fact'}</button>
    {suggestion&&<><p role="status">{suggestion.message}</p><p>Review or edit “Your answer” below.</p>{suggestion.knowledgeId!==null&&<><label><input type="checkbox" checked={confirmed} onChange={e=>setConfirmed(e.target.checked)}/>I confirm these facts for this application.</label><button type="button" disabled={busy||!confirmed||!answer.trim()} onClick={()=>void confirm()}>Confirm facts &amp; Save &amp; Continue</button></>}<button type="button" onClick={()=>{setSuggestion(null);setConfirmed(false);onDraft(item.answer??'');}}>Reject suggested answer</button></>}
   </>}
   {error&&<p role="alert">{error}</p>}
  </section>;
 }

 const summary=decision.summary;
 const showClarification=item.state!=='APPROVED'&&!summary?.narrativeAvailable&&summary?.requestedCategory!=='PROJECT';
 return <section aria-label="Clarify your experience">
  {summary&&<section aria-label="Experience summary">
   <h4>{summary.requestedCategory==='PROFESSIONAL'?'Professional experience':summary.requestedCategory==='COMMERCIAL'?'Commercial or production experience':summary.requestedCategory==='PROJECT'?'Project experience':'Total hands-on experience'}</h4>
   {summary.requestedValue!==null&&<p>{summary.requestedValue} {/months/i.test(item.questionText)?'months':'years'} — confirmed by applicant.</p>}
   {summary.supporting.length>0&&<><h4>Other relevant experience</h4><ul>{summary.supporting.map(e=>{
    const boundary=e.kind==='APPLICANT_PROJECT'?e.text.indexOf('. '):-1;
    return <li key={e.id}>{boundary<0?e.text:<>{e.text.slice(0,boundary+1)}<details><summary>Project details</summary><p>{e.text.slice(boundary+2)}</p></details></>}</li>;
   })}</ul><p>Project use does not establish paid employment or a professional duration.</p></>}
   <p>{summary.explanation}</p>
   {summary.narrativeAvailable&&<button type="button" disabled={busy} onClick={()=>void enrich()}>{busy?'Preparing wording…':'Suggest contextual answer'}</button>}
   {contextMessage&&<p role="status">{contextMessage}</p>}
  </section>}
  {showClarification&&<>
  {decision.known.length>0&&<><h4>What CareerOS already knows</h4><ul>{decision.known.map(value=><li key={value}>{value}</li>)}</ul></>}
  <h4>{decision.prompt}</h4>
  <p>Confirm your own duration. CareerOS will not calculate it from project dates or add overlapping engagements together.</p>
  <fieldset disabled={busy}><legend>Missing experience details</legend>
   <label>Experience duration<input type="number" min="0" step="any" value={duration} onChange={event=>{setDuration(event.target.value);changed();}}/></label>
   <label><input type="checkbox" checked={approximate} onChange={event=>{setApproximate(event.target.checked);changed();}}/>This duration is approximate</label>
   <label>Experience context (optional)<select value={context} onChange={event=>{setContext(event.target.value as ExperienceContext);changed();}}><option value="">Not specified</option>{contexts.map(value=><option key={value.value} value={value.value}>{value.label}</option>)}</select></label>
   {decision.engagements.length>0&&<label>Use a saved engagement (optional)<select value={engagement} onChange={event=>{setEngagement(event.target.value);changed();}}><option value="">Describe a different engagement</option>{decision.engagements.map(value=><option key={value.id} value={value.id}>{value.description}</option>)}</select></label>}
   <label>Employer or client (optional)<input value={organization} maxLength={200} onChange={event=>{setOrganization(event.target.value);changed();}}/></label>
   <label>What did you do? (optional)<textarea value={description} maxLength={3000} onChange={event=>{setDescription(event.target.value);changed();}}/></label>
   {!decision.narrative&&<p>The employer asks for a duration. CareerOS will format a factual value without generating an essay.</p>}
   {decision.narrative&&!decision.aiAllowed&&<p>The employer requires human-authored writing. Your factual notes can be saved, and you can write your own answer.</p>}
   <button type="button" disabled={!duration.trim()} onClick={()=>void suggest()}>{busy?'Preparing answer…':decision.narrative&&decision.aiAllowed?'Generate suggested answer':'Use these details'}</button>
  </fieldset>
  {suggestion&&<><p role="status">{suggestion.message}</p><p>Review or edit “Your answer” below.</p>{suggestion.requiresFactConfirmation!==false&&<label><input type="checkbox" checked={confirmed} onChange={event=>setConfirmed(event.target.checked)}/>I confirm these experience facts are accurate and may be reused for compatible questions.</label>}<button type="button" disabled={busy||(suggestion.requiresFactConfirmation!==false&&!confirmed)||!answer.trim()} onClick={()=>void confirm()}>{suggestion.requiresFactConfirmation===false?'Approve Answer & Continue':'Confirm facts & Save & Continue'}</button><button type="button" disabled={busy} onClick={()=>{setSuggestion(null);setConfirmed(false);onDraft('');}}>Reject suggested answer</button></>}
  </>}
  {error&&<p role="alert">{error}</p>}
 </section>;
}

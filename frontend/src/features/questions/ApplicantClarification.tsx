import {useEffect,useImperativeHandle,useState,type Ref} from 'react';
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
export interface ClarificationEdits {duration:string;context:ExperienceContext|'';approximate:boolean;description:string;organization:string;engagement:string;notes:string;suggestion:ClarificationSuggestion|null;contextMessage:string;dirty:boolean}
export interface ClarificationHandle { save:()=>Promise<ReviewPacket|null>; snapshot:()=>ClarificationEdits }
/** Save & Continue confirms local facts and the answer through the existing approval service. */
export default function ApplicantClarification({applicationId,item,answer,onDraft,onPending,onUnsaved,onHandling,restored,ref}:{restored?:ClarificationEdits;ref?:Ref<ClarificationHandle>;applicationId:number;item:ReviewItem;answer:string;onDraft:(text:string)=>void;onPending:(pending:boolean)=>void;onUnsaved?:(dirty:boolean)=>void;onHandling?:(key:string,value:ClarificationDecision|null)=>void}){
 const externalId=item.externalId,fingerprint=item.fingerprint;
 const [decision,setDecision]=useState<ClarificationDecision|null>(null),[duration,setDuration]=useState(restored?.duration??''),[context,setContext]=useState<ExperienceContext|''>(restored?.context??'');
 const [approximate,setApproximate]=useState(restored?.approximate??true),[description,setDescription]=useState(restored?.description??''),[organization,setOrganization]=useState(restored?.organization??''),[engagement,setEngagement]=useState(restored?.engagement??'');
 const [notes,setNotes]=useState(restored?.notes??''),[loadError,setLoadError]=useState(''),[reload,setReload]=useState(0);
 const [contextMessage,setContextMessage]=useState(restored?.contextMessage??'');
 const [localDirty,setLocalDirty]=useState(restored?.dirty??false);
 const [suggestion,setSuggestion]=useState<ClarificationSuggestion|null>(restored?.suggestion??null),[busy,setBusy]=useState(false),[error,setError]=useState('');
 useEffect(()=>{let active=true;Promise.resolve(getClarification(applicationId,{externalId,fingerprint})).then(value=>{
  if(!active)return;if(!value||!value.kind||!Array.isArray(value.known))throw new Error('Question guidance unavailable');setDecision(value);onHandling?.(externalId+'@'+fingerprint,value);
  if(restored){onUnsaved?.(restored.dirty);return;}
  if(value.handling?.savedNotes)setNotes(value.handling.savedNotes);
  if(value.handling?.format==='CONTEXTUAL_DURATION'&&!value.handling.savedNotes&&!value.experience&&/^\d+(?:\.\d+)?$/.test(answer)){if(value.topic)setDuration(answer);else setNotes(answer);}
  if(value.handling?.savedNotes&&value.handling.proposedFactId)setSuggestion({knowledgeId:value.handling.proposedFactId,text:value.handling.savedDraft??'',message:'Your saved factual notes will be confirmed with Save & Continue.',generated:!!value.handling.savedDraft,provider:null,model:null,requiresFactConfirmation:true});
  if(value.handling?.savedNotes&&!item.answer&&['NUMBER','DATE','SHORT_TEXT'].includes(value.handling.format))onDraft(value.handling.savedNotes);
  if(value.handling?.savedDraft&&!item.answer){onDraft(value.handling.savedDraft);if(value.handling.proposedFactId)setSuggestion({knowledgeId:value.handling.proposedFactId,text:value.handling.savedDraft,message:'Saved suggested answer. Review your factual notes and answer before confirming.',generated:true,provider:null,model:null,requiresFactConfirmation:true});}
  if(value.experience){setDuration(String(value.experience.duration));setContext(value.experience.context);setApproximate(value.experience.approximate);setDescription(value.experience.workDescription??'');setOrganization(value.experience.organization??'');setEngagement(value.experience.engagementRevisionId?String(value.experience.engagementRevisionId):'');}
 }).catch(()=>{if(active){setDecision(null);onHandling?.(externalId+'@'+fingerprint,null);setLoadError('CareerOS could not load question guidance. Your saved answer is unchanged. Retry guidance before preparing this answer.');}});return()=>{active=false;};
 // Draft updates stay in the wizard; a guidance refresh must not rerun when it changes.
 // eslint-disable-next-line react-hooks/exhaustive-deps
 },[applicationId,externalId,fingerprint,reload,onHandling]);
 useEffect(()=>{onPending(busy||!decision&&!loadError&&!['BOOLEAN','SINGLE_SELECT','MULTI_SELECT'].includes(item.answerType));return()=>onPending(false);},[busy,decision,loadError,item.answerType,onPending]);
 useEffect(()=>()=>onUnsaved?.(false),[onUnsaved]);
 function changed(){setLocalDirty(true);onUnsaved?.(true);setSuggestion(null);setError('');}
 async function suggest(){if(!decision||!duration.trim())return;setBusy(true);setError('');try{const value=await experienceSuggestion(duration,decision.narrative&&decision.aiAllowed&&decision.writingAvailable);setSuggestion(value);onUnsaved?.(false);if(value.text)onDraft(value.text);}catch(reason){setError(reason instanceof Error?reason.message:'Your clarification could not be saved. Your entries remain here.');}finally{setBusy(false);}}
 async function experienceSuggestion(value:string,generate=true){return suggestClarification(applicationId,{externalId:item.externalId,expectedFingerprint:item.fingerprint,duration:Number(value),unit:decision?.experience?.unit??(/months/i.test(item.questionText)?'MONTHS':'YEARS'),approximate,context:context||null,organization:organization||null,workDescription:description,scope:decision?.experience?.scope??'GLOBAL',startDate:decision?.experience?.startDate??null,endDate:decision?.experience?.endDate??null,engagementRevisionId:engagement?Number(engagement):null,parentRevisionId:decision?.knowledgeId??null,generate});}

 // The wizard owns the single approval action and its navigation/duplicate-click guard.
 useImperativeHandle(ref,()=>({snapshot:()=>({duration,context,approximate,description,organization,engagement,notes,suggestion,contextMessage,dirty:localDirty}),save:async()=>{
  if(!decision){if(['BOOLEAN','SINGLE_SELECT','MULTI_SELECT'].includes(item.answerType))return null;throw new Error('Load question guidance before saving.');}
  const format=decision.handling?.format??(decision.topic?(decision.narrative?'NARRATIVE':'NUMBER'):item.answerType);
  const direct=decision.kind==='ANSWER_KNOWN'&&!decision.topic||['APPLICANT_DECISION','EXPLICIT_DISCLOSURE','BROWSER_INTERACTION','UNCLEAR'].includes(decision.kind)||['BOOLEAN','SINGLE_SELECT','MULTI_SELECT'].includes(format);
  const unchangedDuration=format==='CONTEXTUAL_DURATION'&&(decision.topic?!!decision.experience&&Number(duration)===decision.experience.duration:notes===decision.handling?.savedNotes);
  if(direct||item.state==='APPROVED'&&answer===item.answer&&!suggestion&&(!notes.trim()||unchangedDuration))return null;
  let prepared=suggestion;
  if(format==='CONTEXTUAL_DURATION'){
   const fact=decision.topic?duration:notes;if(!fact.trim()||!Number.isFinite(Number(fact))||Number(fact)<0)throw new Error('Provide the factual duration separately from the optional wording.');
   prepared=decision.topic?await experienceSuggestion(fact,false):await suggestGeneralAnswer(applicationId,item,fact,false);
   if(prepared.knowledgeId==null)throw new Error('CareerOS could not retain the factual duration. Your answer remains here.');
   return confirmClarification(applicationId,item,prepared.knowledgeId,answer,prepared.requiresFactConfirmation!==false);
  }
  if(!decision.topic){
   if(['NUMBER','DATE','SHORT_TEXT'].includes(format))prepared=await suggestGeneralAnswer(applicationId,item,answer,false);
   else if(notes.trim()&&(!prepared||notes!==decision.handling?.savedNotes))prepared=await suggestGeneralAnswer(applicationId,item,notes,false);
  }else if(format==='NUMBER'){
   if(decision.experience&&Number(answer)===decision.experience.duration&&!description&&!organization&&!engagement)return null;
   prepared=await experienceSuggestion(answer,false);
  }else if(!prepared&&duration.trim()&&!decision.summary?.narrativeAvailable){
   prepared=await experienceSuggestion(duration,false);
  }
  if(prepared?.knowledgeId!=null)return confirmClarification(applicationId,item,prepared.knowledgeId,answer,prepared.requiresFactConfirmation!==false);
  return null;
 }}));
 async function enrich(){setBusy(true);setError('');try{const result=await suggestContextualAnswer(applicationId,item);setContextMessage(result.message);if(result.text)onDraft(result.text);}catch(reason){setError(reason instanceof Error?reason.message:'Suggested wording is unavailable. Your approved answer is unchanged.');}finally{setBusy(false);}}
 async function prepareGeneral(generate=true){setBusy(true);setError('');try{const result=await suggestGeneralAnswer(applicationId,item,notes,generate);setSuggestion(result);onUnsaved?.(false);if(result.text)onDraft(result.text);}catch(reason){setError(reason instanceof Error?reason.message:'Your notes could not be saved. They remain here.');}finally{setBusy(false);}}
 if(!decision)return <section aria-label="Question guidance">{loadError?<><p>{loadError}</p><button type="button" onClick={()=>{setLoadError('');setReload(v=>v+1);}}>Retry question guidance</button></>:<p>Checking saved facts and question requirements…</p>}</section>;
 if(decision.handling?.format==='CONTEXTUAL_DURATION'){
  const fact=decision.topic?duration:notes;
  const valid=!!fact.trim()&&Number.isFinite(Number(fact))&&Number(fact)>=0;
  const known=decision.summary?.supporting.map(e=>e.text)??decision.handling.known;
  return <section aria-label="Question guidance">
   <p>Optional wording uses your factual duration and relevant saved experience. Compatibility with the employer form is checked separately before automated entry.</p>
   <label>Factual duration<input type="number" min="0" step="any" value={fact} onChange={e=>{if(decision.topic)setDuration(e.target.value);else setNotes(e.target.value);if(!answer||answer===fact)onDraft(e.target.value);changed();}}/></label>
   {known.length>0&&<><h4>Relevant saved information</h4><ul>{known.map(text=><li key={text}>{text}</li>)}</ul></>}
   {decision.handling.message&&(!valid||decision.handling.contextAvailable===false||!decision.aiAllowed||!decision.writingAvailable)&&<p>{decision.handling.message}</p>}
   {decision.aiAllowed&&decision.writingAvailable&&<button type="button" disabled={busy||!valid||decision.handling.contextAvailable===false} onClick={()=>void (decision.topic?suggest():prepareGeneral())}>{busy?'Drafting answer…':'Draft answer with AI'}</button>}
   <button type="button" disabled={busy||!valid} onClick={()=>{onDraft(fact);setSuggestion(null);}}>Keep number-only answer</button>
   {suggestion&&<p role="status">{suggestion.message}</p>}
   <p>The editable employer answer below is separate from your factual duration. Save & Continue approves both through the existing workflow.</p>
   {error&&<p role="alert">{error}</p>}
  </section>;
 }
 if(!decision.topic||['BROWSER_INTERACTION','EXPLICIT_DISCLOSURE','UNCLEAR'].includes(decision.kind)){
  const handling=decision.handling,format=handling?.format??item.answerType;
  const choice=['BOOLEAN','SINGLE_SELECT','MULTI_SELECT'].includes(format);
  const narrative=format==='NARRATIVE';
  const direct=choice||['ANSWER_KNOWN','APPLICANT_DECISION','EXPLICIT_DISCLOSURE','BROWSER_INTERACTION','UNCLEAR'].includes(decision.kind);
  return <section aria-label="Question guidance">
   <h4>{decision.kind==='BROWSER_INTERACTION'?'Browser assistance':decision.kind==='UNCLEAR'?'Question identification needed':decision.kind==='EXPLICIT_DISCLOSURE'?'Your explicit choice':decision.kind==='APPLICANT_DECISION'?'Your decision':narrative?'Prepare your response':'Missing information'}</h4>
   <p>{handling?.prompt??decision.prompt}</p>
   {(handling?.known??decision.known).length>0&&<><h4>Relevant saved information</h4><ul>{(handling?.known??decision.known).map(text=><li key={text}>{text}</li>)}</ul></>}
   {handling?.message&&<p>{handling.message}</p>}
   {format==='NUMBER'&&<p>Use the factual number for this field. Optional writing is unavailable for the observed control.</p>}
   {narrative&&decision.aiAllowed&&decision.writingAvailable&&handling?.writingEligible&&<p>CareerOS can draft a professional answer using your verified information.</p>}
   {decision.kind==='UNCLEAR'&&<p>Use Refresh Employer Form below, or return to CareerOS for help identifying the question. No answer will be guessed.</p>}
   {choice&&<p>Choose one of the employer’s actual options below. No generated paragraph or inferred consent is used.</p>}
   {!direct&&narrative&&<>
    <label>Missing factual details (optional)<textarea value={notes} maxLength={3000} onChange={e=>{setNotes(e.target.value);changed();}}/></label>
    <p>Short factual notes are enough. Save & Continue confirms them with your answer.</p>
    {decision.aiAllowed&&decision.writingAvailable&&<button type="button" disabled={busy||(!handling?.writingEligible&&!notes.trim())} onClick={()=>void prepareGeneral()}>{busy?'Drafting answer…':'Draft answer with AI'}</button>}
    <button type="button" disabled={busy||!notes.trim()} onClick={()=>void prepareGeneral(false)}>Save factual notes</button>
    {suggestion&&<><p role="status">{suggestion.message}</p><button type="button" onClick={()=>{setSuggestion(null);onDraft(item.answer??'');}}>Keep my saved answer</button></>}
   </>}
   {error&&<p role="alert">{error}</p>}
  </section>;
 }

 const summary=decision.summary;
 const numeric=(decision.handling?.format??(decision.narrative?'NARRATIVE':'NUMBER'))==='NUMBER';
 const showClarification=item.state!=='APPROVED'&&!summary?.narrativeAvailable&&summary?.requestedCategory!=='PROJECT';
 return <section aria-label="Clarify your experience">
  {decision.handling?.message&&<p>{decision.handling.message}</p>}
  {!numeric&&decision.narrative&&!decision.writingAvailable&&<p>Drafting is temporarily unavailable. Your factual notes and manual answer remain available.</p>}
  {summary&&<section aria-label="Experience summary">
   <h4>{summary.requestedCategory==='PROFESSIONAL'?'Professional experience':summary.requestedCategory==='COMMERCIAL'?'Commercial or production experience':summary.requestedCategory==='PROJECT'?'Project experience':'Total hands-on experience'}</h4>
   {summary.requestedValue!==null&&<p>{summary.requestedValue} {/months/i.test(item.questionText)?'months':'years'} — confirmed by applicant.</p>}
   {summary.supporting.length>0&&<><h4>Other relevant experience</h4><ul>{summary.supporting.map(e=>{
    const boundary=e.kind==='APPLICANT_PROJECT'?e.text.indexOf('. '):-1;
    return <li key={e.id}>{boundary<0?e.text:<>{e.text.slice(0,boundary+1)}<details><summary>Project details</summary><p>{e.text.slice(boundary+2)}</p></details></>}</li>;
   })}</ul><p>Project use does not establish paid employment or a professional duration.</p></>}
   <p>{summary.explanation}</p>
   {summary.narrativeAvailable&&decision.aiAllowed&&decision.writingAvailable&&<button type="button" disabled={busy} onClick={()=>void enrich()}>{busy?'Preparing wording…':'Draft answer with AI'}</button>}
   {contextMessage&&<p role="status">{contextMessage}</p>}
  </section>}
  {numeric&&<p>Use the factual number for this field. Optional writing is unavailable for the observed control.</p>}
  {showClarification&&<>
  {numeric&&<p>Enter your duration in “Your answer” below. Save & Continue confirms the fact and answer together.</p>}
  {!numeric&&<>
  {decision.known.length>0&&<><h4>What CareerOS already knows</h4><ul>{decision.known.map(value=><li key={value}>{value}</li>)}</ul></>}
  <h4>{decision.prompt}</h4>
  <p>Confirm your own duration. CareerOS will not calculate it from project dates or add overlapping engagements together.</p>
  </>}
  <fieldset disabled={busy}><legend>{numeric?'Additional experience context (optional)':'Missing experience details'}</legend>
   {!numeric&&<label>Experience duration<input type="number" min="0" step="any" value={duration} onChange={event=>{setDuration(event.target.value);changed();}}/></label>}
   <label><input type="checkbox" checked={approximate} onChange={event=>{setApproximate(event.target.checked);changed();}}/>This duration is approximate</label>
   <label>Experience context (optional)<select value={context} onChange={event=>{setContext(event.target.value as ExperienceContext);changed();}}><option value="">Not specified</option>{contexts.map(value=><option key={value.value} value={value.value}>{value.label}</option>)}</select></label>
   {decision.engagements.length>0&&<label>Use a saved engagement (optional)<select value={engagement} onChange={event=>{setEngagement(event.target.value);changed();}}><option value="">Describe a different engagement</option>{decision.engagements.map(value=><option key={value.id} value={value.id}>{value.description}</option>)}</select></label>}
   <label>Employer or client (optional)<input value={organization} maxLength={200} onChange={event=>{setOrganization(event.target.value);changed();}}/></label>
   <label>What did you do? (optional)<textarea value={description} maxLength={3000} onChange={event=>{setDescription(event.target.value);changed();}}/></label>
   {!decision.narrative&&<p>The employer asks for a duration. CareerOS will format a factual value without generating an essay.</p>}
   {decision.narrative&&!decision.aiAllowed&&<p>The employer requires human-authored writing. Your factual notes can be saved, and you can write your own answer.</p>}
   {!numeric&&<button type="button" disabled={!duration.trim()} onClick={()=>void suggest()}>{busy?'Preparing answer…':decision.narrative&&decision.aiAllowed&&decision.writingAvailable?'Draft answer with AI':'Save factual details'}</button>}
  </fieldset>
  {suggestion&&<><p role="status">{suggestion.message}</p><p>Review your answer, then Save & Continue to confirm your facts and answer.</p><button type="button" disabled={busy} onClick={()=>{setSuggestion(null);onDraft(item.answer??'');}}>Keep my saved answer</button></>}
  </>}
  {error&&<p role="alert">{error}</p>}
 </section>;
}

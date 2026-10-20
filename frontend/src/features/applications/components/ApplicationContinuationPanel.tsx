import {getApplicantLedEntry,startApplicantLedEntry} from '../api/applicationsApi';
import {useEffect,useRef,useState} from 'react';
import {getApplicationContinuation,deferApplicationContinuation,getCurrentPreparationScope,continueApprovedAnswers,type ContinuationDecision} from '../api/applicationContinuationApi';
import ApplicationExecutionReview from './ApplicationExecutionReview';
import WorkflowActions from '../../../shared/components/WorkflowActions';
import HumanReviewPanel from './HumanReviewPanel';

/** Presentation of the backend's local continuation decision; never grants authority on navigation. */
export default function ApplicationContinuationPanel({applicationId,initial,onQuestions,onMaterials,onClose}:{applicationId:number;initial:ContinuationDecision;onQuestions:()=>void;onMaterials:()=>void;onClose:()=>void}){
 const [manualEntry,setManualEntry]=useState<{available:boolean;explanation:string}|null>(null);
 useEffect(()=>{void getApplicantLedEntry(applicationId).then(setManualEntry).catch(()=>setManualEntry(null));},[applicationId]);
 const [decision,setDecision]=useState(initial),[activity,setActivity]=useState<'summary'|'application'|'answers'|'provider'>('summary'),[error,setError]=useState(''),[busy,setBusy]=useState(false);const sending=useRef(false);
 async function enterManual(){if(sending.current)return;const inController=window.location.pathname==='/human-review-controller';const companion=inController?window:window.open(`/human-review-controller?applicationId=${applicationId}`,'careeros-human-review','popup,width=420,height=680');if(!companion){setError('Allow the companion window to open before starting supervised completion.');return;}sending.current=true;setBusy(true);try{await startApplicantLedEntry(applicationId);companion.focus();companion.location.replace(`/human-review-controller?applicationId=${applicationId}`);await refresh();}catch(e){setError(e instanceof Error?e.message:'Supervised completion could not start.');}finally{sending.current=false;setBusy(false);}}
 async function refresh(){const next=await getApplicationContinuation(applicationId);setDecision(next);return next;}
 useEffect(()=>{let active=true;const load=()=>getApplicationContinuation(applicationId).then(next=>{if(active)setDecision(next);}).catch(()=>{if(active)setError('CareerOS could not confirm the next activity. Your saved work is unchanged.');});void load();const timer=window.setInterval(()=>void load(),3000);return()=>{active=false;window.clearInterval(timer);};},[applicationId]);
 const currentActivity=activity==='application'&&!['FINAL_REVIEW_NEEDED','READY_FOR_AUTHORIZATION','EXECUTING'].includes(decision.state)||activity==='provider'&&decision.state!=='PROVIDER_ACTIVITY'?'summary':activity;
 async function act(){if(sending.current)return;sending.current=true;setBusy(true);setError('');try{const current=await refresh();if(current.action==='REVIEW_QUESTIONS')onQuestions();else if(current.action==='REVIEW_APPLICATION'){if(current.state==='PREPARATION_INCOMPLETE')onMaterials();else setActivity('application');}else if(current.action==='CONTINUE_APPLICATION')setActivity('answers');else if(current.action==='RETURN_TO_APPLICATION')setActivity('provider');}catch(e){setError(e instanceof Error?e.message:'The next activity could not be loaded.');}finally{sending.current=false;setBusy(false);}}
 async function authorizeAnswers(){if(sending.current)return;sending.current=true;setBusy(true);setError('');try{const scope=await getCurrentPreparationScope(applicationId);await continueApprovedAnswers(applicationId,scope.currentPlanHash);setActivity('summary');await refresh();}catch(e){setError(e instanceof Error?e.message:'Answer preparation could not start.');}finally{sending.current=false;setBusy(false);}}
 async function defer(){if(sending.current)return;sending.current=true;setBusy(true);setError('');try{const result=await deferApplicationContinuation(applicationId);if(!result.saved)throw new Error('CareerOS could not confirm saving for later.');onClose();}catch(e){setError(e instanceof Error?e.message:'Saving for later failed. Your approved work is preserved.');}finally{sending.current=false;setBusy(false);}}
 return <section aria-label="Application continuation" className="application-continuation">
  <h2>Current Step: {decision.state==='HISTORICAL_RECOVERY_REQUIRED'?'Verify Attachments':decision.currentStep}</h2>
  {currentActivity==='summary'?<>
   <section aria-label="Preparation summary"><p>{decision.approvedQuestions} of {decision.totalQuestions} questions approved{decision.skippedQuestions?` · ${decision.skippedQuestions} optional skipped`:''}</p>{['RESUME','COVER_LETTER'].map(type=>{const material=decision.materials.find(m=>m.type===type);return <p key={type}>{type==='RESUME'?'Résumé':'Cover letter'} {material?.ready?'selected':'needs review'}</p>;})}</section>
   <p role="status">{decision.action==='CONTINUE_APPLICATION'?'Your saved answers and selected documents are ready. Continue to authorize supported answer filling.':decision.state==='HISTORICAL_RECOVERY_REQUIRED'?'Review attachments in the employer application before another upload. CareerOS will not repeat an unconfirmed upload or submission.':decision.state==='PROVIDER_ACTIVITY'?'Open the employer application to complete the current requested step.':decision.message}</p>
   {decision.details.length>0&&decision.action!=='CONTINUE_APPLICATION'&&decision.state!=='HISTORICAL_RECOVERY_REQUIRED'&&<details><summary>Why this step is required</summary>{decision.details.map(detail=><p key={detail}>{detail}</p>)}</details>}
   {decision.action&&decision.action!=='RESOLVE_PREVIOUS_ATTEMPT'&&<button className="primary-action" type="button" disabled={busy||!!error} onClick={()=>void act()}>{busy?'Opening…':decision.actionLabel}</button>}
   {manualEntry?.available&&<section aria-label="Applicant-controlled completion"><p>{manualEntry.explanation}</p><button type="button" disabled={busy} onClick={()=>void enterManual()}>Complete in Supervised Browser</button></section>}
   <WorkflowActions label="Edit preparation">{decision.totalQuestions>0&&<button type="button" disabled={busy} onClick={onQuestions}>Edit Answers</button>}<button type="button" disabled={busy} onClick={onMaterials}>Edit Materials</button></WorkflowActions>
  </>:<>
   {currentActivity==='application'&&<ApplicationExecutionReview unified applicationId={applicationId} onChanged={async()=>{await refresh();}}/>}
   {currentActivity==='answers'&&<><p>Allow CareerOS to fill and verify your supported approved answers. It will not upload documents or submit. </p><button type="button" disabled={busy} onClick={()=>void authorizeAnswers()}>Authorize Answer Filling</button></>}
   {currentActivity==='provider'&&<HumanReviewPanel applicationId={applicationId} onClose={onClose}/>}
   <button type="button" onClick={()=>setActivity('summary')}>Return to Application</button>
  </>}
  {error&&<><p role="alert">{error}</p><button type="button" disabled={busy} onClick={()=>void refresh().then(()=>setError('')).catch(()=>setError('CareerOS could not confirm the next activity. Please retry.'))}>Retry loading next step</button></>}
  <button type="button" disabled={busy} onClick={()=>void defer()}>Save for Later</button>
 </section>;
}

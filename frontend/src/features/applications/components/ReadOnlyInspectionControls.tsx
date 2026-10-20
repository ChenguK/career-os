import {openSupervisedEmployerApplication} from './supervisedBrowserActions';
import {useEffect,useRef,useState} from 'react';
import {commandSupervisedBrowserSession,getActiveSupervisedBrowserSession,getSupervisedBrowserSession,type HumanReviewTask,type SupervisedBrowserSession} from '../api/applicationsApi';

/** Existing supervised commands, restricted to the inspection-owned task. No execution entry point. */
export default function ReadOnlyInspectionControls({applicationId,task,onClose}:{applicationId:number;task:HumanReviewTask;onClose:()=>void}){
 const [session,setSession]=useState<SupervisedBrowserSession|null>(null),[error,setError]=useState(''),[notice,setNotice]=useState(''),[busy,setBusy]=useState(false),[closing,setClosing]=useState(false);const owned=useRef<string|null>(null);
 useEffect(()=>{let active=true;const load=async()=>{try{const value=owned.current?await getSupervisedBrowserSession(owned.current):await getActiveSupervisedBrowserSession(applicationId);if(!active)return;if(value&&value.preparationSessionId!==task.preparationSessionId)throw new Error('The inspection browser belongs to another application step.');if(value)owned.current=value.sessionId;setSession(value);setError(previous=>previous.startsWith("CareerOS could not confirm the inspection browser.")?"":previous);}catch{if(active)setError('CareerOS could not confirm the inspection browser. Retry before continuing.');}};void load();const timer=window.setInterval(()=>void load(),500);return()=>{active=false;window.clearInterval(timer);};},[applicationId,task.preparationSessionId]);
 useEffect(()=>{if(closing&&session&&!session.active)onClose();},[closing,session,onClose]);
 async function command(value:'focus'|'hand-back'|'cancel'){if(busy||!session)return;setBusy(true);setError('');try{setSession(value==='focus'?await openSupervisedEmployerApplication(session,applicationId,task.id):await commandSupervisedBrowserSession(session.sessionId,applicationId,task.id,value));if(value==='cancel')setClosing(true);if(value==='focus')setNotice('Employer application is open in its supervised browser. Switch to that window to continue.');}catch(error){setError(error instanceof Error?error.message:'CareerOS could not confirm that command. Return to CareerOS to check this step.');}finally{setBusy(false)}}
 const ready=session?.active&&session.state==='WAITING_FOR_HUMAN'&&session.command==='NONE';
 return <section aria-label="Read-only employer inspection"><h3>Review the employer application</h3><p>View the current form. CareerOS will not fill answers, upload documents, save a draft or submit.</p><p role="status">{!session?'Opening the inspection browser…':session.state==='INITIALIZED'?'Checking the employer form…':session.state==='REVALIDATING'?'Checking the form after your review…':session.active?'Your saved answers and documents remain unchanged.':'Read-only review ended. Your saved application is unchanged.'}</p>
  <button type="button" className="primary-action" disabled={!ready||busy} onClick={()=>void command('focus')}>Open Employer Application</button>
  <button type="button" disabled={!ready||busy||!!error} onClick={()=>void command('hand-back')}>Return Control to CareerOS</button>
  <button type="button" disabled={!session?.active||busy} onClick={()=>void command('cancel')}>Save for Later</button>
  <button type="button" disabled={!session?.active||busy} onClick={()=>void command('cancel')}>Close Session</button>
  {session?.terminalClassification==='INSPECTION_REVIEW_CHANGED'&&<p>The page changed or could not be verified. Inspect it again before continuing; no edits were adopted.</p>}{notice&&<p role="status">{notice}</p>}{error&&<p role="alert">{error}</p>}
 </section>;
}

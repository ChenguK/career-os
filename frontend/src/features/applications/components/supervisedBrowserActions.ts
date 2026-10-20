import {commandSupervisedBrowserSession,getSupervisedBrowserSession,type SupervisedBrowserSession} from '../api/applicationsApi';

/** A saved command is not evidence that the owned employer page was focused. */
export async function openSupervisedEmployerApplication(session:SupervisedBrowserSession|null,applicationId:number,taskId:number,timeoutMs=8000,pollMs=200):Promise<SupervisedBrowserSession>{
 if(!session)throw new Error('The employer browser is unavailable. Return to CareerOS to reopen the current application step.');
 const current=await getSupervisedBrowserSession(session.sessionId).catch(()=>{throw new Error('CareerOS could not reach this browser session. Return to CareerOS to check the current application step.');});
 if(!current.active)throw new Error('This browser session has ended. Return to CareerOS to reopen the current application step. Your saved answers and documents are preserved.');
 if(current.applicationId!==applicationId)throw new Error('This browser belongs to another application. Return to CareerOS to open the correct step.');
 if(current.state==='INITIALIZED')throw new Error('The employer browser has not opened yet. Choose Yes, I’m Ready in this controller first.');
 const requested=await commandSupervisedBrowserSession(current.sessionId,applicationId,taskId,'focus').catch(()=>{throw new Error('CareerOS could not open the employer browser for this step. Return to CareerOS to check the current application.');});
 const deadline=Date.now()+timeoutMs;
 do{
  const observed=await getSupervisedBrowserSession(current.sessionId).catch(()=>{throw new Error('CareerOS lost contact with this browser. Return to CareerOS to check the current step.');});
  if(!observed.active)throw new Error('The employer browser closed. Return to CareerOS to reopen the current application step. Your saved work is preserved.');
  if(observed.command==='NONE'&&observed.commandVersion===requested.commandVersion)return observed;
  await new Promise(resolve=>setTimeout(resolve,pollMs));
 }while(Date.now()<deadline);
 throw new Error('The employer browser did not respond. Switch to its existing window if it is open, or return to CareerOS to check this step. No new browser was opened.');
}

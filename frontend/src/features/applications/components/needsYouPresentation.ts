import type{HumanReviewTask}from"../api/applicationsApi";
const supported=new Set(["CAPTCHA","QUESTION","REVIEW","MANUAL"]);
export type NeedsYouPresentationReason="USER_CLICK"|"USER_PRESENCE_CHECK";
export function presentNeedsYouTask(task:HumanReviewTask,reason:NeedsYouPresentationReason){
 if(!Number.isSafeInteger(task.id)||task.id<=0||!Number.isSafeInteger(task.applicationId)||task.applicationId<=0||task.state==="RESOLVED"||!supported.has(task.compactStatus))return null;
 if(reason!=="USER_CLICK"&&reason!=="USER_PRESENCE_CHECK")return null;
 const controller=window.open(`/human-review-controller?applicationId=${task.applicationId}&taskId=${task.id}`,"careeros-human-review","popup,width=420,height=680");
 try{controller?.focus?.();}catch{/* The controller presence acknowledgement, not focus success, gates browser launch. */}
 return controller;
}

// An execution outcome is a canonical activity even when no human task was needed.
export function presentExecutionActivity(applicationId:number,reason:NeedsYouPresentationReason){
 if(!Number.isSafeInteger(applicationId)||applicationId<=0||reason!=="USER_CLICK")return null;
 const controller=window.open(`/human-review-controller?applicationId=${applicationId}&activity=preparation`,"careeros-human-review","popup,width=420,height=680");
 try{controller?.focus?.();}catch{/* Existing controller authorization still gates every action. */}
 return controller;
}

// The controller is a companion window; returning must never replace its document.
export const CAREEROS_MAIN_WINDOW = "careeros-main";
export function registerCareerOSMainWindow() {
 if (!window.name || window.name === CAREEROS_MAIN_WINDOW) window.name = CAREEROS_MAIN_WINDOW;
}
export function returnToCareerOS(): boolean {
 try {
  const main = window.opener;
  if (main && main !== window && !main.closed && main.location.origin === window.location.origin && main.location.pathname !== "/human-review-controller") {
   main.focus();
   main.postMessage({type:"CAREEROS_HUMAN_REVIEW_UPDATED"}, window.location.origin);
   return main.document.hasFocus();
  }
 } catch { /* The opener can be severed or inaccessible under browser isolation. */ }
 try {
  const main = window.open("", CAREEROS_MAIN_WINDOW);
  if (!main || main === window) return false;
  // Reuse an existing named tab without reloading or discarding its unsaved work.
  if (main.location.href === "about:blank") main.location.replace("/applications");
  else if (main.location.origin !== window.location.origin || main.location.pathname === "/human-review-controller") return false;
  main.focus();
  return main.document.hasFocus();
 } catch { /* Keep the controller intact and offer an explicit link below. */ }
 return false;
}

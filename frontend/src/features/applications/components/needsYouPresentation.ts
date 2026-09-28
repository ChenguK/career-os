import type{HumanReviewTask}from"../api/applicationsApi";
const supported=new Set(["CAPTCHA","QUESTION","REVIEW","MANUAL"]);
export type NeedsYouPresentationReason="USER_CLICK"|"USER_PRESENCE_CHECK";
export function presentNeedsYouTask(task:HumanReviewTask,reason:NeedsYouPresentationReason){
 if(!Number.isSafeInteger(task.id)||task.id<=0||!Number.isSafeInteger(task.applicationId)||task.applicationId<=0||task.state==="RESOLVED"||!supported.has(task.compactStatus))return null;
 if(reason!=="USER_CLICK"&&reason!=="USER_PRESENCE_CHECK")return null;
 return window.open(`/human-review-controller?applicationId=${task.applicationId}&taskId=${task.id}`,"careeros-human-review","popup,width=420,height=680");
}

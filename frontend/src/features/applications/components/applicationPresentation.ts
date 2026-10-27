import type {ApplicationTrackerRow} from '../types/applicationTracker';
/** Applicant labels only; canonical lifecycle and task classifications stay unchanged. */
export function statusLabel(value:string|null|undefined):string {
 if(!value)return 'Imported';
 const labels:Record<string,string>={SAVED:'Imported',PREPARING:'Preparing',APPLIED:'Applied',REJECTED:'Rejected',IN_PROGRESS:'In Progress',NEEDS_YOU:'Needs You',PHONE_SCREEN:'Phone Screen',INTERVIEW_ONE:'Interview',INTERVIEW_TWO:'Interview'};
 return labels[value]??value.toLowerCase().replaceAll('_',' ').replace(/\b\w/g,char=>char.toUpperCase());
}
export function needsYouLabel(row:ApplicationTrackerRow):string {
 const kind=row.nextBoundary?.kind??row.humanReviewStatus;
 const labels:Record<string,string>={ELIGIBILITY:'Review work arrangement',APPLICATION_QUESTIONS:'Answer question',QUESTION:'Answer question',WRITING:'Review cover letter',MATERIAL:'Select résumé',PROVIDER_UPLOAD_RECOVERY:'Check attachment',SUBMISSION:'Review submission',FINAL_REVIEW:'Review application',HUMAN_FINALIZATION:'Finish application',CAPTCHA:'Complete verification',APPLICATION_LINK:'Review job details',JOB_CONTEXT:'Review job details',PREPARATION_AUTHORITY:'Start application',PROVIDER_AUTHORITY:'Continue application',HISTORICAL_RECOVERY:'Check submission'};
 if(kind&&labels[kind])return 'Needs You: '+labels[kind];
 const text=row.nextBoundary?.compactStatus??'';
 if(/resume|résumé/i.test(text))return 'Needs You: Select résumé';
 if(/submission|reconcil/i.test(text))return 'Needs You: Check submission';
 return 'Needs You: Review application';
}

import type {ApplicationTrackerRow} from '../types/applicationTracker';
/** Applicant labels only; canonical lifecycle and task classifications stay unchanged. */
export function statusLabel(value:string|null|undefined):string {
 if(!value)return 'Imported';
 const labels:Record<string,string>={SAVED:'Saved',PREPARING:'Preparing',APPLIED:'Applied',REJECTED:'Rejected',IN_PROGRESS:'In Progress',NEEDS_YOU:'Needs You',PHONE_SCREEN:'Phone Screen',INTERVIEW_ONE:'Interview',INTERVIEW_TWO:'Interview'};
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

export function trackerStatus(row: ApplicationTrackerRow): {
 label: string;
 action?: "progress" | "controller" | "activity";
} {
 const boundary = row.nextBoundary;
 if (row.status && row.status !== "SAVED" && row.status !== "PREPARING")
  return {label: statusLabel(row.status)};
 if (row.lockState === "ARCHIVED") return {label: "Archived"};
 if (boundary?.kind === "FORM_VERIFICATION") return {label: "Checking Employer Form", action: "activity"};
 if (boundary?.kind === "SUBMISSION_HOLD") return {label: "On Hold", action: "activity"};
 if (boundary?.resultCode === "SUBMISSION_CONFIRMATION_REQUIRED")
  return {label: "Submission Unconfirmed", action: "activity"};
 if (boundary?.kind === "FINAL_REVIEW" || boundary?.kind === "SUBMISSION")
  return {label: "Final Review", action: boundary.kind === "FINAL_REVIEW" ? "controller" : "activity"};
 if (row.lockState === "SUBMITTED") return {label: "Submission Unconfirmed"};
 if (boundary?.kind === "ELIGIBILITY") return {label:"Not a match", action:"controller"};
 if (boundary?.actionableUserWork && boundary.controllerType)
  return {label: "Needs You", action: "controller"};
 if (boundary?.action?.kind === "NONE" && boundary.action.label === "Needs attention")
  return {label: "Preparation stopped", action: "progress"};
 if (boundary?.batchPolicy === "CONTINUE" || row.status === "PREPARING")
  return {label: "Preparing", action: "progress"};
 if (boundary && boundary.kind !== "NONE") return {label: boundary.compactStatus};
 return {label: statusLabel(row.status)};
}

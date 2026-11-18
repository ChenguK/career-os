import {useEffect,useRef,useState} from "react";
import {Link} from "react-router-dom";
import type {Company} from "../../companies/types/company";
import JobForm from "../../jobs/components/JobForm";
import type {JobOpportunity,JobOpportunityInput} from "../../jobs/types/job";
import ApplicationForm from "./ApplicationForm";
import type {Application,ApplicationInput} from "../types/application";
import type {ApplicationTrackerRow} from "../types/applicationTracker";
import {getQuestions,type Question} from "../../questions/questionsApi";
import {applicationLockAction} from "../api/applicationsApi";
import type {CareerMaterial} from "../../profile/types/careerMaterial";
import ApplicationProgress from "./ApplicationProgress";
import EditorMaterials from "./EditorMaterials";
import {presentExecutionActivity} from "./needsYouPresentation";

interface TrackerRecordEditorProps {
  row: ApplicationTrackerRow;
  companies: Company[];
  jobs: JobOpportunity[];
  onSaveJob: (input: JobOpportunityInput) => Promise<JobOpportunity>;
  onSaveApplication: (input: ApplicationInput) => Promise<Application>;
  onAddApplication: (jobOpportunityId: number) => void;
  onMarkApplied: (row: ApplicationTrackerRow) => void;
  onClose: () => void;
  initialFocus?: TrackerEditorFocus;
  resumeMaterials?: CareerMaterial[];
  onReview?: (kind?:string)=>void|string|Promise<void|string>;
  onRemove?: (confirmed?:boolean)=>void;
}

export type TrackerEditorFocus =
  | "APPLICATION_DETAILS"
  | "FOLLOW_UP"
  | "INTERVIEW_PREPARATION";

function toLocalDateTimeInput(value: string | null): string {
  if (!value) {
    return "";
  }

  const date = new Date(value);
  const year = date.getFullYear();
  const month = String(date.getMonth() + 1).padStart(2, "0");
  const day = String(date.getDate()).padStart(2, "0");
  const hours = String(date.getHours()).padStart(2, "0");
  const minutes = String(date.getMinutes()).padStart(2, "0");
  return `${year}-${month}-${day}T${hours}:${minutes}`;
}

function jobInput(row: ApplicationTrackerRow): JobOpportunityInput {
  return {
    companyId: row.companyId,
    positionTitle: row.positionTitle,
    department: row.department ?? "",
    location: row.location ?? "",
    remoteType: row.remoteType,
    employmentType: row.employmentType ?? "",
    salaryMin: row.salaryMin,
    salaryMax: row.salaryMax,
    salaryCurrency: row.salaryCurrency,
    salaryNotes: row.salaryNotes ?? "",
    applicationUrl: row.applicationUrl ?? "",
    source: row.source ?? "",
    datePosted: row.datePosted ?? "",
    closingDate: row.closingDate ?? "",
    priority: row.priority,
    matchScore: row.matchScore,
    jobDescription: row.jobDescription ?? "",
    notes: row.jobNotes ?? "",
  };
}

function applicationInput(row: ApplicationTrackerRow): ApplicationInput {
  return {
    jobOpportunityId: row.jobOpportunityId,
    status: row.status ?? "SAVED",
    resumeVersion: row.resumeVersion ?? "",
    resumeMaterialId: row.resumeMaterialId,
    coverLetterNeeded: row.coverLetterNeeded ?? false,
    portfolioLink: row.portfolioLink ?? "",
    githubLink: row.githubLink ?? "",
    projectsToHighlight: row.projectsToHighlight ?? "",
    skillsToEmphasize: row.skillsToEmphasize ?? "",
    interviewTopics: row.interviewTopics ?? "",
    recruiterName: row.recruiterName ?? "",
    recruiterEmail: row.recruiterEmail ?? "",
    applicationDate: row.applicationDate ?? "",
    followUpDate: row.followUpDate ?? "",
    phoneScreenAt: toLocalDateTimeInput(row.phoneScreenAt),
    interviewOneAt: toLocalDateTimeInput(row.interviewOneAt),
    interviewTwoAt: toLocalDateTimeInput(row.interviewTwoAt),
    offerAt: toLocalDateTimeInput(row.offerAt),
    rejectedAt: toLocalDateTimeInput(row.rejectedAt),
    notes: row.applicationNotes ?? "",
  };
}

export default function TrackerRecordEditor({row,companies,jobs,onSaveJob,onSaveApplication,onAddApplication,onMarkApplied,onClose,initialFocus,resumeMaterials=[],onReview,onRemove}:TrackerRecordEditorProps){
 const [jobMessage,setJobMessage]=useState(""),[applicationMessage,setApplicationMessage]=useState(""),[questions,setQuestions]=useState<Question[]>([]),[jobDirty,setJobDirty]=useState(false),[applicationDirty,setApplicationDirty]=useState(false),[revision,setRevision]=useState(0),[archiveError,setArchiveError]=useState("");
 const [materialDirty,setMaterialDirty]=useState(false);
 const [archived,setArchived]=useState(row.lockState==="ARCHIVED");
 const applicationSectionRef=useRef<HTMLDivElement>(null),editor=useRef<HTMLElement>(null);
 const protectedMaterials=!!row.applicationDate||row.lockState==="SUBMITTED"||archived;
 useEffect(()=>{if(initialFocus==="APPLICATION_DETAILS")applicationSectionRef.current?.focus();},[initialFocus]);
 useEffect(()=>{if(row.applicationId===null)return;let active=true;void getQuestions(row.applicationId).then(values=>{if(active)setQuestions(values);}).catch(()=>{});return()=>{active=false;};},[row.applicationId,revision]);
 async function saveJob(input:JobOpportunityInput){setJobMessage("");const result=await onSaveJob(input);setJobDirty(false);setRevision(n=>n+1);setJobMessage("Job details saved.");return result;}
 async function saveApplication(input:ApplicationInput){setApplicationMessage("");const result=await onSaveApplication(input);setApplicationDirty(false);setRevision(n=>n+1);setApplicationMessage("Application details saved.");return result;}
 async function archive(){if(row.applicationId===null)return;try{const updated=await applicationLockAction(row.applicationId,archived?"restore":"archive");setArchived(updated.lockState==="ARCHIVED");setArchiveError("");setRevision(n=>n+1);setApplicationMessage(archived?"Application restored.":"Application archived.");}catch{setArchiveError("CareerOS couldn't update this application. Refresh its status before trying again.");}}
 function review(kind?:string){if(onReview)return onReview(kind);else if(row.applicationId!==null&&!presentExecutionActivity(row.applicationId,"USER_CLICK"))return "Needs You could not open. Allow popups for CareerOS and try again.";}
 const unanswered=questions.filter(q=>["UNANSWERED","NEEDS_REVIEW","BLOCKED"].includes(q.status)).length;
 return <section ref={editor} className="tracker-record-editor" aria-labelledby="tracker-record-editor-heading">
 <div className="tracker-record-editor__header"><h2 id="tracker-record-editor-heading" tabIndex={-1}>Edit {row.positionTitle}</h2><button type="button" onClick={onClose}>Close editor</button></div>
 <JobForm key={`tracker-job-${row.jobOpportunityId}`} compact heading="Job Details" submitLabel="Save Job Details" companies={companies} initialValues={jobInput(row)} onSubmit={saveJob} onCancel={onClose} onDirtyChange={setJobDirty}/>
 {jobMessage&&<p role="status">{jobMessage}</p>}
 {row.applicationId===null?<section><h2>Application Details</h2><p>No Application exists for this job yet.</p><button type="button" onClick={()=>onAddApplication(row.jobOpportunityId)}>Add Application</button></section>:<>
 <div ref={applicationSectionRef} tabIndex={-1} aria-label="Application Details editor">
 <ApplicationForm key={`tracker-application-${row.applicationId}`} compact heading="Application Details" submitLabel="Save Application Details" jobs={jobs} initialValues={applicationInput(row)} resumeMaterials={resumeMaterials} resumeSelectionDisabled={protectedMaterials} isEditing onSubmit={saveApplication} onCancel={onClose} onDirtyChange={setApplicationDirty} initialFocusField={initialFocus==="FOLLOW_UP"?"followUpDate":initialFocus==="INTERVIEW_PREPARATION"?"interviewTopics":undefined}>
 <section aria-label="Application answers"><Link to={`/questions?applicationId=${row.applicationId}`}>Edit Answers</Link>{unanswered>0&&<p>{unanswered} questions need answers.</p>}</section>
 </ApplicationForm>
 <EditorMaterials applicationId={row.applicationId} disabled={protectedMaterials} onDirtyChange={setMaterialDirty} onChanged={()=>setRevision(n=>n+1)} onReview={()=>review()}/>
 {applicationMessage&&<p role="status">{applicationMessage}</p>}{archiveError&&<p role="alert">{archiveError}</p>}
 {!row.applicationDate&&(row.status==="SAVED"||row.status==="PREPARING")&&<button type="button" onClick={()=>onMarkApplied(row)}>Mark as Applied</button>}
 <button type="button" onClick={()=>void archive()}>{archived?"Restore Application":"Archive Application"}</button>
 </div>
 <ApplicationProgress row={row} dirty={jobDirty||applicationDirty||materialDirty} revision={revision} onReview={review} onEditLink={()=>{const input=editor.current?.querySelector<HTMLInputElement>('input[name="applicationUrl"]');input?.focus();input?.scrollIntoView?.({block:"center"});}} onRemove={confirmed=>onRemove?.(confirmed)}/>
 </>}
 </section>;
}

import ApplicationWorkspace, { type ApplicationWorkspaceHandle } from "./ApplicationWorkspace";
import ResumeSelection from "./ResumeSelection";
import { apiRequest } from "../../../shared/api/apiClient";
import type { ApplicationActionOutcome } from "./needsYouPresentation";
import { useEffect, useRef, useState } from "react";
import { Link } from "react-router-dom";
import type { Company } from "../../companies/types/company";
import JobForm from "../../jobs/components/JobForm";
import type { JobOpportunity, JobOpportunityInput } from "../../jobs/types/job";
import ApplicationForm from "./ApplicationForm";
import type { Application, ApplicationInput } from "../types/application";
import type { ApplicationTrackerRow } from "../types/applicationTracker";
import { getQuestions, type Question } from "../../questions/questionsApi";
import { applicationLockAction } from "../api/applicationsApi";
import type { CareerMaterial } from "../../profile/types/careerMaterial";
import ApplicationProgress from "./ApplicationProgress";
import EditorMaterials from "./EditorMaterials";
import { presentExecutionActivity } from "./needsYouPresentation";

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
  onReview?: (kind?: string) => ApplicationActionOutcome | Promise<ApplicationActionOutcome>;
  onRefresh?: () => Promise<void>;
  onRemove?: (confirmed?: boolean) => void;
}

export type TrackerEditorFocus =
  | "RESUME_SELECTION"
  | "APPLICATION_DETAILS"
  | "FOLLOW_UP"
  | "INTERVIEW_PREPARATION"
  | "APPLICATION_WORKSPACE";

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

export default function TrackerRecordEditor({
  row,
  companies,
  jobs,
  onSaveJob,
  onSaveApplication,
  onAddApplication,
  onMarkApplied,
  onClose,
  initialFocus,
  resumeMaterials = [],
  onReview,
  onRefresh,
  onRemove,
}: TrackerRecordEditorProps) {
  const [jobMessage, setJobMessage] = useState(""),
    [applicationMessage, setApplicationMessage] = useState(""),
    [questions, setQuestions] = useState<Question[]>([]),
    [jobDirty, setJobDirty] = useState(false),
    [applicationDirty, setApplicationDirty] = useState(false),
    [revision, setRevision] = useState(0),
    [archiveError, setArchiveError] = useState("");
  const [materialDirty, setMaterialDirty] = useState(false);
  const [archived, setArchived] = useState(row.lockState === "ARCHIVED");
  const applicationSectionRef = useRef<HTMLDivElement>(null),
    editor = useRef<HTMLElement>(null);
  const [resumeOpen, setResumeOpen] = useState(initialFocus === "RESUME_SELECTION");
  const resumeSection = useRef<HTMLElement>(null);
  const protectedMaterials = !!row.applicationDate || row.lockState === "SUBMITTED" || archived;
  useEffect(() => {
    if (initialFocus === "APPLICATION_DETAILS") {
      applicationSectionRef.current?.focus();
    }
  }, [initialFocus]);
  useEffect(() => {
    if (row.applicationId === null) {
      return;
    }
    let active = true;
    void getQuestions(row.applicationId)
      .then((values) => {
        if (active) {
          setQuestions(values);
        }
      })
      .catch(() => {});
    return () => {
      active = false;
    };
  }, [row.applicationId, revision]);
  async function saveJob(input: JobOpportunityInput) {
    setJobMessage("");
    const result = await onSaveJob(input);
    setJobDirty(false);
    setRevision((n) => n + 1);
    setJobMessage("Job details saved.");
    return result;
  }
  async function saveApplication(input: ApplicationInput) {
    setApplicationMessage("");
    const result = await onSaveApplication(input);
    setApplicationDirty(false);
    setRevision((n) => n + 1);
    setApplicationMessage("Application details saved.");
    return result;
  }
  async function archive() {
    if (row.applicationId === null) {
      return;
    }
    try {
      const updated = await applicationLockAction(
        row.applicationId,
        archived ? "restore" : "archive",
      );
      setArchived(updated.lockState === "ARCHIVED");
      setArchiveError("");
      setRevision((n) => n + 1);
      setApplicationMessage(archived ? "Application restored." : "Application archived.");
    } catch {
      setArchiveError(
        "CareerOS couldn't update this application. Refresh its status before trying again.",
      );
    }
  }
  async function review(kind?: string): Promise<ApplicationActionOutcome> {
    if (kind === "RESUME_SELECTION") {
      if (jobDirty || applicationDirty || materialDirty) {
        return {
          kind: "UNAVAILABLE",
          message: "Save your changes before resolving application materials.",
        };
      }
      setResumeOpen(true);
      try {
        await apiRequest(`/api/applications/${row.applicationId}/resume-selection/resolve`, {
          method: "POST",
        });
        await onRefresh?.();
        setRevision((n) => n + 1);
      } catch {
        /* The existing selector still supports an explicit applicant choice. */
      }
      window.requestAnimationFrame(() => {
        resumeSection.current?.focus();
        resumeSection.current?.scrollIntoView?.({ block: "nearest" });
      });
      return { kind: "INLINE_EDITOR", message: "Résumé selector opened." };
    }
    if (onReview) {
      return onReview(kind);
    }
    if (row.applicationId !== null && presentExecutionActivity(row.applicationId, "USER_CLICK")) {
      return { kind: "COMPANION" };
    }
    return {
      kind: "FAILED",
      message: "Needs You could not open. Allow popups for CareerOS and try again.",
    };
  }

  const workspace = useRef<ApplicationWorkspaceHandle>(null);
  const unanswered = questions.filter((q) =>
    ["UNANSWERED", "NEEDS_REVIEW", "BLOCKED"].includes(q.status),
  ).length;
  return (
    <section
      ref={editor}
      className="tracker-record-editor"
      aria-labelledby="tracker-record-editor-heading"
    >
      <div className="tracker-record-editor__header">
        <h2 id="tracker-record-editor-heading" tabIndex={-1}>
          Edit {row.positionTitle}
        </h2>
        <button type="button" onClick={onClose}>
          Close editor
        </button>
      </div>
      <JobForm
        key={`tracker-job-${row.jobOpportunityId}`}
        compact
        heading="Job Details"
        submitLabel="Save Job Details"
        companies={companies}
        initialValues={jobInput(row)}
        onSubmit={saveJob}
        onCancel={onClose}
        onDirtyChange={setJobDirty}
      />
      {jobMessage && <p role="status">{jobMessage}</p>}
      {row.applicationId === null ? (
        <section>
          <h2>Application Details</h2>
          <p>No Application exists for this job yet.</p>
          <button type="button" onClick={() => onAddApplication(row.jobOpportunityId)}>
            Add Application
          </button>
        </section>
      ) : (
        <>
          <div ref={applicationSectionRef} tabIndex={-1} aria-label="Application Details editor">
            <ApplicationForm
              key={`tracker-application-${row.applicationId}-${row.resumeMaterialId ?? "none"}`}
              compact
              heading="Application Details"
              submitLabel="Save Application Details"
              jobs={jobs}
              initialValues={applicationInput(row)}
              resumeMaterials={resumeMaterials}
              resumeSelectionDisabled={protectedMaterials}
              isEditing
              onSubmit={saveApplication}
              onCancel={onClose}
              onDirtyChange={setApplicationDirty}
              initialFocusField={
                initialFocus === "FOLLOW_UP"
                  ? "followUpDate"
                  : initialFocus === "INTERVIEW_PREPARATION"
                    ? "interviewTopics"
                    : undefined
              }
            >
              <section aria-label="Application answers">
                <Link to={`/questions?applicationId=${row.applicationId}`}>Edit Answers</Link>
                {unanswered > 0 && <p>{unanswered} questions need answers.</p>}
              </section>
            </ApplicationForm>
            {applicationMessage && <p role="status">{applicationMessage}</p>}
            {archiveError && <p role="alert">{archiveError}</p>}
            <button type="button" onClick={() => void archive()}>
              {archived ? "Restore Application" : "Archive Application"}
            </button>
          </div>
          <ApplicationWorkspace
            initialOpen={
              initialFocus === "APPLICATION_WORKSPACE" || initialFocus === "RESUME_SELECTION"
            }
            ref={workspace}
            title={`${row.companyName} — ${row.positionTitle}`}
          >
            <ApplicationProgress
              onMarkApplied={() => {
                workspace.current?.close();
                onMarkApplied(row);
              }}
              row={row}
              dirty={jobDirty || applicationDirty || materialDirty}
              revision={revision}
              onReview={review}
              onEditLink={() => {
                workspace.current?.close();
                const input = editor.current?.querySelector<HTMLInputElement>(
                  'input[name="applicationUrl"]',
                );
                input?.focus();
                input?.scrollIntoView?.({ block: "center" });
                return input && document.activeElement === input
                  ? { kind: "INLINE_EDITOR", message: "Application link editor opened." }
                  : {
                      kind: "FAILED",
                      message:
                        "CareerOS could not focus the application link. Reopen this editor to try again.",
                    };
              }}
              onRemove={(confirmed) => onRemove?.(confirmed)}
            />
            {resumeOpen && (
              <section ref={resumeSection} tabIndex={-1} aria-label="Resolve résumé selection">
                <fieldset
                  disabled={jobDirty || applicationDirty || materialDirty || protectedMaterials}
                >
                  <ResumeSelection
                    applicationId={row.applicationId}
                    onChanged={async () => {
                      await onRefresh?.();
                      setRevision((n) => n + 1);
                    }}
                  />
                </fieldset>
              </section>
            )}
            <EditorMaterials
              applicationId={row.applicationId}
              disabled={protectedMaterials}
              onDirtyChange={setMaterialDirty}
              onChanged={() => setRevision((n) => n + 1)}
              onReview={() => review()}
            />
          </ApplicationWorkspace>
        </>
      )}
    </section>
  );
}

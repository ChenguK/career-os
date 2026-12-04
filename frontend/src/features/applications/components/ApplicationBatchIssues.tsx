import { getApplicationTrackerRow } from "../api/applicationsApi";
import type { ApplicationBatch, BatchItem } from "../api/applicationBatchesApi";
import type { Application } from "../types/application";
import type { ApplicationTrackerRow } from "../types/applicationTracker";
import type { JobOpportunity } from "../../jobs/types/job";

interface Props {
  batch: ApplicationBatch | null;
  applications: Application[];
  jobs: JobOpportunity[];
  rows: ApplicationTrackerRow[];
  onReview: (row: ApplicationTrackerRow) => void;
  onRemove: (row: ApplicationTrackerRow) => Promise<void>;
  onError: (message: string) => void;
}
const hasIssue = (item: BatchItem) =>
  item.state === "FAILED" ||
  item.state === "BLOCKED" ||
  item.resultCode === "APPLICATION_URL_REQUIRED" ||
  item.resultCode === "JOB_CLOSED";
const detailedBlockers = new Set([
  "PROVIDER_SUBMISSION_UNSUPPORTED",
  "PROVIDER_IDENTITY_UNKNOWN",
  "MATERIAL_SCOPE_EMPTY",
  "PREPARATION_RECONCILIATION_REQUIRED",
]);

/** Batch outcomes are historical context. The current row supplies the authoritative applicant action. */
export default function ApplicationBatchIssues({
  batch,
  applications,
  jobs,
  rows,
  onReview,
  onRemove,
  onError,
}: Props) {
  async function openIssue(job: JobOpportunity | undefined, closed: boolean, focusLink: boolean) {
    try {
      if (!job) {
        throw new Error("The saved job is unavailable. Refresh the tracker.");
      }
      const row = await getApplicationTrackerRow(job.id);
      if (closed) {
        await onRemove(row);
        return;
      }
      onReview(row);
      window.requestAnimationFrame(() => {
        const target = focusLink
          ? document.querySelector<HTMLInputElement>('input[name="applicationUrl"]')
          : document.getElementById("tracker-record-editor-heading");
        target?.focus();
        target?.scrollIntoView({ block: "start" });
      });
    } catch (error) {
      onError(error instanceof Error ? error.message : "Could not open saved application");
    }
  }
  return (
    <>
      {batch?.items.filter(hasIssue).map((item) => {
        const application = applications.find((value) => value.id === item.applicationId);
        const job = jobs.find((value) => value.id === application?.jobOpportunityId);
        const action = rows.find((row) => row.applicationId === item.applicationId)?.nextBoundary
          ?.action;
        const closed = item.resultCode === "JOB_CLOSED";
        const missingContext = item.nextBoundary?.kind === "JOB_CONTEXT_CAPTURE";
        // Error prose is explanatory, never an eligibility or routing contract.
        const missingLink = item.resultCode === "APPLICATION_URL_REQUIRED";
        const materialIssue = action?.kind === "EDIT_MATERIALS";
        const discoveryIssue = action?.kind === "EDIT_LINK";
        const reason =
          item.safeReason ??
          "Preparation stopped. Review this attempt before repeating any employer action.";
        let explanation = action?.reason ?? reason;
        if (missingContext) {
          explanation =
            "CareerOS needs the job description to continue. Open this application to retrieve it from the employer posting.";
        } else if (missingLink) {
          explanation =
            "Preparation could not begin because no valid application link was saved. No employer interaction occurred.";
        } else if (closed) {
          explanation =
            "This role is closed and will not be processed. Its application history is preserved.";
        }
        let label = "Review Application Issue";
        if (discoveryIssue) {
          label = "Review Application Link";
        }
        if (missingContext) {
          label = "Review Job Details";
        }
        if (missingLink) {
          label = "Fix Application Link";
        }
        if (closed) {
          label = "Remove from Active Applications";
        }
        if (materialIssue) {
          label = "Resolve Résumé Selection";
        }
        return (
          <article key={item.id} aria-label="Application issue">
            <h3>
              {application?.companyName ?? "Employer"} —{" "}
              {application?.positionTitle ?? "Application"}
            </h3>
            <p>{explanation}</p>
            {action && (
              <details>
                <summary>Technical details</summary>
                <p>{reason}</p>
              </details>
            )}
            {!missingLink &&
              !closed &&
              !missingContext &&
              !detailedBlockers.has(item.resultCode ?? "") && (
                <p>Review the saved outcome before another employer interaction.</p>
              )}
            <button onClick={() => void openIssue(job, closed, discoveryIssue || missingLink)}>
              {label}
            </button>
            {job?.applicationUrl && /^https?:\/\//.test(job.applicationUrl) && (
              <a href={job.applicationUrl} target="_blank" rel="noopener noreferrer">
                Open Job Listing
              </a>
            )}
          </article>
        );
      })}
    </>
  );
}

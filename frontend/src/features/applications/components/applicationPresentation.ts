import { currentAssistance } from "./needsYouPresentation";
import type { ApplicationBatch, BatchItem } from "../api/applicationBatchesApi";
import type {
  ApplicationExecutionOperation,
  ApplicationPreparation,
  ProviderUploadOperation,
  SupervisedBrowserSession,
} from "../api/applicationsApi";
import type { ApplicationTrackerRow } from "../types/applicationTracker";
/** Applicant labels only; canonical lifecycle and task classifications stay unchanged. */
export function statusLabel(value: string | null | undefined): string {
  if (!value) {
    return "Imported";
  }
  const labels: Record<string, string> = {
    SAVED: "Saved",
    PREPARING: "Preparing",
    APPLIED: "Applied",
    REJECTED: "Rejected",
    IN_PROGRESS: "In Progress",
    NEEDS_YOU: "Needs You",
    PHONE_SCREEN: "Phone Screen",
    INTERVIEW_ONE: "Interview",
    INTERVIEW_TWO: "Interview",
  };
  return (
    labels[value] ??
    value
      .toLowerCase()
      .replaceAll("_", " ")
      .replace(/\b\w/g, (char) => char.toUpperCase())
  );
}
export function needsYouLabel(row: ApplicationTrackerRow): string {
  const kind = row.nextBoundary?.kind ?? row.humanReviewStatus;
  const labels: Record<string, string> = {
    ELIGIBILITY: "Review work arrangement",
    APPLICATION_QUESTIONS: "Answer question",
    QUESTION: "Answer question",
    WRITING: "Review cover letter",
    MATERIAL: "Select résumé",
    PROVIDER_UPLOAD_RECOVERY: "Check attachment",
    SUBMISSION: "Review submission",
    FINAL_REVIEW: "Review application",
    HUMAN_FINALIZATION: "Finish application",
    CAPTCHA: "Complete verification",
    APPLICATION_LINK: "Review job details",
    JOB_CONTEXT: "Review job details",
    PREPARATION_AUTHORITY: "Start application",
    PROVIDER_AUTHORITY: "Continue application",
    HISTORICAL_RECOVERY: "Check submission",
  };
  if (kind && labels[kind]) {
    return "Needs You: " + labels[kind];
  }
  const text = row.nextBoundary?.compactStatus ?? "";
  if (/resume|résumé/i.test(text)) {
    return "Needs You: Select résumé";
  }
  if (/submission|reconcil/i.test(text)) {
    return "Needs You: Check submission";
  }
  return "Needs You: Review application";
}
export function trackerStatus(row: ApplicationTrackerRow): {
  label: string;
  action?: "progress" | "controller" | "activity";
} {
  const boundary = row.nextBoundary;
  if (row.status && row.status !== "SAVED" && row.status !== "PREPARING") {
    return { label: statusLabel(row.status) };
  }
  if (row.lockState === "ARCHIVED") {
    return { label: "Archived" };
  }
  if (boundary?.kind === "FORM_VERIFICATION") {
    return { label: "Checking Employer Form", action: "activity" };
  }
  if (boundary?.kind === "SUBMISSION_HOLD") {
    return { label: "On Hold", action: "activity" };
  }
  if (boundary?.resultCode === "SUBMISSION_CONFIRMATION_REQUIRED") {
    return { label: "Submission Unconfirmed", action: "activity" };
  }
  if (boundary?.kind === "FINAL_REVIEW" || boundary?.kind === "SUBMISSION") {
    return {
      label: "Final Review",
      action: boundary.kind === "FINAL_REVIEW" ? "controller" : "activity",
    };
  }
  if (row.lockState === "SUBMITTED") {
    return { label: "Submission Unconfirmed" };
  }
  if (boundary?.kind === "ELIGIBILITY") {
    return { label: "Not a match", action: "controller" };
  }
  if (boundary?.actionableUserWork && boundary.controllerType) {
    return { label: "Needs You", action: "controller" };
  }
  if (boundary?.action?.kind === "NONE" && boundary.action.label === "Needs attention") {
    return { label: "Preparation stopped", action: "progress" };
  }
  if (boundary?.batchPolicy === "CONTINUE" || row.status === "PREPARING") {
    return { label: "Preparing", action: "progress" };
  }
  if (boundary && boundary.kind !== "NONE") {
    return { label: boundary.compactStatus };
  }
  return { label: statusLabel(row.status) };
}
// Detailed editor presentation consumes persisted evidence; backend actions retain precedence.
export const AUTOMATED_APPLICATION_DESCRIPTION =
  "CareerOS will complete and submit this application using your approved information and documents, including automatically preparing and selecting evidence-supported writing where the employer permits it. Anything requiring your attention will go to Needs You.";
export interface ApplicationActivity {
  row: ApplicationTrackerRow;
  batch: ApplicationBatch | null;
  execution: ApplicationExecutionOperation | null;
  upload: ProviderUploadOperation | null;
  browser: SupervisedBrowserSession | null;
  preparation: ApplicationPreparation | null;
  outcome?: BatchItem;
}
export function applicantReason(message: string | undefined, fallback: string) {
  return message &&
    !/SQL|exception|transaction|[A-Z]{3,}_[A-Z_]+|fingerprint|checkpoint|scope.hash/i.test(message)
    ? message
    : fallback;
}
export function applicationProgress(activity: ApplicationActivity): {
  label: string;
  message: string;
  start: boolean;
  active?: boolean;
} {
  const { row, batch, execution, upload, browser, preparation, outcome } = activity;
  const action = row.nextBoundary?.action;
  const assistance = currentAssistance(row.nextBoundary?.kind, row.nextBoundary?.safeReason);
  if (
    assistance &&
    (action?.kind === "REVIEW" || row.nextBoundary?.kind?.startsWith("INSPECTION_"))
  ) {
    return {
      label: "Needs You",
      message: `${assistance.title}. ${assistance.message}`,
      start: false,
    };
  }
  if (outcome?.resultCode === "JOB_CLOSED") {
    return {
      label: "Unavailable",
      message: "This position is no longer accepting applications.",
      start: false,
    };
  }
  if (action?.kind === "REVIEW_PREPARATION") {
    return {
      label: "Needs You — Finish application preparation",
      message: action.reason,
      start: false,
    };
  }
  if (action?.kind === "RETRY") {
    return { label: "Preparation stopped", message: action.reason, start: false };
  }
  if (action?.kind === "CHECK_STATUS" || action?.kind === "REVIEW") {
    return {
      label: "Needs You",
      message: action.reason ?? "Review the current application before continuing.",
      start: false,
    };
  }
  if (action?.kind === "EDIT_MATERIALS") {
    return { label: "Needs You", message: action.reason, start: false };
  }
  if (action?.kind === "EDIT_LINK") {
    return { label: "Needs You", message: action.reason, start: false };
  }
  if (row.nextBoundary?.kind === "JOB_CONTEXT_CAPTURE") {
    return {
      label: "Needs job details",
      message:
        row.nextBoundary.safeReason ??
        "CareerOS needs the job description to continue. It will try to retrieve it from the employer’s posting.",
      start: false,
    };
  }
  if (action?.kind === "NONE" && ["SAVED", "PREPARING"].includes(row.status ?? "")) {
    return {
      label: preparation?.session?.state === "FAILED" ? "Preparation stopped" : "Unavailable",
      message: action.reason,
      start: false,
    };
  }
  if (action?.kind === "START" && outcome?.resultCode === "PROCESSOR_LAUNCH_FAILED") {
    return {
      label: "Preparation failed",
      message:
        "CareerOS could not start the application worker. Retry authorizes CareerOS to complete and submit this application using your approved information and documents, including permitted evidence-supported writing.",
      start: true,
    };
  }
  if (action?.kind === "START") {
    return { label: "Ready to start", message: AUTOMATED_APPLICATION_DESCRIPTION, start: true };
  }
  if (action?.kind === "CONTINUE") {
    return {
      label: action.freshAuthorization ? "Authorization required" : "Processing paused",
      message: action.reason,
      start: false,
    };
  }
  if (
    (row.applicationDate && row.status !== "SAVED" && row.status !== "PREPARING") ||
    execution?.state === "CONFIRMED"
  ) {
    return {
      label: "Submitted",
      message:
        execution?.state === "CONFIRMED"
          ? "Application submitted successfully."
          : "This application is recorded as Applied.",
      start: false,
    };
  }
  if (
    row.nextBoundary?.kind === "ELIGIBILITY" ||
    (!row.nextBoundary && outcome?.resultCode === "JOB_ELIGIBILITY_CONFLICT")
  ) {
    return {
      label: "Not a match",
      message:
        row.nextBoundary?.safeReason ??
        outcome?.safeReason ??
        "This job conflicts with your established requirements.",
      start: false,
    };
  }
  if (row.status === "CLOSED") {
    return {
      label: "Unavailable",
      message: "This position is no longer accepting applications.",
      start: false,
    };
  }
  if (!row.applicationUrl) {
    return {
      label: "Needs You",
      message: "This application needs a working employer application link.",
      start: false,
    };
  }
  if (execution?.state === "INDETERMINATE") {
    return {
      label: "Needs You",
      message:
        "CareerOS couldn't confirm whether the employer received your application. Check its saved status before any further employer action.",
      start: false,
    };
  }
  if (upload?.state === "INDETERMINATE") {
    return {
      label: "Needs You",
      message:
        "CareerOS couldn't verify the earlier document upload. Check its saved status before repeating an employer action.",
      start: false,
    };
  }
  if (
    browser?.state === "WAITING_FOR_HUMAN" ||
    (row.nextBoundary?.actionableUserWork &&
      ![
        "PREPARATION_APPROVAL",
        "PREPARATION_AUTHORITY",
        "MATERIAL_UPLOAD_AUTHORITY",
        "INITIALIZE_PREPARATION",
      ].includes(row.nextBoundary.kind))
  ) {
    return {
      label: "Needs You",
      message: "CareerOS needs your help to continue this application.",
      start: false,
    };
  }
  const stages: Record<string, string> = {
    AUTHORIZED: "Preparing application",
    PREPARING: "Preparing application",
    FORM_INSPECTED: "Verifying application",
    RESTORING_ANSWERS: "Filling application",
    UPLOADING_DOCUMENTS: "Uploading documents",
    UPLOADS_VERIFIED: "Verifying application",
    FINAL_FORM_VALIDATED: "Verifying application",
    SUBMISSION_INITIATED: "Submitting",
  };
  if (execution) {
    if (stages[execution.state]) {
      if (execution.expiresAt && Date.parse(execution.expiresAt) <= Date.now()) {
        return {
          label: "Authorization expired",
          message:
            "The application authorization expired. Review the current scope before any further employer action.",
          start: false,
        };
      }
      const descriptions: Record<string, string> = {
        AUTHORIZED: "Checking the approved application scope.",
        PREPARING: "Preparing the approved application information.",
        FORM_INSPECTED: "Checking the observed employer form against the approved application.",
        RESTORING_ANSWERS: "Filling and checking supported approved answers.",
        UPLOADING_DOCUMENTS: "Uploading selected documents and checking attachment completion.",
        UPLOADS_VERIFIED: "Attachments were verified. Checking the completed application.",
        FINAL_FORM_VALIDATED: "The final form was checked. Preparing the authorized submission.",
        SUBMISSION_INITIATED: "Checking the employer’s submission outcome.",
      };
      return {
        label: stages[execution.state],
        active: true,
        message: descriptions[execution.state],
        start: false,
      };
    }
    return {
      label: execution.state === "FAILED" ? "Failed" : "Needs You",
      message: applicantReason(
        execution.message,
        "CareerOS stopped processing this application. Review its current status before continuing.",
      ),
      start: false,
    };
  }
  if (upload && !["CONFIRMED", "RECONCILED_NO_APPLICATION_CHANGE"].includes(upload.state)) {
    return {
      label: "Needs You",
      message: applicantReason(
        upload.message,
        "The earlier document operation needs a status check before further processing.",
      ),
      start: false,
    };
  }
  if (browser?.active) {
    return {
      label: "Preparing application",
      active: true,
      message: "CareerOS is working in the existing application browser.",
      start: false,
    };
  }
  if (batch) {
    const item = batch.items.find((i) => i.applicationId === row.applicationId);
    if (item?.state === "WAITING_FOR_HUMAN") {
      return {
        label: "Needs You",
        message: "CareerOS needs your answer or assistance to continue.",
        start: false,
      };
    }
    if (batch.state === "RUNNING" && item?.state === "QUEUED") {
      return {
        label: "Queued for preparation",
        message: "Waiting for the application worker.",
        active: true,
        start: false,
      };
    }
    if (batch.state !== "RUNNING" || item?.state !== "RUNNING") {
      return {
        label: batch.state === "CREATED" ? "Ready to start" : "Processing paused",
        message:
          "CareerOS is not currently processing this application. Review its current requirements before continuing.",
        start: false,
      };
    }
    return {
      active: true,
      label: "Preparing application",
      message: "CareerOS is working on this application.",
      start: false,
    };
  }
  if (preparation?.session?.state === "INITIALIZED" && preparation.session.previousSessionId) {
    return {
      label: "Ready to start",
      message: `The previous attempt is preserved. ${AUTOMATED_APPLICATION_DESCRIPTION}`,
      start: true,
    };
  }
  if (preparation?.observationRetryAvailable) {
    return {
      label: "Failed",
      message:
        "CareerOS could not identify the employer form. Saved evidence confirms that no answers, uploads, or submission were attempted.",
      start: false,
    };
  }
  if (
    outcome &&
    ["FAILED", "BLOCKED"].includes(outcome.state) &&
    outcome.resultCode !== "APPLICATION_URL_REQUIRED"
  ) {
    return {
      label: "Failed",
      message: applicantReason(
        outcome.safeReason ?? undefined,
        "CareerOS could not complete this application. Review its current status for the next step.",
      ),
      start: false,
    };
  }
  if (
    preparation?.session?.state === "FAILED" ||
    row.lockState === "ARCHIVED" ||
    row.lockState === "TESTING"
  ) {
    return {
      label: "Unavailable",
      message:
        "Automatic processing is unavailable for this application. Review its current status for the next step.",
      start: false,
    };
  }
  if (action?.kind === "PROGRESS") {
    return {
      label: "Checking active application",
      message: action.reason || "CareerOS is checking the existing application owner.",
      active: true,
      start: false,
    };
  }
  return {
    label: "Ready to start",
    message: AUTOMATED_APPLICATION_DESCRIPTION,
    start: row.status === "SAVED" || row.status === "PREPARING",
  };
}

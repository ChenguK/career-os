import CareerOSBrand from "../../../app/components/CareerOSBrand";
import {
  applicationProgress,
  applicantReason,
  AUTOMATED_APPLICATION_DESCRIPTION,
  type ApplicationActivity,
} from "./applicationPresentation";
import { applicationActionFeedback, type ApplicationActionOutcome } from "./needsYouPresentation";
import ApplicationConstraint from "./ApplicationConstraint";
import { useCallback, useEffect, useRef, useState } from "react";
import {
  batchAction,
  createApplicationBatch,
  getApplicationBatches,
} from "../api/applicationBatchesApi";
import {
  continueJobContext,
  getActiveSupervisedBrowserSession,
  getApplicationExecutionOperation,
  getApplicationPreparation,
  getApplicationTrackerRow,
  getProviderUploadOperation,
} from "../api/applicationsApi";
import type { ApplicationTrackerRow } from "../types/applicationTracker";

const terminal = new Set(["COMPLETED", "SUBMITTED", "SKIPPED", "BLOCKED", "FAILED"]);
export default function ApplicationProgress({
  row,
  dirty,
  revision,
  onReview,
  onEditLink,
  onRemove,
  onMarkApplied,
}: {
  row: ApplicationTrackerRow;
  dirty: boolean;
  revision: number;
  onReview: (kind?: string) => ApplicationActionOutcome | Promise<ApplicationActionOutcome>;
  onEditLink: () => ApplicationActionOutcome;
  onRemove: (confirmed?: boolean) => void;
  onMarkApplied?: () => void;
}) {
  const [activity, setActivity] = useState<ApplicationActivity>({
    row,
    batch: null,
    execution: null,
    upload: null,
    browser: null,
    preparation: null,
  });
  const [checkedRevision, setCheckedRevision] = useState(-1);
  const [loaded, setLoaded] = useState(false),
    [error, setError] = useState(""),
    [busy, setBusy] = useState(false),
    [reviewing, setReviewing] = useState(false),
    [notice, setNotice] = useState(""),
    [readError, setReadError] = useState("");
  const [fallbackUrl, setFallbackUrl] = useState<string | null>(null);
  const [quiet, setQuiet] = useState(false);
  const evidence = useRef({ key: "", changedAt: 0 });
  const statusRef = useRef<HTMLParagraphElement>(null);
  const pending = useRef(false),
    generation = useRef(0),
    alive = useRef(true),
    starting = useRef(false);
  const refresh = useCallback(async () => {
    if (row.applicationId === null || pending.current) {
      return;
    }
    pending.current = true;
    const version = generation.current;
    try {
      const [current, batches, execution, upload, browser, preparation] = await Promise.all([
        getApplicationTrackerRow(row.jobOpportunityId),
        getApplicationBatches(),
        getApplicationExecutionOperation(row.applicationId),
        getProviderUploadOperation(row.applicationId),
        getActiveSupervisedBrowserSession(row.applicationId),
        getApplicationPreparation(row.applicationId),
      ]);
      if (!alive.current || generation.current !== version) {
        return;
      }
      if (
        current.applicationId !== row.applicationId ||
        current.jobOpportunityId !== row.jobOpportunityId
      ) {
        throw new Error("Application identity changed");
      }
      const latest = batches
        .filter((b) => b.items.some((i) => i.applicationId === row.applicationId))
        .sort((a, b) => b.id - a.id)[0];
      const evidenceKey = JSON.stringify([
        current.nextBoundary,
        latest?.items.find((i) => i.applicationId === row.applicationId)?.state,
        execution?.id,
        execution?.state,
        upload?.id,
        upload?.state,
        browser?.state,
        browser?.commandVersion,
        preparation?.session,
      ]);
      if (evidence.current.key !== evidenceKey) {
        evidence.current = { key: evidenceKey, changedAt: Date.now() };
      }
      setQuiet(Date.now() - evidence.current.changedAt >= 30_000);
      setActivity({
        row: current,
        outcome: latest?.items.find((i) => i.applicationId === row.applicationId),
        batch: current.nextBoundary?.action
          ? (batches.find((b) => b.id === current.nextBoundary?.action?.batchId) ?? null)
          : (batches.find((b) =>
              b.items.some((i) => i.applicationId === row.applicationId && !terminal.has(i.state)),
            ) ?? null),
        execution,
        upload,
        browser,
        preparation,
      });
      setLoaded(true);
      setCheckedRevision(revision);
      setReadError("");
      return true;
    } catch {
      if (alive.current) {
        setLoaded(false);
        setReadError("Current progress is unavailable. CareerOS will check again automatically.");
      }
    } finally {
      pending.current = false;
    }
  }, [row.applicationId, row.jobOpportunityId, revision]);
  useEffect(() => {
    alive.current = true;
    const initial = setTimeout(() => void refresh(), 0);
    const timer = setInterval(() => void refresh(), 3000);
    window.addEventListener("focus", refresh);
    return () => {
      alive.current = false;
      clearTimeout(initial);
      clearInterval(timer);
      window.removeEventListener("focus", refresh);
    };
  }, [refresh, revision]);
  async function start(existing = false, retry = false, renew = false) {
    if (
      starting.current ||
      dirty ||
      !loaded ||
      checkedRevision !== revision ||
      (retry && !activity.preparation?.observationRetryAvailable) ||
      (!retry && !existing && !applicationProgress(activity).start)
    ) {
      return;
    }
    starting.current = true;
    generation.current++;
    setLoaded(false);
    setBusy(true);
    setError("");
    setNotice("");
    try {
      const batch = existing
        ? activity.batch!
        : retry
          ? await createApplicationBatch([row.applicationId!], true)
          : await createApplicationBatch([row.applicationId!]);
      const started = await batchAction(
        batch.id,
        existing && batch.state === "PAUSED" ? "resume" : "start",
        renew,
      );
      setActivity((a) => ({ ...a, batch: started }));
      await refresh();
    } catch (reason) {
      setError(
        reason instanceof Error
          ? applicantReason(
              reason.message,
              "CareerOS could not start this application. Review its current step.",
            )
          : "CareerOS could not start this application. Review its current step.",
      );
      await refresh();
    } finally {
      starting.current = false;
      setBusy(false);
      const status = statusRef.current;
      if (status) {
        status.focus({ preventScroll: true });
        status.scrollIntoView?.({ block: "nearest", behavior: "instant" });
      }
    }
  }
  async function recoverContext() {
    if (starting.current || dirty) {
      return;
    }
    starting.current = true;
    setBusy(true);
    setError("");
    setNotice("Retrieving employer job details…");
    try {
      const boundary = await continueJobContext(row.applicationId!);
      setNotice(boundary.safeReason);
      await refresh();
    } catch (reason) {
      setNotice("");
      setError(
        reason instanceof Error
          ? reason.message
          : "CareerOS could not retrieve the job details. Your saved work is preserved.",
      );
    } finally {
      starting.current = false;
      setBusy(false);
    }
  }
  async function review() {
    setReviewing(true);
    setError("");
    setFallbackUrl(null);
    setNotice("Opening the current Needs You step…");
    try {
      const message = await onReview(
        activity.execution || activity.upload
          ? "APPLICATION_EXECUTION"
          : activity.row.nextBoundary?.action?.kind === "EDIT_MATERIALS" ||
              activity.row.nextBoundary?.resultCode === "RESUME_SELECTION_REQUIRED"
            ? "RESUME_SELECTION"
            : activity.row.nextBoundary?.kind,
      );
      if (
        message &&
        typeof message !== "string" &&
        message.fallbackUrl?.startsWith("/human-review-controller?")
      ) {
        setFallbackUrl(message.fallbackUrl);
      }
      const feedback = applicationActionFeedback(message);
      if (feedback.failed) {
        setError(feedback.message);
        setNotice("");
      } else {
        setNotice(feedback.message);
      }
    } catch {
      setError("CareerOS couldn't open this step. Nothing was submitted. Please try again.");
      setNotice("");
    } finally {
      setReviewing(false);
    }
  }
  function editLink() {
    const feedback = applicationActionFeedback(onEditLink());
    setError(feedback.failed ? feedback.message : "");
    setNotice(feedback.failed ? "" : feedback.message);
  }
  const progress = applicationProgress(activity),
    current = activity.row,
    ready = loaded && checkedRevision === revision;
  const needs =
    progress.label.startsWith("Needs You") ||
    progress.label === "Unavailable" ||
    progress.label === "Preparation stopped" ||
    progress.label === "Failed";
  const eligibilityConflict = progress.label === "Not a match";
  const retryAvailable =
    !["EDIT_LINK", "EDIT_MATERIALS", "REVIEW", "REVIEW_PREPARATION", "CHECK_STATUS"].includes(
      current.nextBoundary?.action?.kind ?? "",
    ) &&
    ready &&
    progress.label !== "Preparation failed" &&
    !eligibilityConflict &&
    activity.preparation?.observationRetryAvailable &&
    (!current.nextBoundary?.action || current.nextBoundary.action.kind === "RETRY") &&
    !activity.batch &&
    !activity.execution &&
    !activity.upload &&
    !activity.browser?.active;
  const action = current.nextBoundary?.action;
  const hasReview = action
    ? ["REVIEW", "REVIEW_PREPARATION", "CHECK_STATUS", "EDIT_LINK", "EDIT_MATERIALS"].includes(
        action.kind,
      )
    : !!(
        activity.execution ||
        activity.upload ||
        current.nextBoundary?.actionableUserWork ||
        activity.browser?.state === "WAITING_FOR_HUMAN"
      );
  const renewScope =
    !action &&
    ready &&
    !eligibilityConflict &&
    activity.batch?.state === "PAUSED" &&
    activity.outcome?.resultCode === "BATCH_AUTHORIZATION_EXPIRED" &&
    !activity.execution &&
    !activity.upload &&
    !activity.browser?.active;
  const uncertain =
    activity.execution?.state === "INDETERMINATE" || activity.upload?.state === "INDETERMINATE";
  return (
    <section aria-labelledby="application-progress-heading">
      <h2 id="application-progress-heading">Application Progress</h2>
      <p role="status" ref={statusRef} tabIndex={-1}>
        <strong>
          {busy
            ? "Starting your authorized application…"
            : ready
              ? progress.label
              : "Checking application progress…"}
        </strong>
      </p>
      {(busy || (ready && !readError && !quiet && progress.active)) && (
        <div className="application-activity" aria-hidden="true">
          <CareerOSBrand />
        </div>
      )}
      {ready && !readError && (
        <p aria-live="polite">
          {quiet && progress.active
            ? "No new progress has been reported. CareerOS is checking the current status."
            : progress.message}
        </p>
      )}
      {ready && eligibilityConflict && (
        <ApplicationConstraint
          applicationId={row.applicationId!}
          onSkip={() => void refresh()}
          onDecision={() => void refresh()}
          onDelete={() => onRemove(true)}
        />
      )}
      {progress.label === "Submitted" && current.applicationDate && (
        <p>Application date: {current.applicationDate}</p>
      )}
      {ready && progress.label === "Needs job details" && (
        <button type="button" disabled={busy || dirty} onClick={() => void recoverContext()}>
          {busy ? "Retrieving job details…" : "Continue Application"}
        </button>
      )}
      {ready && action?.kind === "EDIT_MATERIALS" && (
        <button type="button" disabled={dirty || reviewing} onClick={() => void review()}>
          {action.label}
        </button>
      )}
      {ready && action?.kind === "EDIT_LINK" && (
        <button type="button" onClick={editLink}>
          Review Application Link
        </button>
      )}
      {ready &&
        action?.kind === "CONTINUE" &&
        current.nextBoundary?.kind !== "JOB_CONTEXT_CAPTURE" && (
          <>
            <p>
              {action.freshAuthorization
                ? "CareerOS will complete and submit this application using your approved information and selected documents, including permitted evidence-supported writing. Anything requiring your attention will go to Needs You."
                : "Resume the saved application under your existing authorization."}
            </p>
            <button
              type="button"
              disabled={busy || dirty || !activity.batch}
              onClick={() => void start(true, false, action.freshAuthorization)}
            >
              {busy ? "Starting…" : action.freshAuthorization ? action.label : "Resume processing"}
            </button>
          </>
        )}
      {ready && progress.start && (
        <button type="button" disabled={busy || dirty} onClick={() => void start()}>
          {busy
            ? "Starting…"
            : progress.label === "Preparation failed"
              ? "Start a New Attempt"
              : "Start This Application"}
        </button>
      )}
      {ready &&
        !action &&
        !eligibilityConflict &&
        activity.batch?.state === "CREATED" &&
        !activity.execution && (
          <button type="button" disabled={busy || dirty} onClick={() => void start(true)}>
            Resume authorized processing
          </button>
        )}
      {renewScope && (
        <>
          <p>{AUTOMATED_APPLICATION_DESCRIPTION}</p>
          <button
            type="button"
            disabled={busy || dirty}
            onClick={() => void start(true, false, true)}
          >
            {busy ? "Starting…" : "Start This Application"}
          </button>
        </>
      )}
      {retryAvailable && (
        <>
          <p>
            Retry authorizes a new attempt to prepare and submit this application using your
            approved information and documents. Your previous attempt remains in history.
          </p>
          <button type="button" disabled={busy || dirty} onClick={() => void start(false, true)}>
            {busy ? "Starting…" : "Start a New Attempt"}
          </button>
        </>
      )}
      {ready &&
        needs &&
        !action &&
        !retryAvailable &&
        !hasReview &&
        current.applicationUrl &&
        current.status !== "CLOSED" && (
          <p>
            There is no applicant task to open for this failure. A safe retry is not currently
            available; support must review the saved attempt before employer actions are repeated.
          </p>
        )}
      {ready &&
        onMarkApplied &&
        !current.applicationDate &&
        ["SAVED", "PREPARING"].includes(current.status ?? "") && (
          <>
            <button type="button" disabled={busy || dirty} onClick={onMarkApplied}>
              Mark as Applied
            </button>
          </>
        )}
      {dirty && <p>Save your changes before starting this application.</p>}
      {ready && current.nextBoundary?.kind === "JOB_CONTEXT" && (
        <button type="button" onClick={() => void onReview("JOB_CONTEXT")}>
          Review Job Description
        </button>
      )}
      {ready && (current.status === "CLOSED" || activity.outcome?.resultCode === "JOB_CLOSED") ? (
        <button type="button" onClick={() => onRemove()}>
          Remove from Active Applications
        </button>
      ) : ready && !current.applicationUrl ? (
        <button type="button" onClick={editLink}>
          Edit Application Link
        </button>
      ) : (
        ready &&
        needs &&
        hasReview &&
        action?.kind !== "EDIT_LINK" &&
        action?.kind !== "EDIT_MATERIALS" &&
        current.nextBoundary?.kind !== "JOB_CONTEXT" &&
        (!renewScope ||
          !["PREPARATION_AUTHORITY", "PREPARATION_APPROVAL"].includes(
            current.nextBoundary?.kind ?? "",
          )) && (
          <button type="button" disabled={reviewing || busy} onClick={() => void review()}>
            {["CHECK_STATUS", "REVIEW_PREPARATION"].includes(action?.kind ?? "")
              ? action?.label
              : uncertain
                ? activity.execution
                  ? "Check Submission Status"
                  : "Check Attachment Status"
                : "Review Needs You"}
          </button>
        )
      )}
      {ready &&
        activity.execution &&
        ["UPLOADS_VERIFIED", "FINAL_FORM_VALIDATED", "SUBMISSION_INITIATED", "CONFIRMED"].includes(
          activity.execution.state,
        ) && (
          <p>
            Employer attachment completion was verified for the documents used in this execution.
          </p>
        )}
      {fallbackUrl && (
        <a href={fallbackUrl} target="_blank" rel="noopener noreferrer">
          Open current task in a tab
        </a>
      )}
      {readError && <p role="alert">{readError}</p>}
      {error && <p role="alert">{error}</p>}
      {notice && <p role="status">{notice}</p>}
    </section>
  );
}

import {
  getApplicantLedEntry,
  startApplicantLedEntry,
  getActiveSupervisedBrowserSession,
  presentSupervisedController,
  decideSupervisedReadiness,
} from "../api/applicationsApi";
import { useEffect, useRef, useState } from "react";
import {
  getApplicationContinuation,
  deferApplicationContinuation,
  getCurrentPreparationScope,
  continuePreparedApplication,
  type ContinuationDecision,
} from "../api/applicationContinuationApi";
import ApplicationExecutionReview from "./ApplicationExecutionReview";
import WorkflowActions from "../../../shared/components/WorkflowActions";
import HumanReviewPanel from "./HumanReviewPanel";

/** Presentation of the backend's local continuation decision; the explicitly labelled continuation gesture grants scoped preparation authority. */
export default function ApplicationContinuationPanel({
  applicationId,
  initial,
  onQuestions,
  onMaterials,
  onCoverLetter,
  verifyApprovedAnswers = false,
  coverLetterStep,
  onClose,
}: {
  applicationId: number;
  initial: ContinuationDecision;
  onQuestions: () => void;
  onMaterials: () => void;
  onCoverLetter?: () => void;
  verifyApprovedAnswers?: boolean;
  coverLetterStep?: React.ReactNode;
  onClose: () => void;
}) {
  const [manualEntry, setManualEntry] = useState<{
    available: boolean;
    explanation: string;
  } | null>(null);
  useEffect(() => {
    void getApplicantLedEntry(applicationId)
      .then(setManualEntry)
      .catch(() => setManualEntry(null));
  }, [applicationId]);
  const [decision, setDecision] = useState(initial),
    [activity, setActivity] = useState<"summary" | "application" | "provider">("summary"),
    [error, setError] = useState(""),
    [busy, setBusy] = useState(false);
  const sending = useRef(false);
  async function enterManual() {
    if (sending.current) {
      return;
    }
    const inController = window.location.pathname === "/human-review-controller";
    const companion = inController
      ? window
      : window.open(
          `/human-review-controller?applicationId=${applicationId}`,
          "careeros-human-review",
          "popup,width=420,height=680",
        );
    if (!companion) {
      setError("Allow the companion window to open before starting supervised completion.");
      return;
    }
    sending.current = true;
    setBusy(true);
    try {
      const entered = await startApplicantLedEntry(applicationId);
      companion.focus();
      await presentSupervisedController(applicationId, entered.sessionId);
      await decideSupervisedReadiness(applicationId, entered.sessionId, true);
      companion.location.replace(`/human-review-controller?applicationId=${applicationId}`);
      await refresh();
    } catch (e) {
      setError(e instanceof Error ? e.message : "Supervised completion could not start.");
    } finally {
      sending.current = false;
      setBusy(false);
    }
  }
  async function refresh() {
    const next = await getApplicationContinuation(applicationId);
    setDecision(next);
    return next;
  }
  useEffect(() => {
    let active = true;
    const load = () =>
      getApplicationContinuation(applicationId)
        .then((next) => {
          if (active) {
            setDecision(next);
          }
        })
        .catch(() => {
          if (active) {
            setError("CareerOS could not confirm the next activity. Your saved work is unchanged.");
          }
        });
    void load();
    const timer = window.setInterval(() => void load(), 3000);
    return () => {
      active = false;
      window.clearInterval(timer);
    };
  }, [applicationId]);
  const reviewCoverLetter =
    decision.state === "PREPARATION_INCOMPLETE" &&
    decision.action === "REVIEW_APPLICATION" &&
    onCoverLetter;
  const currentActivity =
    (activity === "application" &&
      !["FINAL_REVIEW_NEEDED", "READY_FOR_AUTHORIZATION", "EXECUTING"].includes(decision.state)) ||
    (activity === "provider" && decision.state !== "PROVIDER_ACTIVITY")
      ? "summary"
      : activity;
  async function act() {
    if (sending.current) {
      return;
    }
    const companion =
      decision.action === "CONTINUE_APPLICATION"
        ? window.location.pathname === "/human-review-controller"
          ? window
          : window.open(
              `/human-review-controller?applicationId=${applicationId}`,
              "careeros-human-review",
              "popup,width=420,height=680",
            )
        : null;
    sending.current = true;
    setBusy(true);
    setError("");
    try {
      const current = await refresh();
      if (current.action === "REVIEW_QUESTIONS") {
        onQuestions();
      } else if (current.action === "REVIEW_APPLICATION") {
        if (current.state === "PREPARATION_INCOMPLETE") {
          if (verifyApprovedAnswers) {
            onQuestions();
          } else if (onCoverLetter) {
            onCoverLetter();
          } else {
            onMaterials();
          }
        } else {
          setActivity("application");
        }
      } else if (current.action === "CONTINUE_APPLICATION") {
        await authorizePreparation(current, companion);
      } else if (current.action === "RETURN_TO_APPLICATION") {
        setActivity("provider");
      }
    } catch (e) {
      setError(e instanceof Error ? e.message : "The next activity could not be loaded.");
    } finally {
      sending.current = false;
      setBusy(false);
    }
  }
  async function authorizePreparation(current: ContinuationDecision, companion: Window | null) {
    if (!companion) {
      throw new Error("Allow the companion window to open before continuing.");
    }
    const scope = await getCurrentPreparationScope(applicationId),
      documents = current.materials
        .filter((m) => m.id !== null && m.ready && m.filename)
        .map((m) => ({ id: m.id!, filename: m.filename! }));
    const started = await continuePreparedApplication(
      applicationId,
      scope.currentPlanHash,
      documents,
    );
    const approved = await getCurrentPreparationScope(applicationId);
    if (approved.approvalId !== started.preparationApprovalId) {
      throw new Error("Preparation changed. Return to the current application step.");
    }
    for (let i = 0; i < 120; i++) {
      const browser = await getActiveSupervisedBrowserSession(applicationId);
      if (
        browser?.active &&
        browser.preparationSessionId === approved.sessionId &&
        browser.state === "INITIALIZED"
      ) {
        const readiness = await presentSupervisedController(applicationId, browser.sessionId);
        if (!readiness) {
          await new Promise((resolve) => setTimeout(resolve, 250));
          continue;
        }
        await decideSupervisedReadiness(applicationId, browser.sessionId, true);
        companion.focus();
        companion.location.replace(`/human-review-controller?applicationId=${applicationId}`);
        setActivity("summary");
        await refresh();
        return;
      }
      await new Promise((resolve) => setTimeout(resolve, 250));
    }
    throw new Error(
      "Preparation has not opened its browser yet. Check the current application step; CareerOS will not start a duplicate.",
    );
  }
  async function defer() {
    if (sending.current) {
      return;
    }
    sending.current = true;
    setBusy(true);
    setError("");
    try {
      const result = await deferApplicationContinuation(applicationId);
      if (!result.saved) {
        throw new Error("CareerOS could not confirm saving for later.");
      }
      onClose();
    } catch (e) {
      setError(
        e instanceof Error
          ? e.message
          : "Saving for later failed. Your approved work is preserved.",
      );
    } finally {
      sending.current = false;
      setBusy(false);
    }
  }
  return (
    <section aria-label="Application continuation" className="application-continuation">
      <h2>
        Current Step:{" "}
        {decision.state === "HISTORICAL_RECOVERY_REQUIRED"
          ? "Verify Attachments"
          : decision.currentStep}
      </h2>
      {currentActivity === "summary" ? (
        <>
          <section aria-label="Preparation summary">
            <p>
              {decision.approvedQuestions} of {decision.totalQuestions} questions approved
              {decision.skippedQuestions ? ` · ${decision.skippedQuestions} optional skipped` : ""}
            </p>
            {["RESUME", "COVER_LETTER"].map((type) => {
              const material = decision.materials.find((m) => m.type === type);
              return (
                material && (
                  <p key={type}>
                    {type === "RESUME" ? "Résumé" : "Cover letter"}{" "}
                    {material?.ready ? `selected: ${material.filename}` : "needs review"}
                  </p>
                )
              );
            })}
          </section>
          {coverLetterStep}
          <p role="status">
            {decision.action === "CONTINUE_APPLICATION"
              ? (decision.currentStep === "Retry preparation"
                  ? "The last preparation stopped before answers or uploads began. You can try again. "
                  : "") +
                "Your saved answers and selected documents are ready. By continuing, you authorize CareerOS to fill supported approved answers, upload these selected documents, and open the prepared browser for your review. CareerOS will not submit."
              : decision.state === "HISTORICAL_RECOVERY_REQUIRED"
                ? "Review attachments in the employer application before another upload. CareerOS will not repeat an unconfirmed upload or submission."
                : decision.state === "PROVIDER_ACTIVITY"
                  ? "Open the employer application to complete the current requested step."
                  : verifyApprovedAnswers &&
                      decision.state === "PREPARATION_INCOMPLETE" &&
                      decision.action === "REVIEW_APPLICATION"
                    ? "Your answers are approved. CareerOS still needs to check them against the current employer form. Open the questions and select Refresh Employer Form."
                    : decision.message}
          </p>
          {decision.details.some((detail) => detail.trim()) &&
            decision.action !== "CONTINUE_APPLICATION" &&
            decision.state !== "HISTORICAL_RECOVERY_REQUIRED" && (
              <details>
                <summary>Why this step is required</summary>
                {decision.details
                  .filter((detail) => detail.trim())
                  .map((detail) => (
                    <p key={detail}>{detail}</p>
                  ))}
              </details>
            )}
          {decision.action && decision.action !== "RESOLVE_PREVIOUS_ATTEMPT" && (
            <button
              className="primary-action"
              type="button"
              disabled={busy || !!error}
              onClick={() => void act()}
            >
              {busy
                ? "Preparing…"
                : decision.action === "CONTINUE_APPLICATION"
                  ? "Continue to pre-filled application"
                  : verifyApprovedAnswers &&
                      decision.state === "PREPARATION_INCOMPLETE" &&
                      decision.action === "REVIEW_APPLICATION"
                    ? "Review Employer Form"
                    : reviewCoverLetter
                      ? "Review Cover Letter"
                      : decision.actionLabel}
            </button>
          )}
          {manualEntry?.available && (
            <section aria-label="Applicant-controlled completion">
              <p>
                You will complete the entire employer form yourself, including answers and
                attachments. CareerOS will not prefill or upload in this mode.
              </p>
              <p>{manualEntry.explanation}</p>
              <button type="button" disabled={busy} onClick={() => void enterManual()}>
                Apply Entirely Myself
              </button>
            </section>
          )}
          <WorkflowActions label="Edit preparation">
            {decision.totalQuestions > 0 && (
              <button type="button" disabled={busy} onClick={onQuestions}>
                Edit Answers
              </button>
            )}
            <button type="button" disabled={busy} onClick={onMaterials}>
              Edit Materials
            </button>
          </WorkflowActions>
        </>
      ) : (
        <>
          {currentActivity === "application" && (
            <ApplicationExecutionReview
              unified
              applicationId={applicationId}
              onChanged={async () => {
                await refresh();
              }}
            />
          )}
          {currentActivity === "provider" && (
            <HumanReviewPanel applicationId={applicationId} onClose={onClose} />
          )}
          <button type="button" onClick={() => setActivity("summary")}>
            Return to Application
          </button>
        </>
      )}
      {error && (
        <>
          <p role="alert">{error}</p>
          <button
            type="button"
            disabled={busy}
            onClick={() =>
              void refresh()
                .then(() => setError(""))
                .catch(() =>
                  setError("CareerOS could not confirm the next activity. Please retry."),
                )
            }
          >
            Retry loading next step
          </button>
        </>
      )}
      <button type="button" disabled={busy} onClick={() => void defer()}>
        Save for Later
      </button>
    </section>
  );
}

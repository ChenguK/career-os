import { openSupervisedEmployerApplication } from "./supervisedBrowserActions";
import { useEffect, useRef, useState } from "react";
import {
  presentSupervisedController,
  commandSupervisedBrowserSession,
  getActiveSupervisedBrowserSession,
  getLatestSupervisedBrowserSession,
  getSupervisedBrowserSession,
  type HumanReviewTask,
  type SupervisedBrowserSession,
} from "../api/applicationsApi";

/** Existing supervised commands, restricted to the inspection-owned task. No execution entry point. */
export default function ReadOnlyInspectionControls({
  applicationId,
  task,
  onClose,
  onResolved,
}: {
  applicationId: number;
  task: HumanReviewTask;
  onClose: () => void;
  onResolved?: (message?: string) => void;
}) {
  const [session, setSession] = useState<SupervisedBrowserSession | null>(null),
    [error, setError] = useState(""),
    [notice, setNotice] = useState(""),
    [busy, setBusy] = useState(false),
    [closing, setClosing] = useState(false);
  const owned = useRef<string | null>(null),
    handedBack = useRef(false),
    completed = useRef(false);
  useEffect(() => {
    let active = true;
    const load = async () => {
      try {
        const value = owned.current
          ? await getSupervisedBrowserSession(owned.current)
          : ((await getActiveSupervisedBrowserSession(applicationId)) ??
            (await getLatestSupervisedBrowserSession(applicationId)));
        if (!active) {
          return;
        }
        if (
          value &&
          (value.applicationId !== applicationId ||
            value.preparationSessionId !== task.preparationSessionId)
        ) {
          throw new Error("The inspection browser belongs to another application step.");
        }
        if (value) {
          owned.current = value.sessionId;
          if (value.active) {
            await presentSupervisedController(applicationId, value.sessionId);
          }
        }
        setSession(value);
        setError((previous) =>
          previous.startsWith("CareerOS could not confirm the inspection browser.") ? "" : previous,
        );
      } catch {
        if (active) {
          setError("CareerOS could not confirm the inspection browser. Retry before continuing.");
        }
      }
    };
    void load();
    const timer = window.setInterval(() => void load(), 500);
    return () => {
      active = false;
      window.clearInterval(timer);
    };
  }, [applicationId, task.preparationSessionId]);
  useEffect(() => {
    if (closing && session && !session.active) {
      onClose();
    }
  }, [closing, session, onClose]);
  useEffect(() => {
    if (handedBack.current && session?.state === "ENDED" && !completed.current) {
      completed.current = true;
      onResolved?.(
        task.externalControlId?.includes(":INITIAL_OBSERVATION_")
          ? "The employer form was verified and saved. CareerOS will check the next application step."
          : "Employer form review completed. Your saved application is unchanged.",
      );
    }
  }, [session?.state, onResolved, task.externalControlId]);
  async function command(value: "focus" | "hand-back" | "cancel") {
    if (busy || !session) {
      return;
    }
    setBusy(true);
    setError("");
    try {
      setSession(
        value === "focus"
          ? await openSupervisedEmployerApplication(session, applicationId, task.id)
          : await commandSupervisedBrowserSession(session.sessionId, applicationId, task.id, value),
      );
      if (value === "cancel") {
        setClosing(true);
      }
      if (value === "hand-back") {
        handedBack.current = true;
      }
      if (value === "focus") {
        setNotice(
          "Employer application is open in its supervised browser. Switch to that window to continue.",
        );
      }
    } catch (error) {
      setError(
        error instanceof Error
          ? error.message
          : "CareerOS could not confirm that command. Return to CareerOS to check this step.",
      );
    } finally {
      setBusy(false);
    }
  }
  const initialObservation = task.externalControlId?.includes(":INITIAL_OBSERVATION_");
  const possibleVerification = task.externalControlId?.includes("_POSSIBLE_VERIFICATION_");
  const verification = task.externalControlId?.includes("_VERIFICATION_");
  const signIn = task.externalControlId?.includes("_SIGN_IN_");
  const controlIssue = task.externalControlId?.includes("_CONTROL_");
  const ready =
    session?.active &&
    session.state === "WAITING_FOR_HUMAN" &&
    session.command === "NONE" &&
    !error;
  let heading = "Review the employer application";
  let instructions =
    "View the current form. CareerOS will not fill answers, upload documents, save a draft or submit.";
  if (initialObservation) {
    heading = "Application needs your help";
    instructions =
      "Find or open the application in the employer browser, then continue with CareerOS. CareerOS will not enter answers, upload files, or submit during this step.";
    if (controlIssue) {
      heading = "Review application question";
      instructions =
        task.explanation ||
        "CareerOS saved the readable parts of this form. Review the unresolved control, then return control to reinspect. Do not upload or submit.";
    }
    if (signIn) {
      instructions =
        "Sign in in the employer browser, then continue with CareerOS. CareerOS will not enter answers, upload files, or submit during this step.";
    }
    if (verification) {
      heading = "Complete employer verification";
      instructions =
        "Complete the CAPTCHA or verification in the controlled employer browser, then choose Continue with CareerOS. CareerOS will recheck the page before continuing.";
    }
    if (possibleVerification) {
      heading = "Check employer verification";
      instructions =
        "CareerOS could not determine whether employer verification is complete. Check the controlled employer browser, then choose Continue with CareerOS. No verification has been assumed.";
    }
  }
  return (
    <section aria-label="Read-only employer inspection">
      <h3>{heading}</h3>
      <p>{instructions}</p>
      <p role="status">
        {!session
          ? "Opening the inspection browser…"
          : session.state === "INITIALIZED"
            ? "Checking the employer form…"
            : session.state === "REVALIDATING"
              ? "Checking the form after your review…"
              : session.active
                ? "Your saved answers and documents remain unchanged."
                : "Read-only review ended. Your saved application is unchanged."}
      </p>
      {(!initialObservation || ready) && (
        <button type="button" disabled={!ready || busy} onClick={() => void command("focus")}>
          {initialObservation ? "Return to employer browser" : "Open Employer Application"}
        </button>
      )}
      {(!initialObservation || ready) && (
        <button
          type="button"
          className="primary-action"
          disabled={!ready || busy || !!error}
          onClick={() => void command("hand-back")}
        >
          {initialObservation ? "Continue with CareerOS" : "Return Control to CareerOS"}
        </button>
      )}
      <button
        type="button"
        disabled={!session?.active || busy}
        onClick={() => void command("cancel")}
      >
        Save for Later
      </button>
      {!initialObservation && (
        <button
          type="button"
          disabled={!session?.active || busy}
          onClick={() => void command("cancel")}
        >
          Close Session
        </button>
      )}
      {initialObservation && session && !session.active && session.state !== "ENDED" && (
        <>
          <p>
            The inspection browser is no longer available. Your saved work is preserved. Return to
            the application to review the saved failure and available safe recovery actions.
          </p>
          <a href={`/applications?reviewApplication=${applicationId}`} target="careeros-main">
            Review Application
          </a>
        </>
      )}
      {session?.terminalClassification === "INSPECTION_REVIEW_CHANGED" && (
        <p>
          The page changed or could not be verified. Inspect it again before continuing; no edits
          were adopted.
        </p>
      )}
      {notice && <p role="status">{notice}</p>}
      {error && <p role="alert">{error}</p>}
    </section>
  );
}

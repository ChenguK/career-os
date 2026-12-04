import { openSupervisedEmployerApplication } from "./supervisedBrowserActions";
import { useEffect, useState } from "react";
import {
  commandSupervisedBrowserSession,
  decideSupervisedReadiness,
  getActiveSupervisedBrowserSession,
  getSupervisedBrowserSession,
  presentSupervisedController,
  type HumanReviewTask,
  type SupervisedBrowserSession,
  type SupervisedControllerReadiness,
} from "../api/applicationsApi";

/** Readiness belongs to the existing session. It grants no automated execution or submission permission. */
export default function SupervisedBrowserReadiness({
  applicationId,
  task,
}: {
  applicationId: number;
  task: HumanReviewTask;
}) {
  const [session, setSession] = useState<SupervisedBrowserSession | null>(null),
    [readiness, setReadiness] = useState<SupervisedControllerReadiness | null>(null),
    [busy, setBusy] = useState(false),
    [error, setError] = useState(""),
    [notice, setNotice] = useState(""),
    [saved, setSaved] = useState(false);
  useEffect(() => {
    let live = true,
      owned: string | undefined,
      inFlight = false;
    const load = async () => {
      if (inFlight) {
        return;
      }
      inFlight = true;
      try {
        const current = owned
          ? await getSupervisedBrowserSession(owned)
          : await getActiveSupervisedBrowserSession(applicationId);
        if (
          !current ||
          current.applicationId !== applicationId ||
          current.preparationSessionId !== task.preparationSessionId ||
          (task.supervisedBrowserSessionId && current.sessionId !== task.supervisedBrowserSessionId)
        ) {
          throw new Error("The browser does not match this application step.");
        }
        owned = current.sessionId;
        const gate = current.active
          ? await presentSupervisedController(applicationId, current.sessionId)
          : null;
        if (live) {
          setSession(current);
          setReadiness(gate);
          setError((previous) =>
            previous.startsWith("CareerOS could not connect this controller.") ? "" : previous,
          );
        }
      } catch {
        if (live) {
          setError(
            "CareerOS could not connect this controller. The employer browser will not open until the connection is restored.",
          );
        }
      } finally {
        inFlight = false;
      }
    };
    void load();
    const timer = window.setInterval(() => void load(), 1000);
    return () => {
      live = false;
      window.clearInterval(timer);
    };
  }, [applicationId, task.preparationSessionId, task.supervisedBrowserSessionId]);
  async function decide(accepted: boolean) {
    if (!session || busy) {
      return;
    }
    setBusy(true);
    try {
      await presentSupervisedController(applicationId, session.sessionId);
      setReadiness(await decideSupervisedReadiness(applicationId, session.sessionId, accepted));
      setSaved(!accepted);
      setError("");
    } catch {
      setError(
        "CareerOS could not save your readiness decision. No new browser launch was requested.",
      );
    } finally {
      setBusy(false);
    }
  }
  async function command(value: "focus" | "cancel") {
    if (!session || busy) {
      return;
    }
    setBusy(true);
    try {
      setSession(
        value === "focus"
          ? await openSupervisedEmployerApplication(session, applicationId, task.id)
          : await commandSupervisedBrowserSession(session.sessionId, applicationId, task.id, value),
      );
      setError("");
      if (value === "focus") {
        setNotice(
          "Employer application is open in its supervised browser. Switch to that window to continue.",
        );
      }
    } catch (error) {
      setError(
        error instanceof Error
          ? error.message
          : "CareerOS could not open this browser. Return to CareerOS to check the current step.",
      );
    } finally {
      setBusy(false);
    }
  }
  const launched = readiness?.launchClaimed;
  return (
    <section aria-label="Supervised browser readiness">
      <h3>
        {launched
          ? "Your supervised application"
          : !readiness
            ? "Connecting to your supervised application…"
            : readiness.accepted
              ? "Opening your supervised application"
              : "CareerOS needs your help to complete this application. Are you ready?"}
      </h3>
      <p>{task.explanation}</p>
      {!readiness ? (
        <p role="status">Connecting to the current session…</p>
      ) : !launched && readiness.accepted ? (
        <p role="status">Opening your supervised browser…</p>
      ) : !launched ? (
        <>
          <p>
            The employer browser will open after you accept. Keep this controller available for
            instructions and controls.
          </p>
          <button
            type="button"
            className="primary-action"
            disabled={busy || !readiness || !!error || readiness.accepted}
            onClick={() => void decide(true)}
          >
            Yes, I'm Ready
          </button>
          <button
            type="button"
            disabled={busy || !readiness || !!error || readiness.accepted}
            onClick={() => void decide(false)}
          >
            Not Right Now
          </button>
          {saved && (
            <p role="status">Saved for later. Your preparation and pending step are preserved.</p>
          )}
        </>
      ) : (
        <>
          {readiness?.accepted === false && (
            <>
              <p role="status">Saved for later. Your pending step is preserved.</p>
              <button type="button" disabled={busy} onClick={() => void decide(true)}>
                Resume this step
              </button>
            </>
          )}
          <p role="status">
            {session?.active
              ? readiness?.accepted
                ? "CareerOS is preparing the approved application. This controller will update when your input is needed."
                : "CareerOS is paused. Resume this step when you are ready."
              : "The supervised session ended. Your saved preparation is preserved."}
          </p>
          <button
            type="button"
            disabled={busy || !session?.active}
            onClick={() => void command("focus")}
          >
            Open Employer Application
          </button>
          <button
            type="button"
            disabled={busy || !session?.active || !readiness?.accepted}
            onClick={() => void decide(false)}
          >
            Save for Later
          </button>
        </>
      )}
      {session?.active && (
        <button type="button" disabled={busy} onClick={() => void command("cancel")}>
          Cancel Session
        </button>
      )}
      {notice && <p role="status">{notice}</p>}
      {error && <p role="alert">{error}</p>}
    </section>
  );
}

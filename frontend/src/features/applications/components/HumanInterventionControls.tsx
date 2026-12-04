import CompletionCountdown from "./CompletionCountdown";
import { useEffect, useRef, useState } from "react";
import {
  presentSupervisedController,
  commandSupervisedBrowserSession,
  getHumanInterventionDecision,
  humanInterventionAction,
  startRecoverableHumanIntervention,
  type HumanInterventionDecision,
  type HumanInterventionRecoveryOperation,
  type HumanReviewTask,
} from "../api/applicationsApi";

export default function HumanInterventionControls({
  applicationId,
  task,
  onResolved,
}: {
  applicationId: number;
  task: HumanReviewTask;
  onResolved?: (message?: string) => void;
}) {
  const [decision, setDecision] = useState<HumanInterventionDecision | null>(null),
    [recovery, setRecovery] = useState<HumanInterventionRecoveryOperation | null>(null),
    [busy, setBusy] = useState(false),
    [error, setError] = useState(""),
    [message, setMessage] = useState("");
  const browserAssistance = task.taskKind === "BROWSER_ASSISTANCE";
  const attachment = task.externalControlId?.startsWith("CAREEROS_ATTACHMENT_CHECK:") ?? false;
  const completionMessage = browserAssistance
    ? "Employer verification was checked. CareerOS can continue this application."
    : attachment
      ? "Your attachment was checked. CareerOS can continue this application."
      : "CAPTCHA completed. CareerOS can continue preparing this application.";
  const completed = useRef(false);
  useEffect(() => {
    if (decision?.interventionState === "COMPLETED" && !completed.current) {
      completed.current = true;
      onResolved?.(completionMessage);
    }
  }, [decision?.interventionState, onResolved, completionMessage]);
  const load = () => getHumanInterventionDecision(applicationId, task.id).then(setDecision);
  useEffect(() => {
    let active = true;
    const refresh = () =>
      getHumanInterventionDecision(applicationId, task.id)
        .then(async (value) => {
          if (value.lifecycleActive && value.lifecycleOpaqueId) {
            await presentSupervisedController(applicationId, value.lifecycleOpaqueId);
          }
          if (active) {
            setDecision(value);
            setError("");
          }
        })
        .catch((reason) => {
          console.error("Human-intervention state unavailable", reason);
          if (active) {
            setError(
              "CareerOS could not load this verification task. Return to CareerOS and reopen it to retry.",
            );
          }
        });
    void refresh();
    const timer = window.setInterval(() => void refresh(), 1000);
    return () => {
      active = false;
      window.clearInterval(timer);
    };
  }, [applicationId, task.id]);
  async function control(action: "start" | "continue") {
    if (!decision?.lifecycleOpaqueId) {
      return;
    }
    setBusy(true);
    setError("");
    try {
      const next = await humanInterventionAction(applicationId, task.id, action);
      await commandSupervisedBrowserSession(
        next.lifecycleOpaqueId!,
        applicationId,
        task.id,
        "focus",
      );
      setDecision(next);
      setMessage("The existing supervised browser is ready for you.");
    } catch (reason) {
      setError(
        reason instanceof Error ? reason.message : "The supervised browser is no longer available.",
      );
      await load().catch(() => undefined);
    } finally {
      setBusy(false);
    }
  }
  async function handBack() {
    if (!decision?.lifecycleOpaqueId) {
      return;
    }
    setBusy(true);
    setError("");
    try {
      const next = await humanInterventionAction(applicationId, task.id, "hand-back");
      await commandSupervisedBrowserSession(
        next.lifecycleOpaqueId!,
        applicationId,
        task.id,
        "hand-back",
      );
      setDecision(next);
      setMessage(
        attachment
          ? "CareerOS is checking the attachment in the same browser."
          : "CareerOS is resuming in the same browser and will verify the challenge.",
      );
    } catch (reason) {
      setError(
        reason instanceof Error ? reason.message : "CareerOS could not resume this browser.",
      );
      await load().catch(() => undefined);
    } finally {
      setBusy(false);
    }
  }
  async function startRecoverable() {
    if (busy) {
      return;
    }
    setBusy(true);
    setError("");
    try {
      const started = await startRecoverableHumanIntervention(
        applicationId,
        task.id,
        `human-task-${task.id}`,
      );
      setRecovery(started);
    } catch (reason) {
      console.error("Human-intervention start failed", reason);
      setError(
        "CareerOS could not open the verification browser. Return to CareerOS and reopen this task; no submission was started.",
      );
      await load().catch(() => undefined);
    } finally {
      setBusy(false);
    }
  }
  if (!decision) {
    return <p role="status">Loading intervention state…</p>;
  }
  const state = decision.interventionState;
  const preparing = Boolean(recovery) || decision.recoveryPreparing;
  if (state === "COMPLETED") {
    return onResolved ? (
      <p role="status">{completionMessage}</p>
    ) : (
      <CompletionCountdown
        message={completionMessage}
        onClose={() => {
          if (window.location.pathname === "/human-review-controller") {
            window.close();
          }
        }}
      />
    );
  }
  const checking = state === "HAND_BACK_REQUESTED" || state === "RESUMING";
  return (
    <section aria-label="Human intervention controls">
      <h3>
        {browserAssistance
          ? "Employer assistance"
          : attachment
            ? "Check attachment"
            : "Complete the CAPTCHA"}
      </h3>
      <p>
        {browserAssistance
          ? task.explanation
          : attachment
            ? checking
              ? "CareerOS is checking the attachment in the open application."
              : task.explanation
            : checking
              ? "CareerOS is checking the application after your CAPTCHA."
              : "Complete the provider CAPTCHA in the open supervised browser, then hand back to CareerOS."}
      </p>
      {state === "RECOVERY_REQUIRED" && !decision.recoverEligible && (
        <p>
          CareerOS cannot safely start this task because the approved application state is no longer
          available.
        </p>
      )}
      {decision.startAllowed && (
        <button className="primary-action" disabled={busy} onClick={() => void control("start")}>
          Start
        </button>
      )}
      {decision.continueAllowed && state !== "USER_IN_CONTROL" && (
        <button className="primary-action" disabled={busy} onClick={() => void control("continue")}>
          Continue
        </button>
      )}
      {state === "USER_IN_CONTROL" && decision.continueAllowed && (
        <button className="primary-action" disabled={busy} onClick={() => void handBack()}>
          Hand Back
        </button>
      )}
      {state === "RECOVERY_REQUIRED" && decision.recoverEligible && !preparing && (
        <button className="primary-action" disabled={busy} onClick={() => void startRecoverable()}>
          {busy ? "Starting…" : "Start"}
        </button>
      )}
      {preparing && (
        <div role="status">
          <p>CareerOS is preparing the application for this task.</p>
          <span className="indeterminate-progress" aria-label="Preparing application" />
        </div>
      )}
      {checking && (
        <span role="status" className="indeterminate-progress" aria-label="Checking application" />
      )}
      {!preparing && message && <p role="status">{message}</p>}
      {error && <p role="alert">{error}</p>}
    </section>
  );
}

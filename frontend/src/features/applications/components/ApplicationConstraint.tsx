import { useEffect, useState } from "react";
import { apiRequest } from "../../../shared/api/apiClient";
interface Constraint {
  blocked: boolean;
  message: string | null;
  state?: string;
  version?: string;
  requirements?: string[];
}
export default function ApplicationConstraint({
  applicationId,
  onSkip,
  onDecision,
  onDelete,
}: {
  applicationId: number;
  onSkip: () => void;
  onDecision?: () => void;
  onDelete?: () => void;
}) {
  const [kept, setKept] = useState(false);
  const [value, setValue] = useState<Constraint | null>(null),
    [busy, setBusy] = useState(false),
    [error, setError] = useState(""),
    [showRequirements, setShowRequirements] = useState(false);
  useEffect(() => {
    let active = true;
    void apiRequest<Constraint>(`/api/applications/${applicationId}/preparation/constraint`)
      .then((result) => {
        if (active) {
          setValue(result);
        }
      })
      .catch(() => {});
    return () => {
      active = false;
    };
  }, [applicationId]);
  async function decide(decision: string) {
    setBusy(true);
    setError("");
    try {
      setValue(
        await apiRequest<Constraint>(`/api/applications/${applicationId}/preparation/constraint`, {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({
            decision,
            ...(value?.version ? { expectedVersion: value.version } : {}),
          }),
        }),
      );
      if (decision === "SKIP") {
        onSkip();
      } else {
        onDecision?.();
      }
    } catch (reason) {
      setError(
        reason instanceof Error ? reason.message : "Your choice was not saved. Please try again.",
      );
    } finally {
      setBusy(false);
    }
  }
  async function review() {
    setBusy(true);
    setError("");
    setShowRequirements(true);
    try {
      setValue(
        await apiRequest<Constraint>(
          `/api/applications/${applicationId}/preparation/constraint/review`,
          { method: "POST" },
        ),
      );
      onDecision?.();
    } catch {
      setError(
        "Saved job requirements could not be reviewed. No employer contact or processing was started.",
      );
    } finally {
      setBusy(false);
    }
  }
  if (!value?.blocked) {
    return null;
  }
  if (value.state === "CONFLICT" && onDelete && !kept) {
    return (
      <section aria-label="Work arrangement conflict">
        <p>This job is not remote. Would you like to delete it?</p>
        <p>Deleting removes it from active tracking and preserves its history.</p>
        <button type="button" onClick={onDelete}>
          Delete Job
        </button>
        <button type="button" onClick={() => setKept(true)}>
          Keep Job
        </button>
      </section>
    );
  }
  if (value.state === "CONFLICT" && kept) {
    return (
      <section aria-label="Work arrangement conflict">
        <p>
          Job kept. It stays out of automatic preparation while the remote-work requirement applies.
        </p>
        <button type="button" disabled={busy} onClick={() => setKept(false)}>
          Review job decision
        </button>
        <button type="button" disabled={busy} onClick={() => void review()}>
          Review Job Requirements
        </button>
        {showRequirements && (
          <>
            <p>{value.message}</p>
            <button
              type="button"
              disabled={busy}
              onClick={() => void decide("OVERRIDE_THIS_APPLICATION")}
            >
              Make an Exception for This Job
            </button>
          </>
        )}
        {error && <p role="alert">{error}</p>}
      </section>
    );
  }
  return (
    <section aria-label="Work arrangement conflict">
      <h4>Doesn’t match your job requirements</h4>
      <p>{value.message}</p>
      <p>Automatic preparation is paused for this application. Your saved work is preserved.</p>
      <button disabled={busy} onClick={() => void decide("SKIP")}>
        Skip This Application
      </button>
      <button disabled={busy} onClick={() => void review()}>
        Review Job Requirements
      </button>
      <button disabled={busy} onClick={() => void decide("OVERRIDE_THIS_APPLICATION")}>
        Make an Exception for This Job
      </button>
      {showRequirements && (
        <section aria-label="Verified job requirements">
          {value.requirements?.length ? (
            <ul>
              {value.requirements.map((text, index) => (
                <li key={index}>{text}</li>
              ))}
            </ul>
          ) : (
            <p>{value.message}</p>
          )}
          <p>
            An exception applies only to this application and these job requirements. It does not
            authorize employer actions.
          </p>
        </section>
      )}
      {error && <p role="alert">{error}</p>}
    </section>
  );
}

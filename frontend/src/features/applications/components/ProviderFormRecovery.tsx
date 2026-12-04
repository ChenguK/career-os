import { useEffect, useRef, useState, type ReactNode } from "react";
import {
  getProviderFormRecovery,
  inspectEmployerForm,
  acknowledgeProviderRecovery,
  reviewProviderFormChanges,
  reconcileProviderUpload,
  type ProviderFormRecoveryView,
} from "../api/applicationsApi";

/** Task content in the existing controller; polling reads CareerOS only. */
export default function ProviderFormRecovery({
  applicationId,
  operationId,
  onChanged,
  children,
}: {
  applicationId: number;
  operationId: string;
  onChanged?: () => Promise<void>;
  children?: ReactNode;
}) {
  const [view, setView] = useState<ProviderFormRecoveryView | null>(null),
    [error, setError] = useState(""),
    [busy, setBusy] = useState(false),
    [localMessage, setLocalMessage] = useState("");
  const sending = useRef(false),
    request = useRef<{ scope: string; key: string } | null>(null);
  useEffect(() => {
    let active = true,
      inFlight = false;
    const load = async () => {
      if (inFlight || sending.current) {
        return;
      }
      inFlight = true;
      try {
        const value = await getProviderFormRecovery(applicationId, operationId);
        if (active) {
          setView(value);
          setError("");
        }
      } catch {
        if (active) {
          setError("CareerOS couldn't confirm the recovery state. Your approved work is saved.");
        }
      } finally {
        inFlight = false;
      }
    };
    void load();
    const timer = window.setInterval(() => void load(), 2000);
    return () => {
      active = false;
      window.clearInterval(timer);
    };
  }, [applicationId, operationId]);
  async function act() {
    if (!view || sending.current) {
      return;
    }
    sending.current = true;
    setBusy(true);
    setError("");
    try {
      let next: ProviderFormRecoveryView;
      if (view.action === "REVIEW_RECOVERY" && view.canAcknowledgeRecovery) {
        next = await acknowledgeProviderRecovery(applicationId, operationId, view);
      } else if (view.action === "REVIEW_CHANGES" && view.canReviewChanges) {
        next = await reviewProviderFormChanges(applicationId, operationId, view);
      } else if (view.canInspect && view.scopeHash) {
        if (request.current?.scope !== view.scopeHash) {
          request.current = { scope: view.scopeHash, key: crypto.randomUUID() };
        }
        next = await inspectEmployerForm(
          applicationId,
          operationId,
          view.scopeHash,
          request.current.key,
        );
      } else {
        await onChanged?.();
        return;
      }
      setView(next);
      await onChanged?.();
      window.opener?.postMessage({ type: "CAREEROS_HUMAN_REVIEW_UPDATED" }, window.location.origin);
    } catch (reason) {
      setError(
        reason instanceof Error
          ? reason.message
          : "CareerOS couldn't confirm this request. Check saved status before another request.",
      );
    } finally {
      sending.current = false;
      setBusy(false);
    }
  }
  async function checkLocal() {
    if (sending.current) {
      return;
    }
    setBusy(true);
    try {
      await reconcileProviderUpload(applicationId, operationId);
      const next = await getProviderFormRecovery(applicationId, operationId);
      setView(next);
      setLocalMessage(
        next.action === view?.action && next.inspectionState === view?.inspectionState
          ? "No new local evidence. Checking saved status does not contact the employer."
          : "Saved status refreshed. This check did not contact the employer.",
      );
      setError("");
    } catch {
      setError("CareerOS couldn't confirm saved status. The previous outcome remains unresolved.");
    } finally {
      setBusy(false);
    }
  }
  const primary =
    view?.action === "INSPECT_EMPLOYER_FORM" && view.canInspect
      ? "Inspect Employer Form"
      : view?.action === "REVIEW_RECOVERY" && view.canAcknowledgeRecovery
        ? "Acknowledge Safe Recovery"
        : view?.action === "REVIEW_CHANGES" && view.canReviewChanges
          ? view.inspectionState === "CHANGES_REQUIRED"
            ? "Review Employer Questions"
            : "Review Updated Application"
          : view?.action === "PREPARATION_REVIEW"
            ? "Review Application"
            : null;
  return (
    <section aria-label="Employer form recovery">
      <p role="status">{view?.message ?? "Checking the saved recovery state…"}</p>
      {primary === "Inspect Employer Form" && (
        <p>
          This contacts the employer's current form. CareerOS will not fill answers, upload files,
          save a draft, or submit. It cannot prove what happened in the earlier attempt.
        </p>
      )}
      {view?.action === "REVIEW_RECOVERY" && (
        <p>
          Acknowledgment closes only the verified earlier attempt locally. Its original permission
          remains closed. Fresh form review and a new approval are required before execution.
        </p>
      )}
      {error && <p role="alert">{error}</p>}
      {children}
      {view?.action === "PREPARATION_REVIEW" ? (
        <div className="needs-you-actions">
          <a
            className="primary-action review-preparation-link"
            href={`/human-review-controller?applicationId=${applicationId}&activity=preparation`}
          >
            Review Application
          </a>
        </div>
      ) : view?.action === "INSPECTING" ? (
        <p role="status">Inspecting employer form…</p>
      ) : (
        primary && (
          <div className="needs-you-actions">
            <button
              className="primary-action"
              type="button"
              disabled={busy}
              onClick={() => void act()}
            >
              {busy ? "Processing…" : primary}
            </button>
          </div>
        )
      )}
      <section aria-label="Recovery actions">
        <p>Saved status checks use CareerOS evidence only.</p>
        <button
          type="button"
          disabled={busy || view?.action === "INSPECTING"}
          onClick={() => void checkLocal()}
        >
          Check Saved Status
        </button>
        {localMessage && <p role="status">{localMessage}</p>}
      </section>
    </section>
  );
}

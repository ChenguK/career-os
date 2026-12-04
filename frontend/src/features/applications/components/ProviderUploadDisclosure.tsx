import { useEffect, useRef, useState, type ReactNode } from "react";
import {
  authorizeProviderUpload,
  getProviderUploadAssessment,
  getProviderUploadOperation,
  reconcileProviderUpload,
  retryProviderUploadStart,
  type ProviderUploadAssessment,
  type ProviderUploadOperation,
} from "../api/applicationsApi";

import ProviderFormRecovery from "./ProviderFormRecovery";

export default function ProviderUploadDisclosure({
  applicationId,
  onChanged,
  children,
}: {
  applicationId: number;
  onClose?: () => void;
  onChanged?: () => Promise<void>;
  children?: ReactNode;
}) {
  const [assessment, setAssessment] = useState<ProviderUploadAssessment | null>(null),
    [operation, setOperation] = useState<ProviderUploadOperation | null>(null);
  const [error, setError] = useState(""),
    [busy, setBusy] = useState(false),
    [retry, setRetry] = useState(0);
  const submitting = useRef(false),
    refreshing = useRef(false);
  useEffect(() => {
    let active = true;
    const refresh = async () => {
      if (refreshing.current || submitting.current) {
        return;
      }
      refreshing.current = true;
      try {
        const [scope, result] = await Promise.all([
          getProviderUploadAssessment(applicationId),
          getProviderUploadOperation(applicationId),
        ]);
        if (active) {
          setAssessment(scope);
          setOperation(result);
          if (result) {
            setError("");
          }
        }
      } catch {
        if (active) {
          setError(
            "CareerOS couldn't confirm upload readiness or the current operation. Check its outcome before trying again.",
          );
        }
      } finally {
        refreshing.current = false;
      }
    };
    const initial = window.setTimeout(() => void refresh(), 0),
      timer = window.setInterval(() => void refresh(), 2000);
    window.addEventListener("focus", refresh);
    return () => {
      active = false;
      window.clearTimeout(initial);
      window.clearInterval(timer);
      window.removeEventListener("focus", refresh);
    };
  }, [applicationId, retry]);
  const processing =
    operation !== null &&
    ["AUTHORIZED", "DISPATCHED", "RUNNING", "UPLOAD_ATTEMPTED"].includes(operation.state);
  const confirmed = operation?.state === "CONFIRMED";
  const canAuthorize =
    assessment?.applicationId === applicationId &&
    assessment.canAuthorize &&
    !!assessment.scopeHash &&
    !operation &&
    !error;
  const canRetry =
    operation?.canRetryStart === true && assessment?.scopeHash === operation.scopeHash && !error;
  const needsReconciliation =
    !!operation && ["FAILED", "INDETERMINATE"].includes(operation.state) && !canRetry;
  const disclosed = operation?.scope ?? assessment;
  async function authorize() {
    if ((!canAuthorize && !canRetry) || !assessment?.scopeHash || submitting.current) {
      return;
    }
    submitting.current = true;
    setBusy(true);
    setError("");
    try {
      const result =
        canRetry && operation
          ? await retryProviderUploadStart(applicationId, operation.id, assessment.scopeHash)
          : await authorizeProviderUpload(applicationId, assessment.scopeHash);
      setOperation(result);
      window.opener?.postMessage({ type: "CAREEROS_HUMAN_REVIEW_UPDATED" }, window.location.origin);
      await onChanged?.();
    } catch (reason) {
      setError(
        `${reason instanceof Error ? reason.message : "CareerOS couldn't confirm your upload request."} Check the recorded operation before trying again; the request may already have been accepted.`,
      );
    } finally {
      submitting.current = false;
      setBusy(false);
    }
  }
  async function check() {
    setError("");
    if (operation) {
      try {
        setOperation(await reconcileProviderUpload(applicationId, operation.id));
        await onChanged?.();
      } catch (reason) {
        setError(
          reason instanceof Error
            ? reason.message
            : "CareerOS could not reconcile the previous operation. Do not upload again.",
        );
      }
    }
    setRetry((value) => value + 1);
  }
  if (
    operation &&
    ["FAILED", "INDETERMINATE", "RECONCILED_NO_APPLICATION_CHANGE"].includes(operation.state) &&
    !canRetry
  ) {
    return (
      <ProviderFormRecovery
        applicationId={applicationId}
        operationId={operation.id}
        onChanged={onChanged}
      >
        {children}
      </ProviderFormRecovery>
    );
  }
  return (
    <section aria-label="Employer document upload">
      {!disclosed && <p role="status">Checking employer upload readiness…</p>}
      {!operation && disclosed && !canAuthorize && <p>Employer upload is not available yet.</p>}
      {needsReconciliation && (
        <p role="alert">
          Do not upload again until this operation is reconciled. Your selected documents remain
          saved.
        </p>
      )}
      {canRetry && (
        <p>
          The worker did not begin execution. You can retry starting the same unchanged operation.
        </p>
      )}
      {disclosed && (
        <details>
          <summary>Review document authorization</summary>
          <p>
            Destination: {disclosed.employer} · {disclosed.provider ?? "Provider not verified"}
          </p>
          <p>Employer application address: {disclosed.destinationUrl}</p>
          <ul>
            {disclosed.documents.map((document) => (
              <li key={document.materialId}>
                {document.materialType === "RESUME" ? "Résumé" : "Cover letter"}:{" "}
                {document.filename} ·{" "}
                {operation
                  ? "Authorized document"
                  : document.verified
                    ? "Ready"
                    : "Needs reconciliation"}
              </li>
            ))}
          </ul>
          <p>
            {operation ? "This authorization covers populating" : "CareerOS will populate"} the
            employer form with your already-approved answers and{" "}
            {operation ? "uploading" : "upload"} these selected documents outside CareerOS. It does
            not authorize submission.
          </p>
          {!operation &&
            disclosed.blockers.map((blocker, index) => (
              <p key={`${blocker.code}-${index}`}>{blocker.message}</p>
            ))}
        </details>
      )}
      {!operation && canAuthorize && (
        <p>
          Use your approved answers and upload these selected documents to {disclosed?.employer}.
          Nothing is submitted by this action.
        </p>
      )}
      {error && <p role="alert">{error}</p>}
      {children}
      <div className="needs-you-actions">
        <button
          className="primary-action"
          type="button"
          disabled={busy || processing}
          onClick={() =>
            void (confirmed
              ? onChanged?.()
              : needsReconciliation || (!canAuthorize && !canRetry)
                ? check()
                : authorize())
          }
        >
          {busy || processing
            ? "Processing…"
            : confirmed
              ? "Review next step"
              : needsReconciliation || (!canAuthorize && !canRetry)
                ? "Check Status"
                : canRetry
                  ? "Retry starting upload"
                  : "Upload Documents & Continue"}
        </button>
      </div>
    </section>
  );
}

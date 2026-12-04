import { useEffect, useRef, useState, type ReactNode } from "react";
import {
  authorizeApplicationExecution,
  getApplicationExecutionReview,
  getApplicationExecutionOperation,
  getProviderUploadOperation,
  reconcileApplicationExecution,
  revokeApplicationExecution,
  resumeApplicationExecution,
  type ProviderUploadOperation,
  type ApplicationExecutionOperation,
  type ApplicationExecutionReview as Review,
} from "../api/applicationsApi";
import ProviderUploadDisclosure from "./ProviderUploadDisclosure";

import ProviderFormRecovery from "./ProviderFormRecovery";

export default function ApplicationExecutionReview({
  applicationId,
  onClose,
  onChanged,
  children,
  unified = false,
}: {
  applicationId: number;
  onClose?: () => void;
  onChanged?: () => Promise<void>;
  children?: ReactNode;
  unified?: boolean;
}) {
  const [review, setReview] = useState<Review | null>(null),
    [operation, setOperation] = useState<ApplicationExecutionOperation | null>(null),
    [legacy, setLegacy] = useState(false),
    [error, setError] = useState(""),
    [busy, setBusy] = useState(false);
  const [uploadOperation, setUploadOperation] = useState<ProviderUploadOperation | null>(null);
  const sending = useRef(false),
    loading = useRef(false);
  useEffect(() => {
    let active = true;
    const load = async () => {
      if (loading.current || sending.current) {
        return;
      }
      loading.current = true;
      try {
        const [current, execution, upload] = await Promise.all([
          getApplicationExecutionReview(applicationId),
          getApplicationExecutionOperation(applicationId),
          getProviderUploadOperation(applicationId),
        ]);
        if (active) {
          setReview(current);
          setOperation(execution);
          setLegacy(
            !execution &&
              !!upload &&
              (upload.state !== "RECONCILED_NO_APPLICATION_CHANGE" || !current.canAuthorize),
          );
          setUploadOperation(upload);
          if (execution) {
            setError("");
          }
        }
      } catch {
        if (active) {
          setError(
            "CareerOS couldn't confirm the current execution state. Check its status before trying again.",
          );
        }
      } finally {
        loading.current = false;
      }
    };
    const initial = window.setTimeout(() => void load(), 0),
      timer = window.setInterval(() => void load(), 2000);
    window.addEventListener("focus", load);
    return () => {
      active = false;
      window.clearTimeout(initial);
      window.clearInterval(timer);
      window.removeEventListener("focus", load);
    };
  }, [applicationId]);
  const working =
    !!operation &&
    !operation.canResume &&
    [
      "AUTHORIZED",
      "PREPARING",
      "FORM_INSPECTED",
      "RESTORING_ANSWERS",
      "UPLOADING_DOCUMENTS",
      "UPLOADS_VERIFIED",
      "FINAL_FORM_VALIDATED",
      "SUBMISSION_INITIATED",
    ].includes(operation.state);
  const canSubmit =
    review?.applicationId === applicationId &&
    review.canAuthorize &&
    !!review.scopeHash &&
    !operation &&
    !error &&
    !busy;
  async function submit() {
    if (!canSubmit || !review?.scopeHash || sending.current) {
      return;
    }
    sending.current = true;
    setBusy(true);
    setError("");
    try {
      setOperation(await authorizeApplicationExecution(applicationId, review.scopeHash));
      window.opener?.postMessage({ type: "CAREEROS_HUMAN_REVIEW_UPDATED" }, window.location.origin);
      await onChanged?.();
    } catch (reason) {
      setError(
        `${reason instanceof Error ? reason.message : "The authorization response was lost."} The request may already have been recorded. Check status before trying again.`,
      );
    } finally {
      sending.current = false;
      setBusy(false);
    }
  }
  async function check() {
    setBusy(true);
    try {
      const current = operation
        ? await reconcileApplicationExecution(applicationId, operation.id)
        : await getApplicationExecutionOperation(applicationId);
      setOperation(current);
      setReview(await getApplicationExecutionReview(applicationId));
      setError("");
      await onChanged?.();
    } catch (reason) {
      setError(
        reason instanceof Error
          ? reason.message
          : "CareerOS could not confirm the previous outcome. Do not submit again.",
      );
    } finally {
      setBusy(false);
    }
  }
  async function resume() {
    if (!operation?.canResume || sending.current) {
      return;
    }
    sending.current = true;
    setBusy(true);
    try {
      setOperation(await resumeApplicationExecution(applicationId, operation.id));
      await onChanged?.();
    } catch (reason) {
      setError(
        reason instanceof Error
          ? reason.message
          : "The previous execution could not safely resume.",
      );
    } finally {
      sending.current = false;
      setBusy(false);
    }
  }
  async function revoke() {
    if (!operation) {
      return;
    }
    setBusy(true);
    try {
      setOperation(await revokeApplicationExecution(applicationId, operation.id));
      await onChanged?.();
    } catch (reason) {
      setError(
        reason instanceof Error
          ? reason.message
          : "CareerOS could not confirm revocation. Check status.",
      );
    } finally {
      setBusy(false);
    }
  }
  if (legacy && !unified) {
    return (
      <ProviderUploadDisclosure
        applicationId={applicationId}
        onClose={onClose}
        onChanged={onChanged}
      >
        {children}
      </ProviderUploadDisclosure>
    );
  }
  if (
    operation &&
    uploadOperation &&
    ["FAILED", "INDETERMINATE", "RECONCILED_NO_APPLICATION_CHANGE"].includes(
      uploadOperation.state,
    ) &&
    !operation.canResume
  ) {
    return (
      <ProviderFormRecovery
        applicationId={applicationId}
        operationId={uploadOperation.id}
        onChanged={onChanged}
      >
        {children}
      </ProviderFormRecovery>
    );
  }
  const disclosed = operation?.review ?? review;
  return (
    <section aria-label="Application execution review">
      {!disclosed ? (
        <p role="status">Checking the approved application…</p>
      ) : (
        <>
          {!operation &&
            disclosed.blockers.map((b, i) => (
              <p key={i} role="alert">
                {b}
              </p>
            ))}
          {(!operation || operation.canResume) && (
            <p>
              CareerOS will restore your approved answers, upload the exact selected documents,
              submit once, and verify {disclosed.employer}'s response. New information or material
              changes require your review.
            </p>
          )}
          <p>
            <strong>
              {disclosed.employer} · {disclosed.role}
            </strong>
          </p>
          <ul>
            {disclosed.documents.map((d) => (
              <li key={d.materialId}>
                {d.materialType === "RESUME" ? "Résumé" : "Cover letter"}: {d.filename}
              </li>
            ))}
          </ul>
          <p>
            {disclosed.answers.filter((a) => !a.externalId.startsWith("survey:")).length} approved
            application answers and{" "}
            {disclosed.answers.filter((a) => a.externalId.startsWith("survey:")).length} approved
            survey answers.
          </p>
          <details>
            <summary>Review approved application details</summary>
            <p>Official application destination: {disclosed.destinationUrl}</p>
            <ul>
              {disclosed.documents.map((d) => (
                <li key={d.materialId}>
                  {d.materialType === "RESUME" ? "Résumé" : "Cover letter"}: {d.filename} ·{" "}
                  {d.verified ? "Ready" : "Needs review"}
                </li>
              ))}
            </ul>
            <p>Approved required answers: {disclosed.answers.filter((a) => a.required).length}.</p>
            {disclosed.answers.map((a) => (
              <div key={a.externalId}>
                <strong>
                  {a.label}
                  {a.required ? " (required)" : ""}
                </strong>
                <p>{displayAnswer(a.approvedValue)}</p>
              </div>
            ))}
          </details>
        </>
      )}
      {operation && <p role="status">{operation.message}</p>}
      {operation &&
        ["INDETERMINATE", "FAILED", "CHANGES_REQUIRED", "REVOKED"].includes(operation.state) && (
          <p role="alert">
            {operation.state === "CHANGES_REQUIRED"
              ? "Review the changed information before fresh authorization."
              : "Check the previous outcome before another execution. Do not submit again."}
          </p>
        )}
      {error && <p role="alert">{error}</p>}
      {children}
      <div className="needs-you-actions">
        {operation?.state === "CONFIRMED" ? (
          <p>Your submission is verified. Return to CareerOS to view it.</p>
        ) : operation?.state === "CHANGES_REQUIRED" ? (
          <p>Return to CareerOS to review the changes.</p>
        ) : (
          <button
            type="button"
            className="primary-action"
            disabled={busy || working || (!operation && !canSubmit && !error)}
            onClick={() =>
              void (operation?.canResume ? resume() : operation || error ? check() : submit())
            }
          >
            {busy || working
              ? "Processing…"
              : operation?.canResume
                ? "Resume Safely"
                : operation || error
                  ? "Check Status"
                  : "Authorize & Submit"}
          </button>
        )}
      </div>
      {operation?.canRevoke && (
        <section aria-label="Execution options">
          <h4>Execution options</h4>
          <p>
            Closing the controller does not revoke permission. Cancellation stops future actions
            before submission begins; it cannot undo a submission.
          </p>
          <button type="button" disabled={busy} onClick={() => void revoke()}>
            Cancel future execution
          </button>
        </section>
      )}
    </section>
  );
}
function displayAnswer(value: string) {
  try {
    const parsed = JSON.parse(value);
    if (parsed && typeof parsed === "object") {
      return String(parsed.value ?? value);
    }
  } catch {
    /* Plain approved text. */
  }
  return value;
}

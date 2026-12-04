import { useEffect, useRef, useState } from "react";
import {
  addHistoricalEvidence,
  evidenceDownload,
  getHistoricalRecovery,
  type HistoricalRecovery,
} from "../api/historicalReconciliationApi";
import ProviderFormRecovery from "./ProviderFormRecovery";
import WorkflowActions from "../../../shared/components/WorkflowActions";

export default function HistoricalRecoveryEvidence(props: {
  applicationId: number;
  operationId: string;
}) {
  return <RecoveryEvidence key={`${props.applicationId}:${props.operationId}`} {...props} />;
}
function RecoveryEvidence({
  applicationId,
  operationId,
}: {
  applicationId: number;
  operationId: string;
}) {
  const [view, setView] = useState<HistoricalRecovery | null>(null),
    [path, setPath] = useState<"evidence" | "inquiry" | null>(null),
    [error, setError] = useState(""),
    [status, setStatus] = useState(""),
    [busy, setBusy] = useState(false),
    [source, setSource] = useState("EMPLOYER_EMAIL"),
    [description, setDescription] = useState(""),
    [reference, setReference] = useState(""),
    [date, setDate] = useState(""),
    [file, setFile] = useState<File>();
  const heading = useRef<HTMLHeadingElement>(null),
    sending = useRef(false),
    picker = useRef<HTMLInputElement>(null);
  useEffect(() => {
    let active = true;
    void getHistoricalRecovery(applicationId, operationId)
      .then((v) => {
        if (active) {
          setView(v);
        }
      })
      .catch(() => {
        if (active) {
          setError("Recovery information could not be loaded. Return and reopen to retry.");
        }
      });
    heading.current?.focus();
    return () => {
      active = false;
    };
  }, [applicationId, operationId]);
  async function save() {
    if (sending.current) {
      return;
    }
    sending.current = true;
    setBusy(true);
    setError("");
    setStatus("");
    try {
      if (file && file.size > 5 * 1024 * 1024) {
        throw new Error("Evidence files must be 5 MB or smaller.");
      }
      setView(
        await addHistoricalEvidence(
          applicationId,
          operationId,
          {
            source,
            description,
            sourceReference: reference || undefined,
            evidenceDate: date ? new Date(date).toISOString() : undefined,
          },
          file,
        ),
      );
      setStatus("Evidence saved locally. It has not been independently verified.");
      setPath(null);
      setDescription("");
      setReference("");
      setDate("");
      setFile(undefined);
      if (picker.current) {
        picker.current.value = "";
      }
    } catch (e) {
      setError(e instanceof Error ? e.message : "Evidence could not be saved. Retry safely.");
    } finally {
      sending.current = false;
      setBusy(false);
    }
  }
  return (
    <section aria-label="Historical recovery evidence">
      <h3 ref={heading} tabIndex={-1}>
        Verify the earlier application
      </h3>
      {view?.reviewStatus === "COMPLETE" ? (
        <p>Your information has been reviewed. Follow the next step below before continuing.</p>
      ) : (
        <p>
          CareerOS couldn't verify what happened during an earlier interaction with this employer.
          Your answers and documents are saved. Before continuing, we need confirmation of whether
          an application or draft already exists.
        </p>
      )}
      {error && <p role="alert">{error}</p>}
      {status && <p role="status">{status}</p>}
      {view && (
        <>
          <WorkflowActions>
            <button
              type="button"
              aria-pressed={path === "evidence"}
              disabled={busy}
              onClick={() => setPath("evidence")}
            >
              I have confirmation or status information
            </button>
            <button
              type="button"
              aria-pressed={path === "inquiry"}
              disabled={busy}
              onClick={() => setPath("inquiry")}
            >
              I need to check with the employer
            </button>
          </WorkflowActions>
          {path === "evidence" && (
            <form
              onSubmit={(event) => {
                event.preventDefault();
                void save();
              }}
            >
              <label>
                Evidence type
                <select value={source} onChange={(e) => setSource(e.target.value)}>
                  <option value="EMPLOYER_EMAIL">Employer confirmation email</option>
                  <option value="RECEIPT">Application receipt</option>
                  <option value="PORTAL_STATUS">Applicant portal status</option>
                  <option value="EMPLOYER_SUPPORT">Employer support response</option>
                  <option value="SCREENSHOT">Status screenshot</option>
                  <option value="APPLICANT_OBSERVATION">My observation or recollection</option>
                  <option value="OTHER">Other record</option>
                </select>
              </label>
              <label>
                Description{file ? " (optional)" : ""}
                <textarea
                  required={!file}
                  maxLength={6000}
                  value={description}
                  onChange={(e) => setDescription(e.target.value)}
                  placeholder="Describe the confirmation or status information. Include only necessary personal information."
                />
              </label>
              <label>
                Evidence file (optional, PDF / PNG / JPEG, maximum 5 MB)
                <input
                  ref={picker}
                  type="file"
                  accept="application/pdf,image/png,image/jpeg"
                  onChange={(e) => setFile(e.target.files?.[0])}
                />
              </label>
              {file && (
                <p>
                  Selected evidence: {file.name}{" "}
                  <button
                    type="button"
                    onClick={() => {
                      setFile(undefined);
                      if (picker.current) {
                        picker.current.value = "";
                      }
                    }}
                  >
                    Remove evidence file
                  </button>
                </p>
              )}
              <label>
                Source or receipt reference (optional)
                <input
                  maxLength={1000}
                  value={reference}
                  onChange={(e) => setReference(e.target.value)}
                />
              </label>
              <label>
                Evidence date (optional)
                <input
                  type="datetime-local"
                  value={date}
                  onChange={(e) => setDate(e.target.value)}
                />
              </label>
              <p>
                Provide a file or description. Evidence stays in CareerOS and is not sent to the
                employer. Saving it does not authorize application actions.
              </p>
              <WorkflowActions>
                <button type="submit" disabled={busy}>
                  {busy ? "Saving…" : "Save Evidence for Review"}
                </button>
              </WorkflowActions>
            </form>
          )}
          {path === "inquiry" && (
            <>
              <p>
                Ask the employer to confirm whether an application or draft exists. Save their
                response here when you receive it. CareerOS cannot continue safely without
                trustworthy confirmation and independent review.
              </p>
              <label>
                Employer inquiry you can copy
                <textarea readOnly value={view.inquiry} />
              </label>
              <button
                type="button"
                onClick={() => {
                  void navigator.clipboard
                    .writeText(view.inquiry)
                    .then(() => setStatus("Inquiry copied. CareerOS has not sent it."))
                    .catch(() =>
                      setError("Copy was unavailable. Select and copy the inquiry text manually."),
                    );
                }}
              >
                Copy Employer Inquiry
              </button>
            </>
          )}
          {(view.evidence.length > 0 || view.reviewStatus === "COMPLETE") && (
            <>
              <p>
                <strong>
                  {view.reviewStatus === "PENDING"
                    ? "Review pending"
                    : view.reviewStatus === "UNAVAILABLE"
                      ? "Review unavailable"
                      : "Review complete"}
                </strong>
              </p>
              <p>{view.reviewMessage}</p>
            </>
          )}
          {view.currentFormReviewAvailable && (
            <ProviderFormRecovery applicationId={applicationId} operationId={operationId} />
          )}
          {view.evidence.length > 0 && (
            <details>
              <summary>Saved information ({view.evidence.length})</summary>
              <ul>
                {view.evidence.map((event) => (
                  <li key={event.id}>
                    <p>{event.description}</p>
                    {event.attachment && (
                      <a href={evidenceDownload(applicationId, operationId, event.id)} download>
                        Download evidence attachment
                      </a>
                    )}
                  </li>
                ))}
              </ul>
            </details>
          )}
        </>
      )}
    </section>
  );
}

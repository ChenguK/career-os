import JobIntakePanel, { type IntakeStatus } from "./JobIntakePanel";
import { useState } from "react";
import { apiRequest } from "../../../shared/api/apiClient";
import type { JobOpportunity } from "../../jobs/types/job";
export interface UrlIntakeResult {
  diagnostic?: { challengeFrameCount?: number };
  preview?: Record<string, string>;
  state: string;
  message: string;
  job: JobOpportunity | null;
  applicationId: number | null;
  provider: string | null;
  postingUrl: string | null;
  sourceUrl: string | null;
  observedAt: string | null;
  missing: string[];
  eligibility: {
    blocked: boolean;
    message: string | null;
    state: string;
    requirements: string[];
  } | null;
}
export default function AddJobByUrl({
  onSaved,
  onOpen,
}: {
  onSaved: () => Promise<void>;
  onOpen: (jobId: number) => Promise<void>;
}) {
  const [intakeId, setIntakeId] = useState<string | null>(null);
  const [open, setOpen] = useState(false),
    [url, setUrl] = useState(""),
    [busy, setBusy] = useState(false),
    [result, setResult] = useState<UrlIntakeResult | null>(null),
    [error, setError] = useState("");
  async function add(event: React.FormEvent) {
    event.preventDefault();
    setBusy(true);
    setError("");
    setResult(null);
    setIntakeId(null);
    try {
      const value = await apiRequest<UrlIntakeResult | IntakeStatus>("/api/jobs/url-intake", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ url }),
      });
      if ("sessionId" in value) {
        setIntakeId(value.sessionId);
      } else {
        setResult(value);
        if (value.job) {
          await onSaved();
        }
      }
    } catch (e) {
      setError(e instanceof Error ? e.message : "Job discovery is unavailable. Retry your link.");
    } finally {
      setBusy(false);
    }
  }
  return (
    <>
      <button type="button" onClick={() => setOpen(true)}>
        Add Job by URL
      </button>
      {open && (
        <section aria-labelledby="url-intake-title">
          <h2 id="url-intake-title">Add Job by URL</h2>
          <p>
            Paste a public job link. CareerOS will read the posting and save it to your tracker.
            This does not start or authorize an application.
          </p>
          <form onSubmit={add}>
            <label htmlFor="job-intake-url">Job posting or application URL</label>
            <input
              id="job-intake-url"
              type="url"
              required
              maxLength={1000}
              value={url}
              onChange={(e) => {
                setUrl(e.target.value);
                setResult(null);
              }}
              disabled={busy}
            />
            <button disabled={busy || result?.state === "POSTING_UNAVAILABLE"} type="submit">
              {busy
                ? "Discovering job…"
                : result?.state === "POSTING_UNAVAILABLE"
                  ? "Posting unavailable"
                  : result && !result.job
                    ? "Retry Discovery"
                    : "Add Job"}
            </button>
          </form>
          {busy && <p role="status">Reading the public posting and checking its identity…</p>}
          {error && <p role="alert">{error}</p>}
          {intakeId && <JobIntakePanel key={intakeId} id={intakeId} onSaved={onSaved} />}
          {result && (
            <div aria-live="polite">
              <p role="status">{result.message}</p>
              {!result.job && (
                <>
                  {result.missing.length > 0 && <p>Needs review: {result.missing.join(", ")}</p>}
                  <a href="/jobs">Add Details Manually</a>
                </>
              )}
              {result.job && (
                <>
                  <h3>
                    {result.job.companyName ?? "Employer name unverified"} —{" "}
                    {result.job.positionTitle}
                  </h3>
                  <p>
                    {result.job.remoteType === "UNKNOWN"
                      ? "Work arrangement unspecified"
                      : result.job.remoteType}{" "}
                    · {result.job.location ?? "Location not published"} · {result.provider}
                  </p>
                  <p>
                    {result.job.salaryMin !== null || result.job.salaryMax !== null
                      ? `${result.job.salaryCurrency} ${result.job.salaryMin ?? "Unspecified"}–${result.job.salaryMax ?? "Unspecified"} ${result.job.salaryNotes ?? ""}`
                      : "Compensation not published"}
                  </p>
                  {result.eligibility?.message && <p>{result.eligibility.message}</p>}
                  <p>
                    {result.eligibility?.blocked
                      ? "This job conflicts with a saved requirement."
                      : "No additional hard blocker established. Geographic and work-authorization requirements still need verification where unspecified."}
                  </p>
                  {result.missing.length > 0 && (
                    <ul>
                      {result.missing.map((m) => (
                        <li key={m}>{m}</li>
                      ))}
                    </ul>
                  )}
                  <p>
                    Source:{" "}
                    <a
                      href={result.sourceUrl ?? result.postingUrl ?? undefined}
                      target="_blank"
                      rel="noreferrer"
                    >
                      Observed job posting
                    </a>
                    {result.observedAt
                      ? ` · Observed ${new Date(result.observedAt).toLocaleString()}`
                      : ""}
                  </p>
                  <details>
                    <summary>Job description and qualifications</summary>
                    <p style={{ whiteSpace: "pre-wrap" }}>{result.job.jobDescription}</p>
                  </details>
                  <button
                    type="button"
                    onClick={() =>
                      void onOpen(result.job!.id).catch((e) =>
                        setError(e instanceof Error ? e.message : "The saved job could not open."),
                      )
                    }
                  >
                    Open Job
                  </button>
                </>
              )}
            </div>
          )}
          <button type="button" disabled={busy} onClick={() => setOpen(false)}>
            Close
          </button>
        </section>
      )}
    </>
  );
}

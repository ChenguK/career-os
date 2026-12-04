import { useEffect, useRef, useState } from "react";
import { apiRequest } from "../../../shared/api/apiClient";
import JobForm from "../../jobs/components/JobForm";
import { emptyJobInput } from "../../jobs/types/jobFormDefaults";
import type { JobOpportunityInput } from "../../jobs/types/job";
import { presentIntakeActivity } from "./needsYouPresentation";
import type { UrlIntakeResult } from "./AddJobByUrl";
export interface IntakeStatus {
  sessionId: string;
  state: string;
  url: string;
  active: boolean;
  command: string;
  commandVersion: number;
  controllerPresent: boolean;
  launchClaimed: boolean;
  message?: string;
  result: UrlIntakeResult | null;
}
/** One intake activity, rendered in the tracker or the existing companion controller. */
export default function JobIntakePanel({
  id,
  companion = false,
  onSaved,
}: {
  id: string;
  companion?: boolean;
  onSaved?: () => Promise<void>;
}) {
  const [session, setSession] = useState<IntakeStatus | null>(null),
    [error, setError] = useState(""),
    [notice, setNotice] = useState("");
  const saved = useRef(false);
  const path = `/api/jobs/url-intake/sessions/${id}`;
  useEffect(() => {
    let live = true,
      pending = false;
    const load = async () => {
      if (pending) {
        return;
      }
      pending = true;
      try {
        const next = await apiRequest<IntakeStatus>(path);
        if (companion && next.active) {
          await apiRequest(`${path}/presence`, { method: "POST" });
        }
        if (live) {
          setSession(next);
          setError("");
          if (next.result?.job && !saved.current) {
            saved.current = true;
            await onSaved?.();
          }
        }
      } catch (e) {
        if (live) {
          setError(
            e instanceof Error
              ? e.message
              : "CareerOS could not check this intake. Your entered information is preserved.",
          );
        }
      } finally {
        pending = false;
      }
    };
    void load();
    const timer = setInterval(() => void load(), 1000);
    return () => {
      live = false;
      clearInterval(timer);
    };
  }, [path, companion, onSaved]);
  async function command(value: string) {
    try {
      setSession(await apiRequest<IntakeStatus>(`${path}/commands/${value}`, { method: "POST" }));
      setNotice(
        value === "hand-back"
          ? "CareerOS is checking the same browser."
          : value === "cancel"
            ? "Saved for later. Nothing was authorized."
            : "Return to the employer browser.",
      );
    } catch (e) {
      setError(e instanceof Error ? e.message : "CareerOS could not confirm this command.");
    }
  }
  const result = session?.result;
  const access = result?.state === "PAGE_INACCESSIBLE";
  const possible = result?.state === "POSSIBLE_VERIFICATION";
  const verification = result?.state === "VERIFICATION_REQUIRED" || possible,
    signIn = result?.state === "SIGN_IN_REQUIRED";
  const ready =
    session?.active &&
    session.launchClaimed &&
    session.state === "WAITING_FOR_HUMAN" &&
    session.command === "NONE";
  return (
    <section aria-label="Job URL intake">
      <h2>
        {access
          ? "Review website access"
          : possible
            ? "Check employer verification"
            : verification
              ? "Complete employer verification"
              : signIn
                ? "Sign in to read the posting"
                : "Job intake"}
      </h2>
      <p role="status">
        {result?.job
          ? "Job saved to your tracker."
          : ((session?.state === "FAILED" || session?.state === "CANCELLED"
              ? session.message
              : result?.message) ??
            session?.message ??
            "Reading the public posting…")}
      </p>
      {possible && result?.diagnostic?.challengeFrameCount === 0 && (
        <p>
          CareerOS sees a verification message but has not detected a CAPTCHA widget. If no control
          appears, save for later or use the official employer posting. Verification has not been
          completed.
        </p>
      )}
      {session?.active && (verification || signIn || access) && (
        <>
          <p>
            {access
              ? "The website returned an access restriction. Inspect it yourself in the controlled browser. CareerOS has not identified a CAPTCHA or sign-in requirement."
              : signIn
                ? "Sign in yourself in the controlled browser."
                : possible
                  ? "Check whether the controlled browser needs verification. CareerOS has not assumed a CAPTCHA is present."
                  : "Complete the CAPTCHA or verification yourself in the controlled browser."}{" "}
            CareerOS will only read job information. It will not fill an application, upload
            documents or submit.
          </p>
          {companion ? (
            <>
              <p>
                {ready
                  ? "Complete the requested step, then continue with CareerOS."
                  : "Keep this controller open while the employer browser connects."}
              </p>
              <button type="button" disabled={!ready} onClick={() => void command("focus")}>
                Return to employer browser
              </button>
              <button type="button" disabled={!ready} onClick={() => void command("hand-back")}>
                Continue with CareerOS
              </button>
            </>
          ) : (
            <button
              type="button"
              onClick={() => {
                const controller = presentIntakeActivity(id);
                if (!controller) {
                  setError(
                    "Allow the CareerOS companion window, then try opening it again. The employer browser has not been launched.",
                  );
                } else {
                  setNotice("Waiting for the companion controller to connect…");
                }
              }}
            >
              {access ? "Open browser to review access" : "Open browser to complete verification"}
            </button>
          )}
          <button type="button" onClick={() => void command("cancel")}>
            Save for Later
          </button>
        </>
      )}
      {!session?.active && !result?.job && session && (
        <>
          <p>
            The inspection browser is no longer active. You can review the captured details below or
            start a new intake from CareerOS.
          </p>
          {!result?.preview || !Object.keys(result.preview).length ? (
            <a href="/applications" target="careeros-main">
              Return to job intake
            </a>
          ) : null}
        </>
      )}
      {result?.preview &&
        Object.keys(result.preview).length > 0 &&
        !result.job &&
        !session?.active && (
          <IntakeReview
            key={result.observedAt ?? id}
            id={id}
            result={result}
            source={session?.url ?? ""}
            onSaved={async (next) => {
              setSession(next);
              saved.current = true;
              await onSaved?.();
            }}
          />
        )}
      {result?.job && (
        <p>
          {result.job.companyName} — {result.job.positionTitle}
        </p>
      )}
      {notice && session?.active && <p role="status">{notice}</p>}
      {error && <p role="alert">{error}</p>}
    </section>
  );
}
function IntakeReview({
  id,
  result,
  source,
  onSaved,
}: {
  id: string;
  result: UrlIntakeResult;
  source: string;
  onSaved: (value: IntakeStatus) => Promise<void>;
}) {
  const p = result.preview ?? {};
  const [company, setCompany] = useState(p.Employer ?? "");
  const initial: JobOpportunityInput = {
    ...emptyJobInput,
    positionTitle: p["Job title"] ?? "",
    location: p.Location ?? "",
    jobDescription: p.Description ?? "",
    applicationUrl: result.postingUrl ?? source,
    source: "Applicant-reviewed URL intake",
  };
  return (
    <>
      <p>
        Review the captured details and correct anything missing or uncertain. Your corrections will
        be recorded as applicant-provided information.
      </p>
      {result.missing.length > 0 && <p>Needs review: {result.missing.join(", ")}</p>}
      <JobForm
        heading="Review Job Details"
        submitLabel="Approve and Save Job"
        compact
        companies={[]}
        initialValues={initial}
        companyName={company}
        onCompanyNameChange={setCompany}
        onSubmit={async (input) => {
          const next = await apiRequest<IntakeStatus>(
            `/api/jobs/url-intake/sessions/${id}/approve`,
            {
              method: "POST",
              headers: { "Content-Type": "application/json" },
              body: JSON.stringify({ companyName: company, input, approved: true }),
            },
          );
          if (!next.result?.job) {
            throw new Error(next.result?.message ?? "The job could not be saved.");
          }
          await onSaved(next);
          return next.result.job;
        }}
      />
    </>
  );
}

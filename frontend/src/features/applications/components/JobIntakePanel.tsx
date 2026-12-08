import { useEffect, useRef, useState } from "react";
import { apiRequest } from "../../../shared/api/apiClient";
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
  onFallback,
  onCaptured,
  collectionOnly = false,
  observedStatus,
}: {
  id: string;
  companion?: boolean;
  onSaved?: () => Promise<void>;
  onFallback?: () => void;
  onCaptured?: (result: UrlIntakeResult) => void;
  collectionOnly?: boolean;
  observedStatus?: IntakeStatus | null;
}) {
  const [localSession, setSession] = useState<IntakeStatus | null>(null),
    [error, setError] = useState(""),
    [notice, setNotice] = useState("");
  const saved = useRef(false);
  const captured = useRef("");
  const path = `/api/jobs/url-intake/sessions/${id}`;
  const session = observedStatus ?? localSession;
  useEffect(() => {
    // The drawer owns observation while embedded; the standalone companion owns its own polling/presence.
    if (observedStatus !== undefined) {
      return;
    }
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
          const signature = JSON.stringify(next.result?.preview);
          if (next.result && signature && signature !== captured.current) {
            captured.current = signature;
            onCaptured?.(next.result);
          }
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
  }, [path, companion, onSaved, onCaptured, observedStatus]);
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
  const deferred = collectionOnly || result?.diagnostic?.localSaveDeferred;
  const capturedDetails =
    result?.state === "REVIEW_REQUIRED" ||
    (result?.state === "INFORMATION_INCOMPLETE" &&
      result.preview &&
      Object.keys(result.preview).length > 0);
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
    <section aria-label="Application URL intake">
      <h2>
        {access
          ? "Review website access"
          : possible
            ? "Check employer verification"
            : verification
              ? "Complete employer verification"
              : signIn
                ? "Sign in to read the posting"
                : "Application intake"}
      </h2>
      <p role="status">
        {result?.job
          ? "Application saved to Tracker."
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
      {deferred && capturedDetails && (
        <p>
          Application details captured.{" "}
          <a
            href={`/applications?addApplication=url&intakeId=${encodeURIComponent(id)}`}
            target="careeros-main"
          >
            Return to Add Application
          </a>
        </p>
      )}
      {deferred &&
        !result?.job &&
        (verification ||
          signIn ||
          access ||
          (session && !session.active && !capturedDetails) ||
          session?.state === "FAILED" ||
          session?.state === "CANCELLED") && (
          <section>
            <h3>We couldn't read this page.</h3>
            <p>You can paste the job description instead. Your original link is saved.</p>
            {onFallback ? (
              <button type="button" onClick={onFallback}>
                Paste Details
              </button>
            ) : (
              <a
                href={`/applications?addApplication=url&method=details&intakeId=${encodeURIComponent(id)}`}
                target="careeros-main"
              >
                Paste Details
              </a>
            )}
          </section>
        )}
      {!deferred && !session?.active && !result?.job && session && (
        <p>
          Saved intake details remain available.{" "}
          <a
            href={`/applications?addApplication=url&intakeId=${encodeURIComponent(id)}`}
            target="careeros-main"
          >
            Return to Add Application
          </a>
        </p>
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

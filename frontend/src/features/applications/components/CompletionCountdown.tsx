import { useCallback, useEffect, useRef, useState } from "react";
import { claimNextNeedsYou, getNeedsYouCompletionQueue } from "../api/applicationsApi";
import type { ApplicationTrackerRow } from "../types/applicationTracker";

/** A completion receipt navigates existing tasks; it grants no employer permission. */
export default function CompletionCountdown({
  onClose,
  onNext,
  message = "Your assistance was saved. CareerOS can continue this application.",
}: {
  onClose: () => void;
  onNext?: (task: { applicationId: number; taskId: number }) => void;
  message?: string;
}) {
  const [initialDeadline] = useState(() => Date.now() + 10000);
  const deadline = useRef(initialDeadline),
    done = useRef(false),
    pending = useRef(false);
  const [remaining, setRemaining] = useState(10),
    [next, setNext] = useState<ApplicationTrackerRow | null>(null),
    [error, setError] = useState(""),
    [busy, setBusy] = useState(false),
    [closeBlocked, setCloseBlocked] = useState(false);
  const heading = useRef<HTMLHeadingElement>(null);
  useEffect(() => {
    heading.current?.focus();
  }, []);
  const close = useRef(onClose);
  useEffect(() => {
    close.current = onClose;
  }, [onClose]);
  const refresh = useCallback(async () => {
    const rows = await getNeedsYouCompletionQueue();
    setNext(rows[0] ?? null);
  }, []);
  useEffect(() => {
    let live = true;
    void getNeedsYouCompletionQueue()
      .then((rows) => {
        if (live) {
          setNext(rows[0] ?? null);
        }
      })
      .catch(() => {
        if (live) {
          setError("CareerOS couldn't check the next task. Your completed work is saved.");
        }
      });
    return () => {
      live = false;
    };
  }, []);
  useEffect(() => {
    let fallback: number | undefined;
    const tick = () => {
      if (pending.current || done.current) {
        return;
      }
      const seconds = Math.max(0, Math.ceil((deadline.current - Date.now()) / 1000));
      setRemaining(seconds);
      if (seconds === 0) {
        done.current = true;
        close.current();
        fallback = window.setTimeout(() => {
          if (!window.closed) {
            setCloseBlocked(true);
          }
        }, 250);
      }
    };
    const timer = window.setInterval(tick, 200);
    window.addEventListener("focus", tick);
    document.addEventListener("visibilitychange", tick);
    return () => {
      clearInterval(timer);
      clearTimeout(fallback);
      window.removeEventListener("focus", tick);
      document.removeEventListener("visibilitychange", tick);
    };
  }, []);
  async function selectNext() {
    if (!next?.applicationId || pending.current || done.current) {
      return;
    }
    if (Date.now() >= deadline.current) {
      done.current = true;
      close.current();
      return;
    }
    pending.current = true;
    setBusy(true);
    try {
      const claim = await claimNextNeedsYou(next.applicationId);
      done.current = true;
      if (onNext) {
        onNext(claim);
      } else {
        const url = `/human-review-controller?applicationId=${claim.applicationId}&taskId=${claim.taskId}`;
        if (window.location.pathname === "/human-review-controller") {
          window.location.replace(url);
        } else {
          window.open(url, "careeros-human-review", "popup,width=420,height=680")?.focus();
        }
      }
    } catch {
      setError("That task is no longer available. CareerOS is checking the queue again.");
      setNext(null);
      await refresh().catch(() => undefined);
      deadline.current = Date.now() + 10000;
      setRemaining(10);
      pending.current = false;
      setBusy(false);
    }
  }
  return (
    <section aria-label="Needs You activity complete">
      <h2 ref={heading} tabIndex={-1}>
        Activity complete
      </h2>
      <p role="status">{message}</p>
      {next && (
        <details open>
          <summary>Next application needs your help.</summary>
          <h3>{next.companyName}</h3>
          <p>{next.positionTitle}</p>
          <p>
            {next.nextBoundary?.compactStatus ??
              next.humanReviewDetail ??
              "Review the next application step"}
          </p>
          <button className="primary-action" disabled={busy} onClick={() => void selectNext()}>
            {busy ? "Checking the next task…" : "Go to Next Needs You"}
          </button>
        </details>
      )}
      {error && <p role="alert">{error}</p>}
      <p aria-live="polite">
        {busy
          ? "Checking the next task. This controller will stay open."
          : closeBlocked
            ? "Your browser couldn't close this controller automatically. You can close this window; your completed work is saved."
            : `This controller will close in ${remaining} seconds.`}
      </p>
    </section>
  );
}

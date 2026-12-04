import type { WritingStatus } from "./applicantClarificationApi";
import "./WritingProgress.css";
export default function WritingProgress({
  operation,
  now,
  problem,
}: {
  operation: WritingStatus;
  now: number;
  problem?: string;
}) {
  const waiting = operation.state === "WAITING";
  const deadline =
    operation.retryAt && Date.parse(operation.retryAt) > now ? operation.retryAt : null;
  const label = waiting
    ? "Waiting for AI availability"
    : operation.state === "PAUSED"
      ? "Writing paused"
      : operation.state === "COMPLETED"
        ? operation.result?.writingState === "UNCHANGED"
          ? "AI draft unchanged"
          : "Ready for review"
        : operation.state === "REJECTED"
          ? "AI wording was not accepted"
          : operation.state === "FAILED"
            ? "Writing unavailable"
            : operation.stage === "FIRST_CRITIC" || operation.stage === "REVISION_CRITIC"
              ? "Checking"
              : operation.stage === "SINGLE_REVISION"
                ? "Revising"
                : operation.stage === "FACTUAL_CHECK"
                  ? "Checking factual accuracy"
                  : operation.stage === "FACT_FIRST_EDITOR"
                    ? "Polishing your wording"
                    : operation.stage === "FIRST_DRAFT"
                      ? "Writing"
                      : "Preparing";
  return (
    <section
      className="writing-progress"
      data-state={operation.state}
      data-stage={operation.stage}
      aria-label="AI writing progress"
      role="status"
      aria-live="polite"
      aria-atomic="true"
    >
      <span className="writing-progress-logo">
        <img src="/careeros.svg" width="28" height="28" alt="" aria-hidden="true" />
      </span>
      <div>
        <strong>{label}</strong>
        <p>{operation.style.charAt(0) + operation.style.slice(1).toLowerCase()} answer</p>
        <p>{problem || operation.message}</p>
        {waiting && deadline && (
          <p>
            Next attempt after{" "}
            <time dateTime={deadline}>{new Date(deadline).toLocaleTimeString()}</time>. Availability
            is not guaranteed.
          </p>
        )}
        {waiting && !deadline && <p>Waiting for CareerOS to resume the saved step.</p>}
      </div>
    </section>
  );
}

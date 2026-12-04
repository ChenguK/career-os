import type { ApplicationBatch } from "../api/applicationBatchesApi";
export default function CompactBatchControl({
  batch,
  batches,
  onSelect,
  onAction,
  onQueue,
  onStart,
  startDisabled,
  selected,
}: {
  batch: ApplicationBatch | null;
  batches: ApplicationBatch[];
  onSelect: (batch: ApplicationBatch) => void;
  onAction: (action: "start" | "pause" | "resume" | "cancel") => void;
  onQueue: () => void;
  onStart: () => void;
  startDisabled: boolean;
  selected: number;
}) {
  const outcomeLabels: Record<string, string> = {
    CONFIRMED_AUTONOMOUS: "Confirmed automatically",
    CONFIRMED_WITH_ASSISTANCE: "Confirmed after assistance",
    NEEDS_YOU: "Awaiting your help",
    UNSUPPORTED_PROVIDER: "Provider not supported",
    ELIGIBILITY_BLOCKED: "Outside your requirements",
    AUTHORIZATION_REQUIRED: "Authorization needed",
    TECHNICAL_FAILURE: "Technical failure",
    SUBMISSION_UNCERTAIN: "Submission unconfirmed",
  };
  const outcomes = Object.entries(outcomeLabels)
    .map(([category, label]) => ({
      category,
      label,
      count: batch?.items.filter((item) => item.outcomeCategory === category).length ?? 0,
    }))
    .filter((outcome) => outcome.count > 0);
  const technical = batch?.items.some((item) => item.outcomeCategory)
    ? (outcomes.find((outcome) => outcome.category === "TECHNICAL_FAILURE")?.count ?? 0)
    : (batch?.progress.failed ?? 0);
  const active = batch && ["CREATED", "RUNNING", "PAUSED"].includes(batch.state);
  const needs =
    batch?.items.filter(
      (i) =>
        !["COMPLETED", "SUBMITTED", "SKIPPED", "BLOCKED", "FAILED"].includes(i.state) &&
        (i.nextBoundary?.actionableUserWork ?? i.state === "WAITING_FOR_HUMAN"),
    ).length ?? 0;
  const p = batch?.progress;
  const processed = p ? p.completed + p.submitted + p.skipped + p.blocked : 0;
  const remaining = p ? Math.max(0, p.total - processed - p.failed - needs) : 0;
  return (
    <div className="compact-batch-control" aria-label="Batch control">
      {batches.length > 1 && (
        <details>
          <summary>Other batches</summary>
          <label>
            Current batch
            <select
              value={batch?.id ?? ""}
              onChange={(e) => {
                const chosen = batches.find((b) => b.id === Number(e.target.value));
                if (chosen) {
                  onSelect(chosen);
                }
              }}
            >
              <option value="">Choose a batch</option>
              {batches.map((b) => (
                <option key={b.id} value={b.id}>
                  Batch {b.id} — {b.state.toLowerCase()}
                </option>
              ))}
            </select>
          </label>
        </details>
      )}
      {batch && (
        <>
          <span role="status">
            Batch {batch.id} ·{" "}
            {batch.state === "PAUSED" && !batch.pauseRequested && needs > 0
              ? "waiting for assistance"
              : batch.state === "COMPLETED" && technical > 0
                ? "finished with issues"
                : batch.state.toLowerCase()}{" "}
            · Submitted {p?.submitted ?? 0} · Needs You {needs} · Remaining {remaining}
            {technical > 0 ? ` · Technical issues ${technical}` : ""}
          </span>
          {active && (
            <>
              <button
                title={
                  batch.state === "RUNNING"
                    ? undefined
                    : "Batch consent lasts 24 hours; changed or uncertain actions require review."
                }
                onClick={() =>
                  onAction(
                    batch.state === "CREATED"
                      ? "start"
                      : batch.state === "RUNNING"
                        ? "pause"
                        : "resume",
                  )
                }
              >
                {batch.state === "CREATED"
                  ? "Start batch"
                  : batch.state === "RUNNING"
                    ? "Pause"
                    : "Resume"}
              </button>
              <button onClick={() => onAction("cancel")}>Cancel batch</button>
            </>
          )}
        </>
      )}
      {outcomes.length > 0 && (
        <ul aria-label="Batch outcomes">
          {outcomes.map((outcome) => (
            <li key={outcome.category}>
              {outcome.label}: {outcome.count}
            </li>
          ))}
        </ul>
      )}
      <button onClick={onQueue}>Review Needs You queue</button>
      <button
        title="Batch consent lasts 24 hours; changed or uncertain actions require review."
        disabled={startDisabled}
        onClick={onStart}
      >
        Start Application Batch{selected > 0 ? ` (${selected})` : ""}
      </button>
    </div>
  );
}

import { statusLabel } from "./applicationPresentation";
import { type ApplicationBatch } from "../api/applicationBatchesApi";

export default function ApplicationBatchPanel({
  batch,
  onAction,
  onOpenHumanReview,
  applicationLabels,
}: {
  batch: ApplicationBatch;
  onAction: (action: "pause" | "resume" | "cancel") => void;
  onOpenHumanReview: (applicationId: number, batchId: number) => void;
  applicationLabels?: ReadonlyMap<number, { company: string | null; role: string }>;
  attentionChannelAvailable?: boolean;
}) {
  const progress = batch.progress;
  const waiting = batch.items.find((item) => item.state === "WAITING_FOR_HUMAN");
  const label = waiting ? applicationLabels?.get(waiting.applicationId) : undefined;

  return (
    <section aria-labelledby="active-batch-heading" className="application-batch-panel">
      <h2 id="active-batch-heading">Application Batch</h2>
      {waiting && waiting.nextBoundary?.actionableUserWork !== false && (
        <p>
          {label?.company} {label?.role} ·{" "}
          <button type="button" onClick={() => onOpenHumanReview(waiting.applicationId, batch.id)}>
            Open Needs You
          </button>
        </p>
      )}
      <p role="status">
        {progress.processed} / {progress.total} processed • {progress.waitingForHuman} need you •{" "}
        {progress.queued} remaining
      </p>
      <p>
        Status: {statusLabel(batch.state)} {progress.running ? "• Processing one application" : ""}
      </p>
      <div>
        {batch.state === "RUNNING" && <button onClick={() => onAction("pause")}>Pause</button>}
        {batch.state === "PAUSED" && <button onClick={() => onAction("resume")}>Resume</button>}
        {(batch.state === "RUNNING" || batch.state === "PAUSED" || batch.state === "CREATED") && (
          <button onClick={() => onAction("cancel")}>Cancel</button>
        )}
      </div>
      <details>
        <summary>Batch details</summary>
        <ol>
          {batch.items.map((item) => (
            <li key={item.id}>
              Application {item.applicationId}:{" "}
              {item.nextBoundary?.compactStatus ??
                (item.resultCode?.includes("COVER_LETTER_WRITING")
                  ? "WRITING / COVER LETTER"
                  : item.resultCode?.includes("GENERATION_PENDING")
                    ? "Preparing cover letter"
                    : item.resultCode?.includes("MATERIAL_SELECTION")
                      ? "MATERIAL"
                      : statusLabel(item.compactReason ?? item.state))}
            </li>
          ))}
        </ol>
      </details>
    </section>
  );
}

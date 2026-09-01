import { useState } from "react";
import {
  setBatchHumanAvailability,
  type ApplicationBatch,
} from "../api/applicationBatchesApi";
import HumanAvailabilityPrompt from "./HumanAvailabilityPrompt";

export default function ApplicationBatchPanel({ batch, onAction, onOpenHumanReview }: {
  batch: ApplicationBatch;
  onAction: (action: "pause" | "resume" | "cancel") => void;
  onOpenHumanReview: (applicationId: number) => void;
}) {
  const progress = batch.progress;
  const [handled, setHandled] = useState(false);
  const waiting = batch.items.find(item => item.state === "WAITING_FOR_HUMAN");
  const kind = waiting?.compactReason ?? "MANUAL";

  function decide(decision: "YES" | "SAVE_FOR_LATER" | "TIMEOUT") {
    setHandled(true);
    void setBatchHumanAvailability(batch.id, decision).then(() => {
      if (decision === "YES" && waiting) onOpenHumanReview(waiting.applicationId);
    });
  }

  return <section aria-labelledby="active-batch-heading" className="application-batch-panel">
    <h2 id="active-batch-heading">Application Batch</h2>
    {waiting && batch.humanAvailabilityMode === "ASK_EACH_TIME" && !handled &&
      <HumanAvailabilityPrompt kind={kind} onDecision={decide} />}
    <p role="status">{progress.processed} / {progress.total} processed • {progress.waitingForHuman} need you • {progress.queued} remaining</p>
    <p>Status: {batch.state.replaceAll("_", " ")} {progress.running ? "• Processing one application" : ""}</p>
    <div>
      {batch.state === "RUNNING" && <button onClick={() => onAction("pause")}>Pause</button>}
      {batch.state === "PAUSED" && <button onClick={() => onAction("resume")}>Resume</button>}
      {(batch.state === "RUNNING" || batch.state === "PAUSED" || batch.state === "CREATED") &&
        <button onClick={() => onAction("cancel")}>Cancel</button>}
    </div>
    <details><summary>Batch details</summary><ol>{batch.items.map(item =>
      <li key={item.id}>Application {item.applicationId}: {item.compactReason ?? item.state.replaceAll("_", " ")}</li>)}</ol></details>
  </section>;
}

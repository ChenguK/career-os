import { useEffect, useRef, useState } from "react";
import {
  batchAction,
  createApplicationBatch,
  getApplicationBatch,
  getApplicationBatches,
  previewApplicationBatch,
  type ApplicationBatch,
  type BatchPreview,
} from "../api/applicationBatchesApi";

const terminalItems = new Set(["COMPLETED", "SUBMITTED", "SKIPPED", "BLOCKED", "FAILED"]);
type BatchCommand = "start" | "pause" | "resume" | "cancel";

/** Tracker batch selection and API synchronization. Eligibility and consent remain backend decisions. */
export function useApplicationBatchQueue(
  onError: (message: string) => void,
  onMessage: (message: string) => void,
) {
  const [selectedBatchIds, setSelectedBatchIds] = useState<Set<number>>(new Set());
  const [batches, setBatches] = useState<ApplicationBatch[]>([]);
  const [activeId, setActiveId] = useState<number | null>(null);
  const [batchBusy, setBatchBusy] = useState(false);
  const [batchPreview, setBatchPreview] = useState<{ key: string; preview: BatchPreview } | null>(
    null,
  );
  const commandPending = useRef(false);
  const activeBatch = batches.find((batch) => batch.id === activeId) ?? null;
  const busyApplicationIds = new Set(
    batches.flatMap((batch) =>
      batch.items
        .filter((item) => !terminalItems.has(item.state))
        .map((item) => item.applicationId),
    ),
  );
  const selectedForBatch = [...selectedBatchIds].filter((id) => !busyApplicationIds.has(id));
  const batchSelectionKey = selectedForBatch.join(",");

  function setActiveBatch(batch: ApplicationBatch) {
    setActiveId(batch.id);
    setBatches((current) => [batch, ...current.filter((value) => value.id !== batch.id)]);
  }
  useEffect(() => {
    let cancelled = false;
    void getApplicationBatches()
      .then((loaded) => {
        if (cancelled) {
          return;
        }
        setBatches((current) => [
          ...current,
          ...loaded.filter((batch) => !current.some((value) => value.id === batch.id)),
        ]);
        setActiveId(
          (current) => current ?? loaded.find((batch) => batch.items.length > 0)?.id ?? null,
        );
      })
      .catch(() => {
        /* Batch discovery must not prevent tracker loading. */
      });
    return () => {
      cancelled = true;
    };
  }, []);
  const activeState = activeBatch?.state;
  useEffect(() => {
    if (!activeId || !activeState || !["CREATED", "RUNNING", "PAUSED"].includes(activeState)) {
      return;
    }
    let cancelled = false;
    const timer = window.setInterval(() => {
      void Promise.allSettled([getApplicationBatch(activeId), getApplicationBatches()]).then(
        ([detail, list]) => {
          if (cancelled) {
            return;
          }
          setBatches((previous) => {
            const all = list.status === "fulfilled" ? list.value : previous;
            if (detail.status !== "fulfilled") {
              return all;
            }
            return [detail.value, ...all.filter((batch) => batch.id !== detail.value.id)];
          });
        },
      );
    }, 2000);
    return () => {
      cancelled = true;
      window.clearInterval(timer);
    };
  }, [activeId, activeState]);
  useEffect(() => {
    if (!batchSelectionKey) {
      return;
    }
    let cancelled = false;
    void previewApplicationBatch(batchSelectionKey.split(",").map(Number))
      .then((preview) => {
        if (!cancelled && preview) {
          setBatchPreview({ key: batchSelectionKey, preview });
        }
      })
      .catch(() => {
        /* Starting revalidates persisted eligibility. */
      });
    return () => {
      cancelled = true;
    };
  }, [batchSelectionKey]);

  async function startBatch() {
    if (commandPending.current) {
      return;
    }
    commandPending.current = true;
    setBatchBusy(true);
    onError("");
    try {
      const created = await createApplicationBatch(selectedForBatch);
      setActiveBatch(await batchAction(created.id, "start"));
      setSelectedBatchIds(new Set());
      onMessage("Application batch started. Needs You work will appear in the tracker.");
    } catch (error) {
      onError(error instanceof Error ? error.message : "Application batch could not start.");
    } finally {
      commandPending.current = false;
      setBatchBusy(false);
    }
  }
  async function controlBatch(action: BatchCommand) {
    if (!activeBatch || commandPending.current) {
      return;
    }
    commandPending.current = true;
    setBatchBusy(true);
    try {
      setActiveBatch(await batchAction(activeBatch.id, action));
    } catch (error) {
      onError(error instanceof Error ? error.message : "Batch action failed.");
    } finally {
      commandPending.current = false;
      setBatchBusy(false);
    }
  }
  return {
    selectedBatchIds,
    setSelectedBatchIds,
    batches,
    activeBatch,
    setActiveBatch,
    batchBusy,
    busyApplicationIds,
    selectedForBatch,
    batchSelectionKey,
    batchPreview,
    startBatch,
    controlBatch,
  };
}

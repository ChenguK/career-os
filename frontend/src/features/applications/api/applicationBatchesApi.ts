import { apiRequest } from "../../../shared/api/apiClient";
export interface BatchPreview {
  selected: number;
  eligible: number;
  alreadyApplied: number;
  blockedBeforeProvider: number;
  likelyHumanReview: number;
  resumes?: {
    applicationId: number;
    position: string | null;
    filename: string;
    proposed: boolean;
  }[];
  issues?: { applicationId: number; position: string | null; reasons: string[] }[];
}
export interface BatchProgress {
  total: number;
  queued: number;
  running: number;
  waitingForHuman: number;
  readyForSubmission: number;
  completed: number;
  submitted: number;
  skipped: number;
  blocked: number;
  failed: number;
  processed: number;
}
export interface BatchItem {
  outcomeCategory?: string;
  id: number;
  applicationId: number;
  queueOrder: number;
  state: string;
  compactReason: "QUESTION" | "CAPTCHA" | "REVIEW" | "MANUAL" | null;
  resultCode: string | null;
  safeReason: string | null;
  nextBoundary?: import("../types/applicationTracker").ApplicationTrackerRow["nextBoundary"];
}
export interface ApplicationBatch {
  id: number;
  state: "CREATED" | "RUNNING" | "PAUSED" | "COMPLETED" | "CANCELLED" | "FAILED";
  humanAvailabilityMode: "ASK_EACH_TIME" | "DEFER_HUMAN_TASKS";
  pauseRequested: boolean;
  preview: BatchPreview;
  progress: BatchProgress;
  items: BatchItem[];
}
const body = (applicationIds: number[]) => ({
  method: "POST",
  headers: { "Content-Type": "application/json" },
  body: JSON.stringify({ applicationIds }),
});
export const previewApplicationBatch = (ids: number[]) =>
  apiRequest<BatchPreview>("/api/application-batches/preview", body(ids));
export const createApplicationBatch = (ids: number[], retryPreparation = false) =>
  apiRequest<ApplicationBatch>("/api/application-batches", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({
      applicationIds: ids,
      ...(retryPreparation ? { retryPreparation: true } : {}),
      preparationAuthorized: true,
      submissionAuthorized: true,
      writingAuthorized: true,
    }),
  });
export const getApplicationBatches = () =>
  apiRequest<ApplicationBatch[]>("/api/application-batches");
export const getApplicationBatch = (id: number) =>
  apiRequest<ApplicationBatch>(`/api/application-batches/${id}`);
export const batchAction = (
  id: number,
  action: "start" | "pause" | "resume" | "cancel" | "reconcile",
  authorizeScope = true,
) =>
  apiRequest<ApplicationBatch>(
    `/api/application-batches/${id}/${action}`,
    authorizeScope && (action === "start" || action === "resume")
      ? {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({
            preparationAuthorized: true,
            submissionAuthorized: true,
            writingAuthorized: true,
          }),
        }
      : { method: "POST" },
  );
export const setBatchHumanAvailability = (
  id: number,
  decision: "YES" | "SAVE_FOR_LATER" | "TIMEOUT",
) =>
  apiRequest(`/api/automation-batches/${id}/availability`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ decision }),
  });

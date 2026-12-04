import type { HumanActionRequest } from "./HumanActionRequest.js";

export type BatchHumanAvailabilityMode = "ASK_EACH_TIME" | "DEFER_HUMAN_TASKS";
export type AvailabilityDecision = "YES" | "SAVE_FOR_LATER" | "TIMEOUT";
export interface BatchApplication<T> {
  applicationId: number;
  work: () => Promise<T>;
  humanTask?: HumanActionRequest;
}
export interface BatchResult<T> {
  completed: { applicationId: number; value: T }[];
  queued: { applicationId: number; task: HumanActionRequest }[];
  availabilityMode: BatchHumanAvailabilityMode;
}
export interface HumanReviewBatchOptions<T> {
  applications: readonly BatchApplication<T>[];
  askAvailability: (
    applicationId: number,
    task: HumanActionRequest,
    timeoutMs: 10000,
  ) => Promise<AvailabilityDecision>;
  runAcceptedHumanTask: (applicationId: number, task: HumanActionRequest) => Promise<T>;
}
export function availabilityPrompt(task: HumanActionRequest): string {
  switch (task.category) {
    case "COMPLETE_HUMAN_CHALLENGE":
      return "Are you there and available to complete a CAPTCHA?";
    case "REVIEW_GENERATED_WRITTEN_RESPONSE":
      return "Are you there and available to answer a question?";
    case "FINAL_APPLICATION_REVIEW":
      return "Are you there and available to review this application?";
    default:
      return "Are you there and available to complete a manual application step?";
  }
}

/** Sequential provider execution with per-application human queueing; no authority crosses applications. */
export async function runHumanReviewBatch<T>(
  o: HumanReviewBatchOptions<T>,
): Promise<BatchResult<T>> {
  let mode: BatchHumanAvailabilityMode = "ASK_EACH_TIME";
  const completed: BatchResult<T>["completed"] = [],
    queued: BatchResult<T>["queued"] = [];
  for (const item of o.applications) {
    if (!item.humanTask) {
      completed.push({ applicationId: item.applicationId, value: await item.work() });
      continue;
    }
    if (mode === "DEFER_HUMAN_TASKS") {
      queued.push({ applicationId: item.applicationId, task: item.humanTask });
      continue;
    }
    const decision = await o.askAvailability(item.applicationId, item.humanTask, 10000);
    if (decision === "YES") {
      completed.push({
        applicationId: item.applicationId,
        value: await o.runAcceptedHumanTask(item.applicationId, item.humanTask),
      });
      continue;
    }
    mode = "DEFER_HUMAN_TASKS";
    queued.push({ applicationId: item.applicationId, task: item.humanTask });
  }
  return { completed, queued, availabilityMode: mode };
}

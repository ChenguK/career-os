import { ApplicationBatchCoordinator, type BatchItemOutcome, type BatchQueuePort } from "./ApplicationBatchCoordinator.js";
import { defaultDependencies, runApplication, type WorkerDependencies } from "./worker.js";

export class HttpBatchQueue implements BatchQueuePort {
  constructor(private readonly baseUrl: string, private readonly request: typeof fetch = fetch) {}

  async claimNext(batchId: number) {
    const response = await this.request(`${this.baseUrl.replace(/\/$/, "")}/api/application-batches/${batchId}/claim-next`, { method: "POST" });
    if (response.status === 400) {
      const batch = await this.request(`${this.baseUrl.replace(/\/$/, "")}/api/application-batches/${batchId}`);
      if (batch.ok) {
        const state = (await batch.json() as { state?: string }).state;
        if (state === "PAUSED" || state === "COMPLETED" || state === "CANCELLED" || state === "FAILED") return null;
      }
    }
    return this.parse(response);
  }

  async report(batchId: number, itemId: number, result: BatchItemOutcome & { claimToken: string }) {
    await this.call(`/api/application-batches/${batchId}/items/${itemId}/result`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(result),
    });
  }

  private async call(path: string, init: RequestInit) {
    const response = await this.request(`${this.baseUrl.replace(/\/$/, "")}${path}`, init);
    return this.parse(response);
  }

  private async parse(response: Response) {
    if (!response.ok) throw new Error(`CareerOS batch request failed (${response.status})`);
    if (response.status === 204 || response.headers.get("content-length") === "0") return null;
    const text = await response.text();
    return text ? JSON.parse(text) : null;
  }
}

export class ProductionApplicationWorkflow {
  constructor(private readonly dependencies: WorkerDependencies) {}

  async process(applicationId: number): Promise<BatchItemOutcome> {
    let preparation = await this.dependencies.client.getPreparation(applicationId);
    let automation = await this.dependencies.client.getAutomation(applicationId);

    if (automation.state === "APPROVED_TO_SUBMIT") return ready();
    if (automation.state === "BLOCKED") return blocked("Application automation is blocked before provider execution");
    if (preparation.session?.state === "READY_FOR_REVIEW" || automation.state === "READY_FOR_REVIEW") return review();
    if (preparation.session?.state === "FAILED") return failed("Existing preparation session is failed; no automatic provider retry was attempted");

    if (!preparation.session) preparation = await this.dependencies.client.initializePreparation(applicationId);
    if (preparation.session?.state !== "INITIALIZED") return local(preparation.session?.state, automation.state);

    await runApplication(applicationId, this.dependencies);
    preparation = await this.dependencies.client.getPreparation(applicationId);
    automation = await this.dependencies.client.getAutomation(applicationId);

    if (automation.state === "APPROVED_TO_SUBMIT") return ready();
    if (automation.state === "BLOCKED") return blocked("Observed application contains a safety blocker");
    if (preparation.session?.state === "READY_FOR_REVIEW" || automation.state === "READY_FOR_REVIEW") return review();
    return local(preparation.session?.state, automation.state);
  }
}

const ready = (): BatchItemOutcome => ({ state: "READY_FOR_SUBMISSION", resultCode: "READY_FOR_SUBMISSION", safeReason: "Application reached the submission authorization boundary" });
const review = (): BatchItemOutcome => ({ state: "WAITING_FOR_HUMAN", compactReason: "REVIEW", resultCode: "FINAL_REVIEW_REQUIRED", safeReason: "Prepared application requires human review" });
const blocked = (safeReason: string): BatchItemOutcome => ({ state: "BLOCKED", compactReason: "MANUAL", resultCode: "APPLICATION_SAFETY_BLOCKED", safeReason });
const failed = (safeReason: string): BatchItemOutcome => ({ state: "FAILED", resultCode: "PREPARATION_SESSION_FAILED", safeReason });
function local(sessionState: string | undefined, automationState: string): BatchItemOutcome {
  if (automationState === "NEEDS_ANSWERS") return { state: "WAITING_FOR_HUMAN", compactReason: "QUESTION", resultCode: "QUESTION_HUMAN_REVIEW_REQUIRED", safeReason: "Application questions require human review" };
  return { state: "WAITING_FOR_HUMAN", compactReason: "REVIEW", resultCode: "PREPARATION_REVIEW_REQUIRED", safeReason: `Preparation requires human review (${sessionState ?? "NO_SESSION"})` };
}

export async function runProductionBatch(batchId: number, baseUrl: string, dependencies = defaultDependencies(baseUrl)) {
  return new ApplicationBatchCoordinator(new HttpBatchQueue(baseUrl), new ProductionApplicationWorkflow(dependencies)).run(batchId);
}

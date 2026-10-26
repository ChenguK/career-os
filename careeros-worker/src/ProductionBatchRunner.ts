import { ApplicationBatchCoordinator, type BatchItemOutcome, type BatchQueuePort, type BatchClaim } from "./ApplicationBatchCoordinator.js";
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

  async process(applicationId: number,claim?:BatchClaim): Promise<BatchItemOutcome> {
    let preparation = await this.dependencies.client.getPreparation(applicationId);
    let automation = await this.dependencies.client.getAutomation(applicationId);

    if (automation.state === "APPROVED_TO_SUBMIT") return claim?this.prepareFields(applicationId,claim):ready();
    if (automation.state === "BLOCKED") return blocked("Application automation is blocked before provider execution");
    if (preparation.session?.state === "READY_FOR_REVIEW" || automation.state === "READY_FOR_REVIEW") return claim?this.prepareFields(applicationId,claim):review();
    if (preparation.session?.state === "FAILED") return failed("Existing preparation session is failed; no automatic provider retry was attempted");

    if (!preparation.session) preparation = await this.dependencies.client.initializePreparation(applicationId);
    if (preparation.session?.state !== "INITIALIZED") return this.prepareFields(applicationId,claim);

    await runApplication(applicationId, this.dependencies);
    preparation = await this.dependencies.client.getPreparation(applicationId);
    automation = await this.dependencies.client.getAutomation(applicationId);

    if (automation.state === "APPROVED_TO_SUBMIT") return claim?this.prepareFields(applicationId,claim):ready();
    if (automation.state === "BLOCKED") return blocked("Observed application contains a safety blocker");
    if (preparation.session?.state === "READY_FOR_REVIEW" || automation.state === "READY_FOR_REVIEW") return claim?this.prepareFields(applicationId,claim):review();
    return this.prepareFields(applicationId,claim);
  }
  private async prepareFields(applicationId:number,claim?:BatchClaim):Promise<BatchItemOutcome>{
    if((await this.dependencies.client.getPreparation(applicationId)).jobContextRequired)return this.local(applicationId);
    if(claim){
      const execution=await this.dependencies.client.batchExecuteApproved(claim.batchId,claim.item.id,claim.claimToken);
      if(execution.covered){
        if(execution.operationId)return {state:"READY_FOR_SUBMISSION",resultCode:"APPLICATION_EXECUTION_DISPATCHED",safeReason:"Authorized execution is processing; employer confirmation is still required"};
        // Use the authoritative boundary for missing facts, writing and materials.
        const boundary=await this.local(applicationId);
        if(boundary.state==="WAITING_FOR_HUMAN"&&boundary.resultCode!=="FINAL_REVIEW_REQUIRED")return boundary;
        return blocked(execution.blockers.join(" ")||"Current batch execution scope needs review");
      }
      const authority=await this.dependencies.client.batchApprovedFields(claim.batchId,claim.item.id,claim.claimToken);if(authority){await runApplication(applicationId,this.dependencies,authority);const prepared=await this.dependencies.client.getPreparation(applicationId);if(prepared.session?.state==="READY_FOR_REVIEW")return review();}}
    return this.local(applicationId);
  }
  private async local(applicationId:number):Promise<BatchItemOutcome>{let boundary=await this.dependencies.client.getPreparationNextBoundary(applicationId);if(boundary.kind==="JOB_CONTEXT_CAPTURE")boundary=await this.dependencies.client.continueJobContext(applicationId);if(boundary.owner==="CAREEROS"&&boundary.kind==="WRITING_GENERATION")boundary=await this.dependencies.client.prepareOwnedWork(applicationId);return {state:boundary.actionableUserWork===false?"BLOCKED":boundary.kind==="SUBMISSION"?"READY_FOR_SUBMISSION":"WAITING_FOR_HUMAN",compactReason:boundary.compactReason,resultCode:boundary.resultCode,safeReason:boundary.safeReason};}
}

const ready = (): BatchItemOutcome => ({ state: "READY_FOR_SUBMISSION", resultCode: "READY_FOR_SUBMISSION", safeReason: "Application reached the submission authorization boundary" });
const review = (): BatchItemOutcome => ({ state: "WAITING_FOR_HUMAN", compactReason: "REVIEW", resultCode: "FINAL_REVIEW_REQUIRED", safeReason: "Prepared application requires human review" });
const blocked = (safeReason: string): BatchItemOutcome => ({ state: "WAITING_FOR_HUMAN", compactReason: "MANUAL", resultCode: "APPLICATION_SAFETY_BLOCKED", safeReason });
const failed = (safeReason: string): BatchItemOutcome => ({ state: "FAILED", resultCode: "PREPARATION_SESSION_FAILED", safeReason });

export async function runProductionBatch(batchId: number, baseUrl: string, dependencies = defaultDependencies(baseUrl)) {
  return new ApplicationBatchCoordinator(new HttpBatchQueue(baseUrl), new ProductionApplicationWorkflow(dependencies)).run(batchId);
}

import { ObservationRunFailure } from "./ObservationFailure.js";
import {
  ApplicationBatchCoordinator,
  type BatchItemOutcome,
  type BatchQueuePort,
  type BatchClaim,
} from "./ApplicationBatchCoordinator.js";
import { defaultDependencies, runApplication, type WorkerDependencies } from "./worker.js";

export class HttpBatchQueue implements BatchQueuePort {
  constructor(
    private readonly baseUrl: string,
    private readonly request: typeof fetch = fetch,
  ) {}

  async claimNext(batchId: number) {
    const response = await this.request(
      `${this.baseUrl.replace(/\/$/, "")}/api/application-batches/${batchId}/claim-next`,
      { method: "POST" },
    );
    if (response.status === 400) {
      const batch = await this.request(
        `${this.baseUrl.replace(/\/$/, "")}/api/application-batches/${batchId}`,
      );
      if (batch.ok) {
        const state = ((await batch.json()) as { state?: string }).state;
        if (
          state === "PAUSED" ||
          state === "COMPLETED" ||
          state === "CANCELLED" ||
          state === "FAILED"
        ) {
          return null;
        }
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
    if (!response.ok) {
      throw new Error(`CareerOS batch request failed (${response.status})`);
    }
    if (response.status === 204 || response.headers.get("content-length") === "0") {
      return null;
    }
    const text = await response.text();
    return text ? JSON.parse(text) : null;
  }
}

export class ProductionApplicationWorkflow {
  constructor(private readonly dependencies: WorkerDependencies) {}

  async process(applicationId: number, claim?: BatchClaim): Promise<BatchItemOutcome> {
    let preparation = await this.dependencies.client.getPreparation(applicationId);
    let automation = await this.dependencies.client.getAutomation(applicationId);

    if (automation.state === "APPROVED_TO_SUBMIT") {
      return claim ? this.prepareFields(applicationId, claim) : ready();
    }
    if (automation.state === "BLOCKED") {
      return blocked("Application automation is blocked before provider execution");
    }
    if (
      preparation.session?.state === "READY_FOR_REVIEW" ||
      automation.state === "READY_FOR_REVIEW"
    ) {
      return claim ? this.prepareFields(applicationId, claim) : review();
    }
    if (preparation.session?.state === "FAILED") {
      const boundary = await this.dependencies.client.getPreparationNextBoundary(applicationId);
      if (
        boundary.actionableUserWork &&
        ["CAPTCHA", "PROVIDER_INTERACTION", "MATERIAL"].includes(boundary.kind)
      ) {
        return {
          state: "WAITING_FOR_HUMAN",
          compactReason: boundary.compactReason,
          resultCode: boundary.resultCode,
          safeReason: boundary.safeReason,
        };
      }
      return failed(
        "The previous preparation stopped. Review the saved attempt before repeating an employer action.",
      );
    }

    if (!preparation.session) {
      preparation = await this.dependencies.client.initializePreparation(applicationId);
    }
    if (
      preparation.session?.state !== "INITIALIZED" &&
      !(claim && ["OPENING", "COLLECTING_QUESTIONS"].includes(preparation.session?.state ?? ""))
    ) {
      return this.prepareFields(applicationId, claim);
    }

    if (claim) {
      const waiting = await this.inspectOwned(
        applicationId,
        preparation.session!.id,
        preparation.session!.state === "INITIALIZED",
      );
      if (waiting) {
        return waiting;
      }
    } else {
      await runApplication(applicationId, this.dependencies);
    }
    preparation = await this.dependencies.client.getPreparation(applicationId);
    automation = await this.dependencies.client.getAutomation(applicationId);

    if (automation.state === "APPROVED_TO_SUBMIT") {
      return claim ? this.prepareFields(applicationId, claim) : ready();
    }
    if (automation.state === "BLOCKED") {
      return blocked("Observed application contains a safety blocker");
    }
    if (
      preparation.session?.state === "READY_FOR_REVIEW" ||
      automation.state === "READY_FOR_REVIEW"
    ) {
      return claim ? this.prepareFields(applicationId, claim) : review();
    }
    return this.prepareFields(applicationId, claim);
  }
  private async inspectOwned(
    applicationId: number,
    sessionId: number,
    launch: boolean,
  ): Promise<BatchItemOutcome | null> {
    if (launch) {
      await this.dependencies.client.launchObservationWorker(applicationId, sessionId);
    }
    const deadline = Date.now() + 60_000;
    for (;;) {
      const preparation = await this.dependencies.client.getPreparation(applicationId);
      if (preparation.session?.id !== sessionId) {
        throw new Error("Observation preparation ownership changed");
      }
      const browser =
        await this.dependencies.client.getActiveSupervisedBrowserSession(applicationId);
      if (
        browser?.active &&
        browser.applicationId === applicationId &&
        browser.preparationSessionId === sessionId &&
        ["WAITING_FOR_HUMAN", "REVALIDATING"].includes(browser.state)
      ) {
        const boundary = await this.dependencies.client.getPreparationNextBoundary(applicationId);
        return {
          state: "WAITING_FOR_HUMAN",
          compactReason: boundary.compactReason,
          resultCode: boundary.resultCode,
          safeReason: boundary.safeReason,
        };
      }
      if (preparation.session.state === "FAILED") {
        const evidence = await this.dependencies.client.getObservationFailure(
          applicationId,
          sessionId,
        );
        if (evidence) {
          throw new ObservationRunFailure(evidence, new Error("Owned inspection failed"));
        }
        const boundary = await this.dependencies.client.getPreparationNextBoundary(applicationId);
        if (boundary.kind === "APPLICATION_LINK") {
          return {
            state: "WAITING_FOR_HUMAN",
            compactReason: "MANUAL",
            resultCode: "APPLICATION_LINK_REVIEW_REQUIRED",
            safeReason: boundary.safeReason,
          };
        }
        return failed(
          "The inspection stopped. Review its saved evidence before starting another attempt.",
        );
      }
      if (
        !["INITIALIZED", "OPENING", "COLLECTING_QUESTIONS"].includes(preparation.session.state) &&
        !(await this.dependencies.client.observationWorkerRunning(applicationId, sessionId))
      ) {
        return null;
      }
      if (Date.now() >= deadline) {
        throw new Error(
          "The owned inspection has not completed. Check its current status before starting another attempt.",
        );
      }
      await new Promise((resolve) => setTimeout(resolve, 500));
    }
  }
  private async prepareFields(
    applicationId: number,
    claim?: BatchClaim,
    steps = new Set<string>(),
  ): Promise<BatchItemOutcome> {
    if ((await this.dependencies.client.getPreparation(applicationId)).jobContextRequired) {
      return this.local(applicationId, claim, steps);
    }
    if (claim) {
      const execution = await this.dependencies.client.batchExecuteApproved(
        claim.batchId,
        claim.item.id,
        claim.claimToken,
      );
      if (execution.covered) {
        if (execution.operationId) {
          return {
            state: "READY_FOR_SUBMISSION",
            resultCode: "APPLICATION_EXECUTION_DISPATCHED",
            safeReason:
              "Authorized execution is processing; employer confirmation is still required",
          };
        }
        if (execution.state === "PREPARATION_REQUIREMENTS_PENDING") {
          return this.local(applicationId, claim, steps);
        }
        // Use the authoritative boundary for missing facts, writing and materials.
        if (execution.state === "MATERIAL_SCOPE_EMPTY") {
          return {
            state: "BLOCKED",
            resultCode: "MATERIAL_SCOPE_EMPTY",
            safeReason:
              "The current approved plan has no selected upload documents. Review application materials before continuing.",
          };
        }
        if (execution.state === "PROVIDER_IDENTITY_UNKNOWN") {
          return {
            state: "BLOCKED",
            resultCode: "PROVIDER_IDENTITY_UNKNOWN",
            safeReason:
              "Verify the current employer application link and form before automatic submission.",
          };
        }
        if (execution.state === "UNSUPPORTED") {
          return {
            state: "BLOCKED",
            resultCode: "PROVIDER_SUBMISSION_UNSUPPORTED",
            safeReason: execution.blockers.join(" "),
          };
        }
        const boundary = await this.local(applicationId, claim, steps);
        if (
          boundary.resultCode === "APPLICATION_EXECUTION_DISPATCHED" ||
          boundary.resultCode === "PROVIDER_SUBMISSION_UNSUPPORTED" ||
          boundary.state === "FAILED"
        ) {
          return boundary;
        }
        if (
          boundary.state === "WAITING_FOR_HUMAN" &&
          boundary.resultCode !== "FINAL_REVIEW_REQUIRED"
        ) {
          return boundary;
        }
        if (execution.state === "PREPARATION_REVIEW_REQUIRED") {
          return {
            state: "BLOCKED",
            resultCode: "PREPARATION_RECONCILIATION_REQUIRED",
            safeReason:
              execution.blockers.join(" ") ||
              "Review the current approved preparation before continuing.",
          };
        }
        return blocked(
          execution.blockers.join(" ") || "Current batch execution scope needs review",
        );
      }
      const authority = await this.dependencies.client.batchApprovedFields(
        claim.batchId,
        claim.item.id,
        claim.claimToken,
      );
      if (authority) {
        await runApplication(applicationId, this.dependencies, authority);
        const prepared = await this.dependencies.client.getPreparation(applicationId);
        if (prepared.session?.state === "READY_FOR_REVIEW") {
          return review();
        }
      }
    }
    return this.local(applicationId, claim, steps);
  }
  private async local(
    applicationId: number,
    claim?: BatchClaim,
    steps = new Set<string>(),
  ): Promise<BatchItemOutcome> {
    let boundary = await this.dependencies.client.getPreparationNextBoundary(applicationId);
    const automatic =
      boundary.kind === "JOB_CONTEXT_CAPTURE" ||
      (boundary.owner === "CAREEROS" && boundary.kind === "WRITING_GENERATION");
    if (automatic) {
      if (steps.has(boundary.kind)) {
        return {
          state: "FAILED",
          resultCode: "LOCAL_PREPARATION_STALLED",
          safeReason:
            "CareerOS could not advance the saved preparation checkpoint. No employer action was repeated.",
        };
      }
      steps.add(boundary.kind);
      if (boundary.kind === "JOB_CONTEXT_CAPTURE") {
        boundary = await this.dependencies.client.continueJobContext(applicationId);
      } else {
        try {
          boundary = claim
            ? await this.dependencies.client.prepareBatchWriting(
                claim.batchId,
                claim.item.id,
                claim.claimToken,
              )
            : await this.dependencies.client.prepareOwnedWork(applicationId);
        } catch {
          return {
            state: "WAITING_FOR_HUMAN",
            compactReason: "REVIEW",
            resultCode: "COVER_LETTER_WRITING_REVIEW_REQUIRED",
            safeReason:
              "CareerOS could not finish permitted writing. Review writing or restore the required evidence or configured provider before continuing.",
          };
        }
      }
      if (boundary.kind === "WRITING" && boundary.actionableUserWork) {
        return {
          state: "WAITING_FOR_HUMAN",
          compactReason: "REVIEW",
          resultCode: boundary.resultCode,
          safeReason: boundary.safeReason,
        };
      }
      // Reconstruct execution readiness under the same claim. A local checkpoint is not new consent.
      if (claim) {
        return this.prepareFields(applicationId, claim, steps);
      }
    }
    return {
      state:
        boundary.actionableUserWork === false
          ? "BLOCKED"
          : boundary.kind === "SUBMISSION"
            ? "READY_FOR_SUBMISSION"
            : "WAITING_FOR_HUMAN",
      compactReason: boundary.compactReason,
      resultCode: boundary.resultCode,
      safeReason: boundary.safeReason,
    };
  }
}

const ready = (): BatchItemOutcome => ({
  state: "READY_FOR_SUBMISSION",
  resultCode: "READY_FOR_SUBMISSION",
  safeReason: "Application reached the submission authorization boundary",
});
const review = (): BatchItemOutcome => ({
  state: "WAITING_FOR_HUMAN",
  compactReason: "REVIEW",
  resultCode: "FINAL_REVIEW_REQUIRED",
  safeReason: "Prepared application requires human review",
});
const blocked = (safeReason: string): BatchItemOutcome => ({
  state: "WAITING_FOR_HUMAN",
  compactReason: "MANUAL",
  resultCode: "APPLICATION_SAFETY_BLOCKED",
  safeReason,
});
const failed = (safeReason: string): BatchItemOutcome => ({
  state: "FAILED",
  resultCode: "PREPARATION_SESSION_FAILED",
  safeReason,
});

export async function runProductionBatch(
  batchId: number,
  baseUrl: string,
  dependencies = defaultDependencies(baseUrl),
) {
  return new ApplicationBatchCoordinator(
    new HttpBatchQueue(baseUrl),
    new ProductionApplicationWorkflow(dependencies),
  ).run(batchId);
}

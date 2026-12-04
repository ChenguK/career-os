import { ObservationRunFailure } from "./ObservationFailure.js";
import { BackendRequestError } from "./backend/CareerOsClient.js";
export type BatchItemOutcome = {
  state:
    "WAITING_FOR_HUMAN" | "READY_FOR_SUBMISSION" | "SKIPPED" | "BLOCKED" | "FAILED" | "COMPLETED";
  compactReason?: "QUESTION" | "CAPTCHA" | "REVIEW" | "MANUAL";
  resultCode: string;
  safeReason: string;
};
export type BatchClaim = {
  batchId: number;
  item: { id: number; applicationId: number };
  claimToken: string;
};
export interface BatchQueuePort {
  claimNext(batchId: number): Promise<BatchClaim | null>;
  report(
    batchId: number,
    itemId: number,
    result: BatchItemOutcome & { claimToken: string },
  ): Promise<void>;
}
export interface ApplicationWorkflowPort {
  process(applicationId: number, claim?: BatchClaim): Promise<BatchItemOutcome>;
}

/** Sequential coordinator only; provider capabilities remain inside the per-application workflow. */
export class ApplicationBatchCoordinator {
  constructor(
    private readonly queue: BatchQueuePort,
    private readonly workflow: ApplicationWorkflowPort,
  ) {}

  async run(batchId: number) {
    let processed = 0;
    for (;;) {
      const claim = await this.queue.claimNext(batchId);
      if (!claim) {
        return processed;
      }
      const { id: itemId, applicationId } = claim.item;
      let outcome: BatchItemOutcome;
      try {
        outcome = await this.workflow.process(applicationId, claim);
      } catch (error) {
        const backendError = error instanceof BackendRequestError ? error : undefined;
        const eligibilityConflict = backendError?.code === "JOB_ELIGIBILITY_CONFLICT";
        if (backendError && backendError.status >= 500) {
          console.error(
            JSON.stringify({
              event: "application_workflow_backend_failure",
              batchId,
              itemId,
              applicationId,
              operation: backendError.operation,
              status: backendError.status,
              category: backendError.observationFailureReason ?? "UNCLASSIFIED_BACKEND_ERROR",
            }),
          );
        }
        const navigationReview =
          error instanceof ObservationRunFailure &&
          !error.reportingError &&
          [
            "APPLICATION_FORM_NOT_FOUND",
            "APPLICATION_DESTINATION_IDENTITY_UNVERIFIED",
            "APPLICATION_SEARCH_RESULTS",
            "APPLICATION_FORM_AMBIGUOUS",
            "APPLICATION_NAVIGATION_LIMIT",
            "APPLICATION_APPLY_ACTION_UNVERIFIED",
          ].includes(error.evidence.category);
        const closedListing =
          error instanceof ObservationRunFailure &&
          !error.reportingError &&
          error.evidence.category === "APPLICATION_LISTING_CLOSED";
        outcome = closedListing
          ? {
              state: "SKIPPED",
              resultCode: "JOB_CLOSED",
              safeReason: "This position is no longer accepting applications.",
            }
          : navigationReview
            ? {
                state: "WAITING_FOR_HUMAN",
                compactReason: "MANUAL",
                resultCode: "APPLICATION_LINK_REVIEW_REQUIRED",
                safeReason: "Review the direct application link for this employer and position.",
              }
            : {
                state: eligibilityConflict ? "SKIPPED" : "FAILED",
                resultCode: eligibilityConflict
                  ? "JOB_ELIGIBILITY_CONFLICT"
                  : "APPLICATION_WORKFLOW_FAILED",
                safeReason: error instanceof Error ? error.message : "Application workflow failed",
              };
      }
      await this.queue.report(batchId, itemId, { ...outcome, claimToken: claim.claimToken });
      processed++;
    }
  }
}

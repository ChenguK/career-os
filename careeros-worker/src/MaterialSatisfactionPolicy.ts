import type { ResumeUploadAttempt } from "./domain.js";

export type MaterialSatisfactionState =
  | "NOT_SATISFIED"
  | "PROVISIONALLY_SATISFIED_FOR_SUBMISSION"
  | "VERIFIED_ATTACHED"
  | "HUMAN_CONFIRMED";

export function evaluateMaterialSatisfaction(
  required: boolean,
  attempt: ResumeUploadAttempt,
  maximumInteractions: number,
): MaterialSatisfactionState {
  if (attempt.diagnostic.outcome === "PROVIDER_ACCEPTED") {
    return "VERIFIED_ATTACHED";
  }
  const d = attempt.diagnostic,
    w = d.widget;
  const safePipeline =
    attempt.result.interactionAttempted &&
    attempt.result.status === "INTERACTION_COMPLETED_PENDING_PROVIDER_VERIFICATION" &&
    maximumInteractions === 1 &&
    d.outcome === "PROVIDER_STATE_INDETERMINATE" &&
    w.candidateCount === 1 &&
    !w.errorState &&
    d.uploadHandleCreated === true &&
    d.uploadTargetPresent === true &&
    d.directTransferAttempted === true &&
    d.directTransferSucceeded === true &&
    d.directTransferFailed === false &&
    d.fileAssociationRecognized === true &&
    d.targetFieldCorrelated === true &&
    d.providerErrorsPresent === false &&
    d.pendingRequestCount === 0 &&
    !d.timedOut &&
    d.network.every((request) => request.state === "COMPLETED" && (request.status ?? 500) < 400);
  return required && safePipeline ? "PROVISIONALLY_SATISFIED_FOR_SUBMISSION" : "NOT_SATISFIED";
}

export function optionalMaterialHumanConfirmation(
  required: boolean,
  uploaded: boolean,
  confirmation: "YES" | "NO" | "CANNOT_TELL",
): MaterialSatisfactionState {
  return !required && uploaded && confirmation === "YES" ? "HUMAN_CONFIRMED" : "NOT_SATISFIED";
}

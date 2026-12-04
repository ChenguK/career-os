import { createHash } from "node:crypto";
import { chromium, type Browser } from "playwright";
import type { CareerOsClient } from "./backend/CareerOsClient.js";
import type { SubmissionExecutionContract } from "./domain.js";
import type { AtsAdapter } from "./adapters/AtsAdapter.js";
import { AtsAdapterRegistry } from "./adapters/AtsAdapterRegistry.js";

export interface SubmissionDependencies {
  client: CareerOsClient;
  adapters: AtsAdapter[];
  launchBrowser?: () => Promise<Browser>;
}

/** Generic single-attempt orchestration. Provider-specific finalization and evidence stay behind SubmissionCapability. */
export async function runAuthorizedSubmission(
  contract: SubmissionExecutionContract,
  deps: SubmissionDependencies,
): Promise<string> {
  validate(contract);
  const target = new URL(contract.normalizedFormUrl);
  const registry = new AtsAdapterRegistry(deps.adapters);
  const adapter = registry.resolve(target);
  if (adapter.provider !== contract.provider) {
    throw new Error("Submission provider identity mismatch");
  }
  const capability = registry.capability(adapter, "submission");
  const browser = await (deps.launchBrowser ?? (() => chromium.launch()))();
  try {
    const context = await browser.newContext();
    try {
      const page = await context.newPage();
      await page.goto(contract.normalizedFormUrl);
      await capability.openApplicationForm(page);
      const state = await capability.inspectSubmissionControl(
        page,
        contract.providerActionIdentity,
      );
      if (state !== "READY") {
        await deps.client.recordSubmissionResult(contract, {
          status: "SUBMISSION_REFUSED_BEFORE_INTERACTION",
          interactionAttempted: false,
          safeMessage: `Submission control was ${state.toLowerCase()}`,
        });
        return "REFUSED";
      }
      await deps.client.beginSubmissionInteraction(contract);
      const attempt = await capability.finalizeOnce(page, contract.providerActionIdentity);
      const result = await deps.client.recordSubmissionResult(contract, {
        status: attempt.interactionAttempted
          ? "SUBMISSION_INTERACTION_COMPLETED_PENDING_VERIFICATION"
          : "SUBMISSION_REFUSED_BEFORE_INTERACTION",
        interactionAttempted: attempt.interactionAttempted,
        safeMessage: attempt.safeMessage,
      });
      if (attempt.interactionAttempted) {
        await deps.client.recordSubmissionVerification(contract.applicationId, result.resultId, {
          verificationKey: createHash("sha256")
            .update(`${contract.authorizationId}:${result.resultId}:${attempt.outcome}`)
            .digest("hex"),
          outcome: attempt.outcome,
          providerSubmissionReferenceHash: attempt.providerSubmissionReferenceHash,
          confirmationStatePresent: attempt.confirmationStatePresent,
          observedAt: new Date().toISOString(),
        });
      }
      return attempt.outcome;
    } finally {
      await context.close();
    }
  } finally {
    await browser.close();
  }
}

function validate(value: SubmissionExecutionContract) {
  if (
    value.capability !== "FINAL_SUBMISSION" ||
    value.maximumSubmissionInteractions !== 1 ||
    !value.submissionAuthorized ||
    value.fieldPreparationAuthorized ||
    value.materialUploadAuthorized ||
    value.contextualAnswerAuthorized
  ) {
    throw new Error("Submission execution contract permissions are invalid");
  }
  if (!/^[0-9a-f]{64}$/.test(value.snapshotFingerprint) || !/^[0-9a-f]{64}$/.test(value.planHash)) {
    throw new Error("Submission execution contract lineage is invalid");
  }
  if (new Date(value.expiresAt).getTime() <= Date.now()) {
    throw new Error("Submission execution contract is expired");
  }
  if (!value.provider || !value.providerActionIdentity) {
    throw new Error("Submission execution contract provider identity is missing");
  }
}

import { createHash } from "node:crypto";
import type { Page, Request, Response } from "playwright";
import type { SubmissionAttempt } from "./AtsAdapter.js";

export const ASHBY_SUBMISSION_OPERATION = "ApiSubmitMultipleFormsAction";
export const ASHBY_SUBMISSION_TIMEOUT_MS = 10_000;

type SubmitResult = { __typename?: unknown };
type SafeShape = {
  errors?: unknown;
  data?: {
    submitMultipleFormsAction?: {
      applicationFormResult?: SubmitResult;
      surveyFormResults?: unknown;
    };
  };
};

/** Observes one provider-owned finalization operation and retains only a fixed structural classification. */
export async function observeAshbySubmission(
  page: Page,
  interaction: () => Promise<void>,
  timeoutMs = ASHBY_SUBMISSION_TIMEOUT_MS,
  expectedForms: readonly import("../SubmissionParticipation.js").ExpectedSubmissionForm[] = [],
): Promise<SubmissionAttempt> {
  const destination = page.url();
  const alreadyConfirmed = await visibleApplicationConfirmation(page, destination, false);
  const priorRejection = await visibleSubmissionRejection(page, destination);
  let requestCount = 0;
  let matching: Request | null = null;
  let resolveResponse: (value: Response) => void = () => undefined;
  const responsePromise = new Promise<Response>((resolve) => {
    resolveResponse = resolve;
  });
  const onRequest = (request: Request) => {
    if (isAshbySubmissionRequest(request)) {
      requestCount++;
      matching = request;
    }
  };
  const onResponse = (response: Response) => {
    if (matching === response.request()) {
      resolveResponse(response);
    }
  };
  page.on("request", onRequest);
  page.on("response", onResponse);
  try {
    await interaction();
    // The public application receipt is sufficient; per-survey transport receipts are
    // supplementary diagnostics, not a prerequisite for confirming the application.
    const deadline = Date.now() + timeoutMs;
    let visibleReceipt = false;
    while (Date.now() < deadline) {
      const rejection = await visibleSubmissionRejection(page, destination);
      const confirmed =
        !alreadyConfirmed && (await visibleApplicationConfirmation(page, destination));
      if (rejection && rejection !== priorRejection && confirmed) {
        return indeterminate(
          "The employer displayed conflicting submission evidence; do not submit again",
        );
      }
      if (rejection && rejection !== priorRejection) {
        return {
          interactionAttempted: true,
          outcome: "REJECTED",
          confirmationStatePresent: false,
          providerSubmissionReferenceHash: null,
          safeMessage:
            "The employer explicitly rejected this submission. Correct the displayed issue before any separately authorized retry.",
        };
      }
      if (confirmed) {
        visibleReceipt = true;
        break;
      }
      if (
        requestCount > 0 &&
        matching &&
        (await Promise.race([
          responsePromise.then(() => true),
          page.waitForTimeout(50).then(() => false),
        ]))
      ) {
        break;
      }
      await page.waitForTimeout(25);
    }
    if (visibleReceipt) {
      return visibleAccepted(destination);
    }
    const response = await Promise.race([
      responsePromise,
      page.waitForTimeout(Math.max(0, deadline - Date.now())).then(() => null),
    ]);
    // Rendering may follow the transport response. Wait only within the same window.
    while (!alreadyConfirmed && Date.now() < deadline) {
      if (await visibleApplicationConfirmation(page, destination)) {
        return visibleAccepted(destination);
      }
      await page.waitForTimeout(25);
    }
    if (response !== null) {
      await page.waitForTimeout(25);
    }
    if (requestCount === 0) {
      return indeterminate("Finalization interaction did not produce the expected Ashby operation");
    }
    if (requestCount !== 1) {
      return indeterminate("Ashby finalization produced an ambiguous operation sequence");
    }
    if (response === null) {
      return {
        interactionAttempted: true,
        outcome: "PROCESSING_TIMEOUT",
        confirmationStatePresent: false,
        providerSubmissionReferenceHash: null,
        safeMessage: "Ashby finalization remained pending through the verification window",
      };
    }
    if (response.status() < 200 || response.status() >= 300) {
      return {
        interactionAttempted: true,
        outcome: "REJECTED",
        confirmationStatePresent: false,
        providerSubmissionReferenceHash: null,
        safeMessage: "Ashby rejected the finalization request",
      };
    }
    let body: SafeShape;
    try {
      body = (await response.json()) as SafeShape;
    } catch {
      return indeterminate("Ashby returned an unrecognized finalization response");
    }
    if (Array.isArray(body.errors) && body.errors.length > 0) {
      return {
        interactionAttempted: true,
        outcome: "REJECTED",
        confirmationStatePresent: false,
        providerSubmissionReferenceHash: null,
        safeMessage: "Ashby returned a finalization error",
      };
    }
    const result = body.data?.submitMultipleFormsAction;
    const application = result?.applicationFormResult;
    const surveys = Array.isArray(result?.surveyFormResults)
      ? (result.surveyFormResults as SubmitResult[])
      : null;
    if (
      application?.__typename === "FormRender" ||
      surveys?.some((value) => value?.__typename === "FormRender")
    ) {
      if (
        application?.__typename === "FormSubmitSuccess" ||
        surveys?.some((value) => value?.__typename === "FormSubmitSuccess")
      ) {
        return indeterminate("Ashby reported partial form results; do not submit again");
      }
      return {
        interactionAttempted: true,
        outcome: "REJECTED",
        confirmationStatePresent: false,
        providerSubmissionReferenceHash: null,
        safeMessage: "Ashby returned provider validation state",
      };
    }
    let requestedSurveys: unknown;
    try {
      requestedSurveys = (
        matching!.postDataJSON() as { variables?: { surveyIdentifiers?: unknown } }
      ).variables?.surveyIdentifiers;
    } catch {
      /* Unrecognized participation remains unknown. */
    }
    const expectedSurveys = expectedForms.filter((f) => f.classification === "SURVEY");
    if (
      expectedSurveys.length > 0 ||
      (Array.isArray(requestedSurveys) && requestedSurveys.length > 0) ||
      (surveys && surveys.length > 0)
    ) {
      if (
        surveys === null ||
        !Array.isArray(requestedSurveys) ||
        surveys.length !== requestedSurveys.length ||
        surveys.length !== expectedSurveys.length
      ) {
        return indeterminate(
          "Ashby returned incomplete or unexpected survey participation; do not submit again",
        );
      }
      // Saved FormSubmitSuccess contains only `_`, not form identity. Positional success is insufficient.
      return indeterminate(
        "Ashby survey result identity correlation remains unverified; do not submit again",
      );
    }
    if (!Array.isArray(requestedSurveys) || requestedSurveys.length !== 0) {
      return indeterminate("Ashby submission participation was not verified");
    }
    if (
      application?.__typename === "FormSubmitSuccess" &&
      surveys !== null &&
      surveys.every((value) => value?.__typename === "FormSubmitSuccess")
    ) {
      const signature = `ASHBY|${ASHBY_SUBMISSION_OPERATION}|FormSubmitSuccess|${surveys.length}`;
      return {
        interactionAttempted: true,
        outcome: "ACCEPTED",
        confirmationStatePresent: true,
        providerSubmissionReferenceHash: createHash("sha256").update(signature).digest("hex"),
        safeMessage: "Ashby confirmed application submission",
      };
    }
    return indeterminate("Ashby returned an unrecognized finalization state");
  } finally {
    page.off("request", onRequest);
    page.off("response", onResponse);
  }
}

export function isAshbySubmissionRequest(
  request: Pick<Request, "url" | "method" | "postDataJSON">,
): boolean {
  let url: URL;
  try {
    url = new URL(request.url());
  } catch {
    return false;
  }
  if (
    request.method() !== "POST" ||
    url.hostname !== "jobs.ashbyhq.com" ||
    url.pathname !== "/api/non-user-graphql"
  ) {
    return false;
  }
  try {
    return (
      (request.postDataJSON() as { operationName?: unknown }).operationName ===
      ASHBY_SUBMISSION_OPERATION
    );
  } catch {
    return false;
  }
}

function indeterminate(message: string): SubmissionAttempt {
  return {
    interactionAttempted: true,
    outcome: "INDETERMINATE",
    confirmationStatePresent: false,
    providerSubmissionReferenceHash: null,
    safeMessage: message,
  };
}

/** New, visible application receipt at the same requisition, after the form disappears. */
async function visibleApplicationConfirmation(
  page: Page,
  destination: string,
  requireFormGone = true,
): Promise<boolean> {
  try {
    const before = new URL(destination),
      after = new URL(page.url());
    const identity = (path: string) => path.replace(/\/(application\/?)?$/, "");
    if (
      before.protocol !== "https:" ||
      before.hostname !== "jobs.ashbyhq.com" ||
      after.origin !== before.origin ||
      identity(after.pathname) !== identity(before.pathname)
    ) {
      return false;
    }
    if (
      requireFormGone &&
      (await page
        .locator(
          'form[data-ashby-application-form], [data-testid="application-form"], .ashby-application-form-container',
        )
        .locator(
          'input:not([type="hidden"]),textarea,select,button[type="submit"],.ashby-application-form-submit-button',
        )
        .filter({ visible: true })
        .count()) > 0
    ) {
      return false;
    }
    const receipts = page
      .locator(
        '.ashby-application-form-success-container, [data-testid="application-confirmation"], [role="status"], h1, h2',
      )
      .filter({ visible: true });
    for (const receipt of await receipts.all()) {
      const text = (await receipt.innerText()).replace(/\s+/g, " ").trim();
      if (
        /\b(?:your application (?:has been |was )?(?:successfully )?(?:submitted|received)|application submitted successfully|thank you for applying)\b/i.test(
          text,
        )
      ) {
        return true;
      }
    }
    return false;
  } catch {
    return false;
  }
}
function visibleAccepted(destination: string): SubmissionAttempt {
  return {
    interactionAttempted: true,
    outcome: "ACCEPTED",
    confirmationStatePresent: true,
    applicationConfirmationSource: "VISIBLE_APPLICATION_SUCCESS",
    providerSubmissionReferenceHash: createHash("sha256")
      .update(`ASHBY|VISIBLE_APPLICATION_SUCCESS|${destination}`)
      .digest("hex"),
    safeMessage: "The employer displayed application submission confirmation",
  };
}

/** Only an explicit visible nonacceptance at this requisition is a rejection. */
async function visibleSubmissionRejection(page: Page, destination: string): Promise<string | null> {
  try {
    const before = new URL(destination),
      after = new URL(page.url());
    const identity = (path: string) => path.replace(/\/(application\/?)?$/, "");
    if (
      after.origin !== before.origin ||
      after.hostname !== "jobs.ashbyhq.com" ||
      identity(after.pathname) !== identity(before.pathname)
    ) {
      return null;
    }
    for (const alert of await page
      .locator('[role="alert"],.ashby-application-form-error')
      .filter({ visible: true })
      .all()) {
      const text = (await alert.innerText()).replace(/\s+/g, " ").trim();
      if (
        /(?:application|submission).{0,100}(?:not (?:submitted|accepted)|rejected|blocked.{0,40}spam)|(?:spam).{0,80}(?:submission|application).{0,30}(?:blocked|rejected)/i.test(
          text,
        )
      ) {
        return createHash("sha256").update(text).digest("hex");
      }
    }
  } catch {
    /* An unreadable page cannot prove rejection. */
  }
  return null;
}

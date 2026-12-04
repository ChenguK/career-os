export interface ExpectedSubmissionForm {
  formId: string;
  classification: "APPLICATION" | "SURVEY";
  disposition: "ANSWER" | "SKIP";
  required: boolean;
}
export interface CorrelatedFormResult {
  formId: string;
  classification: "APPLICATION" | "SURVEY";
  outcome: "ACCEPTED" | "REJECTED" | "UNKNOWN";
}
/** Requires verified provider form identities, not positional array agreement. */
export function correlateSubmissionParticipation(
  expected: readonly ExpectedSubmissionForm[],
  actual: readonly CorrelatedFormResult[],
  verifiedIdentityContract: boolean,
): "FULLY_VERIFIED" | "PARTIAL" | "REJECTED" | "UNKNOWN" {
  const key = (f: { formId: string; classification: string }) =>
    JSON.stringify([f.classification, f.formId]);
  if (
    expected.some(
      (f) =>
        !["APPLICATION", "SURVEY"].includes(f.classification) ||
        !["ANSWER", "SKIP"].includes(f.disposition),
    ) ||
    actual.some(
      (f) =>
        !["APPLICATION", "SURVEY"].includes(f.classification) ||
        !["ACCEPTED", "REJECTED", "UNKNOWN"].includes(f.outcome),
    ) ||
    !verifiedIdentityContract ||
    expected.filter((f) => f.classification === "APPLICATION").length !== 1 ||
    expected.some((f) => !f.formId || (f.disposition === "SKIP" && f.required)) ||
    new Set(expected.map(key)).size !== expected.length ||
    new Set(actual.map(key)).size !== actual.length ||
    actual.some((f) => !expected.some((e) => key(e) === key(f)))
  ) {
    return "UNKNOWN";
  }
  const accepted = actual.filter((f) => f.outcome === "ACCEPTED").length;
  if (actual.some((f) => f.outcome === "REJECTED")) {
    return accepted ? "PARTIAL" : "REJECTED";
  }
  if (actual.length !== expected.length) {
    return accepted ? "PARTIAL" : "UNKNOWN";
  }
  if (actual.some((f) => f.outcome !== "ACCEPTED")) {
    return accepted ? "PARTIAL" : "UNKNOWN";
  }
  return "FULLY_VERIFIED";
}

/** Core verification cannot accept a provider adapter's incomplete survey receipt. */
export function enforceSubmissionParticipation(
  attempt: import("./adapters/AtsAdapter.js").SubmissionAttempt,
  expected: readonly ExpectedSubmissionForm[] = [],
): import("./adapters/AtsAdapter.js").SubmissionAttempt {
  // An application-specific public receipt confirms the application, without
  // asserting separately correlated survey receipts.
  if (
    expected.filter((f) => f.classification === "APPLICATION").length === 1 &&
    !expected.some((f) => f.required && f.disposition === "SKIP") &&
    attempt.applicationConfirmationSource === "VISIBLE_APPLICATION_SUCCESS" &&
    attempt.interactionAttempted &&
    attempt.outcome === "ACCEPTED" &&
    attempt.confirmationStatePresent &&
    attempt.providerSubmissionReferenceHash
  ) {
    return attempt;
  }
  if (!expected.some((f) => f.classification === "SURVEY")) {
    return attempt;
  }
  const verdict = correlateSubmissionParticipation(
    expected,
    attempt.formResults ?? [],
    attempt.identityCorrelationVerified === true,
  );
  if (
    verdict === "FULLY_VERIFIED" &&
    attempt.outcome === "ACCEPTED" &&
    attempt.confirmationStatePresent
  ) {
    return attempt;
  }
  return {
    ...attempt,
    outcome: verdict === "REJECTED" ? "REJECTED" : "INDETERMINATE",
    confirmationStatePresent: false,
    providerSubmissionReferenceHash: null,
    safeMessage:
      verdict === "PARTIAL"
        ? "Partial provider form receipt; do not repeat submission"
        : "Complete expected form participation is not verified; do not repeat submission",
  };
}

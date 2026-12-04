import type { BrowserObservation } from "./BrowserObservation.js";
import { ObservationContractError } from "./ObservationContract.js";
import { BackendRequestError } from "./backend/CareerOsClient.js";
export type ObservationPhase =
  | "FORM_DISCOVERY"
  | "SCHEMA_CAPTURE"
  | "CONTROL_COLLECTION"
  | "CONTROL_NORMALIZATION"
  | "CONTRACT_VALIDATION"
  | "SNAPSHOT_PERSISTENCE";
export interface ObservationProgress {
  provider: string;
  phase: ObservationPhase;
  operation: ObservationPhase;
  formDiscovered: boolean;
  collectionBegan: boolean;
  controlCount: number | null;
  normalizationBegan: boolean;
  persistenceBegan: boolean;
  persistenceCompleted: boolean;
  providerMutated: false;
  observedAt: string;
  browserObservation?: BrowserObservation;
  inspection?: import("./ObservationContract.js").FormInspectionEvidence;
}
export interface ObservationFailureEvidence extends ObservationProgress {
  category: string;
  exceptionType: "Error" | "TypeError" | "TimeoutError" | "Unknown";
  httpStatus: number | null;
  reportingFailed: boolean;
  reason: string | null;
  reportingHttpStatus: number | null;
}
export const failurePrefix = "CAREEROS_OBSERVATION_FAILURE:";
export class ObservationRunFailure extends Error {
  constructor(
    readonly evidence: ObservationFailureEvidence,
    readonly original: unknown,
    readonly reportingError?: unknown,
  ) {
    super(`Application form inspection failed: ${evidence.category} at ${evidence.phase}`, {
      cause: original,
    });
  }
}
export class RecoveryStageFailure extends Error {
  constructor(
    readonly stage: string,
    readonly original: unknown,
  ) {
    super(`Recovery failed at ${stage}`, { cause: original });
  }
}
export class ObservationNavigationError extends Error {
  constructor(
    readonly category:
      | "NAVIGATION_FAILED"
      | "NAVIGATION_TIMEOUT"
      | "BROWSER_DISCONNECTED"
      | "DESTINATION_RESTRICTED",
    readonly original: unknown,
  ) {
    super(category, { cause: original });
  }
}

export function failureEvidence(
  error: unknown,
  progress: ObservationProgress,
): ObservationFailureEvidence {
  const legacyCode =
    error instanceof Error &&
    "code" in error &&
    typeof error.code === "string" &&
    [
      "ASHBY_FORM_ENTRY_NOT_FOUND",
      "ASHBY_FORM_NOT_OPENED",
      "ASHBY_APPLICATION_ROOT_NOT_FOUND",
      "ASHBY_STABLE_FIELD_ID_MISSING",
      "ASHBY_SEARCHABLE_SELECT_IDENTITY_MISSING",
      "ASHBY_SEARCHABLE_SELECT_IDENTITY_AMBIGUOUS",
      "ASHBY_UNSUPPORTED_LAYOUT",
      "ASHBY_OBSERVATION_PERSIST_FAILED",
    ].includes(error.code)
      ? error.code
      : null;
  const category =
    error instanceof ObservationNavigationError
      ? error.category
      : error instanceof ObservationContractError
        ? error.code
        : (legacyCode ??
          (progress.phase === "SNAPSHOT_PERSISTENCE"
            ? "OBSERVATION_PERSISTENCE_FAILED"
            : "OBSERVATION_INTERNAL_ERROR"));
  const underlying = error instanceof ObservationNavigationError ? error.original : error;
  const name = underlying instanceof Error ? underlying.name : "";
  return {
    ...progress,
    ...(error instanceof ObservationContractError && error.inspection
      ? { inspection: error.inspection }
      : {}),
    category,
    exceptionType: ["Error", "TypeError", "TimeoutError"].includes(name)
      ? (name as ObservationFailureEvidence["exceptionType"])
      : "Unknown",
    httpStatus: error instanceof BackendRequestError ? error.status : null,
    reason: error instanceof BackendRequestError ? error.observationFailureReason : null,
    reportingFailed: false,
    reportingHttpStatus: null,
    observedAt: new Date().toISOString(),
  };
}
export function safeFailureLine(error: unknown): string {
  if (error instanceof ObservationRunFailure) {
    return failurePrefix + JSON.stringify(error.evidence);
  }
  if (error instanceof RecoveryStageFailure) {
    return `CAREEROS_RECOVERY_FAILURE:${error.stage}`;
  }
  return "CareerOS worker failed; detailed observation diagnostic unavailable";
}

export function providerFailureCode(error: unknown): string | null {
  if (
    typeof error === "object" &&
    error !== null &&
    "code" in error &&
    typeof error.code === "string" &&
    /^[A-Z][A-Z0-9]*(?:_[A-Z0-9]+)+$/.test(error.code)
  ) {
    // The legacy event column has a closed database vocabulary. New browser
    // conditions belong in structured observation/attempt evidence, not this enum.
    const legacyCodes = new Set([
      "ASHBY_FORM_ENTRY_NOT_FOUND",
      "ASHBY_FORM_NOT_OPENED",
      "ASHBY_APPLICATION_ROOT_NOT_FOUND",
      "ASHBY_STABLE_FIELD_ID_MISSING",
      "ASHBY_SEARCHABLE_SELECT_IDENTITY_MISSING",
      "ASHBY_SEARCHABLE_SELECT_IDENTITY_AMBIGUOUS",
      "ASHBY_UNSUPPORTED_LAYOUT",
      "ASHBY_OBSERVATION_PERSIST_FAILED",
      "CUSTOM_VALIDATION_UNSUPPORTED",
      "CUSTOM_REQUIREDNESS_UNRESOLVED",
      "CUSTOM_FIELD_IDENTITY_MISSING",
      "CUSTOM_FIELD_IDENTITY_AMBIGUOUS",
      "CUSTOM_OPTION_IDENTITY_MISSING",
      "CUSTOM_OPTION_IDENTITY_AMBIGUOUS",
      "APPLICATION_FORM_NOT_FOUND",
      "APPLICATION_FORM_AMBIGUOUS",
    ]);
    return legacyCodes.has(error.code) ? error.code : null;
  }
  return null;
}

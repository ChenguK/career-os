import { mismatchCategories } from "./FormCompatibilityDiagnostics.js";
import { providerFailureCode } from "./ObservationFailure.js";
import {
  classifyApprovedFieldIdentity,
  hasApprovedFieldValue,
} from "./ApprovedFieldExecutionIdentity.js";
import type { PreparationLocalExecutionStage } from "./domain.js";
import type { PreparationExecutionTerminalStatus } from "./domain.js";
export interface PreparationExecutionEvidence {
  browserStarted: boolean;
  providerContactStarted: boolean;
  providerMutationStarted: boolean;
  fieldInteractionStarted: boolean;
}
export interface PreparationFailureClassification {
  terminalStatus: Extract<
    PreparationExecutionTerminalStatus,
    "FAILED_LOCAL" | "FAILED_AFTER_CONTACT" | "FAILED_AFTER_MUTATION"
  >;
  safeFailureClassification: string;
}
/** Provider-neutral, evidence-derived failure semantics. It never uses provider identity. */
export function classifyPreparationFailure(
  e: PreparationExecutionEvidence,
): PreparationFailureClassification {
  if (e.providerMutationStarted || e.fieldInteractionStarted) {
    return {
      terminalStatus: "FAILED_AFTER_MUTATION",
      safeFailureClassification: "PREPARATION_FAILED_AFTER_MUTATION",
    };
  }
  if (e.providerContactStarted) {
    return {
      terminalStatus: "FAILED_AFTER_CONTACT",
      safeFailureClassification: "PREPARATION_FAILED_AFTER_CONTACT",
    };
  }
  return {
    terminalStatus: "FAILED_LOCAL",
    safeFailureClassification: e.browserStarted
      ? "BROWSER_CONTEXT_OR_PAGE_FAILED"
      : "LOCAL_PRE_PROVIDER_FAILURE",
  };
}
export interface ExecutionIdentity {
  sessionId: number;
  preparationApprovalId: number;
  planHash: string;
  uploadOperationId?: string;
  applicationExecutionId?: string;
  fieldsOnly?: boolean;
}
export function validateExecutionContract(
  applicationId: number,
  identity: ExecutionIdentity,
  contract: import("./domain.js").PreparationExecutionContract,
): void {
  if (
    contract.applicationId !== applicationId ||
    contract.sessionId !== identity.sessionId ||
    contract.preparationApprovalId !== identity.preparationApprovalId ||
    contract.planHash !== identity.planHash
  ) {
    throw new Error("Backend execution contract identity does not match");
  }
  if (
    contract.approvalVersion <= 0 ||
    contract.executionAuthorizationId <= 0 ||
    contract.approvedFieldPlanId <= 0 ||
    contract.snapshotId <= 0 ||
    !contract.schemaVersion ||
    !/^[0-9a-f]{64}$/.test(contract.snapshotFingerprint) ||
    contract.fields.some(
      (field) =>
        field.source !== "PREPARATION_APPROVAL" ||
        field.sourceRecordId !== contract.preparationApprovalId ||
        !Number.isFinite(Date.parse(field.sourceVerifiedAt)),
    )
  ) {
    throw new Error("Backend execution contract is incomplete or contains mutable authority");
  }
  if (
    contract.authorizationStatus !== "CURRENT" ||
    !Number.isFinite(Date.parse(contract.expiresAt))
  ) {
    throw new Error("Preparation execution authorization is inactive or malformed");
  }
  if (
    contract.fields.some(
      (field) => classifyApprovedFieldIdentity(field) === "INSUFFICIENT_EXECUTION_IDENTITY",
    )
  ) {
    throw new Error("EXECUTABLE_FIELD_EXTERNAL_ID_MISSING");
  }
  if (
    !Number.isSafeInteger(contract.expectedExecutableFieldCount) ||
    contract.expectedExecutableFieldCount < 0 ||
    contract.fields.length !== contract.expectedExecutableFieldCount
  ) {
    throw new Error("EXECUTABLE_FIELD_COUNT_MISMATCH");
  }
  if (new Set(contract.fields.map((field) => field.externalId)).size !== contract.fields.length) {
    throw new Error("EXECUTABLE_FIELD_EXTERNAL_ID_DUPLICATE");
  }
  if (
    contract.fields.some(
      (field) => !["TEXT", "BOOLEAN", "NUMBER", "SINGLE_SELECT"].includes(field.answerType),
    )
  ) {
    throw new Error("EXECUTABLE_FIELD_TYPE_UNSUPPORTED");
  }
  if (contract.fields.some((field) => !hasApprovedFieldValue(field))) {
    throw new Error("EXECUTABLE_FIELD_APPROVED_VALUE_MISSING");
  }
  const excluded = new Set([
    ...contract.intentionallyUnmappedOptionalIds,
    ...contract.materials.map((material) => material.externalId),
  ]);
  if (contract.fields.some((field) => excluded.has(field.externalId))) {
    throw new Error("EXECUTION_CONTRACT_ITEM_LEAKAGE");
  }
  if (contract.submissionMode !== "PREPARE_ONLY" || contract.uploadAuthorized !== false) {
    throw new Error("Execution contract exceeds preparation-only authority");
  }
}
export function sanitizedExecutionError(
  stage: PreparationLocalExecutionStage,
  error: unknown,
): string {
  if (
    error &&
    typeof error === "object" &&
    "safeCode" in error &&
    typeof error.safeCode === "string" &&
    mismatchCategories.some((category) => category === error.safeCode)
  ) {
    return error.safeCode;
  }
  if (stage === "ADAPTER_RESOLUTION") {
    return "ADAPTER_UNAVAILABLE";
  }
  if (stage === "CAPABILITY_RESOLUTION") {
    return "REQUIRED_CAPABILITY_UNAVAILABLE";
  }
  if (stage === "BROWSER_LAUNCH") {
    return "BROWSER_LAUNCH_FAILED";
  }
  if (stage === "BROWSER_CONTEXT_CREATION") {
    return "BROWSER_CONTEXT_CREATION_FAILED";
  }
  if (stage === "PAGE_CREATION") {
    return "PAGE_CREATION_FAILED";
  }
  if (stage === "NAVIGATION_SETUP") {
    return "NAVIGATION_SETUP_FAILED";
  }
  if (stage === "NAVIGATION_REQUEST") {
    return "NAVIGATION_REQUEST_FAILED";
  }
  if (stage === "PROVIDER_CONTACT") {
    return "PROVIDER_CONTACT_FAILED";
  }
  if (stage === "FIELD_EXECUTION") {
    return providerFailureCode(error) ?? "FIELD_OPERATION_FAILED";
  }
  if (stage === "MATERIAL_UPLOAD") {
    return "MATERIAL_CAPABILITY_FAILED";
  }
  if (stage === "PROVIDER_VERIFICATION") {
    return "PROVIDER_VERIFICATION_FAILED";
  }
  if (stage === "EXECUTION_COMPLETION") {
    return "EXECUTION_COMPLETION_FAILED";
  }
  return "LOCAL_EXECUTION_VALIDATION_FAILED";
}

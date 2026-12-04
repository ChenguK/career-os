import type { ApprovedFieldPlanItem, FormObservation, ObservedQuestionRecord } from "./domain.js";
import {
  compareProviderForm,
  FormCompatibilityError,
  formDiagnostic,
  acceptsFormat,
  structuralHash,
  formatCode,
  observedFormatCodes,
} from "./FormCompatibilityDiagnostics.js";

export function assertApprovedProviderSurface(
  observed: FormObservation,
  questions: readonly ObservedQuestionRecord[],
  materials: readonly { externalId: string; materialType?: string | null; required?: boolean }[],
  restoredExternalIds?: readonly string[],
) {
  const diagnostics = compareProviderForm(observed, questions, materials, restoredExternalIds);
  const mismatch = diagnostics.find((d) => d.material || d.applicantInputRequired);
  if (mismatch) {
    throw new FormCompatibilityError(mismatch);
  }
  return diagnostics;
}
export function assertUploadAccepts(
  observed: FormObservation,
  contract: {
    externalId: string;
    materialType: string;
    materialFilename: string;
    materialMimeType: string;
  },
): void {
  const matches = observed.materialRequirements.filter(
    (m) => m.externalFieldId === contract.externalId,
  );
  const base = {
    itemKind: "DOCUMENT" as const,
    requirementIdentityHash: structuralHash(contract.externalId),
    expectedControlType: "FILE" as const,
    observedControlType: matches.length === 1 ? ("FILE" as const) : ("NONE" as const),
  };
  if (matches.length !== 1 || matches[0].materialType !== contract.materialType) {
    throw new FormCompatibilityError(
      formDiagnostic("DOCUMENT_CONTROL_MISSING", "COMPATIBILITY_VALIDATION", base),
    );
  }
  const extension = contract.materialFilename.includes(".")
    ? "." + contract.materialFilename.split(".").at(-1)
    : "";
  if (!acceptsFormat(matches[0].acceptTypes, contract.materialMimeType, extension)) {
    throw new FormCompatibilityError(
      formDiagnostic("DOCUMENT_FORMAT_UNSUPPORTED", "COMPATIBILITY_VALIDATION", {
        ...base,
        expectedFormat: formatCode(contract.materialMimeType),
        observedFormats: observedFormatCodes(matches[0].acceptTypes ?? null),
      }),
    );
  }
}

export type ApprovedFieldIdentityClassification =
  "CANONICAL_AND_EXTERNAL_IDENTITY" | "EXTERNAL_IDENTITY_ONLY" | "INSUFFICIENT_EXECUTION_IDENTITY";

export function classifyApprovedFieldIdentity(
  field: Pick<ApprovedFieldPlanItem, "externalId" | "canonicalKey">,
): ApprovedFieldIdentityClassification {
  if (!field.externalId?.trim()) {
    return "INSUFFICIENT_EXECUTION_IDENTITY";
  }
  return field.canonicalKey?.trim() ? "CANONICAL_AND_EXTERNAL_IDENTITY" : "EXTERNAL_IDENTITY_ONLY";
}

export function hasApprovedFieldValue(field: ApprovedFieldPlanItem): boolean {
  if (field.answerType === "TEXT") {
    return field.textValue !== null;
  }
  if (field.answerType === "BOOLEAN") {
    return field.booleanValue !== null;
  }
  if (field.answerType === "NUMBER") {
    return field.numberValue !== null && Number.isFinite(field.numberValue);
  }
  if (field.answerType === "SINGLE_SELECT") {
    if (field.selectionBinding?.disposition === "SKIP") {
      return !field.selectionBinding.required && field.textValue === "null";
    }
    if (field.textValue === null) {
      return false;
    }
    try {
      const selection = JSON.parse(field.textValue) as {
        externalOptionId?: unknown;
        value?: unknown;
      };
      return (
        typeof selection.externalOptionId === "string" &&
        selection.externalOptionId.length > 0 &&
        typeof selection.value === "string"
      );
    } catch {
      return false;
    }
  }
  return false;
}

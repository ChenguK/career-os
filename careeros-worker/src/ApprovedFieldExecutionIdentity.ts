import type { ApprovedFieldPlanItem } from "./domain.js";

export type ApprovedFieldIdentityClassification =
  "CANONICAL_AND_EXTERNAL_IDENTITY" | "EXTERNAL_IDENTITY_ONLY" |
  "INSUFFICIENT_EXECUTION_IDENTITY";

export function classifyApprovedFieldIdentity(
  field: Pick<ApprovedFieldPlanItem, "externalId" | "canonicalKey">,
): ApprovedFieldIdentityClassification {
  if (!field.externalId?.trim()) return "INSUFFICIENT_EXECUTION_IDENTITY";
  return field.canonicalKey?.trim()
    ? "CANONICAL_AND_EXTERNAL_IDENTITY"
    : "EXTERNAL_IDENTITY_ONLY";
}

export function hasApprovedFieldValue(field: ApprovedFieldPlanItem): boolean {
  if (field.answerType === "TEXT") return field.textValue !== null;
  if (field.answerType === "BOOLEAN") return field.booleanValue !== null;
  if (field.answerType === "NUMBER")
    return field.numberValue !== null && Number.isFinite(field.numberValue);
  if (field.answerType === "SINGLE_SELECT") {
    if (field.textValue === null) return false;
    try {
      const selection=JSON.parse(field.textValue) as {externalOptionId?:unknown;value?:unknown};
      return typeof selection.externalOptionId==="string" && selection.externalOptionId.length>0 &&
        typeof selection.value==="string";
    } catch { return false; }
  }
  return false;
}

import { createHash } from "node:crypto";
export interface QuestionContext {
  classification: "APPLICATION" | "SURVEY" | "UNKNOWN";
  provider: string;
  jobKey: string;
  sourceFormId: string;
  sectionId: string;
  sectionLabel: string;
  providerQuestionId: string;
  fieldId: string;
  observationVersion: string;
  confidence: "VERIFIED" | "UNKNOWN";
}
export interface ClassifiedField {
  context: QuestionContext;
  canonicalId: string;
  renderEntryId: string;
  required: boolean;
  visible: boolean;
  fieldType: string;
}
export function classifiedQuestionIdentity(context: QuestionContext): string {
  if (
    context.classification === "UNKNOWN" ||
    context.confidence !== "VERIFIED" ||
    [
      context.provider,
      context.jobKey,
      context.sourceFormId,
      context.sectionId,
      context.providerQuestionId,
      context.fieldId,
    ].some((value) => !value?.trim())
  ) {
    throw new Error("Question classification or source identity unsupported");
  }
  if (context.classification === "APPLICATION") {
    return context.providerQuestionId;
  }
  return (
    "survey:" +
    createHash("sha256")
      .update(
        JSON.stringify([
          context.provider,
          context.jobKey,
          context.classification,
          context.sourceFormId,
          context.sectionId,
          context.providerQuestionId,
        ]),
      )
      .digest("hex")
  );
}

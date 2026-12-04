import type { FormObservation, ObservedQuestion } from "./domain.js";

export type NarrativeSemanticCategory =
  | "COVER_LETTER"
  | "ADDITIONAL_INFORMATION"
  | "WHY_THIS_COMPANY"
  | "WHY_THIS_ROLE"
  | "CUSTOM_APPLICATION_RESPONSE"
  | "OTHER_OPTIONAL_NARRATIVE";
export interface NarrativeObservation {
  externalControlId: string;
  promptText: string;
  providerRequired: boolean;
  semanticCategory: NarrativeSemanticCategory;
  confidence: number;
  reviewRequired: boolean;
}

/** Semantic purpose is advisory only. externalControlId remains the sole provider interaction identity. */
export function collectNarrativeObservations(form: FormObservation): NarrativeObservation[] {
  return form.questions
    .filter((question) => question.answerType === "TEXT")
    .map(classifyQuestion)
    .filter((value): value is NarrativeObservation => value !== null);
}

function classifyQuestion(question: ObservedQuestion): NarrativeObservation | null {
  const text = question.questionText
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, " ")
    .trim();
  let semanticCategory: NarrativeSemanticCategory, confidence: number;
  const reviewRequired = false;
  if (has(text, "cover letter", "letter of interest")) {
    semanticCategory = "COVER_LETTER";
    confidence = 0.98;
  } else if (
    has(text, "why this company", "why our company", "why do you want to work", "why join")
  ) {
    semanticCategory = "WHY_THIS_COMPANY";
    confidence = 0.91;
  } else if (has(text, "why this role", "interested in this role", "interested in this position")) {
    semanticCategory = "WHY_THIS_ROLE";
    confidence = 0.91;
  } else if (
    has(
      text,
      "additional information",
      "additional comments",
      "anything else",
      "anything you d like to add",
      "anything you would like to add",
    )
  ) {
    semanticCategory = "ADDITIONAL_INFORMATION";
    confidence = 0.88;
  } else {
    return null;
  }
  return {
    externalControlId: question.externalQuestionId,
    promptText: question.questionText,
    providerRequired: question.required,
    semanticCategory,
    confidence,
    reviewRequired,
  };
}
function has(value: string, ...phrases: string[]) {
  return phrases.some((phrase) => value.includes(phrase));
}

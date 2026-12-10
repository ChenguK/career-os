import { apiRequest } from "../../shared/api/apiClient";
import type { ReviewItem, ReviewPacket } from "./questionReviewApi";
export type AnswerStyle = "DIRECT" | "FACTUAL" | "CONCISE" | "PROFESSIONAL" | "NARRATIVE";
export type ExperienceContext =
  | "PROFESSIONAL_UNSPECIFIED"
  | "UNSPECIFIED_EXPERIENCE"
  | "PAID_EMPLOYMENT"
  | "PAID_FREELANCE_CONTRACT"
  | "UNPAID_PROFESSIONAL"
  | "PERSONAL_PROJECT"
  | "OPEN_SOURCE"
  | "BOOTCAMP_PROJECT"
  | "INDEPENDENT_LEARNING"
  | "HANDS_ON_TOTAL"
  | "COMMERCIAL_PRODUCTION"
  | "TRAINING_COURSEWORK"
  | "VOLUNTEER"
  | "UNVERIFIED_RESUME_INFERENCE";
export interface Experience {
  duration: number;
  unit: string;
  approximate: boolean;
  context: ExperienceContext;
  organization: string | null;
  workDescription: string | null;
  scope: string;
  engagementRevisionId: number | null;
  startDate?: string | null;
  endDate?: string | null;
}
export interface SavedTestimony {
  id: number;
  topic: string;
  statement: string;
  context: ExperienceContext;
  reusable: boolean;
}
export interface ClarificationDecision {
  kind: string;
  topic: string | null;
  prompt: string;
  known: string[];
  missing: string[];
  narrative: boolean;
  aiAllowed: boolean;
  writingAvailable: boolean;
  parentQuestionId: string | null;
  knowledgeId: number | null;
  experience: Experience | null;
  engagements: { id: number; description: string }[];
  handling?: {
    savedTestimony?: SavedTestimony[];
    factualAnswer?: string | null;
    answerStyles?: AnswerStyle[];
    recommendedStyle?: AnswerStyle;
    selectedStyle?: AnswerStyle;
    savedStyle?: AnswerStyle | null;
    hasVerifiedDraft?: boolean;
    format: string;
    prompt: string;
    known: string[];
    savedDraft: string | null;
    proposedFactId: number | null;
    savedNotes: string | null;
    writingEligible: boolean;
    message: string;
    contextAvailable?: boolean;
    writingProgress?: { state: string; message: string; retryAt?: string | null };
    references?: { id: string; kind: string; text: string }[];
  };
  summary?: {
    requestedCategory: string;
    requestedValue: string | null;
    format: string;
    supporting: { id: string; kind: string; text: string }[];
    narrativeAvailable: boolean;
    explanation: string;
  };
}
export interface ClarificationInput extends Omit<Experience, "context"> {
  context: ExperienceContext | null;
  externalId: string;
  expectedFingerprint: string;
  parentRevisionId: number | null;
  generate?: boolean;
  fresh?: boolean;
  style?: AnswerStyle;
  rewrite?: boolean;
  previousAnswer?: string;
}
export interface ClarificationSuggestion {
  knowledgeId: number | null;
  text: string;
  message: string;
  generated: boolean;
  provider: string | null;
  model: string | null;
  requiresFactConfirmation?: boolean;
  failureCategory?: string;
  retryable?: boolean;
  writingState?: string;
  retryAt?: string | null;
  operation?: WritingStatus;
}
export interface DraftFinding {
  type: string;
  explanation: string;
  quote: string | null;
  evidenceIds: string[];
  start: number | null;
  end: number | null;
  suggestion: string | null;
  locallyProposed: boolean;
}
export interface WritingStatus {
  draftReview?: {
    text: string;
    issues: string[];
    correction: string | null;
    findings?: DraftFinding[];
  } | null;
  staleEvidence?: boolean;
  targetChanged?: boolean;
  factualAnswer?: string | null;
  id: string;
  state: string;
  stage: string;
  message: string;
  retryAt: string | null;
  style: AnswerStyle;
  answerAtStart: string | null;
  result: ClarificationSuggestion | null;
}
const base = (app: number) => `/api/applications/${app}/question-review/clarification`;
export const getClarification = (
  app: number,
  item: Pick<ReviewItem, "externalId" | "fingerprint">,
) =>
  apiRequest<ClarificationDecision>(
    `${base(app)}?${new URLSearchParams({ externalId: item.externalId, expectedFingerprint: item.fingerprint })}`,
  );
export const suggestClarification = (app: number, input: ClarificationInput) =>
  input.generate && input.style !== "DIRECT"
    ? queueWriting(app, "EXPERIENCE", input, input.previousAnswer)
    : apiRequest<ClarificationSuggestion>(`${base(app)}/draft`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(input),
      });
export const confirmClarification = (
  app: number,
  item: ReviewItem,
  knowledgeId: number,
  answer: string,
  factsConfirmed = true,
  deferApproval = false,
) =>
  apiRequest<ReviewPacket>(`${base(app)}/confirm`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({
      externalId: item.externalId,
      expectedFingerprint: item.fingerprint,
      knowledgeId,
      answer,
      factsConfirmed,
      ...(deferApproval ? { deferApproval: true } : {}),
    }),
  });

export const suggestContextualAnswer = (
  app: number,
  item: Pick<ReviewItem, "externalId" | "fingerprint">,
  fresh = false,
  style?: AnswerStyle,
  rewrite = false,
  previousAnswer?: string,
) =>
  style !== "DIRECT"
    ? queueWriting(
        app,
        "CONTEXTUAL",
        {
          externalId: item.externalId,
          expectedFingerprint: item.fingerprint,
          fresh,
          style,
          rewrite,
          previousAnswer,
        },
        previousAnswer,
      )
    : apiRequest<ClarificationSuggestion>(`${base(app)}/contextual-draft`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          externalId: item.externalId,
          expectedFingerprint: item.fingerprint,
          ...(fresh ? { fresh: true } : {}),
          ...(style ? { style } : {}),
          ...(rewrite ? { rewrite: true, previousAnswer } : {}),
        }),
      });

export const suggestGeneralAnswer = (
  app: number,
  item: Pick<ReviewItem, "externalId" | "fingerprint">,
  notes: string,
  generate = true,
  fresh = false,
  style?: AnswerStyle,
  rewrite = false,
  previousAnswer?: string,
) =>
  generate && style !== "DIRECT"
    ? queueWriting(
        app,
        "GENERAL",
        {
          externalId: item.externalId,
          expectedFingerprint: item.fingerprint,
          notes,
          generate,
          fresh,
          style,
          rewrite,
          previousAnswer,
        },
        previousAnswer,
      )
    : apiRequest<ClarificationSuggestion>(`${base(app)}/general-draft`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          externalId: item.externalId,
          expectedFingerprint: item.fingerprint,
          notes,
          generate,
          ...(fresh ? { fresh: true } : {}),
          ...(style ? { style } : {}),
          ...(rewrite ? { rewrite: true, previousAnswer } : {}),
        }),
      });

export const getWritingStatus = (
  app: number,
  item: Pick<ReviewItem, "externalId" | "fingerprint">,
) =>
  apiRequest<WritingStatus | null>(
    `${base(app)}/writing?${new URLSearchParams({ externalId: item.externalId, expectedFingerprint: item.fingerprint })}`,
  );
async function queueWriting(
  app: number,
  kind: string,
  input: unknown,
  answerAtStart?: string,
): Promise<ClarificationSuggestion> {
  const operation = await apiRequest<WritingStatus>(`${base(app)}/writing`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ kind, input, answerAtStart: answerAtStart ?? "" }),
  });
  return {
    knowledgeId: null,
    text: "",
    message: operation.message,
    generated: false,
    provider: null,
    model: null,
    writingState: "BACKGROUND",
    operation,
  };
}

export const confirmExperience = (
  app: number,
  item: Pick<ReviewItem, "externalId" | "fingerprint">,
  topic: string,
  statement: string,
  context: ExperienceContext,
  reusable: boolean,
  parentRevisionId: number | null = null,
) =>
  apiRequest<{ id: number }>(`${base(app)}/experience`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({
      externalId: item.externalId,
      expectedFingerprint: item.fingerprint,
      topic,
      statement,
      context,
      reusable,
      confirmed: true,
      parentRevisionId,
    }),
  });
export const recheckWriting = (
  app: number,
  item: Pick<ReviewItem, "externalId" | "fingerprint">,
  operationId?: string,
) =>
  apiRequest<WritingStatus>(
    `${base(app)}/writing/recheck${operationId ? "?" + new URLSearchParams({ operationId }) : ""}`,
    {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ externalId: item.externalId, expectedFingerprint: item.fingerprint }),
    },
  );

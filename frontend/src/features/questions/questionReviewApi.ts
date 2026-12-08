import { apiRequest } from "../../shared/api/apiClient";
import type { Question, QuestionContext } from "./questionsApi";
export interface ReviewItem {
  externalId: string;
  fingerprint: string;
  questionId: number | null;
  questionText: string;
  answerType: string;
  factualAnswerType?: string;
  required: boolean;
  employerSelectionRequired?: boolean;
  referenceAnswer?: string | null;
  context: QuestionContext | null;
  options: { value: string; label: string }[];
  state:
    | "UNANSWERED"
    | "DRAFT"
    | "APPROVED"
    | "CHANGED"
    | "SKIPPED"
    | "BLOCKED"
    | "INTERACTION_REQUIRED";
  answer: string | null;
  reason: string;
}
export interface ReviewPacket {
  applicationId: number;
  company: string | null;
  role: string;
  items: ReviewItem[];
  approved: number;
  skipped: number;
  unresolved: number;
  historicalUncertain: boolean;
  automaticallyResolved?: number;
  interactionRequired?: number;
}
const base = (app: number) => `/api/applications/${app}/question-review`;
export const getQuestionReview = (app: number) =>
  apiRequest<ReviewPacket>(base(app), { cache: "no-store" });
const write = (app: number, item: ReviewItem, action: string, answer?: string) =>
  apiRequest<Question | ReviewPacket>(`${base(app)}/${action}`, {
    method: action === "answer" ? "PUT" : "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({
      externalId: item.externalId,
      expectedFingerprint: item.fingerprint,
      answer,
    }),
  });
export const saveReviewAnswer = (app: number, item: ReviewItem, answer: string) =>
  write(app, item, "answer", answer) as Promise<Question>;
export const approveReviewAnswer = (app: number, item: ReviewItem, answer: string) =>
  write(app, item, "approve", answer) as Promise<Question>;
export const skipReviewQuestion = (app: number, item: ReviewItem) =>
  write(app, item, "skip") as Promise<ReviewPacket>;

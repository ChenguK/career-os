export type NarrativeCategory =
  | "COVER_LETTER"
  | "ADDITIONAL_INFORMATION"
  | "WHY_THIS_COMPANY"
  | "WHY_THIS_ROLE"
  | "CUSTOM_APPLICATION_RESPONSE"
  | "OTHER_OPTIONAL_NARRATIVE";
export type NarrativeStatus = "DRAFT" | "APPROVED" | "REJECTED" | "REVISED" | "STALE";
export type QuestionIntent =
  | "EMPLOYER_INTEREST"
  | "ROLE_INTEREST"
  | "QUALIFICATION"
  | "EXPERIENCE_EXAMPLE"
  | "TECHNICAL_EXPLANATION"
  | "VALUES_ALIGNMENT"
  | "CAREER_MOTIVATION"
  | "LOGISTICS"
  | "LEGAL_OR_ELIGIBILITY"
  | "DEMOGRAPHIC_OR_VOLUNTARY_DISCLOSURE"
  | "OTHER_NARRATIVE"
  | "UNKNOWN";
export type AnswerProvenance =
  "USER_AUTHORED" | "AI_ASSISTED" | "AI_GENERATED" | "IMPORTED_USER_AUTHORED" | "UNKNOWN";
export type EmployerWritingPolicy =
  "AI_ALLOWED" | "AI_ASSISTANCE_ALLOWED" | "USER_AUTHORED_REQUIRED" | "UNKNOWN";
export type ResponseReadiness =
  | "NO_RESPONSE"
  | "DRAFT_REQUIRES_USER_WORK"
  | "MISSING_EMPLOYER_CONTEXT"
  | "USER_AUTHORED_AWAITING_APPROVAL"
  | "AI_RESPONSE_AWAITING_APPROVAL"
  | "USER_AUTHORED_REQUIRED"
  | "APPROVED"
  | "EXPLICITLY_SKIPPED"
  | "BLOCKED_BY_POLICY";
export interface GeneratedNarrative {
  id: number;
  applicationId: number;
  externalControlId: string;
  promptText: string;
  providerRequired: boolean;
  policyRequired: boolean;
  semanticCategory: NarrativeCategory;
  confidence: number;
  text: string;
  status: NarrativeStatus;
  questionIntent: QuestionIntent;
  answerProvenance: AnswerProvenance;
  employerWritingPolicy: EmployerWritingPolicy;
  responseReadiness: ResponseReadiness;
  generatedAt: string;
  updatedAt: string;
}
export interface GenerationAssessment {
  eligible: boolean;
  blockers: string[];
  jobDescriptionHash: string | null;
  profileAuthorityHash: string | null;
  instructionsHash: string | null;
  resumeAuthorityHash: string | null;
}

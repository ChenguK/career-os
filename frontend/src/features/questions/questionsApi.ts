import { apiRequest } from "../../shared/api/apiClient";
export type QuestionAuthoritySource =
  | "VERIFIED_APPLICANT_PROFILE"
  | "DERIVED_VERIFIED_VALUE"
  | "VERIFIED_RESUME"
  | "CONFLICTING_VERIFIED_VALUES"
  | "APPROVED_ANSWER"
  | "APPLICATION_APPROVED_ANSWER"
  | "NO_TRUSTED_ANSWER";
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
  confidence: string;
}
export interface Question {
  context?: QuestionContext | null;
  observedFingerprint?: string | null;
  options?: { externalOptionId: string; value: string; label: string; active: boolean }[];
  id: number;
  applicationId: number;
  jobOpportunityId: number;
  companyName: string | null;
  positionTitle: string;
  lifecycleStatus: string;
  canonicalQuestionKey: string | null;
  questionText: string;
  answerType: string;
  required: boolean;
  classification: string;
  status: string;
  mappingState: "UNCONFIRMED" | "CONFIRMED" | "INTENTIONALLY_UNMAPPED" | "REVOKED" | null;
  authoritySource: QuestionAuthoritySource;
  readiness: "READY" | "UNRESOLVED" | "BLOCKED";
  blocking: boolean;
  proposedAnswer: string | null;
  approvedAnswer: string | null;
  approvedAnswerId: number | null;
  source: string;
  notes: string | null;
}
export interface Template {
  id: number;
  jobFamily: string;
  seniority: string | null;
  canonicalQuestionKey: string;
  representativeQuestion: string;
  answerType: string;
  classification: string;
  requiredByDefault: boolean;
  common: boolean;
}
export interface MappingSuggestion {
  canonicalKey: string;
  representativeQuestion: string;
  source: "EXACT_EXTERNAL_KEY" | "EXACT_TEXT" | "DETERMINISTIC_ALIAS";
  confidence: number;
  rationale: string;
}
export interface UnsafeMapping {
  canonicalKey: string;
  reasonCode: string;
  explanation: string;
}
export interface AnswerAuthorityPreview {
  source:
    | "VERIFIED_APPLICANT_PROFILE"
    | "DERIVED_VERIFIED_VALUE"
    | "VERIFIED_RESUME"
    | "CONFLICTING_VERIFIED_VALUES"
    | "APPROVED_ANSWER"
    | "APPLICATION_APPROVED_ANSWER"
    | "NO_TRUSTED_ANSWER";
  available: boolean;
}
export interface MappingOption {
  canonicalQuestionKey: string;
  representativeQuestion: string;
  answerType: string;
  classification: string;
  sources: string[];
}
export interface MappingReviewItem {
  context?: QuestionContext | null;
  mappingId: number | null;
  observedQuestionId: number;
  externalQuestionId: string;
  questionText: string;
  answerType: string;
  required: boolean;
  options: {
    id: number;
    externalOptionId: string | null;
    value: string;
    label: string;
    displayOrder: number;
    active: boolean;
  }[];
  formIdentity: {
    normalizedFormUrl: string;
    externalRequisitionId: string | null;
    externalFormKey: string | null;
  };
  mappingState: "UNCONFIRMED" | "CONFIRMED" | "INTENTIONALLY_UNMAPPED" | "REVOKED";
  canonicalQuestionKey: string | null;
  mappingSource: string | null;
  mappingConfidence: number | null;
  userConfirmed: boolean;
  confirmedAt: string | null;
  revokedAt: string | null;
  suggestions: MappingSuggestion[];
  unsafeMappings: UnsafeMapping[];
  authorityPreview: AnswerAuthorityPreview;
}
export interface MappingReview {
  applicationId: number;
  snapshotId: number;
  canonicalKeys: MappingOption[];
  questions: MappingReviewItem[];
}
export interface PreparationPlanItem {
  kind: "QUESTION" | "UPLOAD";
  externalId: string;
  label: string;
  required: boolean;
  inputType: string;
  canonicalKey: string | null;
  mappingState: string | null;
  authoritySource: string;
  status:
    | "READY"
    | "NEEDS_MAPPING"
    | "NEEDS_ANSWER"
    | "INTENTIONALLY_UNMAPPED"
    | "OPTIONAL_UNRESOLVED"
    | "BLOCKED_AUTHORITY"
    | "UNSUPPORTED";
  blocker: boolean;
  safeValue: string | null;
  artifactId: number | null;
  artifactName: string | null;
  explanation: string;
  displayOrder: number;
}
export interface PreparationPlan {
  applicationId: number;
  snapshotId: number;
  snapshotFingerprint: string;
  items: PreparationPlanItem[];
  summary: {
    totalActiveObservedInputs: number;
    requiredCount: number;
    optionalCount: number;
    readyRequired: number;
    blockedRequired: number;
    optionalUnresolved: number;
    intentionallyUnmapped: number;
    automationReady: boolean;
    blockers: string[];
  };
}
export interface PreparationApproval {
  applicationId: number;
  schemaVersion: string;
  currentPlanHash: string | null;
  status: "NONE" | "CURRENT" | "EXECUTED" | "INACTIVE" | "STALE" | "REVOKED";
  integrity: "MATCHING" | "DRIFTED" | null;
  executable: boolean;
  approvalId: number | null;
  version: number | null;
  sessionId: number | null;
  snapshotId: number | null;
  snapshotFingerprint: string | null;
  approvedPlanHash: string | null;
  approvalSource: string | null;
  approvedAt: string | null;
  revokedAt: string | null;
  items: {
    kind: string;
    externalId: string;
    required: boolean;
    inputType: string;
    mappingState: string | null;
    canonicalKey: string | null;
    authoritySource: string;
    readinessState: string;
    blocking: boolean;
    materialId: number | null;
    materialType: string | null;
  }[];
}
export interface PreparationWorkflow {
  applicationId: number;
  company: string | null;
  role: string;
  state: string;
  totalRequirements: number;
  readyCount: number;
  completedCount: number;
  needsInputCount: number;
  waitingMaterialCount: number;
  waitingVerificationCount: number;
  blockers: string[];
  manualReviewComplete: boolean;
  readyForSubmission: boolean;
  nextAction: string;
  humanRequests: {
    requirementId: string;
    category: string;
    question: string;
    expectedAnswerType: string;
    required: boolean;
    reason: string;
    reusableAllowed: boolean;
  }[];
  optionalRequests: {
    requirementId: string;
    category: string;
    question: string;
    expectedAnswerType: string;
    required: boolean;
    reason: string;
    reusableAllowed: boolean;
  }[];
  responses: {
    id: number;
    requirementId: string;
    category: string;
    expectedAnswerType: string;
    answerScope: string;
    status: string;
    userConfirmed: boolean;
    createdAt: string;
    approvedAt: string | null;
    revokedAt: string | null;
  }[];
  advanced: {
    sessionId: number;
    snapshotId: number;
    snapshotFingerprint: string;
    preparationApprovalId: number;
  } | null;
}
export const getQuestions = (applicationId?: number) =>
  apiRequest<Question[]>(`/api/questions${applicationId ? `?applicationId=${applicationId}` : ""}`);
export const getTemplates = (family: string, seniority: string) =>
  apiRequest<Template[]>(
    `/api/questions/templates?jobFamily=${family}${seniority ? `&seniority=${seniority}` : ""}`,
  );
export const addTemplates = (applicationId: number, templateIds: number[]) =>
  apiRequest<Question[]>("/api/questions", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ applicationId, templateIds }),
  });
export const answerQuestion = (id: number, answer: string, expectedFingerprint?: string | null) =>
  apiRequest<Question>(`/api/questions/${id}/answer`, {
    method: "PUT",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ answer, expectedFingerprint }),
  });
export const questionAction = (
  id: number,
  action: "approve" | "block" | "unblock" | "reject-suggestion",
  expectedFingerprint?: string | null,
) =>
  apiRequest<Question>(`/api/questions/${id}/${action}`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ expectedFingerprint }),
  });
export const createManualQuestion = (input: {
  applicationId: number;
  canonicalQuestionKey: string | null;
  questionText: string;
  answerType: string;
  required: boolean;
  classification: string;
  notes: string | null;
}) =>
  apiRequest<Question>("/api/questions/manual", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(input),
  });
export const linkApprovedAnswer = (questionId: number, approvedAnswerId: number) =>
  apiRequest<Question>(`/api/questions/${questionId}/link`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ approvedAnswerId }),
  });
export const getQuestionMappings = (applicationId: number, jobFamily: string, seniority: string) =>
  apiRequest<MappingReview>(
    `/api/applications/${applicationId}/preparation/question-mappings?jobFamily=${jobFamily}${seniority ? `&seniority=${seniority}` : ""}`,
  );
export const confirmQuestionMapping = (
  applicationId: number,
  externalQuestionId: string,
  canonicalQuestionKey: string,
  jobFamily: string,
  seniority: string,
) =>
  apiRequest(`/api/applications/${applicationId}/preparation/question-mappings`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({
      externalQuestionId,
      canonicalQuestionKey,
      jobFamily,
      seniority: seniority || null,
    }),
  });
export const revokeQuestionMapping = (applicationId: number, mappingId: number) =>
  apiRequest(
    `/api/applications/${applicationId}/preparation/question-mappings/${mappingId}/revoke`,
    { method: "POST" },
  );
export const intentionallyUnmapQuestion = (applicationId: number, externalQuestionId: string) =>
  apiRequest(
    `/api/applications/${applicationId}/preparation/question-mappings/intentionally-unmapped`,
    {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ externalQuestionId }),
    },
  );
export const getPreparationPlan = (applicationId: number) =>
  apiRequest<PreparationPlan>(`/api/applications/${applicationId}/automation/preparation-plan`);
export const getPreparationApproval = (applicationId: number) =>
  apiRequest<PreparationApproval>(
    `/api/applications/${applicationId}/automation/preparation-approval`,
  );
export const approvePreparation = (applicationId: number, planHash: string) =>
  apiRequest<PreparationApproval>(
    `/api/applications/${applicationId}/automation/preparation-approval`,
    {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ planHash, acknowledged: true }),
    },
  );
export const revokePreparationApproval = (applicationId: number) =>
  apiRequest<PreparationApproval>(
    `/api/applications/${applicationId}/automation/preparation-approval/revoke`,
    { method: "POST" },
  );
export const getPreparationWorkflow = (applicationId: number) =>
  apiRequest<PreparationWorkflow>(`/api/applications/${applicationId}/preparation/workflow`);
export interface PreparationContinuation {
  state: "INPUT_REQUIRED" | "STARTING";
  preparationApprovalId: number | null;
  executionAuthorizationId: number | null;
  approvedFieldPlanId: number | null;
  message: string;
}
export const continuePreparation = (applicationId: number) =>
  apiRequest<PreparationContinuation>(
    `/api/applications/${applicationId}/preparation/workflow/continue`,
    { method: "POST" },
  );
export const savePreparationResponse = (
  applicationId: number,
  input: {
    requirementId: string;
    answer: string;
    answerScope: "APPLICATION_ONLY" | "REUSABLE_WITH_EXPLICIT_APPROVAL";
    userConfirmed: true;
  },
) =>
  apiRequest<PreparationWorkflow>(
    `/api/applications/${applicationId}/preparation/workflow/responses`,
    {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(input),
    },
  );
export const approvePreparationResponse = (applicationId: number, responseId: number) =>
  apiRequest<PreparationWorkflow>(
    `/api/applications/${applicationId}/preparation/workflow/responses/${responseId}/approve`,
    { method: "POST" },
  );
export const revokePreparationResponse = (applicationId: number, responseId: number) =>
  apiRequest<PreparationWorkflow>(
    `/api/applications/${applicationId}/preparation/workflow/responses/${responseId}/revoke`,
    { method: "POST" },
  );
export const completePreparationReview = (applicationId: number) =>
  apiRequest<PreparationWorkflow>(
    `/api/applications/${applicationId}/preparation/workflow/review/complete`,
    { method: "POST" },
  );
export interface PreparationReviewArtifact {
  id: number;
  sessionId: number;
  snapshotHash: string;
  generatedAt: string;
  confirmationEligible: boolean;
  completenessBlockers: string[];
  preparedFields: {
    reviewIdentity: string;
    identityKind: "CANONICAL_KEY" | "PROVIDER_EXTERNAL_ID";
    providerFieldId: string | null;
    canonicalKey: string | null;
    answerType: string;
    textValue: string | null;
    booleanValue: boolean | null;
    numberValue: number | null;
    source: string;
    outcome: string;
    safeMessage: string | null;
    preparedAt: string | null;
  }[];
  unansweredQuestions: {
    applicationQuestionId: number;
    canonicalKey: string | null;
    questionText: string;
    answerType: string;
    required: boolean;
    status: string;
    category: string;
  }[];
  blockedQuestions: {
    applicationQuestionId: number;
    canonicalKey: string | null;
    questionText: string;
    answerType: string;
    required: boolean;
    status: string;
    category: string;
  }[];
  screenshots: { reference: string; pageKey: string | null; capturedAt: string }[];
  materials: {
    preparationApprovalId: number;
    preparationApprovalItemId: number;
    materialId: number;
    materialType: string;
    filename: string;
    sha256: string;
    generationVersion: number | null;
    uploadResultId: number | null;
    uploadStatus: string;
  }[];
  humanProviderSections: {
    boundaryId: number;
    sectionLabel: string;
    completionDisposition: "COMPLETED_DIRECTLY" | "INTENTIONALLY_LEFT_UNUSED";
    semanticContentValidated: boolean;
    savedToCareerOs: boolean;
  }[];
}
export interface CapturedApplicationAnswers {
  captureId: number;
  applicationId: number;
  snapshotId: number;
  preparationApprovalId: number;
  humanReviewTaskId: number;
  supervisedBrowserSessionId: string | null;
  capturedAt: string;
  valueCount: number;
  values: {
    externalFieldId: string;
    questionFingerprint: string;
    canonicalKey: string | null;
    controlType: string;
    valueJson: string;
    provenance: string;
    required: boolean;
    applicationScoped: boolean;
  }[];
}
export const prepareFinalReview = (applicationId: number) =>
  apiRequest<PreparationReviewArtifact>(
    `/api/applications/${applicationId}/preparation/workflow/review/prepare`,
    { method: "POST" },
  );
export const getFinalReview = (applicationId: number) =>
  apiRequest<PreparationReviewArtifact>(
    `/api/applications/${applicationId}/preparation/workflow/review`,
  );
export const getLatestCapturedApplicationAnswers = (applicationId: number) =>
  apiRequest<CapturedApplicationAnswers | null>(
    `/api/applications/${applicationId}/human-application-answers/latest`,
  );
export interface ResumeUploadEligibility {
  eligible: boolean;
  reasonCode: string | null;
  reason: string | null;
  applicationId: number;
  sessionId: number;
  snapshotId: number;
  preparationApprovalId: number;
  executionAuthorizationId: number;
  approvedFieldPlanId: number;
  materialId: number;
  activeAuthorizationId: number | null;
}
export const getResumeUploadEligibility = (applicationId: number) =>
  apiRequest<ResumeUploadEligibility>(
    `/api/applications/${applicationId}/manual-review/resume-upload-authorization/eligibility`,
  );
export const authorizeResumeUpload = (
  applicationId: number,
  input: {
    sessionId: number;
    snapshotId: number;
    preparationApprovalId: number;
    executionAuthorizationId: number;
    approvedFieldPlanId: number;
    careerMaterialId: number;
    expectedPlanHash: string;
    acknowledged: true;
  },
) =>
  apiRequest(`/api/applications/${applicationId}/manual-review/resume-upload-authorizations`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(input),
  });
export interface SubmissionReadiness {
  eligible: boolean;
  reasonCode: string | null;
  reason: string | null;
  applicationId: number;
  sessionId: number;
  snapshotId: number;
  preparationApprovalId: number;
  executionAuthorizationId: number;
  approvedFieldPlanId: number;
  planHash: string;
}
export const getSubmissionReadiness = (applicationId: number) =>
  apiRequest<SubmissionReadiness>(`/api/applications/${applicationId}/submission/readiness`);
export const authorizeSubmission = (
  applicationId: number,
  input: {
    sessionId: number;
    snapshotId: number;
    preparationApprovalId: number;
    executionAuthorizationId: number;
    approvedFieldPlanId: number;
    planHash: string;
    userAcknowledgedFinalSubmission: true;
  },
) =>
  apiRequest(`/api/applications/${applicationId}/submission/authorizations`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(input),
  });

import type { ContinuationDecision } from "./applicationContinuationApi";
import { apiDownload, apiRequest, type ApiDownload } from "../../../shared/api/apiClient";
import type { Application, ApplicationInput } from "../types/application";
import type {
  ApplicationTrackerPage,
  ApplicationTrackerQuery,
  ApplicationTrackerRow,
} from "../types/applicationTracker";
import type {
  ImportPersistenceRequest,
  ImportPersistenceResponse,
  ImportBatchDetail,
  ImportBatchSummary,
  ImportHistoryPage,
  ImportPreviewResponse,
} from "../types/importPreview";

export function getApplications(): Promise<Application[]> {
  return apiRequest<Application[]>("/api/applications");
}

export interface ApplicationStatusHistoryEvent {
  id: number;
  applicationId: number;
  previousStatus: string | null;
  newStatus: string;
  occurredAt: string;
  source: "USER" | "IMPORT" | "SYSTEM" | "AUTOMATION";
  note: string | null;
  createdAt: string;
}
export interface ApplicationHistoryItem {
  id: string;
  timestamp: string;
  category: string;
  message: string;
  actor: "USER" | "CAREER_OS" | "PROVIDER" | "SYSTEM";
  importance: "NORMAL" | "IMPORTANT";
  detailType: string;
}
export const getApplicationTimeline = (applicationId: number) =>
  apiRequest<ApplicationHistoryItem[]>(`/api/applications/${applicationId}/timeline`);

export interface ApplicationAutomation {
  id: number;
  applicationId: number;
  state:
    | "NOT_APPROVED"
    | "APPROVED_FOR_PREP"
    | "NEEDS_ANSWERS"
    | "READY_FOR_REVIEW"
    | "APPROVED_TO_SUBMIT"
    | "SUBMITTED"
    | "BLOCKED";
  submissionMode: "PREPARE_ONLY" | "REQUIRE_REVIEW_BEFORE_SUBMIT";
  atsType: "GREENHOUSE" | "LEVER" | "ASHBY" | "WORKDAY" | "ICIMS" | "TALEO" | "CUSTOM" | "UNKNOWN";
  unresolvedRequiredCount: number;
  needsReviewCount: number;
  blockerCount: number;
  blockReason: string | null;
  approvedForPrepAt: string | null;
  readyForReviewAt: string | null;
  approvedToSubmitAt: string | null;
  updatedAt: string;
}
export type ApplicationLockState = "NOT_SUBMITTED" | "SUBMITTED" | "ARCHIVED" | "TESTING";
export interface ApplicationLock {
  id: number;
  applicationId: number;
  lockState: ApplicationLockState;
  changedAt: string;
  reason: string | null;
  createdAt: string;
  updatedAt: string;
}
export interface ApplicationLockHistory {
  id: number;
  applicationId: number;
  previousLock: ApplicationLockState | null;
  newLock: ApplicationLockState;
  source: "USER" | "SYSTEM" | "AUTOMATION";
  occurredAt: string;
  reason: string | null;
}
export const getApplicationLock = (id: number) =>
  apiRequest<ApplicationLock>(`/api/applications/${id}/lock`);
export const getApplicationLockHistory = (id: number) =>
  apiRequest<ApplicationLockHistory[]>(`/api/applications/${id}/lock/history`);
export function applicationLockAction(
  id: number,
  action: "mark-submitted" | "archive" | "restore" | "mark-testing",
  reason?: string,
) {
  return apiRequest<ApplicationLock>(`/api/applications/${id}/lock/${action}`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ reason: reason ?? null }),
  });
}

export function getApplicationAutomation(id: number): Promise<ApplicationAutomation> {
  return apiRequest<ApplicationAutomation>(`/api/applications/${id}/automation`);
}
export function automationAction(
  id: number,
  action: "approve-prep" | "mark-ready" | "approve-submit" | "revoke",
): Promise<ApplicationAutomation> {
  return apiRequest<ApplicationAutomation>(`/api/applications/${id}/automation/${action}`, {
    method: "POST",
  });
}
export function setApplicationAtsType(
  id: number,
  atsType: ApplicationAutomation["atsType"],
): Promise<ApplicationAutomation> {
  return apiRequest<ApplicationAutomation>(`/api/applications/${id}/automation/ats-type`, {
    method: "PUT",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ atsType }),
  });
}
export interface HumanReviewTask {
  supervisedBrowserSessionId?: string | null;
  id: number;
  applicationId: number;
  batchId: number | null;
  category: string;
  compactStatus: "CAPTCHA" | "QUESTION" | "REVIEW" | "MANUAL";
  explanation: string;
  state: "PENDING" | "IN_PROGRESS" | "RESOLVED";
  externalControlId: string | null;
  preparationSessionId: number | null;
  taskKind?:
    | "BROWSER_ASSISTANCE"
    | "APPLICANT_QUESTION"
    | "HUMAN_ONLY_NARRATIVE"
    | "LOCAL_MATERIAL"
    | "PROVIDER_INTERACTION"
    | "CAPTCHA"
    | "FINAL_REVIEW"
    | "PREPARATION_APPROVAL";
}
export interface HumanInterventionDecision {
  taskId: number;
  interventionState:
    | "PENDING_USER"
    | "USER_IN_CONTROL"
    | "HAND_BACK_REQUESTED"
    | "RESUMING"
    | "COMPLETED"
    | "RECOVERY_REQUIRED"
    | "CANCELLED"
    | "FAILED";
  supervisedBrowserSessionId: number | null;
  lifecycleOpaqueId: string | null;
  lifecycleState: string | null;
  lifecycleActive: boolean;
  browserOwnershipAvailable: boolean;
  sameBrowserResumeAvailable: boolean;
  recoveryRequired: boolean;
  recoveryReason: string | null;
  challengeCompletionVerified: "YES" | "NO" | "UNKNOWN";
  durableProviderEvidenceValid: boolean;
  ephemeralProviderStateMustBeReconstructed: boolean;
  freshProviderMutationAuthorityRequired: boolean;
  submissionAuthorityPresent: boolean;
  startAllowed: boolean;
  continueAllowed: boolean;
  recoverEligible: boolean;
  recoveryPreparing: boolean;
}
export interface QuestionAssistance {
  taskId: number;
  employerQuestion: string;
  mode:
    "FULL_AI_ASSISTANCE" | "LIMITED_HUMAN_AUTHORSHIP_ASSISTANCE" | "HUMAN_ONLY_NO_AI_ASSISTANCE";
  employerInstruction: string | null;
  savedAnswer?: string | null;
  suggestion: string | null;
  relevantFacts: string[];
  jobContext: string[];
  ideaPrompts: string[];
  disclosureReminder: string | null;
  insufficientContext: boolean;
  missingFacts?: string[];
  writingSource?: string;
  draftId?: number | null;
}
export const getHumanReviewTasks = (applicationId: number) =>
  apiRequest<HumanReviewTask[]>(`/api/applications/${applicationId}/human-review`);
export const reconcileHumanReviewQueue = (applicationId: number) =>
  apiRequest<HumanReviewTask | null>(`/api/applications/${applicationId}/human-review/reconcile`, {
    method: "POST",
  });
export const getQuestionAssistance = (applicationId: number, taskId: number) =>
  apiRequest<QuestionAssistance>(
    `/api/applications/${applicationId}/human-review/${taskId}/assistance`,
  );
export interface SourceReference {
  kind: string;
  title: string;
  text: string;
  sourceIdentity: string | null;
  materialId: number | null;
  digest: string | null;
  extractionId: number | null;
  schemaVersion: string | null;
  startLine: number | null;
  endLine: number | null;
}
export interface SourceReferencePacket {
  applicationId: number;
  taskId: number;
  employerInstruction: string;
  allAiAssistanceProhibited: boolean;
  references: SourceReference[];
}
export const getSourceReferences = (applicationId: number, taskId: number) =>
  apiRequest<SourceReferencePacket>(
    `/api/applications/${applicationId}/human-review/${taskId}/source-references`,
  );
export const startHumanReviewTask = (applicationId: number, taskId: number) =>
  apiRequest<HumanReviewTask>(`/api/applications/${applicationId}/human-review/${taskId}/start`, {
    method: "POST",
  });
export const getHumanInterventionDecision = (applicationId: number, taskId: number) =>
  apiRequest<HumanInterventionDecision>(
    `/api/applications/${applicationId}/human-review/${taskId}/intervention`,
  );
export const humanInterventionAction = (
  applicationId: number,
  taskId: number,
  action: "start" | "continue" | "hand-back" | "recover",
) =>
  apiRequest<HumanInterventionDecision>(
    `/api/applications/${applicationId}/human-review/${taskId}/intervention/${action}`,
    { method: "POST" },
  );
export interface HumanInterventionRecoveryOperation {
  operationId: number;
  sourceTaskId: number;
  state:
    | "AUTHORIZATION_REQUIRED"
    | "AUTHORIZED"
    | "STARTING"
    | "IN_PROGRESS"
    | "WAITING_FOR_HUMAN"
    | "COMPLETED"
    | "FAILED"
    | "CANCELLED";
  recoveryScopeHash: string;
  authorizationRequired: boolean;
  authorizationExpiresAt: string | null;
  executionAllowed: boolean;
  restoreApprovedText: boolean;
  reconstructApprovedMaterial: boolean;
  createSupervisedLifecycle: boolean;
  returnToHumanBoundary: boolean;
  submissionAuthorized: boolean;
  resultingLifecycleId: number | null;
  resultingTaskId: number | null;
  failureClassification: string | null;
}
export const requestHumanInterventionRecovery = (
  applicationId: number,
  taskId: number,
  idempotencyKey: string,
) =>
  apiRequest<HumanInterventionRecoveryOperation>(
    `/api/applications/${applicationId}/human-review/${taskId}/recovery`,
    {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ idempotencyKey }),
    },
  );
export const authorizeHumanInterventionRecovery = (
  applicationId: number,
  taskId: number,
  operationId: number,
) =>
  apiRequest<HumanInterventionRecoveryOperation>(
    `/api/applications/${applicationId}/human-review/${taskId}/recovery/${operationId}/authorize`,
    {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ authorizedBy: "CURRENT_USER" }),
    },
  );
export const startHumanInterventionRecovery = (
  applicationId: number,
  taskId: number,
  operationId: number,
) =>
  apiRequest<HumanInterventionRecoveryOperation>(
    `/api/applications/${applicationId}/human-review/${taskId}/recovery/${operationId}/start`,
    { method: "POST" },
  );
export const startRecoverableHumanIntervention = (
  applicationId: number,
  taskId: number,
  idempotencyKey: string,
) =>
  apiRequest<HumanInterventionRecoveryOperation>(
    `/api/applications/${applicationId}/human-review/${taskId}/recovery/start`,
    {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ idempotencyKey, authorizedBy: "CURRENT_USER" }),
    },
  );
export const saveHumanReviewTask = (applicationId: number, taskId: number) =>
  apiRequest<HumanReviewTask>(
    `/api/applications/${applicationId}/human-review/${taskId}/save-for-later`,
    { method: "POST" },
  );
export const recordHumanProviderHandBackIntent = (
  applicationId: number,
  taskId: number,
  completionDisposition: "COMPLETED_DIRECTLY" | "INTENTIONALLY_LEFT_UNUSED",
) =>
  apiRequest(
    `/api/applications/${applicationId}/human-provider-input/tasks/${taskId}/hand-back-intent`,
    {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ completionDisposition }),
    },
  );
export interface HumanFinalizationBoundary {
  finalSubmissionConsent?: boolean;
  observedConfirmation?: string | null;
  boundaryId: number;
  applicationId: number;
  taskId: number;
  provider: string;
  formExternalKey: string;
  executionMode: "HUMAN_FINALIZATION";
  state:
    | "ACTIVE"
    | "USER_CONFIRMED_SUBMITTED"
    | "NOT_SUBMITTED"
    | "SUBMISSION_UNCERTAIN"
    | "BROWSER_LOST";
  preparedAnswerCount: number;
  materialAttached: boolean;
  humanOwnedActions: string[];
  browserLiveAtTransfer: boolean;
  transferredAt: string;
  submissionOutcome: string | null;
  outcomeProvenance: string | null;
  outcomeAt: string | null;
}
export const getLatestHumanFinalization = (applicationId: number) =>
  apiRequest<HumanFinalizationBoundary | null>(
    `/api/applications/${applicationId}/human-finalization/latest`,
  );
export const reportHumanFinalizationOutcome = (
  applicationId: number,
  boundaryId: number,
  outcome: "YES_SUBMITTED" | "NO" | "UNSURE",
  comment?: string,
) =>
  apiRequest<HumanFinalizationBoundary>(
    `/api/applications/${applicationId}/human-finalization/${boundaryId}/outcome`,
    {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ outcome, comment }),
    },
  );
export interface UserOwnedProject {
  id: number;
  projectName: string;
  projectUrl: string | null;
  projectDescription: string | null;
  provenance: "USER_AUTHORED";
}
export const createUserOwnedProject = (request: {
  sourceApplicationId: number;
  projectName: string;
  projectUrl: string | null;
  projectDescription: string | null;
}) =>
  apiRequest<UserOwnedProject>(`/api/user-owned-projects`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(request),
  });
export interface HumanReviewTransition {
  outcome: "NEXT_HUMAN_TASK" | "HUMAN_REVIEW_COMPLETE" | "STILL_UNRESOLVED" | "BLOCKED";
  completedTask: HumanReviewTask | null;
  nextTask: HumanReviewTask | null;
  workflowState: string;
  message: string;
}
export const handBackHumanReviewTask = (
  applicationId: number,
  taskId: number,
  finalReviewAcknowledged: boolean,
) =>
  apiRequest<HumanReviewTransition>(
    `/api/applications/${applicationId}/human-review/${taskId}/hand-back`,
    {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ conditionSatisfied: true, finalReviewAcknowledged }),
    },
  );
export interface SupervisedBrowserSession {
  terminalClassification?: string | null;
  terminalMessage?: string | null;
  sessionId: string;
  applicationId: number;
  preparationSessionId: number;
  state:
    | "INITIALIZED"
    | "ACTIVE"
    | "WAITING_FOR_HUMAN"
    | "REVALIDATING"
    | "ENDED"
    | "FAILED"
    | "CANCELLED";
  command: string;
  commandVersion: number;
  active: boolean;
  finalizationState?: string | null;
  restorationFailureField?: string | null;
  restorationFailureCategory?: string | null;
  restorationFailureMessage?: string | null;
  reviewBlocker?: string | null;
}
export const getActiveSupervisedBrowserSession = (applicationId: number) =>
  apiRequest<SupervisedBrowserSession | null>(
    `/api/applications/${applicationId}/supervised-browser-session`,
  );
export const getLatestSupervisedBrowserSession = (applicationId: number) =>
  apiRequest<SupervisedBrowserSession | null>(
    `/api/applications/${applicationId}/supervised-browser-session/latest`,
  );
export const getSupervisedBrowserSession = (sessionId: string) =>
  apiRequest<SupervisedBrowserSession>(`/api/supervised-browser-sessions/${sessionId}`);
export const reconcileCompletedHandBack = (applicationId: number, taskId: number) =>
  apiRequest<HumanReviewTransition>(
    `/api/applications/${applicationId}/human-review/${taskId}/reconcile-completed-hand-back`,
    { method: "POST" },
  );
export const commandSupervisedBrowserSession = (
  sessionId: string,
  applicationId: number,
  taskId: number,
  command: "focus" | "hand-back" | "cancel",
) =>
  apiRequest<SupervisedBrowserSession>(
    `/api/supervised-browser-sessions/${sessionId}/commands/${command}`,
    {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ applicationId, taskId }),
    },
  );
export const continueSupervisedPreparation = (applicationId: number) =>
  apiRequest<{ state: string; message: string }>(
    `/api/applications/${applicationId}/preparation/workflow/continue`,
    { method: "POST" },
  );
export interface HumanCoverLetterResult {
  materialId: number;
  filename: string;
  mimeType: string;
  bytes: number;
  sha256: string;
  artifactScope: string;
  planFingerprint: string;
}
export const saveHumanCoverLetter = (
  applicationId: number,
  file: File,
  replaceMaterialId?: number,
) => {
  const body = new FormData();
  body.append("file", file);
  if (replaceMaterialId !== undefined) {
    body.append("replaceMaterialId", String(replaceMaterialId));
    body.append("confirmReplacement", "true");
  }
  return apiRequest<HumanCoverLetterResult>(
    `/api/applications/${applicationId}/human-materials/cover-letter`,
    { method: "POST", body },
  );
};
export interface CoverLetterSelection {
  applicationId: number;
  materialId: number | null;
  artifactId: number | null;
  workspaceId: number | null;
  revisionId: number | null;
  revisionNumber: number | null;
  source: string;
  originalFilename: string | null;
  deliveryFilename: string | null;
  mimeType: string | null;
  bytes: number;
  sha256: string | null;
  selected: boolean;
  ready: boolean;
  issue: string | null;
  approvalStatus: string | null;
  approvedAt: string | null;
}
export interface NeedsYouOption {
  externalOptionId: string;
  providerValue: string;
  label: string;
  displayOrder: number;
}
export interface NeedsYouItem {
  taskId: number;
  kind: "APPLICANT_QUESTION" | "HUMAN_ONLY_NARRATIVE" | "LOCAL_MATERIAL";
  requirementId: string;
  question: string;
  required: boolean;
  answerType: string;
  reusableAllowed: boolean;
  options: NeedsYouOption[];
  assistance: QuestionAssistance | null;
  sources: SourceReferencePacket | null;
}
export interface NeedsYouPacket {
  coverLetterStep?: {
    availability: "UNKNOWN" | "ABSENT" | "REQUIRED" | "OPTIONAL";
    recommended: boolean;
    skipped: boolean;
  };
  continuation?: ContinuationDecision | null;
  applicationId: number;
  company: string;
  role: string;
  state: string;
  items: NeedsYouItem[];
  preparationApprovalId: number | null;
  errors: string[];
  totalQuestions?: number;
  completedQuestions?: number;
  questionsComplete?: boolean;
  continuationMessage?: string | null;
  continuationAccepted?: boolean;
  coverLetter?: CoverLetterSelection | null;
  remainingPreparationBlockers?: string[];
  nextBoundary?: {
    action?: import("../types/applicationTracker").ApplicationAction;
    kind: string;
    resultCode?: string;
    actionableUserWork: boolean;
    compactStatus: string;
    controllerType?: string | null;
  } | null;
  jobContext?: {
    state: string;
    sourceUrl: string | null;
    postingUrl: string | null;
    title: string | null;
    fingerprint: string | null;
    fullText: string | null;
    message: string | null;
  } | null;
}
export interface NeedsYouAnswer {
  taskId: number;
  requirementId: string;
  text: string | null;
  externalOptionIds: string[];
  reuse: boolean;
}
export const reconcileNeedsYouPacket = (applicationId: number, opening = false) =>
  apiRequest<NeedsYouPacket>(
    `/api/applications/${applicationId}/needs-you/${opening ? "open" : "reconcile"}`,
    { method: "POST" },
  );
export const chooseOptionalCoverLetter = (app: number, skip: boolean) =>
  apiRequest<{ taskId: number | null }>(`/api/applications/${app}/needs-you/cover-letter`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ skip }),
  });
export const getNeedsYouPacket = (applicationId: number) =>
  apiRequest<NeedsYouPacket>(`/api/applications/${applicationId}/needs-you`, { cache: "no-store" });
export const submitNeedsYouPacket = (applicationId: number, answers: NeedsYouAnswer[]) =>
  apiRequest<NeedsYouPacket>(`/api/applications/${applicationId}/needs-you/submit`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ answers }),
  });
export interface WritingReference {
  kind: string;
  title: string;
  text: string;
  sourceIdentity: string | null;
  materialId: number | null;
  digest: string | null;
  extractionId: number | null;
  schemaVersion: string | null;
  startLine: number | null;
  endLine: number | null;
}
export interface WritingSample {
  id: number;
  title: string;
  archetypes: string[];
  content: string;
}
export interface WritingArtifact {
  id: number;
  format: "PDF" | "DOCX";
  filename: string;
  mimeType: string;
  bytes: number;
  sha256: string;
  selected: boolean;
}
export interface WritingCheck {
  key: string;
  category: "SPELLING" | "GRAMMAR" | "STYLE" | "READINESS";
  message: string;
  state: "OPEN" | "USER_CHANGED" | "RECHECKED" | "RESOLVED";
}
export interface WritingSource {
  kind: "ASSISTED" | "BASIC" | "USER_AUTHORED" | "IMPORTED" | "UNKNOWN" | "SYSTEM_TEMPLATE";
  provider: string | null;
  model: string | null;
  originRevisionId: number;
  originRevisionNumber: number;
  parentRevisionId: number | null;
  userEdited: boolean;
  automaticRevision: boolean;
  firstAssistedDraft: string | null;
  criticFindings: string[];
  criticTarget: string | null;
}
export interface WritingWorkspace {
  approvalSource?: "UNAPPROVED" | "SYSTEM_DELEGATED" | "APPLICANT_APPROVAL";
  id: number;
  applicationId: number;
  taskId: number;
  requirementId: string;
  title: string;
  employerInstruction: string;
  aiPolicy: "AI_ALLOWED" | "AI_PROHIBITED" | "AI_POLICY_UNKNOWN";
  requestType: string;
  aiGenerationAvailable: boolean;
  revisionId: number;
  revisionNumber: number;
  content: string;
  authorship: string;
  words: number;
  characters: number;
  applicantFacts: WritingReference[];
  companyContext: WritingReference[];
  possibleStories: WritingReference[];
  samples: WritingSample[];
  artifacts: WritingArtifact[];
  checks: WritingCheck[];
  firstGeneratedDraft?: string | null;
  generationProvenance?: string[];
  firstGenerationEvidenceJson?: string | null;
  currentGenerationEvidenceJson?: string | null;
  source?: WritingSource;
  revisionStatus?: "DRAFT" | "APPROVED" | "SUPERSEDED";
  selectedCoverLetter?: CoverLetterSelection | null;
}
export const openWritingWorkspace = (applicationId: number, taskId: number) =>
  apiRequest<WritingWorkspace>(`/api/applications/${applicationId}/writing/tasks/${taskId}`, {
    method: "POST",
  });
export const saveWritingWorkspace = (
  applicationId: number,
  contentId: number,
  content: string,
  revisionId: number,
) =>
  apiRequest<WritingWorkspace>(`/api/applications/${applicationId}/writing/${contentId}`, {
    method: "PUT",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ content, revisionId }),
  });
export const copyWritingSample = (applicationId: number, contentId: number, sampleId: number) =>
  apiRequest<WritingWorkspace>(
    `/api/applications/${applicationId}/writing/${contentId}/samples/${sampleId}`,
    { method: "POST" },
  );
export const approveWritingSample = (
  applicationId: number,
  contentId: number,
  title: string,
  archetypes: string[],
) =>
  apiRequest<WritingWorkspace>(`/api/applications/${applicationId}/writing/${contentId}/samples`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ title, archetypes }),
  });
export const generateWritingDraft = (applicationId: number, contentId: number) =>
  apiRequest<WritingWorkspace>(`/api/applications/${applicationId}/writing/${contentId}/draft`, {
    method: "POST",
  });
export const generateBasicWritingDraft = (applicationId: number, contentId: number) =>
  apiRequest<WritingWorkspace>(
    `/api/applications/${applicationId}/writing/${contentId}/basic-draft`,
    { method: "POST" },
  );
export const runWritingCheck = (applicationId: number, contentId: number) =>
  apiRequest<WritingWorkspace>(`/api/applications/${applicationId}/writing/${contentId}/check`, {
    method: "POST",
  });
export const approveWritingRevision = (
  applicationId: number,
  contentId: number,
  revisionId: number,
) =>
  apiRequest<WritingWorkspace>(`/api/applications/${applicationId}/writing/${contentId}/approve`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ revisionId }),
  });
export const generateWritingArtifact = (
  applicationId: number,
  contentId: number,
  format: "PDF" | "DOCX",
) =>
  apiRequest<WritingWorkspace>(
    `/api/applications/${applicationId}/writing/${contentId}/artifacts`,
    {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ format }),
    },
  );
export const selectWritingArtifact = (
  applicationId: number,
  contentId: number,
  artifactId: number,
  replaceMaterialId?: number,
) =>
  apiRequest<WritingWorkspace>(
    `/api/applications/${applicationId}/writing/${contentId}/artifacts/${artifactId}/select`,
    {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        replaceMaterialId,
        confirmReplacement: replaceMaterialId !== undefined,
      }),
    },
  );
export const writingArtifactDownloadUrl = (
  applicationId: number,
  artifactId: number,
  workspaceId?: number,
) =>
  `/api/applications/${applicationId}/writing${workspaceId === undefined ? "" : "/" + workspaceId}/artifacts/${artifactId}/download`;

export type PreparationCapability =
  "NONE" | "SESSION_ONLY" | "INSPECTION" | "FIELD_PREPARATION" | "READY_FOR_REVIEW";
export type PreparationSessionState =
  | "INITIALIZED"
  | "OPENING"
  | "COLLECTING_QUESTIONS"
  | "WAITING_FOR_USER"
  | "PREPARING_FIELDS"
  | "READY_FOR_REVIEW"
  | "FAILED"
  | "CANCELLED";
export interface PreparationSession {
  id: number;
  applicationId: number;
  formTargetId: number;
  previousSessionId: number | null;
  state: PreparationSessionState;
  normalizedFormUrl: string;
  startedAt: string;
  lastProgressAt: string;
  completedAt: string | null;
  createdAt: string;
  updatedAt: string;
  currentPage?: string | null;
  currentQuestion?: string | null;
  checkpoint?: string | null;
  snapshotHash?: string | null;
  resumeState?: PreparationSessionState | null;
  pausedAt?: string | null;
}
export interface ApplicationPreparation {
  capability: PreparationCapability;
  observationRetryAvailable?: boolean;
  session: PreparationSession | null;
}
export interface PreparationSessionEvent {
  id: number;
  sessionId: number;
  eventType: string;
  timestamp: string;
  retryable: boolean;
  safeUserMessage: string;
  pageKey: string | null;
  questionKey: string | null;
}
export interface PreparationCompletion {
  applicationId: number;
  sessionId: number;
  preparationApprovalId: number;
  approvalVersion: number;
  executionAuthorizationId: number;
  approvedFieldPlanId: number;
  planHash: string;
  snapshotId: number;
  snapshotFingerprint: string;
  completedAt: string;
  plannedCount: number;
  preparedCount: number;
  failedCount: number;
  skippedCount: number;
  fields: {
    externalId: string;
    canonicalKey: string;
    answerType: string;
    outcome: string;
    safeMessage: string | null;
    preparedAt: string | null;
  }[];
  intentionallyUnmappedCount: number;
  materials: {
    externalId: string;
    required: boolean;
    materialId: number | null;
    materialType: string | null;
    readinessState: string;
  }[];
  uploadAuthorized: false;
  submissionMode: "PREPARE_ONLY";
  state: "READY_FOR_REVIEW";
}

export function getApplicationPreparation(id: number): Promise<ApplicationPreparation> {
  return apiRequest<ApplicationPreparation>(`/api/applications/${id}/preparation`);
}
export function getApplicationPreparationEvents(id: number): Promise<PreparationSessionEvent[]> {
  return apiRequest<PreparationSessionEvent[]>(`/api/applications/${id}/preparation/events`);
}
export function getPreparationCompletion(
  applicationId: number,
  sessionId: number,
): Promise<PreparationCompletion> {
  return apiRequest<PreparationCompletion>(
    `/api/applications/${applicationId}/preparation/sessions/${sessionId}/completion`,
  );
}
export interface ResumeUploadStatus {
  resultId: number | null;
  interactionStatus: string | null;
  interactionAttempted: boolean;
  verificationId: number | null;
  providerOutcome:
    | "PROVIDER_ACCEPTED"
    | "PROVIDER_REJECTED"
    | "PROVIDER_PROCESSING_TIMEOUT"
    | "PROVIDER_STATE_INDETERMINATE"
    | null;
  materialSatisfaction:
    | "NOT_SATISFIED"
    | "PROVISIONALLY_SATISFIED_FOR_SUBMISSION"
    | "VERIFIED_ATTACHED"
    | "HUMAN_CONFIRMED";
  summary: string;
  observedAt: string | null;
}
export function getResumeUploadStatus(applicationId: number): Promise<ResumeUploadStatus> {
  return apiRequest<ResumeUploadStatus>(
    `/api/applications/${applicationId}/manual-review/resume-upload-status`,
  );
}
export function preparationAction(
  id: number,
  action: "initialize" | "cancel" | "retry",
  observationOnly = false,
): Promise<ApplicationPreparation> {
  return apiRequest<ApplicationPreparation>(
    `/api/applications/${id}/preparation/${action}${observationOnly ? "?observationOnly=true" : ""}`,
    { method: "POST" },
  );
}

export function getApplicationStatusHistory(
  applicationId: number,
): Promise<ApplicationStatusHistoryEvent[]> {
  return apiRequest<ApplicationStatusHistoryEvent[]>(`/api/applications/${applicationId}/history`);
}

export function getApplicationTracker(
  query: ApplicationTrackerQuery = {},
): Promise<ApplicationTrackerPage> {
  const parameters = trackerParameters(query, true);
  const encoded = parameters.toString();
  const url = `/api/applications/tracker${encoded ? `?${encoded}` : ""}`;

  return apiRequest<ApplicationTrackerPage>(url);
}

export function getApplicationTrackerRow(jobOpportunityId: number): Promise<ApplicationTrackerRow> {
  return apiRequest<ApplicationTrackerRow>(`/api/applications/tracker/jobs/${jobOpportunityId}`);
}

export const removeTrackedJob = (id: number) =>
  apiRequest<void>(`/api/applications/tracker/jobs/${id}`, { method: "DELETE" });
export const getNeedsYouQueue = () =>
  apiRequest<ApplicationTrackerRow[]>("/api/applications/tracker/needs-you-queue");

function trackerParameters(
  query: ApplicationTrackerQuery,
  includePagination: boolean,
): URLSearchParams {
  const parameters = new URLSearchParams();

  function appendValues(name: string, values: Array<string | number> | undefined) {
    values?.forEach((value) => {
      parameters.append(name, String(value));
    });
  }

  if (query.search?.trim()) {
    parameters.set("search", query.search.trim());
  }
  appendValues("statuses", query.statuses);
  appendValues("priorities", query.priorities);
  appendValues("remoteTypes", query.remoteTypes);

  const scalarParameters = {
    companyId: query.companyId,
    applicationDateFrom: query.applicationDateFrom,
    applicationDateTo: query.applicationDateTo,
    datePostedFrom: query.datePostedFrom,
    datePostedTo: query.datePostedTo,
    followUpDateFrom: query.followUpDateFrom,
    followUpDateTo: query.followUpDateTo,
    needsMe: query.needsMe ? true : undefined,
    sort: query.sort,
    direction: query.direction,
    ...(includePagination ? { page: query.page, size: query.size } : {}),
  };

  Object.entries(scalarParameters).forEach(([name, value]) => {
    if (value !== undefined && value !== "") {
      parameters.set(name, String(value));
    }
  });

  return parameters;
}

export function exportApplicationTrackerCsv(
  mode: "CURRENT_VIEW" | "ALL",
  query: ApplicationTrackerQuery = {},
): Promise<ApiDownload> {
  const parameters =
    mode === "CURRENT_VIEW" ? trackerParameters(query, false) : new URLSearchParams();
  parameters.set("mode", mode);

  return apiDownload(`/api/applications/tracker/export.csv?${parameters.toString()}`);
}

export function exportApplicationTrackerXlsx(
  mode: "CURRENT_VIEW" | "ALL",
  query: ApplicationTrackerQuery = {},
): Promise<ApiDownload> {
  const parameters =
    mode === "CURRENT_VIEW" ? trackerParameters(query, false) : new URLSearchParams();
  parameters.set("mode", mode);

  return apiDownload(`/api/applications/tracker/export.xlsx?${parameters.toString()}`);
}

export function createApplication(input: ApplicationInput): Promise<Application> {
  return apiRequest<Application>("/api/applications", {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
    },
    body: JSON.stringify(input),
  });
}

export function updateApplication(id: number, input: ApplicationInput): Promise<Application> {
  return apiRequest<Application>(`/api/applications/${id}`, {
    method: "PUT",
    headers: {
      "Content-Type": "application/json",
    },
    body: JSON.stringify(input),
  });
}

export interface ManualSubmissionResponse {
  application: Application;
  lock: ApplicationLock;
}

export function markApplicationApplied(
  id: number,
  applicationDate: string,
  notes?: string,
): Promise<ManualSubmissionResponse> {
  return apiRequest<ManualSubmissionResponse>(`/api/applications/${id}/mark-applied`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(notes ? { applicationDate, notes } : { applicationDate }),
  });
}

export function deleteApplication(id: number): Promise<void> {
  return apiRequest<void>(`/api/applications/${id}`, {
    method: "DELETE",
  });
}

export function previewCsvImport(file: File): Promise<ImportPreviewResponse> {
  const formData = new FormData();
  formData.append("file", file);

  return apiRequest<ImportPreviewResponse>("/api/applications/import/preview", {
    method: "POST",
    body: formData,
  });
}

export function persistCsvImport(
  request: ImportPersistenceRequest,
): Promise<ImportPersistenceResponse> {
  return apiRequest<ImportPersistenceResponse>("/api/applications/import", {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
    },
    body: JSON.stringify(request),
  });
}

export function getImportHistory(
  page = 0,
  size = 25,
): Promise<ImportHistoryPage<ImportBatchSummary>> {
  return apiRequest<ImportHistoryPage<ImportBatchSummary>>(
    `/api/applications/imports?page=${page}&size=${size}`,
  );
}

export function getImportBatch(batchId: number, page = 0, size = 25): Promise<ImportBatchDetail> {
  return apiRequest<ImportBatchDetail>(
    `/api/applications/imports/${batchId}?page=${page}&size=${size}`,
  );
}
export interface ProviderUploadAssessment {
  applicationId: number;
  employer: string;
  destinationUrl: string | null;
  provider: string | null;
  preparationApprovalId: number | null;
  documents: {
    materialId: number;
    materialType: string;
    filename: string;
    bytes: number;
    sha256: string;
    verified: boolean;
  }[];
  canAuthorize: boolean;
  blockers: { code: string; message: string }[];
  scopeHash?: string | null;
}
export const getProviderUploadAssessment = (applicationId: number) =>
  apiRequest<ProviderUploadAssessment>(
    `/api/applications/${applicationId}/needs-you/provider-upload`,
  );
export interface ProviderUploadOperation {
  id: string;
  state: string;
  scopeHash: string;
  message: string;
  expiresAt: string;
  canRetryStart?: boolean;
  scope?: ProviderUploadAssessment;
}
export const getProviderUploadOperation = (applicationId: number) =>
  apiRequest<ProviderUploadOperation | null>(
    `/api/applications/${applicationId}/needs-you/provider-upload/operations`,
  );
export const authorizeProviderUpload = (applicationId: number, expectedScopeHash: string) =>
  apiRequest<ProviderUploadOperation>(
    `/api/applications/${applicationId}/needs-you/provider-upload/operations`,
    {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ expectedScopeHash, acknowledged: true }),
    },
  );
export const reconcileProviderUpload = (applicationId: number, id: string) =>
  apiRequest<ProviderUploadOperation>(
    `/api/applications/${applicationId}/needs-you/provider-upload/operations/${id}/reconcile`,
    { method: "POST" },
  );
export const retryProviderUploadStart = (
  applicationId: number,
  id: string,
  expectedScopeHash: string,
) =>
  apiRequest<ProviderUploadOperation>(
    `/api/applications/${applicationId}/needs-you/provider-upload/operations/${id}/retry-start`,
    {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ expectedScopeHash, acknowledged: true }),
    },
  );

export interface ApplicationExecutionReview {
  applicationId: number;
  employer: string;
  role: string;
  destinationUrl: string;
  provider: string | null;
  approvalId: number | null;
  scopeHash: string | null;
  documents: ProviderUploadAssessment["documents"];
  answers: {
    externalId: string;
    label: string;
    inputType: string;
    required: boolean;
    approvedValue: string;
  }[];
  canAuthorize: boolean;
  blockers: string[];
}
export interface ApplicationExecutionOperation {
  id: string;
  state: string;
  message: string;
  expiresAt: string;
  canRevoke: boolean;
  canResume?: boolean;
  review: ApplicationExecutionReview;
}
export const getApplicationExecutionReview = (app: number) =>
  apiRequest<ApplicationExecutionReview>(`/api/applications/${app}/execution/review`);
export const getApplicationExecutionOperation = (app: number) =>
  apiRequest<ApplicationExecutionOperation | null>(`/api/applications/${app}/execution/operations`);
export const authorizeApplicationExecution = (app: number, expectedScopeHash: string) =>
  apiRequest<ApplicationExecutionOperation>(`/api/applications/${app}/execution/operations`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ expectedScopeHash, acknowledged: true }),
  });
export const reconcileApplicationExecution = (app: number, id: string) =>
  apiRequest<ApplicationExecutionOperation>(
    `/api/applications/${app}/execution/operations/${id}/reconcile`,
    { method: "POST" },
  );
export const revokeApplicationExecution = (app: number, id: string) =>
  apiRequest<ApplicationExecutionOperation>(
    `/api/applications/${app}/execution/operations/${id}/revoke`,
    { method: "POST" },
  );

export const resumeApplicationExecution = (app: number, id: string) =>
  apiRequest<ApplicationExecutionOperation>(
    `/api/applications/${app}/execution/operations/${id}/resume`,
    { method: "POST" },
  );

export interface ProviderFormRecoveryView {
  operationId: string;
  scopeHash: string | null;
  inspectionId: string | null;
  inspectionState: string | null;
  action:
    | "INSPECT_EMPLOYER_FORM"
    | "INSPECTING"
    | "REVIEW_RECOVERY"
    | "REVIEW_CHANGES"
    | "BLOCKED"
    | "PREPARATION_REVIEW";
  title: string;
  message: string;
  canInspect: boolean;
  canAcknowledgeRecovery: boolean;
  canReviewChanges: boolean;
  historicalOutcomeResolved: boolean;
  inspectedAt: string | null;
}
const formRecoveryPath = (app: number, id: string) =>
  `/api/applications/${app}/provider-form/operations/${id}`;
export const getProviderFormRecovery = (app: number, id: string) =>
  apiRequest<ProviderFormRecoveryView>(formRecoveryPath(app, id));
export const inspectEmployerForm = (
  app: number,
  id: string,
  expectedScopeHash: string,
  requestKey: string,
) =>
  apiRequest<ProviderFormRecoveryView>(`${formRecoveryPath(app, id)}/inspections`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ expectedScopeHash, requestKey, acknowledged: true }),
  });
export const acknowledgeProviderRecovery = (
  app: number,
  id: string,
  view: ProviderFormRecoveryView,
) =>
  apiRequest<ProviderFormRecoveryView>(`${formRecoveryPath(app, id)}/recovery`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({
      inspectionId: view.inspectionId,
      expectedScopeHash: view.scopeHash,
      acknowledged: true,
    }),
  });
export const reviewProviderFormChanges = (
  app: number,
  id: string,
  view: ProviderFormRecoveryView,
) =>
  apiRequest<ProviderFormRecoveryView>(`${formRecoveryPath(app, id)}/review-changes`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({
      inspectionId: view.inspectionId,
      expectedScopeHash: view.scopeHash,
      acknowledged: true,
    }),
  });

export interface SupervisedControllerReadiness {
  taskId: number;
  sessionId: string;
  accepted: boolean;
  present: boolean;
  launchClaimed: boolean;
}
export const getSupervisedControllerReadiness = (applicationId: number, sessionId: string) =>
  apiRequest<SupervisedControllerReadiness | null>(
    `/api/supervised-browser-sessions/${sessionId}/controller?applicationId=${applicationId}`,
  );
export const presentSupervisedController = (applicationId: number, sessionId: string) =>
  apiRequest<SupervisedControllerReadiness | null>(
    `/api/supervised-browser-sessions/${sessionId}/controller/presence`,
    {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ applicationId }),
    },
  );
export const decideSupervisedReadiness = (
  applicationId: number,
  sessionId: string,
  accepted: boolean,
) =>
  apiRequest<SupervisedControllerReadiness>(
    `/api/supervised-browser-sessions/${sessionId}/controller/decision`,
    {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ applicationId, accepted }),
    },
  );

export const authorizeManualFinalSubmission = (applicationId: number, boundaryId: number) =>
  apiRequest<HumanFinalizationBoundary>(
    `/api/applications/${applicationId}/human-finalization/${boundaryId}/consent`,
    {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ acknowledged: true }),
    },
  );

export const getApplicantLedEntry = (app: number) =>
  apiRequest<{ available: boolean; explanation: string }>(
    `/api/applications/${app}/human-finalization/applicant-entry`,
  );
export const startApplicantLedEntry = (app: number) =>
  apiRequest<{ sessionId: string }>(`/api/applications/${app}/human-finalization/applicant-entry`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ acknowledged: true }),
  });

export const savePreparedReviewFeedback = (
  applicationId: number,
  boundaryId: number,
  comment: string,
) =>
  apiRequest<void>(`/api/applications/${applicationId}/human-finalization/${boundaryId}/feedback`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ comment }),
  });

export const getNeedsYouCompletionQueue = () =>
  apiRequest<ApplicationTrackerRow[]>("/api/applications/tracker/needs-you-queue/completion");
export const claimNextNeedsYou = (id: number) =>
  apiRequest<{ applicationId: number; taskId: number }>(
    `/api/applications/tracker/needs-you-queue/${id}/claim`,
    { method: "POST" },
  );

export const saveNeedsYouTaskComment = (app: number, task: number, comment: string) =>
  apiRequest<void>(`/api/applications/${app}/human-review/${task}/feedback`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ comment }),
  });

export const getNeedsYouActivityCompletion = (app: number, task: number) =>
  apiRequest<{ completed: boolean; message: string | null }>(
    `/api/applications/${app}/human-review/${task}/completion`,
    { cache: "no-store" },
  );

export const getCoverLetterSelection = (app: number) =>
  apiRequest<CoverLetterSelection>(`/api/applications/${app}/writing/cover-letter-selection`);
export const continueJobContext = (app: number) =>
  apiRequest<{ kind: string; actionableUserWork: boolean; safeReason: string }>(
    `/api/applications/${app}/preparation/next-boundary/continue-context`,
    { method: "POST" },
  );

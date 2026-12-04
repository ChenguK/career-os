import type { QuestionContext } from "./QuestionContext.js";
export type AnswerType = "TEXT" | "BOOLEAN" | "NUMBER" | "SINGLE_SELECT" | "MULTI_SELECT";

export interface FormIdentity {
  normalizedFormUrl: string;
  externalRequisitionId: string | null;
  externalFormKey: string | null;
}

export interface ObservedOption {
  externalOptionId: string;
  value: string;
  label: string;
  displayOrder: number;
}

export interface ApplicantFieldEvidence {
  constraints?: {
    observed: boolean;
    pattern: string | null;
    min: string | null;
    max: string | null;
    inputMode: string | null;
    validationMessage: string | null;
    customError: boolean;
  } | null;
  maxLength?: number | null;
  parentQuestionId?: string | null;
  conditionalControlId?: string | null;
  placeholder?: string | null;
  instructions?: string | null;
  interactionKind?:
    "PLAIN" | "NATIVE_SELECT" | "AUTOCOMPLETE" | "CUSTOM_SELECTION" | "ACCESSIBLE_COMBOBOX" | null;
  scopeLabel?: string | null;
  accessibleLabel: string | null;
  inputName: string | null;
  inputId: string | null;
  inputType: string | null;
  autocomplete: string | null;
}
export interface ObservedQuestion {
  fieldEvidence?: ApplicantFieldEvidence;
  context?: QuestionContext;
  availability?: "AVAILABLE" | "HIDDEN" | "DISABLED";
  externalQuestionId: string;
  questionText: string;
  answerType: AnswerType;
  required: boolean;
  pageKey: string;
  displayOrder: number;
  options: ObservedOption[];
}
export interface ObservedQuestionRecord extends ObservedQuestion {
  fingerprint: string;
  active: boolean;
}
export type CapturedAnswerProvenance =
  | "CAREEROS_UNCHANGED"
  | "USER_ENTERED"
  | "USER_EDITED"
  | "USER_SELECTED"
  | "EXISTING_PROVIDER_VALUE"
  | "UNKNOWN";
export interface CapturedApplicationAnswer {
  externalFieldId: string;
  questionFingerprint: string;
  canonicalKey: string | null;
  controlType: AnswerType;
  valueJson: string;
  provenance: CapturedAnswerProvenance;
}
export interface AuthorizedCapturedAnswer {
  externalId: string;
  canonicalKey: string | null;
  inputType: AnswerType;
  approvedValue: string;
  valueFormat: "JSON";
}
export interface HumanApplicationAnswerCapture {
  captureId: number;
  applicationId: number;
  snapshotId: number;
  preparationApprovalId: number;
  humanReviewTaskId: number;
  supervisedBrowserSessionId: string | null;
  capturedAt: string;
  valueCount: number;
  values: CapturedApplicationAnswer[];
}

export interface ObservedMaterialRequirement {
  availability?: "AVAILABLE" | "HIDDEN" | "DISABLED";
  externalFieldId: string;
  materialType: "RESUME" | "COVER_LETTER" | "OTHER";
  label: string;
  required: boolean;
  acceptTypes: string | null;
  displayOrder: number;
  pageKey: string;
}

export interface FormObservation {
  jobContext?: { sourceUrl: string; postingUrl: string; title: string; text: string };
  questions: ObservedQuestion[];
  materialRequirements: ObservedMaterialRequirement[];
  customContract?: import("./ObservationContract.js").CustomObservationMetadata;
}

export interface PreparationSession {
  id: number;
  applicationId: number;
  state:
    | "INITIALIZED"
    | "OPENING"
    | "COLLECTING_QUESTIONS"
    | "WAITING_FOR_USER"
    | "PREPARING_FIELDS"
    | "READY_FOR_REVIEW"
    | "FAILED"
    | "CANCELLED";
  normalizedFormUrl: string;
  currentPage?: string | null;
  currentQuestion?: string | null;
  checkpoint?: string | null;
  snapshotHash?: string | null;
  resumeState?: PreparationSession["state"] | null;
}

export interface ApplicationPreparation {
  jobIdentity?: { company: string; title: string; applicationUrl?: string | null } | null;
  jobContextRequired?: boolean;
  capability: "NONE" | "SESSION_ONLY" | "INSPECTION" | "FIELD_PREPARATION" | "READY_FOR_REVIEW";
  session: PreparationSession | null;
}

export interface ApplicationLock {
  lockState: "NOT_SUBMITTED" | "SUBMITTED" | "ARCHIVED" | "TESTING";
}

export interface ApplicationAutomation {
  state:
    | "NOT_APPROVED"
    | "APPROVED_FOR_PREP"
    | "NEEDS_ANSWERS"
    | "READY_FOR_REVIEW"
    | "APPROVED_TO_SUBMIT"
    | "BLOCKED";
  submissionMode: "PREPARE_ONLY" | "REQUIRE_REVIEW_BEFORE_SUBMIT";
}

export interface ObservationSnapshot {
  id: number;
  preparationSessionId: number;
  sequenceNumber: number;
  fingerprint: string;
  activeQuestionCount: number;
  inactiveQuestionCount: number;
}
export interface ProviderDiscoveryAuthority {
  authorizationId: number;
  applicationId: number;
  preparationSessionId: number;
  predecessorSnapshotId: number;
  authorizedGroupIds: string[];
  maximumStructuralInstantiations: number;
  status: "AUTHORIZED" | "IN_PROGRESS" | "COMPLETED" | "FAILED" | "EXPIRED";
  authorizedAt: string;
  expiresAt: string;
  successorSnapshotId: number | null;
  navigationAuthorized: true;
  inspectionAuthorized: true;
  disclosureDiscoveryAuthorized: true;
  repeatableGroupDiscoveryAuthorized: true;
  answerMutationAuthorized: false;
  materialAccessAuthorized: false;
  captchaAuthorized: false;
  authenticationChangeAuthorized: false;
  submissionAuthorized: false;
}

export type FieldValueSource = "APPLICANT_PROFILE" | "APPROVED_ANSWER" | "PREPARATION_APPROVAL";
export interface ApprovedFieldPlanItem {
  selectionBinding?: import("./GuardedFieldExecution.js").SelectionBinding | null;
  id: number;
  externalId: string;
  canonicalKey: string | null;
  answerType: "TEXT" | "BOOLEAN" | "NUMBER" | "SINGLE_SELECT";
  textValue: string | null;
  booleanValue: boolean | null;
  numberValue: number | null;
  source: FieldValueSource;
  sourceRecordId: number;
  sourceVerifiedAt: string;
}
export interface ApprovedFieldPlan {
  id: number;
  sessionId: number;
  generatedAt: string;
  fields: ApprovedFieldPlanItem[];
}
export interface PreparationExecutionContract {
  applicationId: number;
  sessionId: number;
  preparationApprovalId: number;
  executionAuthorizationId: number;
  approvedFieldPlanId: number;
  approvalVersion: number;
  schemaVersion: string;
  planHash: string;
  snapshotId: number;
  snapshotFingerprint: string;
  normalizedFormUrl: string;
  authorizedAt: string;
  expiresAt: string;
  authorizationStatus: "CURRENT";
  expectedExecutableFieldCount: number;
  fields: ApprovedFieldPlanItem[];
  intentionallyUnmappedOptionalIds: string[];
  materials: {
    externalId: string;
    required: boolean;
    materialId: number | null;
    materialType: string | null;
    fileSize: number | null;
    materialUpdatedAt: string | null;
  }[];
  uploadAuthorized: false;
  submissionMode: "PREPARE_ONLY";
}
export interface PreparationExecutionAuthorization {
  authorizationId: number;
  applicationId: number;
  sessionId: number;
  snapshotId: number;
  preparationApprovalId: number;
  planHash: string;
  issuedAt: string;
  expiresAt: string;
  begunAt: string | null;
  status: "CURRENT" | "EXPIRED" | "CONSUMED" | "REVOKED" | "DRIFTED" | "INACTIVE";
  executable: boolean;
  uploadAuthorized: false;
  contextualAnswerAuthorized: false;
  submissionAuthorized: false;
  submissionMode: "PREPARE_ONLY";
}
export type PreparationExecutionStage =
  | "BROWSER_STARTED"
  | "PROVIDER_CONTACT_STARTED"
  | "PROVIDER_MUTATION_STARTED"
  | "FIELD_INTERACTION_STARTED"
  | "FIELD_PREPARATION_COMPLETED"
  | "MATERIAL_INTERACTION_STARTED"
  | "MATERIAL_INTERACTION_COMPLETED"
  | "PROVIDER_VERIFICATION_COMPLETED";
export type PreparationLocalExecutionStage =
  | "AUTHORIZATION_VALIDATION"
  | "EXECUTION_CONTRACT_VALIDATION"
  | "ADAPTER_RESOLUTION"
  | "CAPABILITY_RESOLUTION"
  | "BROWSER_LAUNCH"
  | "BROWSER_CONTEXT_CREATION"
  | "PAGE_CREATION"
  | "NAVIGATION_SETUP"
  | "NAVIGATION_REQUEST"
  | "PROVIDER_CONTACT"
  | "FIELD_EXECUTION"
  | "MATERIAL_UPLOAD"
  | "PROVIDER_VERIFICATION"
  | "EXECUTION_COMPLETION";
export type PreparationExecutionTerminalStatus =
  | "COMPLETED"
  | "FAILED_LOCAL"
  | "FAILED_AFTER_CONTACT"
  | "FAILED_AFTER_MUTATION"
  | "FAILED_BEFORE_PROVIDER"
  | "FAILED_AFTER_PROVIDER";
export interface PreparationExecutionAttempt {
  attemptId: number;
  applicationId: number;
  sessionId: number;
  snapshotId: number;
  preparationApprovalId: number;
  executionAuthorizationId: number;
  fieldPlanId: number;
  planHash: string;
  workerStartedAt: string;
  browserStartedAt: string | null;
  providerContactStartedAt: string | null;
  providerMutationStartedAt: string | null;
  fieldInteractionStartedAt: string | null;
  providerInteractionStartedAt: string | null;
  terminalAt: string | null;
  terminalStatus: PreparationExecutionTerminalStatus | null;
  safeFailureClassification: string | null;
  recoveryEligibility: string;
  events: {
    type: string;
    occurredAt: string;
    safeFailureClassification: string | null;
    executionStage: PreparationLocalExecutionStage | null;
    sanitizedErrorCode: string | null;
  }[];
}
export interface PreparationExecutionEvidence {
  authorizationId: number;
  consumed: boolean;
  historicalEvidenceIncomplete: boolean;
  attemptId: number | null;
  recoveryEligibility: string;
  attempt: PreparationExecutionAttempt | null;
}
export interface PreparationContinuationEligibility {
  eligible: boolean;
  reasonCode: string | null;
  reason: string | null;
  anchorMode: "ACTIVE_EXECUTION" | "HISTORICAL_PREPARATION" | null;
  attemptId: number | null;
  applicationId: number | null;
  sessionId: number | null;
  snapshotId: number | null;
  preparationApprovalId: number | null;
  approvedFieldPlanId: number | null;
  planHash: string | null;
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
  uploadAuthorized: false;
  submissionMode: "PREPARE_ONLY";
  state: "READY_FOR_REVIEW";
}
export interface ResumeUploadExecutionContract {
  applicationId: number;
  sessionId: number;
  authorizationId: number;
  snapshotId: number;
  snapshotFingerprint: string;
  provider: string;
  normalizedFormUrl: string;
  externalId: string;
  expectedControlType: "FILE";
  materialId: number;
  materialType: "RESUME" | "COVER_LETTER";
  materialSize: number;
  materialMimeType: string;
  materialFilename: string;
  byteCapability: string;
  expiresAt: string;
  maximumUploadInteractions: 1;
  uploadAuthorized: true;
  refillAuthorized: false;
  contextualAnswerAuthorized: false;
  submissionAuthorized: false;
  submissionMode: "PREPARE_ONLY";
}
export interface TextRestorationExecutionContract {
  authorizationId: number;
  applicationId: number;
  sessionId: number;
  normalizedFormUrl: string;
  expectedFieldCount: number;
  status: "CURRENT" | "CONSUMED";
  refillAuthorized: true;
  uploadAuthorized: false;
  contextualAnswerAuthorized: false;
  submissionAuthorized: false;
  items: {
    externalId: string;
    canonicalKey: string | null;
    inputType: AnswerType;
    approvedValue: string;
    valueFormat: "RAW_TEXT" | "JSON";
    selectionBinding?: import("./GuardedFieldExecution.js").SelectionBinding | null;
  }[];
}
export interface TextRestorationAuthorizationResponse {
  approvalVersion?: number;
  snapshotFingerprint?: string;
  expiresAt?: string;
  id: number;
  applicationId: number;
  sessionId: number;
  snapshotId: number;
  approvedFieldPlanId: number;
  expectedFieldCount: number;
  status: "CURRENT";
  refillAuthorized: true;
  uploadAuthorized: false;
  contextualAnswerAuthorized: false;
  submissionAuthorized: false;
  items: {
    externalId: string;
    canonicalKey: string | null;
    inputType: string;
    valueFormat: "RAW_TEXT" | "JSON";
  }[];
}
export interface ResumeUploadResult {
  status:
    | "INTERACTION_COMPLETED_PENDING_PROVIDER_VERIFICATION"
    | "FAILED_MISSING"
    | "FAILED_AMBIGUOUS"
    | "FAILED_EXISTING_FILE"
    | "FAILED_PROVIDER"
    | "FAILED_AUTHORIZATION";
  interactionAttempted: boolean;
  safeMessage: string | null;
}
export type UploadProviderVerificationOutcome =
  | "PROVIDER_ACCEPTED"
  | "PROVIDER_REJECTED"
  | "PROVIDER_PROCESSING_TIMEOUT"
  | "PROVIDER_STATE_INDETERMINATE";
export interface UploadNetworkObservation {
  sequence: number;
  method: "POST" | "PUT" | "PATCH";
  host: string;
  pathname: string;
  resourceType: "fetch" | "xhr";
  state: "COMPLETED" | "FAILED";
  status: number | null;
  durationMs: number;
}
export interface UploadWidgetObservation {
  candidateCount: number;
  enabled: boolean;
  attachmentPresent: boolean;
  removeControlPresent: boolean;
  replaceControlPresent: boolean;
  statusRolePresent: boolean;
  progressPresent: boolean;
  errorState: boolean;
  successState: boolean;
  additionalActionPresent: boolean;
}
export interface ResumeUploadDiagnostic {
  outcome: UploadProviderVerificationOutcome;
  network: UploadNetworkObservation[];
  widget: UploadWidgetObservation;
  timedOut: boolean;
  observationDurationMs: number;
  pendingRequestCount: number;
  uploadHandleCreated?: boolean;
  fileValueAttached?: boolean;
  uploadTargetPresent?: boolean;
  directTransferAttempted?: boolean;
  directTransferSucceeded?: boolean;
  directTransferFailed?: boolean;
  directTransferDurationMs?: number;
  fileAssociationRecognized?: boolean;
  targetFieldCorrelated?: boolean;
  providerErrorsPresent?: boolean;
  observedFile?: {
    filename: string;
    size: number;
    mimeType: string;
    providerFieldId: string;
    displayedFilenameMatch?: boolean | null;
  };
  triggerBoundary?: UploadTriggerBoundaryDiagnostic;
}
export type UploadControlTransition =
  | "CONTROL_STABLE"
  | "CONTROL_REPLACED"
  | "CONTROL_DISCONNECTED_NO_REPLACEMENT"
  | "CONTROL_BECAME_AMBIGUOUS"
  | "CONTROL_STATE_INDETERMINATE";
export interface UploadControlSample {
  point:
    | "BEFORE_FILE_INTERACTION"
    | "INPUT_EVENT"
    | "CHANGE_EVENT"
    | "SET_INPUT_FILES_RESOLVED"
    | "OBSERVATION_ENDED";
  sequence: number;
  originalToken: number;
  eventTargetToken: number | null;
  currentExactToken: number | null;
  candidateCount: number;
  originalConnected: boolean;
  eventTargetIsOriginal: boolean | null;
  currentExactIsOriginal: boolean;
}
export interface ProviderMutationCandidate {
  sequence: number;
  method: "POST" | "PUT" | "PATCH";
  host: string;
  pathname: string;
  resourceType: "fetch" | "xhr";
  state: "STARTED" | "COMPLETED" | "FAILED";
  status: number | null;
  durationMs: number;
  phase: "BEFORE_INPUT" | "INPUT_TO_CHANGE" | "CHANGE_TO_RESOLVED" | "AFTER_RESOLVED";
}
export interface UploadBoundaryTimelineEvent {
  sequence: number;
  type:
    | "BEFORE_FILE_INTERACTION"
    | "INPUT_EVENT"
    | "CHANGE_EVENT"
    | "SET_INPUT_FILES_RESOLVED"
    | "ORIGINAL_CONTROL_DISCONNECTED"
    | "EXACT_CONTROL_REPLACED"
    | "CLASSIFIED_UPLOAD_REQUEST_STARTED"
    | "UNCLASSIFIED_ASHBY_MUTATION_STARTED"
    | "REQUEST_COMPLETED"
    | "REQUEST_FAILED"
    | "OBSERVATION_ENDED";
  interactionPhase: "BEFORE_INPUT" | "INPUT_TO_CHANGE" | "CHANGE_TO_RESOLVED" | "AFTER_RESOLVED";
}
export interface UploadTriggerBoundaryDiagnostic {
  controlTransition: UploadControlTransition;
  controlSamples: UploadControlSample[];
  mutationCandidates: ProviderMutationCandidate[];
  timeline: UploadBoundaryTimelineEvent[];
}
export interface ResumeUploadResultResponse {
  resultId: number;
  authorizationId: number;
  status: string;
  interactionCount: number;
}
export type MaterialRetentionOutcome =
  "ATTACHED_VERIFIED" | "NOT_RETAINED" | "INDETERMINATE" | "MISSING" | "AMBIGUOUS";
export interface MaterialRetentionEvidence {
  candidateCount: number;
  controlConnected: boolean;
  controlEnabled: boolean;
  rawControlNonEmpty: boolean;
  attachmentIndicatorPresent: boolean;
  removeIndicatorPresent: boolean;
  replaceIndicatorPresent: boolean;
  statusIndicatorPresent: boolean;
  typedFileStatePresent: boolean;
  requirementSatisfied: boolean;
  observationDurationMs: number;
}
export type AttachmentState =
  | "SELECTED_LOCALLY"
  | "UPLOAD_PENDING"
  | "VISIBLY_ATTACHED"
  | "VISIBLE_FAILURE"
  | "CLEARLY_ABSENT"
  | "UNCERTAIN";
export interface MaterialRetentionObservation {
  attachmentState?: AttachmentState;
  visibleFilenames?: string[];
  outcome: MaterialRetentionOutcome;
  evidence: MaterialRetentionEvidence;
}
export interface MaterialRetentionContract {
  applicationId: number;
  sessionId: number;
  snapshotId: number;
  resultId: number;
  authorizationId: number;
  providerVerificationId: number;
  materialId: number;
  provider: string;
  normalizedFormUrl: string;
  externalId: string;
  expectedControlType: "FILE";
  readOnly: true;
  materialFetchAuthorized: false;
  uploadAuthorized: false;
  textMutationAuthorized: false;
  contextualAnswerAuthorized: false;
  submissionAuthorized: false;
}
export interface UploadProviderVerificationRequest {
  verificationKey: string;
  outcome: UploadProviderVerificationOutcome;
  observedAt: string;
  evidence: {
    relevantRequestCount: number;
    pendingRequestCount: number;
    completedRequestCount: number;
    failedRequestCount: number;
    timedOut: boolean;
    observationDurationMs: number;
    widget: Omit<UploadWidgetObservation, "enabled">;
    uploadHandleCreated: boolean;
    uploadTargetPresent: boolean;
    directTransferAttempted: boolean;
    directTransferSucceeded: boolean;
    directTransferFailed: boolean;
    directTransferDurationMs: number;
    fileAssociationRecognized: boolean;
    targetFieldCorrelated: boolean;
    fileValueAttached: boolean;
    providerErrorsPresent: boolean;
  };
  fileObservation?: {
    filename: string;
    size: number;
    mimeType: string;
    providerFieldId: string;
    displayedFilenameMatch?: boolean | null;
  };
}

export interface SubmissionExecutionContract {
  expectedForms?: readonly import("./SubmissionParticipation.js").ExpectedSubmissionForm[];
  authorizationId: number;
  applicationId: number;
  sessionId: number;
  snapshotId: number;
  snapshotFingerprint: string;
  preparationApprovalId: number;
  executionAuthorizationId: number;
  approvedFieldPlanId: number;
  planHash: string;
  formTargetId: number;
  normalizedFormUrl: string;
  provider: string;
  capability: "FINAL_SUBMISSION";
  providerActionIdentity: string;
  maximumSubmissionInteractions: 1;
  submissionAuthorized: true;
  fieldPreparationAuthorized: false;
  materialUploadAuthorized: false;
  contextualAnswerAuthorized: false;
  expiresAt: string;
  materials: readonly {
    materialId: number;
    materialType: "RESUME" | "COVER_LETTER";
    externalId: string;
  }[];
  optionalExternalIds: readonly string[];
}

export interface SubmissionResultResponse {
  resultId: number;
}
export interface UploadTriggerDiagnosticRequest {
  diagnosticKey: string;
  observedAt: string;
  controlTransition: UploadControlTransition;
  samples: {
    sequence: number;
    phase: UploadControlSample["point"];
    exactCandidateCount: number;
    originalConnected: boolean;
    eventTargetIsOriginal: boolean | null;
    currentExactIsOriginal: boolean;
    replacementDetected: boolean;
    ambiguityDetected: boolean;
  }[];
  events: {
    sequence: number;
    type: UploadBoundaryTimelineEvent["type"];
    interactionPhase: UploadBoundaryTimelineEvent["interactionPhase"];
  }[];
  mutationCandidates: {
    sequence: number;
    method: "POST" | "PUT" | "PATCH";
    host: string;
    pathname: string;
    resourceType: "fetch" | "xhr";
    state: "STARTED" | "COMPLETED" | "FAILED";
    status: number | null;
    durationMs: number;
    interactionPhase: ProviderMutationCandidate["phase"];
  }[];
}
export interface ResumeUploadAttempt {
  result: ResumeUploadResult;
  diagnostic: ResumeUploadDiagnostic;
}
/** @deprecated Provider-neutral name is ProviderMutationCandidate. */
export type AshbyMutationCandidate = ProviderMutationCandidate;
export type FieldPreparationOutcome = "PREPARED" | "SKIPPED" | "FAILED";
export interface FieldPreparationResult {
  planItemId: number;
  outcome: FieldPreparationOutcome;
  safeMessage: string | null;
  preparedAt: string | null;
}
export interface ReviewScreenshotReference {
  reference: string;
  pageKey: string | null;
  capturedAt: string;
}

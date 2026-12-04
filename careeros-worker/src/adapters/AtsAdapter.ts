import type { ClassifiedField } from "../QuestionContext.js";
import type { InspectionAssessment } from "../AdaptivePageDiscovery.js";
import type { Locator, Page, Request, Route } from "playwright";
import type { ObservationPhase } from "../ObservationFailure.js";
import type { StructuralDiscoveryCandidate } from "../ProgressiveFormDiscovery.js";

import type {
  ApprovedFieldPlanItem,
  FieldPreparationResult,
  FormIdentity,
  FormObservation,
  MaterialRetentionObservation,
  ResumeUploadAttempt,
  ResumeUploadDiagnostic,
  ResumeUploadResult,
  ObservedQuestionRecord,
  CapturedApplicationAnswer,
  AuthorizedCapturedAnswer,
} from "../domain.js";

export type AtsCapability =
  | "READ_ONLY_OBSERVATION"
  | "OBSERVATION"
  | "FIELD_PREPARATION"
  | "SINGLE_FILE_UPLOAD"
  | "PROVIDER_VERIFICATION"
  | "MATERIAL_RETENTION_VERIFICATION"
  | "REQUIRED_STATE_VERIFICATION"
  | "HUMAN_CHALLENGE"
  | "DRAFT_PERSISTENCE"
  | "SUBMISSION"
  | "HUMAN_ANSWER_CAPTURE"
  | "STRUCTURAL_DISCOVERY"
  | "GUARDED_SELECTION_RESTORATION";
export type ProviderExecutionMode =
  "AUTONOMOUS" | "SUPERVISED_SUBMISSION" | "HUMAN_FINALIZATION" | "MANUAL";

export interface ObservationCapability {
  /** Attach read-only evidence listeners before navigation; never initiates an interaction. */
  beforeObservationNavigation?(page: Page): Promise<void>;
  openApplicationForm(page: Page): Promise<void>;
  inspectIdentity(page: Page): Promise<FormIdentity>;
  readJobContext?(page: Page): Promise<FormObservation["jobContext"]>;
  collectObservation(
    page: Page,
    progress?: (phase: ObservationPhase, controlCount?: number) => Promise<void>,
    options?: { captureJobContext: boolean },
  ): Promise<FormObservation>;
}
/** Sanitized inspection-only verification evidence; recognition is not permission. */
export interface ResponseContractEvidence {
  schemaVersion: "ASHBY_RESPONSE_DIAGNOSTICS_V1";
  stage: "BODY" | "JSON_PARSE" | "ENVELOPE" | "SCHEMA" | "IDENTITY";
  path: string;
  rule:
    | "TYPE"
    | "ALLOWED_KEYS"
    | "BOUNDED_TEXT"
    | "ARRAY_BOUND"
    | "VARIANT"
    | "UNIQUE_ID"
    | "PRESENCE"
    | "EMPTY_INITIAL_VALUE"
    | "SIZE"
    | "JSON_PARSE"
    | "GRAPHQL_ERRORS"
    | "UUID"
    | "ROUTE_IDENTITY"
    | "VALIDATED";
  expected:
    | "OBJECT"
    | "KNOWN_FIELDS"
    | "NONEMPTY_STRING"
    | "BOOLEAN"
    | "ARRAY"
    | "BOUNDED_ARRAY"
    | "KNOWN_VARIANT"
    | "UNIQUE_ID"
    | "PRESENT"
    | "EMPTY_VALUE"
    | "NONEMPTY_ARRAY"
    | "BOUNDED_BODY"
    | "VALID_JSON"
    | "ABSENT_OR_EMPTY_ARRAY"
    | "UUID"
    | "MATCHING_IDENTITY"
    | "VALID_RESPONSE";
  observed: "MISSING" | "NULL" | "ARRAY" | "OBJECT" | "STRING" | "BOOLEAN" | "NUMBER";
  responseBytes: number;
  identity: "NOT_CHECKED" | "MATCH" | "MISMATCH";
}
export interface ProviderDataVerificationEvidence {
  operationType: "QUERY" | "MUTATION" | "SUBSCRIPTION" | "PERSISTED" | "BATCH" | "UNKNOWN";
  knownDocument: boolean;
  contractMatched: boolean;
  responseReceived: boolean;
  responseEvidence?: ResponseContractEvidence;
  responseMismatches?: {
    schemaVersion: "ASHBY_RESPONSE_MISMATCHES_V1";
    items: ResponseContractEvidence[];
    totalMismatchCount: number | null;
    truncated: boolean;
    workUnits: number;
  };
  contractVersion?: "ASHBY_PUBLIC_FORM_READ_V1";
  decision?: "VERIFIED_INSPECTION_READ" | "INSUFFICIENT_EVIDENCE";
  condition:
    | "REQUEST_LIMIT"
    | "VERIFIED_CONTRACT"
    | "RESPONSE_VALIDATED"
    | "METHOD_OR_RESOURCE"
    | "CONTENT_TYPE"
    | "ENDPOINT_PARAMETERS"
    | "VARIABLE_MISMATCH"
    | "HEADER_MISMATCH"
    | "RESPONSE_BOUND"
    | "RESPONSE_SCHEMA"
    | "RESPONSE_IDENTITY"
    | "GRAPHQL_ERROR"
    | "RESPONSE_REDIRECT"
    | "RESPONSE_STATUS"
    | "RESPONSE_CONTENT_TYPE"
    | "RESPONSE_UNAVAILABLE"
    | "UNVERIFIED_SEMANTICS"
    | "UNVERIFIED_DOCUMENT"
    | "BATCH_UNSUPPORTED"
    | "PERSISTED_QUERY_UNVERIFIED"
    | "MALFORMED_BODY"
    | "BODY_LIMIT"
    | "NON_QUERY"
    | "DESTINATION_MISMATCH";
}
export interface InspectionRequestEvidence {
  method: "GET" | "HEAD" | "POST" | "PUT" | "PATCH" | "DELETE" | "OPTIONS" | "OTHER";
  origin: "PROVIDER" | "ASSET" | "OTHER" | "UNEXPECTED";
  route:
    | "APPLICATION_VIEW"
    | "GRAPHQL"
    | "PUBLIC_ASSET"
    | "PROVIDER_DATA"
    | "APPLICATION_ACTION"
    | "BOOTSTRAP_MANIFEST"
    | "UNKNOWN";
  classification:
    | "PUBLIC_PAGE_READ"
    | "PUBLIC_RESOURCE_READ"
    | "PUBLIC_DATA_READ"
    | "VERIFIED_READ_ONLY_HYDRATION"
    | "GRAPHQL_QUERY_UNVERIFIED"
    | "APPLICATION_MUTATION"
    | "UNKNOWN_POST"
    | "BOOTSTRAP_MANIFEST"
    | "UNKNOWN_REQUEST";
  resourceType?:
    | "DOCUMENT"
    | "SCRIPT"
    | "STYLESHEET"
    | "IMAGE"
    | "FONT"
    | "MEDIA"
    | "XHR"
    | "FETCH"
    | "EVENTSOURCE"
    | "WEBSOCKET"
    | "MANIFEST"
    | "OTHER";
  assessment?: InspectionAssessment;
  verification?: ProviderDataVerificationEvidence;
  permitted: boolean;
  hydration: "YES" | "NO" | "UNKNOWN";
  operationHash: string | null;
}
export interface FormReadinessEvidence {
  condition:
    | "CONTAINER_MISSING"
    | "CONTAINER_AMBIGUOUS"
    | "CONTAINER_HIDDEN"
    | "PROVIDER_LOADING"
    | "CONTROLS_MISSING"
    | "EXPECTED_CONTROLS_MISSING"
    | "SUBMISSION_CONTROL_MISSING"
    | "STRUCTURE_UNSTABLE"
    | "READY";
  documentState: "LOADING" | "INTERACTIVE" | "COMPLETE";
  container: "PROVIDER" | "NATIVE" | "NONE";
  controlCount: number;
  documentCount: number;
  submissionCount: number;
  childFrameCount: number;
  missingExpectedCount: number;
  missingIdentityHashes: string[];
  sampleCount: number;
  elapsedMs: number;
}
export interface ApplicationNavigationEvidence {
  state:
    | "UNKNOWN"
    | "OVERVIEW"
    | "ALREADY_SELECTED"
    | "FORM_RENDERED"
    | "SELECTED"
    | "UNAVAILABLE"
    | "AMBIGUOUS"
    | "UNEXPECTED_DESTINATION"
    | "UNSAFE_CONTROL"
    | "TIMEOUT"
    | "MUTATION_BLOCKED";
  needed: boolean;
  attempted: boolean;
}
export interface BootstrapEvidence {
  state:
    | "NOT_DISCOVERED"
    | "NOT_REQUIRED"
    | "DECLARED"
    | "COMPLETE"
    | "BLOCKED"
    | "UNAVAILABLE"
    | "INVALID_RESPONSE";
  condition:
    | "NONE"
    | "INVALID_DECLARATION"
    | "REQUEST_CONTRACT"
    | "REDIRECT"
    | "HTTP_STATUS"
    | "CONTENT_TYPE"
    | "RESPONSE_BOUND"
    | "MANIFEST_SCHEMA"
    | "TIMEOUT"
    | "FETCH_FAILED";
  manifestIdentityHash: string | null;
}
/** Explicit inspection opt-in: no answer entry, files, draft saves or finalization. */
export interface ReadOnlyObservationCapability {
  readonly safetyContractVersion: "NON_APPLICATION_CHANGING_OBSERVATION_V1";
  inspectionSession?(authorizedUrl: string): ReadOnlyObservationCapability;
  handleInspectionRequest?(route: Route): Promise<boolean>;
  verifyInspectionRequests?(): Promise<void>;
  ensureApplicationView?(page: Page, maximumMs?: number): Promise<void>;
  discoveryFormSelector?: string;
  inspectionProgress?(): {
    applicationNavigation: ApplicationNavigationEvidence;
    bootstrap: BootstrapEvidence;
  };
  navigationUrl(authorizedUrl: string): string;
  equivalentDestination(observedUrl: string, authorizedUrl: string): boolean;
  providerDataRequest(url: string): boolean;
  classifyRequest?(request: Request, authorizedUrl: string): InspectionRequestEvidence;
  awaitForm(
    page: Page,
    expectedExternalIds?: readonly string[],
    report?: (evidence: FormReadinessEvidence) => void,
    maximumMs?: number,
  ): Promise<void>;
  inspectIdentity(page: Page): Promise<FormIdentity>;
  collectObservation(page: Page): Promise<FormObservation>;
  collectClassifiedObservation?(page: Page, fields: ClassifiedField[]): Promise<FormObservation>;
  inspectEnvironment(
    page: Page,
  ): Promise<"AVAILABLE" | "SESSION_EXPIRED" | "PROVIDER_CHALLENGE_REQUIRED">;
  submissionControlAvailable(page: Page): Promise<boolean>;
}
export interface StructuralDiscoveryCapability {
  structuralDiscoveryCandidates(
    page: Page,
    authorizedFormExternalId: string,
  ): Promise<StructuralDiscoveryCandidate[]>;
}
/** Explicit edge contract for authoritative non-native validation; observation only. */
export interface CustomValidationObservationCapability extends ObservationCapability {
  readonly customValidationContractVersion: string;
}

export interface FieldPreparationCapability {
  openApplicationForm(page: Page): Promise<void>;
  prepareFields(page: Page, fields: ApprovedFieldPlanItem[]): Promise<FieldPreparationResult[]>;
}

export type FileControlState =
  "EMPTY" | "EXISTING_FILE_PRESENT" | "UNKNOWN" | "MISSING" | "AMBIGUOUS";
export interface SingleFilePayload {
  name: string;
  mimeType: string;
  buffer: Buffer;
}
export interface SingleFileUploadCapability {
  openApplicationForm(page: Page): Promise<void>;
  inspectFileControl(page: Page, externalId: string): Promise<FileControlState>;
  prepareSingleFile(
    page: Page,
    externalId: string,
    payload: SingleFilePayload,
  ): Promise<ResumeUploadAttempt>;
}

export interface ProviderVerificationCapability {
  observeSingleFileInteraction(
    page: Page,
    input: Locator,
    interaction: () => Promise<void>,
  ): Promise<ResumeUploadDiagnostic>;
}
export interface MaterialRetentionVerificationCapability {
  openApplicationForm(page: Page): Promise<void>;
  inspectMaterialRetention(
    page: Page,
    externalId: string,
    expectedFilename?: string,
  ): Promise<MaterialRetentionObservation>;
  verifyPreparedFileIdentity?(
    page: Page,
    externalId: string,
    expected: { filename: string; bytes: number; mime: string; sha256?: string },
  ): Promise<boolean>;
}
export type HumanChallengeState =
  | "NO_HUMAN_CHALLENGE"
  | "HUMAN_CHALLENGE_PRESENT"
  | "HUMAN_CHALLENGE_CLEARED"
  | "HUMAN_CHALLENGE_STATE_INDETERMINATE";
export interface HumanChallengeCapability {
  inspectHumanChallenge(page: Page): Promise<HumanChallengeState>;
}
export interface RequiredControlState {
  externalId: string;
  required: boolean;
  satisfied: boolean;
  kind: "FIELD" | "MATERIAL";
}
export interface RequiredStateVerification {
  controls: RequiredControlState[];
  optionalUnansweredIds: string[];
  unapprovedRequiredExternalIds?: string[];
  finalizationState: "READY" | "BLOCKED" | "DISABLED" | "MISSING" | "AMBIGUOUS" | "INDETERMINATE";
}
export interface RequiredStateVerificationCapability {
  inspectRequiredState(
    page: Page,
    requiredExternalIds: readonly string[],
    optionalExternalIds: readonly string[],
  ): Promise<RequiredStateVerification>;
}
export interface HumanAnswerCaptureCapability {
  captureApplicationAnswers(
    page: Page,
    questions: readonly ObservedQuestionRecord[],
    baseline: ReadonlyMap<string, string>,
  ): Promise<CapturedApplicationAnswer[]>;
  restoreApplicationAnswers(
    page: Page,
    answers: readonly AuthorizedCapturedAnswer[],
    questions: readonly ObservedQuestionRecord[],
    progress?: (event: RestorationProgress) => Promise<void>,
  ): Promise<void>;
}
export interface RestorationProgress {
  externalId: string;
  controlType: string;
  externalOptionId: string | null;
  phase: "LOCATING" | "INTERACTING" | "READBACK" | "COMPLETE";
  state: "NOT_ATTEMPTED" | "INTERACTION_STARTED" | "RESTORED" | "VERIFIED" | "FAILED";
  operation: string;
  failureCategory: string | null;
  safeMessage: string | null;
  interactionBegan: boolean;
  controlChanged: boolean;
}

export interface DraftPersistenceCapability {
  readonly draftPersistenceSupported: true;
}
export type SubmissionControlState = "READY" | "MISSING" | "AMBIGUOUS" | "DISABLED";
export type FinalizationClassification =
  | "READY"
  | "MISSING"
  | "AMBIGUOUS"
  | "HIDDEN"
  | "DISABLED_PROVIDER_VALIDATION"
  | "CHALLENGE_BLOCKED"
  | "PENDING_PROVIDER_STATE"
  | "DISABLED_NO_BLOCKER"
  | "NOT_INTERACTABLE"
  | "UNSUPPORTED";
export interface FinalizationInvalidControl {
  externalId: string;
  controlType: string;
  conditional: boolean;
  safeMessage: string;
}
export interface FinalizationEvidence {
  providerActionIdentity: string;
  classification: FinalizationClassification;
  controlCount: number;
  visible: boolean;
  enabled: boolean;
  nativeFormValid: boolean | null;
  invalidRequiredControls: FinalizationInvalidControl[];
  blockerCount: number;
  challengePresent: boolean;
  pendingProviderState: boolean;
  observedAt: string;
}
export type SubmissionVerificationOutcome =
  "ACCEPTED" | "REJECTED" | "PROCESSING_TIMEOUT" | "INDETERMINATE";
export interface SubmissionAttempt {
  applicationConfirmationSource?: "VISIBLE_APPLICATION_SUCCESS";
  formResults?: readonly import("../SubmissionParticipation.js").CorrelatedFormResult[];
  identityCorrelationVerified?: boolean;
  interactionAttempted: boolean;
  outcome: SubmissionVerificationOutcome;
  confirmationStatePresent: boolean;
  providerSubmissionReferenceHash: string | null;
  safeMessage: string;
}
export interface SubmissionCapability {
  readonly submissionSupported: true;
  /** Passive provider verification only; it must never cause or repeat an interaction. */
  observeManualSubmission?: (page: Page, signal: AbortSignal) => Promise<SubmissionAttempt>;
  openApplicationForm(page: Page): Promise<void>;
  inspectFinalizationEvidence(
    page: Page,
    providerActionIdentity: string,
  ): Promise<FinalizationEvidence>;
  inspectSubmissionControl(
    page: Page,
    providerActionIdentity: string,
  ): Promise<SubmissionControlState>;
  finalizeOnce(
    page: Page,
    providerActionIdentity: string,
    expectedForms?: readonly import("../SubmissionParticipation.js").ExpectedSubmissionForm[],
  ): Promise<SubmissionAttempt>;
}

export interface AtsCapabilities {
  guardedSelections?: import("../GuardedFieldExecution.js").GuardedSelectionCapability;
  observation?: ObservationCapability;
  readOnlyObservation?: ReadOnlyObservationCapability;
  publicDomObservation?: ObservationCapability;
  customValidationObservation?: CustomValidationObservationCapability;
  fieldPreparation?: FieldPreparationCapability;
  singleFileUpload?: SingleFileUploadCapability;
  providerVerification?: ProviderVerificationCapability;
  materialRetentionVerification?: MaterialRetentionVerificationCapability;
  requiredStateVerification?: RequiredStateVerificationCapability;
  humanChallenge?: HumanChallengeCapability;
  draftPersistence?: DraftPersistenceCapability;
  submission?: SubmissionCapability;
  humanAnswerCapture?: HumanAnswerCaptureCapability;
  structuralDiscovery?: StructuralDiscoveryCapability;
}

/**
 * A reusable standards implementation may supply a capability only when the
 * selected provider explicitly opts into the same profile for that capability.
 * Missing declarations are intentionally unsupported; there is no implicit
 * fallback from a specialized adapter to generic browser behavior.
 */
export type StandardsCapabilityProfile = "NATIVE_HTML";
export type StandardsCapabilityCompatibility = Partial<
  Record<keyof AtsCapabilities, StandardsCapabilityProfile>
>;

export interface AtsAdapter {
  readonly provider: string;
  readonly executionMode?: ProviderExecutionMode;
  canHandle(url: URL): boolean;
  readonly capabilities?: AtsCapabilities;
  readonly standardsCapabilityProvider?: StandardsCapabilityProfile;
  readonly standardsCompatibility?: StandardsCapabilityCompatibility;
  /** Compatibility surface for injected test adapters; production declares capabilities. */
  openApplicationForm?(page: Page): Promise<void>;
  inspectIdentity?(page: Page): Promise<FormIdentity>;
  collectObservation?(page: Page): Promise<FormObservation>;
  prepareFields?(page: Page, fields: ApprovedFieldPlanItem[]): Promise<FieldPreparationResult[]>;
}

export interface ResumeUploadAdapter extends AtsAdapter {
  inspectResumeUploadControl(page: Page, externalId: string): Promise<FileControlState>;
  prepareResumeUpload(
    page: Page,
    externalId: string,
    payload: SingleFilePayload,
  ): Promise<ResumeUploadResult>;
  prepareResumeUploadWithDiagnostic?(
    page: Page,
    externalId: string,
    payload: SingleFilePayload,
  ): Promise<ResumeUploadAttempt>;
}

export function declaredCapabilities(adapter: AtsAdapter): ReadonlySet<AtsCapability> {
  const c = adapter.capabilities;
  return new Set<AtsCapability>([
    ...(c?.observation ? ["OBSERVATION" as const] : []),
    ...(c?.guardedSelections?.verification === "VERIFIED"
      ? ["GUARDED_SELECTION_RESTORATION" as const]
      : []),
    ...(c?.fieldPreparation ? ["FIELD_PREPARATION" as const] : []),
    ...(c?.singleFileUpload ? ["SINGLE_FILE_UPLOAD" as const] : []),
    ...(c?.providerVerification ? ["PROVIDER_VERIFICATION" as const] : []),
    ...(c?.materialRetentionVerification ? ["MATERIAL_RETENTION_VERIFICATION" as const] : []),
    ...(c?.requiredStateVerification ? ["REQUIRED_STATE_VERIFICATION" as const] : []),
    ...(c?.humanChallenge ? ["HUMAN_CHALLENGE" as const] : []),
    ...(c?.draftPersistence ? ["DRAFT_PERSISTENCE" as const] : []),
    ...(c?.submission ? ["SUBMISSION" as const] : []),
    ...(c?.humanAnswerCapture ? ["HUMAN_ANSWER_CAPTURE" as const] : []),
    ...(c?.structuralDiscovery ? ["STRUCTURAL_DISCOVERY" as const] : []),
  ]);
}

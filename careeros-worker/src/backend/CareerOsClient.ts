import type {
  ApplicationPreparation,
  FormIdentity,
  ObservedQuestion,
  ObservedMaterialRequirement,
  ApprovedFieldPlan,
  FieldPreparationResult,
  ReviewScreenshotReference,
  ApplicationLock,
  ApplicationAutomation,
  ObservationSnapshot,
  PreparationExecutionContract,
  PreparationExecutionAuthorization,
  PreparationExecutionAttempt,
  PreparationExecutionEvidence,
  PreparationContinuationEligibility,
  PreparationExecutionStage,
  PreparationLocalExecutionStage,
  PreparationExecutionTerminalStatus,
  PreparationCompletion,
  ResumeUploadExecutionContract,
  ResumeUploadResult,
  ResumeUploadResultResponse,
  MaterialRetentionContract,
  MaterialRetentionObservation,
  UploadProviderVerificationRequest,
  UploadTriggerDiagnosticRequest,
  SubmissionExecutionContract,
  SubmissionResultResponse,
  TextRestorationExecutionContract,
  TextRestorationAuthorizationResponse,
  ObservedQuestionRecord,
  HumanApplicationAnswerCapture,
  CapturedApplicationAnswer,
  ProviderDiscoveryAuthority,
  FormObservation,
} from "../domain.js";
import type { FinalizationEvidence } from "../adapters/AtsAdapter.js";
import type { ObservationProgress, ObservationFailureEvidence } from "../ObservationFailure.js";
export class BackendRequestError extends Error {
  constructor(
    readonly status: number,
    message: string,
    readonly observationFailureReason: string | null = null,
    readonly code: string | null = null,
    readonly operation: string | null = null,
  ) {
    super(message);
  }
}

export class CareerOsClient {
  prepareBatchWriting(
    batchId: number,
    itemId: number,
    claimToken: string,
  ): ReturnType<CareerOsClient["getPreparationNextBoundary"]> {
    return this.call(`/api/application-batches/${batchId}/items/${itemId}/writing`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ claimToken }),
    });
  }
  prepareOwnedWork(
    applicationId: number,
  ): ReturnType<CareerOsClient["getPreparationNextBoundary"]> {
    return this.call(
      `/api/applications/${applicationId}/preparation/next-boundary/prepare-owned-work`,
      { method: "POST" },
    );
  }
  getIntakeSession(id: string): Promise<IntakeSession> {
    return this.call(`/api/jobs/url-intake/sessions/${id}`);
  }
  intakeWorker(
    id: string,
    token: string,
    action: string,
    body: unknown = {},
  ): Promise<IntakeSession> {
    return this.call(`/api/jobs/url-intake/sessions/${id}/worker/${action}`, {
      method: "POST",
      headers: { "Content-Type": "application/json", "X-CareerOS-Intake-Token": token },
      body: JSON.stringify(body),
    });
  }
  private readonly baseUrl: string;

  constructor(
    baseUrl: string,
    private readonly request: typeof fetch = fetch,
  ) {
    this.baseUrl = baseUrl.replace(/\/$/, "");
  }

  continueJobContext(app: number): ReturnType<CareerOsClient["getPreparationNextBoundary"]> {
    return this.call(`/api/applications/${app}/preparation/next-boundary/continue-context`, {
      method: "POST",
    });
  }
  getJobContextRecovery(app: number): Promise<{
    sessionId: number;
    snapshotId: number;
    snapshotFingerprint: string;
    postingUrl: string;
    title: string;
    company: string;
    missing: boolean;
  }> {
    return this.call(`/api/applications/${app}/preparation/next-boundary/job-context`);
  }
  saveJobContextRecovery(app: number, body: unknown) {
    return this.call(`/api/applications/${app}/preparation/next-boundary/job-context`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(body),
    });
  }
  async getObservationFailure(
    applicationId: number,
    sessionId: number,
  ): Promise<ObservationFailureEvidence | null> {
    const records = (await this.call(
      `/api/applications/${applicationId}/preparation/sessions/${sessionId}/observation-diagnostics`,
    )) as { kind: string; session_id: number; application_id: number; evidence_json: string }[];
    const primary = records.find(
      (record) =>
        record.kind === "PRIMARY" &&
        record.session_id === sessionId &&
        record.application_id === applicationId,
    );
    if (!primary) {
      return null;
    }
    const evidence = JSON.parse(primary.evidence_json) as ObservationFailureEvidence;
    if (typeof evidence.category !== "string" || evidence.providerMutated !== false) {
      throw new Error("Saved inspection evidence is unavailable");
    }
    return evidence;
  }
  observationWorkerRunning(applicationId: number, sessionId: number): Promise<boolean> {
    return this.call(
      `/api/applications/${applicationId}/preparation/sessions/${sessionId}/observation-worker`,
    );
  }
  launchObservationWorker(applicationId: number, sessionId: number) {
    return this.call(
      `/api/applications/${applicationId}/preparation/sessions/${sessionId}/observation-worker`,
      { method: "POST" },
    );
  }
  getActiveSupervisedBrowserSession(
    applicationId: number,
  ): Promise<SupervisedBrowserSession | null> {
    return this.call(`/api/applications/${applicationId}/supervised-browser-session`).then(
      (value) => value ?? null,
    );
  }
  retainObservationAssistance(
    applicationId: number,
    sessionId: number,
    kind: "SIGN_IN" | "VERIFICATION" | "POSSIBLE_VERIFICATION" | "PAGE" | "CONTROL",
    interruption?: "POPUP_NOT_OBSERVED",
  ): Promise<{ sessionId: string; taskId: number }> {
    return this.call(
      `/api/applications/${applicationId}/preparation/sessions/${sessionId}/inspection-assistance`,
      {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ kind, interruption }),
      },
    );
  }
  completeObservationAssistance(
    applicationId: number,
    sessionId: number,
    browserId: string,
  ): Promise<SupervisedBrowserSession> {
    return this.call(
      `/api/applications/${applicationId}/preparation/sessions/${sessionId}/inspection-assistance/${browserId}/complete`,
      { method: "POST" },
    );
  }
  getPreparation(applicationId: number): Promise<ApplicationPreparation> {
    return this.call(`/api/applications/${applicationId}/preparation`);
  }
  getPreparationNextBoundary(applicationId: number): Promise<{
    kind: string;
    owner: string;
    actionableUserWork?: boolean;
    batchPolicy: string;
    compactReason: "QUESTION" | "CAPTCHA" | "REVIEW" | "MANUAL";
    resultCode: string;
    safeReason: string;
  }> {
    return this.call(`/api/applications/${applicationId}/preparation/next-boundary`);
  }
  getProviderDiscoveryAuthority(
    applicationId: number,
    authorizationId: number,
  ): Promise<ProviderDiscoveryAuthority> {
    return this.call(
      `/api/applications/${applicationId}/provider-discovery-authorizations/${authorizationId}`,
    ) as Promise<ProviderDiscoveryAuthority>;
  }
  beginProviderDiscovery(
    applicationId: number,
    authorizationId: number,
  ): Promise<ProviderDiscoveryAuthority> {
    return this.call(
      `/api/applications/${applicationId}/provider-discovery-authorizations/${authorizationId}/begin`,
      { method: "POST" },
    ) as Promise<ProviderDiscoveryAuthority>;
  }
  failProviderDiscovery(
    applicationId: number,
    authorizationId: number,
    failureCode: string,
    structuralEvidenceJson: string | null = null,
    structuralMutationRetained = false,
  ): Promise<ProviderDiscoveryAuthority> {
    return this.call(
      `/api/applications/${applicationId}/provider-discovery-authorizations/${authorizationId}/fail`,
      {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ failureCode, structuralEvidenceJson, structuralMutationRetained }),
      },
    ) as Promise<ProviderDiscoveryAuthority>;
  }
  completeProviderDiscovery(
    applicationId: number,
    authorizationId: number,
    identity: FormIdentity,
    observation: FormObservation,
    evidence: {
      structuralEvidenceJson: string;
      structuralMutationRetained: boolean;
      revertedAndVerified: boolean;
      structuralInstantiationCount: number;
    },
  ) {
    return this.call(
      `/api/applications/${applicationId}/provider-discovery-authorizations/${authorizationId}/complete`,
      {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          observation: {
            identity,
            questions: observation.questions,
            materialRequirements: observation.materialRequirements,
            customContract: observation.customContract,
          },
          ...evidence,
          answerMutationCount: 0,
          materialInteractionCount: 0,
          submissionInteractionCount: 0,
        }),
      },
    ) as Promise<ProviderDiscoveryAuthority>;
  }

  getSnapshotQuestions(
    applicationId: number,
    snapshotId: number,
  ): Promise<ObservedQuestionRecord[]> {
    return this.call(
      `/api/applications/${applicationId}/preparation/observations/snapshots/${snapshotId}/questions`,
    ) as Promise<ObservedQuestionRecord[]>;
  }
  getLatestHumanApplicationAnswers(
    applicationId: number,
  ): Promise<HumanApplicationAnswerCapture | null> {
    return this.call(
      `/api/applications/${applicationId}/human-application-answers/latest`,
    ) as Promise<HumanApplicationAnswerCapture | null>;
  }
  captureHumanApplicationAnswers(
    applicationId: number,
    request: {
      preparationSessionId: number;
      snapshotId: number;
      preparationApprovalId: number;
      supervisedBrowserSessionId: string;
      provider: string;
      formExternalKey: string;
      capturedAt: string;
      values: CapturedApplicationAnswer[];
    },
  ): Promise<HumanApplicationAnswerCapture> {
    return this.call(`/api/applications/${applicationId}/human-application-answers`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(request),
    }) as Promise<HumanApplicationAnswerCapture>;
  }

  batchApprovedFields(
    batchId: number,
    itemId: number,
    claimToken: string,
  ): Promise<{ sessionId: number; preparationApprovalId: number; planHash: string } | null> {
    return this.call(`/api/application-batches/${batchId}/items/${itemId}/approved-fields`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ claimToken }),
    }) as Promise<{ sessionId: number; preparationApprovalId: number; planHash: string } | null>;
  }
  initializePreparation(applicationId: number): Promise<ApplicationPreparation> {
    return this.call(`/api/applications/${applicationId}/preparation/initialize`, {
      method: "POST",
    }) as Promise<ApplicationPreparation>;
  }

  getCurrentPreparationScope(
    applicationId: number,
  ): Promise<{ approvalId: number; currentPlanHash: string; status: string; integrity: string }> {
    return this.call(`/api/applications/${applicationId}/automation/preparation-approval`);
  }

  resumeWithApproval(
    applicationId: number,
    identity: {
      sessionId: number;
      preparationApprovalId: number;
      planHash: string;
    },
  ): Promise<PreparationExecutionContract> {
    return this.call(`/api/applications/${applicationId}/preparation/resume`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(identity),
    }) as Promise<PreparationExecutionContract>;
  }

  beginPreparationExecution(
    applicationId: number,
    contract: PreparationExecutionContract,
  ): Promise<PreparationExecutionAuthorization> {
    return this.call(
      `/api/applications/${applicationId}/preparation/execution-authorizations/${contract.executionAuthorizationId}/begin`,
      {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          sessionId: contract.sessionId,
          preparationApprovalId: contract.preparationApprovalId,
          planHash: contract.planHash,
        }),
      },
    ) as Promise<PreparationExecutionAuthorization>;
  }

  startPreparationExecutionAttempt(
    applicationId: number,
    contract: PreparationExecutionContract,
  ): Promise<PreparationExecutionAttempt> {
    return this.call(
      `/api/applications/${applicationId}/preparation/execution-authorizations/${contract.executionAuthorizationId}/attempts`,
      {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          sessionId: contract.sessionId,
          snapshotId: contract.snapshotId,
          preparationApprovalId: contract.preparationApprovalId,
          fieldPlanId: contract.approvedFieldPlanId,
          planHash: contract.planHash,
        }),
      },
    ) as Promise<PreparationExecutionAttempt>;
  }

  markPreparationProviderStarted(
    applicationId: number,
    authorizationId: number,
    attemptId: number,
  ): Promise<PreparationExecutionAttempt> {
    return this.call(
      `/api/applications/${applicationId}/preparation/execution-authorizations/${authorizationId}/attempts/${attemptId}/provider-start`,
      { method: "POST" },
    ) as Promise<PreparationExecutionAttempt>;
  }

  recordGuardedFieldProgress(
    applicationId: number,
    authorizationId: number,
    attemptId: number,
    event: {
      planItemId: number;
      phase: string;
      state: string;
      failureCategory: string | null;
      interactionBegan: boolean;
    },
  ) {
    return this.call(
      `/api/applications/${applicationId}/preparation/execution-authorizations/${authorizationId}/attempts/${attemptId}/field-progress`,
      {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(event),
      },
    );
  }
  markPreparationExecutionStage(
    applicationId: number,
    authorizationId: number,
    attemptId: number,
    stage: PreparationExecutionStage,
  ): Promise<PreparationExecutionAttempt> {
    return this.call(
      `/api/applications/${applicationId}/preparation/execution-authorizations/${authorizationId}/attempts/${attemptId}/stages/${stage}`,
      { method: "POST" },
    ) as Promise<PreparationExecutionAttempt>;
  }

  markPreparationLocalExecutionStage(
    applicationId: number,
    authorizationId: number,
    attemptId: number,
    stage: PreparationLocalExecutionStage,
  ): Promise<PreparationExecutionAttempt> {
    return this.call(
      `/api/applications/${applicationId}/preparation/execution-authorizations/${authorizationId}/attempts/${attemptId}/local-stages/${stage}`,
      { method: "POST" },
    ) as Promise<PreparationExecutionAttempt>;
  }

  finishPreparationExecutionAttempt(
    applicationId: number,
    authorizationId: number,
    attemptId: number,
    status: PreparationExecutionTerminalStatus,
    safeFailureClassification: string | null,
    failedStage: PreparationLocalExecutionStage | null = null,
    sanitizedErrorCode: string | null = null,
  ): Promise<PreparationExecutionAttempt> {
    return this.call(
      `/api/applications/${applicationId}/preparation/execution-authorizations/${authorizationId}/attempts/${attemptId}/terminal`,
      {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          status,
          safeFailureClassification,
          failedStage,
          sanitizedErrorCode,
        }),
      },
    ) as Promise<PreparationExecutionAttempt>;
  }

  getPreparationExecutionEvidence(
    applicationId: number,
    authorizationId: number,
  ): Promise<PreparationExecutionEvidence> {
    return this.call(
      `/api/applications/${applicationId}/preparation/execution-authorizations/${authorizationId}/evidence`,
    ) as Promise<PreparationExecutionEvidence>;
  }
  getPreparationContinuationEligibility(
    applicationId: number,
    authorizationId: number,
  ): Promise<PreparationContinuationEligibility> {
    return this.call(
      `/api/applications/${applicationId}/preparation/execution-authorizations/${authorizationId}/continuation-eligibility?operation=MATERIAL`,
    ) as Promise<PreparationContinuationEligibility>;
  }

  getLock(applicationId: number): Promise<ApplicationLock> {
    return this.call(`/api/applications/${applicationId}/lock`);
  }

  getAutomation(applicationId: number): Promise<ApplicationAutomation> {
    return this.call(`/api/applications/${applicationId}/automation`);
  }

  markOpening(applicationId: number, sessionId: number) {
    return this.action(applicationId, sessionId, "opening");
  }

  markCollectingQuestions(applicationId: number, sessionId: number) {
    return this.action(applicationId, sessionId, "collecting-questions");
  }
  recordObservationProgress(
    applicationId: number,
    sessionId: number,
    evidence: ObservationProgress,
  ) {
    return this.call(
      `/api/applications/${applicationId}/preparation/sessions/${sessionId}/observation-diagnostics/progress`,
      {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(evidence),
        signal: AbortSignal.timeout(5000),
      },
    );
  }
  recordObservationFailure(
    applicationId: number,
    sessionId: number,
    evidence: ObservationFailureEvidence,
  ) {
    return this.call(
      `/api/applications/${applicationId}/preparation/sessions/${sessionId}/observation-diagnostics/failure`,
      {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(evidence),
        signal: AbortSignal.timeout(5000),
      },
    );
  }

  recordObservations(
    applicationId: number,
    sessionId: number,
    identity: FormIdentity,
    questions: ObservedQuestion[],
    materialRequirements: ObservedMaterialRequirement[] = [],
    customContract?: import("../ObservationContract.js").CustomObservationMetadata,
    jobContext?: FormObservation["jobContext"],
  ): Promise<ObservationSnapshot> {
    return this.call(
      `/api/applications/${applicationId}/preparation/sessions/${sessionId}/observations`,
      {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          identity,
          questions,
          materialRequirements,
          customContract,
          jobContext,
        }),
      },
    ) as Promise<ObservationSnapshot>;
  }

  markFailed(
    applicationId: number,
    sessionId: number,
    safeUserMessage: string,
    retryable: boolean,
    failureCode: string | null = null,
  ) {
    return this.call(
      `/api/applications/${applicationId}/preparation/sessions/${sessionId}/failed`,
      {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ safeUserMessage, retryable, failureCode }),
      },
    );
  }

  createFieldPlan(applicationId: number, sessionId: number): Promise<ApprovedFieldPlan> {
    return this.call(
      `/api/applications/${applicationId}/preparation/sessions/${sessionId}/field-plan`,
      { method: "POST" },
    ) as Promise<ApprovedFieldPlan>;
  }

  recordFieldResults(applicationId: number, sessionId: number, results: FieldPreparationResult[]) {
    return this.call(
      `/api/applications/${applicationId}/preparation/sessions/${sessionId}/field-results`,
      {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ results }),
      },
    );
  }

  completeFieldPreparation(
    applicationId: number,
    contract: PreparationExecutionContract,
  ): Promise<PreparationCompletion> {
    return this.call(
      `/api/applications/${applicationId}/preparation/sessions/${contract.sessionId}/field-plan/${contract.approvedFieldPlanId}/completion`,
      {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          sessionId: contract.sessionId,
          preparationApprovalId: contract.preparationApprovalId,
          executionAuthorizationId: contract.executionAuthorizationId,
          approvedFieldPlanId: contract.approvedFieldPlanId,
          planHash: contract.planHash,
          expectedExecutableFieldCount: contract.expectedExecutableFieldCount,
          uploadAuthorized: contract.uploadAuthorized,
          submissionMode: contract.submissionMode,
        }),
      },
    ) as Promise<PreparationCompletion>;
  }

  getResumeUploadContract(
    applicationId: number,
    sessionId: number,
    authorizationId: number,
  ): Promise<ResumeUploadExecutionContract> {
    return this.call(
      `/api/applications/${applicationId}/manual-review/resume-upload-authorizations/${authorizationId}/execution-contract`,
      {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ sessionId }),
      },
    ) as Promise<ResumeUploadExecutionContract>;
  }
  authorizeTextRestoration(
    applicationId: number,
    request: {
      sessionId: number;
      preparationApprovalId: number;
      approvedFieldPlanId: number;
      acknowledged: true;
      recoveryDispatchId?: string;
    },
  ): Promise<TextRestorationAuthorizationResponse> {
    return this.call(
      `/api/applications/${applicationId}/manual-review/text-restoration-authorizations`,
      {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(request),
      },
    ) as Promise<TextRestorationAuthorizationResponse>;
  }
  getTextRestorationContract(
    applicationId: number,
    sessionId: number,
    authorizationId: number,
  ): Promise<TextRestorationExecutionContract> {
    return this.call(
      `/api/applications/${applicationId}/manual-review/text-restoration-authorizations/${authorizationId}/execution-contract`,
      {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ sessionId }),
      },
    ) as Promise<TextRestorationExecutionContract>;
  }
  beginTextRestoration(
    applicationId: number,
    sessionId: number,
    authorizationId: number,
  ): Promise<TextRestorationExecutionContract> {
    return this.call(
      `/api/applications/${applicationId}/manual-review/text-restoration-authorizations/${authorizationId}/interaction`,
      {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ sessionId }),
      },
    ) as Promise<TextRestorationExecutionContract>;
  }
  recordTextRestorationResults(
    applicationId: number,
    sessionId: number,
    authorizationId: number,
    results: {
      externalId: string;
      canonicalKey: string | null;
      outcome: string;
      safeReason: string | null;
    }[],
  ) {
    return this.call(
      `/api/applications/${applicationId}/manual-review/text-restoration-authorizations/${authorizationId}/results`,
      {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ sessionId, results }),
      },
    );
  }
  recordTextRestorationProgress(
    applicationId: number,
    sessionId: number,
    authorizationId: number,
    event: {
      externalId: string | null;
      controlType: string | null;
      externalOptionId: string | null;
      phase: string;
      state: string;
      operation: string;
      failureCategory: string | null;
      safeMessage: string | null;
      interactionBegan: boolean;
      controlChanged: boolean;
    },
  ) {
    return this.call(
      `/api/applications/${applicationId}/manual-review/text-restoration-authorizations/${authorizationId}/progress`,
      {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ sessionId, ...event }),
      },
    );
  }
  authorizeResumeUpload(
    applicationId: number,
    request: {
      sessionId: number;
      snapshotId: number;
      preparationApprovalId: number;
      executionAuthorizationId: number;
      approvedFieldPlanId: number;
      careerMaterialId: number;
      expectedPlanHash: string;
      acknowledged: true;
      recoveryDispatchId?: string;
      providerUploadOperationId?: string;
    },
  ) {
    return this.call(
      `/api/applications/${applicationId}/manual-review/resume-upload-authorizations`,
      {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(request),
      },
    ) as Promise<{ authorizationId: number; status: string; externalId: string }>;
  }
  claimProviderFormInspection(
    app: number,
    id: string,
    claimToken: string,
  ): Promise<import("../providerFormInspectionWorker.js").ProviderFormInspectionContract> {
    return this.call(`/api/applications/${app}/provider-form/inspections/${id}/claim`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ claimToken }),
    }) as Promise<import("../providerFormInspectionWorker.js").ProviderFormInspectionContract>;
  }
  retainProviderInspectionReview(
    app: number,
    id: string,
    claimToken: string,
  ): Promise<{ sessionId: string; taskId: number }> {
    return this.call(`/api/applications/${app}/provider-form/inspections/${id}/retained-review`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ claimToken }),
    }) as Promise<{ sessionId: string; taskId: number }>;
  }
  completeProviderFormInspection(
    app: number,
    id: string,
    result: import("../providerFormInspectionWorker.js").ProviderFormInspectionResult,
  ) {
    return this.call(`/api/applications/${app}/provider-form/inspections/${id}/result`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(result),
    });
  }
  declareProviderExecutionSafety(app: number, id: string, attemptId: number) {
    return this.call(`/api/applications/${app}/provider-form/operations/${id}/safety-declaration`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        attemptId,
        protocolVersion: "NON_APPLICATION_CHANGING_OBSERVATION_V1",
      }),
    });
  }
  recordProviderFormDiagnostic(
    app: number,
    id: string,
    attemptId: number,
    diagnostic: import("../FormCompatibilityDiagnostics.js").FormDiagnostic,
  ) {
    return this.call(`/api/applications/${app}/provider-form/operations/${id}/diagnostics`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ attemptId, diagnostics: [diagnostic] }),
    });
  }
  providerUploadOperation(
    applicationId: number,
    id: string,
    action: "claim" | "reconcile" | "failed" | "handoff",
    claimContext?: {
      executionAuthorizationId: number;
      approvedFieldPlanId: number;
      claimProtocol: string;
      workerPid?: number;
    },
  ): Promise<{ id: string; state: string; message: string }> {
    return this.call(
      `/api/applications/${applicationId}/needs-you/provider-upload/operations/${id}/${action}`,
      {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: claimContext ? JSON.stringify(claimContext) : undefined,
      },
    ) as Promise<{ id: string; state: string; message: string }>;
  }

  requireSupervisedController(applicationId: number, sessionId: string) {
    return this.call(`/api/supervised-browser-sessions/${sessionId}/controller/readiness`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ applicationId }),
    }) as Promise<{ taskId: number; accepted: boolean; present: boolean; launchClaimed: boolean }>;
  }
  getSupervisedController(applicationId: number, sessionId: string) {
    return this.call(
      `/api/supervised-browser-sessions/${sessionId}/controller?applicationId=${applicationId}`,
    ) as Promise<{
      taskId: number;
      accepted: boolean;
      present: boolean;
      launchClaimed: boolean;
    } | null>;
  }
  claimSupervisedControllerLaunch(applicationId: number, sessionId: string) {
    return this.call(`/api/supervised-browser-sessions/${sessionId}/controller/claim`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ applicationId }),
    });
  }
  createSupervisedBrowserSession(
    applicationId: number,
    preparationSessionId: number,
  ): Promise<SupervisedBrowserSession> {
    return this.call(`/api/applications/${applicationId}/supervised-browser-sessions`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ preparationSessionId }),
    }) as Promise<SupervisedBrowserSession>;
  }
  getSupervisedBrowserSession(sessionId: string): Promise<SupervisedBrowserSession> {
    return this.call(
      `/api/supervised-browser-sessions/${sessionId}`,
    ) as Promise<SupervisedBrowserSession>;
  }
  setSupervisedBrowserSessionState(
    sessionId: string,
    state: SupervisedBrowserSession["state"],
  ): Promise<SupervisedBrowserSession> {
    return this.call(`/api/supervised-browser-sessions/${sessionId}/state`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ state }),
    }) as Promise<SupervisedBrowserSession>;
  }
  heartbeatSupervisedBrowserSession(sessionId: string): Promise<SupervisedBrowserSession> {
    return this.call(`/api/supervised-browser-sessions/${sessionId}/heartbeat`, {
      method: "POST",
    }) as Promise<SupervisedBrowserSession>;
  }
  terminateSupervisedBrowserSession(
    sessionId: string,
    classification: string,
    message: string,
    state: "FAILED" | "CANCELLED" = "FAILED",
  ): Promise<SupervisedBrowserSession> {
    return this.call(`/api/supervised-browser-sessions/${sessionId}/terminal`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ state, classification, message }),
    }) as Promise<SupervisedBrowserSession>;
  }
  setSupervisedBrowserFinalizationState(
    sessionId: string,
    state: NonNullable<SupervisedBrowserSession["finalizationState"]>,
  ): Promise<SupervisedBrowserSession> {
    return this.call(`/api/supervised-browser-sessions/${sessionId}/finalization`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ state }),
    }) as Promise<SupervisedBrowserSession>;
  }
  recordSupervisedBrowserFinalizationEvidence(
    sessionId: string,
    provider: string,
    evidence: FinalizationEvidence,
  ) {
    return this.call(`/api/supervised-browser-sessions/${sessionId}/finalization-evidence`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        provider,
        ...evidence,
        invalidRequiredControlIds: evidence.invalidRequiredControls.map(
          (control) => control.externalId,
        ),
      }),
    });
  }
  acknowledgeSupervisedBrowserCommand(
    sessionId: string,
    commandVersion: number,
  ): Promise<SupervisedBrowserSession> {
    return this.call(`/api/supervised-browser-sessions/${sessionId}/acknowledge`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ commandVersion }),
    }) as Promise<SupervisedBrowserSession>;
  }
  acknowledgeRecoveryDispatch(dispatchId: string, workerId: string) {
    return this.call(`/api/human-intervention-recovery-dispatches/${dispatchId}/acknowledge`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ identity: workerId, workerProtocolVersion: "schema78-recovery-v2" }),
    });
  }
  heartbeatRecoveryDispatch(dispatchId: string, workerId: string) {
    return this.call(`/api/human-intervention-recovery-dispatches/${dispatchId}/heartbeat`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ identity: workerId }),
    });
  }
  beginRecoveryProviderInteraction(dispatchId: string, workerId: string) {
    return this.call(
      `/api/human-intervention-recovery-dispatches/${dispatchId}/provider-interaction`,
      {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ identity: workerId }),
      },
    );
  }
  markRecoveryWaitingForHuman(dispatchId: string, workerId: string) {
    return this.call(
      `/api/human-intervention-recovery-dispatches/${dispatchId}/waiting-for-human`,
      {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ identity: workerId }),
      },
    );
  }
  completeRecoveryDispatch(dispatchId: string, workerId: string) {
    return this.call(`/api/human-intervention-recovery-dispatches/${dispatchId}/complete`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ identity: workerId }),
    });
  }
  markRecoveryPhase(dispatchId: string, workerId: string, phase: string) {
    return this.call(
      `/api/human-intervention-recovery-dispatches/${dispatchId}/phase?identity=${encodeURIComponent(workerId)}`,
      {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ phase }),
      },
    );
  }
  bindRecoveryAuthority(
    dispatchId: string,
    restorationAuthorizationId?: number,
    materialAuthorizationId?: number,
  ) {
    return this.call(
      `/api/human-intervention-recovery-dispatches/${dispatchId}/authority-ownership`,
      {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ restorationAuthorizationId, materialAuthorizationId }),
      },
    );
  }
  bindRecoveryEvidence(
    dispatchId: string,
    resultId?: number,
    verificationId?: number,
    taskId?: number,
  ) {
    return this.call(
      `/api/human-intervention-recovery-dispatches/${dispatchId}/evidence-ownership`,
      {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ resultId, verificationId, taskId }),
      },
    );
  }
  queueHumanChallenge(
    applicationId: number,
    preparationSessionId: number,
    supervisedBrowserSessionId: string,
    recoveryDispatchId?: string,
    condition: "VERIFICATION" | "AUTHENTICATION" | "POSSIBLE_VERIFICATION" = "VERIFICATION",
  ) {
    const authentication = condition === "AUTHENTICATION";
    const uncertain = condition === "POSSIBLE_VERIFICATION";
    const explanation = authentication
      ? "Sign in in the controlled employer browser, then hand back to CareerOS."
      : uncertain
        ? "Check the possible employer verification step in the controlled browser, then hand back to CareerOS."
        : "Complete the provider CAPTCHA in the open supervised browser, then hand back to CareerOS";
    return this.call(`/api/applications/${applicationId}/human-interventions`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        category:
          authentication || uncertain ? "PROVIDER_MANUAL_ACTION" : "COMPLETE_HUMAN_CHALLENGE",
        explanation,
        externalControlId:
          condition === "VERIFICATION" ? null : `CAREEROS_BROWSER_ASSISTANCE:${condition}`,
        preparationSessionId,
        supervisedBrowserSessionId,
        boundaryKey:
          condition === "VERIFICATION" ? "HUMAN_CHALLENGE:CAPTCHA" : `HUMAN_CHALLENGE:${condition}`,
        recoveryDispatchId,
      }),
    }) as Promise<{ id: number }>;
  }
  queueRetainedBrowserFinalReview(
    applicationId: number,
    preparationSessionId: number,
    supervisedBrowserSessionId: string,
    recoveryDispatchId?: string,
    explanation?: string,
    externalControlId?: string,
  ) {
    return this.call(`/api/applications/${applicationId}/human-interventions`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        category: "FINAL_APPLICATION_REVIEW",
        explanation:
          explanation ??
          "Review the prepared application in the retained supervised browser. Nothing has been submitted. Return to CareerOS and choose Hand Back when review is complete.",
        externalControlId: externalControlId ?? null,
        preparationSessionId,
        supervisedBrowserSessionId,
        boundaryKey: "FINAL_REVIEW:RETAINED_BROWSER",
        recoveryDispatchId,
      }),
    }) as Promise<{ id: number }>;
  }
  createHumanProviderInputBoundary(
    applicationId: number,
    request: {
      preparationSessionId: number;
      snapshotId: number;
      preparationApprovalId: number;
      approvedFieldPlanId: number;
      supervisedBrowserSessionId: string;
      provider: string;
      formExternalKey: string;
      externalGroupId: string;
      reasonCode: string;
      sectionLabel: string;
    },
  ) {
    return this.call(`/api/applications/${applicationId}/human-provider-input`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(request),
    }) as Promise<{ boundaryId: number; taskId: number; state: string }>;
  }
  getApplicantLedContract(app: number, session: string) {
    return this.call(
      `/api/applications/${app}/human-finalization/applicant-entry/${session}`,
    ) as Promise<{
      applicationId: number;
      sessionId: string;
      preparationSessionId: number;
      snapshotId: number;
      preparationApprovalId: number;
      approvedFieldPlanId: number;
      normalizedFormUrl: string;
      formExternalKey: string;
      scopeHash: string;
      applicantOwned: boolean;
      automatedMutationAuthorized: boolean;
    }>;
  }
  getHumanFinalization(app: number) {
    return this.call(`/api/applications/${app}/human-finalization/latest`) as Promise<{
      boundaryId: number;
      state: string;
      finalSubmissionConsent: boolean;
    } | null>;
  }
  recordManualObservation(app: number, id: number, outcome: string, referenceHash: string | null) {
    return this.call(`/api/applications/${app}/human-finalization/${id}/observation`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ outcome, referenceHash }),
    });
  }
  createHumanFinalizationBoundary(
    applicationId: number,
    request: {
      preparationSessionId: number;
      snapshotId: number;
      preparationApprovalId: number;
      approvedFieldPlanId: number;
      supervisedBrowserSessionId: string;
      provider: string;
      formExternalKey: string;
      preparedAnswerCount: number;
      materialAttached: boolean;
      humanOwnedActions: string[];
    },
  ) {
    return this.call(`/api/applications/${applicationId}/human-finalization`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(request),
    }) as Promise<{ boundaryId: number; taskId: number; state: string }>;
  }
  recordHumanFinalizationBrowserLost(applicationId: number, boundaryId: number) {
    return this.call(
      `/api/applications/${applicationId}/human-finalization/${boundaryId}/browser-lost`,
      { method: "POST" },
    );
  }
  markHumanProviderInputReturnChannelReady(applicationId: number, boundaryId: number) {
    return this.call(
      `/api/applications/${applicationId}/human-provider-input/${boundaryId}/return-channel-ready`,
      { method: "POST" },
    );
  }
  recordBrowserAssistanceObservation(
    applicationId: number,
    taskId: number,
    sessionId: string,
    executionAuthorizationId: number,
    observation: import("../BrowserObservation.js").BrowserObservation,
  ) {
    return this.call(
      `/api/applications/${applicationId}/human-review/${taskId}/intervention/observed-browser`,
      {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ sessionId, executionAuthorizationId, observation }),
      },
    );
  }
  markHumanInterventionReturnChannelReady(applicationId: number, taskId: number) {
    return this.call(
      `/api/applications/${applicationId}/human-review/${taskId}/intervention/return-channel-ready`,
      { method: "POST" },
    );
  }
  completeHumanProviderInputBoundary(applicationId: number, boundaryId: number) {
    return this.call(
      `/api/applications/${applicationId}/human-provider-input/${boundaryId}/complete`,
      {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          validationOutcome: "HUMAN_COMPLETED_PROVIDER_OPAQUE",
          completionDisposition: null,
        }),
      },
    );
  }
  recordHumanProviderInputContinuation(
    applicationId: number,
    boundaryId: number,
    state: "SUCCEEDED" | "FAILED_BROWSER_RETAINED" | "FAILED_BROWSER_LOST",
    classification: string | null,
    nextBoundary: string | null,
  ) {
    return this.call(
      `/api/applications/${applicationId}/human-provider-input/${boundaryId}/continuation`,
      {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ state, classification, nextBoundary }),
      },
    );
  }
  reportHumanInterventionLifecycleLost(applicationId: number, taskId: number) {
    return this.call(
      `/api/applications/${applicationId}/human-review/${taskId}/intervention/lifecycle-lost`,
      { method: "POST" },
    );
  }
  queueProviderFinalizationReview(
    applicationId: number,
    preparationSessionId: number,
    explanation: string,
    externalControlId: string | null,
  ) {
    return this.call(`/api/applications/${applicationId}/human-review`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        batchId: null,
        category: "PROVIDER_MANUAL_ACTION",
        explanation,
        externalControlId,
        preparationSessionId,
      }),
    });
  }

  async getAuthorizedMaterial(
    applicationId: number,
    authorizationId: number,
    capability: string,
  ): Promise<Uint8Array> {
    const response = await this.request(
      `${this.baseUrl}/api/applications/${applicationId}/manual-review/resume-upload-authorizations/${authorizationId}/material`,
      {
        headers: { "X-CareerOS-Material-Capability": capability },
      },
    );
    if (!response.ok) {
      throw new Error(`CareerOS material request failed (${response.status})`);
    }
    return new Uint8Array(await response.arrayBuffer());
  }

  beginResumeUploadInteraction(applicationId: number, sessionId: number, authorizationId: number) {
    return this.call(
      `/api/applications/${applicationId}/manual-review/resume-upload-authorizations/${authorizationId}/interaction`,
      {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ sessionId }),
      },
    );
  }

  recordResumeUploadResult(
    applicationId: number,
    authorizationId: number,
    result: ResumeUploadResult,
    supervisedBrowserSessionId?: string,
  ): Promise<ResumeUploadResultResponse> {
    return this.call(
      `/api/applications/${applicationId}/manual-review/resume-upload-authorizations/${authorizationId}/result`,
      {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ ...result, supervisedBrowserSessionId }),
      },
    ) as Promise<ResumeUploadResultResponse>;
  }

  beginSubmissionInteraction(contract: SubmissionExecutionContract) {
    return this.call(
      `/api/applications/${contract.applicationId}/submission/authorizations/${contract.authorizationId}/begin`,
      {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ sessionId: contract.sessionId }),
      },
    );
  }

  batchExecuteApproved(batchId: number, itemId: number, claimToken: string) {
    return this.call(`/api/application-batches/${batchId}/items/${itemId}/execution`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ claimToken }),
    }) as Promise<{
      covered: boolean;
      operationId: string | null;
      state: string | null;
      blockers: string[];
    }>;
  }
  applicationExecutionCurrent(
    applicationId: number,
  ): Promise<{ id: string; state: string } | null> {
    return this.call(`/api/applications/${applicationId}/execution/operations`);
  }
  applicationExecutionRecoveryDocuments(
    applicationId: number,
    id: string,
  ): Promise<
    {
      materialId: number;
      externalId: string;
      filename: string;
      bytes: number;
      mime: string;
      sha256: string;
      resultId: number;
    }[]
  > {
    return this.call(
      `/api/applications/${applicationId}/execution/operations/${id}/recovery-documents`,
    );
  }
  applicationExecutionStage(applicationId: number, id: string, stage: string) {
    return this.call(`/api/applications/${applicationId}/execution/operations/${id}/stage`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ stage }),
    });
  }
  applicationExecutionAction(
    applicationId: number,
    id: string,
    action: "reconcile" | "stopped",
    request: unknown = {},
  ) {
    return this.call(`/api/applications/${applicationId}/execution/operations/${id}/${action}`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(request),
    });
  }
  applicationExecutionFinalContract(
    applicationId: number,
    id: string,
    request: {
      destinationUrl: string;
      formExternalKey: string;
      answers: { externalId: string; valueJson: string }[];
    },
  ): Promise<SubmissionExecutionContract> {
    return this.call(
      `/api/applications/${applicationId}/execution/operations/${id}/final-contract`,
      {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(request),
      },
    ) as Promise<SubmissionExecutionContract>;
  }

  getSubmissionContract(
    applicationId: number,
    authorizationId: number,
  ): Promise<SubmissionExecutionContract> {
    return this.call(
      `/api/applications/${applicationId}/submission/authorizations/${authorizationId}/execution-contract`,
      { method: "POST" },
    ) as Promise<SubmissionExecutionContract>;
  }

  recordSubmissionResult(
    contract: SubmissionExecutionContract,
    request: { status: string; interactionAttempted: boolean; safeMessage: string },
  ): Promise<SubmissionResultResponse> {
    return this.call(
      `/api/applications/${contract.applicationId}/submission/authorizations/${contract.authorizationId}/result`,
      {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(request),
      },
    ) as Promise<SubmissionResultResponse>;
  }

  recordSubmissionVerification(
    applicationId: number,
    resultId: number,
    request: {
      verificationKey: string;
      outcome: string;
      providerSubmissionReferenceHash: string | null;
      confirmationStatePresent: boolean;
      observedAt: string;
    },
  ) {
    return this.call(
      `/api/applications/${applicationId}/submission/results/${resultId}/verification`,
      {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(request),
      },
    );
  }

  async recordResumeUploadProviderVerification(
    applicationId: number,
    resultId: number,
    request: UploadProviderVerificationRequest,
  ) {
    const path = `/api/applications/${applicationId}/manual-review/resume-upload-results/${resultId}/provider-verification`;
    const init = {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(request),
    };
    try {
      return await this.call(path, init);
    } catch (first) {
      try {
        return await this.call(path, init);
      } catch {
        throw first;
      }
    }
  }

  async recordResumeUploadTriggerDiagnostic(
    applicationId: number,
    resultId: number,
    request: UploadTriggerDiagnosticRequest,
  ) {
    const path = `/api/applications/${applicationId}/manual-review/resume-upload-results/${resultId}/trigger-diagnostic`;
    const init = {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(request),
    };
    try {
      return await this.call(path, init);
    } catch (first) {
      try {
        return await this.call(path, init);
      } catch {
        throw first;
      }
    }
  }

  getMaterialRetentionContract(
    applicationId: number,
    resultId: number,
  ): Promise<MaterialRetentionContract> {
    return this.call(
      `/api/applications/${applicationId}/manual-review/material-upload-results/${resultId}/retention-contract`,
    ) as Promise<MaterialRetentionContract>;
  }

  async recordMaterialRetention(
    applicationId: number,
    resultId: number,
    request: {
      verificationKey: string;
      outcome: string;
      observedAt: string;
      evidence: MaterialRetentionObservation["evidence"];
    },
  ) {
    const path = `/api/applications/${applicationId}/manual-review/material-upload-results/${resultId}/retention-verifications`;
    const init = {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(request),
    };
    try {
      return await this.call(path, init);
    } catch (first) {
      try {
        return await this.call(path, init);
      } catch {
        throw first;
      }
    }
  }

  pause(
    applicationId: number,
    sessionId: number,
    checkpoint: {
      currentPage: string | null;
      currentQuestion: string | null;
      checkpoint: string;
      snapshotHash: string | null;
    },
  ) {
    return this.call(`/api/applications/${applicationId}/preparation/sessions/${sessionId}/pause`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(checkpoint),
    });
  }

  createReview(applicationId: number, sessionId: number, screenshots: ReviewScreenshotReference[]) {
    return this.call(
      `/api/applications/${applicationId}/preparation/sessions/${sessionId}/review`,
      {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ screenshots }),
      },
    );
  }

  private action(applicationId: number, sessionId: number, action: string) {
    return this.call(
      `/api/applications/${applicationId}/preparation/sessions/${sessionId}/${action}`,
      { method: "POST" },
    );
  }

  private async call(path: string, init?: RequestInit) {
    const response = await this.request(`${this.baseUrl}${path}`, init);
    if (!response.ok) {
      let message = `CareerOS backend request failed (${response.status})`;
      let reason: string | null = null,
        code: string | null = null;
      try {
        const body = (await response.json()) as {
          message?: string;
          observationFailureReason?: string;
          code?: string;
        };
        if (body.message) {
          message = body.message;
        }
        if (body.code === "JOB_ELIGIBILITY_CONFLICT") {
          code = body.code;
        }
        if (
          body.observationFailureReason &&
          [
            "DATABASE_DUPLICATE_ID",
            "DATABASE_CHECK_REJECTED",
            "DATABASE_MISSING_REQUIRED_COLUMN",
            "DATABASE_VALUE_TOO_LONG",
            "DATABASE_CONSTRAINT_REJECTED",
            "DATABASE_UNAVAILABLE",
            "BACKEND_VALIDATION_REJECTED",
            "UNEXPECTED_BACKEND_ERROR",
          ].includes(body.observationFailureReason)
        ) {
          reason = body.observationFailureReason;
        }
      } catch {
        /* Keep the safe status-only message. */
      }
      const operation = `${init?.method ?? "GET"} ${path.split("?")[0]}`;
      throw new BackendRequestError(response.status, message, reason, code, operation);
    }
    if (response.status === 204) {
      return undefined;
    }
    const body = await response.text();
    return body.trim() ? JSON.parse(body) : undefined;
  }
}

export interface SupervisedBrowserSession {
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
  command: "NONE" | "FOCUS" | "HAND_BACK" | "CANCEL";
  commandVersion: number;
  active: boolean;
  finalizationState:
    "READY" | "BLOCKED" | "DISABLED" | "MISSING" | "AMBIGUOUS" | "INDETERMINATE" | null;
  terminalClassification?: string | null;
  terminalMessage?: string | null;
  terminalObservedAt?: string | null;
}

export interface IntakeSession {
  sessionId: string;
  state: string;
  url: string;
  active: boolean;
  command: string;
  commandVersion: number;
  controllerPresent: boolean;
  launchClaimed: boolean;
  result?: { state: string; preview?: Record<string, string> };
}

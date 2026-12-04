import type { ApplicationPreparation, PreparationSession } from "./domain.js";
import { launchEmployerBrowser } from "./EmployerBrowserLaunch.js";
import {
  observeBrowser,
  inspectionLoginAction,
  inspectionChallengeOrigin,
} from "./BrowserObservation.js";
import { verifyJobPageIdentity } from "./JobPageIdentity.js";
import { ObservationContractError } from "./ObservationContract.js";
import { ObservationNavigationError } from "./ObservationFailure.js";
import { executeApprovedFields } from "./GuardedFieldExecution.js";
import {
  boundedFormFailure,
  formDiagnostic,
  FormCompatibilityError,
} from "./FormCompatibilityDiagnostics.js";
import {
  installReadOnlyRequestGuard,
  readOnlyRequestAllowed,
} from "./providerFormInspectionWorker.js";
import type { AtsAdapter } from "./adapters/AtsAdapter.js";
import { AshbyAdapter } from "./adapters/AshbyAdapter.js";
import { GenericHtmlAdapter, inspectionChallengeKind } from "./adapters/GenericHtmlAdapter.js";
import {
  classifyPreparationFailure,
  validateExecutionContract,
  sanitizedExecutionError,
  type ExecutionIdentity,
} from "./PreparationExecutionBoundary.js";
import type { PreparationLocalExecutionStage } from "./domain.js";
import { CorporateToolsAdapter } from "./adapters/CorporateToolsAdapter.js";
import { GreenhouseAdapter } from "./adapters/GreenhouseAdapter.js";
import { AtsAdapterRegistry } from "./adapters/AtsAdapterRegistry.js";
import { CareerOsClient, BackendRequestError } from "./backend/CareerOsClient.js";
import { chromium, type Browser, type BrowserContext } from "playwright";
import { createHash } from "node:crypto";
import {
  providerFailureCode,
  failureEvidence,
  failurePrefix,
  ObservationRunFailure,
  type ObservationProgress,
  type ObservationPhase,
} from "./ObservationFailure.js";
import { assertApprovedProviderSurface } from "./ApprovedFieldExecutionIdentity.js";

export interface WorkerDependencies {
  client: CareerOsClient;
  createAdapters?: () => AtsAdapter[];
  /** Injection-only compatibility for tests; production uses the lazy factory. */
  adapters?: AtsAdapter[];
  launchBrowser?: (options?: { headless: boolean }) => Promise<Browser>;
  reuseExistingPage?: boolean;
  /** Retain the existing execution page after verified fields, without upload authority. */
  onApprovedFieldsPrepared?: (
    page: import("playwright").Page,
    contract: import("./domain.js").PreparationExecutionContract,
  ) => Promise<void>;
}

export type { ExecutionIdentity } from "./PreparationExecutionBoundary.js";
export interface UploadExecutionIdentity {
  sessionId: number;
  authorizationId: number;
}
export interface RetentionVerificationIdentity {
  resultId: number;
}

/** Same browser/adapter observation path, no field plans, document fetches or execution authority. */
export async function reinspectPublicForm(
  url: string,
  deps: WorkerDependencies,
  automatic = false,
): Promise<
  import("./domain.js").FormObservation & { identity: import("./domain.js").FormIdentity }
> {
  if (
    !readOnlyRequestAllowed({ url: () => url, method: () => "GET", resourceType: () => "document" })
  ) {
    throw new Error("Public form destination is unsafe");
  }
  const registry = adapterRegistry(deps),
    adapter = registry.resolve(new URL(url));
  const declared = adapter.capabilities?.readOnlyObservation;
  const readOnly = declared?.inspectionSession?.(url) ?? declared;
  const publicDom = adapter.capabilities?.publicDomObservation;
  if (automatic && !readOnly && !publicDom) {
    throw new Error("Safe automatic observation is unavailable");
  }
  const observation = readOnly ?? publicDom ?? registry.capability(adapter, "observation");
  let browser: Browser | undefined, context: BrowserContext | undefined;
  try {
    browser = await (deps.launchBrowser ?? (() => chromium.launch()))();
    context = await browser.newContext({ serviceWorkers: "block" });
    if (readOnly) {
      await installReadOnlyRequestGuard(context, readOnly, url, () => {});
    } else {
      await context.route("**/*", async (route) => {
        const request = route.request();
        const main =
          request.isNavigationRequest() && request.frame() === request.frame().page().mainFrame();
        if (!readOnlyRequestAllowed(request) || (main && request.url() !== url)) {
          return route.abort("blockedbyclient");
        }
        return route.fallback();
      });
    }
    const page = await context.newPage();
    await page.goto(readOnly ? readOnly.navigationUrl(url) : url, {
      waitUntil: "domcontentloaded",
      timeout: 20000,
    });
    if (readOnly) {
      await readOnly.ensureApplicationView?.(page, 12000);
      await readOnly.awaitForm(page, [], undefined, 12000);
    } else if (!readOnly) {
      await (publicDom ?? registry.capability(adapter, "observation")).openApplicationForm(page);
    }
    const identity = await observation.inspectIdentity(page);
    if (
      !(readOnly
        ? readOnly.equivalentDestination(identity.normalizedFormUrl, url)
        : identity.normalizedFormUrl === url)
    ) {
      throw new Error("Employer form identity changed");
    }
    const result = await observation.collectObservation(page);
    await readOnly?.verifyInspectionRequests?.();
    if (result.questions.length > 200 || JSON.stringify(result).length > 262144) {
      throw new Error("Employer observation exceeds bound");
    }
    return { ...result, identity };
  } finally {
    await context?.close();
    await browser?.close();
  }
}

export async function runMaterialRetentionVerification(
  applicationId: number,
  dependencies: WorkerDependencies,
  identity: RetentionVerificationIdentity,
): Promise<string> {
  const contract = await dependencies.client.getMaterialRetentionContract(
    applicationId,
    identity.resultId,
  );
  validateRetentionContract(applicationId, identity, contract);
  const registry = adapterRegistry(dependencies),
    adapter = registry.resolve(new URL(contract.normalizedFormUrl));
  if (adapter.provider !== contract.provider) {
    throw new Error("Selected ATS adapter provider does not match retention contract");
  }
  const capability = registry.capability(adapter, "materialRetentionVerification");
  let browser: Browser | undefined, context: BrowserContext | undefined;
  try {
    browser = await (dependencies.launchBrowser ?? (() => chromium.launch()))();
    context = await browser.newContext({ serviceWorkers: "block" });
    await context.route("**/*", async (route) => {
      const request = route.request();
      if (request.isNavigationRequest() && request.frame() === request.frame().page().mainFrame()) {
        let allowed = false;
        try {
          allowed = adapter.canHandle(new URL(request.url()));
        } catch {
          /* Invalid navigation is denied. */
        }
        if (!allowed) {
          await route.abort("blockedbyclient");
          return;
        }
      }
      await route.continue();
    });
    const page = await context.newPage();
    await page.goto(contract.normalizedFormUrl, { waitUntil: "domcontentloaded" });
    if (!adapter.canHandle(new URL(page.url()))) {
      throw new Error("Retention form redirected outside the approved ATS");
    }
    await capability.openApplicationForm(page);
    const observation = await capability.inspectMaterialRetention(page, contract.externalId);
    const observedAt = new Date().toISOString();
    const verificationKey = createHash("sha256")
      .update(
        JSON.stringify({ applicationId, resultId: identity.resultId, observedAt, ...observation }),
      )
      .digest("hex");
    await dependencies.client.recordMaterialRetention(applicationId, identity.resultId, {
      verificationKey,
      observedAt,
      outcome: observation.outcome,
      evidence: observation.evidence,
    });
    return adapter.provider;
  } finally {
    await context?.close();
    await browser?.close();
  }
}

function validateRetentionContract(
  applicationId: number,
  identity: RetentionVerificationIdentity,
  c: import("./domain.js").MaterialRetentionContract,
) {
  if (
    c.applicationId !== applicationId ||
    c.resultId !== identity.resultId ||
    !c.provider?.trim() ||
    !c.externalId?.trim() ||
    c.expectedControlType !== "FILE" ||
    c.readOnly !== true ||
    c.materialFetchAuthorized !== false ||
    c.uploadAuthorized !== false ||
    c.textMutationAuthorized !== false ||
    c.contextualAnswerAuthorized !== false ||
    c.submissionAuthorized !== false
  ) {
    throw new Error("Material retention contract exceeds read-only authority");
  }
}

export async function runResumeUpload(
  applicationId: number,
  dependencies: WorkerDependencies,
  identity: UploadExecutionIdentity,
): Promise<string> {
  const contract = await dependencies.client.getResumeUploadContract(
    applicationId,
    identity.sessionId,
    identity.authorizationId,
  );
  validateUploadContract(applicationId, identity, contract);
  const registry = adapterRegistry(dependencies),
    adapter = registry.resolve(new URL(contract.normalizedFormUrl));
  if (adapter.provider !== contract.provider) {
    throw new Error("Selected ATS adapter provider does not match upload contract");
  }
  const upload = registry.capability(adapter, "singleFileUpload");
  let browser: Browser | undefined, context: BrowserContext | undefined;
  try {
    browser = await (dependencies.launchBrowser ?? (() => chromium.launch()))();
    context = await browser.newContext({ serviceWorkers: "block" });
    await context.route("**/*", async (route) => {
      const request = route.request();
      if (request.isNavigationRequest() && request.frame() === request.frame().page().mainFrame()) {
        let allowed = false;
        try {
          allowed = adapter.canHandle(new URL(request.url()));
        } catch {
          /* Invalid navigation is denied. */
        }
        if (!allowed) {
          await route.abort("blockedbyclient");
          return;
        }
      }
      await route.continue();
    });
    const page = await context.newPage();
    await page.goto(contract.normalizedFormUrl, { waitUntil: "domcontentloaded" });
    if (!adapter.canHandle(new URL(page.url()))) {
      throw new Error("Upload form redirected outside the approved ATS");
    }
    await upload.openApplicationForm(page);
    const state = await upload.inspectFileControl(page, contract.externalId);
    if (state !== "EMPTY") {
      const result = {
        status:
          state === "MISSING"
            ? "FAILED_MISSING"
            : state === "AMBIGUOUS"
              ? "FAILED_AMBIGUOUS"
              : state === "EXISTING_FILE_PRESENT"
                ? "FAILED_EXISTING_FILE"
                : "FAILED_PROVIDER",
        interactionAttempted: false,
        safeMessage: "The approved resume control was not safe for upload",
      } as const;
      await dependencies.client.recordResumeUploadResult(
        applicationId,
        identity.authorizationId,
        result,
      );
      return adapter.provider;
    }
    const bytes = await dependencies.client.getAuthorizedMaterial(
      applicationId,
      identity.authorizationId,
      contract.byteCapability,
    );
    if (bytes.byteLength !== contract.materialSize) {
      throw new Error("Authorized material byte count does not match contract");
    }
    await dependencies.client.beginResumeUploadInteraction(
      applicationId,
      identity.sessionId,
      identity.authorizationId,
    );
    const payload = {
      name: contract.materialFilename,
      mimeType: contract.materialMimeType,
      buffer: Buffer.from(bytes),
    };
    const attempt = await upload.prepareSingleFile(page, contract.externalId, payload);
    const result = attempt.result;
    const persisted = await dependencies.client.recordResumeUploadResult(
      applicationId,
      identity.authorizationId,
      result,
    );
    const verification = verificationRequest(persisted.resultId, attempt.diagnostic);
    await dependencies.client.recordResumeUploadProviderVerification(
      applicationId,
      persisted.resultId,
      verification,
    );
    if (attempt.diagnostic.triggerBoundary) {
      await dependencies.client.recordResumeUploadTriggerDiagnostic(
        applicationId,
        persisted.resultId,
        triggerDiagnosticRequest(persisted.resultId, attempt.diagnostic),
      );
    }
    return adapter.provider;
  } finally {
    await context?.close();
    await browser?.close();
  }
}

export function triggerDiagnosticRequest(
  resultId: number,
  diagnostic: import("./domain.js").ResumeUploadDiagnostic,
) {
  const boundary = diagnostic.triggerBoundary;
  if (!boundary) {
    throw new Error("Resume upload trigger diagnostics are missing");
  }
  const observedAt = new Date().toISOString();
  const samples = boundary.controlSamples.map((sample) => ({
    sequence: sample.sequence,
    phase: sample.point,
    exactCandidateCount: sample.candidateCount,
    originalConnected: sample.originalConnected,
    eventTargetIsOriginal: sample.eventTargetIsOriginal,
    currentExactIsOriginal: sample.currentExactIsOriginal,
    replacementDetected:
      sample.currentExactToken !== null && sample.currentExactToken !== sample.originalToken,
    ambiguityDetected: sample.candidateCount > 1,
  }));
  const events = boundary.timeline.map((event) => ({
    sequence: event.sequence,
    type: event.type,
    interactionPhase: event.interactionPhase,
  }));
  const mutationCandidates = boundary.mutationCandidates.map((item) => ({
    sequence: item.sequence,
    method: item.method,
    host: item.host,
    pathname: item.pathname,
    resourceType: item.resourceType,
    state: item.state,
    status: item.status,
    durationMs: Math.min(60000, item.durationMs),
    interactionPhase: item.phase,
  }));
  const evidence = {
    observedAt,
    controlTransition: boundary.controlTransition,
    samples,
    events,
    mutationCandidates,
  };
  const diagnosticKey = createHash("sha256")
    .update(JSON.stringify({ resultId, ...evidence }))
    .digest("hex");
  return { diagnosticKey, ...evidence };
}

export function verificationRequest(
  resultId: number,
  diagnostic: import("./domain.js").ResumeUploadDiagnostic,
) {
  const completed = diagnostic.network.filter((item) => item.state === "COMPLETED").length;
  const failed = diagnostic.network.filter((item) => item.state === "FAILED").length;
  const widget = {
    candidateCount: diagnostic.widget.candidateCount,
    attachmentPresent: diagnostic.widget.attachmentPresent,
    removeControlPresent: diagnostic.widget.removeControlPresent,
    replaceControlPresent: diagnostic.widget.replaceControlPresent,
    statusRolePresent: diagnostic.widget.statusRolePresent,
    progressPresent: diagnostic.widget.progressPresent,
    errorState: diagnostic.widget.errorState,
    successState: diagnostic.widget.successState,
    additionalActionPresent: diagnostic.widget.additionalActionPresent,
  };
  const evidence = {
    relevantRequestCount: completed + failed + diagnostic.pendingRequestCount,
    pendingRequestCount: diagnostic.pendingRequestCount,
    completedRequestCount: completed,
    failedRequestCount: failed,
    timedOut: diagnostic.timedOut,
    observationDurationMs: Math.min(60000, diagnostic.observationDurationMs),
    widget,
    uploadHandleCreated: diagnostic.uploadHandleCreated === true,
    uploadTargetPresent: diagnostic.uploadTargetPresent === true,
    directTransferAttempted: diagnostic.directTransferAttempted === true,
    directTransferSucceeded: diagnostic.directTransferSucceeded === true,
    directTransferFailed: diagnostic.directTransferFailed === true,
    directTransferDurationMs: Math.min(60000, diagnostic.directTransferDurationMs ?? 0),
    fileAssociationRecognized: diagnostic.fileAssociationRecognized === true,
    targetFieldCorrelated: diagnostic.targetFieldCorrelated === true,
    fileValueAttached: diagnostic.fileValueAttached === true,
    providerErrorsPresent: diagnostic.providerErrorsPresent === true,
  };
  const observedAt = new Date().toISOString();
  const verificationKey = createHash("sha256")
    .update(JSON.stringify({ resultId, outcome: diagnostic.outcome, observedAt, evidence }))
    .digest("hex");
  return {
    verificationKey,
    outcome: diagnostic.outcome,
    observedAt,
    evidence,
    fileObservation: diagnostic.observedFile,
  };
}

function validateUploadContract(
  applicationId: number,
  identity: UploadExecutionIdentity,
  contract: import("./domain.js").ResumeUploadExecutionContract,
): void {
  if (
    contract.applicationId !== applicationId ||
    contract.sessionId !== identity.sessionId ||
    contract.authorizationId !== identity.authorizationId
  ) {
    throw new Error("Resume upload execution contract identity does not match");
  }
  if (
    !contract.provider?.trim() ||
    !contract.externalId?.trim() ||
    contract.expectedControlType !== "FILE" ||
    !(["RESUME", "COVER_LETTER"] as const).includes(contract.materialType) ||
    contract.maximumUploadInteractions !== 1 ||
    contract.uploadAuthorized !== true ||
    contract.refillAuthorized !== false ||
    contract.contextualAnswerAuthorized !== false ||
    contract.submissionAuthorized !== false ||
    contract.submissionMode !== "PREPARE_ONLY" ||
    !/^[0-9a-f]{64}$/.test(contract.snapshotFingerprint) ||
    !/^[0-9a-f]{64}$/.test(contract.byteCapability) ||
    contract.materialSize <= 0
  ) {
    throw new Error("Resume upload execution contract exceeds its authority");
  }
}

/** Context-only observation preserves saved form evidence and never enters the execution path. */
export async function recoverJobContext(
  applicationId: number,
  sessionId: number,
  deps: WorkerDependencies,
) {
  const contract = await deps.client.getJobContextRecovery(applicationId);
  if (contract.sessionId !== sessionId) {
    throw new Error("Saved job-context session changed");
  }
  if (!contract.missing) {
    return;
  }
  const adapter = adapterRegistry(deps).resolve(new URL(contract.postingUrl));
  const observer = adapter.capabilities?.observation;
  if (!observer?.readJobContext) {
    throw new Error("Provider job-details reading is unsupported");
  }
  const browser = await (deps.launchBrowser ?? (() => chromium.launch()))();
  try {
    const context = await browser.newContext({ serviceWorkers: "block" });
    // Public posting read only: no POST, uploads, draft saves or submission requests.
    await context.route("**/*", async (route) => {
      const request = route.request();
      if (!["GET", "HEAD"].includes(request.method())) {
        return route.abort("blockedbyclient");
      }
      if (
        request.isNavigationRequest() &&
        request.frame() === request.frame().page().mainFrame() &&
        request.url() !== contract.postingUrl
      ) {
        return route.abort("blockedbyclient");
      }
      return route.continue();
    });
    const page = await context.newPage();
    await page.goto(contract.postingUrl, { waitUntil: "domcontentloaded", timeout: 20000 });
    if (page.url() !== contract.postingUrl) {
      throw new Error("Employer posting identity changed");
    }
    const posting = await observer.readJobContext(page);
    if (!posting) {
      throw new Error("Employer job description is unavailable or ambiguous");
    }
    await deps.client.saveJobContextRecovery(applicationId, {
      sessionId,
      snapshotId: contract.snapshotId,
      snapshotFingerprint: contract.snapshotFingerprint,
      posting,
    });
  } finally {
    await browser.close();
  }
}

/** Dispatch only after validating the current persisted preparation session. */
export async function runApplication(
  applicationId: number,
  dependencies: WorkerDependencies,
  executionIdentity?: ExecutionIdentity,
  observationSessionId?: number,
): Promise<string> {
  const preparation = await dependencies.client.getPreparation(applicationId);
  const session = preparation.session;
  if (!session) {
    throw new Error("Application does not have a preparation session");
  }
  if (
    observationSessionId !== undefined &&
    (session.id !== observationSessionId || session.state !== "INITIALIZED")
  ) {
    throw new Error("Observation-only session is inactive or mismatched");
  }
  if (session.state === "INITIALIZED") {
    return observePreparation(
      applicationId,
      dependencies,
      preparation,
      session,
      observationSessionId,
    );
  }
  if (session.state === "WAITING_FOR_USER" || session.state === "PREPARING_FIELDS") {
    return executeApprovedPreparation(applicationId, dependencies, session, executionIdentity);
  }
  throw new Error("Preparation must be explicitly resumed before worker execution");
}

/** Read-only discovery, retained assistance, identity checks and durable snapshot reporting. */
async function observePreparation(
  applicationId: number,
  dependencies: WorkerDependencies,
  preparation: ApplicationPreparation,
  session: PreparationSession,
  observationSessionId?: number,
): Promise<string> {
  await validateInspectionAuthority(dependencies.client, applicationId);
  const registry = adapterRegistry(dependencies);
  let adapter = registry.resolve(new URL(session.normalizedFormUrl));
  let observation =
    adapter.capabilities?.customValidationObservation ??
    registry.capability(adapter, "observation");
  await dependencies.client.markOpening(applicationId, session.id);
  let retainedAssistance: { sessionId: string; taskId: number } | undefined;
  let humanAssistanceActive = false;
  let employerVisible = false;
  let manualAuthentication: { url: string; page: import("playwright").Page } | null = null;
  let browser: Browser | undefined;
  let context: BrowserContext | undefined;
  const progress: ObservationProgress = {
    provider: adapter.provider,
    phase: "FORM_DISCOVERY",
    operation: "FORM_DISCOVERY",
    formDiscovered: false,
    collectionBegan: false,
    controlCount: null,
    normalizationBegan: false,
    persistenceBegan: false,
    persistenceCompleted: false,
    providerMutated: false,
    observedAt: new Date().toISOString(),
  };
  const checkpoint = async (phase: ObservationPhase, controlCount?: number) => {
    progress.phase = phase;
    progress.operation = phase;
    progress.observedAt = new Date().toISOString();
    if (controlCount !== undefined) {
      progress.controlCount = Math.min(2000, Math.max(0, controlCount));
    }
    if (phase === "CONTROL_COLLECTION") {
      progress.collectionBegan = true;
    }
    if (phase === "CONTROL_NORMALIZATION") {
      progress.normalizationBegan = true;
    }
    if (phase === "SNAPSHOT_PERSISTENCE") {
      progress.persistenceBegan = true;
    }
    if (process.env.CAREEROS_OBSERVATION_SESSION_ID) {
      console.info("CAREEROS_OBSERVATION_PROGRESS:" + JSON.stringify(progress));
    }
    await dependencies.client.recordObservationProgress?.(applicationId, session.id, {
      ...progress,
    });
  };
  try {
    await checkpoint("FORM_DISCOVERY");
    browser = await launchEmployerBrowser(dependencies);
    context = await browser.newContext({ serviceWorkers: "block" });
    let restrictedDestination = false;
    const inspectionRoute: Parameters<BrowserContext["route"]>[1] = async (route) => {
      const request = route.request();
      // A popup's first navigation can be routed before Playwright creates its frame.
      let frame: import("playwright").Frame | undefined;
      try {
        frame = request.frame();
      } catch {
        /* Unassociated requests gain no human mutation permission. */
      }
      const mainFrame = frame !== undefined && frame === frame.page().mainFrame();
      const humanAuthentication =
        humanAssistanceActive &&
        request.method() === "POST" &&
        mainFrame &&
        manualAuthentication?.page === frame!.page() &&
        manualAuthentication.url === request.url();
      let humanChallenge = false;
      if (humanAssistanceActive && frame && !mainFrame) {
        try {
          humanChallenge =
            inspectionChallengeOrigin(request.url()) !== null &&
            inspectionChallengeOrigin(request.url()) === inspectionChallengeOrigin(frame.url());
        } catch {
          /* Unknown challenge destinations remain blocked. */
        }
      }
      let hydration = false;
      if (!humanAuthentication && !humanChallenge && request.method() === "POST") {
        const evidence = adapter.capabilities?.readOnlyObservation?.classifyRequest?.(
          request,
          session.normalizedFormUrl,
        );
        hydration =
          evidence?.permitted === true &&
          evidence.classification === "VERIFIED_READ_ONLY_HYDRATION" &&
          evidence.hydration === "YES" &&
          evidence.origin === "PROVIDER" &&
          evidence.route === "GRAPHQL";
      }
      const writeRequest = !["GET", "HEAD", "OPTIONS"].includes(request.method());
      if (writeRequest && !humanAuthentication && !humanChallenge && !hydration) {
        await route.abort("blockedbyclient");
        return;
      }
      if (
        humanAssistanceActive &&
        !humanAuthentication &&
        ["document", "xhr", "fetch"].includes(request.resourceType()) &&
        /(?:^|[/_-])(upload|submit|save|draft)(?:[/_-]|$)/i.test(new URL(request.url()).pathname)
      ) {
        await route.abort("blockedbyclient");
        return;
      }
      if (request.isNavigationRequest() && (mainFrame || !frame)) {
        let allowed: boolean;
        try {
          allowed =
            humanAuthentication ||
            (adapter instanceof GenericHtmlAdapter
              ? request.method() === "GET" &&
                (adapter.permitsObservationNavigation(
                  request.url(),
                  request.redirectedFrom()?.url(),
                ) ||
                  (humanAssistanceActive &&
                    (await adapter.permitsApplicantNavigation(
                      request.url(),
                      frame && !frame.page().url().startsWith("about:") ? frame.page() : page,
                      preparation.jobIdentity ?? undefined,
                    ))))
              : adapter.canHandle(new URL(request.url())));
        } catch {
          allowed = false;
        }
        if (!allowed) {
          restrictedDestination = true;
          await route.abort("blockedbyclient");
          return;
        }
      }
      await route.fallback();
    };
    await context.route("**/*", inspectionRoute);
    let page = await context.newPage();
    await observation.beforeObservationNavigation?.(page);
    let navigationStatus: number | undefined;
    try {
      const response = await page.goto(session.normalizedFormUrl, {
        waitUntil: "domcontentloaded",
      });
      navigationStatus = response?.status();
      if (adapter instanceof GenericHtmlAdapter) {
        adapter.observeRedirects(response);
      }
    } catch (error) {
      if (error instanceof ObservationContractError) {
        throw error;
      }
      throw new ObservationNavigationError(
        restrictedDestination
          ? "DESTINATION_RESTRICTED"
          : !browser.isConnected() || page.isClosed()
            ? "BROWSER_DISCONNECTED"
            : error instanceof Error && error.name === "TimeoutError"
              ? "NAVIGATION_TIMEOUT"
              : "NAVIGATION_FAILED",
        error,
      );
    }
    if (
      !(adapter instanceof GenericHtmlAdapter
        ? adapter.permitsObservationNavigation(page.url())
        : adapter.canHandle(new URL(page.url())))
    ) {
      throw new ObservationNavigationError("DESTINATION_RESTRICTED", null);
    }
    let collected:
      | {
          identity: Awaited<ReturnType<typeof observation.inspectIdentity>>;
          observed: import("./domain.js").FormObservation;
        }
      | undefined;
    let collectionStarted = false;
    for (;;) {
      try {
        const browserObservation = await observeBrowser(page, { navigationStatus });
        progress.browserObservation = browserObservation;
        await dependencies.client.recordObservationProgress?.(applicationId, session.id, {
          ...progress,
        });
        if (browserObservation.condition === "VERIFICATION") {
          throw new ObservationContractError("APPLICATION_VERIFICATION_REQUIRED");
        }
        if (browserObservation.condition === "POSSIBLE_VERIFICATION") {
          throw new ObservationContractError("APPLICATION_VERIFICATION_UNCERTAIN");
        }
        if (browserObservation.condition === "AUTHENTICATION") {
          throw new ObservationContractError("APPLICATION_SIGN_IN_REQUIRED");
        }
        if (browserObservation.condition === "INVALID_DESTINATION") {
          throw new ObservationContractError("APPLICATION_DESTINATION_INVALID");
        }
        if (browserObservation.condition === "CLOSED") {
          throw new ObservationContractError("APPLICATION_LISTING_CLOSED");
        }
        if (browserObservation.condition === "DISCONNECTED") {
          throw new ObservationNavigationError("BROWSER_DISCONNECTED", null);
        }
        if (browserObservation.condition === "NAVIGATION_FAILED") {
          throw new ObservationNavigationError("NAVIGATION_FAILED", null);
        }
        if (adapter instanceof GenericHtmlAdapter) {
          page = await adapter.discoverApplicationForm(
            page,
            session.normalizedFormUrl,
            preparation.jobIdentity ?? undefined,
            false,
          );
          const destinationAdapter = registry.find(new URL(page.url()));
          if (destinationAdapter && destinationAdapter !== adapter) {
            adapter = destinationAdapter;
            observation =
              adapter.capabilities?.customValidationObservation ??
              registry.capability(adapter, "observation");
            progress.provider = adapter.provider;
            await observation.beforeObservationNavigation?.(page);
          }
        }
        await observation.openApplicationForm(page);
        progress.formDiscovered = true;
        await validateInspectionAuthority(dependencies.client, applicationId);
        const identity = await observation.inspectIdentity(page);
        if (!collectionStarted) {
          await dependencies.client.markCollectingQuestions(applicationId, session.id);
          collectionStarted = true;
        }
        await checkpoint(
          observation === adapter.capabilities?.customValidationObservation
            ? "SCHEMA_CAPTURE"
            : "CONTROL_COLLECTION",
        );
        const observed = await observation.collectObservation(page, checkpoint, {
          captureJobContext: preparation.jobContextRequired === true,
        });
        collected = { identity, observed };
        delete progress.inspection;
        break;
      } catch (error) {
        if (adapter instanceof GenericHtmlAdapter) {
          const current = adapter.currentInspectionPage();
          if (current && !current.isClosed()) {
            page = current;
          }
        }
        if (error instanceof ObservationContractError && error.inspection) {
          progress.inspection = error.inspection;
          progress.controlCount = error.inspection.controls.length + error.inspection.issues.length;
          await dependencies.client.recordObservationProgress?.(applicationId, session.id, {
            ...progress,
          });
        }
        const challenge = await inspectionChallengeKind(page);
        const signIn = challenge === "SIGN_IN",
          verification = challenge === "VERIFICATION" || challenge === "POSSIBLE_VERIFICATION";
        const recoverable =
          signIn ||
          verification ||
          (error instanceof ObservationContractError && !!error.inspection) ||
          (error instanceof ObservationContractError &&
            [
              "APPLICATION_FORM_NOT_FOUND",
              "APPLICATION_FORM_AMBIGUOUS",
              "APPLICATION_APPLY_ACTION_UNVERIFIED",
              "APPLICATION_NAVIGATION_LIMIT",
              "CUSTOM_VALIDATION_UNSUPPORTED",
            ].includes(error.code)) ||
          (error instanceof ObservationNavigationError && error.category === "NAVIGATION_TIMEOUT");
        if (
          observationSessionId === undefined ||
          !recoverable ||
          page.isClosed() ||
          !browser.isConnected() ||
          !(adapter instanceof GenericHtmlAdapter
            ? adapter.permitsObservationNavigation(page.url())
            : adapter.canHandle(new URL(page.url())))
        ) {
          throw error;
        }
        retainedAssistance = await dependencies.client.retainObservationAssistance(
          applicationId,
          session.id,
          error instanceof ObservationContractError && error.inspection
            ? "CONTROL"
            : signIn
              ? "SIGN_IN"
              : challenge === "POSSIBLE_VERIFICATION"
                ? "POSSIBLE_VERIFICATION"
                : verification
                  ? "VERIFICATION"
                  : "PAGE",
          error instanceof Error &&
            "navigationStage" in error &&
            error.navigationStage === "POPUP_NOT_OBSERVED"
            ? "POPUP_NOT_OBSERVED"
            : undefined,
        );
        const owned = await dependencies.client.getSupervisedBrowserSession(
          retainedAssistance.sessionId,
        );
        if (
          !owned.active ||
          owned.applicationId !== applicationId ||
          owned.preparationSessionId !== session.id
        ) {
          throw new ObservationContractError("APPLICATION_DESTINATION_IDENTITY_UNVERIFIED");
        }
        if (!employerVisible) {
          if (!dependencies.launchBrowser || dependencies.launchBrowser.length > 0) {
            const destination = page.url(),
              storageState = await context.storageState();
            const visible = await launchEmployerBrowser(dependencies, {
              applicationId,
              sessionId: retainedAssistance.sessionId,
            });
            await context.close();
            await browser.close();
            browser = visible;
            context = await browser.newContext({ serviceWorkers: "block", storageState });
            await context.route("**/*", inspectionRoute);
            page = await context.newPage();
            await page.goto(destination, { waitUntil: "domcontentloaded" });
          } else {
            // Fixture-owned browsers obey the same gate before they are presented.
            const { awaitSupervisedController } = await import("./continuousSessionWorker.js");
            await awaitSupervisedController(
              dependencies,
              applicationId,
              retainedAssistance.sessionId,
              true,
            );
          }
          employerVisible = true;
        }
        await dependencies.client.setSupervisedBrowserSessionState(
          retainedAssistance.sessionId,
          "WAITING_FOR_HUMAN",
        );
        humanAssistanceActive = true;
        const refreshLogin = async () => {
          const observed = page,
            url = observed.url();
          const action = await inspectionLoginAction(observed).catch(() => null);
          if (humanAssistanceActive && page === observed && page.url() === url) {
            manualAuthentication = action ? { url: action, page: observed } : null;
          }
        };
        const loginPages = new Set<import("playwright").Page>();
        const watchLogin = (surface: import("playwright").Page) => {
          loginPages.add(surface);
          surface.on("domcontentloaded", refreshLogin);
        };
        watchLogin(page);
        await refreshLogin();
        const popupWaits: Promise<void>[] = [];
        const assistanceParent = page;
        let assistancePopups = 0;
        const onAssistancePage = (surface: import("playwright").Page) => {
          assistancePopups++;
          if (assistancePopups > 1) {
            page = assistanceParent;
          }
          const parent = assistanceParent;
          popupWaits.push(
            (async () => {
              await surface.waitForLoadState("domcontentloaded", { timeout: 5000 });
              if (
                assistancePopups !== 1 ||
                (await surface.opener()) !== parent ||
                page !== parent
              ) {
                throw new ObservationContractError("APPLICATION_FORM_AMBIGUOUS");
              }
              if (
                !(adapter instanceof GenericHtmlAdapter
                  ? adapter.permitsObservationNavigation(surface.url())
                  : adapter.canHandle(new URL(surface.url())))
              ) {
                throw new ObservationContractError("APPLICATION_DESTINATION_IDENTITY_UNVERIFIED");
              }
              page = surface;
              watchLogin(page);
              await refreshLogin();
            })().catch(() => {
              /* An unverified popup cannot replace the retained parent page. */
            }),
          );
        };
        context.on("page", onAssistancePage);
        try {
          const { waitForCareerOsCommand } = await import("./continuousSessionWorker.js");
          const command = await waitForCareerOsCommand(
            dependencies,
            retainedAssistance.sessionId,
            () => page,
            { maximumWaitMs: 30 * 60_000 },
          );
          if (command !== "CONTINUE") {
            await dependencies.client.setSupervisedBrowserSessionState(
              retainedAssistance.sessionId,
              "CANCELLED",
            );
            throw new Error("Inspection assistance was cancelled", { cause: error });
          }
        } finally {
          for (const surface of loginPages) {
            surface.off("domcontentloaded", refreshLogin);
          }
          manualAuthentication = null;
          context.off("page", onAssistancePage);
          await Promise.all(popupWaits);
          humanAssistanceActive = false;
        }
        if (!(await inspectionChallengeKind(page)) && preparation.jobIdentity) {
          if (adapter instanceof GenericHtmlAdapter) {
            await adapter.verifyAssistedPage(page, preparation.jobIdentity);
          } else {
            await verifyJobPageIdentity(page, preparation.jobIdentity, null);
          }
        }
        await validateInspectionAuthority(dependencies.client, applicationId);
        const current = await dependencies.client.getPreparation(applicationId);
        if (
          current.session?.id !== session.id ||
          JSON.stringify(current.jobIdentity) !== JSON.stringify(preparation.jobIdentity)
        ) {
          throw new ObservationContractError("APPLICATION_DESTINATION_IDENTITY_UNVERIFIED");
        }
      }
    }
    if (!collected) {
      throw new ObservationContractError("APPLICATION_FORM_NOT_FOUND");
    }
    const { identity, observed } = collected;
    progress.controlCount = observed.questions.length + observed.materialRequirements.length;
    await checkpoint("CONTRACT_VALIDATION");
    await checkpoint("SNAPSHOT_PERSISTENCE");
    await dependencies.client.recordObservations(
      applicationId,
      session.id,
      identity,
      observed.questions,
      observed.materialRequirements,
      observed.customContract,
      observed.jobContext,
    );
    progress.persistenceCompleted = true;
    if (retainedAssistance) {
      await dependencies.client.completeObservationAssistance(
        applicationId,
        session.id,
        retainedAssistance.sessionId,
      );
    }
  } catch (error) {
    if (retainedAssistance) {
      try {
        await dependencies.client.terminateSupervisedBrowserSession(
          retainedAssistance.sessionId,
          "INSPECTION_ASSISTANCE_STOPPED",
          "Inspection assistance ended before a verified observation was saved",
        );
      } catch {
        /* Owned process exit and restart cleanup also retire unavailable inspection sessions. */
      }
    }
    const evidence = failureEvidence(error, progress);
    // The owning process receives Error A before any potentially unavailable HTTP reporting boundary.
    if (process.env.CAREEROS_OBSERVATION_SESSION_ID) {
      console.error(failurePrefix + JSON.stringify(evidence));
    }
    let reportingError: unknown;
    try {
      if (dependencies.client.recordObservationFailure) {
        await dependencies.client.recordObservationFailure(applicationId, session.id, evidence);
      } else {
        await dependencies.client.markFailed(
          applicationId,
          session.id,
          progress.phase === "SNAPSHOT_PERSISTENCE"
            ? "Application form observation could not be saved."
            : safeInspectionFailureMessage(error),
          true,
          progress.phase === "SNAPSHOT_PERSISTENCE" ? null : providerFailureCode(error),
        );
      }
    } catch (secondary) {
      reportingError = secondary;
      evidence.reportingFailed = true;
      evidence.reportingHttpStatus =
        secondary instanceof BackendRequestError ? secondary.status : null;
    }
    throw new ObservationRunFailure(evidence, error, reportingError);
  } finally {
    // Cleanup must not replace the primary observation failure or initiate another provider interaction.
    try {
      await context?.close();
    } catch {
      /* Primary failure remains authoritative. */
    }
    try {
      await browser?.close();
    } catch {
      /* Still attempt both owned-resource cleanup operations. */
    }
  }
  return adapter.provider;
}

/** Consume the existing approved authority before browser creation, then journal verified results. */
async function executeApprovedPreparation(
  applicationId: number,
  dependencies: WorkerDependencies,
  session: PreparationSession,
  executionIdentity?: ExecutionIdentity,
): Promise<string> {
  if (!executionIdentity) {
    throw new Error("Preparation execution requires session, approval, and plan hash identity");
  }
  if (executionIdentity.sessionId !== session.id) {
    throw new Error("Preparation execution session identity does not match");
  }
  const contract = await dependencies.client.resumeWithApproval(applicationId, executionIdentity);
  try {
    validateExecutionContract(applicationId, executionIdentity, contract);
  } catch (error) {
    await dependencies.client.markFailed(
      applicationId,
      executionIdentity.sessionId,
      "Approved execution contract failed worker safety validation",
      false,
    );
    throw error;
  }
  const begun = await dependencies.client.beginPreparationExecution(applicationId, contract);
  if (
    begun.status !== "CONSUMED" ||
    begun.executable ||
    begun.uploadAuthorized !== false ||
    begun.contextualAnswerAuthorized !== false ||
    begun.submissionAuthorized !== false ||
    begun.submissionMode !== "PREPARE_ONLY"
  ) {
    throw new Error("Preparation execution did not cross the approved single-use begin boundary");
  }
  const attempt = await dependencies.client.startPreparationExecutionAttempt(
    applicationId,
    contract,
  );
  let adapter: AtsAdapter | undefined;
  let browser: Browser | undefined;
  let context: BrowserContext | undefined;
  let results: import("./domain.js").FieldPreparationResult[] | undefined;
  let browserStarted = false,
    providerContactStarted = false,
    providerMutationStarted = false,
    fieldInteractionStarted = false;
  let contactEvidence: Promise<void> | undefined;
  let currentStage: PreparationLocalExecutionStage = "AUTHORIZATION_VALIDATION";
  const enter = async (stage: PreparationLocalExecutionStage) => {
    currentStage = stage;
    await dependencies.client.markPreparationLocalExecutionStage(
      applicationId,
      contract.executionAuthorizationId,
      attempt.attemptId,
      stage,
    );
  };
  try {
    await enter("AUTHORIZATION_VALIDATION");
    await enter("EXECUTION_CONTRACT_VALIDATION");
    await enter("ADAPTER_RESOLUTION");
    const registry = adapterRegistry(dependencies);
    adapter = registry.resolve(new URL(contract.normalizedFormUrl));
    await enter("CAPABILITY_RESOLUTION");
    const fieldPreparation = registry.capability(adapter, "fieldPreparation");
    if (
      contract.fields.some((f) => f.selectionBinding || f.externalId.startsWith("survey:")) &&
      (!executionIdentity.applicationExecutionId ||
        adapter.capabilities?.guardedSelections?.verification !== "VERIFIED")
    ) {
      throw new Error(
        "Verified selection capability and full applicant authorization required before browser launch",
      );
    }
    const baseReadOnly = executionIdentity.uploadOperationId
      ? adapter.capabilities?.readOnlyObservation
      : undefined;
    const readOnly = baseReadOnly?.inspectionSession?.(contract.normalizedFormUrl) ?? baseReadOnly;
    if (readOnly) {
      await dependencies.client.declareProviderExecutionSafety(
        applicationId,
        executionIdentity.uploadOperationId!,
        attempt.attemptId,
      );
    }
    await enter("BROWSER_LAUNCH");
    browser = await launchEmployerBrowser(dependencies);
    await dependencies.client.markPreparationExecutionStage(
      applicationId,
      contract.executionAuthorizationId,
      attempt.attemptId,
      "BROWSER_STARTED",
    );
    browserStarted = true;
    await enter("BROWSER_CONTEXT_CREATION");
    context = await browser.newContext({ serviceWorkers: "block" });
    await enter("NAVIGATION_SETUP");
    let readOnlyBlocked = false;
    const contact = async () => {
      if (!contactEvidence) {
        contactEvidence = (async () => {
          await enter("PROVIDER_CONTACT");
          await dependencies.client.markPreparationExecutionStage(
            applicationId,
            contract.executionAuthorizationId,
            attempt.attemptId,
            "PROVIDER_CONTACT_STARTED",
          );
          providerContactStarted = true;
        })();
      }
      await contactEvidence;
    };
    if (readOnly) {
      await installReadOnlyRequestGuard(
        context,
        readOnly,
        contract.normalizedFormUrl,
        (navigation, provider, evidence) => {
          readOnlyBlocked ||= navigation || (provider && evidence?.hydration !== "NO");
        },
        contact,
        () => providerMutationStarted,
      );
    } else {
      await context.route("**/*", async (route) => {
        const request = route.request();
        if (
          request.isNavigationRequest() &&
          request.frame() === request.frame().page().mainFrame()
        ) {
          let allowed: boolean;
          try {
            allowed = adapter!.canHandle(new URL(request.url()));
          } catch {
            allowed = false;
          }
          if (!allowed) {
            await route.abort("blockedbyclient");
            return;
          }
          if (!contactEvidence) {
            contactEvidence = (async () => {
              await enter("PROVIDER_CONTACT");
              await dependencies.client.markPreparationExecutionStage(
                applicationId,
                contract.executionAuthorizationId,
                attempt.attemptId,
                "PROVIDER_CONTACT_STARTED",
              );
              providerContactStarted = true;
            })();
          }
          await contactEvidence;
        }
        await route.fallback();
      });
    }
    await enter("PAGE_CREATION");
    const page = await context.newPage();
    let assistanceSession: string | undefined;
    let assistanceTask: number | undefined;
    let humanAssistanceActive = false;
    let authenticationAction: string | null = null;
    await context.route("**/*", async (route) => {
      const request = route.request();
      const vendor = inspectionChallengeOrigin(request.url());
      let frameOrigin: string | null = null;
      try {
        frameOrigin = inspectionChallengeOrigin(request.frame().url());
      } catch {
        /* Unowned requests stay guarded. */
      }
      if (humanAssistanceActive && vendor && vendor === frameOrigin) {
        return route.continue();
      }
      if (
        humanAssistanceActive &&
        authenticationAction === request.url() &&
        request.method() === "POST" &&
        request.isNavigationRequest() &&
        request.frame() === page.mainFrame()
      ) {
        return route.continue();
      }
      return route.fallback();
    });
    const awaitFieldAssistance = async (): Promise<void> => {
      let observed = await observeBrowser(page);
      let assisted = false;
      while (
        ["VERIFICATION", "POSSIBLE_VERIFICATION", "AUTHENTICATION"].includes(observed.condition)
      ) {
        if (!assistanceSession) {
          const existing =
            await dependencies.client.getActiveSupervisedBrowserSession(applicationId);
          if (
            existing &&
            (existing.applicationId !== applicationId ||
              existing.preparationSessionId !== contract.sessionId)
          ) {
            throw new Error("Another browser owns this application");
          }
          assistanceSession =
            existing?.sessionId ??
            (
              await dependencies.client.createSupervisedBrowserSession(
                applicationId,
                contract.sessionId,
              )
            ).sessionId;
        }
        const condition = observed.condition as
          "VERIFICATION" | "POSSIBLE_VERIFICATION" | "AUTHENTICATION";
        if (!assistanceTask) {
          assistanceTask = (
            await dependencies.client.queueHumanChallenge(
              applicationId,
              contract.sessionId,
              assistanceSession,
              undefined,
              condition,
            )
          ).id;
        }
        if (assisted) {
          await dependencies.client.recordBrowserAssistanceObservation(
            applicationId,
            assistanceTask,
            assistanceSession,
            contract.executionAuthorizationId,
            observed,
          );
        }
        await dependencies.client.setSupervisedBrowserSessionState(
          assistanceSession,
          "WAITING_FOR_HUMAN",
        );
        await dependencies.client.markHumanInterventionReturnChannelReady(
          applicationId,
          assistanceTask,
        );
        const { waitForCareerOsCommand } = await import("./continuousSessionWorker.js");
        humanAssistanceActive = true;
        authenticationAction =
          condition === "AUTHENTICATION" ? await inspectionLoginAction(page) : null;
        try {
          if (
            (await waitForCareerOsCommand(dependencies, assistanceSession, () => page)) !==
            "CONTINUE"
          ) {
            throw new Error("Browser assistance was cancelled");
          }
        } finally {
          humanAssistanceActive = false;
          authenticationAction = null;
        }
        observed = await observeBrowser(page);
        assisted = true;
      }
      if (observed.condition === "DISCONNECTED" || observed.condition === "INSPECTION_FAILED") {
        throw new Error("Browser observation is unavailable");
      }
      if (assisted) {
        await validateInspectionAuthority(dependencies.client, applicationId);
        const current = await dependencies.client.getCurrentPreparationScope(applicationId);
        if (
          Date.parse(contract.expiresAt) <= Date.now() ||
          current.approvalId !== contract.preparationApprovalId ||
          current.currentPlanHash !== contract.planHash ||
          current.integrity !== "MATCHING" ||
          !["CURRENT", "EXECUTED"].includes(current.status)
        ) {
          throw new Error("Preparation authorization expired or changed during browser assistance");
        }
        const observation = registry.capability(adapter!, "observation");
        const identity = await observation.inspectIdentity(page);
        if (!(
          readOnly?.equivalentDestination(identity.normalizedFormUrl, contract.normalizedFormUrl) ??
          identity.normalizedFormUrl === contract.normalizedFormUrl
        )) {
          throw new Error("Employer destination changed during browser assistance");
        }
        await dependencies.client.recordBrowserAssistanceObservation(
          applicationId,
          assistanceTask!,
          assistanceSession!,
          contract.executionAuthorizationId,
          observed,
        );
        assistanceTask = undefined;
        await dependencies.client.setSupervisedBrowserSessionState(assistanceSession!, "ACTIVE");
      }
    };
    await enter("NAVIGATION_REQUEST");
    await page.goto(
      readOnly ? readOnly.navigationUrl(contract.normalizedFormUrl) : contract.normalizedFormUrl,
      { waitUntil: "domcontentloaded" },
    );
    if (!adapter.canHandle(new URL(page.url()))) {
      throw new Error("Application form redirected outside the approved ATS");
    }
    await awaitFieldAssistance();
    if (readOnly) {
      const environment = await readOnly.inspectEnvironment(page);
      if (environment !== "AVAILABLE") {
        throw new FormCompatibilityError(formDiagnostic(environment));
      }
      await readOnly.ensureApplicationView?.(page);
      await readOnly.awaitForm(page);
      await readOnly.verifyInspectionRequests?.();
    } else {
      await fieldPreparation.openApplicationForm(page);
    }
    if (!adapter.canHandle(new URL(page.url()))) {
      throw new Error("Application form redirected outside the approved ATS");
    }
    await awaitFieldAssistance();
    await enter("FIELD_EXECUTION");
    if (executionIdentity.uploadOperationId || executionIdentity.fieldsOnly) {
      const approved = await dependencies.client.getSnapshotQuestions(
        applicationId,
        contract.snapshotId,
      );
      const observation = readOnly ?? registry.capability(adapter, "observation");
      const currentIdentity = await observation.inspectIdentity(page);
      if (
        !(readOnly
          ? readOnly.equivalentDestination(
              currentIdentity.normalizedFormUrl,
              contract.normalizedFormUrl,
            )
          : currentIdentity.normalizedFormUrl === contract.normalizedFormUrl)
      ) {
        throw new FormCompatibilityError(formDiagnostic("FORM_DESTINATION_CHANGED"));
      }
      if (readOnlyBlocked) {
        throw new FormCompatibilityError(formDiagnostic("INSPECTION_REQUEST_BLOCKED"));
      }
      const observed = await observation.collectObservation(page);
      const diagnostics = assertApprovedProviderSurface(
        observed,
        approved,
        contract.materials.filter(
          (material) =>
            material.required ||
            (executionIdentity.applicationExecutionId && material.materialId !== null),
        ),
        contract.fields.map((field) => field.externalId),
      );
      if (executionIdentity.uploadOperationId) {
        for (const diagnostic of diagnostics) {
          await dependencies.client.recordProviderFormDiagnostic(
            applicationId,
            executionIdentity.uploadOperationId,
            attempt.attemptId,
            diagnostic,
          );
        }
      }
    }
    await dependencies.client.markPreparationExecutionStage(
      applicationId,
      contract.executionAuthorizationId,
      attempt.attemptId,
      "FIELD_INTERACTION_STARTED",
    );
    fieldInteractionStarted = true;
    await dependencies.client.markPreparationExecutionStage(
      applicationId,
      contract.executionAuthorizationId,
      attempt.attemptId,
      "PROVIDER_MUTATION_STARTED",
    );
    providerMutationStarted = true;
    const selectionFields = contract.fields.filter(
      (f) => f.selectionBinding || f.externalId.startsWith("survey:"),
    );
    results = await executeApprovedFields(
      page,
      adapter,
      contract.fields,
      selectionFields.length
        ? await dependencies.client.getSnapshotQuestions(applicationId, contract.snapshotId)
        : [],
      selectionFields.length
        ? {
            applicationExecutionId: executionIdentity.applicationExecutionId ?? "",
            approvalId: contract.preparationApprovalId,
            approvalVersion: contract.approvalVersion,
            formFingerprint: contract.snapshotFingerprint,
            answerVersions: new Map(
              selectionFields.map((f) => [f.externalId, f.selectionBinding?.answerVersion ?? ""]),
            ),
            expiresAt: contract.expiresAt,
            explicitlyAuthorized: !!executionIdentity.applicationExecutionId,
            historicalBlocker: false,
            // Initial preparation precedes the continuous session's FORM_INSPECTED boundary.
            requireCurrent: async () => {
              if (!executionIdentity.applicationExecutionId) {
                throw new Error("Full applicant authorization required");
              }
              await dependencies.client.applicationExecutionStage(
                applicationId,
                executionIdentity.applicationExecutionId,
                "PREPARING",
              );
              const observation = registry.capability(adapter!, "observation");
              const identity = await observation.inspectIdentity(page);
              if (
                !(readOnly
                  ? readOnly.equivalentDestination(
                      identity.normalizedFormUrl,
                      contract.normalizedFormUrl,
                    )
                  : identity.normalizedFormUrl === contract.normalizedFormUrl)
              ) {
                throw new Error("Selection destination changed");
              }
              assertApprovedProviderSurface(
                await observation.collectObservation(page),
                await dependencies.client.getSnapshotQuestions(applicationId, contract.snapshotId),
                contract.materials,
                contract.fields.map((f) => f.externalId),
              );
            },
            progress: async (event) => {
              const field = selectionFields.find((f) => f.externalId === event.externalId);
              if (!field) {
                throw new Error("Selection field identity unavailable");
              }
              await dependencies.client.recordGuardedFieldProgress(
                applicationId,
                contract.executionAuthorizationId,
                attempt.attemptId,
                {
                  planItemId: field.id,
                  phase: event.phase,
                  state: event.state,
                  failureCategory: event.failureCategory,
                  interactionBegan: event.interactionBegan,
                },
              );
            },
          }
        : undefined,
      fieldPreparation,
    );
    await dependencies.client.recordFieldResults(applicationId, contract.sessionId, results);
    await awaitFieldAssistance();
    if (assistanceSession) {
      await dependencies.client.setSupervisedBrowserSessionState(assistanceSession, "ENDED");
    }
    if (executionIdentity.fieldsOnly) {
      if (!dependencies.onApprovedFieldsPrepared || results.some((r) => r.outcome !== "PREPARED")) {
        throw new Error("Verified answer continuation is unavailable");
      }
      await enter("EXECUTION_COMPLETION");
      await dependencies.client.completeFieldPreparation(applicationId, contract);
      await dependencies.client.markPreparationExecutionStage(
        applicationId,
        contract.executionAuthorizationId,
        attempt.attemptId,
        "FIELD_PREPARATION_COMPLETED",
      );
      await dependencies.client.finishPreparationExecutionAttempt(
        applicationId,
        contract.executionAuthorizationId,
        attempt.attemptId,
        "COMPLETED",
        null,
      );
      await dependencies.onApprovedFieldsPrepared(page, contract);
      return adapter.provider;
    }
  } catch (error) {
    const failure = classifyPreparationFailure({
      browserStarted,
      providerContactStarted,
      providerMutationStarted,
      fieldInteractionStarted,
    });
    try {
      await dependencies.client.finishPreparationExecutionAttempt(
        applicationId,
        contract.executionAuthorizationId,
        attempt.attemptId,
        failure.terminalStatus,
        failure.safeFailureClassification,
        currentStage,
        sanitizedExecutionError(currentStage, error),
      );
    } catch {
      /* Preserve the original bounded execution failure. */
    }
    if (executionIdentity.uploadOperationId) {
      try {
        await dependencies.client.recordProviderFormDiagnostic(
          applicationId,
          executionIdentity.uploadOperationId,
          attempt.attemptId,
          boundedFormFailure(
            error,
            String(currentStage) === "FIELD_EXECUTION"
              ? "COMPATIBILITY_VALIDATION"
              : "FORM_INSPECTION",
          ),
        );
      } catch {
        /* The bounded terminal error code remains independently durable. */
      }
    }
    const failureCode = providerFailureCode(error);
    if (failureCode) {
      await dependencies.client.markFailed(
        applicationId,
        contract.sessionId,
        safeInspectionFailureMessage(error),
        true,
        failureCode,
      );
    } else {
      await dependencies.client.markFailed(
        applicationId,
        contract.sessionId,
        "Approved field preparation could not be completed",
        true,
      );
    }
    throw Object.assign(
      new Error("Approved field preparation failed", { cause: error }),
      error && typeof error === "object" && "terminalClassification" in error
        ? {
            terminalClassification: error.terminalClassification,
            ...("safeScopeMessage" in error ? { safeScopeMessage: error.safeScopeMessage } : {}),
            ...("formDiagnostic" in error ? { formDiagnostic: error.formDiagnostic } : {}),
          }
        : {},
    );
  } finally {
    await context?.close();
    await browser?.close();
  }
  if (results?.every((result) => result.outcome === "PREPARED")) {
    await enter("EXECUTION_COMPLETION");
    try {
      await dependencies.client.completeFieldPreparation(applicationId, contract);
    } catch (error) {
      await dependencies.client.finishPreparationExecutionAttempt(
        applicationId,
        contract.executionAuthorizationId,
        attempt.attemptId,
        "FAILED_AFTER_MUTATION",
        "PREPARATION_COMPLETION_FAILED",
        "EXECUTION_COMPLETION",
        "PREPARATION_COMPLETION_FAILED",
      );
      throw new Error("Approved fields were persisted but manual review completion failed", {
        cause: error,
      });
    }
    await dependencies.client.markPreparationExecutionStage(
      applicationId,
      contract.executionAuthorizationId,
      attempt.attemptId,
      "FIELD_PREPARATION_COMPLETED",
    );
    if (contract.materials.length === 0) {
      await dependencies.client.finishPreparationExecutionAttempt(
        applicationId,
        contract.executionAuthorizationId,
        attempt.attemptId,
        "COMPLETED",
        null,
      );
    }
  } else if (results) {
    await dependencies.client.finishPreparationExecutionAttempt(
      applicationId,
      contract.executionAuthorizationId,
      attempt.attemptId,
      "FAILED_AFTER_MUTATION",
      "FIELD_RESULTS_NOT_ALL_PREPARED",
      "FIELD_EXECUTION",
      "FIELD_RESULTS_NOT_ALL_PREPARED",
    );
  }
  return adapter!.provider;
}

function adapterRegistry(dependencies: WorkerDependencies): AtsAdapterRegistry {
  return new AtsAdapterRegistry(dependencies.createAdapters?.() ?? dependencies.adapters ?? []);
}

async function validateInspectionAuthority(
  client: CareerOsClient,
  applicationId: number,
): Promise<void> {
  const automation = await client.getAutomation(applicationId);
  if (automation.state === "NOT_APPROVED" || automation.state === "BLOCKED") {
    throw new Error("Application is not approved for preparation");
  }
  const lock = await client.getLock(applicationId);
  if (lock.lockState !== "NOT_SUBMITTED" && lock.lockState !== "TESTING") {
    throw new Error("Application lock does not permit live inspection");
  }
}

function safeInspectionFailureMessage(error: unknown): string {
  if (
    typeof error === "object" &&
    error !== null &&
    "safeUserMessage" in error &&
    typeof error.safeUserMessage === "string"
  ) {
    return error.safeUserMessage;
  }
  return "Application form inspection could not be completed";
}

export function defaultDependencies(baseUrl: string): WorkerDependencies {
  const endpoint = process.env.CAREEROS_BROWSER_CDP_URL;
  if (endpoint) {
    const url = new URL(endpoint);
    if (
      url.protocol !== "http:" ||
      url.hostname !== "127.0.0.1" ||
      url.username ||
      url.password ||
      !url.port ||
      url.pathname !== "/" ||
      url.search ||
      url.hash
    ) {
      throw new Error("Owned browser connection must use a local endpoint");
    }
  }
  return {
    ...(endpoint
      ? { launchBrowser: () => chromium.connectOverCDP(endpoint), reuseExistingPage: true }
      : {}),
    client: new CareerOsClient(baseUrl),
    // Specialized adapters precede the standards-based fallback.
    createAdapters: () => [
      new AshbyAdapter(),
      new GreenhouseAdapter(),
      new CorporateToolsAdapter(),
      new GenericHtmlAdapter(),
    ],
  };
}

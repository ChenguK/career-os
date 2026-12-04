import { launchEmployerBrowser } from "./EmployerBrowserLaunch.js";
import { createHash } from "node:crypto";
import { waitForCareerOsCommand } from "./continuousSessionWorker.js";
import { discoverApplicationPage, assessInspectionRequest } from "./AdaptivePageDiscovery.js";
import { type Browser, type BrowserContext, type Request } from "playwright";
import { AtsAdapterRegistry } from "./adapters/AtsAdapterRegistry.js";
import type {
  ReadOnlyObservationCapability,
  InspectionRequestEvidence,
} from "./adapters/AtsAdapter.js";
import type { FormIdentity, FormObservation, ObservedQuestionRecord } from "./domain.js";
import type { WorkerDependencies } from "./worker.js";
import {
  compareProviderForm,
  boundedFormFailure,
  formDiagnostic,
  FormCompatibilityError,
  type FormDiagnostic,
  type ExpectedDocument,
  type InspectionEvidence,
} from "./FormCompatibilityDiagnostics.js";

export const INSPECTION_POLICY_VERSION = "GUARDED_FORM_INSPECTION_V9";
export interface ProviderFormInspectionContract {
  inspectionPolicyVersion: typeof INSPECTION_POLICY_VERSION;
  inspectionId: string;
  applicationId: number;
  providerUploadOperationId: string;
  preparationApprovalId: number;
  preparationSessionId: number;
  snapshotId: number;
  scopeHash: string;
  provider: string;
  identity: FormIdentity;
  questions: ObservedQuestionRecord[];
  documents: ExpectedDocument[];
  restoredExternalIds: string[];
  safetyContractVersion: "NON_APPLICATION_CHANGING_OBSERVATION_V1";
  maximumDurationMs: number;
  readOnly: true;
  restoreAuthorized: false;
  uploadAuthorized: false;
  draftPersistenceAuthorized: false;
  submissionAuthorized: false;
}
export interface ProviderFormInspectionResult {
  claimToken: string;
  observation: (FormObservation & { identity: FormIdentity }) | null;
  diagnostics: FormDiagnostic[];
  submissionCapabilitySupported: boolean;
  applicationChangingActionAttempted: false;
}
export function validateInspectionContract(
  app: number,
  id: string,
  c: ProviderFormInspectionContract,
): void {
  if (
    c.inspectionPolicyVersion !== INSPECTION_POLICY_VERSION ||
    c.applicationId !== app ||
    c.inspectionId !== id ||
    !/^[0-9a-f]{64}$/.test(c.scopeHash) ||
    c.safetyContractVersion !== "NON_APPLICATION_CHANGING_OBSERVATION_V1" ||
    c.readOnly !== true ||
    c.restoreAuthorized !== false ||
    c.uploadAuthorized !== false ||
    c.draftPersistenceAuthorized !== false ||
    c.submissionAuthorized !== false ||
    c.maximumDurationMs < 1000 ||
    c.maximumDurationMs > 45000 ||
    new URL(c.identity.normalizedFormUrl).protocol !== "https:" ||
    c.questions.length > 200 ||
    c.documents.length > 32
  ) {
    throw new Error("Form inspection contract exceeds read-only authority");
  }
}
/** Blocks write verbs and application-action endpoints, including unsolicited page requests.
 * Public GET navigation can still create analytics/session state; it is not a zero-network-effects promise. */
export function readOnlyRequestAllowed(
  request: Pick<Request, "url" | "method" | "resourceType">,
): boolean {
  try {
    const url = new URL(request.url()),
      host = url.hostname.toLowerCase();
    if (
      url.protocol !== "https:" ||
      url.username ||
      url.password ||
      (url.port && url.port !== "443") ||
      host === "localhost" ||
      host === "::1" ||
      host === "[::1]" ||
      /^(127\.|10\.|169\.254\.|192\.168\.|172\.(1[6-9]|2[0-9]|3[01])\.)/.test(host)
    ) {
      return false;
    }
    if (!["GET", "HEAD"].includes(request.method())) {
      return false;
    }
    if (
      ["document", "xhr", "fetch"].includes(request.resourceType()) &&
      /(?:^|[/_-])(upload|submit|save|draft)(?:[/_-]|$)/i.test(url.pathname)
    ) {
      return false;
    }
    return true;
  } catch {
    return false;
  }
}

export async function installReadOnlyRequestGuard(
  context: BrowserContext,
  capability: ReadOnlyObservationCapability,
  url: string,
  onBlocked: (
    navigation: boolean,
    providerRequest: boolean,
    evidence?: InspectionRequestEvidence,
  ) => void,
  beforeContact?: () => Promise<void>,
  mutationAuthorized: () => boolean = () => false,
  onRequest?: (evidence: InspectionRequestEvidence) => void,
): Promise<void> {
  let navigationCount = 0;
  await context.route("**/*", async (route) => {
    const request = route.request(),
      main =
        request.isNavigationRequest() && request.frame() === request.frame().page().mainFrame();
    const classified =
      capability.classifyRequest?.(request, url) ??
      ({
        method: ["GET", "HEAD"].includes(request.method())
          ? (request.method() as "GET" | "HEAD")
          : "OTHER",
        origin: "OTHER",
        route: "UNKNOWN",
        classification: "UNKNOWN_REQUEST",
        permitted: readOnlyRequestAllowed(request),
        hydration: "UNKNOWN",
        operationHash: null,
      } satisfies InspectionRequestEvidence);
    const resource = request.resourceType().toUpperCase();
    const evidence: InspectionRequestEvidence = {
      ...classified,
      resourceType: ([
        "DOCUMENT",
        "SCRIPT",
        "STYLESHEET",
        "IMAGE",
        "FONT",
        "MEDIA",
        "XHR",
        "FETCH",
        "EVENTSOURCE",
        "WEBSOCKET",
        "MANIFEST",
      ].includes(resource)
        ? resource
        : "OTHER") as InspectionRequestEvidence["resourceType"],
    };
    let sameOrigin = false;
    try {
      sameOrigin = new URL(request.url()).origin === new URL(url).origin;
    } catch {
      /* Invalid destinations fail closed. */
    }
    const verifiedPost =
      request.method() === "POST" &&
      sameOrigin &&
      evidence.classification === "VERIFIED_READ_ONLY_HYDRATION" &&
      evidence.origin === "PROVIDER" &&
      evidence.route === "GRAPHQL" &&
      evidence.hydration === "YES" &&
      evidence.permitted;
    let destinationSafe = false;
    try {
      const u = new URL(request.url());
      destinationSafe =
        u.protocol === "https:" &&
        !u.username &&
        !u.password &&
        (!u.port || u.port === "443") &&
        !/^(localhost$|127\.|10\.|169\.254\.|192\.168\.|172\.(1[6-9]|2[0-9]|3[01])\.|\[?::1\]?$)/i.test(
          u.hostname,
        );
    } catch {
      /* No fallback for invalid URLs. */
    }
    const navigationSafe =
      !main || (capability.equivalentDestination(request.url(), url) && ++navigationCount <= 2);
    evidence.permitted =
      navigationSafe &&
      destinationSafe &&
      (mutationAuthorized() ||
        (evidence.permitted && (readOnlyRequestAllowed(request) || verifiedPost)));
    onRequest?.(evidence);
    if (!evidence.permitted) {
      onBlocked(main, capability.providerDataRequest(request.url()) || sameOrigin, evidence);
      await route.abort("blockedbyclient");
      return;
    }
    if (main && beforeContact) {
      await beforeContact();
    }
    if (capability.handleInspectionRequest && (await capability.handleInspectionRequest(route))) {
      return;
    }
    await route.fallback();
  });
}

function boundedObservation(observation: FormObservation): void {
  const ids = [
    ...observation.questions.map((q) => q.externalQuestionId),
    ...observation.materialRequirements.map((m) => m.externalFieldId),
  ];
  if (
    observation.questions.length > 200 ||
    observation.materialRequirements.length > 32 ||
    ids.length !== new Set(ids).size ||
    JSON.stringify(observation).length > 262144
  ) {
    throw new FormCompatibilityError(formDiagnostic("UNKNOWN_FORM_INCOMPATIBILITY"));
  }
}
export async function runProviderFormInspection(
  app: number,
  inspectionId: string,
  claimToken: string,
  deps: WorkerDependencies,
  options: { retainForReview?: boolean; commandPollMs?: number } = {},
): Promise<void> {
  const contract = await deps.client.claimProviderFormInspection(app, inspectionId, claimToken);
  validateInspectionContract(app, inspectionId, contract);
  let activeCapability: ReadOnlyObservationCapability | undefined;
  const syncProgress = () => {
    const progress = activeCapability?.inspectionProgress?.();
    if (progress) {
      Object.assign(evidence, progress);
    }
  };
  const registry = new AtsAdapterRegistry(deps.createAdapters?.() ?? deps.adapters ?? []);
  let browser: Browser | undefined,
    context: BrowserContext | undefined,
    timer: ReturnType<typeof setTimeout> | undefined,
    stopped = false;
  let navigationBlocked = false,
    criticalRequestBlocked = false,
    discoveryInteractionStarted = false,
    discoveryActionBlocked = false;
  const evidence: InspectionEvidence = {
    policyVersion: INSPECTION_POLICY_VERSION,
    phase: "NAVIGATION",
    navigationState: "NOT_STARTED",
    extractionState: "NOT_STARTED",
    responseStatus: null,
    requests: [],
  };
  let deadline = Date.now() + contract.maximumDurationMs;
  let reviewSession: string | undefined,
    reviewChanged = false,
    reviewCompleted = false;
  let retainedPage: import("playwright").Page | undefined;
  const checkDeadline = () => {
    if (stopped || Date.now() > deadline) {
      throw new FormCompatibilityError(formDiagnostic("INSPECTION_TIMEOUT"));
    }
  };
  let result: ProviderFormInspectionResult = {
    claimToken,
    observation: null,
    diagnostics: [],
    submissionCapabilitySupported: false,
    applicationChangingActionAttempted: false,
  };
  try {
    const adapter = registry.resolve(new URL(contract.identity.normalizedFormUrl));
    if (adapter.provider !== contract.provider) {
      throw new FormCompatibilityError(formDiagnostic("FORM_DESTINATION_CHANGED"));
    }
    const baseCapability = registry.capability(adapter, "readOnlyObservation");
    const capability =
      baseCapability.inspectionSession?.(contract.identity.normalizedFormUrl) ?? baseCapability;
    activeCapability = capability;
    if (capability.safetyContractVersion !== contract.safetyContractVersion) {
      throw new Error("Unsupported inspection contract");
    }
    if (options.retainForReview) {
      const review = await deps.client.retainProviderInspectionReview(
        app,
        inspectionId,
        claimToken,
      );
      reviewSession = review.sessionId;
    }
    const inspect = async () => {
      checkDeadline();
      browser = await launchEmployerBrowser(
        deps,
        reviewSession ? { applicationId: app, sessionId: reviewSession } : undefined,
      );
      if (stopped) {
        await browser.close();
        checkDeadline();
      }
      checkDeadline();
      context = await browser.newContext({ serviceWorkers: "block" });
      if (options.retainForReview) {
        await context.routeWebSocket("**/*", (socket) => socket.close());
        await context.exposeBinding("__careerosInspectionChanged", () => {
          reviewChanged = true;
        });
        await context.addInitScript(() => {
          for (const event of ["input", "change"]) {
            document.addEventListener(
              event,
              () => {
                void (
                  window as unknown as { __careerosInspectionChanged: () => Promise<void> }
                ).__careerosInspectionChanged();
              },
              true,
            );
          }
        });
      }
      if (stopped) {
        await context.close();
        checkDeadline();
      }
      checkDeadline();
      await installReadOnlyRequestGuard(
        context,
        capability,
        contract.identity.normalizedFormUrl,
        (navigation, provider, request) => {
          navigationBlocked ||= navigation;
          criticalRequestBlocked ||= provider && request?.hydration !== "NO";
        },
        undefined,
        () => false,
        (request) => {
          if (
            reviewSession &&
            request.origin === "PROVIDER" &&
            !request.permitted &&
            ["APPLICATION_MUTATION", "UNKNOWN_POST"].includes(request.classification)
          ) {
            reviewChanged = true;
          }
          if (
            discoveryInteractionStarted &&
            !request.permitted &&
            ["APPLICATION_MUTATION", "UNKNOWN_POST"].includes(request.classification)
          ) {
            discoveryActionBlocked = true;
          }
          request.assessment = assessInspectionRequest(request, {
            inspectionAuthorized: true,
            historicalOutcome: "UNKNOWN",
          });
          if (evidence.requests.length < 24) {
            evidence.requests.push(request);
          } else if (!request.permitted) {
            const index = evidence.requests.findIndex((saved) => saved.permitted);
            if (index >= 0) {
              evidence.requests[index] = request;
            }
          }
        },
      );
      const page = await context.newPage();
      retainedPage = page;
      page.setDefaultNavigationTimeout(15000);
      checkDeadline();
      const response = await page.goto(
        capability.navigationUrl(contract.identity.normalizedFormUrl),
        { waitUntil: "domcontentloaded" },
      );
      evidence.responseStatus = response?.status() ?? null;
      evidence.navigationState = "LOADED";
      if (
        navigationBlocked ||
        !capability.equivalentDestination(page.url(), contract.identity.normalizedFormUrl)
      ) {
        throw new FormCompatibilityError(formDiagnostic("INSPECTION_NAVIGATION_BLOCKED"));
      }
      if (response && [401, 403].includes(response.status())) {
        throw new FormCompatibilityError(formDiagnostic("SESSION_EXPIRED"));
      }
      if (response && response.status() >= 400) {
        throw new FormCompatibilityError(formDiagnostic("PROVIDER_FORM_UNAVAILABLE"));
      }
      evidence.phase = "HYDRATION";
      const ids = [
        ...contract.questions
          .filter(
            (q) =>
              q.active &&
              (q.required || contract.restoredExternalIds.includes(q.externalQuestionId)),
          )
          .map((q) => q.externalQuestionId),
        ...contract.documents.map((d) => d.externalId),
      ];
      const discovery = await discoverApplicationPage(page, {
        authority: { inspectionAuthorized: true, historicalOutcome: "UNKNOWN" },
        authorizedUrl: contract.identity.normalizedFormUrl,
        formRootSelector: capability.discoveryFormSelector,
        equivalentDestination: (url, authorized) =>
          capability.equivalentDestination(url, authorized),
        inspectEnvironment: () => capability.inspectEnvironment(page),
        providerNavigation: capability.ensureApplicationView
          ? (remaining) => capability.ensureApplicationView!(page, remaining)
          : undefined,
        verifyForm: async (remaining) => {
          const verificationDeadline = Date.now() + remaining;
          await capability.ensureApplicationView?.(page, remaining);
          await capability.awaitForm(
            page,
            ids,
            (readiness) => {
              evidence.readiness = readiness;
            },
            Math.max(1, verificationDeadline - Date.now()),
          );
        },
        requestBlocked: () => criticalRequestBlocked || discoveryActionBlocked,
        beforeAction: checkDeadline,
        limits: { maximumMs: Math.max(1, Math.min(10000, deadline - Date.now())) },
        report: (progress) => {
          evidence.discovery = progress;
          if (
            progress.stage === "ACTING" &&
            progress.candidates.at(-1)?.kind !== "WAIT_STRUCTURE"
          ) {
            discoveryInteractionStarted = true;
          }
        },
      });
      syncProgress();
      if (discovery.stage !== "COMPLETE") {
        throw new FormCompatibilityError(
          formDiagnostic(
            discovery.reason === "DATA_REQUEST_BLOCKED"
              ? "INSPECTION_REQUEST_BLOCKED"
              : discovery.reason === "CHALLENGE"
                ? "INSPECTION_PROVIDER_CHALLENGE"
                : discovery.reason === "AUTHENTICATION"
                  ? "SESSION_EXPIRED"
                  : "INSPECTION_NAVIGATION_BLOCKED",
          ),
        );
      }
      checkDeadline();
      const afterReadiness = await capability.inspectEnvironment(page);
      if (afterReadiness !== "AVAILABLE") {
        throw new FormCompatibilityError(
          formDiagnostic(
            afterReadiness === "PROVIDER_CHALLENGE_REQUIRED"
              ? "INSPECTION_PROVIDER_CHALLENGE"
              : afterReadiness,
          ),
        );
      }
      if (criticalRequestBlocked || discoveryActionBlocked) {
        throw new FormCompatibilityError(formDiagnostic("INSPECTION_REQUEST_BLOCKED"));
      }
      await capability.verifyInspectionRequests?.();
      checkDeadline();
      evidence.phase = "EXTRACTION";
      const identity = await capability.inspectIdentity(page);
      if (
        identity.externalRequisitionId !== contract.identity.externalRequisitionId ||
        identity.externalFormKey !== contract.identity.externalFormKey ||
        !capability.equivalentDestination(page.url(), contract.identity.normalizedFormUrl)
      ) {
        throw new FormCompatibilityError(formDiagnostic("FORM_DESTINATION_CHANGED"));
      }
      const observed = await capability.collectObservation(page);
      boundedObservation(observed);
      await page.evaluate(
        () =>
          new Promise<void>((resolve) =>
            requestAnimationFrame(() => requestAnimationFrame(() => resolve())),
          ),
      );
      checkDeadline();
      const stable = await capability.collectObservation(page);
      boundedObservation(stable);
      const structure = inspectionStructure;
      if (structure(observed) !== structure(stable)) {
        if (evidence.readiness) {
          evidence.readiness.condition = "STRUCTURE_UNSTABLE";
        }
        throw new FormCompatibilityError(formDiagnostic("INSPECTION_HYDRATION_INCOMPLETE"));
      }
      if (criticalRequestBlocked || discoveryActionBlocked) {
        throw new FormCompatibilityError(formDiagnostic("INSPECTION_REQUEST_BLOCKED"));
      }
      await capability.verifyInspectionRequests?.();
      checkDeadline();
      syncProgress();
      if (evidence.applicationNavigation?.state === "MUTATION_BLOCKED") {
        throw new FormCompatibilityError(formDiagnostic("INSPECTION_NAVIGATION_BLOCKED"));
      }
      if (
        ["BLOCKED", "UNAVAILABLE", "INVALID_RESPONSE"].includes(evidence.bootstrap?.state ?? "")
      ) {
        throw new FormCompatibilityError(formDiagnostic("INSPECTION_REQUEST_BLOCKED"));
      }
      evidence.extractionState = "COMPLETE";
      const diagnostics = compareProviderForm(
        stable,
        contract.questions,
        contract.documents,
        contract.restoredExternalIds,
      );
      const submissionCapabilitySupported = await capability.submissionControlAvailable(page);
      if (!submissionCapabilitySupported) {
        diagnostics.push(formDiagnostic("SUBMISSION_CAPABILITY_UNAVAILABLE"));
      }
      if (
        navigationBlocked ||
        !capability.equivalentDestination(page.url(), contract.identity.normalizedFormUrl)
      ) {
        throw new FormCompatibilityError(formDiagnostic("INSPECTION_NAVIGATION_BLOCKED"));
      }
      const blocked = evidence.requests.some((r) => !r.permitted);
      diagnostics.unshift({
        ...formDiagnostic(blocked ? "INSPECTION_REQUEST_BLOCKED" : "INSPECTION_COMPLETED"),
        schemaVersion: 2,
        material: false,
        applicantInputRequired: false,
        inspectionEvidence: evidence,
      });
      result = {
        ...result,
        observation: { ...stable, identity: contract.identity },
        diagnostics: diagnostics.slice(0, 64),
        submissionCapabilitySupported,
      };
    };
    await Promise.race([
      inspect(),
      new Promise<never>((_, reject) => {
        timer = setTimeout(
          () => reject(new FormCompatibilityError(formDiagnostic("INSPECTION_TIMEOUT"))),
          contract.maximumDurationMs,
        );
      }),
    ]);
    if (options.retainForReview && result.observation && retainedPage && activeCapability) {
      if (timer) {
        clearTimeout(timer);
      }
      timer = undefined;
      const page = retainedPage,
        capability = activeCapability,
        baseline = inspectionStructure(result.observation);
      const stateHash = async () =>
        page.evaluate(async () => {
          const value = JSON.stringify(
            [
              ...document.querySelectorAll<
                HTMLInputElement | HTMLTextAreaElement | HTMLSelectElement
              >("input,textarea,select"),
            ].map((n) => ({
              id: n.id,
              name: n.name,
              value: n.value,
              checked: n instanceof HTMLInputElement ? n.checked : null,
              files:
                n instanceof HTMLInputElement && n.type === "file"
                  ? [...(n.files ?? [])].map((f) => [f.name, f.size, f.lastModified])
                  : null,
            })),
          );
          return [
            ...new Uint8Array(
              await crypto.subtle.digest("SHA-256", new TextEncoder().encode(value)),
            ),
          ]
            .map((n) => n.toString(16).padStart(2, "0"))
            .join("");
        });
      const before = await stateHash();
      const review = { sessionId: reviewSession! };
      await deps.client.setSupervisedBrowserSessionState(review.sessionId, "WAITING_FOR_HUMAN");
      const command = await waitForCareerOsCommand(deps, review.sessionId, () => page, {
        pollMs: options.commandPollMs,
      });
      if (command === "CANCEL") {
        await deps.client.setSupervisedBrowserSessionState(review.sessionId, "CANCELLED");
        throw new Error("Read-only inspection review cancelled");
      }
      deadline = Date.now() + contract.maximumDurationMs;
      const revalidate = async () => {
        checkDeadline();
        const identity = await capability.inspectIdentity(page);
        if (
          !capability.equivalentDestination(page.url(), contract.identity.normalizedFormUrl) ||
          identity.externalFormKey !== contract.identity.externalFormKey ||
          identity.externalRequisitionId !== contract.identity.externalRequisitionId
        ) {
          throw new FormCompatibilityError(formDiagnostic("FORM_DESTINATION_CHANGED"));
        }
        if ((await capability.inspectEnvironment(page)) !== "AVAILABLE") {
          throw new FormCompatibilityError(formDiagnostic("INSPECTION_HYDRATION_INCOMPLETE"));
        }
        await capability.awaitForm(page, [], undefined, 10000);
        await capability.verifyInspectionRequests?.();
        const after = await capability.collectObservation(page);
        boundedObservation(after);
        if (
          reviewChanged ||
          before !== (await stateHash()) ||
          baseline !== inspectionStructure(after) ||
          navigationBlocked ||
          criticalRequestBlocked
        ) {
          throw Object.assign(
            new FormCompatibilityError(formDiagnostic("INSPECTION_HYDRATION_INCOMPLETE")),
            { terminalClassification: "INSPECTION_REVIEW_CHANGED" },
          );
        }
        // Never capture/adopt applicant edits or invoke any execution capability here.
        checkDeadline();
      };
      try {
        await Promise.race([
          revalidate(),
          new Promise<never>((_, reject) => {
            timer = setTimeout(
              () => reject(new FormCompatibilityError(formDiagnostic("INSPECTION_TIMEOUT"))),
              contract.maximumDurationMs,
            );
          }),
        ]);
      } catch (error) {
        await deps.client.terminateSupervisedBrowserSession(
          review.sessionId,
          "INSPECTION_REVIEW_CHANGED",
          "The employer page changed or could not be revalidated. Inspect it again before continuing.",
        );
        throw error;
      }
      await deps.client.setSupervisedBrowserSessionState(review.sessionId, "ENDED");
      reviewCompleted = true;
    }
  } catch (error) {
    syncProgress();
    if (navigationBlocked) {
      evidence.navigationState = "BLOCKED";
    } else if (evidence.navigationState === "NOT_STARTED") {
      evidence.navigationState = "FAILED";
    }
    evidence.extractionState = evidence.phase === "EXTRACTION" ? "FAILED" : "INCOMPLETE";
    let diagnostic = boundedFormFailure(error);
    if (
      navigationBlocked ||
      [
        "UNEXPECTED_DESTINATION",
        "UNSAFE_CONTROL",
        "AMBIGUOUS",
        "MUTATION_BLOCKED",
        "UNAVAILABLE",
        "TIMEOUT",
      ].includes(evidence.applicationNavigation?.state ?? "")
    ) {
      diagnostic = formDiagnostic("INSPECTION_NAVIGATION_BLOCKED");
    } else if (
      ["BLOCKED", "UNAVAILABLE", "INVALID_RESPONSE"].includes(evidence.bootstrap?.state ?? "")
    ) {
      diagnostic = formDiagnostic("INSPECTION_REQUEST_BLOCKED");
    } else if (criticalRequestBlocked || discoveryActionBlocked) {
      diagnostic = formDiagnostic("INSPECTION_REQUEST_BLOCKED");
    } else if (diagnostic.category === "UNKNOWN_FORM_INCOMPATIBILITY") {
      diagnostic = formDiagnostic(
        evidence.phase === "EXTRACTION"
          ? "INSPECTION_EXTRACTION_FAILED"
          : "INSPECTION_UNKNOWN_FAILURE",
      );
    } else if (
      diagnostic.providerObservationCode &&
      diagnostic.category !== "REQUIREDNESS_UNDETERMINED"
    ) {
      diagnostic = {
        ...diagnostic,
        category:
          evidence.phase === "EXTRACTION"
            ? "INSPECTION_EXTRACTION_FAILED"
            : "INSPECTION_HYDRATION_INCOMPLETE",
      };
    }
    result = {
      ...result,
      observation: null,
      diagnostics: [{ ...diagnostic, schemaVersion: 2, inspectionEvidence: evidence }],
      submissionCapabilitySupported: false,
    };
  } finally {
    if (reviewSession && !reviewCompleted) {
      await deps.client
        .terminateSupervisedBrowserSession(
          reviewSession,
          "INSPECTION_REVIEW_ENDED",
          "Read-only inspection ended without adopting changes",
        )
        .catch(() => undefined);
    }
    stopped = true;
    if (timer) {
      clearTimeout(timer);
    }
    await context?.close().catch(() => undefined);
    await browser?.close().catch(() => undefined);
  }
  await deps.client.completeProviderFormInspection(app, inspectionId, result);
}

function inspectionStructure(value: FormObservation): string {
  return createHash("sha256")
    .update(
      JSON.stringify({
        questions: value.questions
          .map((q) => ({ ...q, displayOrder: 0 }))
          .sort((a, b) => a.externalQuestionId.localeCompare(b.externalQuestionId)),
        documents: value.materialRequirements
          .map((m) => ({ ...m, displayOrder: 0 }))
          .sort((a, b) => a.externalFieldId.localeCompare(b.externalFieldId)),
      }),
    )
    .digest("hex");
}

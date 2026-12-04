import { observeBrowser, type BrowserCondition } from "./BrowserObservation.js";
import { installReadOnlyRequestGuard } from "./providerFormInspectionWorker.js";
import type { Browser, Page } from "playwright";
import type {
  AtsAdapter,
  HumanChallengeState,
  RequiredStateVerification,
} from "./adapters/AtsAdapter.js";
import { AtsAdapterRegistry } from "./adapters/AtsAdapterRegistry.js";
import type { MaterialSatisfactionState } from "./MaterialSatisfactionPolicy.js";
import { deriveHumanActionRequest, type HumanActionRequest } from "./HumanActionRequest.js";

export type ContinuousSessionState =
  | "INITIALIZED"
  | "RESTORING_TEXT"
  | "UPLOADING_MATERIAL"
  | "WAITING_FOR_HUMAN_PROVIDER_INPUT"
  | "HUMAN_FINALIZATION_READY"
  | "VERIFYING_REQUIRED_STATE"
  | "WAITING_FOR_HUMAN_CHALLENGE"
  | "READY_FOR_HUMAN_FINAL_REVIEW"
  | "FAILED"
  | "CANCELLED"
  | "TIMED_OUT";
export interface ContinuousSessionOutcome {
  state: ContinuousSessionState;
  provider: string;
  required: RequiredStateVerification;
  challenge: HumanChallengeState;
  browserCount: 1;
  contextCount: 1;
  materialSatisfaction: MaterialSatisfactionState;
}
export interface MaterialSatisfaction {
  externalId: string;
  state: MaterialSatisfactionState;
}
export interface ContinuousSessionOptions {
  normalizedFormUrl: string;
  adapters: readonly AtsAdapter[];
  launchHeadedBrowser: () => Promise<Browser>;
  reuseExistingPage?: boolean;
  /** Reuse the launch boundary to expose a background session before any employer mutation. */
  launchAssistanceBrowser?: () => Promise<Browser>;
  requiredExternalIds: readonly string[];
  optionalExternalIds: readonly string[];
  executeTextRestoration: (page: Page) => Promise<void>;
  executeSingleFileUpload: (
    page: Page,
  ) => Promise<void | MaterialSatisfaction | MaterialSatisfaction[]>;
  waitForContinue: (message: string, signal: AbortSignal) => Promise<"CONTINUE" | "CANCEL">;
  waitForHumanAction?: (
    request: HumanActionRequest,
    signal: AbortSignal,
  ) => Promise<"CONTINUE" | "CANCEL">;
  holdForFinalReview?: boolean;
  generatedNarrativeNeedsReview?: boolean;
  /** @deprecated Human completion is untimed. Retained only for source compatibility. */
  waitTimeoutMs?: number;
  onState?: (state: ContinuousSessionState) => void | Promise<void>;
  onProviderPageReady?: (page: Page) => Promise<void>;
  validateCurrentSurface?: (page: Page) => Promise<void>;
  onHumanHandBack?: (page: Page) => Promise<void>;
  humanProviderInputRequest?: (page: Page) => Promise<HumanActionRequest | null>;
  applicantLedCompletion?: (page: Page) => Promise<void>;
  humanFinalizationRequest?: (page: Page) => Promise<boolean>;
  onHumanFinalizationReady?: (page: Page) => Promise<void>;
  onHumanProviderInputReady?: (page: Page) => Promise<void>;
  onHumanProviderInputHandBack?: (page: Page) => Promise<void>;
  onHumanChallengeReady?: (page: Page, condition?: BrowserCondition) => Promise<void>;
  revalidateAuthorization?: (page: Page) => Promise<void>;
  onFinalReviewReady?: (page: Page) => Promise<void>;
  onSuccessfulCompletion?: (page: Page) => Promise<void>;
  inspectFinalizationReadiness?: (
    page: Page,
    required: RequiredStateVerification,
  ) => Promise<{ ready: boolean; request?: HumanActionRequest }>;
  onReadyForFinalization?: (page: Page, required: RequiredStateVerification) => Promise<void>;
}

/** Provider-neutral orchestration only. Capability grants remain independently validated by the callbacks. */
export async function runContinuousSupervisedApplicationSession(
  o: ContinuousSessionOptions,
): Promise<ContinuousSessionOutcome> {
  const url = new URL(o.normalizedFormUrl),
    registry = new AtsAdapterRegistry(o.adapters),
    adapter = registry.resolve(url);
  const open = registry.capability(adapter, "observation");
  const baseReadOnly = o.applicantLedCompletion
    ? undefined
    : adapter.capabilities?.readOnlyObservation;
  const readOnly = baseReadOnly?.inspectionSession?.(o.normalizedFormUrl) ?? baseReadOnly;
  let inspected = false,
    inspectionBlocked = false;
  const executionCapabilities = o.applicantLedCompletion
    ? undefined
    : {
        required: registry.capability(adapter, "requiredStateVerification"),
        challenge: registry.capability(adapter, "humanChallenge"),
      };
  let browser: Browser | undefined, context: Awaited<ReturnType<Browser["newContext"]>> | undefined;
  let state: ContinuousSessionState = "INITIALIZED",
    terminalWait = false;
  const set = async (next: ContinuousSessionState) => {
    state = next;
    await o.onState?.(next);
  };
  try {
    browser = await o.launchHeadedBrowser();
    context = o.reuseExistingPage
      ? (browser.contexts()[0] ?? (await browser.newContext()))
      : await browser.newContext();
    const configure = async () => {
      await context!.route("**/*", async (route) => {
        const request = route.request();
        if (
          request.isNavigationRequest() &&
          request.frame() === request.frame().page().mainFrame()
        ) {
          let allowed = false;
          try {
            allowed = adapter.canHandle(new URL(request.url()));
          } catch {
            /* deny */
          }
          if (!allowed) {
            await route.abort("blockedbyclient");
            return;
          }
        }
        await route.fallback();
      });
      if (readOnly) {
        await installReadOnlyRequestGuard(
          context!,
          {
            ...readOnly,
            handleInspectionRequest: async (route) =>
              !inspected && readOnly.handleInspectionRequest
                ? readOnly.handleInspectionRequest(route)
                : false,
          },
          o.normalizedFormUrl,
          (navigation, provider, evidence) => {
            inspectionBlocked ||= navigation || (provider && evidence?.hydration !== "NO");
          },
          undefined,
          () => inspected,
        );
      }
    };
    await configure();
    const retained = o.reuseExistingPage
      ? context
          .pages()
          .find(
            (p) =>
              !p.isClosed() &&
              (readOnly?.equivalentDestination(p.url(), o.normalizedFormUrl) ??
                p.url() === o.normalizedFormUrl),
          )
      : undefined;
    let page = retained ?? (await context.newPage());
    let applicantVisible = !o.launchAssistanceBrowser,
      mutationBegan = false;
    const reveal = async () => {
      if (applicantVisible) {
        return;
      }
      if (mutationBegan) {
        throw Object.assign(
          new Error(
            "Applicant browser assistance is unavailable after background employer interaction. Check saved evidence before repeating any employer action.",
          ),
          {
            safeScopeMessage:
              "CareerOS needs browser assistance after an employer interaction. It cannot safely rebuild this browser automatically. Review the saved attempt before repeating an upload or submission.",
          },
        );
      }
      const destination = page.url(),
        storageState = await context!.storageState();
      const visible = await o.launchAssistanceBrowser!();
      await context!.close();
      await browser!.close();
      browser = visible;
      context = await browser.newContext({ storageState });
      await configure();
      page = await context.newPage();
      await page.goto(destination, { waitUntil: "domcontentloaded" });
      applicantVisible = true;
      await o.onProviderPageReady?.(page);
    };
    await open.beforeObservationNavigation?.(page);
    const awaitBrowserAssistance = async (): Promise<void> => {
      let observation = await observeBrowser(page);
      let assisted = false;
      while (
        ["VERIFICATION", "POSSIBLE_VERIFICATION", "AUTHENTICATION"].includes(observation.condition)
      ) {
        assisted = true;
        await set("WAITING_FOR_HUMAN_CHALLENGE");
        await o.onHumanChallengeReady?.(page, observation.condition);
        await reveal();
        const authentication = observation.condition === "AUTHENTICATION";
        const uncertain = observation.condition === "POSSIBLE_VERIFICATION";
        const explanation = authentication
          ? "Sign in in the controlled employer browser, then hand back to CareerOS."
          : uncertain
            ? "Check the possible verification step in the controlled employer browser, then hand back to CareerOS."
            : "Complete the CAPTCHA or verification in the controlled employer browser, then hand back to CareerOS.";
        const action = await untimedHumanWait(o, {
          category:
            authentication || uncertain ? "PROVIDER_MANUAL_ACTION" : "COMPLETE_HUMAN_CHALLENGE",
          heading: "Action needed in the open application",
          explanation,
          checklist: [explanation],
          revalidateAfterContinue: ["HUMAN_CHALLENGE_CLEARED"],
          providerBrowserMustRemainOpen: true,
          completionTimer: null,
        });
        if (action === "CANCEL") {
          throw new Error("Supervised human verification was cancelled");
        }
        observation = await observeBrowser(page);
      }
      if (
        observation.condition === "DISCONNECTED" ||
        observation.condition === "INSPECTION_FAILED"
      ) {
        throw new Error("Browser observation unavailable; safe continuation cannot be established");
      }
      if (assisted) {
        if (!adapter.canHandle(new URL(page.url()))) {
          throw new Error("Employer destination changed during verification");
        }
        await o.revalidateAuthorization?.(page);
        await set("VERIFYING_REQUIRED_STATE");
      }
    };
    if (!retained) {
      await page.goto(readOnly ? readOnly.navigationUrl(o.normalizedFormUrl) : url.toString(), {
        waitUntil: "domcontentloaded",
      });
    }
    if (!adapter.canHandle(new URL(page.url()))) {
      throw new Error("Supervised form redirected outside approved provider");
    }
    await o.onProviderPageReady?.(page);
    if (!o.applicantLedCompletion) {
      await awaitBrowserAssistance();
    }
    for (;;) {
      try {
        if (readOnly) {
          await readOnly.ensureApplicationView?.(page);
          await readOnly.awaitForm(page);
          await readOnly.verifyInspectionRequests?.();
          await readOnly.collectObservation(page);
          if (inspectionBlocked) {
            throw new Error("Supervised form inspection was blocked");
          }
          inspected = true;
        } else {
          await open.openApplicationForm(page);
        }
        break;
      } catch (error) {
        const condition = (await observeBrowser(page)).condition;
        if (!["VERIFICATION", "POSSIBLE_VERIFICATION", "AUTHENTICATION"].includes(condition)) {
          throw error;
        }
        await awaitBrowserAssistance();
        // Only observation is repeated here. No field, upload or submission interaction is replayed.
      }
    }
    const executeOnce = async <T>(interaction: () => Promise<T>): Promise<T> => {
      try {
        return await interaction();
      } catch (error) {
        // Let the applicant clear a challenge in the same page, but preserve the
        // original uncertain interaction. Its ledger must decide any later recovery.
        try {
          await awaitBrowserAssistance();
        } catch {
          /* The original interaction failure remains authoritative. */
        }
        throw error;
      }
    };
    await o.validateCurrentSurface?.(page);
    if (o.applicantLedCompletion) {
      await set("HUMAN_FINALIZATION_READY");
      await o.onHumanFinalizationReady?.(page);
      await o.applicantLedCompletion(page);
      terminalWait = true;
      return {
        state,
        provider: adapter.provider,
        required: { controls: [], optionalUnansweredIds: [], finalizationState: "MISSING" },
        challenge: "HUMAN_CHALLENGE_STATE_INDETERMINATE",
        browserCount: 1,
        contextCount: 1,
        materialSatisfaction: "NOT_SATISFIED",
      };
    }
    const { required, challenge } = executionCapabilities!;
    await set("RESTORING_TEXT");
    mutationBegan = true;
    await executeOnce(() => o.executeTextRestoration(page));
    await awaitBrowserAssistance();
    await set("UPLOADING_MATERIAL");
    const uploaded = await executeOnce(() => o.executeSingleFileUpload(page));
    const materials = uploaded ? (Array.isArray(uploaded) ? uploaded : [uploaded]) : [];
    const materialSatisfaction: MaterialSatisfactionState = materials.some(
      (m) => m.state === "NOT_SATISFIED",
    )
      ? "NOT_SATISFIED"
      : materials.some((m) => m.state === "PROVISIONALLY_SATISFIED_FOR_SUBMISSION")
        ? "PROVISIONALLY_SATISFIED_FOR_SUBMISSION"
        : "VERIFIED_ATTACHED";
    if (materialSatisfaction === "NOT_SATISFIED") {
      throw new Error("Required material upload is not satisfied");
    }
    await awaitBrowserAssistance();
    if (await o.humanFinalizationRequest?.(page)) {
      await reveal();
      await set("HUMAN_FINALIZATION_READY");
      await o.onHumanFinalizationReady?.(page);
      const action = await untimedHumanWait(o, {
        category: "PROVIDER_MANUAL_ACTION",
        heading: "Action needed in the open application",
        explanation:
          "Finish the remaining provider items, review everything, and submit when ready.",
        checklist: ["Complete provider-only items", "Solve CAPTCHA if shown", "Review and submit"],
        revalidateAfterContinue: [],
        providerBrowserMustRemainOpen: true,
        completionTimer: null,
      });
      terminalWait = true;
      if (action === "CANCEL") {
        await set("CANCELLED");
        throw new Error("Human Finalization session ended");
      }
      throw new Error("Human Finalization does not accept Hand Back");
    }
    const providerInput = await o.humanProviderInputRequest?.(page);
    if (providerInput) {
      await reveal();
      await set("WAITING_FOR_HUMAN_PROVIDER_INPUT");
      await o.onHumanProviderInputReady?.(page);
      const action = await untimedHumanWait(o, providerInput);
      if (action === "CANCEL") {
        terminalWait = true;
        await set("CANCELLED");
        throw new Error("Human provider input was cancelled");
      }
      /* Delegated provider-only controls are intentionally opaque. Do not run generic
         DOM answer capture here; section-level validation below owns this hand-back. */
    }
    await set("VERIFYING_REQUIRED_STATE");
    let observed = await required.inspectRequiredState(
      page,
      o.requiredExternalIds,
      o.optionalExternalIds,
    );
    if (!complete(observed, o.requiredExternalIds, materials)) {
      throw new Error("Required application state is not satisfied");
    }
    if (providerInput) {
      await o.onHumanProviderInputHandBack?.(page);
    }
    await awaitBrowserAssistance();
    let challengeState = await challenge.inspectHumanChallenge(page),
      humanHandedBack = false;
    while (challengeState === "HUMAN_CHALLENGE_PRESENT") {
      await set("WAITING_FOR_HUMAN_CHALLENGE");
      const request = deriveHumanActionRequest({
        challengePresent: true,
        requiredMaterialNeedsHumanVerification: false,
        optionalMaterialNeedsHumanVerification: false,
        generatedNarrativeNeedsReview: !!o.generatedNarrativeNeedsReview,
        requiredFieldsNeedReview: true,
        finalReview: false,
      });
      await o.onHumanChallengeReady?.(page);
      await reveal();
      const signal = await untimedHumanWait(o, request);
      if (signal === "CANCEL") {
        terminalWait = true;
        await set("CANCELLED");
        throw new Error("Supervised human verification was cancelled");
      }
      humanHandedBack = true;
      challengeState = await challenge.inspectHumanChallenge(page);
    }
    if (challengeState === "HUMAN_CHALLENGE_STATE_INDETERMINATE") {
      throw new Error("Human verification state is indeterminate");
    }
    if (humanHandedBack) {
      await o.revalidateAuthorization?.(page);
      await o.onHumanHandBack?.(page);
    }
    observed = await required.inspectRequiredState(
      page,
      o.requiredExternalIds,
      o.optionalExternalIds,
    );
    if (!complete(observed, o.requiredExternalIds, materials)) {
      throw new Error("Required application state changed after human verification");
    }
    if (o.inspectFinalizationReadiness) {
      for (;;) {
        const readiness = await o.inspectFinalizationReadiness(page, observed);
        if (readiness.ready) {
          break;
        }
        await set("READY_FOR_HUMAN_FINAL_REVIEW");
        await o.onFinalReviewReady?.(page);
        await reveal();
        const action = await untimedHumanWait(
          o,
          readiness.request ??
            deriveHumanActionRequest({
              challengePresent: false,
              requiredMaterialNeedsHumanVerification: false,
              optionalMaterialNeedsHumanVerification: false,
              generatedNarrativeNeedsReview: false,
              requiredFieldsNeedReview: true,
              finalReview: false,
            }),
        );
        if (action === "CANCEL") {
          terminalWait = true;
          await set("CANCELLED");
          throw new Error("Supervised provider review was cancelled");
        }
        await o.onHumanHandBack?.(page);
        observed = await required.inspectRequiredState(
          page,
          o.requiredExternalIds,
          o.optionalExternalIds,
        );
        if (!complete(observed, o.requiredExternalIds, materials)) {
          throw new Error("Required application state changed after provider review");
        }
        const afterChallenge = await challenge.inspectHumanChallenge(page);
        if (afterChallenge === "HUMAN_CHALLENGE_PRESENT") {
          continue;
        }
        if (afterChallenge === "HUMAN_CHALLENGE_STATE_INDETERMINATE") {
          throw new Error("Human verification state is indeterminate");
        }
      }
    }
    if (o.holdForFinalReview !== false) {
      await set("READY_FOR_HUMAN_FINAL_REVIEW");
    }
    if (o.holdForFinalReview) {
      const request = deriveHumanActionRequest({
        challengePresent: false,
        requiredMaterialNeedsHumanVerification: false,
        optionalMaterialNeedsHumanVerification: false,
        generatedNarrativeNeedsReview: !!o.generatedNarrativeNeedsReview,
        requiredFieldsNeedReview: true,
        finalReview: true,
      });
      await o.onFinalReviewReady?.(page);
      for (;;) {
        const action = await untimedHumanWait(o, request);
        if (action === "CANCEL") {
          terminalWait = true;
          await set("CANCELLED");
          throw new Error("Supervised final review was cancelled");
        }
        try {
          await o.onHumanHandBack?.(page);
          observed = await required.inspectRequiredState(
            page,
            o.requiredExternalIds,
            o.optionalExternalIds,
          );
          if (!complete(observed, o.requiredExternalIds, materials)) {
            throw new Error("Required application state changed after final review");
          }
          break;
        } catch {
          await set("READY_FOR_HUMAN_FINAL_REVIEW");
          await o.onFinalReviewReady?.(page);
        }
      }
    }
    await awaitBrowserAssistance();
    await executeOnce(async () => {
      await o.onReadyForFinalization?.(page, observed);
    });
    await awaitBrowserAssistance();
    await o.onSuccessfulCompletion?.(page);
    return {
      state,
      provider: adapter.provider,
      required: observed,
      challenge: challengeState,
      browserCount: 1,
      contextCount: 1,
      materialSatisfaction,
    };
  } catch (error) {
    if (!terminalWait) {
      await set("FAILED");
    }
    throw error;
  } finally {
    await context?.close();
    await browser?.close();
  }
}

function complete(
  value: RequiredStateVerification,
  expected: readonly string[],
  materials: readonly MaterialSatisfaction[],
): boolean {
  return (
    (value.unapprovedRequiredExternalIds?.length ?? 0) === 0 &&
    value.controls.length === expected.length &&
    new Set(value.controls.map((c) => c.externalId)).size === expected.length &&
    expected.every((id) =>
      value.controls.some(
        (c) =>
          c.externalId === id &&
          c.required &&
          (c.satisfied ||
            (c.kind === "MATERIAL" &&
              materials.some(
                (m) =>
                  m.externalId === c.externalId &&
                  m.state === "PROVISIONALLY_SATISFIED_FOR_SUBMISSION",
              ))),
      ),
    )
  );
}

async function untimedHumanWait(
  o: ContinuousSessionOptions,
  request: HumanActionRequest,
): Promise<"CONTINUE" | "CANCEL"> {
  const controller = new AbortController();
  return (
    o.waitForHumanAction?.(request, controller.signal) ??
    o.waitForContinue(request.explanation, controller.signal)
  );
}

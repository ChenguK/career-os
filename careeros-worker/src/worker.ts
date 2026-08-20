import type { AtsAdapter } from "./adapters/AtsAdapter.js";
import { AshbyAdapter } from "./adapters/AshbyAdapter.js";
import { CareerOsClient } from "./backend/CareerOsClient.js";
import { chromium, type Browser, type BrowserContext } from "playwright";

export interface WorkerDependencies {
  client: CareerOsClient;
  adapters: AtsAdapter[];
  launchBrowser?: () => Promise<Browser>;
}

export async function runApplication(applicationId: number,
  dependencies: WorkerDependencies): Promise<string> {
  const preparation = await dependencies.client.getPreparation(applicationId);
  if (!preparation.session) {
    throw new Error("Application does not have a preparation session");
  }
  const adapter = dependencies.adapters.find((candidate) =>
    candidate.canHandle(new URL(preparation.session!.normalizedFormUrl)));
  if (!adapter) throw new Error("No supported ATS adapter found for application URL");
  if (preparation.session.state === "INITIALIZED") {
    await validateInspectionAuthority(dependencies.client, applicationId);
    await dependencies.client.markOpening(applicationId, preparation.session.id);
    let browser: Browser | undefined;
    let context: BrowserContext | undefined;
    try {
      browser = await (dependencies.launchBrowser ?? (() => chromium.launch()))();
      context = await browser.newContext();
      await context.route("**/*", async route => {
        const request = route.request();
        if (request.isNavigationRequest() && request.frame() === request.frame().page().mainFrame()) {
          let allowed: boolean;
          try { allowed = adapter.canHandle(new URL(request.url())); } catch { allowed = false; }
          if (!allowed) { await route.abort("blockedbyclient"); return; }
        }
        await route.continue();
      });
      const page = await context.newPage();
      await page.goto(preparation.session.normalizedFormUrl, { waitUntil: "domcontentloaded" });
      if (!adapter.canHandle(new URL(page.url()))) {
        throw new Error("Application form redirected outside the approved ATS");
      }
      await adapter.openApplicationForm(page);
      await validateInspectionAuthority(dependencies.client, applicationId);
      const identity = await adapter.inspectIdentity(page);
      await dependencies.client.markCollectingQuestions(applicationId, preparation.session.id);
      const observation = await adapter.collectObservation(page);
      try {
        await dependencies.client.recordObservations(
          applicationId, preparation.session.id, identity,
          observation.questions, observation.materialRequirements,
        );
      } catch (error) {
        throw new AshbyAdapterFailure(
          "ASHBY_OBSERVATION_PERSIST_FAILED",
          "Application form observation could not be saved.", error,
        );
      }
    } catch (error) {
      try {
        await dependencies.client.markFailed(applicationId, preparation.session.id,
          safeInspectionFailureMessage(error), true, providerFailureCode(error));
      } catch { /* A lock transition may already have cancelled the session. */ }
      throw new Error("Application form inspection failed", { cause: error });
    } finally {
      await context?.close();
      await browser?.close();
    }
  } else if (preparation.session.state === "PREPARING_FIELDS") {
    const plan = await dependencies.client.createFieldPlan(applicationId, preparation.session.id);
    let browser: Browser | undefined;
    try {
      browser = await (dependencies.launchBrowser ?? (() => chromium.launch()))();
      const page = await browser.newPage();
      await page.goto(preparation.session.normalizedFormUrl);
      if (!adapter.canHandle(new URL(page.url()))) {
        throw new Error("Application form redirected outside the approved ATS");
      }
      const results = await adapter.prepareFields(page, plan.fields);
      await dependencies.client.recordFieldResults(applicationId, preparation.session.id, results);
    } catch {
      await dependencies.client.markFailed(applicationId, preparation.session.id,
        "Approved field preparation could not be completed", true);
      throw new Error("Approved field preparation failed");
    } finally {
      await browser?.close();
    }
  } else {
    throw new Error("Preparation must be explicitly resumed before worker execution");
  }
  return adapter.provider;
}

class AshbyAdapterFailure extends Error {
  constructor(readonly code: string, readonly safeUserMessage: string,
    cause: unknown) {
    super(code, { cause });
  }
}

async function validateInspectionAuthority(client: CareerOsClient, applicationId: number): Promise<void> {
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
  if (typeof error === "object" && error !== null && "safeUserMessage" in error
    && typeof error.safeUserMessage === "string") {
    return error.safeUserMessage;
  }
  return "Application form inspection could not be completed";
}

function providerFailureCode(error: unknown): string | null {
  if (typeof error === "object" && error !== null && "code" in error
    && typeof error.code === "string" && /^ASHBY_[A-Z_]+$/.test(error.code)) {
    return error.code;
  }
  return null;
}

export function defaultDependencies(baseUrl: string): WorkerDependencies {
  return {
    client: new CareerOsClient(baseUrl),
    adapters: [new AshbyAdapter()],
  };
}

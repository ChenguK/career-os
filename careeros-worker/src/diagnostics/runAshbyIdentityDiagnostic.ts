import { chromium, type Browser } from "playwright";

import { AshbyAdapter } from "../adapters/AshbyAdapter.js";
import type { CareerOsClient } from "../backend/CareerOsClient.js";
import {
  observeAshbyIdentityAmbiguity,
  type AshbyIdentityDiagnosticOptions,
  type AshbyIdentityDiagnosticReport,
} from "./AshbyIdentityAmbiguityDiagnostic.js";

export interface AshbyDiagnosticDependencies {
  client: Pick<CareerOsClient, "getPreparation">;
  launchBrowser?: () => Promise<Browser>;
  adapter?: AshbyAdapter;
}

export async function runAshbyIdentityDiagnostic(
  applicationId: number,
  externalIds: string[],
  dependencies: AshbyDiagnosticDependencies,
  options: AshbyIdentityDiagnosticOptions = {},
): Promise<AshbyIdentityDiagnosticReport> {
  const preparation = await dependencies.client.getPreparation(applicationId);
  const normalizedFormUrl = preparation.session?.normalizedFormUrl;
  if (!normalizedFormUrl) {
    throw new Error("Application does not have an observable form target");
  }
  const adapter = dependencies.adapter ?? new AshbyAdapter();
  if (!adapter.canHandle(new URL(normalizedFormUrl))) {
    throw new Error("Diagnostic target is not a supported Ashby URL");
  }
  let browser: Browser | undefined;
  let context: Awaited<ReturnType<Browser["newContext"]>> | undefined;
  try {
    browser = await (dependencies.launchBrowser ?? (() => chromium.launch()))();
    context = await browser.newContext();
    await context.route("**/*", async (route) => {
      const request = route.request();
      if (request.isNavigationRequest() && request.frame() === request.frame().page().mainFrame()) {
        let allowed = false;
        try {
          allowed = adapter.canHandle(new URL(request.url()));
        } catch {
          /* fail closed */
        }
        if (!allowed) {
          await route.abort("blockedbyclient");
          return;
        }
      }
      await route.continue();
    });
    const page = await context.newPage();
    await page.goto(normalizedFormUrl, { waitUntil: "domcontentloaded" });
    await adapter.openApplicationForm(page);
    if (!adapter.canHandle(new URL(page.url()))) {
      throw new Error("Diagnostic form redirected outside the approved ATS");
    }
    return await observeAshbyIdentityAmbiguity(page, externalIds, options);
  } finally {
    await context?.close();
    await browser?.close();
  }
}

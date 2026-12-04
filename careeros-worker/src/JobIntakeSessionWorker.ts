import {
  discoverBrowserJob,
  navigateBrowserJob,
  installJobIntakeGuard,
  readBrowserJob,
  type BrowserJob,
} from "./BrowserJobDiscovery.js";
import { launchEmployerBrowser } from "./EmployerBrowserLaunch.js";
import type { WorkerDependencies } from "./worker.js";

/** The same intake worker and supervised owner continue through applicant-controlled verification. */
export async function runJobIntakeSession(
  id: string,
  token: string,
  deps: WorkerDependencies,
  pollMs = 500,
) {
  const session = await deps.client.intakeWorker(id, token, "heartbeat");
  const source = session.url;
  const first = await discoverBrowserJob(source, () => launchEmployerBrowser(deps));
  await deps.client.intakeWorker(id, token, "observation", { observation: first });
  if (
    ![
      "VERIFICATION_REQUIRED",
      "POSSIBLE_VERIFICATION",
      "SIGN_IN_REQUIRED",
      "PAGE_INACCESSIBLE",
    ].includes(first.state)
  ) {
    return;
  }
  const browser = await launchEmployerBrowser(deps, { intakeId: id, token, pollMs });
  try {
    const context = await browser.newContext({ serviceWorkers: "block" });
    let human = true;
    const guard = await installJobIntakeGuard(context, source, () => human);
    const page = await context.newPage();
    const visibleObservation = await navigateBrowserJob(page, source, guard);
    await deps.client.intakeWorker(id, token, "observation", { observation: visibleObservation });
    if (
      ![
        "VERIFICATION_REQUIRED",
        "POSSIBLE_VERIFICATION",
        "SIGN_IN_REQUIRED",
        "PAGE_INACCESSIBLE",
      ].includes(visibleObservation.state)
    ) {
      return;
    }
    await deps.client.intakeWorker(id, token, "visible");
    const started = Date.now();
    for (;;) {
      if (Date.now() - started > 30 * 60_000) {
        throw new Error("Intake assistance expired");
      }
      if (page.isClosed() || !browser.isConnected()) {
        throw new Error("Intake browser unavailable");
      }
      const current = await deps.client.getIntakeSession(id);
      if (current.sessionId !== id || current.url !== source) {
        throw new Error("Intake ownership changed");
      }
      if (!current.active || current.command === "CANCEL") {
        return;
      }
      human = current.controllerPresent;
      if (current.command === "FOCUS") {
        await page.bringToFront();
        await deps.client.intakeWorker(id, token, "acknowledge", {
          commandVersion: current.commandVersion,
        });
      } else if (current.command === "HAND_BACK") {
        human = false;
        await deps.client.intakeWorker(id, token, "acknowledge", {
          commandVersion: current.commandVersion,
        });
        // No reload: inspect the exact applicant-assisted document and context.
        const currentUrl = new URL(page.url());
        if (currentUrl.protocol !== "https:" || currentUrl.origin !== new URL(source).origin) {
          throw new Error("Intake destination changed");
        }
        const observed: BrowserJob = await readBrowserJob(page, source);
        if (visibleObservation.diagnostic) {
          observed.diagnostic = {
            ...visibleObservation.diagnostic,
            ...observed.diagnostic,
            stage: "DOM",
            category: observed.state,
            httpStatus: null,
            ...guard.evidence(),
          };
        }
        await deps.client.intakeWorker(id, token, "observation", { observation: observed });
        if (
          ![
            "VERIFICATION_REQUIRED",
            "POSSIBLE_VERIFICATION",
            "SIGN_IN_REQUIRED",
            "PAGE_INACCESSIBLE",
          ].includes(observed.state)
        ) {
          return;
        }
        human = true;
      }
      await deps.client.intakeWorker(id, token, "heartbeat");
      await new Promise((resolve) => setTimeout(resolve, pollMs));
    }
  } finally {
    await browser.close();
  }
}

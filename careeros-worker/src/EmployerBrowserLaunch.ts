import { chromium, type Browser } from "playwright";
import type { WorkerDependencies } from "./worker.js";

/** The single visibility boundary. Background inspection has no controller prerequisite. */
export async function launchEmployerBrowser(
  deps: WorkerDependencies,
  visible?:
    | { applicationId: number; sessionId: string; pollMs?: number }
    | { intakeId: string; token: string; pollMs?: number },
): Promise<Browser> {
  if (visible && "intakeId" in visible) {
    await awaitOwnedController(
      {
        require: async () => {},
        session: () => deps.client.getIntakeSession(visible.intakeId),
        gate: async () => {
          const s = await deps.client.getIntakeSession(visible.intakeId);
          return { accepted: true, present: s.controllerPresent, launchClaimed: s.launchClaimed };
        },
        claim: () => deps.client.intakeWorker(visible.intakeId, visible.token, "claim"),
        heartbeat: () => deps.client.intakeWorker(visible.intakeId, visible.token, "heartbeat"),
      },
      true,
      visible.pollMs,
    );
  } else if (visible) {
    const { awaitSupervisedController } = await import("./continuousSessionWorker.js");
    await awaitSupervisedController(
      deps,
      visible.applicationId,
      visible.sessionId,
      true,
      visible.pollMs,
    );
  }
  return deps.launchBrowser
    ? deps.launchBrowser({ headless: !visible })
    : chromium.launch({ headless: !visible });
}

export async function awaitOwnedController(
  port: {
    require: () => Promise<unknown>;
    session: () => Promise<{ state: string; command?: string }>;
    gate: () => Promise<{ accepted: boolean; present: boolean; launchClaimed: boolean } | null>;
    claim: () => Promise<unknown>;
    heartbeat: () => Promise<unknown>;
  },
  beforeLaunch = false,
  pollMs = 500,
) {
  if (beforeLaunch) {
    await port.require();
  }
  for (;;) {
    const session = await port.session();
    if (["CANCELLED", "ENDED", "FAILED"].includes(session.state) || session.command === "CANCEL") {
      throw Object.assign(new Error("Supervised browser readiness was cancelled"), {
        terminalClassification: "EXPLICIT_CANCELLATION",
      });
    }
    const gate = await port.gate();
    if (beforeLaunch && gate?.launchClaimed) {
      throw Object.assign(new Error("An existing browser launch must not be repeated"), {
        terminalClassification: "BROWSER_ALREADY_LAUNCHED",
      });
    }
    if (gate?.accepted && gate.present) {
      if (beforeLaunch) {
        await port.claim();
      }
      return;
    }
    await port.heartbeat();
    await new Promise((resolve) => setTimeout(resolve, pollMs));
  }
}

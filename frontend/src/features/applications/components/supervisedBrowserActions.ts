import {
  createUserOwnedProject,
  recordHumanProviderHandBackIntent,
  reconcileCompletedHandBack,
  handBackHumanReviewTask,
  getHumanReviewTasks,
  type HumanReviewTask,
  type HumanReviewTransition,
} from "../api/applicationsApi";
import { getPreparationWorkflow } from "../../questions/questionsApi";
import { unresolvedHandbackMessage } from "./humanReviewMessages";
import {
  commandSupervisedBrowserSession,
  getSupervisedBrowserSession,
  type SupervisedBrowserSession,
} from "../api/applicationsApi";

/** A saved command is not evidence that the owned employer page was focused. */
export async function openSupervisedEmployerApplication(
  session: SupervisedBrowserSession | null,
  applicationId: number,
  taskId: number,
  timeoutMs = 8000,
  pollMs = 200,
): Promise<SupervisedBrowserSession> {
  if (!session) {
    throw new Error(
      "The employer browser is unavailable. Return to CareerOS to reopen the current application step.",
    );
  }
  const current = await getSupervisedBrowserSession(session.sessionId).catch(() => {
    throw new Error(
      "CareerOS could not reach this browser session. Return to CareerOS to check the current application step.",
    );
  });
  if (!current.active) {
    throw new Error(
      "This browser session has ended. Return to CareerOS to reopen the current application step. Your saved answers and documents are preserved.",
    );
  }
  if (current.applicationId !== applicationId) {
    throw new Error(
      "This browser belongs to another application. Return to CareerOS to open the correct step.",
    );
  }
  if (current.state === "INITIALIZED") {
    throw new Error(
      "The employer browser has not opened yet. Choose Yes, I’m Ready in this controller first.",
    );
  }
  const requested = await commandSupervisedBrowserSession(
    current.sessionId,
    applicationId,
    taskId,
    "focus",
  ).catch(() => {
    throw new Error(
      "CareerOS could not open the employer browser for this step. Return to CareerOS to check the current application.",
    );
  });
  const deadline = Date.now() + timeoutMs;
  do {
    const observed = await getSupervisedBrowserSession(current.sessionId).catch(() => {
      throw new Error(
        "CareerOS lost contact with this browser. Return to CareerOS to check the current step.",
      );
    });
    if (!observed.active) {
      throw new Error(
        "The employer browser closed. Return to CareerOS to reopen the current application step. Your saved work is preserved.",
      );
    }
    if (observed.command === "NONE" && observed.commandVersion === requested.commandVersion) {
      return observed;
    }
    await new Promise((resolve) => setTimeout(resolve, pollMs));
  } while (Date.now() < deadline);
  throw new Error(
    "The employer browser did not respond. Switch to its existing window if it is open, or return to CareerOS to check this step. No new browser was opened.",
  );
}

export type HandbackResult =
  | { kind: "ABORTED" }
  | { kind: "ATTACHMENT_REVIEW"; session: SupervisedBrowserSession; message: string }
  | { kind: "UNRESOLVED"; session: SupervisedBrowserSession; message: string }
  | {
      kind: "TRANSITION";
      session: SupervisedBrowserSession;
      transition: HumanReviewTransition;
      tasks: HumanReviewTask[];
    };

interface HandbackRequest {
  applicationId: number;
  task: HumanReviewTask;
  session: SupervisedBrowserSession | null;
  preparedReview: boolean;
  providerDisposition: "COMPLETED_DIRECTLY" | "INTENTIONALLY_LEFT_UNUSED";
  project?: Omit<Parameters<typeof createUserOwnedProject>[0], "sourceApplicationId">;
  signal: AbortSignal;
  pollMs?: number;
  maximumAttempts?: number;
}

/** Cancellation stops observation/reconciliation, never reverses an already saved browser command. */
export async function handBackOwnedBrowser(request: HandbackRequest): Promise<HandbackResult> {
  const { applicationId, task, session, signal } = request;
  const aborted = (): HandbackResult => ({ kind: "ABORTED" });
  if (signal.aborted) {
    return aborted();
  }
  if (!session?.active) {
    throw new Error(
      "Prepared browser unavailable; Hand Back cannot safely target a different page.",
    );
  }
  if (session.applicationId !== applicationId || task.applicationId !== applicationId) {
    throw new Error("This review does not belong to the current application.");
  }
  if (
    task.preparationSessionId != null &&
    task.preparationSessionId !== session.preparationSessionId
  ) {
    throw new Error("This review belongs to a different preparation session.");
  }
  if (task.taskKind === "PROVIDER_INTERACTION" && !request.preparedReview) {
    if (request.project) {
      await createUserOwnedProject({ ...request.project, sourceApplicationId: applicationId });
    }
    if (signal.aborted) {
      return aborted();
    }
    await recordHumanProviderHandBackIntent(applicationId, task.id, request.providerDisposition);
  }
  if (signal.aborted) {
    return aborted();
  }
  await commandSupervisedBrowserSession(session.sessionId, applicationId, task.id, "hand-back");
  if (signal.aborted) {
    return aborted();
  }
  let observed = session;
  for (let attempt = 0; attempt < (request.maximumAttempts ?? 60); attempt++) {
    await handbackPause(request.pollMs ?? 500, signal);
    if (signal.aborted) {
      return aborted();
    }
    observed = await getSupervisedBrowserSession(session.sessionId);
    if (signal.aborted) {
      return aborted();
    }
    if (
      observed.sessionId !== session.sessionId ||
      observed.applicationId !== applicationId ||
      observed.preparationSessionId !== session.preparationSessionId
    ) {
      throw new Error("The owned browser session changed. Return to CareerOS to check this step.");
    }
    if (observed.state === "FAILED" || observed.state === "CANCELLED") {
      return {
        kind: "UNRESOLVED",
        session: observed,
        message:
          "Application revalidation ended; the Human Review task remains open unless the application was manually submitted.",
      };
    }
    if (
      observed.state === "ENDED" ||
      (observed.state === "WAITING_FOR_HUMAN" &&
        observed.command === "NONE" &&
        observed.commandVersion > session.commandVersion)
    ) {
      break;
    }
  }
  if (
    observed.state === "WAITING_FOR_HUMAN" &&
    observed.command === "NONE" &&
    observed.commandVersion > session.commandVersion &&
    task.externalControlId === "CAREEROS_ATTACHMENT_CHECK"
  ) {
    return {
      kind: "ATTACHMENT_REVIEW",
      session: observed,
      message:
        "Required answers checked. Verify the attachments before any new upload or submission.",
    };
  }
  if (observed.state !== "ENDED") {
    return {
      kind: "UNRESOLVED",
      session: observed,
      message: unresolvedHandbackMessage(observed.reviewBlocker),
    };
  }
  if (task.compactStatus === "QUESTION") {
    const workflow = await getPreparationWorkflow(applicationId);
    if (signal.aborted) {
      return aborted();
    }
    if (workflow.needsInputCount > 0 || workflow.humanRequests.length > 0) {
      return {
        kind: "UNRESOLVED",
        session: observed,
        message: unresolvedHandbackMessage("REQUIRED_FIELD"),
      };
    }
  }
  const transition = request.preparedReview
    ? await reconcileCompletedHandBack(applicationId, task.id)
    : await handBackHumanReviewTask(applicationId, task.id, false);
  if (signal.aborted) {
    return aborted();
  }
  const tasks = await getHumanReviewTasks(applicationId);
  return signal.aborted ? aborted() : { kind: "TRANSITION", session: observed, transition, tasks };
}

function handbackPause(ms: number, signal: AbortSignal): Promise<void> {
  return new Promise((resolve) => {
    if (signal.aborted) {
      resolve();
      return;
    }
    const finish = () => {
      clearTimeout(timer);
      signal.removeEventListener("abort", finish);
      resolve();
    };
    const timer = setTimeout(finish, ms);
    signal.addEventListener("abort", finish, { once: true });
  });
}

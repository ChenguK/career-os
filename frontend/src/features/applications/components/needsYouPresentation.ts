import type { HumanReviewTask } from "../api/applicationsApi";
const supported = new Set(["CAPTCHA", "QUESTION", "REVIEW", "MANUAL"]);
export type NeedsYouPresentationReason = "USER_CLICK" | "USER_PRESENCE_CHECK";
export function presentNeedsYouTask(task: HumanReviewTask, reason: NeedsYouPresentationReason) {
  if (
    !Number.isSafeInteger(task.id) ||
    task.id <= 0 ||
    !Number.isSafeInteger(task.applicationId) ||
    task.applicationId <= 0 ||
    task.state === "RESOLVED" ||
    !supported.has(task.compactStatus)
  ) {
    return null;
  }
  if (reason !== "USER_CLICK" && reason !== "USER_PRESENCE_CHECK") {
    return null;
  }
  return openCompanion(
    `/human-review-controller?applicationId=${task.applicationId}&taskId=${task.id}`,
  );
}

// An execution outcome is a canonical activity even when no human task was needed.
export function presentExecutionActivity(
  applicationId: number,
  reason: NeedsYouPresentationReason,
) {
  if (!Number.isSafeInteger(applicationId) || applicationId <= 0 || reason !== "USER_CLICK") {
    return null;
  }
  return openCompanion(
    `/human-review-controller?applicationId=${applicationId}&activity=preparation`,
  );
}
function openCompanion(url: string): Window | null {
  let controller: Window | null;
  try {
    controller = window.open(url, "careeros-human-review", "popup,width=420,height=680");
  } catch {
    return null;
  }
  if (!controller || controller.closed) {
    return null;
  }
  try {
    controller.focus?.();
  } catch {
    /* A focus restriction never establishes controller readiness. */
  }
  return controller;
}

// The controller is a companion window; returning must never replace its document.
export const CAREEROS_MAIN_WINDOW = "careeros-main";
export function registerCareerOSMainWindow() {
  if (!window.name || window.name === CAREEROS_MAIN_WINDOW) {
    window.name = CAREEROS_MAIN_WINDOW;
  }
}
export function returnToCareerOS(): boolean {
  try {
    const main = window.opener;
    if (
      main &&
      main !== window &&
      !main.closed &&
      main.location.origin === window.location.origin &&
      main.location.pathname !== "/human-review-controller"
    ) {
      main.focus();
      main.postMessage({ type: "CAREEROS_HUMAN_REVIEW_UPDATED" }, window.location.origin);
      return main.document.hasFocus();
    }
  } catch {
    /* The opener can be severed or inaccessible under browser isolation. */
  }
  try {
    const main = window.open("", CAREEROS_MAIN_WINDOW);
    if (!main || main === window) {
      return false;
    }
    // Reuse an existing named tab without reloading or discarding its unsaved work.
    if (main.location.href === "about:blank") {
      main.location.replace("/applications");
    } else if (
      main.location.origin !== window.location.origin ||
      main.location.pathname === "/human-review-controller"
    ) {
      return false;
    }
    main.focus();
    return main.document.hasFocus();
  } catch {
    /* Keep the controller intact and offer an explicit link below. */
  }
  return false;
}

export type ApplicationActionResult = {
  kind:
    "INLINE_EDITOR" | "COMPANION" | "EMPLOYER_BROWSER" | "ALREADY_OPEN" | "UNAVAILABLE" | "FAILED";
  message?: string;
  fallbackUrl?: string;
};
export type ApplicationActionOutcome = ApplicationActionResult | string | void;
export function applicationActionFeedback(result: ApplicationActionOutcome): {
  message: string;
  failed: boolean;
} {
  if (typeof result === "string") {
    return { message: result, failed: true };
  }
  if (!result) {
    return {
      message:
        "CareerOS couldn't confirm that this step opened. Return to the current application to check it.",
      failed: true,
    };
  }
  const messages = {
    INLINE_EDITOR: "Application editor opened.",
    COMPANION: "CareerOS companion window opened.",
    EMPLOYER_BROWSER: "Return to the employer browser to continue.",
    ALREADY_OPEN: "The current task is already open.",
    UNAVAILABLE: "This action is currently unavailable. Review the current application step.",
    FAILED: "CareerOS couldn't open this step.",
  };
  return {
    message: result.message ?? messages[result.kind],
    failed: result.kind === "UNAVAILABLE" || result.kind === "FAILED",
  };
}

/** Shared applicant wording; task and action authority still come from the backend projection. */
export function currentAssistance(kind: string | null | undefined, reason?: string | null) {
  const labels: Record<string, string> = {
    INSPECTION_SIGN_IN: "Sign in to the employer",
    INSPECTION_VERIFICATION: "Complete employer verification",
    INSPECTION_ASSISTANCE: "Review the employer application",
    INSPECTION_CONTROL: "Review application question",
    PROVIDER_INTERACTION: "Review application question",
    APPLICATION_QUESTIONS: "Review application questions",
  };
  const title = labels[kind ?? ""];
  return title
    ? {
        title,
        message:
          reason && reason !== title
            ? reason
            : "Complete the requested step, then return control to CareerOS.",
      }
    : null;
}

export function presentIntakeActivity(id: string): Window | null {
  return /^[a-f0-9-]{36}$/.test(id)
    ? openCompanion(`/human-review-controller?intakeId=${encodeURIComponent(id)}`)
    : null;
}

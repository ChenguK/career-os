import type { Page } from "playwright";
import type { HumanChallengeState } from "./adapters/AtsAdapter.js";

export type BrowserCondition =
  | "AVAILABLE"
  | "VERIFICATION"
  | "POSSIBLE_VERIFICATION"
  | "AUTHENTICATION"
  | "INVALID_DESTINATION"
  | "IDENTITY_MISMATCH"
  | "CLOSED"
  | "NAVIGATION_FAILED"
  | "NAVIGATION_TIMEOUT"
  | "DISCONNECTED"
  | "RESTRICTED"
  | "UNRECOGNIZED"
  | "INSPECTION_FAILED";
export interface BrowserObservation {
  condition: BrowserCondition;
  signals: string[];
  visibleChallengeFrames: number;
}
export interface BrowserObservationContext {
  navigationStatus?: number;
  destinationMismatch?: boolean;
  failure?: "NAVIGATION_FAILED" | "NAVIGATION_TIMEOUT" | "RESTRICTED" | "INSPECTION_FAILED";
}

/** Public, visible structure only. Never reads cookies, credentials, or challenge tokens. */
export async function observeBrowser(
  page: Page,
  context: BrowserObservationContext = {},
): Promise<BrowserObservation> {
  const result = (
    condition: BrowserCondition,
    signals: string[] = [],
    frames = 0,
  ): BrowserObservation => ({ condition, signals, visibleChallengeFrames: Math.min(frames, 2000) });
  if (page.isClosed() || !page.context().browser()?.isConnected()) {
    return result("DISCONNECTED");
  }
  try {
    const dom = await page.evaluate(() => {
      const visible = (element: Element): boolean => {
        const box = element.getBoundingClientRect();
        if (box.width <= 0 || box.height <= 0) {
          return false;
        }
        for (let node: Element | null = element; node; node = node.parentElement) {
          const style = getComputedStyle(node);
          if (style.display === "none" || style.visibility === "hidden" || style.opacity === "0") {
            return false;
          }
        }
        return true;
      };
      const shown = (selector: string) => [...document.querySelectorAll(selector)].filter(visible);
      const frameHints = shown("iframe")
        .map((frame) => {
          const url = new URL(frame.getAttribute("src") || "about:blank", location.href);
          const knownOrigin =
            (/(^|\.)(google\.com|recaptcha\.net|hcaptcha\.com)$/.test(url.hostname) &&
              /captcha/.test(url.pathname + url.hostname)) ||
            url.hostname === "challenges.cloudflare.com";
          const label = frame.getAttribute("title") || frame.getAttribute("aria-label") || "";
          return knownOrigin || /captcha|verification challenge|security challenge/i.test(label);
        })
        .filter(Boolean).length;
      const headings = shown('h1,h2,[role="heading"]').map((node) => node.textContent || "");
      const interstitial =
        (/just a moment|security verification/i.test(document.title) &&
          shown("#challenge-stage,[data-verification-interstitial]").length > 0) ||
        headings.some((text) =>
          /verify (you are|that you are|you're) human|checking your browser|performing security verification|just a moment/i.test(
            text,
          ),
        );
      const possible = headings.some((text) =>
        /security check|verification required|verify your identity/i.test(text),
      );
      const signIn =
        shown('input[type="password"]').length > 0 ||
        shown('form button,form input[type="submit"]').some((node) =>
          /^(sign in|log in)$/i.test((node.textContent || node.getAttribute("value") || "").trim()),
        );
      const widget = shown("[data-captcha-challenge]").length > 0;
      const closed = headings.some((text) =>
        /^(this (job|position) is no longer accepting applications|this (job|position) has been closed|position closed|job closed)[.!]?$/i.test(
          text.trim(),
        ),
      );
      const form = shown('form,input:not([type="hidden"]),textarea,select').length > 0;
      return { frameHints, interstitial, possible, signIn, widget, closed, form };
    });
    if (dom.frameHints || dom.widget) {
      // Inspect accessible frame state, not hidden response/token inputs. A solved widget
      // may remain mounted; its mere presence must not hold automation indefinitely.
      let solvedFrames = 0;
      for (const frame of page.frames()) {
        if (frame === page.mainFrame()) {
          continue;
        }
        const iframe = await frame.frameElement().catch(() => null);
        if (!iframe || !(await iframe.isVisible())) {
          continue;
        }
        const url = new URL(frame.url());
        if (
          !/(^|\.)(google\.com|recaptcha\.net|hcaptcha\.com|challenges\.cloudflare\.com)$/.test(
            url.hostname,
          )
        ) {
          continue;
        }
        const anchorChecked = await frame
          .getByRole("checkbox", {
            name: /^(i(?:'m| am) not a robot|i am human|verify you are human|verified)$/i,
          })
          .and(frame.locator('[aria-checked="true"]'))
          .first()
          .isVisible()
          .catch(() => false);
        // A selected image/grid cell is not a completed verification checkbox.
        const providerComplete = await frame
          .locator('.recaptcha-checkbox-checked,[data-verification-state="complete"]')
          .first()
          .isVisible()
          .catch(() => false);
        const checked = anchorChecked || providerComplete;
        const success = await frame
          .locator('[role="status"],[aria-live],.success-text')
          .filter({
            hasText: /^\s*(success!?|verification (complete|successful)|you are verified)\s*$/i,
          })
          .first()
          .isVisible()
          .catch(() => false);
        const solved = checked || success;
        if (solved) {
          solvedFrames++;
        }
      }
      if (dom.widget || solvedFrames < dom.frameHints) {
        return result("VERIFICATION", ["VISIBLE_CHALLENGE_WIDGET"], dom.frameHints);
      }
    }
    if (dom.interstitial) {
      return result("VERIFICATION", ["VISIBLE_VERIFICATION_INTERSTITIAL"]);
    }
    if (dom.possible) {
      return result("POSSIBLE_VERIFICATION", ["AMBIGUOUS_VERIFICATION_HEADING"]);
    }
    if (dom.signIn) {
      return result("AUTHENTICATION", ["VISIBLE_AUTHENTICATION_FORM"]);
    }
    if (dom.closed) {
      return result("CLOSED", ["VISIBLE_CLOSED_LISTING"]);
    }
    if (context.destinationMismatch) {
      return result("IDENTITY_MISMATCH", ["VERIFIED_DESTINATION_MISMATCH"]);
    }
    if (context.navigationStatus === 404 || context.navigationStatus === 410) {
      return result("INVALID_DESTINATION", ["NAVIGATION_NOT_FOUND"]);
    }
    if (context.failure) {
      return result(context.failure);
    }
    if (context.navigationStatus && context.navigationStatus >= 400) {
      return result("NAVIGATION_FAILED", ["HTTP_ERROR_WITHOUT_CHALLENGE_EVIDENCE"]);
    }
    return result(dom.form ? "AVAILABLE" : "UNRECOGNIZED");
  } catch {
    return result(
      page.isClosed() || !page.context().browser()?.isConnected()
        ? "DISCONNECTED"
        : "INSPECTION_FAILED",
      ["BROWSER_EVIDENCE_UNAVAILABLE"],
    );
  }
}

export async function inspectSharedHumanChallenge(page: Page): Promise<HumanChallengeState> {
  const { condition } = await observeBrowser(page);
  if (condition === "VERIFICATION" || condition === "AUTHENTICATION") {
    return "HUMAN_CHALLENGE_PRESENT";
  }
  if (
    condition === "POSSIBLE_VERIFICATION" ||
    condition === "DISCONNECTED" ||
    condition === "INSPECTION_FAILED"
  ) {
    return "HUMAN_CHALLENGE_STATE_INDETERMINATE";
  }
  return "NO_HUMAN_CHALLENGE";
}

/** Narrow authentication and challenge destinations observed during read-only assistance. */
export async function inspectionLoginAction(page: Page): Promise<string | null> {
  const login = page.locator('form:has(input[type="password"]):visible');
  if (
    (await login.count()) !== 1 ||
    (await login.getByRole("button", { name: /^(sign in|log in)$/i }).count()) !== 1 ||
    (await login.locator('input[type="file"],textarea,select').count()) > 0
  ) {
    return null;
  }
  const action = new URL((await login.getAttribute("action")) || page.url(), page.url());
  return action.protocol === "https:" &&
    !action.username &&
    !action.password &&
    action.origin === new URL(page.url()).origin
    ? action.href
    : null;
}
export function inspectionChallengeOrigin(value: string): string | null {
  const url = new URL(value);
  const vendor =
    url.hostname === "hcaptcha.com" ||
    url.hostname.endsWith(".hcaptcha.com") ||
    (["www.google.com", "www.recaptcha.net", "recaptcha.net"].includes(url.hostname) &&
      url.pathname.startsWith("/recaptcha/")) ||
    url.hostname === "challenges.cloudflare.com";
  return vendor && url.protocol === "https:" && !url.username && !url.password ? url.origin : null;
}

import { lookup } from "node:dns/promises";
import { createHash } from "node:crypto";
import { request as httpsRequest } from "node:https";
import { isIP } from "node:net";
import { chromium, type Browser, type Page, type BrowserContext } from "playwright";
import {
  observeBrowser,
  inspectionLoginAction,
  inspectionChallengeOrigin,
} from "./BrowserObservation.js";
import { readOnlyRequestAllowed } from "./providerFormInspectionWorker.js";

export function publicJobUrl(value: string): URL {
  const u = new URL(value);
  if (
    u.protocol !== "https:" ||
    u.username ||
    u.password ||
    u.port ||
    u.hostname === "localhost" ||
    u.hostname.endsWith(".localhost") ||
    isIP(u.hostname.replaceAll("[", "").replaceAll("]", ""))
  ) {
    throw new Error("UNSAFE_URL");
  }
  u.hash = "";
  return u;
}
export function publicJobAddress(address: string): boolean {
  if (isIP(address) !== 4) {
    return false;
  } // IPv6-only destinations remain unavailable until the existing network guard supports them.
  const [a, b] = address.split(".").map(Number);
  return (
    a !== 0 &&
    a !== 10 &&
    a !== 127 &&
    a < 224 &&
    !(a === 169 && b === 254) &&
    !(a === 172 && b >= 16 && b <= 31) &&
    !(a === 192 && (b === 168 || b === 0)) &&
    !(a === 100 && b >= 64 && b <= 127) &&
    !(a === 198 && (b === 18 || b === 19 || b === 51)) &&
    !(a === 203 && b === 0)
  );
}
export interface IntakeDiagnostic {
  stage: string;
  category: string;
  code: string | null;
  httpStatus: number | null;
  urlIdentity: string;
}
export interface BrowserJob {
  diagnostic?: IntakeDiagnostic;
  state: string;
  sourceUrl: string;
  postingUrl: string | null;
  title: string | null;
  company: string | null;
  text: string | null;
  location: string | null;
  method: string;
  missing: string[];
}
/** Visible/structured job facts only. No profile, cookies, saved answers or execution client. */
export async function readBrowserJob(page: Page, sourceUrl: string): Promise<BrowserJob> {
  const observation = await observeBrowser(page);
  const base = {
    sourceUrl,
    postingUrl: page.url(),
    title: null,
    company: null,
    text: null,
    location: null,
    method: "BROWSER_VISIBLE",
    missing: [],
  };
  if (observation.condition === "CLOSED") {
    return { ...base, state: "POSTING_UNAVAILABLE" };
  }
  if (observation.condition === "INVALID_DESTINATION") {
    return { ...base, state: "MISSING_JOB_IDENTITY" };
  }
  const assistance = ["VERIFICATION", "POSSIBLE_VERIFICATION", "AUTHENTICATION"].includes(
    observation.condition,
  )
    ? observation.condition === "AUTHENTICATION"
      ? "SIGN_IN_REQUIRED"
      : observation.condition === "POSSIBLE_VERIFICATION"
        ? "POSSIBLE_VERIFICATION"
        : "VERIFICATION_REQUIRED"
    : null;
  // An access interstitial heading is evidence about access, never a job title.
  const accessDenied = await page
    .locator("h1")
    .filter({
      hasText:
        /^\s*(request blocked|access denied|access forbidden|forbidden|you have been blocked)\s*[.!]?\s*$/i,
    })
    .isVisible()
    .catch(() => false);
  if (accessDenied) {
    return { ...base, state: assistance ?? "PAGE_INACCESSIBLE" };
  }
  const result = await page.evaluate(
    ({ sourceUrl }) => {
      const visible = (e: Element) =>
        e.getClientRects().length > 0 && getComputedStyle(e).visibility !== "hidden";
      const nodes: Record<string, unknown>[] = [];
      for (const e of document.querySelectorAll('script[type="application/ld+json"]')) {
        try {
          const visit = (v: unknown) => {
            if (Array.isArray(v)) {
              v.forEach(visit);
              return;
            }
            if (v && typeof v === "object") {
              const o = v as Record<string, unknown>;
              if (
                o["@type"] === "JobPosting" ||
                (Array.isArray(o["@type"]) && o["@type"].includes("JobPosting"))
              ) {
                nodes.push(o);
              }
              if (o["@graph"]) {
                visit(o["@graph"]);
              }
            }
          };
          visit(JSON.parse(e.textContent ?? ""));
        } catch {
          /* Invalid metadata cannot establish facts. */
        }
      }
      const str = (v: unknown) => (typeof v === "string" ? v.trim() : null);
      const metadata = nodes.length === 1 ? nodes[0] : undefined;
      const headings = [...document.querySelectorAll("h1")].filter(visible);
      const title = headings.length === 1 ? (headings[0].textContent?.trim() ?? null) : null;
      const employer = [
        ...document.querySelectorAll('[itemprop="hiringOrganization"],[data-company-name]'),
      ].filter(visible);
      const org = metadata?.hiringOrganization as { name?: unknown } | undefined;
      const company =
        employer.length === 1 ? (employer[0].textContent?.trim() ?? null) : str(org?.name);
      const descriptions = [
        ...document.querySelectorAll(
          '[itemprop="description"],#jobDescriptionText,.job-description,[data-job-description]',
        ),
      ].filter(visible);
      // Metadata may select an exact visible passage; it cannot introduce hidden factual content.
      const plain = (html: string) => {
        const element = document.createElement("div");
        element.innerHTML = html;
        return element.textContent?.replace(/\s+/g, " ").trim() ?? "";
      };
      const content = (document.querySelector("main") ?? document.body).innerText
        .replace(/\s+/g, " ")
        .trim();
      const structured = str(metadata?.description);
      const candidate = structured ? plain(structured) : null;
      const text =
        descriptions.length === 1
          ? (descriptions[0] as HTMLElement).innerText.trim()
          : candidate && content.includes(candidate)
            ? candidate
            : null;
      const locations = [
        ...document.querySelectorAll('[itemprop="jobLocation"],[data-job-location]'),
      ].filter(visible);
      const location = locations.length === 1 ? (locations[0].textContent?.trim() ?? null) : null;
      const missing = [
        !title ? "Job title" : null,
        !company ? "Employer" : null,
        !text || text.length < 100 ? "Job description" : null,
      ].filter((v): v is string => !!v);
      const search =
        !!document.querySelector('[itemtype*="SearchResultsPage"], [data-job-search-results]') ||
        nodes.length > 1 ||
        headings.length > 1;
      return {
        state: search
          ? "MISSING_JOB_IDENTITY"
          : missing.length
            ? "INFORMATION_INCOMPLETE"
            : "DISCOVERED",
        sourceUrl,
        postingUrl: locationHref(),
        title,
        company,
        text: text?.slice(0, 200000) ?? null,
        location,
        method: metadata ? "BROWSER_STRUCTURED_VISIBLE" : "BROWSER_VISIBLE",
        missing,
      };
      function locationHref() {
        return window.location.href;
      }
    },
    { sourceUrl },
  );
  const diagnostic = {
    stage: "DOM",
    category: assistance ?? result.state,
    code: null,
    httpStatus: null,
    urlIdentity: createHash("sha256").update(sourceUrl).digest("hex"),
    challengeFrameCount: observation.visibleChallengeFrames,
    scriptElementCount: await page.locator("script").count(),
  };
  if (
    assistance &&
    result.title &&
    /^(?:additional\s+)?verification required[.!]?$/i.test(result.title)
  ) {
    return {
      ...result,
      diagnostic,
      state: assistance,
      title: null,
      missing: [...new Set([...result.missing, "Job title"])],
    };
  }
  return assistance ? { ...result, diagnostic, state: assistance } : { ...result, diagnostic };
}
/** Socket lookup always uses the already validated address, including Node 22 all-address requests. */
export const pinnedJobLookup =
  (address: string): NonNullable<import("node:https").RequestOptions["lookup"]> =>
  (_host, options, callback) => {
    if (options.all) {
      callback(null, [{ address, family: 4 }]);
    } else {
      callback(null, address, 4);
    }
  };
export function intakeFailure(error: unknown): { category: string; code: string | null } {
  const value = error as { code?: unknown; name?: string };
  const code =
    typeof value?.code === "string" && /^[A-Z0-9_]{3,64}$/.test(value.code) ? value.code : null;
  const category =
    code && ["ENOTFOUND", "EAI_AGAIN"].includes(code)
      ? "DNS_FAILURE"
      : code && /TLS|CERT|SSL|EPROTO|VERIFY_LEAF|SELF_SIGNED/.test(code)
        ? "TLS_FAILURE"
        : code === "ETIMEDOUT" || value?.name === "TimeoutError"
          ? "NAVIGATION_TIMEOUT"
          : code &&
              ["ECONNREFUSED", "ECONNRESET", "ENETUNREACH", "EHOSTUNREACH", "EPIPE"].includes(code)
            ? "CONNECTION_FAILURE"
            : "NAVIGATION_FAILED";
  return { category, code };
}
/** Shared navigation and evidence classification for background and applicant-visible intake. */
export async function navigateBrowserJob(
  page: Page,
  url: string,
  guard: {
    failure: () => { category: string; code: string | null } | undefined;
    restricted: () => boolean;
    evidence?: () => Record<string, string | number>;
  },
): Promise<BrowserJob> {
  const initial = publicJobUrl(url);
  let response: import("playwright").Response | null = null;
  let failure: { category: string; code: string | null } | undefined;
  try {
    response = await page.goto(initial.href, { waitUntil: "domcontentloaded", timeout: 20000 });
  } catch (error) {
    failure = intakeFailure(error);
  }
  failure = guard.failure() ?? failure;
  const available = await page
    .evaluate(() => location.protocol === "https:" && !!document.body?.innerText.trim())
    .catch(() => false);
  const diagnostic = (
    category: string,
    httpStatus: number | null = response?.status() ?? null,
  ): IntakeDiagnostic => ({
    stage: category === "DNS_FAILURE" ? "DNS" : category === "TLS_FAILURE" ? "TLS" : "NAVIGATION",
    category,
    code: failure?.code ?? null,
    httpStatus,
    urlIdentity: createHash("sha256").update(initial.href).digest("hex"),
    ...guard.evidence?.(),
  });
  if (!available) {
    const state = guard.restricted()
      ? "UNSAFE_DESTINATION"
      : (failure?.category ?? "NAVIGATION_FAILED");
    return {
      state,
      sourceUrl: url,
      postingUrl: page.url().startsWith("https:") ? page.url() : null,
      title: null,
      company: null,
      text: null,
      location: null,
      method: "BROWSER_VISIBLE",
      missing: [],
      diagnostic: diagnostic(state),
    };
  }
  const observed = await readBrowserJob(page, url),
    status = response?.status() ?? null;
  if (
    ["VERIFICATION_REQUIRED", "POSSIBLE_VERIFICATION", "SIGN_IN_REQUIRED"].includes(observed.state)
  ) {
    return { ...observed, diagnostic: { ...observed.diagnostic, ...diagnostic(observed.state) } };
  }
  if (status === 404 || status === 410) {
    return {
      ...observed,
      state: "POSTING_UNAVAILABLE",
      diagnostic: { ...observed.diagnostic, ...diagnostic("HTTP_ERROR") },
    };
  }
  if (status && status >= 400) {
    return {
      ...observed,
      state: "PAGE_INACCESSIBLE",
      diagnostic: { ...observed.diagnostic, ...diagnostic("HTTP_ERROR") },
    };
  }
  if (failure) {
    return {
      ...observed,
      state: failure.category,
      diagnostic: { ...observed.diagnostic, ...diagnostic(failure.category) },
    };
  }
  return { ...observed, diagnostic: { ...observed.diagnostic, ...diagnostic(observed.state) } };
}
export async function discoverBrowserJob(
  url: string,
  launch: () => Promise<Browser> = () => chromium.launch(),
): Promise<BrowserJob> {
  const initial = publicJobUrl(url);
  let browser: Browser | undefined;
  try {
    browser = await launch();
    const context = await browser.newContext({ serviceWorkers: "block", acceptDownloads: false });
    const guard = await installJobIntakeGuard(context, initial.href);
    return await navigateBrowserJob(await context.newPage(), url, guard);
  } catch (error) {
    const failure = intakeFailure(error),
      state = browser ? failure.category : "BROWSER_UNAVAILABLE";
    return {
      state,
      sourceUrl: url,
      postingUrl: null,
      title: null,
      company: null,
      text: null,
      location: null,
      method: "BROWSER_VISIBLE",
      missing: [],
      diagnostic: {
        stage: "NAVIGATION",
        category: state,
        code: failure.code,
        httpStatus: null,
        urlIdentity: createHash("sha256").update(initial.href).digest("hex"),
      },
    };
  } finally {
    await browser?.close();
  }
}

/** Shared guarded transport for background and retained intake; human POST scope is verification/sign-in only. */
export async function installJobIntakeGuard(
  context: BrowserContext,
  initial: string,
  applicantControlled: () => boolean = () => false,
) {
  let navigations = 0,
    restricted = false;
  let failure: { category: string; code: string | null } | undefined;
  const evidence: Record<string, string | number> = {
    blockedRequestCount: 0,
    failedResourceCount: 0,
    httpRejectedCount: 0,
    scriptRequestCount: 0,
    scriptErrorCount: 0,
  };
  context.on?.("page", (page) =>
    page.on("pageerror", (error) => {
      evidence.scriptErrorCount = Number(evidence.scriptErrorCount) + 1;
      evidence.lastScriptError = error.name
        .toUpperCase()
        .replace(/[^A-Z0-9_]/g, "")
        .slice(0, 64);
    }),
  );
  const blocked = (reason: string, r: import("playwright").Request) => {
    evidence.blockedRequestCount = Number(evidence.blockedRequestCount) + 1;
    evidence.lastBlockedReason = reason;
    evidence.lastBlockedResource = r.resourceType().toUpperCase();
    evidence.lastBlockedMethod = r.method();
    evidence.lastBlockedOrigin = new URL(r.url()).origin;
  };
  await context.routeWebSocket("**/*", (socket) => socket.close());
  await context.route("**/*", async (route) => {
    const r = route.request();
    const main = r.isNavigationRequest() && r.frame() === r.frame().page().mainFrame();
    if (r.resourceType() === "script") {
      evidence.scriptRequestCount = Number(evidence.scriptRequestCount) + 1;
    }
    try {
      let destination: URL;
      try {
        destination = publicJobUrl(r.url());
      } catch {
        restricted = true;
        return route.abort();
      }
      const manual = applicantControlled();
      let login = false;
      try {
        login =
          manual &&
          main &&
          r.method() === "POST" &&
          (await inspectionLoginAction(r.frame().page())) === r.url();
      } catch {
        /* Unassociated requests cannot receive login permission. */
      }
      const challenge = manual && inspectionChallengeOrigin(r.url()) !== null;
      if (!readOnlyRequestAllowed(r) && !(r.method() === "POST" && (login || challenge))) {
        blocked("READ_ONLY_POLICY", r);
        return route.abort();
      }
      if (main && manual && destination.origin !== new URL(initial).origin && !r.redirectedFrom()) {
        blocked("DESTINATION_SCOPE", r);
        return route.abort();
      }
      if (["websocket", "eventsource"].includes(r.resourceType())) {
        blocked("STREAM_NOT_SUPPORTED", r);
        return route.abort();
      }
      if (main && ++navigations > 5) {
        restricted = true;
        return route.abort();
      }
      const addresses = await lookup(destination.hostname, { all: true, family: 4 });
      if (!addresses.length || addresses.some((a) => !publicJobAddress(a.address))) {
        restricted = true;
        return route.abort();
      }
      const awaitedCookies = manual
        ? (await context.cookies(destination.href)).map((c) => c.name + "=" + c.value).join("; ")
        : "";
      const result = await new Promise<{
        status: number;
        headers: Record<string, string>;
        body: Buffer;
      }>((resolve, reject) => {
        const payload = r.method() === "POST" ? r.postDataBuffer() : null;
        if (payload && payload.length > 4_000_000) {
          reject(new Error("Request limit"));
          return;
        }
        const headers: Record<string, string> = { Accept: "text/html,application/json,*/*;q=0.5" };
        if (manual) {
          const cookies = awaitedCookies;
          if (cookies) {
            headers.Cookie = cookies;
          }
          for (const key of ["content-type", "origin", "referer", "user-agent"]) {
            const value = r.headers()[key];
            if (value) {
              headers[key] = value;
            }
          }
        }
        const req = httpsRequest(
          destination,
          {
            method: r.method(),
            headers,
            lookup: pinnedJobLookup(addresses[0].address),
            timeout: 10000,
          },
          (response) => {
            const chunks: Buffer[] = [];
            let size = 0;
            response.on("data", (chunk: Buffer) => {
              size += chunk.length;
              if (size > 4_000_000) {
                response.destroy();
                reject(Object.assign(new Error("Response limit"), { code: "RESPONSE_TOO_LARGE" }));
              } else {
                chunks.push(chunk);
              }
            });
            response.on("error", reject);
            response.on("end", () => {
              const headers: Record<string, string> = {};
              for (const key of ["content-type", "location"]) {
                if (typeof response.headers[key] === "string") {
                  headers[key] = response.headers[key]!;
                }
              }
              if (manual && response.headers["set-cookie"]) {
                headers["set-cookie"] = response.headers["set-cookie"].join("\n");
              }
              resolve({ status: response.statusCode ?? 502, headers, body: Buffer.concat(chunks) });
            });
          },
        );
        req.on("timeout", () =>
          req.destroy(Object.assign(new Error("Navigation timeout"), { code: "ETIMEDOUT" })),
        );
        req.on("error", reject);
        req.end(payload ?? undefined);
      });
      if (result.status >= 400) {
        evidence.httpRejectedCount = Number(evidence.httpRejectedCount) + 1;
        evidence.lastHttpRejectedResource = r.resourceType().toUpperCase();
        evidence.lastHttpRejectedStatus = result.status;
      }
      await route.fulfill(result);
    } catch (error) {
      const detail = intakeFailure(error);
      evidence.failedResourceCount = Number(evidence.failedResourceCount) + 1;
      evidence.lastFailedResource = r.resourceType().toUpperCase();
      evidence.lastResourceFailure = detail.code ?? detail.category;
      if (main) {
        failure = detail;
      }
      await route.abort();
    }
  });
  return {
    failure: () => failure,
    restricted: () => restricted,
    evidence: () => ({ ...evidence }),
  };
}

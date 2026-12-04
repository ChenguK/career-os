import { ashbyReadHydration } from "./AshbyInspectionHydration.js";
import { createHash } from "node:crypto";
import type { APIResponse, Page, Route } from "playwright";
import type {
  ReadOnlyObservationCapability,
  InspectionRequestEvidence,
  ApplicationNavigationEvidence,
  BootstrapEvidence,
} from "./AtsAdapter.js";
const CDN = "https://cdn.ashbyprd.com";
const manifestPath = /^\/frontend_non_user\/([0-9a-f]{40})\/\.vite\/manifest\.json$/;
const fail = (code: string) =>
  Object.assign(new Error("Read-only application inspection could not continue."), {
    safeCode: code,
  });
const hash = (value: string) => createHash("sha256").update(value).digest("hex");
function candidate(value: string) {
  try {
    return new URL(value).pathname.includes("/.vite/manifest.json");
  } catch {
    return false;
  }
}
function safeManifest(value: string) {
  try {
    const u = new URL(value);
    return (
      u.origin === CDN &&
      !u.username &&
      !u.password &&
      !u.search &&
      !u.hash &&
      manifestPath.test(u.pathname)
    );
  } catch {
    return false;
  }
}
/** Only static build-relative paths. No URLs, traversal, parameters, encodings or substitutions. */
function asset(value: unknown) {
  return (
    typeof value === "string" &&
    value.length <= 512 &&
    /^assets\/[A-Za-z0-9_./-]+$/.test(value) &&
    !value.split("/").some((part) => part === "." || part === "..")
  );
}
export function validateAshbyBuildManifest(body: Buffer): boolean {
  try {
    if (body.length > 1048576) {
      return false;
    }
    const manifest = JSON.parse(body.toString()) as Record<string, unknown>;
    if (
      !manifest ||
      Array.isArray(manifest) ||
      typeof manifest !== "object" ||
      Object.keys(manifest).length > 5000
    ) {
      return false;
    }
    const entry = manifest["index.html"] as { file?: unknown; integrity?: unknown } | undefined;
    if (
      !entry ||
      !asset(entry.file) ||
      !(entry.file as string).endsWith(".js") ||
      typeof entry.integrity !== "string" ||
      !/^sha(?:256|384|512)-[A-Za-z0-9+/]+=*(?:\s+sha(?:256|384|512)-[A-Za-z0-9+/]+=*)*$/.test(
        entry.integrity,
      )
    ) {
      return false;
    }
    if (
      entry.integrity.length > 512 ||
      !entry.integrity.split(/\s+/).every((token) => {
        const [algorithm, digest] = token.split("-");
        return (
          Buffer.from(digest ?? "", "base64").length ===
          { sha256: 32, sha384: 48, sha512: 64 }[algorithm as "sha256" | "sha384" | "sha512"]
        );
      })
    ) {
      return false;
    }
    for (const value of Object.values(manifest)) {
      if (!value || typeof value !== "object" || Array.isArray(value)) {
        return false;
      }
      const item = value as {
        file?: unknown;
        css?: unknown;
        imports?: unknown;
        dynamicImports?: unknown;
      };
      if (!asset(item.file)) {
        return false;
      }
      if (
        item.css !== undefined &&
        (!Array.isArray(item.css) || item.css.length > 200 || !item.css.every(asset))
      ) {
        return false;
      }
      for (const references of [item.imports, item.dynamicImports]) {
        if (
          references !== undefined &&
          (!Array.isArray(references) ||
            references.length > 500 ||
            !references.every((key) => typeof key === "string" && Object.hasOwn(manifest, key)))
        ) {
          return false;
        }
      }
    }
    return true;
  } catch {
    return false;
  }
}
function declarations(html: string): string[] {
  const out: string[] = [];
  for (const tag of html.match(/<link\b[^>]{0,4096}>/gi) ?? []) {
    const attrs = new Map<string, string>();
    for (const m of tag.matchAll(/([\w-]+)\s*=\s*(?:"([^"]*)"|'([^']*)')/g)) {
      attrs.set(m[1]!.toLowerCase(), m[2] ?? m[3] ?? "");
    }
    if (
      (attrs.get("rel") ?? "").toLowerCase().split(/\s+/).includes("preload") &&
      attrs.get("as")?.toLowerCase() === "fetch" &&
      candidate(attrs.get("href") ?? "")
    ) {
      out.push(attrs.get("href")!);
    }
  }
  return [...new Set(out)];
}
export function ashbyInspectionSession(
  base: ReadOnlyObservationCapability,
  authorizedUrl: string,
): ReadOnlyObservationCapability {
  const hydration = ashbyReadHydration(authorizedUrl);
  let manifestUrl: string | null = null;
  const navigation: ApplicationNavigationEvidence = {
    state: "UNKNOWN",
    needed: false,
    attempted: false,
  };
  const bootstrap: BootstrapEvidence = {
    state: "NOT_DISCOVERED",
    condition: "NONE",
    manifestIdentityHash: null,
  };
  const bootstrapFailure = (
    state: BootstrapEvidence["state"],
    condition: BootstrapEvidence["condition"],
  ) => {
    if (["BLOCKED", "UNAVAILABLE", "INVALID_RESPONSE"].includes(bootstrap.state)) {
      return;
    }
    bootstrap.state = state;
    bootstrap.condition = condition;
  };
  const check = () => {
    if (hydration.failed()) {
      throw fail("INSPECTION_REQUEST_BLOCKED");
    }
    if (["BLOCKED", "UNAVAILABLE", "INVALID_RESPONSE"].includes(bootstrap.state)) {
      throw fail("INSPECTION_REQUEST_BLOCKED");
    }
  };
  const classify = (
    request: Parameters<NonNullable<ReadOnlyObservationCapability["classifyRequest"]>>[0],
    url: string,
  ): InspectionRequestEvidence => {
    const ordinary = base.classifyRequest!(request, url);
    if (navigation.attempted && ordinary.classification === "APPLICATION_MUTATION") {
      navigation.state = "MUTATION_BLOCKED";
    }
    if (!candidate(request.url())) {
      return hydration.classify(request, ordinary);
    }
    const verified =
      !["BLOCKED", "UNAVAILABLE", "INVALID_RESPONSE"].includes(bootstrap.state) &&
      request.url() === manifestUrl &&
      safeManifest(request.url()) &&
      request.method() === "GET" &&
      ["fetch", "other"].includes(request.resourceType());
    if (!verified) {
      bootstrapFailure("BLOCKED", "REQUEST_CONTRACT");
      return {
        ...ordinary,
        classification: "BOOTSTRAP_MANIFEST",
        route: "BOOTSTRAP_MANIFEST",
        permitted: false,
        hydration: "YES",
      };
    }
    return {
      ...ordinary,
      origin: "ASSET",
      classification: "BOOTSTRAP_MANIFEST",
      route: "BOOTSTRAP_MANIFEST",
      permitted: true,
      hydration: "YES",
      operationHash: bootstrap.manifestIdentityHash,
    };
  };
  async function intercept(route: Route): Promise<boolean> {
    if (await hydration.intercept(route)) {
      return true;
    }
    const request = route.request();
    const main =
      request.isNavigationRequest() && request.frame() === request.frame().page().mainFrame();
    if (!main && request.url() !== manifestUrl) {
      return false;
    }
    let response: APIResponse | undefined;
    try {
      response = await route.fetch({ maxRedirects: 0, timeout: 10000 });
      const status = response.status(),
        headers = response.headers(),
        type = (headers["content-type"] ?? "").split(";")[0]!.trim().toLowerCase();
      if (main && status >= 300 && status < 400) {
        const target = new URL(headers.location ?? "", request.url()).toString();
        if (!headers.location || !base.equivalentDestination(target, authorizedUrl)) {
          navigation.state = "UNEXPECTED_DESTINATION";
          await route.abort();
          return true;
        }
        const redirectHeaders = { ...headers };
        delete redirectHeaders["content-encoding"];
        delete redirectHeaders["content-length"];
        delete redirectHeaders["transfer-encoding"];
        await route.fulfill({ status, headers: redirectHeaders });
        return true;
      }
      if (!main && status >= 300 && status < 400) {
        bootstrapFailure("BLOCKED", "REDIRECT");
        await route.abort();
        return true;
      }
      if (response.url() !== request.url()) {
        bootstrapFailure("BLOCKED", "REDIRECT");
        await route.abort();
        return true;
      }
      if (!main && status !== 200) {
        bootstrapFailure("UNAVAILABLE", "HTTP_STATUS");
        await route.abort();
        return true;
      }
      if (
        (!main && type !== "application/json") ||
        (main && status === 200 && !["text/html", "application/xhtml+xml"].includes(type))
      ) {
        bootstrapFailure("INVALID_RESPONSE", "CONTENT_TYPE");
        await route.abort();
        return true;
      }
      const bound = main ? 2097152 : 1048576;
      if (Number(headers["content-length"] ?? 0) > bound) {
        bootstrapFailure("INVALID_RESPONSE", "RESPONSE_BOUND");
        await route.abort();
        return true;
      }
      const body = await response.body();
      if (body.length > bound) {
        bootstrapFailure("INVALID_RESPONSE", "RESPONSE_BOUND");
        await route.abort();
        return true;
      }
      if (main && status === 200) {
        const declared = declarations(body.toString());
        if (declared.length > 1 || declared.some((value) => !safeManifest(value))) {
          bootstrapFailure("BLOCKED", "INVALID_DECLARATION");
          await route.abort();
          return true;
        }
        if (declared.length === 1) {
          if (manifestUrl && manifestUrl !== declared[0]) {
            bootstrapFailure("BLOCKED", "INVALID_DECLARATION");
            await route.abort();
            return true;
          }
          manifestUrl = declared[0]!;
          bootstrap.state = "DECLARED";
          bootstrap.manifestIdentityHash = hash(manifestUrl);
        } else if (!manifestUrl) {
          bootstrap.state = "NOT_REQUIRED";
        }
      } else if (!main) {
        if (!validateAshbyBuildManifest(body)) {
          bootstrapFailure("INVALID_RESPONSE", "MANIFEST_SCHEMA");
          await route.abort();
          return true;
        }
        bootstrap.state = "COMPLETE";
      }
      const clean = { ...headers };
      delete clean["content-encoding"];
      delete clean["content-length"];
      delete clean["transfer-encoding"];
      await route.fulfill({ status, headers: clean, body });
      return true;
    } catch {
      bootstrapFailure("UNAVAILABLE", "FETCH_FAILED");
      await route.abort().catch(() => undefined);
      return true;
    } finally {
      await response?.dispose().catch(() => undefined);
    }
  }
  async function ensureApplication(page: Page, maximumMs = 10000) {
    const deadline = Date.now() + Math.max(1, Math.min(10000, maximumMs));
    while (Date.now() < deadline) {
      check();
      if (!base.equivalentDestination(page.url(), authorizedUrl)) {
        navigation.state = "UNEXPECTED_DESTINATION";
        throw fail("INSPECTION_NAVIGATION_BLOCKED");
      }
      const environment = await base.inspectEnvironment(page);
      if (environment !== "AVAILABLE") {
        throw fail(
          environment === "PROVIDER_CHALLENGE_REQUIRED"
            ? "INSPECTION_PROVIDER_CHALLENGE"
            : environment,
        );
      }
      const view = await page.evaluate(() => {
        const explicit = [
          ...document.querySelectorAll<HTMLElement>(
            '[data-testid="application-form"],form[data-ashby-application-form]',
          ),
        ];
        const provider = [
          ...document.querySelectorAll<HTMLElement>(
            'div#form[role="tabpanel"]:has(.ashby-application-form-container)',
          ),
        ];
        const native = [...document.querySelectorAll<HTMLFormElement>("form")].filter((form) =>
          form.querySelector('input:not([type="hidden"]),textarea,select'),
        );
        const forms = explicit.length ? explicit : provider.length ? provider : native;
        const rendered = forms.some(
          (form) =>
            form.getClientRects().length > 0 &&
            !!form.querySelector('input:not([type="hidden"]),textarea,select'),
        );
        const tabs = [...document.querySelectorAll<HTMLAnchorElement>('[role="tab"]')].filter(
          (tab) => tab.id === "job-application-form" || tab.textContent?.trim() === "Application",
        );
        return {
          rendered,
          tabs: tabs.map((tab) => ({
            tag: tab.tagName,
            id: tab.id,
            controls: tab.getAttribute("aria-controls"),
            selected: tab.getAttribute("aria-selected"),
            href: tab.getAttribute("href"),
            visible: tab.getClientRects().length > 0,
            unsafe:
              tab.hasAttribute("onclick") ||
              tab.hasAttribute("download") ||
              !!tab.getAttribute("target") ||
              !!tab.closest("form"),
          })),
          overview:
            document.querySelector('#job-overview[role="tab"]')?.getAttribute("aria-selected") ===
            "true",
        };
      });
      if (view.rendered) {
        navigation.state = "FORM_RENDERED";
        return;
      }
      if (view.tabs.length > 1) {
        navigation.state = "AMBIGUOUS";
        throw fail("INSPECTION_NAVIGATION_BLOCKED");
      }
      if (view.tabs.length === 1) {
        const tab = view.tabs[0]!;
        let expected = false;
        try {
          const target = new URL(tab.href ?? "", page.url());
          expected =
            !!tab.href &&
            base.equivalentDestination(target.toString(), authorizedUrl) &&
            target.pathname.endsWith("/application") &&
            !target.search &&
            !target.hash;
        } catch {
          /* Deny malformed destinations. */
        }
        if (
          tab.tag !== "A" ||
          tab.id !== "job-application-form" ||
          tab.controls !== "form" ||
          !tab.visible ||
          tab.unsafe ||
          !expected
        ) {
          navigation.state = expected ? "UNSAFE_CONTROL" : "UNEXPECTED_DESTINATION";
          throw fail("INSPECTION_NAVIGATION_BLOCKED");
        }
        if (tab.selected === "true") {
          navigation.state = "ALREADY_SELECTED";
          return;
        }
        if (tab.selected !== "false" || !view.overview) {
          navigation.state = "UNSAFE_CONTROL";
          throw fail("INSPECTION_NAVIGATION_BLOCKED");
        }
        if (navigation.attempted) {
          navigation.state = "TIMEOUT";
          throw fail("INSPECTION_NAVIGATION_BLOCKED");
        }
        navigation.needed = true;
        navigation.state = "OVERVIEW";
        navigation.attempted = true;
        await page
          .locator('a#job-application-form[role="tab"][aria-controls="form"]')
          .click({ timeout: 3000 });
        if ((navigation.state as string) === "MUTATION_BLOCKED") {
          throw fail("INSPECTION_NAVIGATION_BLOCKED");
        }
        navigation.state = "SELECTED";
        return;
      }
      if (view.overview) {
        navigation.state = "UNAVAILABLE";
        throw fail("INSPECTION_NAVIGATION_BLOCKED");
      }
      await page.waitForTimeout(75);
    }
    navigation.state = bootstrap.state === "DECLARED" ? "TIMEOUT" : "UNAVAILABLE";
    if (bootstrap.state === "DECLARED") {
      bootstrapFailure("UNAVAILABLE", "TIMEOUT");
    }
    check();
    throw fail("INSPECTION_NAVIGATION_BLOCKED");
  }
  return {
    ...base,
    collectObservation: async (page) => {
      const problem = hydration.classificationFailure();
      if (problem) {
        throw Object.assign(new Error("Survey structure requires supported classification"), {
          code: problem,
        });
      }
      const fields = hydration.classifiedFields();
      return fields && base.collectClassifiedObservation
        ? base.collectClassifiedObservation(page, fields)
        : base.collectObservation(page);
    },
    verifyInspectionRequests: async () => {
      await hydration.settled();
      check();
    },
    classifyRequest: classify,
    handleInspectionRequest: intercept,
    ensureApplicationView: ensureApplication,
    inspectionProgress: () => ({
      applicationNavigation: { ...navigation },
      bootstrap: { ...bootstrap },
    }),
    awaitForm: async (page, ids, report, maximumMs) => {
      check();
      await base.awaitForm(page, ids, report, maximumMs);
      check();
      if (navigation.state === "MUTATION_BLOCKED") {
        throw fail("INSPECTION_NAVIGATION_BLOCKED");
      }
    },
  };
}

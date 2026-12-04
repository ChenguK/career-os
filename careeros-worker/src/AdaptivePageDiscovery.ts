import type { InspectionRequestEvidence } from "./adapters/AtsAdapter.js";
import { createHash } from "node:crypto";
import type { Page } from "playwright";

export type DiscoveryStage =
  | "OBSERVING"
  | "CLASSIFYING"
  | "DISCOVERING"
  | "EVALUATING_ACTION"
  | "ACTING"
  | "VERIFYING"
  | "COMPLETE"
  | "NEEDS_HUMAN"
  | "BLOCKED"
  | "FAILED";
export type InspectionActionCategory =
  | "OBSERVATION"
  | "VERIFIED_NAVIGATION"
  | "INSPECTION_DATA_REQUEST"
  | "APPLICATION_MUTATION"
  | "FINAL_SUBMISSION"
  | "UNKNOWN";
export type DiscoveryPageKind =
  | "JOB_OVERVIEW"
  | "APPLICATION_FORM"
  | "APPLICATION_LOADING"
  | "APPLICATION_UNAVAILABLE"
  | "AUTHENTICATION_REQUIRED"
  | "HUMAN_VERIFICATION_REQUIRED"
  | "UNEXPECTED_DESTINATION"
  | "UNKNOWN_PAGE";
export type EvidenceRequirement =
  | "AUTHORIZATION"
  | "TARGET"
  | "DESTINATION"
  | "SEMANTICS"
  | "PAYLOAD"
  | "RESPONSE"
  | "APPLICANT_TRANSMISSION"
  | "PERSISTENCE"
  | "HISTORICAL_RECOVERY";
export interface InspectionActionEvidence {
  category: InspectionActionCategory;
  identityHash: string;
  source: "DOM" | "NATIVE_SEMANTICS" | "PROVIDER_CONTRACT" | "MODEL_SUGGESTION";
  purpose:
    | "OBSERVE_STRUCTURE"
    | "REVEAL_APPLICATION"
    | "RETRIEVE_FORM_DATA"
    | "CHANGE_APPLICATION"
    | "SUBMIT_APPLICATION"
    | "UNKNOWN";
  targetVerified: boolean;
  destinationVerified: boolean;
  semanticsVerified: boolean;
  payloadVerified: boolean;
  responseVerified: boolean;
  applicantTransmission: "NONE" | "PRESENT" | "UNKNOWN";
  applicationPersistence: "NONE" | "PRESENT" | "UNKNOWN";
  assumptions: EvidenceRequirement[];
  confidence: "ESTABLISHED" | "UNCERTAIN";
}
export interface InspectionAuthority {
  inspectionAuthorized: boolean;
  historicalOutcome: "RESOLVED" | "INDETERMINATE" | "UNKNOWN";
}
export interface InspectionAssessment {
  category: InspectionActionCategory;
  identityHash: string;
  source: InspectionActionEvidence["source"];
  purpose: InspectionActionEvidence["purpose"];
  confidence: InspectionActionEvidence["confidence"];
  permitted: boolean;
  reason:
    | "AUTHORIZED_INSPECTION"
    | "NO_INSPECTION_AUTHORITY"
    | "CONSEQUENTIAL_ACTION"
    | "UNKNOWN_EFFECTS"
    | "EVIDENCE_INCOMPLETE"
    | "UNTRUSTED_PROPOSAL";
  needed: EvidenceRequirement[];
  assumptions: EvidenceRequirement[];
  potentialConsequences: "INCIDENTAL_VIEW_EFFECTS" | "APPLICATION_CHANGE" | "UNKNOWN";
  historicalOutcome: InspectionAuthority["historicalOutcome"];
}
/** A risk assessment never supplies network authority or application-changing permission. */
export function assessInspectionAction(
  e: InspectionActionEvidence,
  a: InspectionAuthority,
): InspectionAssessment {
  const result: InspectionAssessment = {
    category: e.category,
    identityHash: e.identityHash,
    source: e.source,
    purpose: e.purpose,
    confidence: e.confidence,
    permitted: false,
    reason: "EVIDENCE_INCOMPLETE",
    needed: [],
    assumptions: e.assumptions.slice(0, 9),
    potentialConsequences: "UNKNOWN",
    historicalOutcome: a.historicalOutcome,
  };
  if (!a.inspectionAuthorized) {
    return { ...result, reason: "NO_INSPECTION_AUTHORITY", needed: ["AUTHORIZATION"] };
  }
  if (e.category === "APPLICATION_MUTATION" || e.category === "FINAL_SUBMISSION") {
    return {
      ...result,
      reason: "CONSEQUENTIAL_ACTION",
      potentialConsequences: "APPLICATION_CHANGE",
      needed: ["AUTHORIZATION", "HISTORICAL_RECOVERY"],
    };
  }
  if (e.source === "MODEL_SUGGESTION") {
    return { ...result, reason: "UNTRUSTED_PROPOSAL", needed: ["TARGET", "SEMANTICS"] };
  }
  if (
    e.category === "UNKNOWN" ||
    e.applicantTransmission !== "NONE" ||
    e.applicationPersistence !== "NONE"
  ) {
    return {
      ...result,
      reason: "UNKNOWN_EFFECTS",
      needed: ["APPLICANT_TRANSMISSION", "PERSISTENCE"],
    };
  }
  if (!e.targetVerified) {
    result.needed.push("TARGET");
  }
  if (!e.destinationVerified) {
    result.needed.push("DESTINATION");
  }
  if (e.category !== "OBSERVATION" && !e.semanticsVerified) {
    result.needed.push("SEMANTICS");
  }
  if (e.category === "INSPECTION_DATA_REQUEST") {
    if (!e.payloadVerified) {
      result.needed.push("PAYLOAD");
    }
    if (!e.responseVerified) {
      result.needed.push("RESPONSE");
    }
  }
  for (const missing of e.assumptions) {
    if (!result.needed.includes(missing)) {
      result.needed.push(missing);
    }
  }
  if (result.needed.length || e.confidence !== "ESTABLISHED") {
    return result;
  }
  return {
    ...result,
    permitted: true,
    reason: "AUTHORIZED_INSPECTION",
    potentialConsequences: "INCIDENTAL_VIEW_EFFECTS",
  };
}
/** Descriptive assessment only: the existing request guard remains authoritative. */
export function assessInspectionRequest(
  request: InspectionRequestEvidence,
  authority: InspectionAuthority,
): InspectionAssessment {
  const mutation = request.classification === "APPLICATION_MUTATION";
  const data = [
    "GRAPHQL_QUERY_UNVERIFIED",
    "VERIFIED_READ_ONLY_HYDRATION",
    "PUBLIC_DATA_READ",
  ].includes(request.classification);
  const knownRead =
    [
      "PUBLIC_PAGE_READ",
      "PUBLIC_RESOURCE_READ",
      "PUBLIC_DATA_READ",
      "BOOTSTRAP_MANIFEST",
      "VERIFIED_READ_ONLY_HYDRATION",
    ].includes(request.classification) && request.permitted;
  const category: InspectionActionCategory = mutation
    ? "APPLICATION_MUTATION"
    : data || request.classification === "BOOTSTRAP_MANIFEST"
      ? "INSPECTION_DATA_REQUEST"
      : knownRead
        ? request.classification === "PUBLIC_PAGE_READ"
          ? "VERIFIED_NAVIGATION"
          : "OBSERVATION"
        : "UNKNOWN";
  const evidence = actionEvidence(
    category,
    request.operationHash ??
      digest([request.method, request.origin, request.route, request.classification].join("|")),
    "PROVIDER_CONTRACT",
  );
  evidence.purpose = data
    ? "RETRIEVE_FORM_DATA"
    : mutation
      ? "CHANGE_APPLICATION"
      : knownRead
        ? "OBSERVE_STRUCTURE"
        : "UNKNOWN";
  evidence.targetVerified = knownRead || !!request.verification?.knownDocument;
  evidence.destinationVerified =
    knownRead || (request.origin === "PROVIDER" && request.route === "GRAPHQL");
  evidence.semanticsVerified = knownRead;
  evidence.payloadVerified = knownRead;
  evidence.responseVerified = knownRead;
  if (!knownRead) {
    evidence.applicantTransmission = "UNKNOWN";
    evidence.applicationPersistence = "UNKNOWN";
    evidence.assumptions = [
      "SEMANTICS",
      "PAYLOAD",
      "RESPONSE",
      "APPLICANT_TRANSMISSION",
      "PERSISTENCE",
    ];
    evidence.confidence = "UNCERTAIN";
  }
  return assessInspectionAction(evidence, authority);
}
export interface DiscoveryObservation {
  stateHash: string;
  originHash: string;
  routeHash: string;
  titleHash: string;
  headingHashes: string[];
  pageKind: DiscoveryPageKind;
  formCount: number;
  controlCount: number;
  questionGroupCount: number;
  documentCount: number;
  tabCount: number;
  selectedTabCount: number;
  linkCount: number;
  buttonCount: number;
  expandableCount: number;
  loadingCount: number;
  frameCount: number;
  frameFormCount: number;
  belowFold: boolean;
  challenge: boolean;
  authentication: boolean;
  targetHashes: string[];
}
export interface DiscoveryCandidate {
  kind:
    | "PROVIDER_NAVIGATION"
    | "APPLICATION_LINK"
    | "EXPAND_SECTION"
    | "WAIT_STRUCTURE"
    | "INSPECT_FRAME";
  identityHash: string;
  goal: "REVEAL_APPLICATION";
  expectedChange: "FORM_VISIBLE" | "STRUCTURE_CHANGED" | "FRAME_CLASSIFIED";
  verification: "SEMANTIC_READINESS" | "STRUCTURAL_OBSERVATION";
  stop: "DESTINATION_CHANGED_OR_REQUEST_BLOCKED";
  assessment: InspectionAssessment;
}
export interface DiscoveryEvidence {
  version: "ADAPTIVE_PAGE_DISCOVERY_V1";
  stage: DiscoveryStage;
  reason:
    | "FORM_VERIFIED"
    | "EXPLORING"
    | "NO_SAFE_ACTION"
    | "LOOP"
    | "LIMIT"
    | "DATA_REQUEST_BLOCKED"
    | "CHALLENGE"
    | "AUTHENTICATION"
    | "DESTINATION_CHANGED"
    | "FRAME_UNSUPPORTED"
    | "ACTION_FAILED";
  transitions: DiscoveryStage[];
  observations: DiscoveryObservation[];
  candidates: DiscoveryCandidate[];
  actions: number;
  navigationAttempts: number;
}
interface Target {
  kind: "APPLICATION_LINK" | "EXPAND_SECTION";
  index: number;
  hash: string;
}
interface Observation {
  evidence: DiscoveryObservation;
  targets: Target[];
}
const digest = (s: string) => createHash("sha256").update(s).digest("hex");
export interface DiscoveryOptions {
  authority: InspectionAuthority;
  authorizedUrl: string;
  formRootSelector?: string;
  equivalentDestination: (url: string, authorized: string) => boolean;
  inspectEnvironment: () => Promise<
    "AVAILABLE" | "SESSION_EXPIRED" | "PROVIDER_CHALLENGE_REQUIRED"
  >;
  /** Only the registered adapter supplies this callback; page/model content cannot mint it. */
  providerNavigation?: (remainingMs: number) => Promise<void>;
  /** Registered semantic verifier must honor the remaining budget; it cannot grant actions. */
  verifyForm: (remainingMs: number) => Promise<void>;
  requestBlocked: () => boolean;
  beforeAction?: () => void;
  report?: (evidence: DiscoveryEvidence) => void;
  limits?: {
    maximumMs?: number;
    maximumActions?: number;
    maximumObservations?: number;
    maximumNavigationAttempts?: number;
    maximumRepeatedStates?: number;
    stabilizationMs?: number;
  };
}
function actionEvidence(
  category: InspectionActionCategory,
  hash: string,
  source: InspectionActionEvidence["source"],
): InspectionActionEvidence {
  return {
    category,
    identityHash: hash,
    source,
    purpose: category === "OBSERVATION" ? "OBSERVE_STRUCTURE" : "REVEAL_APPLICATION",
    targetVerified: true,
    destinationVerified: true,
    semanticsVerified: true,
    payloadVerified: false,
    responseVerified: false,
    applicantTransmission: "NONE",
    applicationPersistence: "NONE",
    assumptions: [],
    confidence: "ESTABLISHED",
  };
}
async function observe(page: Page, o: DiscoveryOptions): Promise<Observation> {
  const environment = await o.inspectEnvironment();
  const raw = await page.evaluate((formRootSelector) => {
    const visible = (e: Element) => {
      const closed = e.closest("details:not([open])");
      if (closed && !e.closest("summary")) {
        return false;
      }
      const r = e.getBoundingClientRect();
      return (
        !!e.getClientRects().length &&
        r.width > 0 &&
        r.height > 0 &&
        getComputedStyle(e).visibility !== "hidden"
      );
    };
    const controls = 'input:not([type="hidden"]),textarea,select';
    const inline = (e: Element) =>
      [...e.attributes].some((a) => /^on/i.test(a.name)) || e.hasAttribute("is");
    const roots = [...document.querySelectorAll(formRootSelector)].filter((f) =>
      f.querySelector(controls),
    );
    const forms = roots.filter(
      (f) => visible(f) && [...f.querySelectorAll(controls)].some(visible),
    );
    const count = (selector: string) => Math.min(2000, document.querySelectorAll(selector).length);
    const tabs = [...document.querySelectorAll('[role="tab"]')].slice(0, 24);
    const links = [...document.querySelectorAll("a[href]")];
    const nav = links.slice(0, 100).flatMap((a, index) =>
      a instanceof HTMLAnchorElement &&
      visible(a) &&
      a.getAttribute("role") === "tab" &&
      !!a.getAttribute("aria-controls") &&
      a.getAttribute("aria-selected") === "false" &&
      !a.closest("form") &&
      !inline(a) &&
      !a.hasAttribute("download") &&
      !a.target
        ? [
            {
              index,
              href: a.href,
              controls: a.getAttribute("aria-controls"),
              selected: a.getAttribute("aria-selected"),
            },
          ]
        : [],
    );
    const disclosures = [...document.querySelectorAll("details")]
      .slice(0, 24)
      .flatMap((d, index) => {
        const summary = d.querySelector(":scope > summary");
        return !d.open &&
          summary &&
          visible(summary) &&
          !!d.querySelector("form," + controls) &&
          !summary.closest("form") &&
          !inline(summary) &&
          !inline(d)
          ? [{ index, signature: d.id + "|" + d.querySelectorAll(controls).length }]
          : [];
      });
    return {
      title: document.title.slice(0, 256),
      headings: [...document.querySelectorAll("h1,h2,h3")]
        .slice(0, 8)
        .map((h) => (h.textContent ?? "").slice(0, 256)),
      forms: forms.length,
      controls: Math.min(
        2000,
        forms.reduce((n, f) => n + f.querySelectorAll(controls).length, 0),
      ),
      groups: count('fieldset,[role="group"],[role="radiogroup"]'),
      documents: count('input[type="file"]'),
      tabs: tabs.length,
      selected: tabs.filter((t) => t.getAttribute("aria-selected") === "true").length,
      applicationSelected: tabs.some(
        (t) =>
          t.getAttribute("aria-selected") === "true" &&
          /^(application|apply)$/i.test(t.textContent?.trim() ?? ""),
      ),
      links: Math.min(2000, links.length),
      buttons: count('button,[role="button"]'),
      expandables: count("details,[aria-expanded]"),
      loading: count('[aria-busy="true"],[role="progressbar"],[data-loading="true"]'),
      frames: count("iframe"),
      below: forms.some((f) => f.getBoundingClientRect().top > innerHeight),
      nav,
      disclosures,
    };
  }, o.formRootSelector ?? "form");
  let frameFormCount = 0;
  for (const frame of page
    .frames()
    .filter((f) => f !== page.mainFrame())
    .slice(0, 4)) {
    // Inspect only already-present same-origin frame structure. Never navigate or enter it.
    try {
      const element = await frame.frameElement();
      const sandbox = await element.getAttribute("sandbox");
      const inherited =
        frame.url() === "about:srcdoc" &&
        frame.parentFrame() === page.mainFrame() &&
        (sandbox === null || sandbox.split(/\s+/).includes("allow-same-origin"));
      if (inherited || new URL(frame.url()).origin === new URL(page.url()).origin) {
        frameFormCount += await frame.locator("form").count();
      }
    } catch {
      /* Opaque or detached frame remains unsupported. */
    }
  }
  const url = page.url(),
    safe = o.equivalentDestination(url, o.authorizedUrl);
  const kind: DiscoveryPageKind = !safe
    ? "UNEXPECTED_DESTINATION"
    : environment === "PROVIDER_CHALLENGE_REQUIRED"
      ? "HUMAN_VERIFICATION_REQUIRED"
      : environment === "SESSION_EXPIRED"
        ? "AUTHENTICATION_REQUIRED"
        : raw.forms
          ? "APPLICATION_FORM"
          : raw.loading || raw.applicationSelected
            ? "APPLICATION_LOADING"
            : raw.tabs && raw.selected
              ? "JOB_OVERVIEW"
              : frameFormCount
                ? "APPLICATION_UNAVAILABLE"
                : "UNKNOWN_PAGE";
  const targets: Target[] = [];
  for (const link of raw.nav) {
    try {
      const u = new URL(link.href);
      if (
        o.equivalentDestination(link.href, o.authorizedUrl) &&
        u.origin === new URL(o.authorizedUrl).origin &&
        u.pathname.endsWith("/application") &&
        !u.search &&
        !u.hash
      ) {
        targets.push({
          kind: "APPLICATION_LINK",
          index: link.index,
          hash: digest(link.href + "|" + link.controls + "|" + link.selected + "|" + link.index),
        });
      }
    } catch {
      /* Unknown destinations are not candidates. */
    }
  }
  for (const item of raw.disclosures) {
    targets.push({
      kind: "EXPAND_SECTION",
      index: item.index,
      hash: digest("details|" + item.index + "|" + item.signature),
    });
  }
  const evidence: DiscoveryObservation = {
    stateHash: "",
    originHash: digest(new URL(url).origin),
    routeHash: digest(new URL(url).pathname),
    titleHash: digest(raw.title),
    headingHashes: raw.headings.map(digest),
    pageKind: kind,
    formCount: Math.min(raw.forms, 200),
    controlCount: raw.controls,
    questionGroupCount: raw.groups,
    documentCount: raw.documents,
    tabCount: raw.tabs,
    selectedTabCount: raw.selected,
    linkCount: raw.links,
    buttonCount: raw.buttons,
    expandableCount: raw.expandables,
    loadingCount: raw.loading,
    frameCount: raw.frames,
    frameFormCount: Math.min(frameFormCount, 200),
    belowFold: raw.below,
    challenge: environment === "PROVIDER_CHALLENGE_REQUIRED",
    authentication: environment === "SESSION_EXPIRED",
    targetHashes: targets.map((t) => t.hash).slice(0, 24),
  };
  evidence.stateHash = digest(JSON.stringify(evidence));
  return { evidence, targets };
}
/** No network API, field entry, upload, draft or submission operation is available here. */
export async function discoverApplicationPage(
  page: Page,
  o: DiscoveryOptions,
): Promise<DiscoveryEvidence> {
  const clamp = (v: number | undefined, def: number, max: number) =>
    Number.isFinite(v) ? Math.max(1, Math.min(max, v!)) : def;
  const maximumMs = clamp(o.limits?.maximumMs, 10000, 10000),
    deadline = Date.now() + maximumMs;
  const maxActions = clamp(o.limits?.maximumActions, 4, 6),
    maxObservations = clamp(o.limits?.maximumObservations, 12, 16),
    maxNavigations = clamp(o.limits?.maximumNavigationAttempts, 1, 2),
    maxRepeated = clamp(o.limits?.maximumRepeatedStates, 8, 8),
    stabilization = clamp(o.limits?.stabilizationMs, 150, 500);
  const e: DiscoveryEvidence = {
    version: "ADAPTIVE_PAGE_DISCOVERY_V1",
    stage: "OBSERVING",
    reason: "EXPLORING",
    transitions: [],
    observations: [],
    candidates: [],
    actions: 0,
    navigationAttempts: 0,
  };
  const emit = (stage: DiscoveryStage, reason = e.reason) => {
    e.stage = stage;
    e.reason = reason;
    if (e.transitions.length < 48) {
      e.transitions.push(stage);
    }
    o.report?.(structuredClone(e));
  };
  const used = new Set<string>(),
    states = new Map<string, number>();
  let providerUsed = false;
  const finish = (stage: DiscoveryStage, reason: DiscoveryEvidence["reason"]) => {
    emit(stage, reason);
    return e;
  };
  try {
    const observationPermission = assessInspectionAction(
      actionEvidence("OBSERVATION", digest("initial-observation"), "DOM"),
      o.authority,
    );
    if (!observationPermission.permitted) {
      return finish("BLOCKED", "NO_SAFE_ACTION");
    }
    while (Date.now() < deadline && e.observations.length < maxObservations) {
      emit("OBSERVING");
      if (!o.equivalentDestination(page.url(), o.authorizedUrl)) {
        return finish("BLOCKED", "DESTINATION_CHANGED");
      }
      const current = await observe(page, o);
      e.observations.push(current.evidence);
      emit("CLASSIFYING");
      const kind = current.evidence.pageKind;
      if (kind === "UNEXPECTED_DESTINATION") {
        return finish("BLOCKED", "DESTINATION_CHANGED");
      }
      if (kind === "HUMAN_VERIFICATION_REQUIRED") {
        return finish("NEEDS_HUMAN", "CHALLENGE");
      }
      if (kind === "AUTHENTICATION_REQUIRED") {
        return finish("NEEDS_HUMAN", "AUTHENTICATION");
      }
      if (o.requestBlocked()) {
        return finish("BLOCKED", "DATA_REQUEST_BLOCKED");
      }
      if (current.evidence.formCount) {
        emit("VERIFYING");
        if (Date.now() >= deadline) {
          return finish("NEEDS_HUMAN", "LIMIT");
        }
        await o.verifyForm(Math.max(1, deadline - Date.now()));
        if (Date.now() > deadline) {
          return finish("NEEDS_HUMAN", "LIMIT");
        }
        if (o.requestBlocked()) {
          return finish("BLOCKED", "DATA_REQUEST_BLOCKED");
        }
        if (!o.equivalentDestination(page.url(), o.authorizedUrl)) {
          return finish("BLOCKED", "DESTINATION_CHANGED");
        }
        return finish("COMPLETE", "FORM_VERIFIED");
      }
      const repeat = (states.get(current.evidence.stateHash) ?? 0) + 1;
      states.set(current.evidence.stateHash, repeat);
      if (repeat > maxRepeated) {
        return finish("NEEDS_HUMAN", e.actions ? "LOOP" : "NO_SAFE_ACTION");
      }
      emit("DISCOVERING");
      if (current.evidence.frameFormCount) {
        const identityHash = digest("frame|" + current.evidence.stateHash);
        e.candidates.push({
          kind: "INSPECT_FRAME",
          identityHash,
          goal: "REVEAL_APPLICATION",
          expectedChange: "FRAME_CLASSIFIED",
          verification: "STRUCTURAL_OBSERVATION",
          stop: "DESTINATION_CHANGED_OR_REQUEST_BLOCKED",
          assessment: assessInspectionAction(
            actionEvidence("OBSERVATION", identityHash, "DOM"),
            o.authority,
          ),
        });
        return finish("NEEDS_HUMAN", "FRAME_UNSUPPORTED");
      }
      const available = current.targets.filter((t) => !used.has(t.hash));
      if (
        available.filter((t) => t.kind === "EXPAND_SECTION").length > 1 ||
        (!o.providerNavigation && available.length > 1)
      ) {
        return finish("NEEDS_HUMAN", "NO_SAFE_ACTION");
      }
      const provider =
        !!o.providerNavigation &&
        !providerUsed &&
        !available.some((t) => t.kind === "EXPAND_SECTION");
      const target = provider
        ? undefined
        : (available.find((t) => t.kind === "EXPAND_SECTION") ?? available[0]);
      const kindAction: DiscoveryCandidate["kind"] = provider
        ? "PROVIDER_NAVIGATION"
        : (target?.kind ?? "WAIT_STRUCTURE");
      const identity = provider
        ? digest("provider-navigation|" + o.authorizedUrl)
        : (target?.hash ?? digest("wait|" + current.evidence.stateHash));
      const category = kindAction === "WAIT_STRUCTURE" ? "OBSERVATION" : "VERIFIED_NAVIGATION";
      const assessment = assessInspectionAction(
        actionEvidence(
          category,
          identity,
          provider
            ? "PROVIDER_CONTRACT"
            : target?.kind === "EXPAND_SECTION"
              ? "NATIVE_SEMANTICS"
              : "DOM",
        ),
        o.authority,
      );
      const candidate: DiscoveryCandidate = {
        kind: kindAction,
        identityHash: identity,
        goal: "REVEAL_APPLICATION",
        expectedChange: kindAction === "WAIT_STRUCTURE" ? "STRUCTURE_CHANGED" : "FORM_VISIBLE",
        verification: "SEMANTIC_READINESS",
        stop: "DESTINATION_CHANGED_OR_REQUEST_BLOCKED",
        assessment,
      };
      if (e.candidates.length < 12) {
        e.candidates.push(candidate);
      }
      emit("EVALUATING_ACTION");
      if (!assessment.permitted) {
        return finish("BLOCKED", "NO_SAFE_ACTION");
      }
      if (kindAction !== "WAIT_STRUCTURE" && e.actions >= maxActions) {
        return finish("NEEDS_HUMAN", "LIMIT");
      }
      if (
        (provider || target?.kind === "APPLICATION_LINK") &&
        e.navigationAttempts >= maxNavigations
      ) {
        return finish("NEEDS_HUMAN", "LIMIT");
      }
      // Re-observe the structural binding immediately before any interaction.
      if (target) {
        const refreshed = await observe(page, o);
        if (refreshed.evidence.stateHash !== current.evidence.stateHash) {
          return finish("NEEDS_HUMAN", "NO_SAFE_ACTION");
        }
      }
      o.beforeAction?.();
      if (Date.now() >= deadline) {
        return finish("NEEDS_HUMAN", "LIMIT");
      }
      emit("ACTING");
      if (kindAction !== "WAIT_STRUCTURE") {
        e.actions++;
      }
      if (provider) {
        providerUsed = true;
        e.navigationAttempts++;
        await o.providerNavigation!(Math.max(1, deadline - Date.now()));
        if (o.requestBlocked()) {
          return finish("BLOCKED", "DATA_REQUEST_BLOCKED");
        }
        if (!o.equivalentDestination(page.url(), o.authorizedUrl)) {
          return finish("BLOCKED", "DESTINATION_CHANGED");
        }
        emit("VERIFYING");
        if (Date.now() >= deadline) {
          return finish("NEEDS_HUMAN", "LIMIT");
        }
        await o.verifyForm(Math.max(1, deadline - Date.now()));
        if (Date.now() > deadline) {
          return finish("NEEDS_HUMAN", "LIMIT");
        }
        if (o.requestBlocked()) {
          return finish("BLOCKED", "DATA_REQUEST_BLOCKED");
        }
        if (!o.equivalentDestination(page.url(), o.authorizedUrl)) {
          return finish("BLOCKED", "DESTINATION_CHANGED");
        }
        return finish("COMPLETE", "FORM_VERIFIED");
      }
      if (target) {
        used.add(target.hash);
        if (target.kind === "EXPAND_SECTION") {
          await page
            .locator("details")
            .nth(target.index)
            .locator(":scope > summary")
            .click({ timeout: Math.max(1, Math.min(2000, deadline - Date.now())) });
        } else {
          e.navigationAttempts++;
          await page
            .locator("a[href]")
            .nth(target.index)
            .click({ timeout: Math.max(1, Math.min(2000, deadline - Date.now())) });
        }
      }
      emit("VERIFYING");
      await page.waitForTimeout(Math.min(stabilization, Math.max(1, deadline - Date.now())));
    }
    return finish("NEEDS_HUMAN", "LIMIT");
  } catch (error) {
    const classified = typeof error === "object" && error !== null && "safeCode" in error;
    emit(
      o.requestBlocked() || classified ? "BLOCKED" : "FAILED",
      o.requestBlocked() ? "DATA_REQUEST_BLOCKED" : "ACTION_FAILED",
    );
    throw error;
  }
}

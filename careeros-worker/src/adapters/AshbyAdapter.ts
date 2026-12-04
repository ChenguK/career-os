import { inspectSharedHumanChallenge } from "../BrowserObservation.js";
import { AshbyGuardedSelections } from "./AshbyGuardedSelections.js";
import type { ClassifiedField } from "../QuestionContext.js";
import { ashbyInspectionSession } from "./AshbyInspectionSession.js";
import { createHash } from "node:crypto";
import type { FormReadinessEvidence } from "./AtsAdapter.js";
import { classifyAshbyInspectionRequest } from "./AshbyInspectionRequests.js";
import type { Page } from "playwright";

import type {
  ApprovedFieldPlanItem,
  FieldPreparationResult,
  FormIdentity,
  FormObservation,
  ObservedQuestion,
  ObservedQuestionRecord,
  CapturedApplicationAnswer,
  AuthorizedCapturedAnswer,
} from "../domain.js";
import type {
  AtsAdapter,
  AtsCapabilities,
  ResumeUploadAdapter,
  SingleFilePayload,
  FinalizationEvidence,
} from "./AtsAdapter.js";
import { buildAshbyExactIdentitySelector } from "./AshbyExactIdentitySelector.js";
import {
  observeAshbyUploadCompletion,
  ASHBY_UPLOAD_DIAGNOSTIC_TIMEOUT_MS,
} from "./AshbyUploadCompletionDiagnostic.js";
import {
  observeAshbySubmission,
  ASHBY_SUBMISSION_TIMEOUT_MS,
} from "./AshbySubmissionVerification.js";

export const ASHBY_HYDRATION_TIMEOUT_MS = 10_000;
export const ASHBY_FORM_OPEN_TIMEOUT_MS = 10_000;

export type AshbyFailureCode =
  | "ASHBY_FORM_ENTRY_NOT_FOUND"
  | "ASHBY_FORM_NOT_OPENED"
  | "ASHBY_APPLICATION_ROOT_NOT_FOUND"
  | "ASHBY_STABLE_FIELD_ID_MISSING"
  | "ASHBY_SEARCHABLE_SELECT_IDENTITY_MISSING"
  | "ASHBY_SEARCHABLE_SELECT_IDENTITY_AMBIGUOUS"
  | "ASHBY_REQUIREDNESS_UNDETERMINED"
  | "ASHBY_UNSUPPORTED_LAYOUT"
  | "ASHBY_OBSERVATION_PERSIST_FAILED"
  | "ASHBY_SURVEY_CLASSIFICATION_UNSUPPORTED"
  | "ASHBY_SURVEY_IDENTITY_AMBIGUOUS"
  | "ASHBY_SURVEY_FIELD_TYPE_UNSUPPORTED"
  | "ASHBY_SURVEY_CONDITIONAL_UNSUPPORTED"
  | "ASHBY_SURVEY_EXTRACTION_INCOMPLETE";

export class AshbyFormOpeningError extends Error {
  readonly code: AshbyFailureCode;
  readonly safeUserMessage: string;

  constructor(
    code: AshbyFailureCode,
    safeUserMessage = "The Ashby application form could not be opened.",
    cause?: unknown,
  ) {
    super(code, cause === undefined ? undefined : { cause });
    this.name = "AshbyFormOpeningError";
    this.code = code;
    this.safeUserMessage = safeUserMessage;
  }
}

const LEGACY_APPLICATION_ROOT =
  '[data-testid="application-form"], form[data-ashby-application-form], form';
const PRODUCTION_APPLICATION_ROOT =
  'div#form[role="tabpanel"]:has(.ashby-application-form-container)';
const VALID_PRODUCTION_APPLICATION_ROOT = `${PRODUCTION_APPLICATION_ROOT}:has(#_systemfield_name):has(#_systemfield_email)`;
const COLLECTION_FAILURE_MESSAGE =
  "The application form was opened, but CareerOS could not interpret one or more question layouts.";

interface AshbyAdapterOptions {
  hydrationTimeoutMs?: number;
  formOpenTimeoutMs?: number;
  uploadDiagnosticTimeoutMs?: number;
  submissionTimeoutMs?: number;
}

export class AshbyAdapter implements AtsAdapter, ResumeUploadAdapter {
  readonly provider = "ASHBY";
  private readonly verifiedAttachmentNames = new WeakMap<
    Page,
    { url: string; fields: Map<string, string> }
  >();
  readonly capabilities: AtsCapabilities = {
    observation: this,
    readOnlyObservation: {
      safetyContractVersion: "NON_APPLICATION_CHANGING_OBSERVATION_V1",
      discoveryFormSelector:
        '[data-testid="application-form"],form[data-ashby-application-form],div#form[role="tabpanel"]:has(.ashby-application-form-container),form',
      inspectionSession: (url) =>
        ashbyInspectionSession(this.capabilities.readOnlyObservation!, url),
      navigationUrl: (authorizedUrl) => this.readOnlyNavigationUrl(authorizedUrl),
      equivalentDestination: (observedUrl, authorizedUrl) =>
        this.equivalentDestination(observedUrl, authorizedUrl),
      providerDataRequest: (value) => {
        try {
          return ["jobs.ashbyhq.com", "api.ashbyhq.com"].includes(new URL(value).hostname);
        } catch {
          return false;
        }
      },
      classifyRequest: classifyAshbyInspectionRequest,
      awaitForm: (page, ids, report, maximumMs) =>
        this.awaitReadOnlyForm(page, ids, report, maximumMs),
      inspectIdentity: (page) => this.inspectIdentity(page),
      collectObservation: (page) => this.collectObservation(page),
      collectClassifiedObservation: async (page, fields) => {
        const observed = await this.collectObservation(page, fields);
        this.rememberClassification(page, fields);
        return observed;
      },
      inspectEnvironment: async (page) => {
        if ((await page.locator('input[type="password"]').count()) > 0) {
          return "SESSION_EXPIRED";
        }
        return (await this.inspectHumanChallenge(page)) === "HUMAN_CHALLENGE_PRESENT"
          ? "PROVIDER_CHALLENGE_REQUIRED"
          : "AVAILABLE";
      },
      submissionControlAvailable: async (page) => {
        const control = page.getByRole("button", { name: "Submit Application", exact: true });
        return (await control.count()) === 1 && (await control.isVisible());
      },
    },
    guardedSelections: new AshbyGuardedSelections((page) => {
      const saved = this.classifications.get(page);
      return saved?.url === page.url() ? saved.fields : [];
    }, true),
    fieldPreparation: this,
    singleFileUpload: this,
    providerVerification: this,
    materialRetentionVerification: this,
    requiredStateVerification: this,
    humanChallenge: this,
    submission: this,
    humanAnswerCapture: this,
  };
  private readonly classifications = new WeakMap<
    Page,
    { url: string; fields: ClassifiedField[] }
  >();
  private readonly classifiedPages = new WeakSet<Page>();
  private rememberClassification(page: Page, fields: ClassifiedField[]) {
    if (!this.classifiedPages.has(page)) {
      this.classifiedPages.add(page);
      page.on("framenavigated", (frame) => {
        if (frame === page.mainFrame()) {
          this.classifications.delete(page);
        }
      });
    }
    this.classifications.set(page, { url: page.url(), fields: structuredClone(fields) });
  }
  private readonly hydrationTimeoutMs: number;
  private readonly formOpenTimeoutMs: number;
  private readonly uploadDiagnosticTimeoutMs: number;
  private readonly submissionTimeoutMs: number;

  constructor(options: AshbyAdapterOptions = {}) {
    this.hydrationTimeoutMs = options.hydrationTimeoutMs ?? ASHBY_HYDRATION_TIMEOUT_MS;
    this.formOpenTimeoutMs = options.formOpenTimeoutMs ?? ASHBY_FORM_OPEN_TIMEOUT_MS;
    this.uploadDiagnosticTimeoutMs =
      options.uploadDiagnosticTimeoutMs ?? ASHBY_UPLOAD_DIAGNOSTIC_TIMEOUT_MS;
    this.submissionTimeoutMs = options.submissionTimeoutMs ?? ASHBY_SUBMISSION_TIMEOUT_MS;
  }

  canHandle(url: URL): boolean {
    return (
      url.protocol === "https:" &&
      url.hostname === "jobs.ashbyhq.com" &&
      url.username === "" &&
      url.password === ""
    );
  }

  private canonicalDestination(value: string): URL {
    const url = new URL(value);
    if (!this.canHandle(url) || (url.port && url.port !== "443") || url.search) {
      throw new Error("Unsupported observation destination");
    }
    const parts = url.pathname.split("/").filter(Boolean);
    if (parts.length === 3 && parts[2] === "application") {
      parts.pop();
    }
    if (parts.length !== 2) {
      throw new Error("Unsupported observation route");
    }
    url.pathname = "/" + parts.join("/");
    url.hash = "";
    return url;
  }
  private readOnlyNavigationUrl(value: string): string {
    const url = this.canonicalDestination(value);
    url.pathname += "/application";
    return url.toString();
  }
  private equivalentDestination(observed: string, authorized: string): boolean {
    try {
      return (
        this.canonicalDestination(observed).toString() ===
        this.canonicalDestination(authorized).toString()
      );
    } catch {
      return false;
    }
  }
  private async awaitReadOnlyForm(
    page: Page,
    expectedExternalIds: readonly string[] = [],
    report?: (evidence: FormReadinessEvidence) => void,
    maximumMs = this.hydrationTimeoutMs,
  ): Promise<void> {
    const started = Date.now();
    let previous = "",
      stableSince = 0,
      sampleCount = 0;
    let last: FormReadinessEvidence | undefined;
    try {
      while (Date.now() - started < Math.min(this.hydrationTimeoutMs, Math.max(1, maximumMs))) {
        if ((await this.inspectHumanChallenge(page)) === "HUMAN_CHALLENGE_PRESENT") {
          throw Object.assign(new Error("Provider human verification is required."), {
            safeCode: "INSPECTION_PROVIDER_CHALLENGE",
          });
        }
        const sample = await page.evaluate(
          ({ production, ids }) => {
            const providers = [...document.querySelectorAll<HTMLElement>(production)];
            const explicit = [
              ...document.querySelectorAll<HTMLElement>(
                '[data-testid="application-form"],form[data-ashby-application-form]',
              ),
            ];
            const native = [...document.querySelectorAll<HTMLFormElement>("form")].filter((form) =>
              form.querySelector('input:not([type="hidden"]),textarea,select'),
            );
            const candidates = explicit.length ? explicit : providers.length ? providers : native;
            const root = candidates.length === 1 ? candidates[0] : null;
            const visible = (element: Element) => {
              const style = getComputedStyle(element);
              return (
                element.getClientRects().length > 0 &&
                !element.closest('[hidden],[aria-hidden="true"]') &&
                style.display !== "none" &&
                style.visibility !== "hidden"
              );
            };
            const controls = root
              ? [
                  ...root.querySelectorAll<HTMLInputElement>(
                    'input:not([type="hidden"]):not([type="submit"]),textarea,select',
                  ),
                ].filter(
                  (control) =>
                    control.name !== "g-recaptcha-response" &&
                    control.name !== "h-captcha-response" &&
                    (control.type !== "file" || !!(control.name || control.id)),
                )
              : [];
            const missing = ids.filter(
              (id) =>
                !controls.some(
                  (control) =>
                    control.id === id ||
                    control.name === id ||
                    control.closest("[data-field-id]")?.getAttribute("data-field-id") === id ||
                    control.closest("[data-field-path]")?.getAttribute("data-field-path") === id,
                ),
            );
            const submissions = root
              ? [...root.querySelectorAll<HTMLButtonElement>('button,input[type="submit"]')].filter(
                  (control) =>
                    visible(control) &&
                    /^(submit application)$/i.test(
                      (control.textContent || control.value || "").trim(),
                    ),
                )
              : [];
            const primary =
              root?.querySelector(
                ".ashby-application-form-container:has(#_systemfield_name):has(#_systemfield_email)",
              ) ?? root;
            const observedWindow = window as Window & {
              __careerOsReadinessObserver?: {
                root: Element;
                observer: MutationObserver;
                version: number;
              };
            };
            if (root && observedWindow.__careerOsReadinessObserver?.root !== root) {
              observedWindow.__careerOsReadinessObserver?.observer.disconnect();
              const state = {
                root,
                observer: null as MutationObserver | null,
                version: (observedWindow.__careerOsReadinessObserver?.version ?? 0) + 1,
              };
              state.observer = new MutationObserver(() => {
                state.version++;
              });
              state.observer.observe(root, {
                subtree: true,
                childList: true,
                characterData: true,
                attributes: true,
                attributeFilter: [
                  "id",
                  "name",
                  "type",
                  "required",
                  "aria-required",
                  "aria-labelledby",
                  "aria-busy",
                  "aria-hidden",
                  "hidden",
                  "data-loading",
                  "data-state",
                  "data-field-id",
                  "data-question-id",
                  "data-field-path",
                ],
              });
              observedWindow.__careerOsReadinessObserver = state as {
                root: Element;
                observer: MutationObserver;
                version: number;
              };
            }
            const mutationVersion = observedWindow.__careerOsReadinessObserver?.version ?? 0;
            const condition = !root
              ? candidates.length > 1
                ? "CONTAINER_AMBIGUOUS"
                : "CONTAINER_MISSING"
              : !visible(primary!)
                ? "CONTAINER_HIDDEN"
                : root.getAttribute("aria-busy") === "true" ||
                    root.querySelector(
                      '[aria-busy="true"],[data-loading="true"],[data-state="pending"]',
                    )
                  ? "PROVIDER_LOADING"
                  : !controls.length
                    ? "CONTROLS_MISSING"
                    : missing.length
                      ? "EXPECTED_CONTROLS_MISSING"
                      : submissions.length !== 1
                        ? "SUBMISSION_CONTROL_MISSING"
                        : "READY";
            return {
              condition,
              documentState: document.readyState.toUpperCase(),
              container:
                !explicit.length && providers.length ? "PROVIDER" : root ? "NATIVE" : "NONE",
              controlCount: Math.min(2000, controls.length),
              documentCount: Math.min(
                32,
                controls.filter((control) => control.type === "file").length,
              ),
              submissionCount: Math.min(2000, submissions.length),
              childFrameCount: Math.min(2000, document.querySelectorAll("iframe").length),
              missing,
              signature:
                mutationVersion +
                "|" +
                JSON.stringify(
                  controls
                    .map((control) => ({
                      id: control.id,
                      name: control.name,
                      type: control.type,
                      required: control.required,
                      aria: control.getAttribute("aria-required"),
                      visible: visible(
                        control.closest(".ashby-application-form-field-entry") ?? control,
                      ),
                      disabled: control.disabled,
                      options:
                        control instanceof HTMLSelectElement
                          ? [...control.options].map((option) => ({
                              id: option.id,
                              value: option.value,
                              label: option.label,
                            }))
                          : [],
                    }))
                    .sort((a, b) => (a.name || a.id).localeCompare(b.name || b.id)),
                ),
            };
          },
          { production: PRODUCTION_APPLICATION_ROOT, ids: [...expectedExternalIds] },
        );
        sampleCount++;
        const { signature, missing, ...facts } = sample;
        last = {
          ...facts,
          condition: facts.condition as FormReadinessEvidence["condition"],
          documentState: facts.documentState as FormReadinessEvidence["documentState"],
          container: facts.container as FormReadinessEvidence["container"],
          missingExpectedCount: missing.length,
          missingIdentityHashes: missing
            .slice(0, 32)
            .map((id) => createHash("sha256").update(id).digest("hex")),
          sampleCount,
          elapsedMs: Math.min(45000, Date.now() - started),
        };
        if (last.condition === "READY") {
          if (signature !== previous) {
            previous = signature;
            stableSince = Date.now();
          }
          if (Date.now() - stableSince >= 225) {
            report?.(last);
            return;
          }
          last.condition = "STRUCTURE_UNSTABLE";
        } else {
          previous = "";
          stableSince = 0;
        }
        report?.(last);
        await page.waitForTimeout(75);
      }
      const category =
        last?.condition === "SUBMISSION_CONTROL_MISSING"
          ? "SUBMISSION_CAPABILITY_UNAVAILABLE"
          : "INSPECTION_HYDRATION_INCOMPLETE";
      throw Object.assign(new Error("Employer form readiness could not be established."), {
        safeCode: category,
      });
    } finally {
      await page
        .evaluate(() => {
          const observedWindow = window as Window & {
            __careerOsReadinessObserver?: { observer: MutationObserver };
          };
          observedWindow.__careerOsReadinessObserver?.observer.disconnect();
          delete observedWindow.__careerOsReadinessObserver;
        })
        .catch(() => undefined);
    }
  }

  async openApplicationForm(page: Page): Promise<void> {
    if (!this.canHandle(new URL(page.url()))) {
      throw new Error("Ashby application page is outside the supported boundary");
    }
    const legacyRoot = page.locator(LEGACY_APPLICATION_ROOT).first();
    const productionRoot = page.locator(VALID_PRODUCTION_APPLICATION_ROOT).first();
    const rootIsVisible = async () =>
      (await legacyRoot.isVisible().catch(() => false)) ||
      (await productionRoot.isVisible().catch(() => false));
    if (await rootIsVisible()) {
      return;
    }

    const button = page.getByRole("button", { name: "Apply for this Job", exact: true });
    const link = page.getByRole("link", { name: "Apply for this Job", exact: true });
    try {
      await Promise.any([
        legacyRoot.waitFor({ state: "visible", timeout: this.hydrationTimeoutMs }),
        productionRoot.waitFor({ state: "visible", timeout: this.hydrationTimeoutMs }),
        link.waitFor({ state: "visible", timeout: this.hydrationTimeoutMs }),
        button.waitFor({ state: "visible", timeout: this.hydrationTimeoutMs }),
      ]);
    } catch {
      throw new AshbyFormOpeningError("ASHBY_FORM_ENTRY_NOT_FOUND");
    }

    if (await rootIsVisible()) {
      return;
    }

    // Prefer the link when both exact controls are present; activate only one.
    if ((await link.count()) === 1 && (await link.isVisible())) {
      await link.click();
    } else if ((await button.count()) === 1 && (await button.isVisible())) {
      await button.click();
    } else {
      throw new AshbyFormOpeningError("ASHBY_FORM_ENTRY_NOT_FOUND");
    }

    if (!this.canHandle(new URL(page.url()))) {
      throw new Error("Ashby application form redirected outside the supported boundary");
    }
    try {
      await Promise.any([
        legacyRoot.waitFor({ state: "visible", timeout: this.formOpenTimeoutMs }),
        productionRoot.waitFor({ state: "visible", timeout: this.formOpenTimeoutMs }),
      ]);
    } catch {
      throw new AshbyFormOpeningError("ASHBY_FORM_NOT_OPENED");
    }
    if (!this.canHandle(new URL(page.url()))) {
      throw new Error("Ashby application form redirected outside the supported boundary");
    }
  }

  async inspectIdentity(page: Page): Promise<FormIdentity> {
    const url = new URL(page.url());
    if (!this.canHandle(url)) {
      throw new Error("Ashby adapter cannot inspect this URL");
    }
    url.hash = "";
    const segments = url.pathname.split("/").filter(Boolean);
    const applicationRoute = segments.length === 3 && segments[2] === "application";
    const postingRoute = segments.length === 2;
    if (!postingRoute && !applicationRoute) {
      throw new Error("Ashby adapter cannot identify this application route");
    }
    const [organization, requisitionId] = segments;
    if (!organization || !requisitionId || requisitionId === "application") {
      throw new Error("Ashby adapter cannot identify this application route");
    }
    return {
      normalizedFormUrl: url.toString(),
      externalRequisitionId: requisitionId,
      externalFormKey: `ashby:${organization}:${requisitionId}`,
    };
  }

  async collectObservation(
    page: Page,
    progressOrFields?:
      | ClassifiedField[]
      | ((
          phase: import("../ObservationFailure.js").ObservationPhase,
          controlCount?: number,
        ) => Promise<void>),
  ): Promise<FormObservation> {
    const saved = this.classifications.get(page);
    const classifiedFields = Array.isArray(progressOrFields)
      ? progressOrFields
      : saved?.url === page.url()
        ? saved.fields
        : [];
    let result: {
      questions: ObservedQuestion[];
      materialRequirements: FormObservation["materialRequirements"];
    };
    try {
      result = (await page.evaluate(
        ({ legacyRootSelector, productionRootSelector, classifiedFields }) => {
          type RawOption = {
            externalOptionId: string;
            value: string;
            label: string;
            displayOrder: number;
          };
          type RawQuestion = {
            externalQuestionId: string;
            questionText: string;
            answerType: string;
            required: boolean;
            availability?: "AVAILABLE" | "HIDDEN" | "DISABLED";
            pageKey: string;
            displayOrder: number;
            options: RawOption[];
          };
          type RawMaterial = {
            externalFieldId: string;
            materialType: "RESUME" | "COVER_LETTER" | "OTHER";
            label: string;
            required: boolean;
            availability?: "AVAILABLE" | "HIDDEN" | "DISABLED";
            acceptTypes: string | null;
            displayOrder: number;
            pageKey: string;
          };
          // Root priority is explicit and independent of document order. All
          // inspection remains scoped to this one resolved root.
          const productionRoot = document.querySelector<HTMLElement>(productionRootSelector);
          const validProductionRoot =
            productionRoot?.querySelector("#_systemfield_name") &&
            productionRoot.querySelector("#_systemfield_email")
              ? productionRoot
              : null;
          const innerRoot =
            document.querySelector<HTMLElement>(
              '[data-testid="application-form"],form[data-ashby-application-form]',
            ) ??
            validProductionRoot ??
            document.querySelector<HTMLElement>(legacyRootSelector);
          const root = innerRoot?.closest<HTMLElement>("#form") ?? innerRoot;
          if (!root) {
            throw new Error("ASHBY_APPLICATION_ROOT_NOT_FOUND");
          }
          const binding = (control: Element) => {
            if (control instanceof HTMLInputElement && control.type === "file") {
              return undefined;
            }
            const owner = control.closest<HTMLElement>("[data-field-entry-id]");
            const direct = owner
              ? classifiedFields.find((f) => f.renderEntryId === owner.dataset.fieldEntryId)
              : undefined;
            const path =
              control.closest<HTMLElement>("[data-field-path]")?.dataset.fieldPath ||
              control.getAttribute("name") ||
              control.id;
            const appMatches = classifiedFields.filter(
              (f) => f.context.classification === "APPLICATION" && f.context.fieldId === path,
            );
            const field =
              direct ??
              (!control.closest(".ashby-survey-form-container") && appMatches.length === 1
                ? appMatches[0]
                : undefined);
            if (classifiedFields.length && !field) {
              throw new Error("ASHBY_SURVEY_CLASSIFICATION_UNSUPPORTED");
            }
            const survey = !!control.closest(".ashby-survey-form-container");
            if (survey && (!field || field.context.classification !== "SURVEY")) {
              throw new Error("ASHBY_SURVEY_CLASSIFICATION_UNSUPPORTED");
            }
            if (
              field &&
              (!field.visible ||
                field.context.classification === "UNKNOWN" ||
                field.context.confidence !== "VERIFIED" ||
                survey !== (field.context.classification === "SURVEY"))
            ) {
              throw new Error("ASHBY_SURVEY_CLASSIFICATION_UNSUPPORTED");
            }
            return field;
          };
          const labelText = (node: Element | null) => {
            if (!node) {
              return null;
            }
            const structural = node.cloneNode(true) as Element;
            structural
              .querySelectorAll("input, textarea, select, button, [contenteditable]")
              .forEach((control) => control.remove());
            structural
              .querySelectorAll(
                '[data-required-indicator], [aria-label="Required"], [title="Required"]',
              )
              .forEach((marker) => marker.remove());
            structural.querySelectorAll("span,abbr").forEach((marker) => {
              if (marker.textContent?.trim().toLowerCase() === "required") {
                marker.remove();
              }
            });
            return structural.textContent?.trim() || null;
          };
          const labelFor = (
            control: HTMLInputElement | HTMLTextAreaElement | HTMLSelectElement,
          ) => {
            const local = control.closest("[data-field-entry-id]")?.querySelector("label");
            if (binding(control) && local) {
              return labelText(local);
            }
            if (control.id) {
              const label = root.querySelector<HTMLLabelElement>(
                `label[for="${CSS.escape(control.id)}"]`,
              );
              if (labelText(label)) {
                return labelText(label);
              }
            }
            const labelledBy = control.getAttribute("aria-labelledby");
            if (labelledBy) {
              const label = root.querySelector<HTMLElement>(`#${CSS.escape(labelledBy)}`);
              if (labelText(label)) {
                return labelText(label);
              }
            }
            const wrappingLabel = labelText(control.closest("label"));
            return control.getAttribute("aria-label")?.trim() || wrappingLabel || null;
          };
          const associatedLabels = (control: HTMLElement, container?: HTMLElement | null) => {
            const labels = new Set<HTMLElement>();
            const identities = [control.id, control.getAttribute("name")].filter(
              Boolean,
            ) as string[];
            for (const id of identities) {
              root
                .querySelectorAll<HTMLElement>(`label[for="${CSS.escape(id)}"]`)
                .forEach((label) => labels.add(label));
            }
            for (const id of (control.getAttribute("aria-labelledby") ?? "")
              .split(/\s+/)
              .filter(Boolean)) {
              const label = root.querySelector<HTMLElement>(`#${CSS.escape(id)}`);
              if (label) {
                labels.add(label);
              }
            }
            const wrapping = control.closest<HTMLElement>("label");
            if (wrapping) {
              labels.add(wrapping);
            }
            const owner =
              container ??
              control.closest<HTMLElement>(
                ".ashby-application-form-field-entry, [data-field-id], [data-question-id], fieldset",
              );
            if (owner && owner !== root) {
              const candidates = owner.querySelectorAll<HTMLElement>(
                ":scope > legend, :scope > [data-testid='field-label'], :scope > label.ashby-application-form-question-title, :scope > label:not([for])",
              );
              for (const label of candidates) {
                const target = label.getAttribute("for");
                if (
                  !target ||
                  identities.includes(target) ||
                  (binding(control)?.context.fieldId === target &&
                    label.closest("[data-field-entry-id]") ===
                      control.closest("[data-field-entry-id]"))
                ) {
                  labels.add(label);
                }
              }
            }
            const nearest = control.closest<HTMLElement>(
              ".ashby-application-form-field-entry, fieldset",
            );
            if (nearest && nearest !== owner && owner?.contains(nearest)) {
              const peers = [
                ...nearest.querySelectorAll<HTMLInputElement>(
                  'input:not([type="hidden"]), textarea, select',
                ),
              ];
              if (peers.length === 1 && peers[0] === control) {
                nearest
                  .querySelectorAll<HTMLElement>(":scope > label:not([for]), :scope > legend")
                  .forEach((label) => labels.add(label));
              }
            }
            return [...labels];
          };
          const required = (control: HTMLElement, container?: HTMLElement | null) => {
            const signals: boolean[] = [];
            if (control.hasAttribute("required")) {
              signals.push(true);
            }
            const owner =
              container ??
              control.closest<HTMLElement>(
                ".ashby-application-form-field-entry, [data-field-id], [data-question-id], fieldset",
              );
            for (const node of [control, owner]) {
              if (node && node !== root) {
                const aria = node.getAttribute("aria-required"),
                  data = node.getAttribute("data-required");
                for (const value of [aria, data]) {
                  if (value !== null) {
                    if (!["true", "false"].includes(value)) {
                      throw new Error("ASHBY_REQUIREDNESS_UNDETERMINED");
                    }
                    signals.push(value === "true");
                  }
                }
              }
            }
            const labels = associatedLabels(control, owner);
            for (const label of labels) {
              for (const value of [
                label.getAttribute("aria-required"),
                label.getAttribute("data-required"),
              ]) {
                if (value !== null) {
                  if (!["true", "false"].includes(value)) {
                    throw new Error("ASHBY_REQUIREDNESS_UNDETERMINED");
                  }
                  signals.push(value === "true");
                }
              }
              const providerTitle =
                label.classList.contains("ashby-application-form-question-title") ||
                (owner?.classList.contains("ashby-application-form-field-entry") &&
                  label.getAttribute("for") !== null);
              if (providerTitle) {
                const marker = ["::before", "::after"].map((pseudo) =>
                  getComputedStyle(label, pseudo).content.replace(/^["']|["']$/g, ""),
                );
                if (marker.includes("*")) {
                  signals.push(true);
                } else if (
                  !signals.includes(true) &&
                  /\brequired\b|_required_/i.test(label.className)
                ) {
                  throw new Error("ASHBY_REQUIREDNESS_UNDETERMINED");
                }
              }
              for (const marker of label.querySelectorAll<HTMLElement>(
                "[data-required-indicator], [aria-label], [title], span, abbr",
              )) {
                const meaning = (
                  marker.getAttribute("aria-label") ??
                  marker.getAttribute("title") ??
                  marker.textContent ??
                  ""
                )
                  .trim()
                  .toLowerCase();
                if (
                  meaning === "required" ||
                  marker.getAttribute("data-required-indicator") === "true"
                ) {
                  signals.push(true);
                }
              }
            }
            if (signals.includes(true) && signals.includes(false)) {
              throw new Error("ASHBY_REQUIREDNESS_UNDETERMINED");
            }
            // Absence of an indicator is optional only in an identified, associated question.
            if (!signals.length && !labels.length && !control.hasAttribute("aria-label")) {
              throw new Error("ASHBY_REQUIREDNESS_UNDETERMINED");
            }
            return signals.includes(true);
          };
          const availability = (
            control: HTMLInputElement | HTMLTextAreaElement | HTMLSelectElement,
            container?: HTMLElement | null,
          ) => {
            const owner =
              control.closest<HTMLElement>(".ashby-application-form-field-entry") ??
              container ??
              control.closest<HTMLElement>("label") ??
              control;
            if (control.disabled || owner.getAttribute("aria-disabled") === "true") {
              return "DISABLED" as const;
            }
            if (
              owner.hidden ||
              owner.closest('[hidden], [aria-hidden="true"]') ||
              getComputedStyle(owner).display === "none" ||
              getComputedStyle(owner).visibility === "hidden"
            ) {
              return "HIDDEN" as const;
            }
            return "AVAILABLE" as const;
          };
          const files = Array.from(root.querySelectorAll<HTMLInputElement>('input[type="file"]'));
          if (files.some((file) => file.closest(".ashby-survey-form-container"))) {
            throw new Error("ASHBY_SURVEY_FIELD_TYPE_UNSUPPORTED");
          }
          const materialRequirements = files
            .map((file, displayOrder): RawMaterial | null => {
              const externalFieldId = file.name || file.id;
              if (!externalFieldId) {
                return null;
              } // Ignore anonymous upload-widget internals.
              const label = labelFor(file);
              if (!label) {
                throw new Error("ASHBY_STABLE_FIELD_ID_MISSING");
              }
              return {
                externalFieldId,
                materialType:
                  externalFieldId === "_systemfield_resume"
                    ? "RESUME"
                    : /(^|\b)cover[\s_-]*letter(\b|$)/i.test(`${externalFieldId} ${label}`)
                      ? "COVER_LETTER"
                      : "OTHER",
                label,
                required: required(
                  file,
                  file.closest<HTMLElement>('[data-required], [aria-required="true"]'),
                ),
                acceptTypes: file.getAttribute("accept"),
                ...(availability(
                  file,
                  file.closest<HTMLElement>(".ashby-application-form-field-entry"),
                ) !== "AVAILABLE"
                  ? {
                      availability: availability(
                        file,
                        file.closest<HTMLElement>(".ashby-application-form-field-entry"),
                      ),
                    }
                  : {}),
                displayOrder,
                pageKey: "application",
              };
            })
            .filter((material): material is RawMaterial => material !== null);

          const controls = Array.from(
            root.querySelectorAll<HTMLInputElement | HTMLTextAreaElement | HTMLSelectElement>(
              'input:not([type="hidden"]):not([type="submit"]):not([type="file"]), textarea, select',
            ),
          ).filter(
            (control) =>
              control.name !== "g-recaptcha-response" &&
              !control.closest("[data-recaptcha], .g-recaptcha"),
          );
          const yesNoWidgets = Array.from(
            root.querySelectorAll<HTMLElement>(".ashby-application-form-field-entry"),
          )
            .map((entry) => {
              const checkboxes = Array.from(
                entry.querySelectorAll<HTMLInputElement>('input[type="checkbox"]'),
              );
              if (checkboxes.length !== 1) {
                return null;
              }
              const checkbox = checkboxes[0]!;
              if (!checkbox.name || checkbox.id || checkbox.getAttribute("value") !== null) {
                return null;
              }
              const buttons = Array.from(entry.querySelectorAll<HTMLButtonElement>("button"));
              if (
                buttons.length !== 2 ||
                buttons[0]?.textContent?.trim() !== "Yes" ||
                buttons[1]?.textContent?.trim() !== "No"
              ) {
                return null;
              }
              const questionLabel = entry.querySelector<HTMLLabelElement>(":scope > label");
              const questionText = labelText(questionLabel ?? null);
              if (!questionText) {
                throw new Error("ASHBY_UNSUPPORTED_LAYOUT");
              }
              return { entry, checkbox, questionText, buttons };
            })
            .filter((widget): widget is NonNullable<typeof widget> => widget !== null);
          const yesNoControls = new Set(yesNoWidgets.map((widget) => widget.checkbox));
          const isSearchableSelect = (
            control: HTMLInputElement | HTMLTextAreaElement | HTMLSelectElement,
          ) =>
            control instanceof HTMLInputElement &&
            control.type.toLowerCase() === "text" &&
            control.getAttribute("role") === "combobox" &&
            control.getAttribute("aria-autocomplete") === "list" &&
            control.getAttribute("aria-haspopup") === "listbox" &&
            (control.closest(".ashby-application-form-field-entry") !== null ||
              control.closest(".ashby-application-form-input-autocomplete") !== null ||
              control.closest("[data-field-path][data-field-entry-id]") !== null);
          const searchableOwner = (
            control: HTMLInputElement | HTMLTextAreaElement | HTMLSelectElement,
          ) => {
            const entry = control.closest<HTMLElement>(".ashby-application-form-field-entry");
            const isProviderFieldOwner = (owner: HTMLElement) => {
              if (owner === root || owner.tagName === "FORM" || owner.tagName === "SECTION") {
                return false;
              }
              if (!owner.dataset.fieldPath?.trim() || !owner.dataset.fieldEntryId?.trim()) {
                return false;
              }
              if (entry) {
                if (owner === entry || entry.contains(owner)) {
                  return true;
                }
                return (
                  owner.contains(entry) &&
                  owner.querySelectorAll(".ashby-application-form-field-entry").length === 1
                );
              }
              if (!owner.contains(control)) {
                return false;
              }
              const editable = Array.from(
                owner.querySelectorAll<HTMLInputElement | HTMLTextAreaElement | HTMLSelectElement>(
                  'input:not([type="hidden"]):not([type="submit"]), textarea, select',
                ),
              ).filter((candidate) => !candidate.disabled);
              return editable.length === 1 && editable[0] === control;
            };
            const owners: HTMLElement[] = [];
            let candidate: HTMLElement | null = control;
            while (candidate && candidate !== root) {
              if (isProviderFieldOwner(candidate)) {
                owners.push(candidate);
              }
              candidate = candidate.parentElement;
            }
            if (owners.length === 0) {
              throw new Error("ASHBY_SEARCHABLE_SELECT_IDENTITY_MISSING");
            }
            if (owners.length > 1) {
              throw new Error("ASHBY_SEARCHABLE_SELECT_IDENTITY_AMBIGUOUS");
            }
            const owner = owners[0]!;
            const path = owner.dataset.fieldPath?.trim();
            const fieldEntryId = owner.dataset.fieldEntryId?.trim();
            if (!path || !fieldEntryId) {
              throw new Error("ASHBY_SEARCHABLE_SELECT_IDENTITY_MISSING");
            }
            const matchingPaths = Array.from(
              root.querySelectorAll<HTMLElement>("[data-field-path][data-field-entry-id]"),
            ).filter(
              (pathOwner) =>
                (binding(control)?.context.classification === "SURVEY"
                  ? pathOwner.dataset.fieldEntryId === owner.dataset.fieldEntryId
                  : !pathOwner.closest(".ashby-survey-form-container")) &&
                pathOwner.dataset.fieldPath?.trim() === path &&
                pathOwner !== root &&
                pathOwner.tagName !== "FORM" &&
                pathOwner.tagName !== "SECTION" &&
                (pathOwner === owner ||
                  pathOwner.classList.contains("ashby-application-form-field-entry") ||
                  pathOwner.closest(".ashby-application-form-field-entry") !== null ||
                  pathOwner.querySelectorAll(".ashby-application-form-field-entry").length === 1),
            );
            if (matchingPaths.length !== 1) {
              throw new Error("ASHBY_SEARCHABLE_SELECT_IDENTITY_AMBIGUOUS");
            }
            return { owner, path };
          };
          const candidates = Array.from(
            root.querySelectorAll<HTMLElement>(
              "[data-field-id], [data-question-id], .ashby-application-form-field, fieldset",
            ),
          ).filter(
            (candidate, index, all) =>
              !all.some(
                (other, otherIndex) =>
                  otherIndex !== index &&
                  other.contains(candidate) &&
                  (other.hasAttribute("data-field-id") || other.hasAttribute("data-question-id")),
              ),
          );
          const groups: Array<{ container: HTMLElement | null; controls: typeof controls }> =
            candidates
              .map((container) => ({
                container,
                controls: controls.filter(
                  (control) =>
                    !yesNoControls.has(control as HTMLInputElement) && container.contains(control),
                ),
              }))
              .filter(
                (group) =>
                  group.controls.length > 0 &&
                  !(
                    group.controls.some((control) => isSearchableSelect(control)) &&
                    !group.container.hasAttribute("data-field-id") &&
                    !group.container.hasAttribute("data-question-id")
                  ),
              );
          const assigned = new Set(groups.flatMap((group) => group.controls));
          const nativeGroups = new Map<string, typeof controls>();
          const searchablePaths = new Set<string>();
          controls
            .filter(
              (control) =>
                !assigned.has(control) && !yesNoControls.has(control as HTMLInputElement),
            )
            .forEach((control) => {
              if (isSearchableSelect(control)) {
                const { owner, path } = searchableOwner(control);
                if (searchablePaths.has(binding(control)?.canonicalId ?? path)) {
                  throw new Error("ASHBY_SEARCHABLE_SELECT_IDENTITY_AMBIGUOUS");
                }
                searchablePaths.add(binding(control)?.canonicalId ?? path);
                groups.push({ container: owner, controls: [control] });
                return;
              }
              const key = binding(control)?.canonicalId ?? (control.name || control.id);
              if (!key) {
                throw new Error("ASHBY_STABLE_FIELD_ID_MISSING");
              }
              nativeGroups.set(key, [...(nativeGroups.get(key) ?? []), control]);
            });
          nativeGroups.forEach((groupControls) =>
            groups.push({ container: null, controls: groupControls }),
          );
          groups.sort(
            (left, right) =>
              controls.indexOf(left.controls[0]!) - controls.indexOf(right.controls[0]!),
          );

          const orderedQuestions = groups.map(({ container, controls: groupControls }) => {
            const first = groupControls[0]!;
            const externalQuestionId =
              container?.dataset.fieldId ??
              container?.dataset.questionId ??
              container?.dataset.fieldPath ??
              (first.name || first.id);
            if (!externalQuestionId) {
              throw new Error("ASHBY_STABLE_FIELD_ID_MISSING");
            }
            const labelNode = container?.querySelector(
              'legend, [data-testid="field-label"], label',
            );
            const questionText = labelText(labelNode ?? null) || labelFor(first);
            if (!questionText) {
              throw new Error("ASHBY_UNSUPPORTED_LAYOUT");
            }
            const isRequired = groupControls.some((control) => required(control, container));
            const inputTypes = groupControls
              .filter((control): control is HTMLInputElement => control instanceof HTMLInputElement)
              .map((control) => control.type.toLowerCase());

            let answerType: RawQuestion["answerType"] = "TEXT";
            if (isSearchableSelect(first)) {
              answerType = "SINGLE_SELECT";
            } else if (first instanceof HTMLSelectElement) {
              answerType = first.multiple ? "MULTI_SELECT" : "SINGLE_SELECT";
            } else if (inputTypes.length > 0 && inputTypes.every((type) => type === "radio")) {
              answerType = "SINGLE_SELECT";
            } else if (inputTypes.length > 0 && inputTypes.every((type) => type === "checkbox")) {
              answerType = groupControls.length > 1 ? "MULTI_SELECT" : "BOOLEAN";
            } else if (inputTypes.includes("number")) {
              answerType = "NUMBER";
            }

            let options: RawOption[] = [];
            if (first instanceof HTMLSelectElement) {
              options = Array.from(first.options)
                .filter((option) => option.value !== "")
                .map((option, index) => ({
                  externalOptionId: option.dataset.optionId ?? (option.id || option.value),
                  value: option.value,
                  label: option.textContent?.trim() ?? option.value,
                  displayOrder: index,
                }));
            } else if (
              (answerType === "SINGLE_SELECT" || answerType === "MULTI_SELECT") &&
              !isSearchableSelect(first)
            ) {
              let hasLabelDerivedRadioValue = false;
              options = groupControls.map((control, index) => {
                const input = control as HTMLInputElement;
                const labelScope =
                  binding(input)?.context.classification === "SURVEY"
                    ? input.closest("[data-field-entry-id]")
                    : document;
                const label = input.id
                  ? labelScope?.querySelector<HTMLLabelElement>(
                      `label[for="${CSS.escape(input.id)}"]`,
                    )
                  : null;
                const optionLabel = label?.textContent?.trim();
                const explicitValue = input.getAttribute("value")?.trim();
                const missingRadioValue = input.type.toLowerCase() === "radio" && !explicitValue;
                if (missingRadioValue && !optionLabel) {
                  throw new Error("ASHBY_UNSUPPORTED_LAYOUT");
                }
                hasLabelDerivedRadioValue ||= missingRadioValue;
                return {
                  externalOptionId: (() => {
                    const field = binding(input);
                    return field?.context.classification === "SURVEY" &&
                      field.fieldType === "ValueSelect" &&
                      input.type === "radio" &&
                      input.id === `${field.renderEntryId}-labeled-radio-${index}` &&
                      field.renderEntryId.endsWith("_" + field.context.fieldId) &&
                      /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}_/i.test(
                        field.renderEntryId,
                      )
                      ? `${field.context.fieldId}-labeled-radio-${index}`
                      : (input.dataset.optionId ?? (input.id || input.name));
                  })(),
                  value: missingRadioValue ? optionLabel! : input.value,
                  label: optionLabel ?? input.value,
                  displayOrder: index,
                };
              });
              const values = options.map((option) => option.value);
              if (hasLabelDerivedRadioValue && new Set(values).size !== values.length) {
                throw new Error("ASHBY_UNSUPPORTED_LAYOUT");
              }
            }
            if (
              (answerType === "SINGLE_SELECT" || answerType === "MULTI_SELECT") &&
              !isSearchableSelect(first) &&
              options.length === 0
            ) {
              throw new Error("ASHBY_UNSUPPORTED_LAYOUT");
            }
            return {
              control: first,
              question: {
                externalQuestionId,
                questionText,
                answerType,
                required: isRequired,
                ...(availability(first, container) !== "AVAILABLE"
                  ? { availability: availability(first, container) }
                  : {}),
                pageKey: "application",
                displayOrder: 0,
                options,
              } as RawQuestion,
            };
          });
          yesNoWidgets.forEach((widget) =>
            orderedQuestions.push({
              control: widget.checkbox,
              question: {
                externalQuestionId: widget.checkbox.name,
                questionText: widget.questionText,
                answerType: "BOOLEAN",
                required: required(widget.checkbox, widget.entry),
                ...(availability(widget.checkbox, widget.entry) !== "AVAILABLE"
                  ? { availability: availability(widget.checkbox, widget.entry) }
                  : {}),
                pageKey: "application",
                displayOrder: 0,
                options: [
                  { externalOptionId: "true", value: "Yes", label: "Yes", displayOrder: 0 },
                  { externalOptionId: "false", value: "No", label: "No", displayOrder: 1 },
                ],
              },
            }),
          );
          orderedQuestions.sort(
            (left, right) => controls.indexOf(left.control) - controls.indexOf(right.control),
          );
          const questions = orderedQuestions.map(({ question, control }, displayOrder) => {
            const field = binding(control);
            const expectedTypes: Record<string, string> = {
              String: "TEXT",
              Email: "TEXT",
              Phone: "TEXT",
              LongText: "TEXT",
              Number: "NUMBER",
              Boolean: "BOOLEAN",
              ValueSelect: "SINGLE_SELECT",
              MultiValueSelect: "MULTI_SELECT",
            };
            if (
              field?.context.classification === "SURVEY" &&
              expectedTypes[field.fieldType] !== question.answerType
            ) {
              throw new Error("ASHBY_SURVEY_FIELD_TYPE_UNSUPPORTED");
            }
            if (
              field?.context.classification === "SURVEY" &&
              question.availability &&
              question.availability !== "AVAILABLE"
            ) {
              throw new Error("ASHBY_SURVEY_CONDITIONAL_UNSUPPORTED");
            }
            if (
              field &&
              (field.required !== question.required ||
                field.context.fieldId !==
                  (control.closest<HTMLElement>("[data-field-path]")?.dataset.fieldPath ||
                    control.getAttribute("name") ||
                    control.id))
            ) {
              throw new Error("ASHBY_REQUIREDNESS_UNDETERMINED");
            }
            return {
              ...question,
              displayOrder,
              fieldEvidence: {
                constraints: {
                  observed: true,
                  pattern: control.getAttribute("pattern"),
                  min: control.getAttribute("min"),
                  max: control.getAttribute("max"),
                  inputMode: control.getAttribute("inputmode"),
                  validationMessage:
                    "validity" in control &&
                    control.validity.customError &&
                    !control.value &&
                    "validationMessage" in control
                      ? String(control.validationMessage).slice(0, 1000)
                      : null,
                  customError: "validity" in control && Boolean(control.validity.customError),
                },
                ...((control instanceof HTMLInputElement ||
                  control instanceof HTMLTextAreaElement) &&
                control.maxLength >= 0
                  ? { maxLength: control.maxLength }
                  : {}),
                placeholder: control.getAttribute("placeholder"),
                instructions:
                  control
                    .getAttribute("aria-describedby")
                    ?.split(/\s+/)
                    .map((id) => document.getElementById(id)?.textContent ?? "")
                    .join(" ") || null,
                interactionKind:
                  control.getAttribute("role") === "combobox" ||
                  control.hasAttribute("list") ||
                  control.hasAttribute("aria-autocomplete")
                    ? "AUTOCOMPLETE"
                    : control instanceof HTMLSelectElement
                      ? "NATIVE_SELECT"
                      : "PLAIN",
                accessibleLabel: question.questionText,
                inputName: control.getAttribute("name"),
                inputId: control.id || null,
                inputType:
                  control instanceof HTMLSelectElement
                    ? "select"
                    : control instanceof HTMLTextAreaElement
                      ? "textarea"
                      : control instanceof HTMLInputElement
                        ? control.type
                        : null,
                autocomplete: control.getAttribute("autocomplete"),
                scopeLabel:
                  control
                    .closest("fieldset")
                    ?.querySelector(":scope > legend")
                    ?.textContent?.trim() ||
                  field?.context.sectionLabel ||
                  null,
              },
              ...(field ? { externalQuestionId: field.canonicalId, context: field.context } : {}),
            };
          });
          for (const q of questions.filter((q) => q.context?.classification === "SURVEY")) {
            if (
              new Set(q.options.map((o) => o.externalOptionId)).size !== q.options.length ||
              new Set(q.options.map((o) => o.value)).size !== q.options.length
            ) {
              throw new Error("ASHBY_SURVEY_IDENTITY_AMBIGUOUS");
            }
          }
          for (const field of classifiedFields.filter((f) => f.visible)) {
            if (!questions.some((q) => q.externalQuestionId === field.canonicalId)) {
              throw new Error("ASHBY_SURVEY_EXTRACTION_INCOMPLETE");
            }
          }
          return { questions, materialRequirements };
        },
        {
          legacyRootSelector: LEGACY_APPLICATION_ROOT,
          productionRootSelector: PRODUCTION_APPLICATION_ROOT,
          classifiedFields,
        },
      )) as {
        questions: ObservedQuestion[];
        materialRequirements: FormObservation["materialRequirements"];
      };
    } catch (error) {
      const message = error instanceof Error ? error.message : "";
      const code = (
        [
          "ASHBY_APPLICATION_ROOT_NOT_FOUND",
          "ASHBY_STABLE_FIELD_ID_MISSING",
          "ASHBY_SEARCHABLE_SELECT_IDENTITY_MISSING",
          "ASHBY_SEARCHABLE_SELECT_IDENTITY_AMBIGUOUS",
          "ASHBY_REQUIREDNESS_UNDETERMINED",
          "ASHBY_UNSUPPORTED_LAYOUT",
          "ASHBY_SURVEY_CLASSIFICATION_UNSUPPORTED",
          "ASHBY_SURVEY_IDENTITY_AMBIGUOUS",
          "ASHBY_SURVEY_FIELD_TYPE_UNSUPPORTED",
          "ASHBY_SURVEY_CONDITIONAL_UNSUPPORTED",
          "ASHBY_SURVEY_EXTRACTION_INCOMPLETE",
        ] as AshbyFailureCode[]
      ).find((value) => message.includes(value));
      const resolvedCode = code ?? "ASHBY_UNSUPPORTED_LAYOUT";
      throw new AshbyFormOpeningError(
        resolvedCode,
        resolvedCode === "ASHBY_APPLICATION_ROOT_NOT_FOUND"
          ? "The Ashby application form could not be opened."
          : COLLECTION_FAILURE_MESSAGE,
        error,
      );
    }
    if (!result.questions.length && !result.materialRequirements.length) {
      throw new AshbyFormOpeningError("ASHBY_UNSUPPORTED_LAYOUT", COLLECTION_FAILURE_MESSAGE);
    }
    return result;
  }

  async prepareFields(
    page: Page,
    fields: ApprovedFieldPlanItem[],
  ): Promise<FieldPreparationResult[]> {
    const results: FieldPreparationResult[] = [];
    let structurallyBlocked = false;
    for (const field of fields) {
      if (structurallyBlocked) {
        results.push(
          result(field.id, "SKIPPED", "Not attempted after structural identity failure"),
        );
        continue;
      }
      if (!field.externalId?.trim()) {
        results.push(result(field.id, "FAILED", "Approved field identity is unavailable"));
        structurallyBlocked = true;
        continue;
      }
      // The frozen ATS identity is the only DOM mapping authority. canonicalKey
      // describes answer semantics and must never be used as a selector fallback.
      const locator = page.locator(buildAshbyExactIdentitySelector(field.externalId));
      const matchCount = await locator.count();
      if (matchCount === 0) {
        results.push(result(field.id, "FAILED", "Approved field identity was not found"));
        structurallyBlocked = true;
        continue;
      }
      if (matchCount > 1) {
        results.push(result(field.id, "FAILED", "Approved field identity was ambiguous"));
        structurallyBlocked = true;
        continue;
      }
      try {
        const matches = await locator.evaluate((element, approved) => {
          if (
            !(element instanceof HTMLInputElement || element instanceof HTMLTextAreaElement) ||
            element.disabled ||
            element.getClientRects().length === 0 ||
            getComputedStyle(element).visibility === "hidden"
          ) {
            return false;
          }
          if (approved.answerType === "BOOLEAN") {
            return (
              element instanceof HTMLInputElement &&
              element.type === "checkbox" &&
              element.checked === approved.booleanValue
            );
          }
          return (
            element.value ===
            (approved.answerType === "NUMBER"
              ? String(approved.numberValue)
              : (approved.textValue ?? ""))
          );
        }, field);
        if (
          matches &&
          !(await locator.evaluate(
            (e) =>
              (e instanceof HTMLInputElement || e instanceof HTMLTextAreaElement) &&
              !e.validity.valid,
          ))
        ) {
          results.push(
            result(
              field.id,
              "PREPARED",
              "Approved value already present and verified",
              new Date().toISOString(),
            ),
          );
          continue;
        }
        if (field.answerType === "SINGLE_SELECT") {
          // Native selection reuses the existing exact-option restoration contract.
          // Surveys and custom widgets keep their separate guarded capability boundary.
          if (
            !(await locator.evaluate(
              (e) =>
                e instanceof HTMLSelectElement &&
                !e.multiple &&
                !e.disabled &&
                e.getClientRects().length > 0,
            ))
          ) {
            throw new Error("Native select required");
          }
          const before = await this.collectObservation(page);
          const questions = before.questions.filter(
            (q) =>
              q.externalQuestionId === field.externalId &&
              q.answerType === "SINGLE_SELECT" &&
              q.context?.classification !== "SURVEY",
          );
          if (questions.length !== 1) {
            throw new Error("Approved select identity changed");
          }
          const q = questions[0]!,
            selected = JSON.parse(field.textValue ?? "null") as unknown;
          const option = this.exactOption(q, selected);
          if (q.options.filter((o) => o.value === option.value).length !== 1) {
            throw new Error("Approved option value is ambiguous");
          }
          await this.restoreSingleSelection(page, locator, q, selected);
          if (
            (await locator.inputValue()) !== option.value ||
            JSON.stringify(before) !== JSON.stringify(await this.collectObservation(page))
          ) {
            throw new Error("Selection readback or form structure changed");
          }
          results.push(result(field.id, "PREPARED", null, new Date().toISOString()));
          continue;
        }
        if (field.answerType === "BOOLEAN") {
          if ((await prepareAshbyVisibleBoolean(locator, field.booleanValue)) === null) {
            if (field.booleanValue) {
              await locator.check();
            } else {
              await locator.uncheck();
            }
          }
          if ((await locator.isChecked()) !== field.booleanValue) {
            throw new Error("Boolean readback mismatch");
          }
        } else {
          const value =
            field.answerType === "NUMBER" ? String(field.numberValue) : (field.textValue ?? "");
          await locator.fill(value);
          if ((await locator.inputValue()) !== value) {
            throw new Error("Field readback mismatch");
          }
        }
        if (
          !(await locator.evaluate(
            (e) =>
              !(
                e instanceof HTMLInputElement ||
                e instanceof HTMLTextAreaElement ||
                e instanceof HTMLSelectElement
              ) || e.validity.valid,
          ))
        ) {
          throw new Error("Native validation readback failed");
        }
        results.push(result(field.id, "PREPARED", null, new Date().toISOString()));
      } catch {
        structurallyBlocked = true;
        results.push(result(field.id, "FAILED", "The approved field could not be verified"));
      }
    }
    return results;
  }

  async inspectResumeUploadControl(
    page: Page,
    externalId: string,
  ): Promise<"EMPTY" | "EXISTING_FILE_PRESENT" | "UNKNOWN" | "MISSING" | "AMBIGUOUS"> {
    if (externalId !== "_systemfield_resume") {
      return "MISSING";
    }
    return this.inspectFileControl(page, externalId);
  }

  async inspectFileControl(
    page: Page,
    externalId: string,
  ): Promise<"EMPTY" | "EXISTING_FILE_PRESENT" | "UNKNOWN" | "MISSING" | "AMBIGUOUS"> {
    if (!externalId.trim()) {
      return "MISSING";
    }
    const locator = page.locator(
      `input[type="file"][id="${escapeUploadIdentity(externalId)}"],input[type="file"][name="${escapeUploadIdentity(externalId)}"]`,
    );
    const count = await locator.count();
    if (count === 0) {
      return "MISSING";
    }
    if (count > 1) {
      return "AMBIGUOUS";
    }
    return locator.evaluate((element: HTMLInputElement) => {
      if (element.type !== "file" || element.disabled) {
        return "UNKNOWN";
      }
      if (element.files && element.files.length > 0) {
        return "EXISTING_FILE_PRESENT";
      }
      return element.value ? "EXISTING_FILE_PRESENT" : "EMPTY";
    });
  }

  async inspectMaterialRetention(page: Page, externalId: string, expectedFilename?: string) {
    const saved = this.verifiedAttachmentNames.get(page);
    if (saved?.url === page.url()) {
      expectedFilename ??= saved.fields.get(externalId);
    }
    const started = Date.now();

    const controls = page.locator(
      `input[type="file"][id="${escapeUploadIdentity(externalId)}"],input[type="file"][name="${escapeUploadIdentity(externalId)}"]`,
    );
    const count = await controls.count();
    if (count === 0) {
      return { outcome: "MISSING" as const, evidence: emptyRetention(0, Date.now() - started) };
    }
    if (count > 1) {
      return {
        outcome: "AMBIGUOUS" as const,
        evidence: emptyRetention(Math.min(20, count), Date.now() - started),
      };
    }
    const observed = await controls.evaluate((element: HTMLInputElement, expectedFilename) => {
      const scope = (element.closest(
        ".ashby-application-form-field-entry, [data-upload-state],[data-state],[data-testid],fieldset",
      ) ??
        element.parentElement?.parentElement ??
        element.parentElement) as HTMLElement | null;
      const nodes = scope
        ? [
            scope,
            ...Array.from(
              scope.querySelectorAll<HTMLElement>("[data-upload-state],[data-state],[data-status]"),
            ),
          ]
        : [];
      const states = nodes
        .map(
          (node) =>
            `${node.dataset.uploadState ?? ""} ${node.dataset.state ?? ""} ${node.dataset.status ?? ""}`,
        )
        .join(" ")
        .toLowerCase();
      const buttons = scope
        ? Array.from(scope.querySelectorAll<HTMLElement>('button,[role="button"]')).filter(
            (node) =>
              node.getClientRects().length > 0 && getComputedStyle(node).visibility !== "hidden",
          )
        : [];
      const action = (node: HTMLElement) =>
        `${node.dataset.action ?? ""} ${node.dataset.testid ?? ""} ${node.getAttribute("aria-label") ?? ""} ${node.innerText.trim()}`.toLowerCase();
      const remove = buttons.some((node) =>
        /(?:^|[-_ ])(remove|delete|clear)(?:[-_ ]|$)/.test(action(node)),
      );
      const replace = buttons.some((node) =>
        /(?:^|[-_ ])(replace|change)(?:[-_ ]|$)/.test(action(node)),
      );
      const attachment = /(uploaded|attached|complete|success)/.test(states);
      const status = nodes.length > 0 || !!scope?.querySelector('[role="status"],[aria-live]');
      const typed = (element.files?.length ?? 0) > 0 || element.value.length > 0;
      const visibleFailure =
        /(error|failed|rejected)/.test(states) ||
        (!!scope &&
          Array.from(
            scope.querySelectorAll<HTMLElement>('[role="alert"],[aria-invalid="true"]'),
          ).some(
            (node) =>
              node.getClientRects().length > 0 &&
              getComputedStyle(node).visibility !== "hidden" &&
              /(invalid|reject|failed|too large|unsupported)/i.test(node.innerText),
          ));
      const uploadPending =
        /(uploading|processing|progress|pending)/.test(states) ||
        !!scope?.querySelector('[role="progressbar"],[aria-busy="true"]');
      const pending =
        visibleFailure ||
        uploadPending ||
        !!scope?.querySelector('[role="progressbar"],[aria-busy="true"],[aria-invalid="true"]');
      const additional = buttons.some((node) => {
        if (
          element.hidden &&
          !node.dataset.action &&
          /^upload file$/i.test(node.innerText.trim())
        ) {
          return false;
        }
        return (
          node.getAttribute("type") !== "submit" &&
          /(?:^|[\s_-])(upload|attach|save|continue|confirm)(?:[\s_-]|$)/i.test(action(node))
        );
      });
      const filename =
        expectedFilename ?? (element.files?.length === 1 ? element.files[0]?.name : null);
      const filenameVisible =
        !!filename &&
        !!scope &&
        Array.from(scope.querySelectorAll<HTMLElement>("span,a,p,div")).some(
          (node) =>
            node.getClientRects().length > 0 &&
            getComputedStyle(node).visibility !== "hidden" &&
            node.innerText.trim() === filename,
        );
      const visibleNames = new Set(
        scope
          ? Array.from(
              scope.querySelectorAll<HTMLElement>(
                "[data-filename],[data-file-name],.filename,span,a,p,div",
              ),
            )
              .filter(
                (node) =>
                  node.getClientRects().length > 0 &&
                  getComputedStyle(node).visibility !== "hidden",
              )
              .map(
                (node) => node.dataset.filename ?? node.dataset.fileName ?? node.innerText.trim(),
              )
              .filter((name) => /^[^\r\n]{1,240}\.[a-z0-9]{1,10}$/i.test(name))
          : [],
      );
      const ambiguousFilename = visibleNames.size > 1;
      const otherFileVisible =
        !!scope &&
        Array.from(
          scope.querySelectorAll<HTMLElement>(
            "[data-filename],[data-file-name],.filename,span,a,p,div",
          ),
        ).some(
          (node) =>
            node.getClientRects().length > 0 &&
            getComputedStyle(node).visibility !== "hidden" &&
            (!!node.dataset.filename ||
              !!node.dataset.fileName ||
              /^[^\r\n]{1,240}\.[a-z0-9]{1,10}$/i.test(node.innerText.trim())),
        );
      return {
        visibleFilenames: Array.from(visibleNames).slice(0, 4),
        visibleFailure,
        uploadPending,
        pendingProviderState:
          pending ||
          additional ||
          ambiguousFilename ||
          (otherFileVisible && !!filename && !filenameVisible) ||
          !scope ||
          scope.getClientRects().length === 0 ||
          getComputedStyle(scope).visibility === "hidden",
        candidateCount: 1,
        controlConnected: element.isConnected,
        controlEnabled: !element.disabled,
        rawControlNonEmpty: typed,
        attachmentIndicatorPresent: attachment || filenameVisible || otherFileVisible,
        removeIndicatorPresent: remove,
        replaceIndicatorPresent: replace,
        statusIndicatorPresent: status,
        typedFileStatePresent: typed,
        requirementSatisfied:
          !!scope &&
          scope.querySelectorAll('input[type="file"]').length === 1 &&
          scope.getClientRects().length > 0 &&
          getComputedStyle(scope).visibility !== "hidden" &&
          !pending &&
          !additional &&
          !ambiguousFilename &&
          (!otherFileVisible || !filename || filenameVisible) &&
          (attachment || remove || replace || filenameVisible),
        observationDurationMs: 0,
      };
    }, expectedFilename);
    const { pendingProviderState, visibleFailure, uploadPending, visibleFilenames, ...evidence } =
      observed;
    evidence.observationDurationMs = Math.min(60000, Date.now() - started);
    if (
      evidence.requirementSatisfied &&
      (evidence.rawControlNonEmpty ||
        evidence.attachmentIndicatorPresent ||
        evidence.removeIndicatorPresent ||
        evidence.replaceIndicatorPresent ||
        evidence.typedFileStatePresent)
    ) {
      return {
        visibleFilenames,
        attachmentState: "VISIBLY_ATTACHED" as const,
        outcome: "ATTACHED_VERIFIED" as const,
        evidence,
      };
    }
    if (
      evidence.controlConnected &&
      evidence.controlEnabled &&
      !evidence.requirementSatisfied &&
      !evidence.rawControlNonEmpty &&
      !pendingProviderState
    ) {
      return {
        visibleFilenames,
        attachmentState: "CLEARLY_ABSENT" as const,
        outcome: "NOT_RETAINED" as const,
        evidence,
      };
    }
    return {
      visibleFilenames,
      attachmentState: visibleFailure
        ? ("VISIBLE_FAILURE" as const)
        : uploadPending
          ? ("UPLOAD_PENDING" as const)
          : evidence.typedFileStatePresent
            ? ("SELECTED_LOCALLY" as const)
            : ("UNCERTAIN" as const),
      outcome: "INDETERMINATE" as const,
      evidence,
    };
  }

  /** Correlates the authorized local file with visible field evidence; does not attest employer-stored bytes. */
  async verifyPreparedFileIdentity(
    page: Page,
    externalId: string,
    expected: { filename: string; bytes: number; mime: string; sha256?: string },
  ) {
    const file = page.locator(
      `input[type="file"][id="${escapeUploadIdentity(externalId)}"],input[type="file"][name="${escapeUploadIdentity(externalId)}"]`,
    );
    if ((await file.count()) !== 1) {
      return false;
    }
    if (
      (await this.inspectMaterialRetention(page, externalId, expected.filename)).outcome !==
      "ATTACHED_VERIFIED"
    ) {
      return false;
    }
    const verified = await file
      .evaluate(async (element: HTMLInputElement, expected) => {
        if (element.files?.length) {
          if (
            element.files.length !== 1 ||
            element.files[0]!.name !== expected.filename ||
            element.files[0]!.size !== expected.bytes ||
            element.files[0]!.type !== expected.mime
          ) {
            return false;
          }
          if (expected.sha256) {
            const digest = await crypto.subtle.digest(
              "SHA-256",
              await element.files[0]!.arrayBuffer(),
            );
            return (
              Array.from(new Uint8Array(digest), (byte) => byte.toString(16).padStart(2, "0")).join(
                "",
              ) === expected.sha256
            );
          }
          return true;
        }
        const scope =
          element.closest(
            ".ashby-application-form-field-entry,[data-upload-state],[data-state],fieldset",
          ) ?? element.parentElement;
        return (
          !!scope &&
          scope.querySelectorAll('input[type="file"]').length === 1 &&
          Array.from(
            scope.querySelectorAll<HTMLElement>("[data-filename], [data-file-name], span, p, a"),
          ).some(
            (node) =>
              node.getClientRects().length > 0 &&
              getComputedStyle(node).visibility !== "hidden" &&
              (node.dataset.filename === expected.filename ||
                node.dataset.fileName === expected.filename ||
                node.innerText.trim() === expected.filename),
          )
        );
      }, expected)
      .catch(() => false);
    if (verified) {
      let saved = this.verifiedAttachmentNames.get(page);
      if (!saved || saved.url !== page.url()) {
        saved = { url: page.url(), fields: new Map() };
        this.verifiedAttachmentNames.set(page, saved);
      }
      saved.fields.set(externalId, expected.filename);
    }
    return verified;
  }

  async inspectHumanChallenge(page: Page) {
    return inspectSharedHumanChallenge(page);
  }

  async inspectRequiredState(
    page: Page,
    requiredIds: readonly string[],
    optionalIds: readonly string[],
  ) {
    const controls = [];
    for (const externalId of requiredIds) {
      const classified = this.classifications.get(page);
      const survey =
        classified?.url === page.url()
          ? classified.fields.find(
              (f) => f.canonicalId === externalId && f.context.classification === "SURVEY",
            )
          : undefined;
      if (survey) {
        const current = (await this.collectObservation(page)).questions.find(
          (q) => q.externalQuestionId === externalId,
        );
        const entry = page.locator(
          `[data-field-entry-id="${escapeUploadIdentity(survey.renderEntryId)}"][data-field-path="${escapeUploadIdentity(survey.context.fieldId)}"]`,
        );
        const satisfied =
          !!current &&
          current.required &&
          current.answerType === "SINGLE_SELECT" &&
          (await entry.count()) === 1 &&
          (await entry.locator('input[type="radio"]:checked').count()) === 1;
        controls.push({ externalId, required: true, satisfied, kind: "FIELD" as const });
        continue;
      }
      if (
        externalId === "_systemfield_resume" ||
        (await page
          .locator(
            `input[type="file"][id="${escapeUploadIdentity(externalId)}"],input[type="file"][name="${escapeUploadIdentity(externalId)}"]`,
          )
          .count()) > 0
      ) {
        const retention = await this.inspectMaterialRetention(page, externalId);
        controls.push({
          externalId,
          required: true,
          satisfied: retention.outcome === "ATTACHED_VERIFIED",
          kind: "MATERIAL" as const,
        });
        continue;
      }
      const locator = page.locator(buildAshbyExactIdentitySelector(externalId));
      const count = await locator.count();
      let satisfied = false;
      if (count === 1) {
        satisfied = await locator
          .evaluate((element: HTMLInputElement | HTMLTextAreaElement | HTMLSelectElement) => {
            if (
              element instanceof HTMLInputElement &&
              (element.type === "checkbox" || element.type === "radio")
            ) {
              return element.checked;
            }
            return element.value.trim().length > 0;
          })
          .catch(() => false);
      }
      controls.push({ externalId, required: true, satisfied, kind: "FIELD" as const });
    }
    const optionalUnansweredIds = [];
    for (const id of optionalIds) {
      const locator = page.locator(buildAshbyExactIdentitySelector(id));
      if ((await locator.count()) !== 1) {
        optionalUnansweredIds.push(id);
        continue;
      }
      const answered = await locator
        .evaluate((element: HTMLInputElement | HTMLTextAreaElement | HTMLSelectElement) =>
          element instanceof HTMLInputElement &&
          (element.type === "checkbox" || element.type === "radio")
            ? element.checked
            : element.value.trim().length > 0,
        )
        .catch(() => false);
      if (!answered) {
        optionalUnansweredIds.push(id);
      }
    }
    const finalizationState = await this.inspectSubmissionControl(
      page,
      "ashby:public-applicant-submit",
    );
    return { controls, optionalUnansweredIds, finalizationState };
  }

  async captureApplicationAnswers(
    page: Page,
    questions: readonly ObservedQuestionRecord[],
    baseline: ReadonlyMap<string, string>,
  ): Promise<CapturedApplicationAnswer[]> {
    try {
      const captured: CapturedApplicationAnswer[] = [];
      for (const question of questions.filter((value) => value.active)) {
        const locator = page.locator(buildAshbyExactIdentitySelector(question.externalQuestionId));
        const count = await locator.count();
        const grouped =
          (question.answerType === "MULTI_SELECT" || question.answerType === "SINGLE_SELECT") &&
          question.options.length > 0 &&
          (
            await Promise.all(
              question.options.map((option) =>
                this.optionLocator(page, option.externalOptionId).count(),
              ),
            )
          ).every((optionCount) => optionCount === 1);
        if (count !== 1 && !grouped) {
          if (count > 1 || question.required) {
            throw new Error(
              `Captured field identity ${question.externalQuestionId} was ${count === 0 ? "missing" : "ambiguous"}`,
            );
          }
          const value = emptyValue(question.answerType);
          captured.push({
            externalFieldId: question.externalQuestionId,
            questionFingerprint: question.fingerprint,
            canonicalKey: null,
            controlType: question.answerType,
            valueJson: JSON.stringify(value),
            provenance: "UNKNOWN",
          });
          continue;
        }
        let value: unknown;
        if (question.answerType === "TEXT" || question.answerType === "NUMBER") {
          value = await locator.evaluate(
            (element: HTMLInputElement | HTMLTextAreaElement | HTMLSelectElement) => element.value,
          );
        } else if (question.answerType === "BOOLEAN") {
          value = await locator.evaluate((element: HTMLInputElement) => element.checked);
        } else if (question.answerType === "SINGLE_SELECT") {
          value = await this.captureSingleSelection(page, locator, question);
        } else {
          const selected = [];
          for (const option of question.options) {
            const candidate = this.optionLocator(page, option.externalOptionId);
            if ((await candidate.count()) === 1 && (await candidate.isChecked())) {
              selected.push({ externalOptionId: option.externalOptionId, value: option.value });
            }
          }
          value = selected;
        }
        const valueJson = JSON.stringify(value);
        const prior = baseline.get(question.externalQuestionId);
        const empty =
          value === "" ||
          value === null ||
          value === false ||
          (Array.isArray(value) && value.length === 0);
        const provenance =
          prior === valueJson
            ? "CAREEROS_UNCHANGED"
            : prior === undefined
              ? empty
                ? "UNKNOWN"
                : question.answerType === "TEXT" || question.answerType === "NUMBER"
                  ? "USER_ENTERED"
                  : "USER_SELECTED"
              : "USER_EDITED";
        captured.push({
          externalFieldId: question.externalQuestionId,
          questionFingerprint: question.fingerprint,
          canonicalKey: null,
          controlType: question.answerType,
          valueJson,
          provenance,
        });
      }
      return captured;
    } catch (error) {
      console.error(
        `CareerOS application-answer capture failed: ${error instanceof Error ? error.message : "unknown capture error"}`,
      );
      throw error;
    }
  }

  async restoreApplicationAnswers(
    page: Page,
    answers: readonly AuthorizedCapturedAnswer[],
    questions: readonly ObservedQuestionRecord[],
    progress: (
      event: import("./AtsAdapter.js").RestorationProgress,
    ) => Promise<void> = async () => {},
  ): Promise<void> {
    if (answers.length === 0) {
      return;
    }
    const byId = new Map(questions.map((question) => [question.externalQuestionId, question]));
    for (let index = 0; index < answers.length; index++) {
      const answer = answers[index]!;
      const question = byId.get(answer.externalId);
      let interactionBegan = false,
        controlChanged = false;
      try {
        if (!question || question.answerType !== answer.inputType) {
          throw new Error("Captured restoration identity does not match the observation");
        }
        const locator = page.locator(buildAshbyExactIdentitySelector(answer.externalId));
        const value = JSON.parse(answer.approvedValue) as unknown;
        let count = await locator.count();
        const optionBearing =
          (answer.inputType === "MULTI_SELECT" || answer.inputType === "SINGLE_SELECT") &&
          question.options.length > 0;
        if (count !== 1 && optionBearing && !isEmptyCapturedValue(value, answer.inputType)) {
          await Promise.all(
            question.options.map((option) =>
              this.optionLocator(page, option.externalOptionId)
                .waitFor({ state: "attached", timeout: 3000 })
                .catch(() => undefined),
            ),
          );
        }
        count = await locator.count();
        const grouped =
          optionBearing &&
          (
            await Promise.all(
              question.options.map((option) =>
                this.optionLocator(page, option.externalOptionId).count(),
              ),
            )
          ).every((optionCount) => optionCount === 1);
        if (count !== 1 && !grouped) {
          if (count === 0 && !question.required && isEmptyCapturedValue(value, answer.inputType)) {
            await progress({
              externalId: answer.externalId,
              controlType: answer.inputType,
              externalOptionId: null,
              phase: "READBACK",
              state: "VERIFIED",
              operation: "VERIFY_ABSENT_OPTIONAL_EMPTY",
              failureCategory: null,
              safeMessage: null,
              interactionBegan: false,
              controlChanged: false,
            });
            continue;
          }
          throw new Error("Captured restoration field identity is missing or ambiguous");
        }
        interactionBegan = true;
        await progress({
          externalId: answer.externalId,
          controlType: answer.inputType,
          externalOptionId: null,
          phase: "INTERACTING",
          state: "INTERACTION_STARTED",
          operation: "RESTORE_CAPTURED_VALUE",
          failureCategory: null,
          safeMessage: null,
          interactionBegan: true,
          controlChanged: false,
        });
        if (answer.inputType === "TEXT" || answer.inputType === "NUMBER") {
          if (typeof value !== "string") {
            throw new Error("Captured scalar restoration value is invalid");
          }
          if ((await locator.inputValue()) !== value) {
            await locator.fill(value);
            controlChanged = true;
          }
        } else if (answer.inputType === "BOOLEAN") {
          if (typeof value !== "boolean") {
            throw new Error("Captured Boolean restoration value is invalid");
          }
          const widget = await prepareAshbyVisibleBoolean(locator, value);
          if (widget !== null) {
            controlChanged = widget.changed;
          } else if ((await locator.isChecked()) !== value) {
            await locator.click();
            controlChanged = true;
          }
        } else if (answer.inputType === "SINGLE_SELECT") {
          await this.restoreSingleSelection(page, locator, question, value);
          controlChanged = true;
        } else {
          if (!Array.isArray(value)) {
            throw new Error("Captured multi-select restoration value is invalid");
          }
          const selected = new Set(
            value.map((item) => this.exactOption(question, item).externalOptionId),
          );
          controlChanged = await this.restoreMultiSelection(page, question, selected);
        }
        await progress({
          externalId: answer.externalId,
          controlType: answer.inputType,
          externalOptionId: null,
          phase: "INTERACTING",
          state: "RESTORED",
          operation: "RESTORE_CAPTURED_VALUE",
          failureCategory: null,
          safeMessage: null,
          interactionBegan,
          controlChanged,
        });
        if (
          (answer.inputType === "TEXT" || answer.inputType === "NUMBER") &&
          !(await locator.evaluate(
            (e) =>
              !(e instanceof HTMLInputElement || e instanceof HTMLTextAreaElement) ||
              e.validity.valid,
          ))
        ) {
          throw new Error("Native validation readback did not accept the restored value");
        }
        const actual = (await this.captureApplicationAnswers(page, [question], new Map()))[0];
        if (!actual || actual.valueJson !== answer.approvedValue) {
          throw new Error("Post-restoration provider readback did not match the captured answer");
        }
        await progress({
          externalId: answer.externalId,
          controlType: answer.inputType,
          externalOptionId: null,
          phase: "READBACK",
          state: "VERIFIED",
          operation: "VERIFY_CAPTURED_VALUE",
          failureCategory: null,
          safeMessage: null,
          interactionBegan,
          controlChanged,
        });
      } catch (error) {
        const message = error instanceof Error ? error.message : "Unknown restoration failure";
        const category = this.restorationFailureCategory(message);
        await progress({
          externalId: answer.externalId,
          controlType: answer.inputType,
          externalOptionId: null,
          phase: interactionBegan ? "INTERACTING" : "LOCATING",
          state: "FAILED",
          operation: "RESTORE_CAPTURED_VALUE",
          failureCategory: category,
          safeMessage: this.safeRestorationMessage(answer.externalId, category),
          interactionBegan,
          controlChanged,
        });
        for (const pending of answers.slice(index + 1)) {
          await progress({
            externalId: pending.externalId,
            controlType: pending.inputType,
            externalOptionId: null,
            phase: "LOCATING",
            state: "NOT_ATTEMPTED",
            operation: "RESTORE_CAPTURED_VALUE",
            failureCategory: null,
            safeMessage: null,
            interactionBegan: false,
            controlChanged: false,
          });
        }
        throw error;
      }
    }
  }

  private restorationFailureCategory(message: string) {
    if (message.includes("readback")) {
      return "READBACK_MISMATCH";
    }
    if (message.includes("field identity") && message.includes("missing")) {
      return "FIELD_NOT_FOUND";
    }
    if (message.includes("field identity") || message.includes("identity does not match")) {
      return "FIELD_IDENTITY_AMBIGUOUS";
    }
    if (message.includes("searchable option")) {
      return "SEARCHABLE_SELECT_RESTORATION_FAILED";
    }
    if (message.includes("option identity") && message.includes("missing")) {
      return "OPTION_NOT_FOUND";
    }
    if (message.includes("option identity")) {
      return "OPTION_IDENTITY_AMBIGUOUS";
    }
    if (message.includes("Timeout")) {
      return "TIMEOUT";
    }
    return "UNKNOWN_RESTORATION_FAILURE";
  }
  private safeRestorationMessage(externalId: string, category: string) {
    return `CareerOS could not restore provider field ${externalId} (${category}).`;
  }

  private async restoreMultiSelection(
    page: Page,
    question: ObservedQuestionRecord,
    intended: ReadonlySet<string>,
  ) {
    const maximumReacquisitions = 3;
    let changed = false,
      reacquisitions = 0;
    for (let operations = 0; operations <= question.options.length; operations++) {
      const current = await this.resolveExactOptionSet(
        page,
        question,
        maximumReacquisitions - reacquisitions,
      );
      reacquisitions += current.reacquisitions;
      if (current.state === null) {
        if (!question.required && intended.size === 0) {
          return changed;
        }
        throw new Error(
          "Captured multi-select option identity is missing after bounded exact reacquisition",
        );
      }
      if (this.sameSet(current.state, intended)) {
        return changed;
      }
      const target = question.options.find(
        (option) =>
          current.state!.has(option.externalOptionId) !== intended.has(option.externalOptionId),
      );
      if (!target) {
        throw new Error("Post-restoration provider readback did not match the captured answer");
      }
      const candidate = this.optionLocator(page, target.externalOptionId);
      const count = await candidate.count();
      if (count > 1) {
        throw new Error("Captured multi-select option identity is ambiguous");
      }
      if (count === 0) {
        if (reacquisitions >= maximumReacquisitions) {
          throw new Error(
            "Captured multi-select option identity is missing after bounded exact reacquisition",
          );
        }
        reacquisitions++;
        await this.waitForExactOption(page, target.externalOptionId);
        continue;
      }
      if ((await candidate.isChecked()) === intended.has(target.externalOptionId)) {
        continue;
      }
      await candidate.click();
      changed = true;
    }
    throw new Error("Post-restoration provider readback did not match the captured answer");
  }

  private async resolveExactOptionSet(
    page: Page,
    question: ObservedQuestionRecord,
    remaining: number,
  ) {
    let reacquisitions = 0;
    for (;;) {
      const counts = await Promise.all(
        question.options.map((option) => this.optionLocator(page, option.externalOptionId).count()),
      );
      if (counts.some((count) => count > 1)) {
        throw new Error("Captured multi-select option identity is ambiguous");
      }
      if (counts.every((count) => count === 1)) {
        const selected = new Set<string>();
        for (const option of question.options) {
          if (await this.optionLocator(page, option.externalOptionId).isChecked()) {
            selected.add(option.externalOptionId);
          }
        }
        return { state: selected, reacquisitions };
      }
      if (reacquisitions >= remaining) {
        return { state: null, reacquisitions };
      }
      reacquisitions++;
      await Promise.all(
        question.options.map((option) => this.waitForExactOption(page, option.externalOptionId)),
      );
    }
  }
  private async waitForExactOption(page: Page, id: string) {
    await this.optionLocator(page, id)
      .waitFor({ state: "attached", timeout: 500 })
      .catch(() => undefined);
  }
  private sameSet(left: ReadonlySet<string>, right: ReadonlySet<string>) {
    return left.size === right.size && [...left].every((value) => right.has(value));
  }

  private exactOption(question: Pick<ObservedQuestionRecord, "options">, value: unknown) {
    if (!value || typeof value !== "object") {
      throw new Error("Captured option restoration value is invalid");
    }
    const record = value as { externalOptionId?: unknown; value?: unknown };
    if (
      typeof record.externalOptionId !== "string" ||
      !record.externalOptionId ||
      typeof record.value !== "string"
    ) {
      throw new Error("Captured option restoration value is invalid");
    }
    if (question.options.length === 0) {
      return {
        externalOptionId: record.externalOptionId,
        value: record.value,
        label: record.value,
        displayOrder: 0,
      };
    }
    const option = question.options.find(
      (item) => item.externalOptionId === record.externalOptionId && item.value === record.value,
    );
    if (!option) {
      throw new Error("Captured option restoration identity does not match observation");
    }
    return option;
  }
  private async restoreSingleSelection(
    page: Page,
    locator: import("playwright").Locator,
    question: Pick<ObservedQuestionRecord, "required" | "options">,
    value: unknown,
  ) {
    const tag =
      (await locator.count()) === 1
        ? await locator.first().evaluate((element) => element.tagName)
        : null;
    if (value === null) {
      if (question.required) {
        throw new Error("Required captured selection is empty");
      }
      if (tag === "SELECT") {
        await locator.selectOption({ value: "" });
        return;
      }
      if (question.options.length > 0) {
        for (const option of question.options) {
          const candidate = this.optionLocator(page, option.externalOptionId);
          if ((await candidate.count()) !== 1) {
            throw new Error("Captured option identity is missing or ambiguous");
          }
          if (await candidate.isChecked()) {
            await candidate.click();
          }
        }
        return;
      }
      await locator.fill("");
      return;
    }
    const option = this.exactOption(question, value);
    if (tag === "SELECT") {
      await locator.selectOption({ value: option.value });
      return;
    }
    if (question.options.length > 0) {
      const candidate = this.optionLocator(page, option.externalOptionId);
      if ((await candidate.count()) !== 1) {
        throw new Error("Captured option identity is missing or ambiguous");
      }
      await candidate.click();
      return;
    }
    await locator.fill(option.value);
    const candidate = page.locator(
      `[role="option"][data-option-id="${option.externalOptionId.replace(/\\/g, "\\\\").replace(/"/g, '\\"')}"]`,
    );
    if ((await candidate.count()) !== 1) {
      throw new Error("Captured searchable option identity is missing or ambiguous");
    }
    await candidate.click();
  }

  private async captureSingleSelection(
    page: Page,
    locator: import("playwright").Locator,
    question: ObservedQuestionRecord,
  ) {
    const tag =
      (await locator.count()) === 1
        ? await locator.first().evaluate((element) => element.tagName)
        : null;
    if (tag === "SELECT") {
      const value = await locator.inputValue();
      const option = question.options.find((item) => item.value === value);
      if (!option && value) {
        return this.dynamicSelection(locator, value);
      }
      return option ? { externalOptionId: option.externalOptionId, value: option.value } : null;
    }
    if (question.options.length) {
      for (const option of question.options) {
        const candidate = this.optionLocator(page, option.externalOptionId);
        if ((await candidate.count()) === 1 && (await candidate.isChecked())) {
          return { externalOptionId: option.externalOptionId, value: option.value };
        }
      }
      return null;
    }
    const value = await locator.inputValue();
    return value ? this.dynamicSelection(locator, value) : null;
  }
  private async dynamicSelection(locator: import("playwright").Locator, value: string) {
    const id = await locator.evaluate(
      (element: HTMLInputElement) =>
        element.dataset.optionId ??
        element.dataset.selectedOptionId ??
        element.closest<HTMLElement>("[data-selected-option-id]")?.dataset.selectedOptionId ??
        "",
    );
    if (!id) {
      throw new Error("Searchable selection identity is unavailable");
    }
    return { externalOptionId: id, value };
  }
  private optionLocator(page: Page, id: string) {
    const escaped = id.replace(/\\/g, "\\\\").replace(/"/g, '\\"');
    return page.locator(`input[data-option-id="${escaped}"], input[id="${escaped}"]`);
  }

  async prepareSingleFile(page: Page, externalId: string, payload: SingleFilePayload) {
    return this.prepareFileWithDiagnostic(page, externalId, payload);
  }

  observeSingleFileInteraction(
    page: Page,
    input: import("playwright").Locator,
    interaction: () => Promise<void>,
  ) {
    return observeAshbyUploadCompletion(page, input, interaction, this.uploadDiagnosticTimeoutMs);
  }

  readonly submissionSupported = true as const;
  async inspectFinalizationEvidence(page: Page, identity: string): Promise<FinalizationEvidence> {
    const observedAt = new Date().toISOString();
    if (identity !== "ashby:public-applicant-submit") {
      return {
        providerActionIdentity: identity,
        classification: "UNSUPPORTED" as const,
        controlCount: 0,
        visible: false,
        enabled: false,
        nativeFormValid: null,
        invalidRequiredControls: [],
        blockerCount: 0,
        challengePresent: false,
        pendingProviderState: false,
        observedAt,
      };
    }
    const root = page
      .locator(VALID_PRODUCTION_APPLICATION_ROOT)
      .or(page.locator(LEGACY_APPLICATION_ROOT))
      .first();
    const control = root.locator(".ashby-application-form-submit-button button");
    const controlCount = await control.count();
    const visible = controlCount === 1 && (await control.isVisible().catch(() => false));
    const enabled = controlCount === 1 && (await control.isEnabled().catch(() => false));
    const challengePresent = (await this.inspectHumanChallenge(page)) !== "NO_HUMAN_CHALLENGE";
    const pendingProviderState =
      (await root
        .locator(
          '[aria-busy="true"], [data-loading="true"], [data-state="pending"], [data-status="pending"], .ashby-application-form-submit-button [class*="loading"]',
        )
        .count()) > 0;
    const form = root.locator("form").first().or(root);
    const nativeFormValid = await form
      .evaluate((element: Element) =>
        element instanceof HTMLFormElement ? element.checkValidity() : null,
      )
      .catch(() => null);
    const invalidRequiredControls = [] as {
      externalId: string;
      controlType: string;
      conditional: boolean;
      safeMessage: string;
    }[];
    const required = root.locator('[required], [aria-required="true"], [aria-invalid="true"]');
    const seen = new Set<string>();
    for (let index = 0; index < (await required.count()); index++) {
      const candidate = required.nth(index);
      if (
        !(await candidate.isVisible().catch(() => false)) ||
        (await candidate.isDisabled().catch(() => false))
      ) {
        continue;
      }
      if ((await candidate.getAttribute("type")) === "file") {
        const id = (await candidate.getAttribute("id")) ?? (await candidate.getAttribute("name"));
        if (id && (await this.inspectMaterialRetention(page, id)).outcome === "ATTACHED_VERIFIED") {
          continue;
        }
      }
      const detail = await candidate.evaluate((element: Element) => {
        const input = element as HTMLInputElement;
        const externalId =
          element.getAttribute("id") ||
          element.getAttribute("name") ||
          element.getAttribute("data-field-id") ||
          element.getAttribute("data-testid") ||
          "";
        const scope = (element.closest(
          ".ashby-application-form-field-entry, [data-upload-state],[data-state],[data-testid],fieldset",
        ) ?? element.parentElement) as HTMLElement | null;
        const providerAttached =
          input instanceof HTMLInputElement &&
          input.type === "file" &&
          !!scope &&
          /(uploaded|attached|complete|success)/.test(
            `${scope.dataset.uploadState ?? ""} ${scope.dataset.state ?? ""} ${scope.dataset.status ?? ""}`.toLowerCase(),
          );
        const invalid =
          !providerAttached &&
          (element.getAttribute("aria-invalid") === "true" ||
            ("checkValidity" in input && !input.checkValidity()));
        const conditional =
          element.hasAttribute("aria-required") && !element.hasAttribute("required");
        return {
          externalId,
          controlType:
            element.tagName.toLowerCase() === "input"
              ? input.type || "text"
              : element.tagName.toLowerCase(),
          invalid,
          conditional,
        };
      });
      if (detail.invalid && detail.externalId && !seen.has(detail.externalId)) {
        seen.add(detail.externalId);
        invalidRequiredControls.push({
          ...detail,
          safeMessage: `The provider currently marks ${detail.externalId} invalid.`,
        });
      }
    }
    const blockerCount =
      invalidRequiredControls.length + (challengePresent ? 1 : 0) + (pendingProviderState ? 1 : 0);
    const classification =
      controlCount === 0
        ? "MISSING"
        : controlCount > 1
          ? "AMBIGUOUS"
          : !visible
            ? "HIDDEN"
            : challengePresent
              ? "CHALLENGE_BLOCKED"
              : pendingProviderState
                ? "PENDING_PROVIDER_STATE"
                : invalidRequiredControls.length > 0
                  ? "DISABLED_PROVIDER_VALIDATION"
                  : enabled
                    ? "READY"
                    : "DISABLED_NO_BLOCKER";
    return {
      providerActionIdentity: identity,
      classification,
      controlCount,
      visible,
      enabled,
      nativeFormValid,
      invalidRequiredControls,
      blockerCount,
      challengePresent,
      pendingProviderState,
      observedAt,
    };
  }
  async inspectSubmissionControl(page: Page, identity: string) {
    const evidence = await this.inspectFinalizationEvidence(page, identity);
    if (evidence.classification === "READY") {
      return "READY" as const;
    }
    if (evidence.classification === "MISSING" || evidence.classification === "UNSUPPORTED") {
      return "MISSING" as const;
    }
    if (evidence.classification === "AMBIGUOUS") {
      return "AMBIGUOUS" as const;
    }
    return "DISABLED" as const;
  }

  async finalizeOnce(
    page: Page,
    identity: string,
    expectedForms?: readonly import("../SubmissionParticipation.js").ExpectedSubmissionForm[],
  ) {
    const state = await this.inspectSubmissionControl(page, identity);
    if (state !== "READY") {
      return {
        interactionAttempted: false,
        outcome: "INDETERMINATE" as const,
        confirmationStatePresent: false,
        providerSubmissionReferenceHash: null,
        safeMessage: "Approved submission control was not safe",
      };
    }
    const control = page
      .locator(VALID_PRODUCTION_APPLICATION_ROOT)
      .or(page.locator(LEGACY_APPLICATION_ROOT))
      .first()
      .locator(".ashby-application-form-submit-button button");
    return observeAshbySubmission(
      page,
      () => control.click(),
      this.submissionTimeoutMs,
      expectedForms,
    );
  }

  async prepareResumeUpload(
    page: Page,
    externalId: string,
    payload: { name: string; mimeType: string; buffer: Buffer },
  ) {
    const state = await this.inspectResumeUploadControl(page, externalId);
    if (state !== "EMPTY") {
      return this.legacyUnsafeResult(state);
    }
    const locator = page.locator(
      `input[type="file"][id="${escapeUploadIdentity(externalId)}"],input[type="file"][name="${escapeUploadIdentity(externalId)}"]`,
    );
    try {
      await locator.setInputFiles(payload);
      return {
        status: "INTERACTION_COMPLETED_PENDING_PROVIDER_VERIFICATION" as const,
        interactionAttempted: true,
        safeMessage: "Selected file interaction completed; provider verification remains pending",
      };
    } catch {
      return {
        status: "FAILED_PROVIDER" as const,
        interactionAttempted: true,
        safeMessage: "The provider did not complete the authorized file interaction",
      };
    }
  }

  async prepareResumeUploadWithDiagnostic(
    page: Page,
    externalId: string,
    payload: { name: string; mimeType: string; buffer: Buffer },
  ) {
    if (externalId !== "_systemfield_resume") {
      return this.prepareFileWithDiagnostic(page, "", payload);
    }
    return this.prepareFileWithDiagnostic(page, externalId, payload);
  }

  private async prepareFileWithDiagnostic(
    page: Page,
    externalId: string,
    payload: SingleFilePayload,
  ) {
    const state = await this.inspectFileControl(page, externalId);
    if (state !== "EMPTY") {
      return {
        result: this.legacyUnsafeResult(state),
        diagnostic: {
          outcome: "PROVIDER_STATE_INDETERMINATE" as const,
          network: [],
          widget: {
            candidateCount: state === "AMBIGUOUS" ? 2 : state === "MISSING" ? 0 : 1,
            enabled: false,
            attachmentPresent: false,
            removeControlPresent: false,
            replaceControlPresent: false,
            statusRolePresent: false,
            progressPresent: false,
            errorState: false,
            successState: false,
            additionalActionPresent: false,
          },
          timedOut: false,
          observationDurationMs: 0,
          pendingRequestCount: 0,
        },
      };
    }
    const locator = page.locator(
      `input[type="file"][id="${escapeUploadIdentity(externalId)}"],input[type="file"][name="${escapeUploadIdentity(externalId)}"]`,
    );
    try {
      const diagnostic = await observeAshbyUploadCompletion(
        page,
        locator,
        () => locator.setInputFiles(payload),
        this.uploadDiagnosticTimeoutMs,
        externalId,
      );
      return {
        result: {
          status: "INTERACTION_COMPLETED_PENDING_PROVIDER_VERIFICATION" as const,
          interactionAttempted: true,
          safeMessage: "Selected file interaction completed; provider verification remains pending",
        },
        diagnostic,
      };
    } catch {
      return {
        result: {
          status: "FAILED_PROVIDER" as const,
          interactionAttempted: true,
          safeMessage: "The provider did not complete the authorized file interaction",
        },
        diagnostic: {
          outcome: "PROVIDER_STATE_INDETERMINATE" as const,
          network: [],
          widget: {
            candidateCount: 1,
            enabled: true,
            attachmentPresent: false,
            removeControlPresent: false,
            replaceControlPresent: false,
            statusRolePresent: false,
            progressPresent: false,
            errorState: false,
            successState: false,
            additionalActionPresent: false,
          },
          timedOut: false,
          observationDurationMs: 0,
          pendingRequestCount: 0,
        },
      };
    }
  }

  private legacyUnsafeResult(
    state: "EMPTY" | "EXISTING_FILE_PRESENT" | "UNKNOWN" | "MISSING" | "AMBIGUOUS",
  ) {
    return {
      status:
        state === "MISSING"
          ? "FAILED_MISSING"
          : state === "AMBIGUOUS"
            ? "FAILED_AMBIGUOUS"
            : state === "EXISTING_FILE_PRESENT"
              ? "FAILED_EXISTING_FILE"
              : "FAILED_PROVIDER",
      interactionAttempted: false,
      safeMessage: "The approved file control was not safe for upload",
    } as const;
  }
}

function escapeUploadIdentity(value: string): string {
  return value.replace(/\\/g, "\\\\").replace(/"/g, '\\"');
}
function emptyValue(type: ObservedQuestionRecord["answerType"]): unknown {
  return type === "TEXT" || type === "NUMBER"
    ? ""
    : type === "BOOLEAN"
      ? false
      : type === "MULTI_SELECT"
        ? []
        : null;
}
function isEmptyCapturedValue(value: unknown, type: ObservedQuestionRecord["answerType"]): boolean {
  return type === "TEXT" || type === "NUMBER"
    ? value === ""
    : type === "BOOLEAN"
      ? value === false
      : type === "MULTI_SELECT"
        ? Array.isArray(value) && value.length === 0
        : value === null;
}
function emptyRetention(candidateCount: number, duration: number) {
  return {
    candidateCount,
    controlConnected: false,
    controlEnabled: false,
    rawControlNonEmpty: false,
    attachmentIndicatorPresent: false,
    removeIndicatorPresent: false,
    replaceIndicatorPresent: false,
    statusIndicatorPresent: false,
    typedFileStatePresent: false,
    requirementSatisfied: false,
    observationDurationMs: Math.min(60000, duration),
  };
}

function result(
  planItemId: number,
  outcome: FieldPreparationResult["outcome"],
  safeMessage: string | null,
  preparedAt: string | null = null,
): FieldPreparationResult {
  return { planItemId, outcome, safeMessage, preparedAt };
}

/** Provider selectors remain here; interaction uses visible semantic options, never hidden state writes. */
async function prepareAshbyVisibleBoolean(
  control: import("playwright").Locator,
  expected: boolean | null,
): Promise<{ changed: boolean } | null> {
  const entry = control.locator(
    'xpath=ancestor::*[contains(concat(" ",normalize-space(@class)," ")," ashby-application-form-field-entry ")][1]',
  );
  if (
    (await entry.count()) === 0 ||
    (await entry.locator(".ashby-application-form-input-yesno").count()) === 0
  ) {
    return null;
  }
  if (typeof expected !== "boolean") {
    throw new Error("Explicit Boolean required");
  }
  const shape = async () =>
    entry.evaluate((node) => {
      const box = node.querySelector<HTMLInputElement>("input[type=checkbox]");
      const buttons = [...node.querySelectorAll<HTMLButtonElement>("button")];
      if (
        node.querySelectorAll("input").length !== 1 ||
        !box?.name ||
        box.id ||
        box.hasAttribute("value") ||
        node.getAttribute("data-field-path") !== box.name ||
        buttons.length !== 2 ||
        buttons[0]?.dataset.option !== "yes" ||
        buttons[1]?.dataset.option !== "no" ||
        buttons[0]?.textContent?.trim() !== "Yes" ||
        buttons[1]?.textContent?.trim() !== "No" ||
        buttons.some(
          (b) =>
            b.disabled ||
            b.getClientRects().length === 0 ||
            (b.form && b.type !== "button") ||
            !["true", "false"].includes(b.getAttribute("aria-pressed") ?? ""),
        ) ||
        node.querySelector("[data-conditional]")
      ) {
        throw new Error("Boolean widget structure changed");
      }
      return {
        checked: box.checked,
        yes: buttons[0]!.getAttribute("aria-pressed") === "true",
        no: buttons[1]!.getAttribute("aria-pressed") === "true",
      };
    });
  const before = await shape();
  if (
    (before.yes && before.no) ||
    (before.yes && !before.checked) ||
    (before.checked && !before.yes)
  ) {
    throw new Error("Conflicting Boolean state");
  }
  for (const option of ["yes", "no"]) {
    const button = entry.locator(`button[data-option="${option}"]`);
    if (!(await button.isVisible()) || !(await button.isEnabled())) {
      throw new Error("Boolean option unavailable");
    }
  }
  const target = entry.locator(`button[data-option="${expected ? "yes" : "no"}"]`);
  if (!(await target.isVisible()) || !(await target.isEnabled())) {
    throw new Error("Visible Boolean unavailable");
  }
  const changed = !(expected ? before.yes : before.no);
  if (changed) {
    await target.click();
  }
  const after = await shape();
  if (after.checked !== expected || after.yes !== expected || after.no === expected) {
    throw new Error("Boolean readback mismatch");
  }
  return { changed };
}

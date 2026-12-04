import { inspectSharedHumanChallenge } from "../BrowserObservation.js";
import type { ElementHandle, Locator, Page } from "playwright";
import type {
  AtsAdapter,
  AtsCapabilities,
  CustomValidationObservationCapability,
  FileControlState,
  SingleFilePayload,
  SingleFileUploadCapability,
} from "./AtsAdapter.js";
import type { ResumeUploadDiagnostic } from "../domain.js";
import {
  normalizeCustomObservation,
  ObservationContractError,
  type CustomValidationObservationContract,
  type ObservationFailureCode,
} from "../ObservationContract.js";
import type { ObservationPhase } from "../ObservationFailure.js";
import {
  revealApplicationDisclosures,
  revealRequiredRepeatableGroups,
} from "../ProgressiveFormDiscovery.js";

// Page-scoped original renderer response; discarded with the ephemeral Page, never durable raw evidence.
const configurations = new WeakMap<
  Page,
  { responses: { url: string; body: Promise<unknown> }[] }
>();
interface SiteField {
  id: string;
  kind: string;
  type: string;
  fieldKey: string;
  required: unknown;
  options?: string[];
  appearance?: string;
  condition?: unknown;
  conditions?: unknown;
  visibleWhen?: unknown;
  requiredWhen?: unknown;
}
interface SiteConfig {
  initialPublishingId: string;
  template: { formType: string; steps: { isSystem: boolean; items: SiteField[] }[] };
  canTestForm: boolean;
  skipCaptchaVerification: boolean;
  recaptchaSiteKey: string;
  states: { value: string }[];
  positions: { id: string }[];
}

/** Public application-config schema consumed by the site's renderer and submit validator. */
export class CorporateToolsAdapter
  implements AtsAdapter, CustomValidationObservationCapability, SingleFileUploadCapability
{
  readonly provider = "CORPORATE_TOOLS";
  readonly executionMode = "HUMAN_FINALIZATION" as const;
  readonly standardsCompatibility = {
    fieldPreparation: "NATIVE_HTML",
    requiredStateVerification: "NATIVE_HTML",
  } as const;
  readonly customValidationContractVersion = "corporate-tools-application-config-v2";
  readonly capabilities: AtsCapabilities = {
    observation: this,
    customValidationObservation: this,
    singleFileUpload: this,
    humanChallenge: this,
    structuralDiscovery: this,
  };
  async structuralDiscoveryCandidates(page: Page, authorizedFormExternalId: string) {
    const evidence = configurations.get(page);
    if (!evidence || evidence.responses.length !== 1) {
      throw new ObservationContractError("CUSTOM_VALIDATION_UNSUPPORTED");
    }
    const config = (await evidence.responses[0].body) as SiteConfig;
    if (!config) {
      throw new ObservationContractError("CUSTOM_VALIDATION_UNSUPPORTED");
    }
    const groups = config.template.steps
      .flatMap((step) => step.items)
      .filter((item) => item.kind === "field" && item.type === "system_projects");
    if (groups.length !== 1) {
      throw new ObservationContractError("CUSTOM_VALIDATION_UNSUPPORTED");
    }
    const group = groups[0]!,
      externalGroupId = `schema:${group.id}`,
      semanticActionIdentity = `${externalGroupId}:create`;
    return [
      {
        externalGroupId,
        selector: ".jobs-application-form__add-project",
        required: group.required === true,
        createControlExternalId: semanticActionIdentity,
        instanceSelector: ".jobs-application-form__project",
        minimumInstances: group.required === true ? 1 : 0,
        maximumInstances: null,
        automationDisposition: "HUMAN_PROVIDER_INPUT_REQUIRED" as const,
        automationDispositionReason: "PROVIDER_REPEATABLE_INSTANCE_IDENTITY_POSITIONAL",
        attestation: {
          adapterIdentity: this.provider,
          adapterVersion: this.customValidationContractVersion,
          authorizedFormExternalId,
          externalGroupId,
          semanticActionIdentity,
          candidateSelector: ".jobs-application-form__add-project",
          expectedTagName: "BUTTON" as const,
          expectedType: "button" as const,
          expectedClassTokens: ["jobs-application-form__add-project"],
          expectedAccessibleName: "Add Project",
          correlatedSectionSelector: "form",
          domSignature: "BUTTON|button|jobs-application-form__add-project|Add Project|||",
          expectedInstanceSelector: ".jobs-application-form__project",
        },
      },
    ];
  }
  async inspectHumanChallenge(page: Page) {
    const shared = await inspectSharedHumanChallenge(page);
    if (shared !== "HUMAN_CHALLENGE_PRESENT") {
      return shared;
    }
    const challenge = page.locator(".jobs-application-form__captcha");
    if ((await challenge.count()) === 0) {
      return shared;
    }
    if ((await challenge.count()) !== 1) {
      return "HUMAN_CHALLENGE_STATE_INDETERMINATE" as const;
    }
    const response = challenge.locator('textarea[name="g-recaptcha-response"]');
    if ((await response.count()) !== 1) {
      return "HUMAN_CHALLENGE_STATE_INDETERMINATE" as const;
    }
    return (await response.inputValue()).trim()
      ? ("HUMAN_CHALLENGE_CLEARED" as const)
      : ("HUMAN_CHALLENGE_PRESENT" as const);
  }
  async beforeObservationNavigation(page: Page): Promise<void> {
    if (configurations.has(page)) {
      throw new ObservationContractError("CUSTOM_VALIDATION_UNSUPPORTED");
    }
    const state = { responses: [] as { url: string; body: Promise<unknown> }[] };
    configurations.set(page, state);
    page.on("response", (response) => {
      const url = new URL(response.url());
      if (
        url.origin !== "https://www.corporatetools.com" ||
        url.pathname !== "/wp-json/frontend-toolbox-plugin/jobs/v1/application-config"
      ) {
        return;
      }
      state.responses.push({
        url: response.url(),
        body:
          response.request().method() === "GET" && response.ok()
            ? response.json().catch(() => null)
            : Promise.resolve(null),
      });
    });
  }
  canHandle(url: URL): boolean {
    return (
      url.protocol === "https:" &&
      url.hostname === "www.corporatetools.com" &&
      !url.username &&
      !url.password &&
      url.pathname === "/jobs/apply/" &&
      /^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/i.test(url.searchParams.get("id") ?? "")
    );
  }
  private form(page: Page) {
    return page.locator('form:not([role="search"]):has([id^="jobs-app-field-"])');
  }
  async openApplicationForm(page: Page): Promise<void> {
    try {
      await this.form(page).first().waitFor({ state: "visible", timeout: 15000 });
    } catch {
      throw new ObservationContractError("APPLICATION_FORM_NOT_FOUND");
    }
    if ((await this.form(page).count()) !== 1) {
      throw new ObservationContractError("APPLICATION_FORM_AMBIGUOUS");
    }
  }
  private fileControl(page: Page, externalId: string) {
    const id = externalId.startsWith("id:") ? externalId.slice(3) : "";
    if (!/^jobs-app-field-[A-Za-z0-9_-]+$/.test(id)) {
      return page.locator(":not(*)");
    }
    return page.locator(`input[type="file"][id="${id}"]`);
  }
  async inspectFileControl(page: Page, externalId: string): Promise<FileControlState> {
    const input = this.fileControl(page, externalId),
      count = await input.count();
    if (count === 0) {
      return "MISSING";
    }
    if (count > 1) {
      return "AMBIGUOUS";
    }
    return input.evaluate((element: HTMLInputElement) =>
      element.files?.length ? "EXISTING_FILE_PRESENT" : "EMPTY",
    );
  }
  async prepareSingleFile(page: Page, externalId: string, payload: SingleFilePayload) {
    const input = this.fileControl(page, externalId),
      count = await input.count();
    if (count !== 1) {
      return {
        result: {
          status: count === 0 ? ("FAILED_MISSING" as const) : ("FAILED_AMBIGUOUS" as const),
          interactionAttempted: false,
          safeMessage: "The authorized Corporate Tools file control was not unique",
        },
        diagnostic: corporateDiagnostic(count, "PROVIDER_STATE_INDETERMINATE"),
      };
    }
    const original = (await input.elementHandle()) as ElementHandle<HTMLInputElement> | null;
    if (!original) {
      return {
        result: {
          status: "FAILED_PROVIDER" as const,
          interactionAttempted: false,
          safeMessage: "The authorized Corporate Tools file control was unavailable",
        },
        diagnostic: corporateDiagnostic(1, "PROVIDER_STATE_INDETERMINATE"),
      };
    }
    try {
      await input.setInputFiles(payload);
      const diagnostic = await inspectCorporateAttachment(
        page,
        input,
        original,
        externalId,
        payload,
      );
      return {
        result: {
          status: "INTERACTION_COMPLETED_PENDING_PROVIDER_VERIFICATION" as const,
          interactionAttempted: true,
          safeMessage:
            diagnostic.outcome === "PROVIDER_ACCEPTED"
              ? "File attached to the provider form; transfer is deferred until submission"
              : diagnostic.outcome === "PROVIDER_REJECTED"
                ? "The provider form did not retain the authorized file"
                : "The provider form attachment state is indeterminate",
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
        diagnostic: corporateDiagnostic(await input.count(), "PROVIDER_STATE_INDETERMINATE"),
      };
    }
  }
  async inspectIdentity(page: Page) {
    const url = new URL(page.url());
    if (!this.canHandle(url)) {
      throw new ObservationContractError("APPLICATION_FORM_NOT_FOUND");
    }
    const id = url.searchParams.get("id")!;
    return {
      normalizedFormUrl: url.toString(),
      externalRequisitionId: id,
      externalFormKey: `corporate-tools:application:${id}`,
    };
  }
  async collectObservation(
    page: Page,
    progress?: (phase: ObservationPhase, controlCount?: number) => Promise<void>,
  ) {
    await this.openApplicationForm(page);
    await revealApplicationDisclosures(page, this.form(page));
    const identity = await this.inspectIdentity(page);
    await progress?.("SCHEMA_CAPTURE");
    const bootstrapNodes = page.locator(".jobs-application-app[data-bootstrap]");
    if ((await bootstrapNodes.count()) !== 1) {
      throw new ObservationContractError("CUSTOM_VALIDATION_UNSUPPORTED");
    }
    let bootstrap: { restRoot?: string; nonce?: string; template?: string };
    try {
      bootstrap = JSON.parse((await bootstrapNodes.getAttribute("data-bootstrap")) ?? "");
    } catch {
      throw new ObservationContractError("CUSTOM_VALIDATION_UNSUPPORTED");
    }
    const endpoint = new URL(
      "/wp-json/frontend-toolbox-plugin/jobs/v1/application-config",
      page.url(),
    );
    if (
      bootstrap.restRoot !== `${endpoint.origin}/wp-json/frontend-toolbox-plugin/jobs/v1` ||
      typeof bootstrap.nonce !== "string" ||
      typeof bootstrap.template !== "string"
    ) {
      throw new ObservationContractError("CUSTOM_VALIDATION_UNSUPPORTED");
    }
    const evidence = configurations.get(page);
    if (!evidence || evidence.responses.length !== 1) {
      throw new ObservationContractError("CUSTOM_VALIDATION_UNSUPPORTED");
    }
    const sourceUrl = new URL(evidence.responses[0].url);
    if (
      sourceUrl.searchParams.get("publishing_id") !== identity.externalRequisitionId ||
      (sourceUrl.searchParams.get("template") ?? "") !== bootstrap.template
    ) {
      throw new ObservationContractError("CUSTOM_VALIDATION_UNSUPPORTED");
    }
    const config = (await evidence.responses[0].body) as SiteConfig;
    if (!config) {
      throw new ObservationContractError("CUSTOM_VALIDATION_UNSUPPORTED");
    }
    if (
      config.initialPublishingId !== identity.externalRequisitionId ||
      config.template?.formType !== "single" ||
      !Array.isArray(config.template?.steps) ||
      config.canTestForm !== false ||
      typeof config.skipCaptchaVerification !== "boolean" ||
      typeof config.recaptchaSiteKey !== "string" ||
      !Array.isArray(config.states) ||
      !Array.isArray(config.positions) ||
      config.template.steps.some(
        (step) => !step || typeof step.isSystem !== "boolean" || !Array.isArray(step.items),
      )
    ) {
      throw new ObservationContractError("CUSTOM_VALIDATION_UNSUPPORTED");
    }
    const projectGroups = config.template.steps
      .flatMap((step) => step.items)
      .filter((item) => item.kind === "field" && item.type === "system_projects");
    await revealRequiredRepeatableGroups(
      page,
      this.form(page),
      projectGroups.map((item) => ({
        externalGroupId: `schema:${item.id}`,
        selector: ".jobs-application-form__add-project",
        required: item.required === true,
      })),
    );
    await progress?.("CONTROL_COLLECTION");
    const result = await this.form(page).evaluate(
      (form, formExternalId) => {
        const { config, externalFormKey } = formExternalId;
        type Metadata = {
          id: string;
          kind: string;
          type: string;
          fieldKey: string;
          required: unknown;
          options?: string[];
          appearance?: string;
          condition?: unknown;
          conditions?: unknown;
          visibleWhen?: unknown;
          requiredWhen?: unknown;
        };
        const items: Metadata[] = config.template.steps
          .filter((step: { isSystem: boolean }) => !step.isSystem)
          .flatMap((step: { items: Metadata[] }) => step.items ?? [])
          .filter((item: Metadata) => item.kind === "field");
        const ids = items.map((item) => item.id);
        if (ids.some((id) => typeof id !== "string" || !id.trim())) {
          return { failure: "CUSTOM_FIELD_IDENTITY_MISSING" };
        }
        if (new Set(ids).size !== ids.length) {
          return { failure: "CUSTOM_FIELD_IDENTITY_AMBIGUOUS" };
        }
        const metadata = (element: Element) =>
          items.find((item) => element.id === `jobs-app-field-${item.id}`);
        const fields = Array.from(
          form.querySelectorAll<HTMLInputElement | HTMLSelectElement | HTMLTextAreaElement>(
            'input:not([type="hidden"]):not([type="submit"]):not([type="button"]),select,textarea',
          ),
        ).filter(
          (field) =>
            !(
              field instanceof HTMLTextAreaElement &&
              field.name === "g-recaptcha-response" &&
              field.closest(".jobs-application-form__captcha")
            ),
        );
        const matched = fields.map(metadata);
        const counts = {
          controlCount: fields.length,
          metadataCount: matched.filter(Boolean).length,
          unknownRequirednessCount: matched.filter(
            (item) =>
              !item ||
              typeof item.required !== "boolean" ||
              item.condition ||
              item.conditions ||
              item.visibleWhen ||
              item.requiredWhen,
          ).length,
        };
        const fail = (failure: string) => ({ failure, counts });
        const controls = [];
        const groups = [];
        for (const item of items) {
          if (
            typeof item.required !== "boolean" ||
            item.condition ||
            item.conditions ||
            item.visibleWhen ||
            item.requiredWhen
          ) {
            return fail("CUSTOM_REQUIREDNESS_UNRESOLVED");
          }
          if (item.type === "system_projects") {
            // Production adds {url,description} rows indexed by array position, with no stable instance identity.
            if (item.required || form.querySelector(".jobs-application-form__project")) {
              return fail("CUSTOM_FIELD_IDENTITY_MISSING");
            }
            if (form.querySelectorAll(".jobs-application-form__add-project").length !== 1) {
              return fail("CUSTOM_VALIDATION_UNSUPPORTED");
            }
            groups.push({
              externalGroupId: `schema:${item.id}`,
              childExternalIds: [],
              repeatable: true,
            });
          } else if (fields.filter((field) => metadata(field) === item).length !== 1) {
            return fail("CUSTOM_FIELD_IDENTITY_MISSING");
          }
        }
        for (const field of fields) {
          if (!field.id || !field.id.startsWith("jobs-app-field-")) {
            return fail("CUSTOM_FIELD_IDENTITY_MISSING");
          }
          const item = metadata(field);
          if (!item) {
            return fail("CUSTOM_VALIDATION_UNSUPPORTED");
          }
          if (
            typeof item.required !== "boolean" ||
            item.condition ||
            item.conditions ||
            item.visibleWhen ||
            item.requiredWhen
          ) {
            return fail("CUSTOM_REQUIREDNESS_UNRESOLVED");
          }
          const ariaRequired = field.getAttribute("aria-required");
          if (
            (ariaRequired !== null && !["true", "false"].includes(ariaRequired)) ||
            (ariaRequired !== null && (ariaRequired === "true") !== item.required) ||
            (field.required && !item.required)
          ) {
            return fail("CUSTOM_REQUIREDNESS_UNRESOLVED");
          }
          // Existing project instance identities in this renderer are positional; never adopt them as stable identities.
          if (field.closest(".jobs-application-form__project")) {
            return fail("CUSTOM_FIELD_IDENTITY_MISSING");
          }
          const externalId = `id:${field.id}`;
          const text = field.labels?.[0]?.textContent?.trim();
          if (!text) {
            return fail("CUSTOM_VALIDATION_UNSUPPORTED");
          }
          const isInput = field instanceof HTMLInputElement;
          const type =
            field instanceof HTMLSelectElement
              ? field.multiple
                ? "MULTI_SELECT"
                : "SINGLE_SELECT"
              : isInput && field.type === "file"
                ? "FILE"
                : isInput && field.type === "checkbox"
                  ? "BOOLEAN"
                  : isInput && field.type === "radio"
                    ? "SINGLE_SELECT"
                    : isInput && field.type === "number"
                      ? "NUMBER"
                      : "TEXT";
          const supportedType =
            item.type === "short_text"
              ? isInput && ["text", "email", "tel"].includes(field.type)
              : item.type === "long_text"
                ? field instanceof HTMLTextAreaElement
                : item.type === "link"
                  ? isInput && field.type === "url"
                  : ["single_choice", "system_state", "system_position"].includes(item.type)
                    ? field instanceof HTMLSelectElement && !field.multiple
                    : item.type === "system_file"
                      ? isInput && field.type === "file"
                      : false;
          if (!supportedType) {
            return fail("CUSTOM_VALIDATION_UNSUPPORTED");
          }
          const options =
            field instanceof HTMLSelectElement
              ? Array.from(field.options)
                  .filter((option) => option.value !== "")
                  .map((option, displayOrder) => ({
                    externalOptionId: option.id
                      ? `id:${option.id}`
                      : `${externalId}:value:${option.value}`,
                    value: option.value,
                    label: option.textContent?.trim() || option.value,
                    displayOrder,
                  }))
              : isInput && (field.type === "checkbox" || field.type === "radio")
                ? [
                    {
                      externalOptionId: externalId,
                      value: field.value,
                      label: text,
                      displayOrder: 0,
                    },
                  ]
                : [];
          if (field instanceof HTMLSelectElement) {
            const source =
              item.type === "system_state"
                ? config.states.map((option: { value: string }) => option.value)
                : item.type === "system_position"
                  ? config.positions.map((option: { id: string }) => option.id)
                  : item.options;
            if (
              !Array.isArray(source) ||
              source.some((value) => typeof value !== "string" || !value) ||
              new Set(source).size !== source.length ||
              source.length !== options.length ||
              options.some((option) => !source.includes(option.value))
            ) {
              return fail("CUSTOM_OPTION_IDENTITY_AMBIGUOUS");
            }
          }
          let materialType: "RESUME" | "COVER_LETTER" | "OTHER" | undefined;
          if (type === "FILE") {
            if (item.fieldKey === "cover_letter") {
              materialType = "COVER_LETTER";
            } else if (item.fieldKey === "resume") {
              materialType = "RESUME";
            } else {
              materialType = "OTHER";
            }
            if (
              !(field instanceof HTMLInputElement) ||
              field.accept !== "application/pdf,.pdf" ||
              field.multiple
            ) {
              return fail("CUSTOM_VALIDATION_UNSUPPORTED");
            }
          }
          controls.push({
            externalId,
            label: text,
            type,
            requiredness: item.required ? "REQUIRED" : "OPTIONAL",
            options,
            materialType,
            acceptTypes: isInput && field.type === "file" ? field.accept : undefined,
            multiple: isInput && field.type === "file" ? field.multiple : undefined,
            maxFileSize: type === "FILE" ? 5 * 1024 * 1024 : undefined,
          });
        }
        const submits = form.querySelectorAll(
          'button[type="submit"].jobs-application-form__submit',
        );
        if (submits.length !== 1) {
          return fail("APPLICATION_FORM_AMBIGUOUS");
        }
        const challengePresent = form.querySelector(".jobs-application-form__captcha") !== null;
        if (challengePresent !== (!config.skipCaptchaVerification && !!config.recaptchaSiteKey)) {
          return fail("CUSTOM_VALIDATION_UNSUPPORTED");
        }
        return {
          contract: {
            version: "corporate-tools-application-config-v2",
            formExternalId: externalFormKey,
            controls,
            groups,
            challengePresent,
            finalizationIdentity: "corporate-tools:application-submit",
            validationErrorCount: form.querySelectorAll('[role="alert"]').length,
          },
        };
      },
      { config, externalFormKey: identity.externalFormKey },
    );
    if ("counts" in result) {
      await progress?.("CONTROL_COLLECTION", result.counts.controlCount);
    }
    if ("failure" in result) {
      throw new ObservationContractError(
        result.failure as ObservationFailureCode,
        "counts" in result ? result.counts : undefined,
      );
    }
    await progress?.("CONTROL_NORMALIZATION", result.contract.controls.length);
    return normalizeCustomObservation(result.contract as CustomValidationObservationContract);
  }
}

function corporateDiagnostic(
  candidateCount: number,
  outcome: ResumeUploadDiagnostic["outcome"],
  providerError = false,
): ResumeUploadDiagnostic {
  const accepted = outcome === "PROVIDER_ACCEPTED",
    rejected = outcome === "PROVIDER_REJECTED";
  return {
    outcome,
    network: [],
    timedOut: false,
    observationDurationMs: 0,
    pendingRequestCount: 0,
    widget: {
      candidateCount,
      enabled: false,
      attachmentPresent: false,
      removeControlPresent: false,
      replaceControlPresent: false,
      statusRolePresent: false,
      progressPresent: false,
      errorState: rejected,
      successState: accepted,
      additionalActionPresent: false,
    },
    uploadHandleCreated: false,
    fileValueAttached: false,
    uploadTargetPresent: candidateCount === 1,
    directTransferAttempted: false,
    directTransferSucceeded: false,
    directTransferFailed: false,
    directTransferDurationMs: 0,
    fileAssociationRecognized: false,
    targetFieldCorrelated: false,
    providerErrorsPresent: providerError,
  };
}

async function inspectCorporateAttachment(
  page: Page,
  input: Locator,
  original: ElementHandle<HTMLInputElement>,
  externalId: string,
  payload: SingleFilePayload,
): Promise<ResumeUploadDiagnostic> {
  const candidateCount = await input.count();
  if (candidateCount !== 1) {
    return corporateDiagnostic(candidateCount, "PROVIDER_STATE_INDETERMINATE");
  }
  const originalConnected = await original
    .evaluate((element) => element.isConnected)
    .catch(() => false);
  const currentIsOriginal = await input
    .evaluate((element, originalElement) => element === originalElement, original)
    .catch(() => false);
  if (!originalConnected || !currentIsOriginal) {
    return corporateDiagnostic(candidateCount, "PROVIDER_STATE_INDETERMINATE");
  }
  const expectedId = externalId.slice(3);
  const state = await input.evaluate((element: HTMLInputElement) => {
    const file = element.files?.item(0) ?? null;
    const form = element.closest('form:not([role="search"]):has([id^="jobs-app-field-"])');
    const field = element.closest(".jobs-application-form__field") ?? element.parentElement;
    const explicitError = Array.from(
      field?.querySelectorAll('[role="alert"],.jobs-application-form__error') ?? [],
    ).some((node) => (node.textContent ?? "").trim().length > 0);
    return {
      id: element.id,
      enabled: !element.disabled,
      multiple: element.multiple,
      formOwned: !!form,
      fileCount: element.files?.length ?? 0,
      name: file?.name ?? null,
      size: file?.size ?? null,
      type: file?.type ?? null,
      explicitError,
    };
  });
  const base = corporateDiagnostic(
    1,
    state.explicitError ? "PROVIDER_REJECTED" : "PROVIDER_STATE_INDETERMINATE",
    state.explicitError,
  );
  base.widget.enabled = state.enabled;
  base.uploadTargetPresent = true;
  base.targetFieldCorrelated = state.id === expectedId && state.formOwned;
  const exactFile =
    state.fileCount === 1 &&
    state.name === payload.name &&
    state.size === payload.buffer.length &&
    state.type === payload.mimeType;
  base.fileValueAttached = exactFile;
  base.fileAssociationRecognized = exactFile;
  if (state.fileCount === 1 && state.name !== null && state.size !== null && state.type !== null) {
    base.observedFile = {
      filename: state.name,
      size: state.size,
      mimeType: state.type,
      providerFieldId: externalId,
    };
  }
  base.widget.attachmentPresent = exactFile;
  if (
    state.enabled &&
    !state.multiple &&
    base.targetFieldCorrelated &&
    exactFile &&
    !state.explicitError
  ) {
    base.outcome = "PROVIDER_ACCEPTED";
    base.widget.successState = true;
    base.widget.errorState = false;
  } else if (state.explicitError || state.fileCount !== 1 || !exactFile) {
    base.outcome = "PROVIDER_REJECTED";
    base.widget.errorState = true;
    base.widget.successState = false;
  }
  // Native file selection is browser-local. No provider transfer occurs before later form submission.
  return base;
}

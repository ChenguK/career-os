import { inspectSharedHumanChallenge } from "../BrowserObservation.js";
import { createHash } from "node:crypto";
import type { Page } from "playwright";
import type {
  AtsAdapter,
  AtsCapabilities,
  SingleFilePayload,
  FinalizationEvidence,
  SubmissionAttempt,
  RestorationProgress,
} from "./AtsAdapter.js";
import type {
  FormObservation,
  ObservedQuestionRecord,
  AuthorizedCapturedAnswer,
  MaterialRetentionObservation,
  ResumeUploadDiagnostic,
  ApprovedFieldPlanItem,
  FieldPreparationResult,
} from "../domain.js";
import { GenericHtmlAdapter } from "./GenericHtmlAdapter.js";
import { ObservationContractError } from "../ObservationContract.js";
import { collectSharedFormObservation } from "../SharedFormObservation.js";

const FORM =
  'form:not([role="search"]):not([method="get" i]), form#application-form:not([role="search"]):has(input#first_name):has(input#last_name)';
const ACTION = "greenhouse:public-applicant-submit";
/** Hosted Greenhouse DOM edge. No private API writes or assumptions about employer storage. */
export class GreenhouseAdapter implements AtsAdapter {
  readonly provider = "GREENHOUSE";
  readonly executionMode = "AUTONOMOUS" as const;
  readonly submissionSupported = true as const;
  private readonly html = new GenericHtmlAdapter(FORM);
  private readonly expectedFiles = new WeakMap<Page, Map<string, string>>();
  constructor(
    private readonly options: { submissionTimeoutMs?: number; uploadTimeoutMs?: number } = {},
  ) {}
  readonly capabilities: AtsCapabilities = {
    observation: this,
    publicDomObservation: this,
    fieldPreparation: this,
    singleFileUpload: this,
    materialRetentionVerification: this,
    requiredStateVerification: this,
    humanChallenge: this,
    humanAnswerCapture: this,
    submission: this,
  };
  canHandle(url: URL) {
    return (
      url.protocol === "https:" &&
      !url.username &&
      !url.password &&
      (url.port === "" || url.port === "443") &&
      ["boards.greenhouse.io", "job-boards.greenhouse.io"].includes(url.hostname)
    );
  }
  async inspectIdentity(page: Page) {
    const url = new URL(page.url());
    if (!this.canHandle(url) || !/^\/[^/]+\/jobs\/\d+\/?$/.test(url.pathname)) {
      throw new Error("Greenhouse job identity is unavailable");
    }
    url.hash = "";
    return {
      normalizedFormUrl: url.toString(),
      externalRequisitionId: url.pathname.split("/")[3]!,
      externalFormKey: `greenhouse:${url.pathname.split("/")[3]}`,
    };
  }
  async openApplicationForm(page: Page) {
    await this.inspectIdentity(page);
    await this.html.openApplicationForm(page, false);
  }
  private form(page: Page) {
    return page.locator(FORM);
  }
  private control(page: Page, id: string) {
    if (!id.startsWith("id:") && !id.startsWith("name:")) {
      throw new Error("Greenhouse field identity is unsupported");
    }
    const key = id.startsWith("id:") ? "id" : "name";
    const value = id
      .slice(key.length + 1)
      .replace(/\\/g, "\\\\")
      .replace(/"/g, '\\"');
    return this.form(page).locator(`[${key}="${value}"]`);
  }
  async collectObservation(
    page: Page,
    _progress?: unknown,
    options?: { captureJobContext: boolean },
  ): Promise<FormObservation> {
    await this.openApplicationForm(page);
    const value = await collectSharedFormObservation(page, FORM);
    // Preserve existing Greenhouse approved native-option identities for backward compatibility.
    for (const q of value.questions) {
      if (q.fieldEvidence?.inputType === "select") {
        for (const option of q.options) {
          option.externalOptionId = `value:${option.value}`;
        }
      }
    }
    // Greenhouse upload widgets supply stable material identities absent from their hidden inputs.
    const widgets = await this.form(page)
      .locator(".file-upload[role=group]")
      .evaluateAll((groups) =>
        groups
          .filter((group) => group.getClientRects().length > 0)
          .map((group, displayOrder) => {
            const key =
              group.getAttribute("aria-labelledby") === "upload-label-resume"
                ? "resume"
                : group.getAttribute("aria-labelledby") === "upload-label-cover_letter"
                  ? "cover_letter"
                  : null;
            if (!key) {
              return {
                unresolved: true as const,
                position: displayOrder,
                label:
                  (
                    group
                      .getAttribute("aria-labelledby")
                      ?.split(/\s+/)
                      .map((id) => document.getElementById(id)?.textContent ?? "")
                      .join(" ")
                      .trim() || group.getAttribute("aria-label")
                  )?.slice(0, 300) ?? null,
                enabled: group.getAttribute("aria-disabled") !== "true",
                required:
                  group.getAttribute("aria-required") === "true" || group.hasAttribute("required"),
              };
            }
            return {
              unresolved: false as const,
              externalFieldId: `id:${key}`,
              materialType: key === "resume" ? ("RESUME" as const) : ("COVER_LETTER" as const),
              label: document.getElementById(`upload-label-${key}`)?.textContent?.trim() ?? key,
              required:
                group.getAttribute("aria-required") === "true" || group.hasAttribute("required"),
              acceptTypes: group.querySelector("input")?.getAttribute("accept") ?? null,
              displayOrder,
              pageKey: "application",
            };
          }),
      );
    const unresolved = widgets.filter((w) => w.unresolved);
    if (unresolved.length) {
      const error = new ObservationContractError("CUSTOM_FIELD_IDENTITY_MISSING");
      error.inspection = {
        complete: false,
        stage: "PROVIDER_AUGMENTATION",
        issues: unresolved.slice(0, 200).map((w) => ({
          cause: "UPLOAD_IDENTITY",
          tag: "div",
          inputType: "file",
          role: "group",
          label: w.label,
          id: null,
          name: null,
          required: w.required,
          visible: true,
          enabled: w.enabled,
          position: w.position,
          upload: true,
          options: [],
        })),
        controls: [
          ...value.questions.map((q) => ({
            externalId: q.externalQuestionId,
            label: q.questionText.slice(0, 300),
            answerType: q.answerType,
            required: q.required,
            options: q.options.slice(0, 50).map((o) => o.label.slice(0, 300)),
          })),
          ...value.materialRequirements.map((m) => ({
            externalId: m.externalFieldId,
            label: m.label.slice(0, 300),
            answerType: "FILE",
            required: m.required,
            options: [],
          })),
        ].slice(0, 200),
      };
      throw error;
    }
    for (const widget of widgets) {
      if (widget.unresolved) {
        continue;
      }
      value.materialRequirements = value.materialRequirements.filter(
        (m) => m.externalFieldId !== widget.externalFieldId,
      );
      value.materialRequirements.push({
        externalFieldId: widget.externalFieldId,
        materialType: widget.materialType,
        label: widget.label,
        required: widget.required,
        acceptTypes: widget.acceptTypes,
        displayOrder: widget.displayOrder,
        pageKey: widget.pageKey,
      });
    }

    return {
      ...value,
      jobContext: options?.captureJobContext ? await this.readJobContext(page) : undefined,
    };
  }
  async readJobContext(page: Page) {
    await this.inspectIdentity(page);
    return page.evaluate(() => {
      const descriptions = document.querySelectorAll("#content,.job__description"),
        titles = document.querySelectorAll("h1");
      if (
        descriptions.length !== 1 ||
        titles.length !== 1 ||
        descriptions[0]!.querySelector("form,input,textarea,select")
      ) {
        return undefined;
      }
      const text = (descriptions[0] as HTMLElement).innerText.trim(),
        title = (titles[0] as HTMLElement).innerText.trim();
      return text.length >= 100 && text.length <= 200000 && title
        ? { sourceUrl: location.href, postingUrl: location.href, title, text }
        : undefined;
    });
  }
  async prepareFields(
    page: Page,
    fields: ApprovedFieldPlanItem[],
  ): Promise<FieldPreparationResult[]> {
    await this.openApplicationForm(page);
    const observed = await this.collectObservation(page);
    const results: FieldPreparationResult[] = [];
    for (const f of fields) {
      const q = observed.questions.find((q) => q.externalQuestionId === f.externalId);
      if (!q || q.answerType !== f.answerType) {
        results.push({
          planItemId: f.id,
          outcome: "FAILED",
          safeMessage: "This Greenhouse control needs applicant assistance",
          preparedAt: null,
        });
        break;
      }
      let field = f;
      if (q.answerType === "SINGLE_SELECT") {
        const supplied = JSON.parse(f.textValue ?? "null") as {
          externalOptionId?: string;
          value?: string;
        } | null;
        const option = q.options.find(
          (o) => o.externalOptionId === supplied?.externalOptionId && o.value === supplied?.value,
        );
        if (!option) {
          throw new Error("Approved Greenhouse option identity changed");
        }
        // Native selects use the existing value contract. Accessible widgets need
        // the complete approved identity/value pair for shared selection readback.
        if (q.fieldEvidence?.interactionKind !== "ACCESSIBLE_COMBOBOX") {
          field = { ...f, textValue: option.value };
        }
      }
      const value = await this.html.prepareFields(page, [field]);
      results.push(...value);
      if (value.some((v) => v.outcome !== "PREPARED")) {
        break;
      }
    }
    return results;
  }
  async inspectFileControl(page: Page, id: string) {
    const c = this.control(page, id);
    const n = await c.count();
    if (!n) {
      return "MISSING" as const;
    }
    if (n !== 1) {
      return "AMBIGUOUS" as const;
    }
    return c.evaluate((e: HTMLInputElement, externalId) => {
      const key = externalId.slice(externalId.indexOf(":") + 1),
        group = e.closest(".file-upload[role=group]");
      if (e.type !== "file") {
        return "UNKNOWN" as const;
      }
      if (
        !group ||
        group.getAttribute("aria-labelledby") !== `upload-label-${key}` ||
        group.querySelectorAll("input[type=file]").length !== 1
      ) {
        return "AMBIGUOUS" as const;
      }
      return e.files?.length ? ("EXISTING_FILE_PRESENT" as const) : ("EMPTY" as const);
    }, id);
  }
  async inspectMaterialRetention(
    page: Page,
    id: string,
    expectedFilename?: string,
  ): Promise<MaterialRetentionObservation> {
    const key =
      id === "id:resume" || id === "name:resume"
        ? "resume"
        : id === "id:cover_letter" || id === "name:cover_letter"
          ? "cover_letter"
          : null;
    const group = this.form(page).locator(
        key ? `.file-upload[role="group"][aria-labelledby="upload-label-${key}"]` : ":not(*)",
      ),
      count = await group.count();
    const empty = {
      candidateCount: count,
      controlConnected: false,
      controlEnabled: false,
      rawControlNonEmpty: false,
      attachmentIndicatorPresent: false,
      removeIndicatorPresent: false,
      replaceIndicatorPresent: false,
      statusIndicatorPresent: false,
      typedFileStatePresent: false,
      requirementSatisfied: false,
      observationDurationMs: 0,
    };
    if (count !== 1) {
      return { outcome: count ? "AMBIGUOUS" : "MISSING", evidence: empty };
    }
    const expected = expectedFilename ?? this.expectedFiles.get(page)?.get(id);
    const state = await group.evaluate(
      (group, expected) => {
        const inputs = [...group.querySelectorAll<HTMLInputElement>("input[type=file]")];
        const input = inputs[0];
        const visible = (node: Element) =>
          node.getClientRects().length > 0 &&
          getComputedStyle(node).visibility !== "hidden" &&
          getComputedStyle(node).display !== "none" &&
          !node.closest('[hidden],[aria-hidden="true"]');
        const progress = [...group.querySelectorAll("[role=progressbar],[aria-busy=true]")].some(
          visible,
        );
        const error = [...group.querySelectorAll(".helper-text--error,[aria-invalid=true]")].some(
          (n) => visible(n) && !!n.textContent?.trim(),
        );
        const names = [...group.querySelectorAll(".file-upload__filename")]
          .filter(visible)
          .map((n) =>
            (
              [...n.querySelectorAll(":scope > p.body.body__secondary")].find(visible)
                ?.textContent ?? ""
            ).trim(),
          )
          .filter(Boolean);
        const remove = [...group.querySelectorAll('button[aria-label="Remove file"]')].some(
          visible,
        );
        const outstanding = [...group.querySelectorAll(".button-container button")].some(
          (n) => visible(n) && /^(?:attach|upload)$/i.test(n.textContent?.trim() ?? ""),
        );
        return {
          connected: group.isConnected,
          enabled: !input?.disabled,
          raw: !!input?.files?.length,
          ambiguous:
            inputs.length > 1 ||
            (!!input && input.id !== expected.key && input.name !== expected.key),
          names,
          remove,
          progress,
          error,
          outstanding,
          matched: names.length === 1 && (!expected.filename || names[0] === expected.filename),
        };
      },
      { filename: expected, key },
    );
    const accepted =
      !state.ambiguous &&
      !state.progress &&
      !state.error &&
      !state.outstanding &&
      state.matched &&
      state.remove;
    const absent =
      !state.ambiguous &&
      !state.progress &&
      !state.error &&
      !state.raw &&
      !state.names.length &&
      state.outstanding;
    return {
      outcome: state.ambiguous
        ? "AMBIGUOUS"
        : accepted
          ? "ATTACHED_VERIFIED"
          : absent
            ? "NOT_RETAINED"
            : "INDETERMINATE",
      attachmentState: accepted
        ? "VISIBLY_ATTACHED"
        : state.progress
          ? "UPLOAD_PENDING"
          : state.error
            ? "VISIBLE_FAILURE"
            : absent
              ? "CLEARLY_ABSENT"
              : state.raw
                ? "SELECTED_LOCALLY"
                : "UNCERTAIN",
      visibleFilenames: state.names,
      evidence: {
        ...empty,
        controlConnected: state.connected,
        controlEnabled: state.enabled,
        rawControlNonEmpty: state.raw,
        attachmentIndicatorPresent: state.names.length === 1,
        removeIndicatorPresent: state.remove,
        statusIndicatorPresent: false,
        typedFileStatePresent: accepted,
        requirementSatisfied: accepted,
      },
    };
  }
  async verifyPreparedFileIdentity(
    page: Page,
    id: string,
    expected: { filename: string; bytes: number; mime: string; sha256?: string },
  ) {
    if (
      (await this.inspectMaterialRetention(page, id, expected.filename)).outcome !==
      "ATTACHED_VERIFIED"
    ) {
      return false;
    }
    const local =
      (await this.control(page, id).count()) === 0
        ? null
        : await this.control(page, id).evaluate(async (e: HTMLInputElement) => {
            const f = e.files?.[0];
            return f
              ? {
                  name: f.name,
                  size: f.size,
                  type: f.type,
                  hash: crypto.subtle
                    ? Array.from(
                        new Uint8Array(
                          await crypto.subtle.digest("SHA-256", await f.arrayBuffer()),
                        ),
                        (b) => b.toString(16).padStart(2, "0"),
                      ).join("")
                    : null,
                }
              : null;
          });
    if (
      local &&
      (local.name !== expected.filename ||
        local.size !== expected.bytes ||
        local.type !== expected.mime ||
        (expected.sha256 && local.hash !== expected.sha256))
    ) {
      return false;
    }
    let names = this.expectedFiles.get(page);
    if (!names) {
      names = new Map();
      this.expectedFiles.set(page, names);
    }
    names.set(id, expected.filename);
    return true;
  }
  async prepareSingleFile(page: Page, id: string, payload: SingleFilePayload) {
    await this.openApplicationForm(page);
    const before = await this.inspectMaterialRetention(page, id, payload.name);
    let attempted = false;
    const start = Date.now();
    if (
      before.outcome === "NOT_RETAINED" &&
      (await this.inspectFileControl(page, id)) === "EMPTY"
    ) {
      attempted = true;
      await this.control(page, id).setInputFiles(payload);
    }
    let observed = before;
    if (attempted) {
      do {
        observed = await this.inspectMaterialRetention(page, id, payload.name);
        if (
          observed.outcome === "ATTACHED_VERIFIED" ||
          observed.attachmentState === "VISIBLE_FAILURE" ||
          observed.outcome === "AMBIGUOUS"
        ) {
          break;
        }
        await new Promise((r) => setTimeout(r, 100));
      } while (Date.now() - start < (this.options.uploadTimeoutMs ?? 10000));
    }
    const accepted =
      attempted &&
      observed.outcome === "ATTACHED_VERIFIED" &&
      (await this.verifyPreparedFileIdentity(page, id, {
        filename: payload.name,
        bytes: payload.buffer.length,
        mime: payload.mimeType,
        sha256: createHash("sha256").update(payload.buffer).digest("hex"),
      }));
    const diagnostic: ResumeUploadDiagnostic = {
      outcome: accepted
        ? "PROVIDER_ACCEPTED"
        : observed.attachmentState === "VISIBLE_FAILURE"
          ? "PROVIDER_REJECTED"
          : "PROVIDER_STATE_INDETERMINATE",
      network: [],
      widget: {
        candidateCount: observed.evidence.candidateCount,
        enabled: observed.evidence.controlEnabled,
        attachmentPresent: observed.evidence.attachmentIndicatorPresent,
        removeControlPresent: observed.evidence.removeIndicatorPresent,
        replaceControlPresent: false,
        statusRolePresent: false,
        progressPresent: observed.attachmentState === "UPLOAD_PENDING",
        errorState: observed.attachmentState === "VISIBLE_FAILURE",
        successState: accepted,
        additionalActionPresent: !accepted,
      },
      timedOut: false,
      observationDurationMs: Math.min(60000, Date.now() - start),
      pendingRequestCount: 0,
      targetFieldCorrelated: accepted,
      fileValueAttached: accepted,
      observedFile: accepted
        ? {
            filename: payload.name,
            size: payload.buffer.length,
            mimeType: payload.mimeType,
            providerFieldId: id,
            displayedFilenameMatch: true,
          }
        : undefined,
    };
    return {
      result: {
        status: attempted
          ? ("INTERACTION_COMPLETED_PENDING_PROVIDER_VERIFICATION" as const)
          : ("FAILED_PROVIDER" as const),
        interactionAttempted: attempted,
        safeMessage: accepted
          ? "Greenhouse visibly accepted the attachment"
          : "The attachment needs verification before continuing",
      },
      diagnostic,
    };
  }
  async inspectHumanChallenge(page: Page) {
    return inspectSharedHumanChallenge(page);
  }

  async inspectRequiredState(
    page: Page,
    requiredIds: readonly string[],
    optionalIds: readonly string[],
  ) {
    const observed = await this.collectObservation(page);
    const known = new Set([...requiredIds, ...optionalIds]);
    const controls = [];
    for (const id of requiredIds) {
      const q = observed.questions.find((q) => q.externalQuestionId === id),
        m = observed.materialRequirements.find((m) => m.externalFieldId === id);
      let satisfied = false;
      if (m) {
        satisfied = (await this.inspectMaterialRetention(page, id)).outcome === "ATTACHED_VERIFIED";
      } else if (q) {
        const c = this.control(page, id);
        if ((await c.count()) === 1) {
          satisfied = await c.evaluate(
            (e: HTMLInputElement | HTMLSelectElement | HTMLTextAreaElement) =>
              e.getAttribute("aria-invalid") !== "true" &&
              (e instanceof HTMLInputElement && (e.type === "checkbox" || e.type === "radio")
                ? e.checked
                : !!e.value.trim()) &&
              e.checkValidity(),
          );
        }
      }
      controls.push({
        externalId: id,
        required: true,
        satisfied,
        kind: m ? ("MATERIAL" as const) : ("FIELD" as const),
      });
    }
    const unapprovedRequiredExternalIds = [
      ...observed.questions.map((q) => ({ id: q.externalQuestionId, required: q.required })),
      ...observed.materialRequirements.map((m) => ({
        id: m.externalFieldId,
        required: m.required,
      })),
    ]
      .filter((v) => v.required && !known.has(v.id))
      .map((v) => v.id);
    return {
      controls,
      optionalUnansweredIds: [],
      unapprovedRequiredExternalIds,
      finalizationState: await this.inspectSubmissionControl(page, ACTION),
    };
  }
  async captureApplicationAnswers(
    page: Page,
    questions: readonly ObservedQuestionRecord[],
    baseline: ReadonlyMap<string, string>,
  ) {
    const current = await this.collectObservation(page);
    const values = [];
    for (const q of questions.filter((q) => q.active)) {
      const now = current.questions.find((v) => v.externalQuestionId === q.externalQuestionId);
      if (
        !now ||
        now.answerType !== q.answerType ||
        now.questionText !== q.questionText ||
        now.required !== q.required ||
        JSON.stringify(now.options) !== JSON.stringify(q.options)
      ) {
        throw new Error("Greenhouse question identity changed");
      }
      const c = this.control(page, q.externalQuestionId);
      if ((await c.count()) !== 1) {
        throw new Error("Greenhouse answer identity is ambiguous");
      }
      let value: unknown = await c.inputValue();
      if (q.answerType === "BOOLEAN") {
        value = await c.isChecked();
      } else if (q.answerType === "SINGLE_SELECT") {
        const o = q.options.find((o) => o.value === value);
        if (value && !o) {
          throw new Error("Greenhouse selected option is not in the approved set");
        }
        value = o ? { externalOptionId: o.externalOptionId, value: o.value } : null;
      } else if (q.answerType === "MULTI_SELECT") {
        throw new Error("Greenhouse multiselect requires a verified execution contract");
      }
      const valueJson = JSON.stringify(value);
      values.push({
        externalFieldId: q.externalQuestionId,
        questionFingerprint: q.fingerprint,
        canonicalKey: null,
        controlType: q.answerType,
        valueJson,
        provenance:
          baseline.get(q.externalQuestionId) === valueJson
            ? ("CAREEROS_UNCHANGED" as const)
            : ("USER_ENTERED" as const),
      });
    }
    return values;
  }
  async restoreApplicationAnswers(
    page: Page,
    answers: readonly AuthorizedCapturedAnswer[],
    questions: readonly ObservedQuestionRecord[],
    progress: (e: RestorationProgress) => Promise<void> = async () => {},
  ) {
    for (const answer of answers) {
      const q = questions.find((q) => q.externalQuestionId === answer.externalId);
      if (!q || q.answerType !== answer.inputType || answer.inputType === "MULTI_SELECT") {
        throw new Error("Greenhouse restoration identity changed");
      }
      const v = JSON.parse(answer.approvedValue);
      const before = (await this.captureApplicationAnswers(page, [q], new Map()))[0];
      if (before?.valueJson === answer.approvedValue) {
        await progress({
          externalId: answer.externalId,
          controlType: answer.inputType,
          externalOptionId: null,
          phase: "READBACK",
          state: "VERIFIED",
          operation: "VERIFY_APPROVED_VALUE",
          failureCategory: null,
          safeMessage: null,
          interactionBegan: false,
          controlChanged: false,
        });
        continue;
      }
      const field: ApprovedFieldPlanItem = {
        id: 1,
        externalId: answer.externalId,
        answerType: answer.inputType,
        textValue:
          answer.inputType === "SINGLE_SELECT"
            ? JSON.stringify(v)
            : typeof v === "string"
              ? v
              : null,
        booleanValue: typeof v === "boolean" ? v : null,
        numberValue: answer.inputType === "NUMBER" ? Number(v) : null,
        source: "PREPARATION_APPROVAL",
        sourceRecordId: 0,
        canonicalKey: answer.canonicalKey,
        sourceVerifiedAt: "",
      };
      const event = (
        state: RestorationProgress["state"],
        phase: RestorationProgress["phase"],
      ): RestorationProgress => ({
        externalId: answer.externalId,
        controlType: answer.inputType,
        externalOptionId: null,
        phase,
        state,
        operation: "RESTORE_APPROVED_VALUE",
        failureCategory: null,
        safeMessage: null,
        interactionBegan: true,
        controlChanged: true,
      });
      await progress(event("INTERACTION_STARTED", "INTERACTING"));
      const result = await this.prepareFields(page, [field]);
      const captured = (await this.captureApplicationAnswers(page, [q], new Map()))[0];
      if (result[0]?.outcome !== "PREPARED" || captured?.valueJson !== answer.approvedValue) {
        throw new Error("Greenhouse approved answer readback failed");
      }
      await progress(event("VERIFIED", "READBACK"));
    }
  }
  async inspectFinalizationEvidence(page: Page, identity: string): Promise<FinalizationEvidence> {
    await this.inspectIdentity(page);
    const form = this.form(page),
      control = form.locator("button[type=submit],input[type=submit]");
    const count = await control.count(),
      visible = count === 1 && (await control.isVisible()),
      enabled =
        count === 1 &&
        (await control.isEnabled()) &&
        (await control.getAttribute("aria-disabled")) !== "true";
    const observed = await this.collectObservation(page);
    const state = await this.inspectRequiredStateWithoutSubmit(page, observed);
    const target = new URL(page.url());
    const scoped =
      (await form.count()) === 1 &&
      (await form.evaluate(
        (f, expected) => f.id === "application-form" && (f as HTMLFormElement).action === expected,
        target.origin + target.pathname + target.search,
      ));
    const submitLabel = count === 1 ? (await control.innerText()).trim() : "";
    const challengePresent = (await this.inspectHumanChallenge(page)) !== "NO_HUMAN_CHALLENGE";
    const pendingProviderState =
      (await form.locator("[role=progressbar],[aria-busy=true]").count()) > 0;
    const unsupported =
      (await form.getAttribute("novalidate")) !== null ||
      observed.questions.some((q) =>
        ["AUTOCOMPLETE", "CUSTOM_SELECTION"].includes(q.fieldEvidence?.interactionKind ?? ""),
      );
    return {
      providerActionIdentity: identity,
      classification:
        unsupported || identity !== ACTION || !scoped || submitLabel !== "Submit application"
          ? "UNSUPPORTED"
          : count === 0
            ? "MISSING"
            : count > 1
              ? "AMBIGUOUS"
              : !visible
                ? "HIDDEN"
                : challengePresent
                  ? "CHALLENGE_BLOCKED"
                  : pendingProviderState
                    ? "PENDING_PROVIDER_STATE"
                    : state.length
                      ? "DISABLED_PROVIDER_VALIDATION"
                      : enabled
                        ? "READY"
                        : "DISABLED_NO_BLOCKER",
      controlCount: count,
      visible,
      enabled,
      nativeFormValid: await form.evaluate((f) => (f as HTMLFormElement).checkValidity()),
      invalidRequiredControls: state,
      blockerCount: state.length + Number(challengePresent) + Number(pendingProviderState),
      challengePresent,
      pendingProviderState,
      observedAt: new Date().toISOString(),
    };
  }
  private async inspectRequiredStateWithoutSubmit(page: Page, observed: FormObservation) {
    const invalid = [];
    for (const q of observed.questions.filter((q) => q.required)) {
      const c = this.control(page, q.externalQuestionId);
      const valid =
        (await c.count()) === 1 &&
        (await c.evaluate(
          (e: HTMLInputElement) =>
            e.getAttribute("aria-invalid") !== "true" &&
            (e.type === "checkbox" || e.type === "radio" ? e.checked : !!e.value.trim()) &&
            e.checkValidity(),
        ));
      if (!valid) {
        invalid.push({
          externalId: q.externalQuestionId,
          controlType: q.answerType,
          conditional: false,
          safeMessage: "A required application answer needs attention",
        });
      }
    }
    for (const m of observed.materialRequirements.filter((m) => m.required)) {
      if (
        (await this.inspectMaterialRetention(page, m.externalFieldId)).outcome !==
        "ATTACHED_VERIFIED"
      ) {
        invalid.push({
          externalId: m.externalFieldId,
          controlType: "FILE",
          conditional: false,
          safeMessage: "A required attachment needs verification",
        });
      }
    }
    if (
      await this.form(page)
        .locator("[aria-invalid=true],.helper-text--error")
        .filter({ visible: true })
        .count()
    ) {
      invalid.push({
        externalId: "provider-validation",
        controlType: "FORM",
        conditional: false,
        safeMessage: "Greenhouse reports a validation error",
      });
    }
    return invalid;
  }
  async inspectSubmissionControl(page: Page, identity: string) {
    const e = await this.inspectFinalizationEvidence(page, identity);
    return e.classification === "READY"
      ? ("READY" as const)
      : e.classification === "MISSING" || e.classification === "UNSUPPORTED"
        ? ("MISSING" as const)
        : e.classification === "AMBIGUOUS"
          ? ("AMBIGUOUS" as const)
          : ("DISABLED" as const);
  }
  async finalizeOnce(page: Page, identity: string): Promise<SubmissionAttempt> {
    const result = (
      outcome: SubmissionAttempt["outcome"],
      attempted: boolean,
      message: string,
    ): SubmissionAttempt => ({
      outcome,
      interactionAttempted: attempted,
      confirmationStatePresent: false,
      providerSubmissionReferenceHash: null,
      safeMessage: message,
    });
    if ((await this.inspectSubmissionControl(page, identity)) !== "READY") {
      return result("INDETERMINATE", false, "The Greenhouse submission control is not ready");
    }
    const before = new URL((await this.inspectIdentity(page)).normalizedFormUrl),
      destination = before.pathname.replace(/\/$/, "") + "/confirmation";
    try {
      await this.form(page)
        .locator("button[type=submit],input[type=submit]")
        .click({ timeout: 5000 });
    } catch {
      return result(
        "INDETERMINATE",
        true,
        "The submission interaction is uncertain; do not repeat it",
      );
    }
    const start = Date.now();
    do {
      const current = new URL(page.url());
      if (current.origin === before.origin && current.pathname === destination) {
        const content = page.locator(".confirmation .confirmation__content");
        const backlink = page.locator(".confirmation__links a");
        if (
          (await content.count()) === 1 &&
          (await content.isVisible()) &&
          (await content.innerText()).trim().length > 10 &&
          (await backlink.evaluateAll(
            (links, expected) =>
              links.some((a) => {
                const u = new URL((a as HTMLAnchorElement).href);
                return u.origin === expected.origin && u.pathname === expected.path;
              }),
            { origin: before.origin, path: before.pathname },
          ))
        ) {
          return {
            ...result(
              "ACCEPTED",
              true,
              "Greenhouse displayed the application-specific confirmation page",
            ),
            confirmationStatePresent: true,
            applicationConfirmationSource: "VISIBLE_APPLICATION_SUCCESS",
            providerSubmissionReferenceHash: createHash("sha256")
              .update(current.origin + current.pathname)
              .digest("hex"),
          };
        }
      }
      if (
        current.origin === before.origin &&
        current.pathname === before.pathname &&
        (await this.form(page)
          .locator("[aria-invalid=true],.helper-text--error")
          .filter({ visible: true })
          .count())
      ) {
        return result("REJECTED", true, "Greenhouse displayed application validation errors");
      }
      await new Promise((r) => setTimeout(r, 100));
    } while (Date.now() - start < (this.options.submissionTimeoutMs ?? 15000));
    return result(
      "INDETERMINATE",
      true,
      "CareerOS could not verify Greenhouse confirmation; do not repeat Submit",
    );
  }
}

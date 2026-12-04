import type { Page, Locator } from "playwright";
import type { ClassifiedField } from "../QuestionContext.js";
import type { ObservedQuestionRecord } from "../domain.js";
import type { GuardedSelectionCapability, SelectionBinding } from "../GuardedFieldExecution.js";

/** Legacy candidate primitives plus the narrowly scoped, observed rendered-radio contract. */
export class AshbyGuardedSelections implements GuardedSelectionCapability {
  readonly verification: "VERIFIED" | "UNVERIFIED";
  readonly contractVersion: string;
  readonly supportedTypes = ["SINGLE_SELECT"] as const;
  readonly explicitOptionalSkipSupported = true;
  constructor(
    private readonly manifest: (page: Page) => readonly ClassifiedField[],
    private readonly renderedRadio = false,
  ) {
    this.verification = renderedRadio ? "VERIFIED" : "UNVERIFIED";
    this.contractVersion = renderedRadio
      ? "ASHBY_RENDERED_RADIO_V2"
      : "ASHBY_SCOPED_SINGLE_SELECT_V1";
  }
  private async control(page: Page, b: SelectionBinding): Promise<Locator> {
    const matches = this.manifest(page).filter(
      (f) =>
        f.canonicalId === b.canonicalId &&
        f.context.sourceFormId === b.context.sourceFormId &&
        f.context.sectionId === b.context.sectionId &&
        f.context.fieldId === b.context.fieldId &&
        f.context.providerQuestionId === b.context.providerQuestionId &&
        JSON.stringify(f.context) === JSON.stringify(b.context),
    );
    if (
      matches.length !== 1 ||
      !matches[0]!.visible ||
      matches[0]!.required !== b.required ||
      matches[0]!.fieldType !== "ValueSelect"
    ) {
      throw new Error("Ashby scoped selection binding unavailable");
    }
    const f = matches[0]!,
      escape = (s: string) => s.replaceAll("\\", "\\\\").replaceAll('"', '\\"');
    // Field-entry identity and provider field path are both required; never section ordinal or label alone.
    const entry = page.locator(
      `[data-field-entry-id="${escape(f.renderEntryId)}"][data-field-path="${escape(f.context.fieldId)}"]`,
    );
    if ((await entry.count()) !== 1 || !(await entry.isVisible())) {
      throw new Error("Ashby selection entry is missing, hidden or ambiguous");
    }
    if (this.renderedRadio) {
      await this.renderedScope(page, entry, f, b);
      return entry;
    }
    const control = entry.locator("select");
    const radios = entry.locator("input[type=radio]");
    if ((await control.count()) > 0 && (await radios.count()) > 0) {
      throw new Error("Mixed selection controls unsupported");
    }
    if ((await control.count()) === 0 && (await radios.count()) > 0) {
      if (!(await radios.first().isVisible())) {
        throw new Error("Ashby radio unavailable");
      }
    } else if (
      (await control.count()) !== 1 ||
      !(await control.isVisible()) ||
      !(await control.isEnabled())
    ) {
      throw new Error("Ashby selection control unsupported");
    }
    if (
      !(await entry.evaluate(
        (el, scope) => {
          const form = el.closest(".ashby-survey-form-container");
          const section = el.closest("[data-section-id]");
          return (
            form?.getAttribute("data-source-form-id") === scope.form &&
            section?.getAttribute("data-section-id") === scope.section
          );
        },
        { form: b.context.sourceFormId, section: b.context.sectionId },
      ))
    ) {
      throw new Error("Ashby survey form boundary missing");
    }
    if (
      (await entry.locator("[data-conditional], [aria-controls]").count()) ||
      (await entry.getAttribute("data-conditional")) !== null
    ) {
      throw new Error("Ashby conditional survey unsupported");
    }
    return (await control.count()) === 1 ? control : entry;
  }
  private async renderedScope(
    page: Page,
    entry: Locator,
    field: ClassifiedField,
    b: SelectionBinding,
  ) {
    if (
      b.context.provider !== "ASHBY" ||
      b.context.classification !== "SURVEY" ||
      b.context.observationVersion !== "ASHBY_FORM_CLASSIFICATION_V1" ||
      !/^section:\d+$/.test(b.context.sectionId)
    ) {
      throw new Error("Unverified survey classification");
    }
    const siblings = this.manifest(page).filter(
      (f) =>
        f.visible &&
        f.context.classification === "SURVEY" &&
        f.context.sourceFormId === b.context.sourceFormId,
    );
    const valid = await entry.evaluate(
      (node, { siblings, sectionId }) => {
        const form = node.closest(".ashby-survey-form-container");
        const section = node.closest(".ashby-application-form-section-container");
        if (
          !form ||
          !section ||
          form.querySelectorAll(".ashby-application-form-container").length !== 1
        ) {
          return false;
        }
        const sections = Array.from(
          form.querySelectorAll(".ashby-application-form-section-container"),
        );
        if (sectionId !== "section:" + sections.indexOf(section)) {
          return false;
        }
        const entries = Array.from(form.querySelectorAll<HTMLElement>("[data-field-entry-id]"));
        if (
          entries.length !== siblings.length ||
          entries.some(
            (e) =>
              siblings.filter(
                (f) =>
                  f.renderEntryId === e.dataset.fieldEntryId &&
                  f.context.fieldId === e.dataset.fieldPath &&
                  f.context.sectionId ===
                    "section:" +
                      sections.indexOf(e.closest(".ashby-application-form-section-container")!),
              ).length !== 1,
          )
        ) {
          return false;
        }
        return (
          !form.querySelector('[data-conditional],[aria-controls],[aria-disabled="true"]') &&
          !form.closest('[hidden],[aria-hidden="true"]') &&
          node.querySelectorAll('input:not([type="radio"]),select,textarea').length === 0 &&
          node.querySelectorAll("fieldset.ashby-application-form-input-radio-group").length === 1
        );
      },
      { siblings, sectionId: b.context.sectionId },
    );
    const suffix = "_" + field.context.fieldId;
    if (
      !valid ||
      !field.renderEntryId.endsWith(suffix) ||
      !new RegExp("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$", "i").test(
        field.renderEntryId.slice(0, -suffix.length),
      )
    ) {
      throw new Error("Survey render/form/section identity changed");
    }
  }
  async preflight(page: Page, b: SelectionBinding, q: ObservedQuestionRecord) {
    const control = await this.control(page, b);
    if (await control.evaluate((n) => n instanceof HTMLSelectElement)) {
      const options = await control.locator("option").evaluateAll((nodes) =>
        nodes.map((node) => ({
          id: node.getAttribute("data-option-id"),
          value: (node as HTMLOptionElement).value,
          disabled: (node as HTMLOptionElement).disabled,
        })),
      );
      if (
        (await control.getAttribute("multiple")) !== null ||
        (await control.evaluate((node: HTMLSelectElement) => node.required)) !== b.required
      ) {
        throw new Error("Ashby selection shape changed");
      }
      for (const option of q.options) {
        if (
          options.filter(
            (o) => o.id === option.externalOptionId && o.value === option.value && !o.disabled,
          ).length !== 1
        ) {
          throw new Error("Ashby exact option identity unavailable");
        }
      }
      if (options.filter((o) => o.value !== "").length !== q.options.length) {
        throw new Error("Ashby options changed");
      }
    } else {
      if (this.renderedRadio) {
        const title = control.locator(".ashby-application-form-question-title");
        if (
          (await title.count()) !== 1 ||
          (await title.innerText()).trim() !== q.questionText.trim()
        ) {
          throw new Error("Survey wording changed");
        }
      }
      if (await control.locator("input:not([type=radio]),textarea,select").count()) {
        throw new Error("Mixed radio controls unsupported");
      }
      await this.radioOptions(control, b, q);
    }
  }
  private async radioOptions(entry: Locator, b: SelectionBinding, q: ObservedQuestionRecord) {
    const radios = entry.locator("input[type=radio]");
    const actual = await radios.evaluateAll((nodes) =>
      nodes.map((n) => {
        const r = n as HTMLInputElement;
        const label = Array.from(r.labels ?? [])
          .map((l) => l.textContent?.trim() ?? "")
          .join(" ");
        return {
          id: r.id,
          name: r.name,
          stable: r.dataset.optionId ?? null,
          value: r.hasAttribute("value") ? r.value : label,
          label,
          required: r.required,
          disabled: r.matches(":disabled") || !!r.closest('[inert],[aria-disabled="true"]'),
          visible: r.getClientRects().length > 0 && getComputedStyle(r).visibility === "visible",
          checked: r.checked,
          groupCount: Array.from(
            r.ownerDocument.querySelectorAll<HTMLInputElement>("input[type=radio]"),
          ).filter((other) => other.name === r.name).length,
        };
      }),
    );
    if (
      actual.length !== q.options.length ||
      actual.length === 0 ||
      new Set(actual.map((o) => o.value)).size !== actual.length ||
      new Set(actual.map((o) => o.id)).size !== actual.length ||
      new Set(actual.map((o) => o.name)).size !== 1 ||
      actual.some(
        (o) =>
          !o.visible ||
          o.disabled ||
          (!this.renderedRadio && o.required !== b.required) ||
          !o.name ||
          o.groupCount !== actual.length,
      ) ||
      actual.filter((o) => o.checked).length > 1
    ) {
      throw new Error("Ashby radio shape changed");
    }
    if (this.renderedRadio) {
      const required = await entry.evaluate((node) => {
        const label = node.querySelector(".ashby-application-form-question-title");
        return (
          !!node.querySelector('input[required],[aria-required="true"],[data-required="true"]') ||
          (!!label &&
            ["::before", "::after"].some(
              (p) => getComputedStyle(label, p).content.replace(/^["']|["']$/g, "") === "*",
            ))
        );
      });
      if (required !== b.required) {
        throw new Error("Survey requiredness changed");
      }
    }
    const prefix = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";
    const renderEntryId = this.renderedRadio
      ? await entry.getAttribute("data-field-entry-id")
      : null;
    const mapped = q.options.map((expected, index) => {
      const current = actual[index]!;
      const suffix = `_${b.context.fieldId}-labeled-radio-${index}`;
      // An ephemeral prefix is accepted only with exact provider field/ordinal grammar,
      // full unchanged ordered option values AND labels, and the verified form/section manifest.
      const rendered = (id: string) =>
        id.endsWith(suffix) && new RegExp(`^${prefix}$`, "i").test(id.slice(0, -suffix.length));
      const identity = this.renderedRadio
        ? current.stable === null &&
          expected.externalOptionId === `${b.context.fieldId}-labeled-radio-${index}` &&
          current.id === `${renderEntryId}-labeled-radio-${index}`
        : current.stable !== null
          ? current.stable === expected.externalOptionId
          : current.id === expected.externalOptionId ||
            (rendered(expected.externalOptionId) &&
              rendered(current.id) &&
              current.name === current.id.slice(0, -`-labeled-radio-${index}`.length));
      if (this.renderedRadio && current.name !== renderEntryId) {
        throw new Error("Survey radio group changed");
      }
      if (!identity || current.value !== expected.value || current.label !== expected.label) {
        throw new Error("Ashby radio option identity changed");
      }
      return { ...current, externalOptionId: expected.externalOptionId };
    });
    return mapped;
  }
  async readSelection(page: Page, b: SelectionBinding, q: ObservedQuestionRecord) {
    const control = await this.control(page, b);
    if (!(await control.evaluate((n) => n instanceof HTMLSelectElement))) {
      const checked = (await this.radioOptions(control, b, q)).filter((o) => o.checked);
      return checked.length
        ? { externalOptionId: checked[0]!.externalOptionId, value: checked[0]!.value }
        : null;
    }
    return control.evaluate((node: HTMLSelectElement) => {
      const selected = Array.from(node.selectedOptions);
      if (selected.length === 0 || (selected.length === 1 && selected[0]!.value === "")) {
        return null;
      }
      if (selected.length !== 1 || !selected[0]!.dataset.optionId) {
        throw new Error("Ashby selected identity ambiguous");
      }
      return { externalOptionId: selected[0]!.dataset.optionId!, value: selected[0]!.value };
    });
  }
  async selectExact(page: Page, b: SelectionBinding, q: ObservedQuestionRecord) {
    await this.preflight(page, b, q);
    const control = await this.control(page, b);
    if (b.disposition !== "ANSWER" || b.selectedValue === null) {
      throw new Error("Approved answer required");
    }
    if (await control.evaluate((n) => n instanceof HTMLSelectElement)) {
      await control.selectOption({ value: b.selectedValue });
    } else {
      const options = await this.radioOptions(control, b, q);
      const matches = options.filter(
        (o) => o.externalOptionId === b.selectedOptionId && o.value === b.selectedValue,
      );
      if (matches.length !== 1) {
        throw new Error("Radio answer ambiguous");
      }
      const target = control.locator("input[type=radio]").nth(options.indexOf(matches[0]!));
      await target.check();
    }
    await this.preflight(page, b, q);
    const after = await this.readSelection(page, b, q);
    if (after?.externalOptionId !== b.selectedOptionId || after.value !== b.selectedValue) {
      throw new Error("Selection readback mismatch");
    }
  }
}

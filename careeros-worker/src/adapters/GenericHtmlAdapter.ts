import type { Locator, Page } from "playwright";
import type { ApprovedFieldPlanItem, FieldPreparationResult, FormObservation,
  ResumeUploadDiagnostic } from "../domain.js";
import type { AtsAdapter, AtsCapabilities, FileControlState, SingleFilePayload } from "./AtsAdapter.js";

/**
 * Standards-based fallback for deterministic HTML controls. External identities
 * are interpreted at this edge as `id:<value>` or `name:<value>`; core never
 * guesses from labels, visual order, or frontend-framework internals.
 */
export class GenericHtmlAdapter implements AtsAdapter {
  readonly provider = "GENERIC_HTML";
  private approvedOrigin: string | null = null;
  readonly capabilities: AtsCapabilities = {
    observation: this,
    fieldPreparation: this,
    singleFileUpload: this,
  };

  canHandle(url: URL): boolean {
    if (url.protocol !== "https:" || url.username || url.password) return false;
    if (this.approvedOrigin === null) this.approvedOrigin = url.origin;
    return url.origin === this.approvedOrigin;
  }

  async openApplicationForm(page: Page): Promise<void> {
    if (await page.locator("form").count() !== 1)
      throw new Error("A unique standards-based application form was not found");
  }

  async inspectIdentity(page: Page) {
    const url = new URL(page.url()); url.hash = "";
    return { normalizedFormUrl: url.toString(), externalRequisitionId: null,
      externalFormKey: `generic:${url.origin}${url.pathname}` };
  }

  async collectObservation(page: Page): Promise<FormObservation> {
    return page.locator("form").evaluate(form => {
      const controls = Array.from(form.querySelectorAll<HTMLInputElement | HTMLTextAreaElement | HTMLSelectElement>(
        "input:not([type=hidden]):not([type=submit]),textarea,select"));
      const identity = (control: HTMLInputElement | HTMLTextAreaElement | HTMLSelectElement) =>
        control.id ? `id:${control.id}` : control.name ? `name:${control.name}` : null;
      const label = (control: HTMLInputElement | HTMLTextAreaElement | HTMLSelectElement) =>
        control.getAttribute("aria-label")?.trim() || (control.id
          ? form.querySelector<HTMLLabelElement>(`label[for="${CSS.escape(control.id)}"]`)?.textContent?.trim() : null);
      const questions: FormObservation["questions"] = [];
      const materialRequirements: FormObservation["materialRequirements"] = [];
      controls.forEach((control, displayOrder) => {
        const externalId = identity(control); if (!externalId) return;
        if (control instanceof HTMLInputElement && control.type === "file") {
          materialRequirements.push({ externalFieldId: externalId, materialType: "OTHER",
            label: label(control) ?? externalId, required: control.required,
            acceptTypes: control.accept || null, displayOrder, pageKey: "application" }); return;
        }
        const input = control instanceof HTMLInputElement ? control.type : "text";
        const answerType = control instanceof HTMLSelectElement ? (control.multiple ? "MULTI_SELECT" : "SINGLE_SELECT")
          : input === "checkbox" ? "BOOLEAN" : input === "radio" ? "SINGLE_SELECT"
            : input === "number" ? "NUMBER" : "TEXT";
        questions.push({ externalQuestionId: externalId, questionText: label(control) ?? externalId,
          answerType, required: control.required, pageKey: "application", displayOrder, options: [] });
      });
      return { questions, materialRequirements };
    });
  }

  async prepareFields(page: Page, fields: ApprovedFieldPlanItem[]): Promise<FieldPreparationResult[]> {
    const results: FieldPreparationResult[] = [];
    let blocked = false;
    for (const field of fields) {
      if (blocked) { results.push(fieldResult(field.id, "SKIPPED", "Not attempted after structural identity failure")); continue; }
      let locator = exactLocator(page, field.externalId); let count = await locator.count();
      if (count > 1 && field.answerType === "TEXT" && field.textValue !== null) {
        const radios = exactLocator(page, field.externalId, "radio", field.textValue);
        if (await radios.count() === 1) { locator = radios; count = 1; }
      }
      if (count !== 1) { results.push(fieldResult(field.id, "FAILED",
        count === 0 ? "Approved field identity was not found" : "Approved field identity was ambiguous")); blocked = true; continue; }
      try {
        if (await locator.evaluate(element => element instanceof HTMLSelectElement)) {
          await locator.selectOption(field.textValue ?? "");
        } else if (await locator.evaluate(element => element instanceof HTMLInputElement && element.type === "radio")) {
          await locator.check();
        } else if (field.answerType === "BOOLEAN") {
          if (field.booleanValue) await locator.check(); else await locator.uncheck();
        }
        else await locator.fill(field.answerType === "NUMBER" ? String(field.numberValue) : field.textValue ?? "");
        results.push(fieldResult(field.id, "PREPARED", null, new Date().toISOString()));
      } catch { results.push(fieldResult(field.id, "FAILED", "The approved field could not be prepared")); }
    }
    return results;
  }

  async inspectFileControl(page: Page, externalId: string): Promise<FileControlState> {
    const locator = exactLocator(page, externalId, "file"); const count = await locator.count();
    if (count === 0) return "MISSING"; if (count > 1) return "AMBIGUOUS";
    return await locator.evaluate((input: HTMLInputElement) => input.files?.length ? "EXISTING_FILE_PRESENT" : "EMPTY");
  }

  async prepareSingleFile(page: Page, externalId: string, payload: SingleFilePayload) {
    const locator = exactLocator(page, externalId, "file");
    try {
      await locator.setInputFiles(payload);
      return { result: { status: "INTERACTION_COMPLETED_PENDING_PROVIDER_VERIFICATION" as const,
        interactionAttempted: true, safeMessage: "File interaction completed; provider verification is unavailable" },
      diagnostic: indeterminateDiagnostic(await locator.count()) };
    } catch {
      return { result: { status: "FAILED_PROVIDER" as const, interactionAttempted: true,
        safeMessage: "The provider did not complete the authorized file interaction" },
      diagnostic: indeterminateDiagnostic(await locator.count()) };
    }
  }
}

function exactLocator(page: Page, externalId: string, type?: string, selectedValue?: string): Locator {
  const split = externalId.indexOf(":"); if (split <= 0) return page.locator(":not(*)");
  const kind = externalId.slice(0, split), value = externalId.slice(split + 1);
  if (!value || (kind !== "id" && kind !== "name")) return page.locator(":not(*)");
  const attribute = kind === "id" ? "id" : "name";
  const control = type ? `input[type="${type}"]` : ":is(input,textarea,select)";
  return page.locator(`${control}[${attribute}="${css(value)}"]${selectedValue === undefined ? "" : `[value="${css(selectedValue)}"]`}`);
}
function css(value: string): string { return value.replace(/\\/g, "\\\\").replace(/"/g, '\\"'); }
function fieldResult(planItemId: number, outcome: FieldPreparationResult["outcome"], safeMessage: string | null,
  preparedAt: string | null = null): FieldPreparationResult { return { planItemId, outcome, safeMessage, preparedAt }; }
function indeterminateDiagnostic(candidateCount: number): ResumeUploadDiagnostic {
  return { outcome: "PROVIDER_STATE_INDETERMINATE", network: [], widget: { candidateCount,
    enabled: candidateCount === 1, attachmentPresent: false, removeControlPresent: false,
    replaceControlPresent: false, statusRolePresent: false, progressPresent: false,
    errorState: false, successState: false, additionalActionPresent: false }, timedOut: false,
  observationDurationMs: 0, pendingRequestCount: 0 };
}

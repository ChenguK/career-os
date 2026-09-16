import type { Page } from "playwright";
import type { AtsAdapter, AtsCapabilities, CustomValidationObservationCapability } from "./AtsAdapter.js";
import { normalizeCustomObservation, ObservationContractError, type CustomValidationObservationContract,
  type ObservationFailureCode } from "../ObservationContract.js";

/** Site-owned Vue FieldRenderer metadata, never applicant answers or schema.form. */
export class CorporateToolsAdapter implements AtsAdapter, CustomValidationObservationCapability {
  readonly provider = "CORPORATE_TOOLS";
  readonly customValidationContractVersion = "corporate-tools-field-renderer-v1";
  readonly capabilities: AtsCapabilities = { observation: this, customValidationObservation: this };
  canHandle(url: URL): boolean {
    return url.protocol === "https:" && url.hostname === "www.corporatetools.com" && !url.username && !url.password &&
      url.pathname === "/jobs/apply/" && /^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/i.test(url.searchParams.get("id") ?? "");
  }
  private form(page: Page) { return page.locator('form:not([role="search"]):has([id^="jobs-app-field-"])'); }
  async openApplicationForm(page: Page): Promise<void> {
    try { await this.form(page).first().waitFor({ state: "visible", timeout: 15000 }); }
    catch { throw new ObservationContractError("APPLICATION_FORM_NOT_FOUND"); }
    if (await this.form(page).count() !== 1) throw new ObservationContractError("APPLICATION_FORM_AMBIGUOUS");
  }
  async inspectIdentity(page: Page) {
    const url = new URL(page.url());
    if (!this.canHandle(url)) throw new ObservationContractError("APPLICATION_FORM_NOT_FOUND");
    const id = url.searchParams.get("id")!;
    return { normalizedFormUrl: url.toString(), externalRequisitionId: id, externalFormKey: `corporate-tools:application:${id}` };
  }
  async collectObservation(page: Page) {
    await this.openApplicationForm(page);
    const identity = await this.inspectIdentity(page);
    const result = await this.form(page).evaluate((form, formExternalId) => {
      type Metadata = { required?: unknown; type?: unknown; id?: unknown; key?: unknown; name?: unknown;
        condition?: unknown; conditions?: unknown; visibleWhen?: unknown; requiredWhen?: unknown };
      type Component = { type?: { __name?: string }; props?: { item?: Metadata }; parent?: Component };
      const metadata = (element: Element): Metadata | undefined => {
        for (let node: Element | null = element; node && form.contains(node); node = node.parentElement) {
          let component = (node as Element & { __vueParentComponent?: Component }).__vueParentComponent;
          for (let depth = 0; component && depth < 12; depth++, component = component.parent)
            if (component.type?.__name === "FieldRenderer" && component.props?.item) return component.props.item;
        }
        return undefined;
      };
      const fields = Array.from(form.querySelectorAll<HTMLInputElement | HTMLSelectElement | HTMLTextAreaElement>(
        'input:not([type="hidden"]):not([type="submit"]):not([type="button"]),select,textarea'));
      const items = fields.map(metadata);
      const counts = {controlCount:fields.length,metadataCount:items.filter(Boolean).length,
        unknownRequirednessCount:items.filter(item => !item || typeof item.required !== "boolean" || item.condition || item.conditions || item.visibleWhen || item.requiredWhen).length};
      const fail = (failure: string) => ({ failure, counts });
      const controls = [];
      for (const field of fields) {
        if (!field.id || !field.id.startsWith("jobs-app-field-")) return fail("CUSTOM_FIELD_IDENTITY_MISSING");
        const item = metadata(field);
        if (!item) return fail("CUSTOM_VALIDATION_UNSUPPORTED");
        if (typeof item.required !== "boolean" || item.condition || item.conditions || item.visibleWhen || item.requiredWhen)
          return fail("CUSTOM_REQUIREDNESS_UNRESOLVED");
        // Existing project instance identities in this renderer are positional; never adopt them as stable identities.
        if (field.closest(".jobs-application-form__project")) return fail("CUSTOM_FIELD_IDENTITY_MISSING");
        const externalId = `id:${field.id}`;
        const text = field.labels?.[0]?.textContent?.trim();
        if (!text) return fail("CUSTOM_VALIDATION_UNSUPPORTED");
        const isInput = field instanceof HTMLInputElement;
        const type = field instanceof HTMLSelectElement ? (field.multiple ? "MULTI_SELECT" : "SINGLE_SELECT") :
          isInput && field.type === "file" ? "FILE" : isInput && field.type === "checkbox" ? "BOOLEAN" :
          isInput && field.type === "radio" ? "SINGLE_SELECT" : isInput && field.type === "number" ? "NUMBER" : "TEXT";
        const options = field instanceof HTMLSelectElement ? Array.from(field.options).filter(option => option.value !== "").map((option, displayOrder) => ({
          externalOptionId: option.id ? `id:${option.id}` : `${externalId}:value:${option.value}`,
          value: option.value, label: option.textContent?.trim() || option.value, displayOrder })) :
          isInput && (field.type === "checkbox" || field.type === "radio") ? [{ externalOptionId: externalId,
            value: field.value, label: text, displayOrder: 0 }] : [];
        let materialType: "RESUME" | "COVER_LETTER" | "OTHER" | undefined;
        if (type === "FILE") {
          if (item.type === "system_cover_letter" || field.id === "jobs-app-field-cover_letter") materialType = "COVER_LETTER";
          else if (item.type === "system_resume" || field.id === "jobs-app-field-resume") materialType = "RESUME";
          else materialType = "OTHER";
        }
        controls.push({ externalId, label: text, type, requiredness: item.required ? "REQUIRED" : "OPTIONAL", options,
          materialType, acceptTypes: isInput && field.type === "file" ? field.accept : undefined,
          multiple: isInput && field.type === "file" ? field.multiple : undefined });
      }
      const submits = form.querySelectorAll('button[type="submit"].jobs-application-form__submit');
      if (submits.length !== 1) return fail("APPLICATION_FORM_AMBIGUOUS");
      return { contract: { version: "corporate-tools-field-renderer-v1", formExternalId, controls, groups: [],
        challengePresent: form.querySelector('iframe[src*="recaptcha"],.g-recaptcha') !== null,
        finalizationIdentity: "corporate-tools:application-submit", validationErrorCount: form.querySelectorAll('[role="alert"]').length } };
    }, identity.externalFormKey);
    if ("failure" in result) throw new ObservationContractError(result.failure as ObservationFailureCode,result.counts);
    return normalizeCustomObservation(result.contract as CustomValidationObservationContract);
  }
}

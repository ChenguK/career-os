import type { Page } from "playwright";
import type { FormObservation } from "./domain.js";
import { revealApplicationDisclosures } from "./ProgressiveFormDiscovery.js";
import { ObservationContractError } from "./ObservationContract.js";
/** One shared read-only DOM snapshot. Interaction support and authority are evaluated later. */
export async function collectSharedFormObservation(
  page: Page,
  formSelector: string,
): Promise<FormObservation> {
  const form = page.locator(formSelector);
  await revealApplicationDisclosures(page, form);
  return form
    .evaluate((form) => {
      const controls = Array.from(
        form.querySelectorAll<HTMLInputElement | HTMLTextAreaElement | HTMLSelectElement>(
          "input:not([type=hidden]):not([type=submit]):not([type=button]),textarea,select,[role=combobox]:not(input):not(select)",
        ),
      );
      const required = (e: Element) =>
        e.hasAttribute("required") ||
        e.getAttribute("aria-required") === "true" ||
        !!e.closest('fieldset[aria-required="true"],[role=group][aria-required="true"]') ||
        [...((e as HTMLInputElement).labels ?? [])].some((l) =>
          /[*✱]\s*$/.test(l.textContent ?? ""),
        ) ||
        /[*✱]\s*$/.test(e.closest("fieldset")?.querySelector(":scope > legend")?.textContent ?? "");
      const identity = (control: HTMLInputElement | HTMLTextAreaElement | HTMLSelectElement) =>
        control.id ? `id:${control.id}` : control.name ? `name:${control.name}` : null;
      const label = (control: HTMLInputElement | HTMLTextAreaElement | HTMLSelectElement) => {
        const clean = (value: string) => value.replace(/[\s*✱]+$/u, "").trim();
        const referenced = control.getAttribute("aria-labelledby")?.trim().split(/\s+/);
        if (referenced?.length) {
          const nodes = referenced.map((id) => document.getElementById(id));
          if (nodes.every(Boolean)) {
            const value = clean(nodes.map((n) => n!.textContent ?? "").join(" "));
            if (value) {
              return value;
            }
          }
        }
        const aria = control.getAttribute("aria-label");
        if (aria?.trim()) {
          return clean(aria);
        }
        const labels = [...(control.labels ?? [])]
          .map((native) => {
            const copy = native.cloneNode(true) as HTMLElement;
            copy
              .querySelectorAll(
                "input,textarea,select,button,script,style,[role=listbox],[aria-live],.dropdown-container,.application-field",
              )
              .forEach((e) => e.remove());
            return clean(copy.textContent ?? "");
          })
          .filter(Boolean);
        const unique = [...new Set(labels)];
        if (unique.length === 1) {
          return unique[0];
        }
        // A sibling label in the same explicit question/control pair is structural association,
        // unlike a nearest-text search across unrelated questions.
        const pair = control.closest(".application-field")?.parentElement;
        const direct = pair?.querySelectorAll(":scope > .application-label");
        if (direct?.length === 1) {
          return clean(direct[0].textContent ?? "");
        }
        const group = control.closest(
          'fieldset,[role="group"],[data-question-id],.application-question',
        );
        const heading = group?.querySelector(
          ":scope > legend,:scope > .application-label,:scope > [data-question-label]",
        );
        const members = group?.querySelectorAll("input:not([type=hidden]),textarea,select");
        return heading && members?.length === 1 ? clean(heading.textContent ?? "") : null;
      };
      const questions: FormObservation["questions"] = [];
      const materialRequirements: FormObservation["materialRequirements"] = [];
      const seenGroups = new Set<string>();
      controls.forEach((control, displayOrder) => {
        const externalId = identity(control);
        if (!externalId) {
          if (control.getClientRects().length > 0) {
            throw new Error("CUSTOM_FIELD_IDENTITY_MISSING");
          }
          return;
        }
        if (control instanceof HTMLInputElement && control.type === "file") {
          const materialLabel = label(control) ?? externalId;
          const normalized = `${externalId} ${materialLabel}`;
          materialRequirements.push({
            externalFieldId: externalId,
            materialType: /(^|\b)resume(\b|$)/i.test(normalized)
              ? "RESUME"
              : /(^|\b)cover[\s_-]*letter(\b|$)/i.test(normalized)
                ? "COVER_LETTER"
                : "OTHER",
            label: materialLabel,
            required: required(control),
            acceptTypes: control.accept || null,
            displayOrder,
            pageKey: "application",
          });
          return;
        }
        const input = control instanceof HTMLInputElement ? control.type : "text";
        const isChoice = input === "radio" || input === "checkbox";
        const group = control.closest(
          'fieldset,[role="group"],[data-question-id],.application-question',
        );
        const choices =
          isChoice && control.name
            ? controls.filter(
                (c) =>
                  c instanceof HTMLInputElement &&
                  c.type === input &&
                  c.name === control.name &&
                  c.closest('fieldset,[role="group"],[data-question-id],.application-question') ===
                    group,
              )
            : [];
        const grouped = choices.length > 1;
        const groupId = grouped ? `name:${control.name}` : externalId;
        if (grouped && seenGroups.has(groupId)) {
          return;
        }
        if (grouped) {
          seenGroups.add(groupId);
        }
        const parentLabel = group
          ?.querySelector(
            ":scope > legend,:scope > .application-label,:scope > [data-question-label]",
          )
          ?.textContent?.replace(/[\s*✱]+$/u, "")
          .trim();
        const section = control.closest(".section,[data-section-id]");
        const sectionLabel =
          control.closest("fieldset")?.querySelector(":scope > legend")?.textContent?.trim() ||
          section?.querySelector(":scope > h3,:scope > h4,:scope > legend")?.textContent?.trim() ||
          null;
        const described =
          control
            .getAttribute("aria-describedby")
            ?.split(/\s+/)
            .map((id) => document.getElementById(id)?.textContent ?? "") ?? [];
        const explicit = group
          ? [
              ...group.querySelectorAll(
                ":scope > .application-question-description,:scope > .application-description,:scope > [data-question-instructions]",
              ),
            ]
              .filter((e) => e.getClientRects().length > 0)
              .map((e) => e.textContent ?? "")
          : [];
        const instructions =
          [sectionLabel, ...described, ...explicit]
            .filter(Boolean)
            .join(" ")
            .replace(/\s+/g, " ")
            .trim() || null;
        const ownLabel = grouped ? parentLabel : label(control);
        // Preserve exact section instructions when they supply the unit/meaning of a card field.
        const fullLabel =
          ownLabel && sectionLabel && /years|months|experience/i.test(sectionLabel)
            ? `${sectionLabel} — ${ownLabel}`
            : ownLabel;
        const field = control.closest(".application-field") ?? control.parentElement;
        const interactionKind =
          control.getAttribute("role") === "combobox" ||
          control.hasAttribute("list") ||
          control.hasAttribute("aria-autocomplete") ||
          !!field?.querySelector(
            '[role=listbox],.dropdown-results,input[type=hidden][name*="location" i]',
          )
            ? "AUTOCOMPLETE"
            : control instanceof HTMLSelectElement
              ? "NATIVE_SELECT"
              : grouped || input === "radio" || !!control.closest("fieldset.checkbox")
                ? "CUSTOM_SELECTION"
                : "PLAIN";
        const answerType =
          control.getAttribute("role") === "combobox"
            ? "SINGLE_SELECT"
            : control instanceof HTMLSelectElement
              ? control.multiple
                ? "MULTI_SELECT"
                : "SINGLE_SELECT"
              : input === "checkbox"
                ? grouped
                  ? "MULTI_SELECT"
                  : "BOOLEAN"
                : input === "radio"
                  ? "SINGLE_SELECT"
                  : input === "number"
                    ? "NUMBER"
                    : "TEXT";
        questions.push({
          externalQuestionId: groupId,
          questionText: fullLabel ?? externalId,
          answerType,
          required: grouped ? choices.some(required) : required(control),
          pageKey: "application",
          displayOrder,
          availability: control.disabled
            ? "DISABLED"
            : control.getClientRects().length === 0
              ? "HIDDEN"
              : "AVAILABLE",
          options: grouped
            ? choices.map((choice, order) => ({
                externalOptionId: choice.id
                  ? `id:${choice.id}`
                  : `${groupId}:value:${(choice as HTMLInputElement).value}`,
                value: (choice as HTMLInputElement).value,
                label: label(choice) ?? "Question text could not be identified.",
                displayOrder: order,
              }))
            : control instanceof HTMLSelectElement
              ? [...control.options]
                  .filter(
                    (option) =>
                      option.value &&
                      !option.disabled &&
                      !option.hidden &&
                      !(
                        option.parentElement instanceof HTMLOptGroupElement &&
                        option.parentElement.disabled
                      ),
                  )
                  .map((option, order) => ({
                    externalOptionId: option.id
                      ? `id:${option.id}`
                      : `${externalId}:value:${option.value}`,
                    value: option.value,
                    label: option.label,
                    displayOrder: order,
                  }))
              : control.getAttribute("role") === "combobox"
                ? [
                    ...document.querySelectorAll(
                      `[id="${CSS.escape(control.getAttribute("aria-controls") ?? "")}"] [role=option]`,
                    ),
                  ]
                    .filter((option) => !!option.id)
                    .map((option, order) => ({
                      externalOptionId: option.id
                        ? `id:${option.id}`
                        : `${externalId}:option:${order}`,
                      value: option.getAttribute("data-value") ?? option.textContent?.trim() ?? "",
                      label: option.textContent?.trim() ?? "",
                      displayOrder: order,
                    }))
                : [],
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
            ...((control instanceof HTMLInputElement || control instanceof HTMLTextAreaElement) &&
            control.maxLength >= 0
              ? { maxLength: control.maxLength }
              : {}),
            parentQuestionId:
              group?.id ||
              group?.getAttribute("data-question-id") ||
              (control.name?.startsWith("cards[")
                ? `name:${control.name.replace(/\[field[^\]]*\]$/, "")}`
                : null),
            conditionalControlId:
              control.getAttribute("data-depends-on") ||
              group?.getAttribute("data-depends-on") ||
              null,
            accessibleLabel: fullLabel ?? null,
            placeholder: control.getAttribute("placeholder"),
            instructions,
            interactionKind,
            inputName: control.name || null,
            inputId: control.id || null,
            inputType:
              control instanceof HTMLSelectElement
                ? "select"
                : control instanceof HTMLTextAreaElement
                  ? "textarea"
                  : control.type,
            autocomplete: control.getAttribute("autocomplete"),
            scopeLabel: sectionLabel,
          },
        });
      });
      return { questions, materialRequirements };
    })
    .catch((error) => {
      if (String(error).includes("CUSTOM_FIELD_IDENTITY_MISSING")) {
        throw new ObservationContractError("CUSTOM_FIELD_IDENTITY_MISSING");
      }
      throw error;
    });
}

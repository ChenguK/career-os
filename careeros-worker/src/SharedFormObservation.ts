import type { Page, Locator } from "playwright";
import type { FormObservation } from "./domain.js";
import { revealApplicationDisclosures } from "./ProgressiveFormDiscovery.js";
import { ObservationContractError, type FormInspectionEvidence } from "./ObservationContract.js";
/** Read-only option discovery. Selection is performed separately under execution authority. */
export async function openAccessibleOptions(control: Locator) {
  if (
    (await control.count()) !== 1 ||
    !(await control.isVisible()) ||
    !(await control.isEnabled()) ||
    (await control.getAttribute("role")) !== "combobox"
  ) {
    throw new Error("Combobox unavailable");
  }
  const safe = await control.evaluate(
    (e) =>
      (e instanceof HTMLInputElement && ["text", "search"].includes(e.type)) ||
      (e instanceof HTMLButtonElement && e.type === "button"),
  );
  if (!safe) {
    throw new Error("Unsupported combobox activation");
  }
  if ((await control.getAttribute("aria-expanded")) === "false") {
    await control.click({ timeout: 1500 });
    await control
      .page()
      .waitForFunction(
        (e) => e.getAttribute("aria-expanded") === "true",
        await control.elementHandle(),
        { timeout: 1500 },
      );
  }
  const id =
    (await control.getAttribute("aria-controls")) || (await control.getAttribute("aria-owns"));
  if (!id || !/^[A-Za-z0-9_.:-]{1,200}$/.test(id)) {
    throw new Error("No verified owned listbox");
  }
  const listbox = control.page().locator(`[role="listbox"][id="${id}"]`);
  if ((await listbox.count()) !== 1 || !(await listbox.isVisible())) {
    throw new Error("Owned listbox unavailable");
  }
  await listbox.locator('[role="option"]').first().waitFor({ state: "visible", timeout: 1500 });
  if ((await listbox.getAttribute("aria-multiselectable")) === "true") {
    throw new Error("Multiple selection is not supported by this path");
  }
  const options = await listbox.locator('[role="option"]').evaluateAll((nodes) =>
    nodes
      .filter((n) => n.getClientRects().length > 0 && n.getAttribute("aria-disabled") !== "true")
      .map((n, displayOrder) => ({
        externalOptionId: n.id ? `id:${n.id}` : "",
        value:
          n.getAttribute("data-value") ?? n.getAttribute("value") ?? n.textContent?.trim() ?? "",
        label: n.textContent?.trim() ?? "",
        displayOrder,
        selected: n.getAttribute("aria-selected") === "true",
        total: n.getAttribute("aria-setsize"),
      })),
  );
  if (
    !options.length ||
    options.length > 500 ||
    options.some(
      (o) =>
        !/^id:[A-Za-z0-9_.:-]{1,190}$/.test(o.externalOptionId) ||
        !o.label ||
        (o.total && Number(o.total) !== options.length),
    ) ||
    new Set(options.map((o) => o.externalOptionId)).size !== options.length ||
    new Set(options.map((o) => o.value)).size !== options.length
  ) {
    throw new Error("Incomplete or ambiguous options");
  }
  return { listbox, options };
}
export async function closeAccessibleOptions(control: Locator) {
  if ((await control.getAttribute("aria-expanded")) === "true") {
    await control.press("Escape");
  }
}

/** One shared read-only DOM snapshot. Interaction support and authority are evaluated later. */
export async function collectSharedFormObservation(
  page: Page,
  formSelector: string,
): Promise<FormObservation> {
  const form = page.locator(formSelector);
  await revealApplicationDisclosures(page, form);
  const captured: Record<
    string,
    { externalOptionId: string; value: string; label: string; displayOrder: number }[]
  > = {};
  const unresolved = new Set<string>();
  const combos = form.locator('[role="combobox"]:not(select)');
  for (let index = 0; index < Math.min(await combos.count(), 50); index++) {
    const combo = combos.nth(index);
    const id = await combo.getAttribute("id"),
      name = await combo.getAttribute("name");
    const key = id ? `id:${id}` : name ? `name:${name}` : null;
    if (!key || !(await combo.isVisible()) || !(await combo.isEnabled())) {
      continue;
    }
    try {
      const result = await openAccessibleOptions(combo);
      captured[key] = result.options.map((o) => ({
        externalOptionId: o.externalOptionId,
        value: o.value,
        label: o.label,
        displayOrder: o.displayOrder,
      }));
    } catch {
      unresolved.add(key);
    } finally {
      await closeAccessibleOptions(combo);
    }
  }
  const observed = await form.evaluate(
    (form, { captured, unresolved }) => {
      const controls = Array.from(
        form.querySelectorAll<HTMLInputElement | HTMLTextAreaElement | HTMLSelectElement>(
          "input:not([type=hidden]):not([type=submit]):not([type=button]),textarea,select,[role=combobox]:not(input):not(select)",
        ),
      );
      const proxyOwners = new Map<Element, Element>();
      const required = (e: Element) =>
        [...proxyOwners].some(([proxy, owner]) => owner === e && proxy.hasAttribute("required")) ||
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
      // Native validation shims are not additional questions. Require an explicit
      // accessibility relationship and one labelled, stably identified real control.
      for (const control of controls) {
        if (
          identity(control) ||
          control.getAttribute("aria-hidden") !== "true" ||
          control.tabIndex !== -1 ||
          getComputedStyle(control).opacity !== "0"
        ) {
          continue;
        }
        const widget = control.parentElement;
        if (
          !widget ||
          ["FORM", "FIELDSET"].includes(widget.tagName) ||
          widget.querySelectorAll("input:not([type=hidden]),textarea,select").length > 2
        ) {
          continue;
        }
        const peers = [
          ...(control.parentElement?.querySelectorAll<HTMLInputElement>("[role=combobox]") ?? []),
        ].filter(
          (peer) =>
            peer !== control &&
            identity(peer) &&
            label(peer) &&
            peer.getAttribute("aria-hidden") !== "true" &&
            peer.getClientRects().length > 0,
        );
        if (peers.length === 1) {
          proxyOwners.set(control, peers[0]);
        }
      }
      const issues: FormInspectionEvidence["issues"] = [];
      const safeAttribute = (value: string | null) =>
        value &&
        /^[a-zA-Z][\w:.[\]-]{0,119}$/.test(value) &&
        !/token|secret|password|session|credential/i.test(value)
          ? value
          : null;
      const describe = (
        control: HTMLInputElement | HTMLTextAreaElement | HTMLSelectElement,
        position: number,
        cause: FormInspectionEvidence["issues"][number]["cause"],
      ) => {
        const readable = label(control);
        issues.push({
          cause,
          tag: control.tagName.toLowerCase(),
          inputType:
            control instanceof HTMLInputElement ? control.type : control.tagName.toLowerCase(),
          role: safeAttribute(control.getAttribute("role")),
          label: readable?.slice(0, 300) ?? null,
          id: safeAttribute(control.id),
          name: safeAttribute(control.name),
          required: required(control),
          visible: control.getClientRects().length > 0,
          enabled: !control.disabled,
          position,
          upload: control instanceof HTMLInputElement && control.type === "file",
          options:
            control instanceof HTMLSelectElement
              ? [...control.options].slice(0, 50).map((o) => o.label.slice(0, 300))
              : [],
        });
      };
      const seenIds = new Set<string>();
      const questions: FormObservation["questions"] = [];
      const materialRequirements: FormObservation["materialRequirements"] = [];
      const seenGroups = new Map<string, Element | null>();
      controls.forEach((control, displayOrder) => {
        if (proxyOwners.has(control)) {
          return;
        }
        const externalId = identity(control);
        if (!externalId) {
          if (control.getClientRects().length > 0) {
            describe(control, displayOrder, "MISSING_IDENTITY");
          }
          return;
        }
        const choice =
          control instanceof HTMLInputElement && ["radio", "checkbox"].includes(control.type);
        if (!choice && seenIds.has(externalId)) {
          describe(control, displayOrder, "DUPLICATE_IDENTITY");
          for (let index = questions.length - 1; index >= 0; index--) {
            if (questions[index].externalQuestionId === externalId) {
              questions.splice(index, 1);
            }
          }
          for (let index = materialRequirements.length - 1; index >= 0; index--) {
            if (materialRequirements[index].externalFieldId === externalId) {
              materialRequirements.splice(index, 1);
            }
          }
          return;
        }
        if (!choice) {
          seenIds.add(externalId);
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
          if (seenGroups.get(groupId) !== group) {
            describe(control, displayOrder, "DUPLICATE_IDENTITY");
            for (let index = questions.length - 1; index >= 0; index--) {
              if (questions[index].externalQuestionId === groupId) {
                questions.splice(index, 1);
              }
            }
          }
          return;
        }
        if (grouped) {
          seenGroups.set(groupId, group);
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
        const interactionKind = captured[externalId]
          ? "ACCESSIBLE_COMBOBOX"
          : control.getAttribute("role") === "combobox" ||
              control.hasAttribute("list") ||
              control.hasAttribute("aria-autocomplete") ||
              (control instanceof HTMLInputElement &&
                ["text", "search"].includes(control.type) &&
                !!field &&
                !["FORM", "FIELDSET"].includes(field.tagName) &&
                field.querySelectorAll("input:not([type=hidden]),textarea,select").length <= 2 &&
                !!field.querySelector(
                  '[role=listbox],.dropdown-results,input[type=hidden][name*="location" i]',
                ))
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
        if (
          required(control) &&
          unresolved.includes(externalId) &&
          control.getAttribute("role") === "combobox"
        ) {
          describe(control, displayOrder, "OPTIONS_UNAVAILABLE");
        }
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
          options:
            captured[externalId] ??
            (grouped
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
                        value:
                          option.getAttribute("data-value") ?? option.textContent?.trim() ?? "",
                        label: option.textContent?.trim() ?? "",
                        displayOrder: order,
                      }))
                  : []),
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
      return { questions, materialRequirements, issues };
    },
    { captured, unresolved: [...unresolved] },
  );
  if (observed.issues.length) {
    const error = new ObservationContractError(
      observed.issues.some((i) => i.cause === "DUPLICATE_IDENTITY")
        ? "CUSTOM_FIELD_IDENTITY_AMBIGUOUS"
        : observed.issues.some((i) => i.cause === "OPTIONS_UNAVAILABLE")
          ? "CUSTOM_OPTION_IDENTITY_MISSING"
          : "CUSTOM_FIELD_IDENTITY_MISSING",
    );
    error.inspection = {
      complete: false,
      stage: "SHARED_CONTROLS",
      issues: observed.issues.slice(0, 200),
      controls: [
        ...observed.questions.map((q) => ({
          externalId: q.externalQuestionId,
          label: q.questionText.slice(0, 300),
          answerType: q.answerType,
          required: q.required,
          options: q.options.slice(0, 50).map((o) => o.label.slice(0, 300)),
        })),
        ...observed.materialRequirements.map((m) => ({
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
  return { questions: observed.questions, materialRequirements: observed.materialRequirements };
}

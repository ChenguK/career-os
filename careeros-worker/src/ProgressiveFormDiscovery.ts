import type { Locator, Page } from "playwright";
import {
  deriveCompositeInstanceIdentity,
  type CompositeInstanceIdentityAttestation,
} from "./RepeatableInstanceIdentity.js";

export interface DisclosureDiscoveryPolicy {
  /** Provider adapters may add semantically exact candidates; every candidate still passes the core safety checks. */
  additionalCandidateSelector?: string;
  excludedAccessibleNames?: readonly RegExp[];
  stabilize?: (page: Page) => Promise<void>;
}
export interface ProgressiveDiscoveryResult {
  inspected: number;
  opened: number;
  openedIds: string[];
}
export interface RepeatableGroupCandidate {
  externalGroupId: string;
  selector: string;
  required: boolean;
}
export type RepeatableGroupAutomationDisposition =
  "AUTOMATION_SAFE" | "HUMAN_PROVIDER_INPUT_REQUIRED";
export interface StructuralDiscoveryCandidate extends RepeatableGroupCandidate {
  createControlExternalId: string;
  instanceSelector: string;
  removeControlSelector?: string;
  minimumInstances: number | null;
  maximumInstances: number | null;
  attestation?: StructuralActionAttestation;
  compositeInstanceAttestation?: CompositeInstanceIdentityAttestation;
  automationDisposition?: RepeatableGroupAutomationDisposition;
  automationDispositionReason?: string;
}
export function classifyRepeatableGroupAutomation(
  candidate: StructuralDiscoveryCandidate,
): RepeatableGroupAutomationDisposition {
  return candidate.automationDisposition ?? "HUMAN_PROVIDER_INPUT_REQUIRED";
}
export interface StructuralActionAttestation {
  adapterIdentity: string;
  adapterVersion: string;
  authorizedFormExternalId: string;
  externalGroupId: string;
  semanticActionIdentity: string;
  candidateSelector: string;
  expectedTagName: "BUTTON";
  expectedType: "button";
  expectedClassTokens: readonly string[];
  expectedAccessibleName: string;
  correlatedSectionSelector: string;
  domSignature: string;
  expectedInstanceSelector: string;
}
export interface StructuralDiscoveryEvidence {
  externalGroupId: string;
  existingInstances: number;
  createdInstanceIdentity: string;
  childExternalIds: string[];
  reversible: boolean;
  revertedAndVerified: boolean;
  structuralMutationRetained: boolean;
}
export class StructuralDiscoveryError extends Error {
  constructor(
    code: string,
    readonly structuralMutationRetained: boolean,
    readonly evidence: Record<string, unknown>,
  ) {
    super(code);
  }
}
export interface StructuralDiscoveryAuthority {
  authorizedGroupIds: readonly string[];
  maximumStructuralInstantiations: number;
  answerMutationAuthorized: false;
  materialAccessAuthorized: false;
  captchaAuthorized: false;
  authenticationChangeAuthorized: false;
  submissionAuthorized: false;
}

const MAX_DISCLOSURES = 16;
const GENERIC_CANDIDATES =
  'button[aria-expanded],button[aria-controls],button[aria-haspopup][aria-controls],[role="button"][aria-expanded],[role="tab"][aria-controls],details>summary';
const DANGEROUS =
  /\b(submit|apply|save|delete|remove|cancel|sign[ -]?in|log[ -]?in|upload|attach|continue|next|previous|back|external)\b/i;

/**
 * Opens only controls whose native/ARIA contract proves a local collapsed disclosure.
 * It never uses button text as positive authority and never clicks ambiguous candidates.
 */
export async function revealApplicationDisclosures(
  page: Page,
  form: Locator,
  policy: DisclosureDiscoveryPolicy = {},
): Promise<ProgressiveDiscoveryResult> {
  const seen = new Set<string>(),
    openedIds: string[] = [];
  let inspected = 0;
  for (let pass = 0; pass < MAX_DISCLOSURES; pass++) {
    const selector = policy.additionalCandidateSelector
      ? `${GENERIC_CANDIDATES},${policy.additionalCandidateSelector}`
      : GENERIC_CANDIDATES;
    const candidates = form.locator(selector);
    let opened = false;
    for (let i = 0; i < (await candidates.count()); i++) {
      const candidate = candidates.nth(i);
      const evidence = await classify(candidate, form, policy);
      if (evidence.identity) {
        seen.add(evidence.identity);
      }
      inspected++;
      if (!evidence.safe || !evidence.identity || openedIds.includes(evidence.identity)) {
        continue;
      }
      await candidate.click();
      await policy.stabilize?.(page);
      await page.waitForTimeout(25);
      const expanded = await candidate.getAttribute("aria-expanded").catch(() => null);
      const target = form.locator(`#${css(evidence.targetId!)}`),
        details = evidence.identity.startsWith("details:");
      const targetVisible = !details && (await target.isVisible().catch(() => false));
      const detailsOpen =
        details &&
        (await target
          .getAttribute("open")
          .then((value) => value !== null)
          .catch(() => false));
      if (expanded !== "true" && !targetVisible && !detailsOpen) {
        throw new Error("SAFE_DISCLOSURE_DID_NOT_EXPAND");
      }
      openedIds.push(evidence.identity);
      opened = true;
      break;
    }
    if (!opened) {
      return { inspected, opened: openedIds.length, openedIds };
    }
  }
  throw new Error("SAFE_DISCLOSURE_LIMIT_EXCEEDED");
}

/**
 * Instantiates only provider-identified, structurally required repeatable groups.
 * Optional groups are observation-only; Core never creates an empty optional item.
 */
export async function revealRequiredRepeatableGroups(
  page: Page,
  form: Locator,
  candidates: readonly RepeatableGroupCandidate[],
  stabilize?: (page: Page) => Promise<void>,
): Promise<ProgressiveDiscoveryResult> {
  const openedIds: string[] = [];
  let inspected = 0;
  for (const candidate of candidates) {
    inspected++;
    if (!candidate.required) {
      continue;
    }
    if (!candidate.externalGroupId.trim() || !candidate.selector.trim()) {
      throw new Error("REPEATABLE_GROUP_IDENTITY_MISSING");
    }
    const control = form.locator(candidate.selector);
    if ((await control.count()) !== 1) {
      throw new Error("REPEATABLE_GROUP_CONTROL_AMBIGUOUS");
    }
    const before = await editableIdentities(form);
    const safe = await control.evaluate((element) => {
      const type =
        element instanceof HTMLButtonElement
          ? (element.getAttribute("type") ?? "submit").toLowerCase()
          : null;
      const name = (element.getAttribute("aria-label") || element.textContent || "").trim();
      return (
        element instanceof HTMLButtonElement &&
        type === "button" &&
        !!element.id &&
        !!name &&
        !/\b(submit|apply|save|delete|remove|cancel|upload|attach|continue|next|previous|back|external)\b/i.test(
          name,
        )
      );
    });
    if (!safe) {
      throw new Error("REPEATABLE_GROUP_CONTROL_UNSAFE");
    }
    await control.click();
    await stabilize?.(page);
    await page.waitForTimeout(25);
    const after = await editableIdentities(form),
      inserted = after.filter((id) => !before.includes(id));
    if (!inserted.length) {
      throw new Error("REPEATABLE_GROUP_FIELDS_NOT_INSERTED");
    }
    openedIds.push(candidate.externalGroupId);
  }
  return { inspected, opened: openedIds.length, openedIds };
}

async function classify(control: Locator, form: Locator, policy: DisclosureDiscoveryPolicy) {
  return control.evaluate(
    (element, args) => {
      const { formElement, excluded } = args as { formElement: Element; excluded: string[] };
      if (element instanceof HTMLElement && element.tagName === "SUMMARY") {
        const details = element.parentElement;
        if (!(details instanceof HTMLDetailsElement) || details.open) {
          return { identity: "", targetId: "", safe: false };
        }
        const identity =
          details.id && element.id ? `details:${details.id}->summary:${element.id}` : "";
        const name = (element.getAttribute("aria-label") || element.textContent || "").trim();
        return {
          identity,
          targetId: details.id,
          safe:
            !!identity && !!name && !excluded.some((source) => new RegExp(source, "i").test(name)),
        };
      }
      const id = element.id,
        controls = element.getAttribute("aria-controls")?.trim() ?? "";
      const expanded = element.getAttribute("aria-expanded");
      const role = element.getAttribute("role");
      const type =
        element instanceof HTMLButtonElement
          ? (element.getAttribute("type") ?? "submit").toLowerCase()
          : null;
      const name = (element.getAttribute("aria-label") || element.textContent || "").trim();
      const target = controls && !/\s/.test(controls) ? document.getElementById(controls) : null;
      const targetOwned =
        !!target &&
        (formElement.contains(target) || target.getAttribute("role") === "dialog") &&
        (!target.closest("form") || target.closest("form") === formElement);
      const popup = element.getAttribute("aria-haspopup");
      const interactive =
        (element instanceof HTMLButtonElement && type === "button") ||
        role === "button" ||
        role === "tab";
      const identity = id && controls ? `${element.tagName.toLowerCase()}:${id}->${controls}` : "";
      const excludedName = excluded.some((source) => new RegExp(source, "i").test(name));
      const dangerous =
        /\b(submit|apply|save|delete|remove|cancel|sign[ -]?in|log[ -]?in|upload|attach|continue|next|previous|back|external)\b/i.test(
          name,
        );
      const targetIsVisible =
        !!target &&
        !!(target.getClientRects().length && (target as HTMLElement).offsetParent !== null);
      const collapsed =
        expanded === "false" ||
        (popup === "dialog" && !!target && !target.matches(":popover-open") && !targetIsVisible);
      return {
        identity,
        targetId: controls,
        safe:
          !!identity &&
          interactive &&
          collapsed &&
          targetOwned &&
          !!name &&
          !dangerous &&
          !excludedName,
      };
    },
    {
      formElement: await form.elementHandle(),
      excluded: [DANGEROUS.source, ...(policy.excludedAccessibleNames ?? []).map((x) => x.source)],
    },
  );
}

function css(value: string) {
  return value.replace(/\\/g, "\\\\").replace(/"/g, '\\"');
}
async function editableIdentities(form: Locator) {
  return form
    .locator('input:not([type="hidden"]):not([type="submit"]):not([type="button"]),textarea,select')
    .evaluateAll((elements) =>
      elements.map((element) => element.id || element.getAttribute("name") || "").filter(Boolean),
    );
}

/** Executes a single, explicitly-authorized collection-structure probe. No values are read or written. */
export async function discoverRepeatableGroup(
  page: Page,
  form: Locator,
  candidate: StructuralDiscoveryCandidate,
  authority: StructuralDiscoveryAuthority,
  stabilize?: (page: Page) => Promise<void>,
): Promise<StructuralDiscoveryEvidence> {
  if (
    authority.answerMutationAuthorized ||
    authority.materialAccessAuthorized ||
    authority.captchaAuthorized ||
    authority.authenticationChangeAuthorized ||
    authority.submissionAuthorized
  ) {
    throw new Error("DISCOVERY_AUTHORITY_OVERBROAD");
  }
  if (
    authority.maximumStructuralInstantiations !== 1 ||
    !authority.authorizedGroupIds.includes(candidate.externalGroupId)
  ) {
    throw new Error("REPEATABLE_GROUP_NOT_AUTHORIZED");
  }
  if (
    !candidate.externalGroupId.trim() ||
    !candidate.createControlExternalId.trim() ||
    !candidate.instanceSelector.trim()
  ) {
    throw new Error("REPEATABLE_GROUP_IDENTITY_MISSING");
  }
  if (
    candidate.attestation &&
    (candidate.attestation.externalGroupId !== candidate.externalGroupId ||
      candidate.attestation.semanticActionIdentity !== candidate.createControlExternalId ||
      candidate.attestation.candidateSelector !== candidate.selector ||
      candidate.attestation.expectedInstanceSelector !== candidate.instanceSelector ||
      !candidate.attestation.adapterIdentity.trim() ||
      !candidate.attestation.adapterVersion.trim() ||
      !candidate.attestation.authorizedFormExternalId.trim())
  ) {
    throw new Error("REPEATABLE_GROUP_ATTESTATION_DISAGREEMENT");
  }
  const control = form.locator(candidate.selector);
  if ((await control.count()) !== 1) {
    throw new Error("REPEATABLE_GROUP_CONTROL_AMBIGUOUS");
  }
  const safe = await control.evaluate(
    (element, args) => {
      const { expected, attestation } = args;
      const button = element instanceof HTMLButtonElement ? element : null;
      const type = (button?.getAttribute("type") ?? "submit").toLowerCase();
      const name = (element.getAttribute("aria-label") || element.textContent || "").trim();
      const href = element.getAttribute("href");
      const dangerous =
        /\b(submit|apply|save|delete|remove|cancel|sign[ -]?in|log[ -]?in|upload|attach|captcha|continue|next|previous|back|external)\b/i.test(
          name,
        );
      if (!button || type !== "button" || !name || href || dangerous) {
        return false;
      }
      if (button.id === expected) {
        return true;
      }
      if (!attestation) {
        return false;
      }
      const section = element.closest(attestation.correlatedSectionSelector);
      const classes = Array.from(element.classList).sort();
      const signature = [
        element.tagName,
        type,
        classes.join("."),
        name,
        element.getAttribute("name") ?? "",
        element.getAttribute("formaction") ?? "",
        element.getAttribute("role") ?? "",
      ].join("|");
      return (
        !!section &&
        element.tagName === attestation.expectedTagName &&
        type === attestation.expectedType &&
        name === attestation.expectedAccessibleName &&
        JSON.stringify(classes) === JSON.stringify([...attestation.expectedClassTokens].sort()) &&
        signature === attestation.domSignature &&
        !element.hasAttribute("formaction")
      );
    },
    { expected: candidate.createControlExternalId, attestation: candidate.attestation ?? null },
  );
  if (!safe) {
    throw new Error("REPEATABLE_GROUP_CONTROL_UNSAFE");
  }
  const instances = form.locator(candidate.instanceSelector),
    beforeCount = await instances.count();
  const beforeFields = await editableIdentities(form);
  await control.click();
  await stabilize?.(page);
  await page.waitForTimeout(25);
  const afterCount = await instances.count();
  if (afterCount !== beforeCount + 1) {
    throw new StructuralDiscoveryError(
      "REPEATABLE_GROUP_ACTION_UNATTRIBUTABLE",
      afterCount > beforeCount,
      {
        externalGroupId: candidate.externalGroupId,
        beforeCount,
        afterCount,
        actionActivated: true,
      },
    );
  }
  const afterFields = await editableIdentities(form);
  const inserted = afterFields.filter((id) => !beforeFields.includes(id));
  const instanceChildren = await Promise.all(
    Array.from({ length: afterCount }, (_, index) => editableIdentities(instances.nth(index))),
  );
  const createdIndexes = instanceChildren
    .map((ids, index) => ({ ids, index }))
    .filter(
      ({ ids }) => ids.length === inserted.length && ids.every((id) => inserted.includes(id)),
    );
  if (createdIndexes.length !== 1) {
    throw new StructuralDiscoveryError("REPEATABLE_GROUP_ACTION_UNATTRIBUTABLE", true, {
      externalGroupId: candidate.externalGroupId,
      beforeCount,
      afterCount,
      actionActivated: true,
      insertedControlCount: inserted.length,
      attributedInstanceCount: createdIndexes.length,
    });
  }
  const createdIndex = createdIndexes[0]!.index,
    created = instances.nth(createdIndex),
    children = createdIndexes[0]!.ids;
  let instanceIdentity =
    (await created.getAttribute("data-instance-id")) || (await created.getAttribute("id")) || "";
  if (inserted.length !== children.length || inserted.some((id) => !children.includes(id))) {
    throw new StructuralDiscoveryError("REPEATABLE_GROUP_ACTION_UNATTRIBUTABLE", true, {
      externalGroupId: candidate.externalGroupId,
      beforeCount,
      afterCount,
      actionActivated: true,
      insertedControlCount: inserted.length,
      instanceControlCount: children.length,
    });
  }
  if (!children.length || children.some((id) => /^\d+$/.test(id) || /\[\d+\]/.test(id))) {
    throw new StructuralDiscoveryError("REPEATABLE_GROUP_CHILD_IDENTITY_UNSTABLE", true, {
      externalGroupId: candidate.externalGroupId,
      beforeCount,
      afterCount,
      actionActivated: true,
      childControlCount: children.length,
      stableChildIdentityCount: children.filter((id) => !/^\d+$/.test(id) && !/\[\d+\]/.test(id))
        .length,
    });
  }
  if (!instanceIdentity || /^\d+$/.test(instanceIdentity) || /\[\d+\]/.test(instanceIdentity)) {
    if (!candidate.compositeInstanceAttestation) {
      throw new StructuralDiscoveryError("REPEATABLE_GROUP_INSTANCE_IDENTITY_UNSTABLE", true, {
        externalGroupId: candidate.externalGroupId,
        beforeCount,
        afterCount,
        actionActivated: true,
        instanceIdentityPresent: !!instanceIdentity,
        stableChildIdentityCount: children.length,
      });
    }
    try {
      const existingIdentities = new Set<string>();
      for (let index = 0; index < afterCount; index++) {
        if (index !== createdIndex) {
          const instance = instances.nth(index),
            intrinsic =
              (await instance.getAttribute("data-instance-id")) ||
              (await instance.getAttribute("id")) ||
              "";
          existingIdentities.add(
            intrinsic && !/^\d+$/.test(intrinsic) && !/\[\d+\]/.test(intrinsic)
              ? intrinsic
              : deriveCompositeInstanceIdentity(
                  candidate.compositeInstanceAttestation,
                  instanceChildren[index]!,
                  existingIdentities,
                ).instanceIdentity,
          );
        }
      }
      instanceIdentity = deriveCompositeInstanceIdentity(
        candidate.compositeInstanceAttestation,
        children,
        existingIdentities,
      ).instanceIdentity;
    } catch (error) {
      throw new StructuralDiscoveryError(
        error instanceof Error ? error.message : "COMPOSITE_INSTANCE_IDENTITY_INVALID",
        true,
        {
          externalGroupId: candidate.externalGroupId,
          beforeCount,
          afterCount,
          actionActivated: true,
          instanceIdentityPresent: !!instanceIdentity,
          stableChildIdentityCount: children.length,
        },
      );
    }
  }
  let reverted = false;
  if (candidate.removeControlSelector) {
    const remove = created.locator(candidate.removeControlSelector);
    if ((await remove.count()) !== 1) {
      throw new Error("REPEATABLE_GROUP_REVERSAL_AMBIGUOUS");
    }
    const removeSafe = await remove.evaluate(
      (element) =>
        element instanceof HTMLButtonElement &&
        (element.getAttribute("type") ?? "submit").toLowerCase() === "button" &&
        !!element.id,
    );
    if (!removeSafe) {
      throw new Error("REPEATABLE_GROUP_REVERSAL_UNSAFE");
    }
    await remove.click();
    await stabilize?.(page);
    await page.waitForTimeout(25);
    reverted =
      (await instances.count()) === beforeCount &&
      (await editableIdentities(form)).every((id) => beforeFields.includes(id));
    if (!reverted) {
      throw new Error("REPEATABLE_GROUP_REVERSAL_NOT_VERIFIED");
    }
  }
  return {
    externalGroupId: candidate.externalGroupId,
    existingInstances: beforeCount,
    createdInstanceIdentity: instanceIdentity,
    childExternalIds: children,
    reversible: !!candidate.removeControlSelector,
    revertedAndVerified: reverted,
    structuralMutationRetained: !reverted,
  };
}

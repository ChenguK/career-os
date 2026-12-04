import type { Page } from "playwright";

import { buildAshbyExactIdentitySelector } from "../adapters/AshbyExactIdentitySelector.js";

const LEGACY_APPLICATION_ROOT =
  '[data-testid="application-form"], form[data-ashby-application-form], form';
const PRODUCTION_APPLICATION_ROOT = 'div#form[role="tabpanel"] .ashby-application-form-container';

export const ASHBY_IDENTITY_DIAGNOSTIC_DEFAULTS = Object.freeze({
  durationMs: 2_000,
  maxMutationRecords: 100,
  maxAmbiguityEventsPerIdentity: 3,
});

export type AshbyRootKind = "LEGACY" | "PRODUCTION";
export type IdentityAttribute = "id" | "name" | "data-field-id" | "data-question-id";

export interface SanitizedCandidateStructure {
  tagName: string;
  controlType: string | null;
  matchedIdentityAttributes: IdentityAttribute[];
  connected: boolean;
  insideApplicationRoot: boolean;
  disabled: boolean | null;
  readonly: boolean | null;
  hidden: boolean;
  ariaHidden: boolean;
  supportedEditableControl: boolean;
  ancestry: "DIRECT_CONTROL" | "DATA_FIELD_CONTAINER" | "DATA_QUESTION_CONTAINER";
}

export interface SanitizedMutationEvidence {
  sequence: number;
  type: "CHILD_ADDED" | "CHILD_REMOVED" | "IDENTITY_ATTRIBUTE_CHANGED";
  affectedTagName: string;
  attributeName: string | null;
  previousApprovedIdentity: boolean | null;
  currentApprovedIdentity: boolean | null;
  resultingCounts: Array<{ externalId: string; count: number }>;
}

export interface AshbyIdentityAmbiguityEvent {
  provider: "ASHBY";
  sequence: number;
  elapsedMs: number;
  rootKind: AshbyRootKind;
  externalId: string;
  rawExactMatchCount: number;
  reasonCode: "ASHBY_EXTERNAL_ID_AMBIGUOUS";
  candidates: SanitizedCandidateStructure[];
}

export interface AshbyIdentityDiagnosticReport {
  provider: "ASHBY";
  rootKind: AshbyRootKind;
  durationMs: number;
  monitoredExternalIds: string[];
  countTransitions: Array<{ externalId: string; counts: number[] }>;
  ambiguityEvents: AshbyIdentityAmbiguityEvent[];
  mutations: SanitizedMutationEvidence[];
  truncated: boolean;
  observerDisconnected: boolean;
  pendingRecordsHandled: boolean;
}

export interface AshbyIdentityDiagnosticOptions {
  durationMs?: number;
  maxMutationRecords?: number;
  maxAmbiguityEventsPerIdentity?: number;
}

// Deliberately uses a bounded in-page observer rather than Playwright tracing.
// Trace snapshots, screenshots, network data, and console capture remain a
// deferred privacy escalation if this sanitized evidence ever proves insufficient.
export async function observeAshbyIdentityAmbiguity(
  page: Page,
  externalIds: string[],
  options: AshbyIdentityDiagnosticOptions = {},
): Promise<AshbyIdentityDiagnosticReport> {
  const ids = [...new Set(externalIds.map((id) => id.trim()).filter(Boolean))];
  if (ids.length === 0 || ids.length > 20) {
    throw new Error("Diagnostic identities must be bounded");
  }
  const durationMs = bounded(
    options.durationMs,
    0,
    10_000,
    ASHBY_IDENTITY_DIAGNOSTIC_DEFAULTS.durationMs,
  );
  const maxMutationRecords = bounded(
    options.maxMutationRecords,
    1,
    500,
    ASHBY_IDENTITY_DIAGNOSTIC_DEFAULTS.maxMutationRecords,
  );
  const maxAmbiguityEventsPerIdentity = bounded(
    options.maxAmbiguityEventsPerIdentity,
    1,
    10,
    ASHBY_IDENTITY_DIAGNOSTIC_DEFAULTS.maxAmbiguityEventsPerIdentity,
  );
  const selectorById = Object.fromEntries(
    ids.map((id) => [id, buildAshbyExactIdentitySelector(id)]),
  );

  return page.evaluate(
    async ({
      ids,
      selectorById,
      durationMs,
      maxMutationRecords,
      maxAmbiguityEventsPerIdentity,
      legacyRootSelector,
      productionRootSelector,
    }) => {
      const productionRoot = document.querySelector<HTMLElement>(productionRootSelector);
      const validProductionRoot =
        productionRoot?.querySelector("#_systemfield_name") &&
        productionRoot.querySelector("#_systemfield_email")
          ? productionRoot
          : null;
      const legacyRoot = document.querySelector<HTMLElement>(legacyRootSelector);
      const root = legacyRoot ?? validProductionRoot;
      const rootKind: AshbyRootKind | null = legacyRoot
        ? "LEGACY"
        : validProductionRoot
          ? "PRODUCTION"
          : null;
      if (!root || !rootKind) {
        throw new Error("ASHBY_APPLICATION_ROOT_NOT_FOUND");
      }

      const started = performance.now();
      let sequence = 0;
      let truncated = false;
      const countTransitions = new Map(ids.map((id) => [id, [] as number[]]));
      const ambiguityEvents: AshbyIdentityAmbiguityEvent[] = [];
      const mutations: SanitizedMutationEvidence[] = [];
      const eventCounts = new Map(ids.map((id) => [id, 0]));

      const candidates = (externalId: string): Element[] =>
        Array.from(document.querySelectorAll(selectorById[externalId]!));
      const structure = (node: Element, externalId: string): SanitizedCandidateStructure => {
        const input = node instanceof HTMLInputElement ? node : null;
        const control =
          input || node instanceof HTMLTextAreaElement || node instanceof HTMLSelectElement;
        const disabled = control && "disabled" in node ? Boolean(node.disabled) : null;
        const readonly = control && "readOnly" in node ? Boolean(node.readOnly) : null;
        const direct: IdentityAttribute[] = [];
        if (node.id === externalId) {
          direct.push("id");
        }
        if (node.getAttribute("name") === externalId) {
          direct.push("name");
        }
        const fieldContainer = node.closest(`[data-field-id="${CSS.escape(externalId)}"]`);
        const questionContainer = node.closest(`[data-question-id="${CSS.escape(externalId)}"]`);
        if (fieldContainer) {
          direct.push("data-field-id");
        }
        if (questionContainer) {
          direct.push("data-question-id");
        }
        const unsupportedInput = input && ["hidden", "file", "submit"].includes(input.type);
        return {
          tagName: node.tagName.toLowerCase(),
          controlType: input?.type ?? null,
          matchedIdentityAttributes: direct,
          connected: node.isConnected,
          insideApplicationRoot: root.contains(node),
          disabled,
          readonly,
          hidden:
            Boolean((node as HTMLElement).hidden) || Boolean(node.closest("[hidden], template")),
          ariaHidden:
            node.getAttribute("aria-hidden") === "true" ||
            Boolean(node.closest('[aria-hidden="true"]')),
          supportedEditableControl: Boolean(control && !unsupportedInput && !disabled && !readonly),
          ancestry: fieldContainer
            ? "DATA_FIELD_CONTAINER"
            : questionContainer
              ? "DATA_QUESTION_CONTAINER"
              : "DIRECT_CONTROL",
        };
      };
      const sample = () => {
        for (const externalId of ids) {
          const matches = candidates(externalId);
          const transitions = countTransitions.get(externalId)!;
          if (transitions.at(-1) !== matches.length) {
            transitions.push(matches.length);
          }
          if (matches.length > 1) {
            const captured = eventCounts.get(externalId)!;
            if (captured < maxAmbiguityEventsPerIdentity) {
              ambiguityEvents.push({
                provider: "ASHBY",
                sequence: ++sequence,
                elapsedMs: Math.round(performance.now() - started),
                rootKind,
                externalId,
                rawExactMatchCount: matches.length,
                reasonCode: "ASHBY_EXTERNAL_ID_AMBIGUOUS",
                candidates: matches.map((node) => structure(node, externalId)),
              });
              eventCounts.set(externalId, captured + 1);
            } else {
              truncated = true;
            }
          }
        }
      };
      const approvedIdentity = (value: string | null) => value !== null && ids.includes(value);
      const recordMutation = (record: MutationRecord) => {
        if (mutations.length >= maxMutationRecords) {
          truncated = true;
          return;
        }
        const resultingCounts = ids.map((externalId) => ({
          externalId,
          count: candidates(externalId).length,
        }));
        if (record.type === "attributes") {
          const target = record.target as Element;
          mutations.push({
            sequence: ++sequence,
            type: "IDENTITY_ATTRIBUTE_CHANGED",
            affectedTagName: target.tagName.toLowerCase(),
            attributeName: record.attributeName,
            previousApprovedIdentity: approvedIdentity(record.oldValue),
            currentApprovedIdentity: approvedIdentity(
              record.attributeName ? target.getAttribute(record.attributeName) : null,
            ),
            resultingCounts,
          });
        } else {
          const added = record.addedNodes.length > 0;
          const affected = added ? record.addedNodes[0] : record.removedNodes[0];
          mutations.push({
            sequence: ++sequence,
            type: added ? "CHILD_ADDED" : "CHILD_REMOVED",
            affectedTagName:
              affected instanceof Element ? affected.tagName.toLowerCase() : "non-element",
            attributeName: null,
            previousApprovedIdentity: null,
            currentApprovedIdentity: null,
            resultingCounts,
          });
        }
      };
      const observer = new MutationObserver((records) => {
        for (const record of records) {
          recordMutation(record);
        }
        sample();
      });
      observer.observe(root, {
        childList: true,
        subtree: true,
        attributes: true,
        attributeOldValue: true,
        attributeFilter: [
          "id",
          "name",
          "data-field-id",
          "data-question-id",
          "type",
          "disabled",
          "readonly",
          "hidden",
          "aria-hidden",
        ],
      });
      try {
        sample();
        await new Promise<void>((resolve) =>
          requestAnimationFrame(() => requestAnimationFrame(() => resolve())),
        );
        sample();
        if (durationMs > 0) {
          await new Promise((resolve) => setTimeout(resolve, durationMs));
        }
        const pending = observer.takeRecords();
        for (const record of pending) {
          recordMutation(record);
        }
        sample();
      } finally {
        observer.disconnect();
      }
      return {
        provider: "ASHBY",
        rootKind,
        durationMs,
        monitoredExternalIds: ids,
        countTransitions: ids.map((externalId) => ({
          externalId,
          counts: countTransitions.get(externalId)!,
        })),
        ambiguityEvents,
        mutations,
        truncated,
        observerDisconnected: true,
        pendingRecordsHandled: true,
      } satisfies AshbyIdentityDiagnosticReport;
    },
    {
      ids,
      selectorById,
      durationMs,
      maxMutationRecords,
      maxAmbiguityEventsPerIdentity,
      legacyRootSelector: LEGACY_APPLICATION_ROOT,
      productionRootSelector: PRODUCTION_APPLICATION_ROOT,
    },
  );
}

function bounded(
  value: number | undefined,
  minimum: number,
  maximum: number,
  fallback: number,
): number {
  const candidate = value ?? fallback;
  if (!Number.isInteger(candidate) || candidate < minimum || candidate > maximum) {
    throw new Error("Diagnostic bound is invalid");
  }
  return candidate;
}

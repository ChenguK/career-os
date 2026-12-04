import { createHash } from "node:crypto";
import type { Page } from "playwright";
import type {
  AtsAdapter,
  RestorationProgress,
  FieldPreparationCapability,
} from "./adapters/AtsAdapter.js";
import type {
  ApprovedFieldPlanItem,
  FieldPreparationResult,
  ObservedQuestionRecord,
} from "./domain.js";
import { classifiedQuestionIdentity, type QuestionContext } from "./QuestionContext.js";

export interface SelectionBinding {
  schemaVersion: "GUARDED_SELECTION_V1";
  canonicalId: string;
  context: QuestionContext;
  questionFingerprint: string;
  formFingerprint: string;
  answerVersion: string;
  contractVersion: string;
  disposition: "ANSWER" | "SKIP";
  required: boolean;
  inputType: "SINGLE_SELECT";
  optionSetHash: string;
  selectedOptionId: string | null;
  selectedValue: string | null;
  availability: "AVAILABLE" | "HIDDEN" | "INACTIVE";
  conditionalState: "NONE" | "UNSUPPORTED" | "UNKNOWN";
}
export interface FieldExecutionAuthority {
  applicationExecutionId: string;
  approvalId: number;
  approvalVersion: number;
  formFingerprint: string;
  answerVersions: ReadonlyMap<string, string>;
  expiresAt: string;
  explicitlyAuthorized: boolean;
  historicalBlocker: boolean;
  /** Must revalidate authoritative scope and record checkpoints durably before mutation. */
  requireCurrent: () => Promise<void>;
  progress: (event: RestorationProgress) => Promise<void>;
}
export interface GuardedSelectionCapability {
  readonly contractVersion: string;
  readonly verification: "VERIFIED" | "UNVERIFIED";
  readonly supportedTypes: readonly string[];
  readonly explicitOptionalSkipSupported: boolean;
  preflight(page: Page, binding: SelectionBinding, question: ObservedQuestionRecord): Promise<void>;
  readSelection(
    page: Page,
    binding: SelectionBinding,
    question: ObservedQuestionRecord,
  ): Promise<{ externalOptionId: string; value: string } | null>;
  selectExact(
    page: Page,
    binding: SelectionBinding,
    question: ObservedQuestionRecord,
  ): Promise<void>;
}
export function optionSetHash(
  options: readonly { externalOptionId: string; value: string; label: string }[],
): string {
  return createHash("sha256")
    .update(
      JSON.stringify(
        options
          .map((o) => [o.externalOptionId, o.value, o.label])
          .sort((a, b) => (a[0]! < b[0]! ? -1 : a[0]! > b[0]! ? 1 : 0)),
      ),
    )
    .digest("hex");
}
function fail(code: string): never {
  throw new Error(`Guarded selection stopped: ${code}`);
}
export function validateSelectionBinding(
  binding: SelectionBinding,
  question: ObservedQuestionRecord,
  authority: FieldExecutionAuthority,
  cap: GuardedSelectionCapability,
) {
  if (
    !authority.explicitlyAuthorized ||
    !authority.applicationExecutionId ||
    authority.approvalId <= 0 ||
    authority.approvalVersion <= 0 ||
    authority.historicalBlocker ||
    Date.parse(authority.expiresAt) <= Date.now() ||
    !Number.isFinite(Date.parse(authority.expiresAt))
  ) {
    fail("AUTHORITY_UNAVAILABLE");
  }
  if (
    cap.verification !== "VERIFIED" ||
    cap.contractVersion !== binding.contractVersion ||
    !cap.supportedTypes.includes(binding.inputType)
  ) {
    fail("CAPABILITY_UNVERIFIED");
  }
  if (
    binding.availability !== "AVAILABLE" ||
    binding.conditionalState !== "NONE" ||
    binding.schemaVersion !== "GUARDED_SELECTION_V1" ||
    binding.inputType !== "SINGLE_SELECT" ||
    !question.active ||
    (question.availability && question.availability !== "AVAILABLE")
  ) {
    fail("CONTROL_UNAVAILABLE");
  }
  if (
    binding.formFingerprint !== authority.formFingerprint ||
    binding.questionFingerprint !== question.fingerprint ||
    !binding.answerVersion ||
    binding.answerVersion !== authority.answerVersions.get(binding.canonicalId)
  ) {
    fail("STALE_APPROVAL");
  }
  if (
    !question.context ||
    classifiedQuestionIdentity(binding.context) !== binding.canonicalId ||
    question.externalQuestionId !== binding.canonicalId ||
    JSON.stringify(binding.context) !== JSON.stringify(question.context) ||
    binding.required !== question.required ||
    question.answerType !== binding.inputType
  ) {
    fail("IDENTITY_CHANGED");
  }
  if (
    new Set(question.options.map((o) => o.externalOptionId)).size !== question.options.length ||
    new Set(question.options.map((o) => o.value)).size !== question.options.length ||
    optionSetHash(question.options) !== binding.optionSetHash
  ) {
    fail("OPTIONS_CHANGED");
  }
  if (binding.disposition === "SKIP") {
    if (
      binding.required ||
      !cap.explicitOptionalSkipSupported ||
      binding.selectedOptionId !== null ||
      binding.selectedValue !== null
    ) {
      fail("SKIP_UNSUPPORTED");
    }
  } else if (
    binding.disposition !== "ANSWER" ||
    question.options.filter(
      (o) => o.externalOptionId === binding.selectedOptionId && o.value === binding.selectedValue,
    ).length !== 1
  ) {
    fail("OPTION_MISSING");
  }
}
/** One coordinated field plan, no retry loop. Bounded progress never contains answer values. */
export async function executeApprovedFields(
  page: Page,
  adapter: AtsAdapter,
  fields: readonly ApprovedFieldPlanItem[],
  questions: readonly ObservedQuestionRecord[],
  authority?: FieldExecutionAuthority,
  resolvedFields?: FieldPreparationCapability,
): Promise<FieldPreparationResult[]> {
  if (!fields.some((f) => f.selectionBinding || f.externalId.startsWith("survey:"))) {
    const cap = resolvedFields ?? adapter.capabilities?.fieldPreparation ?? adapter;
    if (!cap.prepareFields) {
      fail("FIELD_CAPABILITY_UNAVAILABLE");
    }
    return cap.prepareFields(page, [...fields]);
  }
  const bound = fields.filter((f) => f.selectionBinding || f.externalId.startsWith("survey:"));
  if (new Set(fields.map((f) => f.externalId)).size !== fields.length) {
    fail("DUPLICATE_FIELD");
  }
  const cap = adapter.capabilities?.guardedSelections;
  const matches = (field: ApprovedFieldPlanItem) => {
    const q = questions.filter((q) => q.externalQuestionId === field.externalId);
    if (q.length !== 1) {
      fail("QUESTION_AMBIGUOUS");
    }
    return q[0]!;
  };
  for (const field of bound) {
    if (!field.selectionBinding || !authority || !cap) {
      fail("CAPABILITY_UNAVAILABLE");
    }
    if (field.selectionBinding.context.provider !== adapter.provider) {
      fail("PROVIDER_MISMATCH");
    }
    let value: unknown;
    try {
      value = JSON.parse(field.textValue ?? "");
    } catch {
      fail("UNAPPROVED_VALUE");
    }
    const expected = field.selectionBinding;
    const selected = value as { externalOptionId?: unknown; value?: unknown } | null;
    if (
      field.source !== "PREPARATION_APPROVAL" ||
      field.sourceRecordId !== authority.approvalId ||
      field.answerType !== expected.inputType ||
      (expected.disposition === "SKIP"
        ? selected !== null
        : selected?.externalOptionId !== expected.selectedOptionId ||
          selected?.value !== expected.selectedValue)
    ) {
      fail("UNAPPROVED_VALUE");
    }
    validateSelectionBinding(field.selectionBinding, matches(field), authority, cap);
    await authority.requireCurrent();
    await cap.preflight(page, field.selectionBinding, matches(field));
  }
  const results: FieldPreparationResult[] = [];
  for (const field of fields) {
    if (!field.selectionBinding) {
      const fieldCap = resolvedFields ?? adapter.capabilities?.fieldPreparation ?? adapter;
      if (!fieldCap.prepareFields) {
        fail("FIELD_CAPABILITY_UNAVAILABLE");
      }
      const values = await fieldCap.prepareFields(page, [field]);
      if (values.length !== 1 || values[0]?.outcome !== "PREPARED") {
        throw new Error("Approved field execution stopped");
      }
      results.push(...values);
      continue;
    }
    const binding = field.selectionBinding,
      question = matches(field),
      a = authority!,
      c = cap!;
    const event = (
      phase: RestorationProgress["phase"],
      state: RestorationProgress["state"],
      interactionBegan: boolean,
      failureCategory: string | null = null,
    ): RestorationProgress => ({
      externalId: field.externalId,
      controlType: binding.inputType,
      externalOptionId: binding.selectedOptionId,
      phase,
      state,
      operation:
        binding.disposition === "SKIP" ? "VERIFY_APPROVED_SKIP" : "RESTORE_APPROVED_SELECTION",
      failureCategory,
      safeMessage: failureCategory ? "Approved selection could not be verified" : null,
      interactionBegan,
      controlChanged: interactionBegan,
    });
    let began = false;
    try {
      validateSelectionBinding(binding, question, a, c);
      await a.requireCurrent();
      await c.preflight(page, binding, question);
      await a.progress(event("LOCATING", "NOT_ATTEMPTED", false));
      const before = await c.readSelection(page, binding, question);
      if (binding.disposition === "SKIP") {
        if (before !== null) {
          fail("SKIP_HAS_PROVIDER_VALUE");
        }
      } else if (
        before?.externalOptionId !== binding.selectedOptionId ||
        before.value !== binding.selectedValue
      ) {
        await a.requireCurrent();
        await a.progress(event("INTERACTING", "INTERACTION_STARTED", true));
        began = true;
        await c.selectExact(page, binding, question);
      }
      await a.requireCurrent();
      await c.preflight(page, binding, question);
      const after = await c.readSelection(page, binding, question);
      if (
        binding.disposition === "SKIP"
          ? after !== null
          : after?.externalOptionId !== binding.selectedOptionId ||
            after.value !== binding.selectedValue
      ) {
        fail("READBACK_MISMATCH");
      }
      await a.progress(event("READBACK", "VERIFIED", began));
      results.push({
        planItemId: field.id,
        outcome: "PREPARED",
        safeMessage: null,
        preparedAt: new Date().toISOString(),
      });
    } catch {
      await a.progress(
        event(
          "READBACK",
          "FAILED",
          began,
          began ? "SELECTION_OUTCOME_UNCERTAIN" : "SELECTION_PRECONDITION_FAILED",
        ),
      );
      throw new Error(
        began
          ? "Approved selection outcome is uncertain; do not replay"
          : "Approved selection precondition failed",
      );
    }
  }
  return results;
}

import type { DiscoveryEvidence } from "./AdaptivePageDiscovery.js";
import type { ApplicationNavigationEvidence, BootstrapEvidence } from "./adapters/AtsAdapter.js";
import type { FormReadinessEvidence, InspectionRequestEvidence } from "./adapters/AtsAdapter.js";
import type { AshbyFailureCode } from "./adapters/AshbyAdapter.js";
import { createHash } from "node:crypto";
import type { FormObservation, ObservedQuestionRecord } from "./domain.js";

export const mismatchCategories = [
  "REQUIRED_QUESTION_MISSING",
  "QUESTION_IDENTITY_CHANGED",
  "CONTROL_TYPE_CHANGED",
  "QUESTION_MEANING_CHANGED",
  "ANSWER_CHOICE_UNAVAILABLE",
  "REQUIREDNESS_CHANGED",
  "SURVEY_REVIEW_REQUIRED",
  "NEW_REQUIRED_QUESTION",
  "REQUIRED_ATTESTATION_ADDED",
  "OPTIONAL_QUESTION_MISSING",
  "OPTIONAL_QUESTION_ADDED",
  "DOCUMENT_CONTROL_MISSING",
  "DOCUMENT_FORMAT_UNSUPPORTED",
  "FORM_DESTINATION_CHANGED",
  "PROVIDER_CHALLENGE_REQUIRED",
  "SESSION_EXPIRED",
  "PROVIDER_FORM_UNAVAILABLE",
  "INSPECTION_TIMEOUT",
  "SUBMISSION_CAPABILITY_UNAVAILABLE",
  "UNKNOWN_FORM_INCOMPATIBILITY",
  "REQUIREDNESS_UNDETERMINED",
  "MISSING_APPROVED_REQUIRED_ANSWER",
  "QUESTION_NOT_OBSERVABLE",
  "INSPECTION_REQUEST_BLOCKED",
  "INSPECTION_HYDRATION_INCOMPLETE",
  "INSPECTION_PROVIDER_CHALLENGE",
  "INSPECTION_EXTRACTION_FAILED",
  "INSPECTION_NAVIGATION_BLOCKED",
  "INSPECTION_UNKNOWN_FAILURE",
  "INSPECTION_COMPLETED",
] as const;
export type MismatchCategory = (typeof mismatchCategories)[number];
export type DiagnosticStage =
  "FORM_INSPECTION" | "COMPATIBILITY_VALIDATION" | "FINAL_FORM_VALIDATION";
export type StructuralControl =
  "TEXT" | "NUMBER" | "BOOLEAN" | "SINGLE_SELECT" | "MULTI_SELECT" | "FILE" | "NONE" | "UNKNOWN";
export interface FormDiagnostic {
  schemaVersion: 1 | 2;
  inspectionEvidence?: InspectionEvidence;
  stage: DiagnosticStage;
  category: MismatchCategory;
  providerObservationCode: AshbyFailureCode | null;
  itemKind: "QUESTION" | "DOCUMENT" | "FORM";
  requirementIdentityHash: string | null;
  expectedControlType: StructuralControl;
  observedControlType: StructuralControl;
  expectedRequired: boolean | null;
  observedRequired: boolean | null;
  expectedOptionCount: number | null;
  observedOptionCount: number | null;
  expectedSemanticHash: string | null;
  observedSemanticHash: string | null;
  expectedFormat: "PDF" | "DOCX" | "OTHER" | null;
  observedFormats: ("PDF" | "DOCX" | "ANY" | "OTHER")[];
  material: boolean;
  applicantInputRequired: boolean;
  readOnlyReinspectionSupported: boolean;
}
export interface InspectionEvidence {
  discovery?: DiscoveryEvidence;
  policyVersion:
    | "GUARDED_FORM_INSPECTION_V2"
    | "GUARDED_FORM_INSPECTION_V3"
    | "GUARDED_FORM_INSPECTION_V4"
    | "GUARDED_FORM_INSPECTION_V5"
    | "GUARDED_FORM_INSPECTION_V6"
    | "GUARDED_FORM_INSPECTION_V7"
    | "GUARDED_FORM_INSPECTION_V8"
    | "GUARDED_FORM_INSPECTION_V9";
  applicationNavigation?: ApplicationNavigationEvidence;
  bootstrap?: BootstrapEvidence;
  readiness?: FormReadinessEvidence;
  phase: "NAVIGATION" | "HYDRATION" | "EXTRACTION";
  navigationState: "NOT_STARTED" | "LOADED" | "BLOCKED" | "FAILED";
  extractionState: "NOT_STARTED" | "COMPLETE" | "INCOMPLETE" | "FAILED";
  responseStatus: number | null;
  requests: InspectionRequestEvidence[];
}
export const structuralHash = (value: string) => createHash("sha256").update(value).digest("hex");
const normalize = (value: string) =>
  value
    .normalize("NFKC")
    .replace(/\s*\*+\s*$/, "")
    .replace(/\s+/g, " ")
    .trim()
    .replace(/:$/, "")
    .toLowerCase();
const optionStructure = (q: Pick<ObservedQuestionRecord, "options">) =>
  JSON.stringify(
    q.options
      .filter((o) => !("active" in o) || o.active !== false)
      .map((o) => ({ id: o.externalOptionId, value: o.value, label: normalize(o.label) }))
      .sort((a, b) => a.id.localeCompare(b.id)),
  );

export function formDiagnostic(
  category: MismatchCategory,
  stage: DiagnosticStage = "FORM_INSPECTION",
  changes: Partial<Omit<FormDiagnostic, "schemaVersion" | "category" | "stage">> = {},
): FormDiagnostic {
  return {
    schemaVersion: 1,
    stage,
    category,
    providerObservationCode: null,
    itemKind: "FORM",
    requirementIdentityHash: null,
    expectedControlType: "UNKNOWN",
    observedControlType: "UNKNOWN",
    expectedRequired: null,
    observedRequired: null,
    expectedOptionCount: null,
    observedOptionCount: null,
    expectedSemanticHash: null,
    observedSemanticHash: null,
    expectedFormat: null,
    observedFormats: [],
    material: true,
    applicantInputRequired: true,
    readOnlyReinspectionSupported: true,
    ...changes,
  };
}
export function applicantDiagnosticMessage(category: MismatchCategory): string {
  if (category === "INSPECTION_REQUEST_BLOCKED") {
    return "CareerOS couldn't finish checking the employer's form because a page request was blocked. Your application is saved.";
  }
  if (category === "REQUIREDNESS_CHANGED" || category === "MISSING_APPROVED_REQUIRED_ANSWER") {
    return "Required employer questions need review. Your existing answers and documents are saved.";
  }
  if (
    category === "REQUIREDNESS_UNDETERMINED" ||
    category === "QUESTION_NOT_OBSERVABLE" ||
    category === "INSPECTION_HYDRATION_INCOMPLETE"
  ) {
    return "CareerOS couldn't verify all employer questions. Your application is saved.";
  }
  if (category.startsWith("DOCUMENT_")) {
    return "The employer's document requirement changed. Review the selected documents before continuing.";
  }
  if (
    [
      "REQUIRED_QUESTION_MISSING",
      "QUESTION_IDENTITY_CHANGED",
      "CONTROL_TYPE_CHANGED",
      "QUESTION_MEANING_CHANGED",
      "ANSWER_CHOICE_UNAVAILABLE",
      "REQUIREDNESS_CHANGED",
      "NEW_REQUIRED_QUESTION",
      "REQUIRED_ATTESTATION_ADDED",
      "OPTIONAL_QUESTION_MISSING",
    ].includes(category)
  ) {
    return "The employer changed an application question. Review the updated question before continuing.";
  }
  if (category === "PROVIDER_CHALLENGE_REQUIRED") {
    return "The employer requires human verification. Your application is saved.";
  }
  if (category === "FORM_DESTINATION_CHANGED") {
    return "The employer application destination changed. Review the application before continuing.";
  }
  return "CareerOS couldn't verify the employer's form. Your application is saved.";
}
export class FormCompatibilityError extends Error {
  readonly terminalClassification = "APPROVED_PLAN_STALE";
  readonly safeCode: MismatchCategory;
  readonly safeScopeMessage: string;
  constructor(readonly formDiagnostic: FormDiagnostic) {
    super(applicantDiagnosticMessage(formDiagnostic.category));
    this.safeCode = formDiagnostic.category;
    this.safeScopeMessage = this.message;
  }
}
export interface ExpectedDocument {
  externalId: string;
  materialType?: string | null;
  mime?: string | null;
  extension?: string | null;
  required?: boolean;
}
export function compareProviderForm(
  observed: FormObservation,
  questions: readonly ObservedQuestionRecord[],
  materials: readonly ExpectedDocument[],
  restoredIds?: readonly string[],
): FormDiagnostic[] {
  const diagnostics: FormDiagnostic[] = [];
  const add = (d: FormDiagnostic) => {
    if (diagnostics.length < 64) {
      diagnostics.push(d);
    }
  };
  const active = questions.filter((q) => q.active),
    restored = new Set(restoredIds ?? []);
  const questionDiagnostic = (
    category: MismatchCategory,
    expected: ObservedQuestionRecord | undefined,
    current: FormObservation["questions"][number] | undefined,
  ) =>
    formDiagnostic(category, "COMPATIBILITY_VALIDATION", {
      itemKind: "QUESTION",
      requirementIdentityHash: structuralHash(
        expected?.externalQuestionId ?? current!.externalQuestionId,
      ),
      expectedControlType: expected?.answerType ?? "NONE",
      observedControlType: current?.answerType ?? "NONE",
      expectedRequired: expected?.required ?? null,
      observedRequired: current?.required ?? null,
      expectedOptionCount: expected?.options.length ?? null,
      observedOptionCount: current?.options.length ?? null,
      expectedSemanticHash: expected
        ? structuralHash(normalize(expected.questionText) + optionStructure(expected))
        : null,
      observedSemanticHash: current
        ? structuralHash(normalize(current.questionText) + optionStructure(current))
        : null,
    });
  for (const expected of active.filter(
    (q) =>
      q.context?.classification === "SURVEY" ||
      q.required ||
      restored.has(q.externalQuestionId) ||
      observed.questions.some(
        (current) => current.externalQuestionId === q.externalQuestionId && current.required,
      ),
  )) {
    const matches = observed.questions.filter(
        (q) => q.externalQuestionId === expected.externalQuestionId,
      ),
      current = matches.length === 1 ? matches[0] : undefined;
    if (!current) {
      const renamed = observed.questions.find(
        (q) => normalize(q.questionText) === normalize(expected.questionText),
      );
      add(
        questionDiagnostic(
          renamed || matches.length > 1
            ? "QUESTION_IDENTITY_CHANGED"
            : expected.required
              ? "REQUIRED_QUESTION_MISSING"
              : "OPTIONAL_QUESTION_MISSING",
          expected,
          renamed,
        ),
      );
      continue;
    }
    if (current.availability && current.availability !== "AVAILABLE") {
      add(questionDiagnostic("QUESTION_NOT_OBSERVABLE", expected, current));
    }
    if (expected.context && JSON.stringify(current.context) !== JSON.stringify(expected.context)) {
      add(questionDiagnostic("QUESTION_IDENTITY_CHANGED", expected, current));
    }
    if (current.answerType !== expected.answerType) {
      add(questionDiagnostic("CONTROL_TYPE_CHANGED", expected, current));
    } else if (normalize(current.questionText) !== normalize(expected.questionText)) {
      add(questionDiagnostic("QUESTION_MEANING_CHANGED", expected, current));
    } else if (current.required !== expected.required) {
      add(questionDiagnostic("REQUIREDNESS_CHANGED", expected, current));
    } else if (optionStructure(current) !== optionStructure(expected)) {
      const diagnostic = questionDiagnostic("ANSWER_CHOICE_UNAVAILABLE", expected, current);
      // Only a uniquely identified, verified optional survey outside an explicit plan may be left untouched.
      const excludedOptionalSurvey =
        restoredIds !== undefined &&
        !restored.has(expected.externalQuestionId) &&
        expected.required === false &&
        current.required === false &&
        expected.context?.classification === "SURVEY" &&
        expected.context.confidence === "VERIFIED" &&
        JSON.stringify(current.context) === JSON.stringify(expected.context) &&
        (!current.availability || current.availability === "AVAILABLE");
      add(
        excludedOptionalSurvey
          ? { ...diagnostic, material: false, applicantInputRequired: false }
          : diagnostic,
      );
    }
  }
  for (const current of observed.questions.filter(
    (q) =>
      q.required &&
      q.availability &&
      q.availability !== "AVAILABLE" &&
      !active.some((old) => old.externalQuestionId === q.externalQuestionId),
  )) {
    add(questionDiagnostic("QUESTION_NOT_OBSERVABLE", undefined, current));
  }
  for (const current of observed.materialRequirements.filter(
    (m) =>
      m.required &&
      m.availability &&
      m.availability !== "AVAILABLE" &&
      !materials.some((old) => old.externalId === m.externalFieldId),
  )) {
    add(
      formDiagnostic("QUESTION_NOT_OBSERVABLE", "COMPATIBILITY_VALIDATION", {
        itemKind: "DOCUMENT",
        requirementIdentityHash: structuralHash(current.externalFieldId),
        observedControlType: "FILE",
        observedRequired: true,
      }),
    );
  }
  if (restoredIds !== undefined) {
    for (const current of observed.questions.filter(
      (q) =>
        q.required &&
        !restored.has(q.externalQuestionId) &&
        active.some((old) => old.externalQuestionId === q.externalQuestionId),
    )) {
      add(
        questionDiagnostic(
          "MISSING_APPROVED_REQUIRED_ANSWER",
          active.find((q) => q.externalQuestionId === current.externalQuestionId),
          current,
        ),
      );
    }
  }
  for (const current of observed.questions.filter(
    (q) => !active.some((old) => old.externalQuestionId === q.externalQuestionId),
  )) {
    const judgment =
      /certif|attest|declar|consent|salary|compensation|sponsor|work authori[sz]|legal|agree to|citizen/i.test(
        current.questionText,
      );
    const d = questionDiagnostic(
      current.context?.classification === "SURVEY"
        ? "SURVEY_REVIEW_REQUIRED"
        : judgment
          ? "REQUIRED_ATTESTATION_ADDED"
          : current.required
            ? "NEW_REQUIRED_QUESTION"
            : "OPTIONAL_QUESTION_ADDED",
      undefined,
      current,
    );
    add({
      ...d,
      material: current.context?.classification === "SURVEY" || judgment || current.required,
      applicantInputRequired: current.required || judgment,
    });
  }
  for (const expected of materials) {
    const matches = observed.materialRequirements.filter(
        (m) => m.externalFieldId === expected.externalId,
      ),
      current = matches.length === 1 ? matches[0] : undefined;
    const base = {
      itemKind: "DOCUMENT" as const,
      requirementIdentityHash: structuralHash(expected.externalId),
      expectedControlType: "FILE" as const,
      observedControlType: current ? ("FILE" as const) : ("NONE" as const),
      expectedRequired: expected.required ?? null,
      observedRequired: current?.required ?? null,
    };
    if (current?.availability && current.availability !== "AVAILABLE") {
      add(formDiagnostic("QUESTION_NOT_OBSERVABLE", "COMPATIBILITY_VALIDATION", base));
    }
    if (!current || (expected.materialType && current.materialType !== expected.materialType)) {
      add(formDiagnostic("DOCUMENT_CONTROL_MISSING", "COMPATIBILITY_VALIDATION", base));
    } else if (
      expected.mime &&
      !acceptsFormat(current.acceptTypes, expected.mime, expected.extension ?? "")
    ) {
      add(
        formDiagnostic("DOCUMENT_FORMAT_UNSUPPORTED", "COMPATIBILITY_VALIDATION", {
          ...base,
          expectedFormat: formatCode(expected.mime),
          observedFormats: observedFormatCodes(current.acceptTypes),
        }),
      );
    }
  }
  for (const current of observed.materialRequirements.filter(
    (m) => m.required && !materials.some((old) => old.externalId === m.externalFieldId),
  )) {
    add(
      formDiagnostic("DOCUMENT_CONTROL_MISSING", "COMPATIBILITY_VALIDATION", {
        itemKind: "DOCUMENT",
        requirementIdentityHash: structuralHash(current.externalFieldId),
        expectedControlType: "NONE",
        observedControlType: "FILE",
        observedRequired: true,
      }),
    );
  }
  if (restoredIds?.some((id) => !active.some((q) => q.externalQuestionId === id))) {
    add(formDiagnostic("UNKNOWN_FORM_INCOMPATIBILITY", "COMPATIBILITY_VALIDATION"));
  }
  return diagnostics;
}
export function acceptsFormat(
  accept: string | null | undefined,
  mime: string,
  extension: string,
): boolean {
  const values = (accept ?? "")
    .split(",")
    .map((v) => v.trim().toLowerCase())
    .filter(Boolean);
  return (
    values.length === 0 ||
    values.some(
      (v) =>
        v === "*/*" ||
        v === mime.toLowerCase() ||
        (v.startsWith(".") && extension.toLowerCase() === v) ||
        (v.endsWith("/*") && mime.toLowerCase().startsWith(v.slice(0, -1))),
    )
  );
}

export function boundedFormFailure(
  error: unknown,
  stage: DiagnosticStage = "FORM_INSPECTION",
): FormDiagnostic {
  if (
    error &&
    typeof error === "object" &&
    !("formDiagnostic" in error) &&
    "safeCode" in error &&
    mismatchCategories.some((category) => category === error.safeCode)
  ) {
    return formDiagnostic(error.safeCode as MismatchCategory, stage);
  }
  if (error && typeof error === "object" && "formDiagnostic" in error) {
    const raw = error.formDiagnostic;
    if (
      raw &&
      typeof raw === "object" &&
      "category" in raw &&
      mismatchCategories.includes(raw.category as MismatchCategory)
    ) {
      const safe = formDiagnostic(raw.category as MismatchCategory, stage);
      for (const key of Object.keys(safe) as (keyof FormDiagnostic)[]) {
        if (key === "stage" || key === "schemaVersion" || key === "category") {
          continue;
        }
        const value = (raw as Record<string, unknown>)[key];
        if (typeof safe[key] === "boolean" && typeof value === "boolean") {
          Object.assign(safe, { [key]: value });
        } else if (key === "itemKind" && ["QUESTION", "DOCUMENT", "FORM"].includes(String(value))) {
          safe.itemKind = value as FormDiagnostic["itemKind"];
        } else if (
          key === "providerObservationCode" &&
          typeof value === "string" &&
          [
            "ASHBY_REQUIREDNESS_UNDETERMINED",
            "ASHBY_FORM_ENTRY_NOT_FOUND",
            "ASHBY_FORM_NOT_OPENED",
            "ASHBY_APPLICATION_ROOT_NOT_FOUND",
            "ASHBY_STABLE_FIELD_ID_MISSING",
            "ASHBY_SEARCHABLE_SELECT_IDENTITY_MISSING",
            "ASHBY_SEARCHABLE_SELECT_IDENTITY_AMBIGUOUS",
            "ASHBY_UNSUPPORTED_LAYOUT",
            "ASHBY_OBSERVATION_PERSIST_FAILED",
            "ASHBY_SURVEY_CLASSIFICATION_UNSUPPORTED",
            "ASHBY_SURVEY_IDENTITY_AMBIGUOUS",
            "ASHBY_SURVEY_FIELD_TYPE_UNSUPPORTED",
            "ASHBY_SURVEY_CONDITIONAL_UNSUPPORTED",
            "ASHBY_SURVEY_EXTRACTION_INCOMPLETE",
          ].includes(value)
        ) {
          safe.providerObservationCode = value as AshbyFailureCode;
        } else if (
          key.endsWith("Hash") &&
          (value === null || (typeof value === "string" && /^[0-9a-f]{64}$/.test(value)))
        ) {
          Object.assign(safe, { [key]: value });
        } else if (key.endsWith("Required") && (value === null || typeof value === "boolean")) {
          Object.assign(safe, { [key]: value });
        } else if (
          key.endsWith("OptionCount") &&
          (value === null ||
            (Number.isInteger(value) && Number(value) >= 0 && Number(value) <= 2000))
        ) {
          Object.assign(safe, { [key]: value });
        } else if (
          key.endsWith("ControlType") &&
          [
            "TEXT",
            "NUMBER",
            "BOOLEAN",
            "SINGLE_SELECT",
            "MULTI_SELECT",
            "FILE",
            "NONE",
            "UNKNOWN",
          ].includes(String(value))
        ) {
          Object.assign(safe, { [key]: value });
        } else if (key === "expectedFormat" && ["PDF", "DOCX", "OTHER"].includes(String(value))) {
          safe.expectedFormat = value as FormDiagnostic["expectedFormat"];
        } else if (
          key === "observedFormats" &&
          Array.isArray(value) &&
          value.length <= 4 &&
          value.every((v) => ["PDF", "DOCX", "ANY", "OTHER"].includes(v))
        ) {
          safe.observedFormats = value;
        }
      }
      return safe;
    }
  }
  const code = error && typeof error === "object" && "code" in error ? error.code : null;
  const codes: AshbyFailureCode[] = [
    "ASHBY_REQUIREDNESS_UNDETERMINED",
    "ASHBY_FORM_ENTRY_NOT_FOUND",
    "ASHBY_FORM_NOT_OPENED",
    "ASHBY_APPLICATION_ROOT_NOT_FOUND",
    "ASHBY_STABLE_FIELD_ID_MISSING",
    "ASHBY_SEARCHABLE_SELECT_IDENTITY_MISSING",
    "ASHBY_SEARCHABLE_SELECT_IDENTITY_AMBIGUOUS",
    "ASHBY_UNSUPPORTED_LAYOUT",
    "ASHBY_OBSERVATION_PERSIST_FAILED",
    "ASHBY_SURVEY_CLASSIFICATION_UNSUPPORTED",
    "ASHBY_SURVEY_IDENTITY_AMBIGUOUS",
    "ASHBY_SURVEY_FIELD_TYPE_UNSUPPORTED",
    "ASHBY_SURVEY_CONDITIONAL_UNSUPPORTED",
    "ASHBY_SURVEY_EXTRACTION_INCOMPLETE",
  ];
  const providerObservationCode =
    typeof code === "string" && codes.includes(code as AshbyFailureCode)
      ? (code as AshbyFailureCode)
      : null;
  const category = providerObservationCode?.startsWith("ASHBY_SURVEY_")
    ? "QUESTION_NOT_OBSERVABLE"
    : providerObservationCode === "ASHBY_REQUIREDNESS_UNDETERMINED"
      ? "REQUIREDNESS_UNDETERMINED"
      : providerObservationCode?.includes("IDENTITY") ||
          providerObservationCode === "ASHBY_STABLE_FIELD_ID_MISSING"
        ? "QUESTION_IDENTITY_CHANGED"
        : providerObservationCode?.includes("NOT_FOUND") ||
            providerObservationCode === "ASHBY_FORM_NOT_OPENED"
          ? "PROVIDER_FORM_UNAVAILABLE"
          : error instanceof Error && error.name === "TimeoutError"
            ? "INSPECTION_TIMEOUT"
            : "UNKNOWN_FORM_INCOMPATIBILITY";
  return formDiagnostic(category, stage, { providerObservationCode });
}

export function formatCode(mime: string): "PDF" | "DOCX" | "OTHER" {
  return mime.toLowerCase() === "application/pdf"
    ? "PDF"
    : mime.toLowerCase() ===
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
      ? "DOCX"
      : "OTHER";
}
export function observedFormatCodes(accept: string | null): ("PDF" | "DOCX" | "ANY" | "OTHER")[] {
  if (!accept?.trim()) {
    return ["ANY"];
  }
  return [
    ...new Set(
      accept.split(",").map((value) => {
        const v = value.trim().toLowerCase();
        return v === ".pdf" || v === "application/pdf"
          ? ("PDF" as const)
          : v === ".docx" ||
              v === "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            ? ("DOCX" as const)
            : v === "*/*"
              ? ("ANY" as const)
              : ("OTHER" as const);
      }),
    ),
  ];
}

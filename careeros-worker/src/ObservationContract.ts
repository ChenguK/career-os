import type { FormObservation, AnswerType, ObservedOption } from "./domain.js";

export type ObservationFailureCode =
  | "APPLICATION_DESTINATION_INVALID"
  | "APPLICATION_DESTINATION_MISMATCH"
  | "APPLICATION_VERIFICATION_UNCERTAIN"
  | "CUSTOM_VALIDATION_UNSUPPORTED"
  | "CUSTOM_REQUIREDNESS_UNRESOLVED"
  | "CUSTOM_FIELD_IDENTITY_MISSING"
  | "CUSTOM_FIELD_IDENTITY_AMBIGUOUS"
  | "CUSTOM_OPTION_IDENTITY_MISSING"
  | "CUSTOM_OPTION_IDENTITY_AMBIGUOUS"
  | "APPLICATION_FORM_NOT_FOUND"
  | "APPLICATION_FORM_AMBIGUOUS"
  | "APPLICATION_APPLY_ACTION_UNVERIFIED"
  | "APPLICATION_LISTING_CLOSED"
  | "APPLICATION_DESTINATION_IDENTITY_UNVERIFIED"
  | "APPLICATION_NAVIGATION_LIMIT"
  | "APPLICATION_SIGN_IN_REQUIRED"
  | "APPLICATION_SEARCH_RESULTS"
  | "APPLICATION_VERIFICATION_REQUIRED";
export class ObservationContractError extends Error {
  readonly safeUserMessage: string;
  inspection?: FormInspectionEvidence;
  constructor(
    readonly code: ObservationFailureCode,
    counts?: { controlCount: number; metadataCount: number; unknownRequirednessCount: number },
  ) {
    super(code);
    const navigationMessages: Partial<Record<ObservationFailureCode, string>> = {
      APPLICATION_DESTINATION_INVALID:
        "The employer application destination is unavailable or invalid. Review the application link.",
      APPLICATION_DESTINATION_MISMATCH:
        "The employer page identifies a different job. Review the application link.",
      APPLICATION_VERIFICATION_UNCERTAIN:
        "CareerOS could not determine whether employer verification is complete. Check the retained browser.",
      APPLICATION_APPLY_ACTION_UNVERIFIED:
        "CareerOS could not verify that this Apply control only opens the application. Review the direct application link.",
      APPLICATION_LISTING_CLOSED: "This position is no longer accepting applications.",
      APPLICATION_DESTINATION_IDENTITY_UNVERIFIED:
        "CareerOS could not verify that this application page matches the saved employer and job title. Verify the current employer page before continuing.",
      APPLICATION_NAVIGATION_LIMIT:
        "CareerOS reached the navigation limit before finding the application. Review the direct application link.",
      APPLICATION_FORM_AMBIGUOUS:
        "CareerOS found more than one possible application destination or form. Review the application link.",
      APPLICATION_SEARCH_RESULTS:
        "This link opens search results. Provide the direct link for this job.",
      APPLICATION_SIGN_IN_REQUIRED:
        "Sign in is required before CareerOS can inspect this application.",
      APPLICATION_VERIFICATION_REQUIRED:
        "The employer requires a verification step before CareerOS can inspect this application.",
    };
    this.safeUserMessage =
      navigationMessages[code] ??
      (code === "CUSTOM_REQUIREDNESS_UNRESOLVED"
        ? "CareerOS found the application, but its required-field rules could not be established safely."
        : code === "CUSTOM_VALIDATION_UNSUPPORTED"
          ? "CareerOS found the application, but this site's required-field rules are not yet supported."
          : "CareerOS could not establish a unique, complete application observation contract.");
    if (counts) {
      this.safeUserMessage += ` Observed application controls: ${Math.min(2000, Math.max(0, counts.controlCount))}; controls with explicit site metadata: ${Math.min(2000, Math.max(0, counts.metadataCount))}; unresolved requiredness controls: ${Math.min(2000, Math.max(0, counts.unknownRequirednessCount))}.`;
    }
  }
}
/** Read-only evidence, never an approved field plan or a complete executable snapshot. */
export interface FormInspectionEvidence {
  complete: false;
  stage: "SHARED_CONTROLS" | "PROVIDER_AUGMENTATION";
  issues: {
    cause: "MISSING_IDENTITY" | "DUPLICATE_IDENTITY" | "UPLOAD_IDENTITY" | "OPTIONS_UNAVAILABLE";
    tag: string;
    inputType: string;
    role: string | null;
    label: string | null;
    id: string | null;
    name: string | null;
    required: boolean;
    visible: boolean;
    enabled: boolean;
    position: number;
    upload: boolean;
    options: string[];
  }[];
  controls: {
    externalId: string;
    label: string;
    answerType: string;
    required: boolean;
    options: string[];
  }[];
}
export interface ContractControl {
  externalId: string;
  label: string;
  type: AnswerType | "FILE";
  requiredness: "REQUIRED" | "OPTIONAL" | "CONDITIONAL" | "UNKNOWN";
  condition?: { externalFieldId: string; externalOptionId: string; active: boolean };
  options: ObservedOption[];
  materialType?: "RESUME" | "COVER_LETTER" | "OTHER";
  acceptTypes?: string;
  multiple?: boolean;
  groupId?: string;
  maxFileSize?: number;
}
export interface CustomObservationMetadata {
  contractVersion: string;
  formExternalId: string;
  controls: {
    externalId: string;
    requiredness: ContractControl["requiredness"];
    condition?: ContractControl["condition"];
    groupId?: string;
    multiple?: boolean;
    maxFileSize?: number;
  }[];
  groups: { externalGroupId: string; childExternalIds: string[]; repeatable: boolean }[];
  challengePresent: boolean;
  finalizationIdentity: string;
  validationErrorCount: number;
}
export interface RepeatableGroupObservation {
  externalGroupId: string;
  requiredness: "REQUIRED" | "OPTIONAL" | "CONDITIONAL" | "UNKNOWN";
  minimumInstances: number | null;
  maximumInstances: number | null;
  existingInstanceIds: string[];
  createControlExternalId: string | null;
  childExternalIds: string[];
  provenance: "PROVIDER_SCHEMA" | "PROVIDER_DOM" | "STRUCTURAL_DISCOVERY";
  structuralMutationRetained: boolean;
}
export interface CustomValidationObservationContract {
  version: string;
  formExternalId: string;
  controls: ContractControl[];
  groups: CustomObservationMetadata["groups"];
  challengePresent: boolean;
  finalizationIdentity: string;
  validationErrorCount: number;
}
const safeId = (id: unknown): id is string =>
  typeof id === "string" && id.trim().length > 0 && id.length <= 200;
export function normalizeCustomObservation(
  c: CustomValidationObservationContract,
): FormObservation {
  if (!safeId(c.formExternalId) || !safeId(c.finalizationIdentity) || !c.controls.length) {
    throw new ObservationContractError("APPLICATION_FORM_NOT_FOUND");
  }
  const ids = new Set<string>();
  for (const control of c.controls) {
    if (!safeId(control.externalId)) {
      throw new ObservationContractError("CUSTOM_FIELD_IDENTITY_MISSING");
    }
    if (ids.has(control.externalId)) {
      throw new ObservationContractError("CUSTOM_FIELD_IDENTITY_AMBIGUOUS");
    }
    ids.add(control.externalId);
    if (
      control.requiredness === "UNKNOWN" ||
      (control.requiredness === "CONDITIONAL" &&
        (!control.condition || typeof control.condition.active !== "boolean"))
    ) {
      throw new ObservationContractError("CUSTOM_REQUIREDNESS_UNRESOLVED");
    }
    if (!["REQUIRED", "OPTIONAL", "CONDITIONAL"].includes(control.requiredness)) {
      throw new ObservationContractError("CUSTOM_REQUIREDNESS_UNRESOLVED");
    }
    const options = new Set<string>();
    for (const option of control.options) {
      if (!safeId(option.externalOptionId)) {
        throw new ObservationContractError("CUSTOM_OPTION_IDENTITY_MISSING");
      }
      if (options.has(option.externalOptionId)) {
        throw new ObservationContractError("CUSTOM_OPTION_IDENTITY_AMBIGUOUS");
      }
      options.add(option.externalOptionId);
    }
    if (
      control.type === "FILE" &&
      (!control.materialType || !control.acceptTypes || typeof control.multiple !== "boolean")
    ) {
      throw new ObservationContractError("CUSTOM_VALIDATION_UNSUPPORTED");
    }
    if (
      control.maxFileSize !== undefined &&
      (control.type !== "FILE" ||
        !Number.isSafeInteger(control.maxFileSize) ||
        control.maxFileSize <= 0 ||
        control.maxFileSize > 2147483647)
    ) {
      throw new ObservationContractError("CUSTOM_VALIDATION_UNSUPPORTED");
    }
  }
  const groups = new Set<string>();
  for (const group of c.groups) {
    if (
      !safeId(group.externalGroupId) ||
      groups.has(group.externalGroupId) ||
      new Set(group.childExternalIds).size !== group.childExternalIds.length ||
      group.childExternalIds.some((id) => !ids.has(id))
    ) {
      throw new ObservationContractError("CUSTOM_FIELD_IDENTITY_AMBIGUOUS");
    }
    groups.add(group.externalGroupId);
  }
  for (const control of c.controls) {
    if (control.groupId && !groups.has(control.groupId)) {
      throw new ObservationContractError("CUSTOM_FIELD_IDENTITY_MISSING");
    }
    if (
      control.condition &&
      (!ids.has(control.condition.externalFieldId) ||
        !c.controls
          .find((p) => p.externalId === control.condition!.externalFieldId)
          ?.options.some((o) => o.externalOptionId === control.condition!.externalOptionId))
    ) {
      throw new ObservationContractError("CUSTOM_REQUIREDNESS_UNRESOLVED");
    }
  }
  const required = (control: ContractControl) =>
    control.requiredness === "REQUIRED" ||
    (control.requiredness === "CONDITIONAL" && control.condition!.active);
  return {
    questions: c.controls
      .filter((control) => control.type !== "FILE")
      .map((control, displayOrder) => ({
        externalQuestionId: control.externalId,
        questionText: control.label,
        answerType: control.type as AnswerType,
        required: required(control),
        pageKey: "application",
        displayOrder,
        options: control.options,
      })),
    materialRequirements: c.controls
      .filter((control) => control.type === "FILE")
      .map((control, displayOrder) => ({
        externalFieldId: control.externalId,
        label: control.label,
        materialType: control.materialType!,
        required: required(control),
        acceptTypes: control.acceptTypes!,
        pageKey: "application",
        displayOrder,
      })),
    customContract: {
      contractVersion: c.version,
      formExternalId: c.formExternalId,
      controls: c.controls.map(
        ({ externalId, requiredness, condition, groupId, multiple, maxFileSize }) => ({
          externalId,
          requiredness,
          condition,
          groupId,
          multiple,
          maxFileSize,
        }),
      ),
      groups: c.groups,
      challengePresent: c.challengePresent,
      finalizationIdentity: c.finalizationIdentity,
      validationErrorCount: c.validationErrorCount,
    },
  };
}

import type { AtsCapability } from "./adapters/AtsAdapter.js";
import { declaredCapabilities } from "./adapters/AtsAdapter.js";
import { AtsAdapterRegistry } from "./adapters/AtsAdapterRegistry.js";

export type PreparationCoordinationState =
  | "PREPARATION_NOT_STARTED"
  | "PREPARING"
  | "WAITING_FOR_USER_INPUT"
  | "WAITING_FOR_MATERIAL"
  | "WAITING_FOR_PROVIDER_VERIFICATION"
  | "READY_FOR_REVIEW"
  | "READY_FOR_SUBMISSION"
  | "BLOCKED_UNSUPPORTED"
  | "BLOCKED_PROVIDER_STATE";
export type RequirementClassification =
  | "KNOWN_PROFILE_VALUE"
  | "KNOWN_DETERMINISTIC_PREFERENCE"
  | "MATERIAL_REQUIREMENT"
  | "CONTEXTUAL_DECISION"
  | "CUSTOM_WRITTEN_RESPONSE"
  | "OPTIONAL_UNANSWERED"
  | "UNSUPPORTED_CONTROL";
export type RequirementState =
  "UNSATISFIED" | "SATISFIED" | "PROVIDER_VERIFICATION_PENDING" | "PROVIDER_REJECTED";
export type AnswerScope = "APPLICATION_ONLY" | "REUSABLE_WITH_EXPLICIT_APPROVAL";

export interface ApplicationRequirement {
  id: string;
  providerControlId: string;
  controlType: string;
  required: boolean;
  classification: RequirementClassification;
  state: RequirementState;
  approvedValueAvailable: boolean;
  useAuthorized: boolean;
  deterministic: boolean;
  answerScope: AnswerScope | null;
  safePrompt: string | null;
}
export interface HumanInputRequest {
  requirementId: string;
  category: RequirementClassification;
  safePrompt: string;
  expectedAnswerType: string;
  required: boolean;
  reason: string;
  reuseMayBeOffered: boolean;
  applicationOnly: boolean;
}
export interface PreparationLineage {
  applicationId: number;
  sessionId: number;
  snapshotId: number;
  snapshotFingerprint: string;
  preparationApprovalId: number;
}
export interface PreparationStepResult {
  requirementId: string;
  state: Extract<
    RequirementState,
    "SATISFIED" | "PROVIDER_VERIFICATION_PENDING" | "PROVIDER_REJECTED"
  >;
  safeMessage: string;
}
export interface PreparationCheckpoint {
  lineage: PreparationLineage;
  provider: string;
  state: PreparationCoordinationState;
  completedRequirementIds: string[];
  requirements: ApplicationRequirement[];
  humanInputRequests: HumanInputRequest[];
  safeBlockers: string[];
}
export interface CoordinationInput {
  normalizedFormUrl: string;
  lineage: PreparationLineage;
  requirements: ApplicationRequirement[];
  manualReviewApproved?: boolean;
  previousCheckpoint?: PreparationCheckpoint;
}
export interface PreparationActionExecutor {
  execute(
    provider: string,
    capability: Extract<AtsCapability, "FIELD_PREPARATION" | "SINGLE_FILE_UPLOAD">,
    requirement: ApplicationRequirement,
  ): Promise<PreparationStepResult>;
}

/** Provider-neutral orchestration. Authorization and provider mechanics remain outside this class. */
export class ApplicationPreparationCoordinator {
  constructor(private readonly registry: AtsAdapterRegistry) {}

  async coordinate(
    input: CoordinationInput,
    executor: PreparationActionExecutor,
  ): Promise<PreparationCheckpoint> {
    const adapter = this.registry.resolve(new URL(input.normalizedFormUrl));
    const capabilities = declaredCapabilities(adapter);
    const previous = input.previousCheckpoint;
    if (previous && !sameLineage(previous.lineage, input.lineage)) {
      return checkpoint(
        input,
        adapter.provider,
        "BLOCKED_PROVIDER_STATE",
        [],
        [],
        ["Preparation lineage changed; a new reviewed checkpoint is required"],
      );
    }
    const priorCompleted = new Set(previous?.completedRequirementIds ?? []);
    const requirements = input.requirements.slice().sort((a, b) => a.id.localeCompare(b.id));
    const completed = new Set<string>();
    const humans: HumanInputRequest[] = [];
    const blockers: string[] = [];
    let waitingMaterial = false,
      waitingVerification = false,
      providerBlocked = false,
      executed = false;
    for (const original of requirements) {
      const requirement = priorCompleted.has(original.id)
        ? { ...original, state: "SATISFIED" as const }
        : original;
      if (requirement.state === "SATISFIED") {
        completed.add(requirement.id);
        continue;
      }
      if (requirement.state === "PROVIDER_REJECTED") {
        providerBlocked = true;
        blockers.push(`${requirement.id}: provider rejected the prepared state`);
        continue;
      }
      if (requirement.state === "PROVIDER_VERIFICATION_PENDING") {
        waitingVerification = true;
        if (!capabilities.has("PROVIDER_VERIFICATION")) {
          blockers.push(`${requirement.id}: provider verification is unsupported`);
        }
        continue;
      }
      if (requirement.classification === "OPTIONAL_UNANSWERED") {
        humans.push(human(requirement, "Optional input remains unanswered"));
        continue;
      }
      if (requirement.classification === "UNSUPPORTED_CONTROL") {
        if (requirement.required) {
          blockers.push(`${requirement.id}: required control is unsupported`);
        }
        continue;
      }
      if (needsHuman(requirement)) {
        humans.push(
          human(
            requirement,
            requirement.classification === "CUSTOM_WRITTEN_RESPONSE"
              ? "A written response requires user or separately approved generation"
              : "A consequential or contextual answer requires explicit user approval",
          ),
        );
        continue;
      }
      const capability = requiredCapability(requirement);
      if (!capabilities.has(capability)) {
        if (requirement.required) {
          blockers.push(`${requirement.id}: provider lacks ${capability}`);
        }
        continue;
      }
      if (!requirement.useAuthorized) {
        if (requirement.classification === "MATERIAL_REQUIREMENT") {
          waitingMaterial = true;
        } else {
          humans.push(
            human(requirement, "An approved value exists, but its use is not authorized"),
          );
        }
        continue;
      }
      const result = await executor.execute(adapter.provider, capability, requirement);
      executed = true;
      if (result.requirementId !== requirement.id) {
        providerBlocked = true;
        blockers.push(`${requirement.id}: execution result identity mismatch`);
        continue;
      }
      if (result.state === "SATISFIED") {
        completed.add(requirement.id);
      } else if (result.state === "PROVIDER_VERIFICATION_PENDING") {
        waitingVerification = true;
      } else {
        providerBlocked = true;
        blockers.push(`${requirement.id}: ${result.safeMessage}`);
      }
    }
    const requiredComplete = requirements
      .filter((value) => value.required)
      .every((value) => completed.has(value.id));
    let state: PreparationCoordinationState;
    if (providerBlocked) {
      state = "BLOCKED_PROVIDER_STATE";
    } else if (blockers.length) {
      state = "BLOCKED_UNSUPPORTED";
    } else if (humans.some((value) => value.required)) {
      state = "WAITING_FOR_USER_INPUT";
    } else if (waitingMaterial) {
      state = "WAITING_FOR_MATERIAL";
    } else if (waitingVerification) {
      state = "WAITING_FOR_PROVIDER_VERIFICATION";
    } else if (requiredComplete) {
      state = input.manualReviewApproved === true ? "READY_FOR_SUBMISSION" : "READY_FOR_REVIEW";
    } else if (executed) {
      state = "READY_FOR_REVIEW";
    } else {
      state = "PREPARATION_NOT_STARTED";
    }
    return checkpoint(input, adapter.provider, state, [...completed].sort(), humans, blockers);
  }
}

function needsHuman(value: ApplicationRequirement): boolean {
  if (value.classification === "MATERIAL_REQUIREMENT") {
    return false;
  }
  if (!value.approvedValueAvailable || !value.deterministic) {
    return true;
  }
  if (
    value.classification !== "CONTEXTUAL_DECISION" &&
    value.classification !== "CUSTOM_WRITTEN_RESPONSE"
  ) {
    return false;
  }
  return !value.useAuthorized;
}
function requiredCapability(
  value: ApplicationRequirement,
): Extract<AtsCapability, "FIELD_PREPARATION" | "SINGLE_FILE_UPLOAD"> {
  return value.classification === "MATERIAL_REQUIREMENT"
    ? "SINGLE_FILE_UPLOAD"
    : "FIELD_PREPARATION";
}
function human(value: ApplicationRequirement, reason: string): HumanInputRequest {
  return {
    requirementId: value.id,
    category: value.classification,
    safePrompt: value.safePrompt ?? "Application input requires review",
    expectedAnswerType: value.controlType,
    required: value.required,
    reason,
    reuseMayBeOffered:
      value.classification === "CONTEXTUAL_DECISION" && value.answerScope !== "APPLICATION_ONLY",
    applicationOnly: value.answerScope !== "REUSABLE_WITH_EXPLICIT_APPROVAL",
  };
}
function sameLineage(a: PreparationLineage, b: PreparationLineage): boolean {
  return (
    a.applicationId === b.applicationId &&
    a.sessionId === b.sessionId &&
    a.snapshotId === b.snapshotId &&
    a.snapshotFingerprint === b.snapshotFingerprint &&
    a.preparationApprovalId === b.preparationApprovalId
  );
}
function checkpoint(
  input: CoordinationInput,
  provider: string,
  state: PreparationCoordinationState,
  completedRequirementIds: string[],
  humanInputRequests: HumanInputRequest[],
  safeBlockers: string[],
): PreparationCheckpoint {
  return {
    lineage: { ...input.lineage },
    provider,
    state,
    completedRequirementIds,
    requirements: input.requirements.map((value) => ({ ...value })),
    humanInputRequests,
    safeBlockers,
  };
}

import type { Locator, Page } from "playwright";

import type { ApprovedFieldPlanItem, FieldPreparationResult, FormIdentity, FormObservation, MaterialRetentionObservation,
  ResumeUploadAttempt, ResumeUploadDiagnostic, ResumeUploadResult } from "../domain.js";

export type AtsCapability = "OBSERVATION" | "FIELD_PREPARATION" | "SINGLE_FILE_UPLOAD" |
  "PROVIDER_VERIFICATION" | "MATERIAL_RETENTION_VERIFICATION" | "DRAFT_PERSISTENCE" | "SUBMISSION";

export interface ObservationCapability {
  openApplicationForm(page: Page): Promise<void>;
  inspectIdentity(page: Page): Promise<FormIdentity>;
  collectObservation(page: Page): Promise<FormObservation>;
}

export interface FieldPreparationCapability {
  openApplicationForm(page: Page): Promise<void>;
  prepareFields(page: Page, fields: ApprovedFieldPlanItem[]): Promise<FieldPreparationResult[]>;
}

export type FileControlState = "EMPTY" | "EXISTING_FILE_PRESENT" | "UNKNOWN" | "MISSING" | "AMBIGUOUS";
export interface SingleFilePayload { name: string; mimeType: string; buffer: Buffer }
export interface SingleFileUploadCapability {
  openApplicationForm(page: Page): Promise<void>;
  inspectFileControl(page: Page, externalId: string): Promise<FileControlState>;
  prepareSingleFile(page: Page, externalId: string, payload: SingleFilePayload): Promise<ResumeUploadAttempt>;
}

export interface ProviderVerificationCapability {
  observeSingleFileInteraction(page: Page, input: Locator,
    interaction: () => Promise<void>): Promise<ResumeUploadDiagnostic>;
}
export interface MaterialRetentionVerificationCapability {
  openApplicationForm(page:Page):Promise<void>;
  inspectMaterialRetention(page:Page,externalId:string):Promise<MaterialRetentionObservation>;
}

export interface DraftPersistenceCapability { readonly draftPersistenceSupported: true }
export type SubmissionControlState = "READY"|"MISSING"|"AMBIGUOUS"|"DISABLED";
export type SubmissionVerificationOutcome = "ACCEPTED"|"REJECTED"|"PROCESSING_TIMEOUT"|"INDETERMINATE";
export interface SubmissionAttempt { interactionAttempted:boolean;outcome:SubmissionVerificationOutcome;
  confirmationStatePresent:boolean;providerSubmissionReferenceHash:string|null;safeMessage:string; }
export interface SubmissionCapability {
  readonly submissionSupported: true;
  openApplicationForm(page:Page):Promise<void>;
  inspectSubmissionControl(page:Page,providerActionIdentity:string):Promise<SubmissionControlState>;
  finalizeOnce(page:Page,providerActionIdentity:string):Promise<SubmissionAttempt>;
}

export interface AtsCapabilities {
  observation?: ObservationCapability;
  fieldPreparation?: FieldPreparationCapability;
  singleFileUpload?: SingleFileUploadCapability;
  providerVerification?: ProviderVerificationCapability;
  materialRetentionVerification?:MaterialRetentionVerificationCapability;
  draftPersistence?: DraftPersistenceCapability;
  submission?: SubmissionCapability;
}

export interface AtsAdapter {
  readonly provider: string;
  canHandle(url: URL): boolean;
  readonly capabilities?: AtsCapabilities;
  /** Compatibility surface for injected test adapters; production declares capabilities. */
  openApplicationForm?(page: Page): Promise<void>;
  inspectIdentity?(page: Page): Promise<FormIdentity>;
  collectObservation?(page: Page): Promise<FormObservation>;
  prepareFields?(page: Page, fields: ApprovedFieldPlanItem[]): Promise<FieldPreparationResult[]>;
}

export interface ResumeUploadAdapter extends AtsAdapter {
  inspectResumeUploadControl(page:Page,externalId:string):Promise<FileControlState>;
  prepareResumeUpload(page:Page,externalId:string,payload:SingleFilePayload):Promise<ResumeUploadResult>;
  prepareResumeUploadWithDiagnostic?(page:Page,externalId:string,
    payload:SingleFilePayload):Promise<ResumeUploadAttempt>;
}

export function declaredCapabilities(adapter: AtsAdapter): ReadonlySet<AtsCapability> {
  const c = adapter.capabilities;
  return new Set<AtsCapability>([
    ...(c?.observation ? ["OBSERVATION" as const] : []),
    ...(c?.fieldPreparation ? ["FIELD_PREPARATION" as const] : []),
    ...(c?.singleFileUpload ? ["SINGLE_FILE_UPLOAD" as const] : []),
    ...(c?.providerVerification ? ["PROVIDER_VERIFICATION" as const] : []),
    ...(c?.materialRetentionVerification ? ["MATERIAL_RETENTION_VERIFICATION" as const] : []),
    ...(c?.draftPersistence ? ["DRAFT_PERSISTENCE" as const] : []),
    ...(c?.submission ? ["SUBMISSION" as const] : []),
  ]);
}

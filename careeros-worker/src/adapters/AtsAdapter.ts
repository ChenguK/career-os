import type { Page } from "playwright";

import type { ApprovedFieldPlanItem, FieldPreparationResult, FormIdentity, FormObservation } from "../domain.js";

export interface AtsAdapter {
  readonly provider: string;
  canHandle(url: URL): boolean;
  openApplicationForm(page: Page): Promise<void>;
  inspectIdentity(page: Page): Promise<FormIdentity>;
  collectObservation(page: Page): Promise<FormObservation>;
  prepareFields(page: Page, fields: ApprovedFieldPlanItem[]): Promise<FieldPreparationResult[]>;
}

export interface ResumeUploadAdapter extends AtsAdapter {
  inspectResumeUploadControl(page:Page,externalId:string):Promise<"EMPTY"|"EXISTING_FILE_PRESENT"|"UNKNOWN"|"MISSING"|"AMBIGUOUS">;
  prepareResumeUpload(page:Page,externalId:string,payload:{name:string;mimeType:string;buffer:Buffer}):Promise<import("../domain.js").ResumeUploadResult>;
  prepareResumeUploadWithDiagnostic?(page:Page,externalId:string,
    payload:{name:string;mimeType:string;buffer:Buffer}):Promise<import("../domain.js").ResumeUploadAttempt>;
}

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

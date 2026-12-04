import { apiRequest } from "../../../shared/api/apiClient";
export interface ContinuationDecision {
  state:
    | "PREPARATION_INCOMPLETE"
    | "FINAL_REVIEW_NEEDED"
    | "HISTORICAL_RECOVERY_REQUIRED"
    | "EXISTING_DRAFT_REQUIRES_SUPPORT"
    | "CURRENT_FORM_REVIEW_REQUIRED"
    | "READY_FOR_AUTHORIZATION"
    | "EXECUTING"
    | "OUTCOME_INDETERMINATE"
    | "SUBMITTED_VERIFIED"
    | "PROVIDER_ACTIVITY"
    | "BLOCKED";
  currentStep: string;
  message: string;
  preparationComplete: boolean;
  approvedQuestions: number;
  totalQuestions: number;
  skippedQuestions: number;
  unresolvedRequiredQuestions: number;
  materials: { id: number | null; type: string; filename: string | null; ready: boolean }[];
  action:
    | "REVIEW_QUESTIONS"
    | "REVIEW_APPLICATION"
    | "RESOLVE_PREVIOUS_ATTEMPT"
    | "RETURN_TO_APPLICATION"
    | "CONTINUE_APPLICATION"
    | null;
  actionLabel: string | null;
  recoveryOperationId: string | null;
  recoveryAvailable: boolean;
  details: string[];
}
export const getApplicationContinuation = (app: number) =>
  apiRequest<ContinuationDecision>(`/api/applications/${app}/continuation`, { cache: "no-store" });
export const deferApplicationContinuation = (app: number) =>
  apiRequest<{ saved: boolean }>(`/api/applications/${app}/continuation/save-for-later`, {
    method: "POST",
  });

export const getCurrentPreparationScope = (app: number) =>
  apiRequest<{ currentPlanHash: string; approvalId: number; sessionId: number }>(
    `/api/applications/${app}/automation/preparation-approval`,
    { cache: "no-store" },
  );
export const continueApprovedAnswers = (app: number, expectedPlanHash: string) =>
  apiRequest(`/api/applications/${app}/preparation/workflow/continue-answers`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ expectedPlanHash, acknowledged: true }),
  });

export const continuePreparedApplication = (
  app: number,
  expectedPlanHash: string,
  documents: { id: number; filename: string }[],
) =>
  apiRequest<{ preparationApprovalId: number }>(
    `/api/applications/${app}/preparation/workflow/continue-answers`,
    {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        expectedPlanHash,
        acknowledged: true,
        prepareDocuments: true,
        documents,
      }),
    },
  );

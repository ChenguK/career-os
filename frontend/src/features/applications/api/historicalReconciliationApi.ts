import { apiRequest } from "../../../shared/api/apiClient";
export interface HistoricalRecovery {
  currentFormReviewAvailable?: boolean;
  reviewStatus: "PENDING" | "UNAVAILABLE" | "COMPLETE";
  reviewMessage: string;
  inquiry: string;
  evidence: {
    id: string;
    source: string;
    description: string;
    attachment: boolean;
    createdAt: string;
  }[];
}
const path = (app: number, op: string) =>
  `/api/applications/${app}/historical-reconciliation/${op}`;
export const getHistoricalRecovery = (app: number, op: string) =>
  apiRequest<HistoricalRecovery>(path(app, op) + "/applicant", { cache: "no-store" });
export function addHistoricalEvidence(
  app: number,
  op: string,
  evidence: {
    source: string;
    description: string;
    sourceReference?: string;
    evidenceDate?: string;
  },
  file?: File,
) {
  const body = new FormData();
  body.append("evidence", new Blob([JSON.stringify(evidence)], { type: "application/json" }));
  if (file) {
    body.append("file", file);
  }
  return apiRequest<HistoricalRecovery>(path(app, op) + "/applicant", { method: "POST", body });
}
export const evidenceDownload = (app: number, op: string, id: string) =>
  `${path(app, op)}/evidence/${id}/download`;

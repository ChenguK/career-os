import { apiRequest } from "../../../shared/api/apiClient";
import type { GeneratedNarrative, GenerationAssessment } from "../types/narrative";
export const getNarratives = (applicationId: number) =>
  apiRequest<GeneratedNarrative[]>(`/api/applications/${applicationId}/narratives`);
export const getGenerationAssessment = (applicationId: number) =>
  apiRequest<GenerationAssessment>(
    `/api/applications/${applicationId}/narratives/generation-assessment`,
  );
export const editNarrative = (applicationId: number, id: number, text: string) =>
  apiRequest<GeneratedNarrative>(`/api/applications/${applicationId}/narratives/${id}`, {
    method: "PUT",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ text }),
  });
export const actOnNarrative = (applicationId: number, id: number, action: "approve" | "reject") =>
  apiRequest<GeneratedNarrative>(`/api/applications/${applicationId}/narratives/${id}/${action}`, {
    method: "POST",
  });
export const skipNarrative = (applicationId: number, value: GeneratedNarrative) =>
  apiRequest<void>(`/api/applications/${applicationId}/narratives/skip`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({
      externalControlId: value.externalControlId,
      providerRequired: value.providerRequired,
      reason: "Skipped for this application by the user",
    }),
  });

import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { expect, it, vi } from "vitest";
import { apiRequest } from "../../../shared/api/apiClient";
import type { CareerMaterial } from "../types/careerMaterial";
import ResumeRoutingEditor from "./ResumeRoutingEditor";

vi.mock("../../../shared/api/apiClient", () => ({ apiRequest: vi.fn() }));

it("starts from applicant-approved routing and saves edits without reuploading", async () => {
  const approved = { primaryFamily: "Software Engineering", additionalFamilies: [], specialties: [], titles: [] };
  vi.mocked(apiRequest).mockResolvedValueOnce({
    approved, notice: null,
    suggested: { profile: { ...approved, specialties: ["Frontend Development"] }, evidence: ["Project: Portal"] },
  }).mockResolvedValueOnce({ ...approved, titles: ["Web Developer"] });
  const user = userEvent.setup();
  render(<ResumeRoutingEditor material={{ id: 9 } as CareerMaterial}/>);
  await user.click(screen.getByRole("button", { name: "Review job matches" }));
  expect(await screen.findByLabelText("Specialties")).toHaveValue("");
  await user.type(screen.getByLabelText("Representative job titles"), "Web Developer");
  await user.click(screen.getByRole("button", { name: "Save résumé routing" }));
  expect(await screen.findByText("Résumé routing saved.")).toBeVisible();
  expect(vi.mocked(apiRequest)).toHaveBeenLastCalledWith("/api/applicant-profile/materials/9/resume-routing",
    expect.objectContaining({ method: "PUT", body: JSON.stringify({ ...approved, titles: ["Web Developer"] }) }));
});

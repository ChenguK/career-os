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

it("separates occupational recommendations from source evidence and makes possible matches opt-in", async () => {
  vi.mocked(apiRequest).mockResolvedValueOnce({
    approved: null, notice: null,
    suggested: {
      profile: { primaryFamily: "Software Engineering", additionalFamilies: [], specialties: [], titles: ["Software Engineer"] },
      evidence: ["Project: Example portal"],
      recommendations: [{
        family: "Software Quality Assurance", specialty: "Test Automation", strength: "POSSIBLE",
        reason: "Your résumé lists testing tools.", titles: ["Software QA Analyst"],
      }],
    },
  });
  const user = userEvent.setup();
  render(<ResumeRoutingEditor material={{ id: 9 } as CareerMaterial}/>);
  await user.click(screen.getByRole("button", { name: "Review job matches" }));
  expect(await screen.findByRole("heading", { name: /Test Automation.*Possible match/ })).toBeVisible();
  expect(screen.getByText("Evidence from your résumé").closest("details")).not.toHaveAttribute("open");
  expect(screen.getByLabelText("Representative job titles")).toHaveValue("Software Engineer");
  await user.click(screen.getByRole("button", { name: "Add Test Automation" }));
  expect(screen.getByLabelText("Representative job titles")).toHaveValue("Software Engineer\nSoftware QA Analyst");
});

it("adds strong specialties without duplicating titles or adding weaker recommendations", async () => {
  const approved = {primaryFamily:"Software Engineering",additionalFamilies:[],specialties:[],titles:["Software Engineer"]};
  vi.mocked(apiRequest).mockResolvedValueOnce({approved,notice:null,suggested:{profile:approved,evidence:[],recommendations:[
    {family:"Software Engineering",specialty:"Full-Stack Development",strength:"STRONG",reason:"Application work.",titles:["Software Engineer","Full-Stack Developer"]},
    {family:"Technical Operations",specialty:"Application Support",strength:"RELATED",reason:"Maintenance work.",titles:["Application Support Specialist"]},
    {family:"Software Quality Assurance",specialty:"Test Automation",strength:"POSSIBLE",reason:"Listed tools.",titles:["QA Analyst"]},
  ]}}).mockResolvedValueOnce({profile:{...approved,specialties:["Full-Stack Development"],
    titles:["Software Engineer","Full-Stack Developer"]},added:true})
    .mockResolvedValueOnce({profile:{...approved,specialties:["Full-Stack Development"],
      titles:["Software Engineer","Full-Stack Developer"]},added:false});
  const user=userEvent.setup();
  render(<ResumeRoutingEditor material={{id:9} as CareerMaterial}/>);
  await user.click(screen.getByRole("button",{name:"Review job matches"}));
  expect(await screen.findByText("Family approved. Specialty available to add.")).toBeVisible();
  await user.type(screen.getByLabelText("Additional job families"),"Unsaved family");
  await user.click(screen.getByRole("button",{name:"Add All Strong Matches"}));
  expect(await screen.findByText("Strong matches added.")).toBeVisible();
  expect(apiRequest).toHaveBeenLastCalledWith("/api/applicant-profile/materials/9/resume-routing/strong-matches",{method:"POST"});
  expect(screen.getByLabelText("Specialties")).toHaveValue("Full-Stack Development");
  expect(screen.getByLabelText("Representative job titles")).toHaveValue("Software Engineer\nFull-Stack Developer");
  expect(screen.getByLabelText("Additional job families")).toHaveValue("Unsaved family");
  await user.click(screen.getByRole("button",{name:"Add All Strong Matches"}));
  expect(await screen.findByText("All strong matches already added.")).toBeVisible();
});

import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";

import ManualSubmissionDialog from "./ManualSubmissionDialog";
import type { ApplicationTrackerRow } from "../types/applicationTracker";

const row = {
  applicationId: 9,
  jobOpportunityId: 4,
  companyName: "SimpleClosure",
  positionTitle: "Full Stack Engineer",
} as ApplicationTrackerRow;

describe("ManualSubmissionDialog", () => {
  it("requires an explicitly selected actual date and submits it", async () => {
    const onConfirm = vi.fn().mockResolvedValue(undefined);
    render(<ManualSubmissionDialog row={row} onCancel={vi.fn()} onConfirm={onConfirm} />);
    const date = screen.getByLabelText("Date applied") as HTMLInputElement;
    expect(date.value).toBe("");
    expect(screen.getByRole("button", {name:"Mark as Applied"})).toBeDisabled();
    await userEvent.clear(date);
    await userEvent.type(date, "2026-08-10");
    await userEvent.click(screen.getByRole("button", { name: "Mark as Applied" }));
    expect(onConfirm).toHaveBeenCalledWith("2026-08-10");
  });

  it("records optional applicant confirmation details with the chosen date",async()=>{
    const onConfirm=vi.fn().mockResolvedValue(undefined);
    render(<ManualSubmissionDialog row={row} onCancel={vi.fn()} onConfirm={onConfirm}/>);
    await userEvent.type(screen.getByLabelText('Confirmation details or notes (optional)'),'Employer displayed a confirmation page');
    await userEvent.type(screen.getByLabelText('Date applied'),'2026-08-10');
    await userEvent.click(screen.getByRole('button',{name:'Mark as Applied'}));
    expect(onConfirm).toHaveBeenCalledWith(expect.any(String),'Employer displayed a confirmation page');
    expect(screen.getByText(/does not claim independent employer verification/)).toBeVisible();
  });
  it("cancels without recording submission", async () => {
    const onCancel = vi.fn();
    const onConfirm = vi.fn();
    render(<ManualSubmissionDialog row={row} onCancel={onCancel} onConfirm={onConfirm} />);
    await userEvent.click(screen.getByRole("button", { name: "Cancel" }));
    expect(onCancel).toHaveBeenCalled();
    expect(onConfirm).not.toHaveBeenCalled();
  });

  it("keeps the dialog open and shows backend errors", async () => {
    render(<ManualSubmissionDialog row={row} onCancel={vi.fn()}
      onConfirm={vi.fn().mockRejectedValue(new Error("Application date cannot be in the future"))} />);
    await userEvent.type(screen.getByLabelText("Date applied"),"2026-08-10");
    await userEvent.click(screen.getByRole("button", { name: "Mark as Applied" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("cannot be in the future");
  });
});

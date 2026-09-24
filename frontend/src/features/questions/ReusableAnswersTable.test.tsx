import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import ReusableAnswersTable from "./ReusableAnswersTable";
import * as api from "../answers/api/approvedAnswersApi";
import type { ApprovedAnswer } from "../answers/types/approvedAnswer";

vi.mock("../answers/api/approvedAnswersApi", () => ({ updateApprovedAnswer: vi.fn(), deleteApprovedAnswer: vi.fn() }));

const answer: ApprovedAnswer = {
  id: 1, canonicalKey: "portfolio_url", representativeQuestion: "Portfolio URL?", answerType: "TEXT",
  textValue: "https://old.test", booleanValue: null, numberValue: null, classification: "VERIFIED_REUSABLE",
  reusable: true, userApproved: true, approvedAt: "2026-01-01T00:00:00Z", lastUsedAt: null,
  answerSource: "MANUAL", profileField: null, authorityAvailable: true, effectiveReusable: true,
  resolvedTextValue: null, resolvedBooleanValue: null, resolvedNumberValue: null, resolvedCurrency: null,
  notes: null, createdAt: "2026-01-01T00:00:00Z", updatedAt: "2026-01-01T00:00:00Z",
};

describe("ReusableAnswersTable", () => {
  it("makes Edit available for a current saved answer and Save preserves authority", async () => {
    const changed = vi.fn();
    vi.mocked(api.updateApprovedAnswer).mockResolvedValue({ ...answer, textValue: "https://new.test", userApproved: true });
    render(<ReusableAnswersTable answers={[answer]} onChange={changed} />);
    expect(screen.getAllByRole("columnheader").map(element => element.textContent)).toEqual(["Question", "Answer", "First Found On", "Actions"]);
    const edit = screen.getByRole("button", { name: "Edit" });
    expect(edit).toBeEnabled();
    await userEvent.click(edit);
    await userEvent.clear(screen.getByLabelText(/Answer for Portfolio URL/));
    await userEvent.type(screen.getByLabelText(/Answer for Portfolio URL/), "https://new.test");
    await userEvent.click(screen.getByRole("button", { name: "Save" }));
    expect(api.updateApprovedAnswer).toHaveBeenCalledWith(1, expect.objectContaining({ textValue: "https://new.test", reusable: true }));
  });

  it("edits typed saved answers instead of disabling Edit", async () => {
    const booleanAnswer = { ...answer, answerType: "BOOLEAN" as const, textValue: null, booleanValue: true };
    render(<ReusableAnswersTable answers={[booleanAnswer]} onChange={vi.fn()} />);
    await userEvent.click(screen.getByRole("button", { name: "Edit" }));
    expect(screen.getByLabelText(/Answer for Portfolio URL/)).toHaveValue("true");
  });

  it("shows Add Answer rather than disabled Edit when no current value exists", () => {
    render(<ReusableAnswersTable answers={[{ ...answer, textValue: null }]} onChange={vi.fn()} />);
    expect(screen.queryByRole("button", { name: "Edit" })).not.toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Add Answer" })).toBeEnabled();
  });

  it("shows existing Notes compactly, hides absent Notes, and edits them with the answer", async () => {
    const noted = { ...answer, notes: "Use this for portfolio questions only." };
    vi.mocked(api.updateApprovedAnswer).mockResolvedValue({ ...noted, notes: "Updated context" });
    const { rerender } = render(<ReusableAnswersTable answers={[noted]} onChange={vi.fn()} />);
    expect(screen.getByText("Notes")).toBeVisible();
    expect(screen.getByText("Use this for portfolio questions only.")).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: "Edit" }));
    const notes = screen.getByLabelText("Notes");
    await userEvent.clear(notes);
    await userEvent.type(notes, "Updated context");
    await userEvent.click(screen.getByRole("button", { name: "Save" }));
    expect(api.updateApprovedAnswer).toHaveBeenCalledWith(1, expect.objectContaining({ notes: "Updated context" }));
    rerender(<ReusableAnswersTable answers={[answer]} onChange={vi.fn()} />);
    expect(screen.queryByText("Notes")).not.toBeInTheDocument();
  });

  it("keeps Remove Answer explicit and destructive", async () => {
    vi.spyOn(window, "confirm").mockReturnValue(true);
    vi.mocked(api.deleteApprovedAnswer).mockResolvedValue();
    render(<ReusableAnswersTable answers={[answer]} onChange={vi.fn()} />);
    const remove = screen.getByRole("button", { name: "Remove Answer" });
    expect(remove).toHaveClass("link-action--destructive");
    await userEvent.click(remove);
    expect(api.deleteApprovedAnswer).toHaveBeenCalledWith(1);
  });
});

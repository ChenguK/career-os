import { render, screen } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import QuestionsPage from "./QuestionsPage";
import { getApprovedAnswers } from "../answers/api/approvedAnswersApi";
vi.mock("../answers/api/approvedAnswersApi", () => ({ getApprovedAnswers: vi.fn(), updateApprovedAnswer: vi.fn(), deleteApprovedAnswer: vi.fn() }));
const reusable = { id: 1, canonicalKey: "portfolio", representativeQuestion: "Portfolio URL?", answerType: "TEXT", textValue: "https://example.test", booleanValue: null, numberValue: null, classification: "VERIFIED_REUSABLE", reusable: true, userApproved: true, approvedAt: "2026-09-01T00:00:00Z", lastUsedAt: null, answerSource: "MANUAL", profileField: null, authorityAvailable: true, effectiveReusable: true, resolvedTextValue: null, resolvedBooleanValue: null, resolvedNumberValue: null, resolvedCurrency: null, notes: null, firstFoundOn: "Corporate Tools", createdAt: "2026-09-01T00:00:00Z", updatedAt: "2026-09-01T00:00:00Z" } as const;
describe("QuestionsPage", () => {
  beforeEach(() => {vi.clearAllMocks();window.history.replaceState({},"","/");vi.mocked(getApprovedAnswers).mockReset();});
  it("is only the durable reusable answer library", async () => {
    vi.mocked(getApprovedAnswers).mockResolvedValue([reusable]); render(<QuestionsPage/>);
    expect(await screen.findByText("Portfolio URL?")).toBeVisible(); expect(screen.getByText("Corporate Tools")).toBeVisible();
    expect(screen.queryByLabelText(/^Application/)).not.toBeInTheDocument();
    expect(screen.queryByText(/Preparation Plan|Question Preparation Tools|Add manual question/i)).not.toBeInTheDocument();
  });
  it("keeps active durable knowledge visible even when automatic reuse is restricted", async () => {
    vi.mocked(getApprovedAnswers).mockResolvedValue([{...reusable,id:2,effectiveReusable:false,representativeQuestion:"Minimum salary expectation?"},reusable]); render(<QuestionsPage/>);
    expect(await screen.findByText("Minimum salary expectation?")).toBeVisible();
    expect(screen.getByText("Portfolio URL?")).toBeVisible();
  });
});

import { describe, expect, it, vi } from "vitest";

import type { CareerOsClient } from "./backend/CareerOsClient.js";
import { isMainModule, requiresPreparationExecution, startWorker } from "./index.js";

describe("worker startup", () => {
  it("recognizes an entry path containing spaces as the main module", () => {
    expect(isMainModule(
      "file:///Users/example/GA%20Study%20Guides/career-os/careeros-worker/dist/index.js",
      "/Users/example/GA Study Guides/career-os/careeros-worker/dist/index.js",
    )).toBe(true);
  });

  it("starts safely idle without an assigned application", async () => {
    await expect(startWorker({})).resolves.toBe("idle");
  });

  it("skips preparation execution only for an explicitly completed review continuation",()=>{
    expect(requiresPreparationExecution({CAREEROS_SUPERVISED_CONTINUATION:"true"})).toBe(true);
    expect(requiresPreparationExecution({CAREEROS_SUPERVISED_CONTINUATION:"true",CAREEROS_COMPLETED_REVIEW_CONTINUATION:"true"})).toBe(false);
  });

  it("validates application identity before starting", async () => {
    await expect(startWorker({ CAREEROS_APPLICATION_ID: "invalid" }))
      .rejects.toThrow("positive integer");
  });

  it("validates batch identity before starting", async () => {
    await expect(startWorker({ CAREEROS_BATCH_ID: "invalid" }))
      .rejects.toThrow("CAREEROS_BATCH_ID must be a positive integer");
  });

  it("rejects partial execution identity before worker execution",async()=>{
    await expect(startWorker({CAREEROS_APPLICATION_ID:"12",CAREEROS_SESSION_ID:"7"}))
      .rejects.toThrow("incomplete or invalid");
  });

  it("rejects partial upload identity before constructing dependencies",async()=>{
    await expect(startWorker({CAREEROS_APPLICATION_ID:"12",CAREEROS_MATERIAL_UPLOAD_AUTHORIZATION_ID:"9"}))
      .rejects.toThrow("upload execution identity is incomplete");
  });

  it("runs an assigned application through injected worker dependencies", async () => {
    const client = {
      getPreparation: vi.fn().mockResolvedValue({
        capability: "INSPECTION",
        session: { id: 7, applicationId: 12, state: "INITIALIZED",
          normalizedFormUrl: "https://jobs.ashbyhq.com/acme/job-1" },
      }),
      getAutomation: vi.fn().mockResolvedValue({ state: "APPROVED_FOR_PREP",
        submissionMode: "PREPARE_ONLY" }),
      getLock: vi.fn().mockResolvedValue({ lockState: "NOT_SUBMITTED" }),
      markOpening: vi.fn(), markCollectingQuestions: vi.fn(),
      recordObservations: vi.fn(), markFailed: vi.fn(),
    } as unknown as CareerOsClient;
    const adapter = {
      provider: "ASHBY", canHandle: vi.fn().mockReturnValue(true),
      openApplicationForm: vi.fn(), inspectIdentity: vi.fn().mockResolvedValue({
        normalizedFormUrl: "https://jobs.ashbyhq.com/acme/job-1",
        externalRequisitionId: "job-1", externalFormKey: "ashby:acme:job-1" }),
      collectObservation: vi.fn().mockResolvedValue({ questions: [{ externalQuestionId: "email",
        questionText: "Email", answerType: "TEXT", required: true,
        pageKey: "application", displayOrder: 0, options: [] }], materialRequirements: [] }),
    };
    const page = { goto: vi.fn(), url: () => "https://jobs.ashbyhq.com/acme/job-1" };
    const context = { route: vi.fn(), newPage: vi.fn().mockResolvedValue(page), close: vi.fn() };
    const browser = { newContext: vi.fn().mockResolvedValue(context), close: vi.fn() };

    await expect(startWorker({ CAREEROS_APPLICATION_ID: "12" }, {
      client, adapters: [adapter], launchBrowser: async () => browser as never,
    })).resolves.toBe("completed");
  });
});

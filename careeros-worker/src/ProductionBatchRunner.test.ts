import { describe, expect, it, vi } from "vitest";
import type { CareerOsClient } from "./backend/CareerOsClient.js";
import { HttpBatchQueue, ProductionApplicationWorkflow } from "./ProductionBatchRunner.js";
import type { WorkerDependencies } from "./worker.js";

function dependencies(client: Partial<CareerOsClient>): WorkerDependencies {
  return { client: client as CareerOsClient, adapters: [], launchBrowser: vi.fn() as never };
}

describe("production batch workflow", () => {
  it("ends cleanly when the backend pauses after all remaining items become Human Review", async () => {
    const request = vi.fn()
      .mockResolvedValueOnce(new Response("{}", { status: 400 }))
      .mockResolvedValueOnce(new Response(JSON.stringify({ state: "PAUSED" }), { status: 200 }));
    await expect(new HttpBatchQueue("http://localhost", request).claimNext(1)).resolves.toBeNull();
    expect(request).toHaveBeenCalledTimes(2);
  });

  it("queues existing final-review work without contacting the provider", async () => {
    const client = {
      getPreparation: vi.fn().mockResolvedValue({ capability: "READY_FOR_REVIEW", session: { id: 718, applicationId: 410, state: "READY_FOR_REVIEW", normalizedFormUrl: "https://jobs.ashbyhq.com/luminary/job" } }),
      getAutomation: vi.fn().mockResolvedValue({ state: "APPROVED_FOR_PREP", submissionMode: "PREPARE_ONLY" }),
      initializePreparation: vi.fn(),
    };
    const result = await new ProductionApplicationWorkflow(dependencies(client)).process(410);
    expect(result).toEqual(expect.objectContaining({ state: "WAITING_FOR_HUMAN", compactReason: "REVIEW" }));
    expect(client.initializePreparation).not.toHaveBeenCalled();
  });

  it("does not retry an existing failed preparation session", async () => {
    const client = {
      getPreparation: vi.fn().mockResolvedValue({ capability: "INSPECTION", session: { id: 2, applicationId: 8, state: "FAILED", normalizedFormUrl: "https://jobs.ashbyhq.com/simpleclosure/job" } }),
      getAutomation: vi.fn().mockResolvedValue({ state: "APPROVED_FOR_PREP", submissionMode: "PREPARE_ONLY" }),
      initializePreparation: vi.fn(),
    };
    const result = await new ProductionApplicationWorkflow(dependencies(client)).process(8);
    expect(result).toEqual(expect.objectContaining({ state: "FAILED", resultCode: "PREPARATION_SESSION_FAILED" }));
    expect(client.initializePreparation).not.toHaveBeenCalled();
  });
});

import { describe, expect, it, vi } from "vitest";

import type { AshbyAdapter } from "../adapters/AshbyAdapter.js";
import type { CareerOsClient } from "../backend/CareerOsClient.js";
import { runAshbyIdentityDiagnostic } from "./runAshbyIdentityDiagnostic.js";

describe("runAshbyIdentityDiagnostic", () => {
  it("opens the form before diagnosis and always closes isolated browser resources", async () => {
    const url = "https://jobs.ashbyhq.com/acme/job";
    const page = { goto: vi.fn(), url: () => url,
      evaluate: vi.fn().mockRejectedValue(new Error("diagnostic failure")) };
    const context = { route: vi.fn(), newPage: vi.fn().mockResolvedValue(page), close: vi.fn() };
    const browser = { newContext: vi.fn().mockResolvedValue(context), close: vi.fn() };
    const adapter = { canHandle: vi.fn().mockReturnValue(true),
      openApplicationForm: vi.fn() } as unknown as AshbyAdapter;
    const client = { getPreparation: vi.fn().mockResolvedValue({ session: {
      normalizedFormUrl: url } }) } as unknown as Pick<CareerOsClient, "getPreparation">;

    await expect(runAshbyIdentityDiagnostic(9, ["_systemfield_email"],
      { client, adapter, launchBrowser: async () => browser as never }, { durationMs: 0 }))
      .rejects.toThrow("diagnostic failure");
    expect(adapter.openApplicationForm).toHaveBeenCalledWith(page);
    expect(page.evaluate).toHaveBeenCalledOnce();
    expect(context.close).toHaveBeenCalledOnce();
    expect(browser.close).toHaveBeenCalledOnce();
    expect(Object.keys(client)).toEqual(["getPreparation"]);
  });

  it("rejects non-Ashby targets before browser launch", async () => {
    const launchBrowser = vi.fn();
    const adapter = { canHandle: vi.fn().mockReturnValue(false) } as unknown as AshbyAdapter;
    const client = { getPreparation: vi.fn().mockResolvedValue({ session: {
      normalizedFormUrl: "https://example.test/job" } }) } as unknown as
      Pick<CareerOsClient, "getPreparation">;
    await expect(runAshbyIdentityDiagnostic(9, ["known"],
      { client, adapter, launchBrowser })).rejects.toThrow("not a supported Ashby URL");
    expect(launchBrowser).not.toHaveBeenCalled();
  });
});

import { readFile } from "node:fs/promises";
import { afterAll, beforeAll, describe, expect, it, vi } from "vitest";
import { chromium, type Browser } from "playwright";
import type { CareerOsClient } from "../backend/CareerOsClient.js";
import type { AtsAdapter, AtsCapabilities } from "./AtsAdapter.js";
import { AtsAdapterRegistry } from "./AtsAdapterRegistry.js";
import { GenericHtmlAdapter } from "./GenericHtmlAdapter.js";
import { AshbyAdapter } from "./AshbyAdapter.js";
import { GreenhouseAdapter } from "./GreenhouseAdapter.js";
import { CorporateToolsAdapter } from "./CorporateToolsAdapter.js";
import { runResumeUpload } from "../worker.js";

describe("provider capability architecture", () => {
  let browser: Browser;
  beforeAll(async () => { browser = await chromium.launch(); });
  afterAll(async () => { await browser.close(); });

  it("keeps provider protocol names out of generic orchestration", async () => {
    const source = await readFile(new URL("../worker.ts", import.meta.url), "utf8");
    expect(source).not.toContain("non-user-graphql");
    expect(source).not.toContain("ApiCreateFileUploadHandle");
    expect(source).not.toContain("ApiSetFormValueToFile");
    expect(source).not.toContain("jobs.ashbyhq.com");
    expect(source).not.toContain("ApiSubmitMultipleFormsAction");
    const submissionSource = await readFile(new URL("../submissionWorker.ts", import.meta.url), "utf8");
    expect(submissionSource).not.toContain("Ashby");
    expect(submissionSource).not.toContain("ApiSubmitMultipleFormsAction");
    expect(submissionSource).not.toContain("non-user-graphql");
    expect(submissionSource).not.toContain("FormSubmitSuccess");
  });

  it("uses explicit capability declarations at the adapter boundary", () => {
    const generic = new GenericHtmlAdapter();
    const registry = new AtsAdapterRegistry([generic]);
    const resolved = registry.resolve(new URL("https://careers.example.test/apply"));
    const field=registry.capability(resolved, "fieldPreparation");
    const upload=registry.capability(resolved, "singleFileUpload");
    const required=registry.capability(resolved,"requiredStateVerification");
    expect(field).toBe(generic);
    expect(upload).toBe(generic);
    expect(required).toBe(generic);
    expect(() => registry.capability(resolved, "submission")).toThrow("does not support submission");
    const specialized = new AshbyAdapter();
    expect(specialized.capabilities.singleFileUpload).toBe(specialized);
    expect(specialized.capabilities.providerVerification).toBe(specialized);
    expect(specialized.capabilities.submission).toBe(specialized);
    const greenhouse = new GreenhouseAdapter();
    expect(greenhouse.capabilities.observation).toBe(greenhouse);
    expect(greenhouse.capabilities.fieldPreparation).toBe(greenhouse);
    expect(greenhouse.capabilities.singleFileUpload).toBe(greenhouse);
    expect(greenhouse.capabilities.submission).toBe(greenhouse);
    expect(greenhouse.capabilities.materialRetentionVerification).toBe(greenhouse);
    expect(greenhouse.capabilities.requiredStateVerification).toBe(greenhouse);
    expect(greenhouse.capabilities.readOnlyObservation).toBeUndefined();
  });

  it("composes explicitly compatible native capabilities without blind fallback", () => {
    const generic = new GenericHtmlAdapter();
    const specializedObservation = {
      openApplicationForm: vi.fn(), inspectIdentity: vi.fn(), collectObservation: vi.fn(),
    };
    const specializedVerification = { observeSingleFileInteraction: vi.fn() };
    const specialized: AtsAdapter = {
      provider: "SYNTHETIC_COMPOSED",
      canHandle: url => url.hostname === "composed.test",
      capabilities: { observation: specializedObservation, providerVerification: specializedVerification },
      standardsCompatibility: { fieldPreparation: "NATIVE_HTML", singleFileUpload: "NATIVE_HTML" },
    };
    const registry = new AtsAdapterRegistry([specialized, generic]);
    const resolved = registry.resolve(new URL("https://composed.test/apply"));
    expect(registry.capability(resolved, "observation")).toBe(specializedObservation);
    const field=registry.capability(resolved, "fieldPreparation");
    const upload=registry.capability(resolved, "singleFileUpload");
    expect(field).not.toBe(generic);
    expect(upload).not.toBe(generic);
    expect(registry.capability(resolved, "providerVerification")).toBe(specializedVerification);
    expect(() => registry.capability(resolved, "submission")).toThrow("does not support submission");
  });

  it("fails closed when specialized observation does not declare native compatibility", () => {
    const specialized: AtsAdapter = {
      provider: "SYNTHETIC_INCOMPATIBLE",
      canHandle: url => url.hostname === "incompatible.test",
      capabilities: { observation: {
        openApplicationForm: vi.fn(), inspectIdentity: vi.fn(), collectObservation: vi.fn(),
      } },
    };
    const registry = new AtsAdapterRegistry([specialized, new GenericHtmlAdapter()]);
    const resolved = registry.resolve(new URL("https://incompatible.test/apply"));
    expect(() => registry.capability(resolved, "fieldPreparation"))
      .toThrow("does not support fieldPreparation");
  });

  it("resolves Corporate Tools observation separately from declared native preparation capabilities", async () => {
    const corporate = new CorporateToolsAdapter();
    const generic = new GenericHtmlAdapter();
    const registry = new AtsAdapterRegistry([corporate, generic]);
    const resolved = registry.resolve(new URL("https://www.corporatetools.com/jobs/apply/?id=e0727cec-ee2b-4ee3-b876-55509774f64f"));
    expect(resolved.executionMode).toBe("HUMAN_FINALIZATION");
    expect(registry.capability(resolved, "observation")).toBe(corporate);
    const field=registry.capability(resolved, "fieldPreparation");
    const upload=registry.capability(resolved, "singleFileUpload");
    const required=registry.capability(resolved,"requiredStateVerification");
    expect(field).not.toBe(generic);
    expect(upload).not.toBe(generic);
    expect(upload).toBe(corporate);
    expect(required).not.toBe(generic);
    expect(registry.capability(resolved,"humanChallenge")).toBe(corporate);
    expect(() => registry.capability(resolved,"humanAnswerCapture")).toThrow("does not support humanAnswerCapture");
    expect(() => registry.capability(resolved, "providerVerification")).toThrow("does not support providerVerification");
    expect(() => registry.capability(resolved, "submission")).toThrow("does not support submission");

    const page = await browser.newPage();
    await page.setContent(`<form novalidate><label for="jobs-app-field-approved">Approved</label>
      <input id="jobs-app-field-approved"><label for="jobs-app-field-cover_letter">Cover letter</label>
      <input id="jobs-app-field-cover_letter" type="file" accept="application/pdf,.pdf"></form>`);
    await field.openApplicationForm(page);
    const result = await field.prepareFields(page, [{
      id: 71, externalId: "id:jobs-app-field-approved", canonicalKey: null, answerType: "TEXT",
      textValue: "sanitized approved value", booleanValue: null, numberValue: null,
      source: "PREPARATION_APPROVAL", sourceRecordId: 3063, sourceVerifiedAt: "2026-09-25T00:00:00Z",
    }]);
    expect(result[0]?.outcome).toBe("PREPARED");
    await upload.openApplicationForm(page);
    expect(await upload.inspectFileControl(page, "id:jobs-app-field-cover_letter")).toBe("EMPTY");
    await page.close();
  });

  it("registers Ashby, Greenhouse, synthetic REST, and Generic HTML without provider switches", () => {
    const synthetic: AtsAdapter = { provider: "SYNTHETIC_REST",
      canHandle: url => url.hostname === "synthetic.test", capabilities: { singleFileUpload: {
        openApplicationForm: async () => undefined, inspectFileControl: async () => "EMPTY",
        prepareSingleFile: async () => ({ result: { status: "FAILED_PROVIDER", interactionAttempted: false,
          safeMessage: "fixture" }, diagnostic: { outcome: "PROVIDER_STATE_INDETERMINATE", network: [],
          widget: { candidateCount: 1, enabled: true, attachmentPresent: false, removeControlPresent: false,
            replaceControlPresent: false, statusRolePresent: false, progressPresent: false,
            errorState: false, successState: false, additionalActionPresent: false }, timedOut: false,
          observationDurationMs: 0, pendingRequestCount: 0 } }),
      } } };
    const registry = new AtsAdapterRegistry([new AshbyAdapter(), new GreenhouseAdapter(), synthetic,
      new GenericHtmlAdapter()]);
    expect(registry.resolve(new URL("https://jobs.ashbyhq.com/acme/job")).provider).toBe("ASHBY");
    expect(registry.resolve(new URL("https://boards.greenhouse.io/acme/jobs/12345")).provider).toBe("GREENHOUSE");
    expect(registry.resolve(new URL("https://synthetic.test/apply")).provider).toBe("SYNTHETIC_REST");
    expect(registry.resolve(new URL("https://careers.example.test/apply")).provider).toBe("GENERIC_HTML");
  });

  it("prepares exact native controls and uploads through the generic fallback", async () => {
    const page = await browser.newPage();
    await page.setContent(`<form><label for="name">Name</label><input id="name">
      <select id="location"><option value="remote">Remote</option></select>
      <input name="choice" type="radio" value="yes"><input name="choice" type="radio" value="no">
      <input id="consent" type="checkbox">
      <label for="resume">Resume</label><input id="resume" type="file"></form>`);
    const generic = new GenericHtmlAdapter();
    const results = await generic.prepareFields(page, [{ id: 1, externalId: "id:name",
      canonicalKey: "full_name", answerType: "TEXT", textValue: "approved", booleanValue: null,
      numberValue: null, source: "PREPARATION_APPROVAL", sourceRecordId: 1,
      sourceVerifiedAt: "2026-08-25T00:00:00Z" }]);
    expect(results[0]?.outcome).toBe("PREPARED");
    expect(await page.locator("#name").inputValue()).toBe("approved");
    const common = { booleanValue: null, numberValue: null, source: "PREPARATION_APPROVAL" as const,
      sourceRecordId: 1, sourceVerifiedAt: "2026-08-25T00:00:00Z" };
    const native = await generic.prepareFields(page, [
      { id: 2, externalId: "id:location", canonicalKey: "location", answerType: "TEXT",
        textValue: "remote", ...common },
      { id: 3, externalId: "name:choice", canonicalKey: "choice", answerType: "TEXT",
        textValue: "yes", ...common },
      { id: 4, externalId: "id:consent", canonicalKey: "consent", answerType: "BOOLEAN",
        textValue: null, ...common, booleanValue: true },
    ]);
    expect(native.map(item => item.outcome)).toEqual(["PREPARED", "PREPARED", "PREPARED"]);
    expect(await page.locator("#location").inputValue()).toBe("remote");
    expect(await page.locator('input[name="choice"][value="yes"]').isChecked()).toBe(true);
    expect(await page.locator("#consent").isChecked()).toBe(true);
    expect(await generic.inspectFileControl(page, "id:resume")).toBe("EMPTY");
    const attempt = await generic.prepareSingleFile(page, "id:resume",
      { name: "fixture.pdf", mimeType: "application/pdf", buffer: Buffer.from("safe") });
    expect(attempt.result.interactionAttempted).toBe(true);
    expect(attempt.diagnostic.outcome).toBe("PROVIDER_STATE_INDETERMINATE");
    await page.close();
  });

  it("runs a different REST-style synthetic provider without changing core orchestration", async () => {
    const protocol: string[] = [];
    const diagnostic = { outcome: "PROVIDER_STATE_INDETERMINATE" as const, network: [],
      widget: { candidateCount: 1, enabled: true, attachmentPresent: false,
        removeControlPresent: false, replaceControlPresent: false, statusRolePresent: false,
        progressPresent: false, errorState: false, successState: false, additionalActionPresent: false },
      timedOut: false, observationDurationMs: 5, pendingRequestCount: 0 };
    const capabilities: AtsCapabilities = { singleFileUpload: {
      openApplicationForm: async () => { protocol.push("native-form"); },
      inspectFileControl: async () => "EMPTY",
      prepareSingleFile: async () => { protocol.push("fake-rest-put"); return { result: {
        status: "INTERACTION_COMPLETED_PENDING_PROVIDER_VERIFICATION", interactionAttempted: true,
        safeMessage: "pending" }, diagnostic }; },
    } };
    const adapter: AtsAdapter = { provider: "SYNTHETIC_REST", canHandle: url => url.hostname === "synthetic.test",
      capabilities };
    const contract = { applicationId: 12, sessionId: 33, authorizationId: 52, snapshotId: 40,
      snapshotFingerprint: "a".repeat(64), provider: "SYNTHETIC_REST",
      normalizedFormUrl: "https://synthetic.test/apply", externalId: "id:resume",
      expectedControlType: "FILE" as const, materialId: 1, materialType: "RESUME" as const,
      materialSize: 4, materialMimeType: "application/pdf", materialFilename: "fixture.pdf",
      byteCapability: "b".repeat(64), expiresAt: "2026-08-25T20:00:00Z",
      maximumUploadInteractions: 1 as const, uploadAuthorized: true as const,
      refillAuthorized: false as const, contextualAnswerAuthorized: false as const,
      submissionAuthorized: false as const, submissionMode: "PREPARE_ONLY" as const };
    const page = { goto: vi.fn(), url: () => contract.normalizedFormUrl };
    const context = { route: vi.fn(), newPage: vi.fn().mockResolvedValue(page), close: vi.fn() };
    const fakeBrowser = { newContext: vi.fn().mockResolvedValue(context), close: vi.fn() };
    const client = { getResumeUploadContract: vi.fn().mockResolvedValue(contract),
      getAuthorizedMaterial: vi.fn().mockResolvedValue(new Uint8Array([1, 2, 3, 4])),
      beginResumeUploadInteraction: vi.fn(), recordResumeUploadResult: vi.fn().mockResolvedValue({ resultId: 9 }),
      recordResumeUploadProviderVerification: vi.fn(), recordResumeUploadTriggerDiagnostic: vi.fn() } as unknown as CareerOsClient;
    await expect(runResumeUpload(12, { client, adapters: [adapter],
      launchBrowser: async () => fakeBrowser as never }, { sessionId: 33, authorizationId: 52 }))
      .resolves.toBe("SYNTHETIC_REST");
    expect(protocol).toEqual(["native-form", "fake-rest-put"]);
    expect(client.recordResumeUploadProviderVerification).toHaveBeenCalledWith(12, 9,
      expect.objectContaining({ outcome: "PROVIDER_STATE_INDETERMINATE" }));
    expect(client.recordResumeUploadTriggerDiagnostic).not.toHaveBeenCalled();
    expect(capabilities.submission).toBeUndefined();
  });
});

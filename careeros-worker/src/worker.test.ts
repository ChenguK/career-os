import { describe, expect, it, vi } from "vitest";

import type { AtsAdapter } from "./adapters/AtsAdapter.js";
import { AshbyFormOpeningError } from "./adapters/AshbyAdapter.js";
import type { CareerOsClient } from "./backend/CareerOsClient.js";
import { runApplication } from "./worker.js";

describe("runApplication", () => {
  it("inspects an initialized session and records observations before stopping", async () => {
    const formUrl = "https://jobs.ashbyhq.com/acme/job-1";
    const adapter: AtsAdapter = {
      provider: "ASHBY",
      canHandle: vi.fn().mockReturnValue(true),
      openApplicationForm: vi.fn(),
      inspectIdentity: vi.fn().mockResolvedValue({ normalizedFormUrl: formUrl,
        externalRequisitionId: "job-1", externalFormKey: "ashby:acme:job-1" }),
      collectObservation: vi.fn().mockResolvedValue({ questions: [{ externalQuestionId: "email",
        questionText: "Email", answerType: "TEXT", required: true,
        pageKey: "application", displayOrder: 0, options: [] }], materialRequirements: [] }),
      prepareFields: vi.fn(),
    };
    const page = { goto: vi.fn(), url: () => formUrl };
    const context = { route: vi.fn(), newPage: vi.fn().mockResolvedValue(page), close: vi.fn() };
    const browser = { newContext: vi.fn().mockResolvedValue(context), close: vi.fn() };
    const client = {
      getPreparation: vi.fn().mockResolvedValue({
        capability: "INSPECTION",
        session: { id: 7, applicationId: 12, state: "INITIALIZED",
          normalizedFormUrl: formUrl },
      }),
      getAutomation: vi.fn().mockResolvedValue({ state: "APPROVED_FOR_PREP",
        submissionMode: "PREPARE_ONLY" }),
      getLock: vi.fn().mockResolvedValue({ lockState: "NOT_SUBMITTED" }),
      markOpening: vi.fn(),
      markCollectingQuestions: vi.fn(),
      recordObservations: vi.fn(),
      markFailed: vi.fn(),
    } as unknown as CareerOsClient;

    await expect(runApplication(12, { client, adapters: [adapter],
      launchBrowser: async () => browser as never }))
      .resolves.toBe("ASHBY");

    expect(adapter.canHandle).toHaveBeenCalledTimes(2);
    expect(client.markOpening).toHaveBeenCalledWith(12, 7);
    expect(adapter.inspectIdentity).toHaveBeenCalledWith(page);
    expect(adapter.collectObservation).toHaveBeenCalledWith(page);
    expect(client.recordObservations).toHaveBeenCalledOnce();
    expect(context.close).toHaveBeenCalledOnce();
    expect(browser.close).toHaveBeenCalledOnce();
  });

  it("prepares only backend-approved plan fields and records every outcome", async () => {
    const results = [{ planItemId: 1, outcome: "PREPARED" as const,
      safeMessage: null, preparedAt: "2026-08-18T20:00:00Z" }];
    const adapter: AtsAdapter = { provider: "ASHBY", canHandle: () => true,
      openApplicationForm: vi.fn(), inspectIdentity: vi.fn(), collectObservation: vi.fn(),
      prepareFields: vi.fn().mockResolvedValue(results) };
    const page = { goto: vi.fn(), url: () => "https://jobs.ashbyhq.com/acme/1" };
    const browser = { newPage: vi.fn().mockResolvedValue(page), close: vi.fn() };
    const fields = [{ id: 1, externalId: "_systemfield_name", canonicalKey: "first_name", answerType: "TEXT" as const,
        textValue: "Ada", booleanValue: null, numberValue: null,
        source: "PREPARATION_APPROVAL" as const, sourceRecordId: 3,
        sourceVerifiedAt: "2026-08-18T18:00:00Z" }];
    const hash="a".repeat(64);
    const contract={applicationId:12,sessionId:7,preparationApprovalId:3,
      approvalVersion:1,schemaVersion:"1",planHash:hash,snapshotId:5,
      snapshotFingerprint:"b".repeat(64),normalizedFormUrl:"https://jobs.ashbyhq.com/acme/1",
      authorizedAt:"2026-08-18T19:00:00Z",fields,
      intentionallyUnmappedOptionalIds:["optional-contextual"],
      materials:[{externalId:"resume",required:true,materialId:8,materialType:"RESUME",
        fileSize:1200,materialUpdatedAt:"2026-08-18T18:00:00Z"}],
      uploadAuthorized:false as const,submissionMode:"PREPARE_ONLY" as const};
    const client = { getPreparation: vi.fn().mockResolvedValue({ capability: "FIELD_PREPARATION",
      session: { id: 7, applicationId: 12, state: "PREPARING_FIELDS",
        normalizedFormUrl: "https://jobs.ashbyhq.com/acme/1" } }),
      resumeWithApproval: vi.fn().mockResolvedValue(contract), recordFieldResults: vi.fn() } as unknown as CareerOsClient;

    await runApplication(12,{client,adapters:[adapter],launchBrowser:async()=>browser as never},
      {sessionId:7,preparationApprovalId:3,planHash:hash});
    expect(adapter.prepareFields).toHaveBeenCalledWith(page,fields);
    expect(client.recordFieldResults).toHaveBeenCalledWith(12,7,results);
    expect(browser.close).toHaveBeenCalledOnce();
  });

  it("does not automatically resume a paused session", async () => {
    const adapter: AtsAdapter = { provider: "ASHBY", canHandle: () => true,
      openApplicationForm: vi.fn(), inspectIdentity: vi.fn(), collectObservation: vi.fn(), prepareFields: vi.fn() };
    const client = { getPreparation: vi.fn().mockResolvedValue({ capability: "FIELD_PREPARATION",
      session: { id: 7, applicationId: 12, state: "WAITING_FOR_USER",
        normalizedFormUrl: "https://jobs.ashbyhq.com/acme/1", checkpoint: "field:email" } }) } as unknown as CareerOsClient;
    await expect(runApplication(12,{client,adapters:[adapter]}))
      .rejects.toThrow("requires session, approval, and plan hash");
    expect(adapter.prepareFields).not.toHaveBeenCalled();
  });

  it("does not construct an adapter or launch a browser when the approval gate refuses", async()=>{
    const createAdapters=vi.fn();const launchBrowser=vi.fn();
    const client={getPreparation:vi.fn().mockResolvedValue({capability:"FIELD_PREPARATION",
      session:{id:7,applicationId:12,state:"WAITING_FOR_USER",
        normalizedFormUrl:"https://jobs.ashbyhq.com/acme/1"}}),
      resumeWithApproval:vi.fn().mockRejectedValue(new Error("Preparation approval is stale"))} as unknown as CareerOsClient;
    await expect(runApplication(12,{client,createAdapters,launchBrowser},
      {sessionId:7,preparationApprovalId:3,planHash:"a".repeat(64)}))
      .rejects.toThrow("stale");
    expect(createAdapters).not.toHaveBeenCalled();expect(launchBrowser).not.toHaveBeenCalled();
  });

  it("rejects an approved field contract without frozen ATS external identity", async()=>{
    const createAdapters=vi.fn();const launchBrowser=vi.fn();const hash="a".repeat(64);
    const contract={applicationId:12,sessionId:7,preparationApprovalId:3,
      approvalVersion:1,schemaVersion:"1",planHash:hash,snapshotId:5,
      snapshotFingerprint:"b".repeat(64),normalizedFormUrl:"https://jobs.ashbyhq.com/acme/1",
      authorizedAt:"2026-08-18T19:00:00Z",fields:[{id:1,externalId:"",canonicalKey:"full_name",
        answerType:"TEXT" as const,textValue:"Ada",booleanValue:null,numberValue:null,
        source:"PREPARATION_APPROVAL" as const,sourceRecordId:3,
        sourceVerifiedAt:"2026-08-18T18:00:00Z"}],intentionallyUnmappedOptionalIds:[],
      materials:[],uploadAuthorized:false as const,submissionMode:"PREPARE_ONLY" as const};
    const client={getPreparation:vi.fn().mockResolvedValue({capability:"FIELD_PREPARATION",
      session:{id:7,applicationId:12,state:"WAITING_FOR_USER",
        normalizedFormUrl:"https://jobs.ashbyhq.com/acme/1"}}),
      resumeWithApproval:vi.fn().mockResolvedValue(contract)} as unknown as CareerOsClient;
    await expect(runApplication(12,{client,createAdapters,launchBrowser},
      {sessionId:7,preparationApprovalId:3,planHash:hash}))
      .rejects.toThrow("contract is incomplete");
    expect(createAdapters).not.toHaveBeenCalled();expect(launchBrowser).not.toHaveBeenCalled();
  });

  it("revalidates lock and automation before browser launch", async () => {
    const launchBrowser = vi.fn();
    const adapter: AtsAdapter = { provider: "ASHBY", canHandle: () => true,
      openApplicationForm: vi.fn(), inspectIdentity: vi.fn(), collectObservation: vi.fn(),
      prepareFields: vi.fn() };
    const client = { getPreparation: vi.fn().mockResolvedValue({ capability: "INSPECTION",
      session: { id: 7, applicationId: 12, state: "INITIALIZED",
        normalizedFormUrl: "https://jobs.ashbyhq.com/acme/1" } }),
      getAutomation: vi.fn().mockResolvedValue({ state: "APPROVED_FOR_PREP" }),
      getLock: vi.fn().mockResolvedValue({ lockState: "SUBMITTED" }),
      markOpening: vi.fn() } as unknown as CareerOsClient;
    await expect(runApplication(12, { client, adapters: [adapter], launchBrowser }))
      .rejects.toThrow("lock does not permit");
    expect(client.markOpening).not.toHaveBeenCalled();
    expect(launchBrowser).not.toHaveBeenCalled();
  });

  it("revalidates lock after opening the form and before inspection", async () => {
    const url = "https://jobs.ashbyhq.com/acme/1";
    const adapter: AtsAdapter = { provider: "ASHBY", canHandle: () => true,
      openApplicationForm: vi.fn(), inspectIdentity: vi.fn(), collectObservation: vi.fn(),
      prepareFields: vi.fn() };
    const page = { goto: vi.fn(), url: () => url };
    const context = { route: vi.fn(), newPage: vi.fn().mockResolvedValue(page), close: vi.fn() };
    const browser = { newContext: vi.fn().mockResolvedValue(context), close: vi.fn() };
    const client = { getPreparation: vi.fn().mockResolvedValue({ capability: "INSPECTION",
      session: { id: 7, applicationId: 12, state: "INITIALIZED", normalizedFormUrl: url } }),
      getAutomation: vi.fn().mockResolvedValue({ state: "APPROVED_FOR_PREP" }),
      getLock: vi.fn().mockResolvedValueOnce({ lockState: "NOT_SUBMITTED" })
        .mockResolvedValueOnce({ lockState: "SUBMITTED" }),
      markOpening: vi.fn(), markFailed: vi.fn(),
    } as unknown as CareerOsClient;

    await expect(runApplication(12, { client, adapters: [adapter],
      launchBrowser: async () => browser as never })).rejects.toThrow("inspection failed");
    expect(adapter.openApplicationForm).toHaveBeenCalledOnce();
    expect(adapter.inspectIdentity).not.toHaveBeenCalled();
    expect(client.markFailed).toHaveBeenCalledWith(12, 7,
      "Application form inspection could not be completed", true, null);
    expect(context.close).toHaveBeenCalledOnce();
    expect(browser.close).toHaveBeenCalledOnce();
  });

  it("records a safe failure and closes context and browser", async () => {
    const url = "https://jobs.ashbyhq.com/acme/1";
    const adapter: AtsAdapter = { provider: "ASHBY", canHandle: () => true,
      openApplicationForm: vi.fn(), inspectIdentity: vi.fn().mockResolvedValue({
        normalizedFormUrl: url, externalRequisitionId: "1", externalFormKey: "ashby:acme:1" }),
      collectObservation: vi.fn().mockRejectedValue(new Error("private DOM detail")),
      prepareFields: vi.fn() };
    const page = { goto: vi.fn(), url: () => url };
    const context = { route: vi.fn(), newPage: vi.fn().mockResolvedValue(page), close: vi.fn() };
    const browser = { newContext: vi.fn().mockResolvedValue(context), close: vi.fn() };
    const client = { getPreparation: vi.fn().mockResolvedValue({ capability: "INSPECTION",
      session: { id: 7, applicationId: 12, state: "INITIALIZED", normalizedFormUrl: url } }),
      getAutomation: vi.fn().mockResolvedValue({ state: "APPROVED_FOR_PREP" }),
      getLock: vi.fn().mockResolvedValue({ lockState: "NOT_SUBMITTED" }),
      markOpening: vi.fn(), markCollectingQuestions: vi.fn(), markFailed: vi.fn(),
    } as unknown as CareerOsClient;
    await expect(runApplication(12, { client, adapters: [adapter],
      launchBrowser: async () => browser as never })).rejects.toThrow("inspection failed");
    expect(client.markFailed).toHaveBeenCalledWith(12, 7,
      "Application form inspection could not be completed", true, null);
    expect(context.close).toHaveBeenCalledOnce();
    expect(browser.close).toHaveBeenCalledOnce();
  });

  it("classifies trusted observation persistence failures without exposing details", async () => {
    const url = "https://jobs.ashbyhq.com/acme/1";
    const adapter: AtsAdapter = { provider: "ASHBY", canHandle: () => true,
      openApplicationForm: vi.fn(), inspectIdentity: vi.fn().mockResolvedValue({
        normalizedFormUrl: url, externalRequisitionId: "1", externalFormKey: "ashby:acme:1" }),
      collectObservation: vi.fn().mockResolvedValue({ questions: [], materialRequirements: [] }),
      prepareFields: vi.fn() };
    const page = { goto: vi.fn(), url: () => url };
    const context = { route: vi.fn(), newPage: vi.fn().mockResolvedValue(page), close: vi.fn() };
    const browser = { newContext: vi.fn().mockResolvedValue(context), close: vi.fn() };
    const client = { getPreparation: vi.fn().mockResolvedValue({ capability: "INSPECTION",
      session: { id: 7, applicationId: 12, state: "INITIALIZED", normalizedFormUrl: url } }),
      getAutomation: vi.fn().mockResolvedValue({ state: "APPROVED_FOR_PREP" }),
      getLock: vi.fn().mockResolvedValue({ lockState: "NOT_SUBMITTED" }),
      markOpening: vi.fn(), markCollectingQuestions: vi.fn(),
      recordObservations: vi.fn().mockRejectedValue(new Error("private database detail")),
      markFailed: vi.fn(),
    } as unknown as CareerOsClient;

    await expect(runApplication(12, { client, adapters: [adapter],
      launchBrowser: async () => browser as never })).rejects.toThrow("inspection failed");
    expect(client.markFailed).toHaveBeenCalledWith(12, 7,
      "Application form observation could not be saved.", true,
      "ASHBY_OBSERVATION_PERSIST_FAILED");
    expect(context.close).toHaveBeenCalledOnce();
    expect(browser.close).toHaveBeenCalledOnce();
  });

  it("records the stable Ashby opening failure safely and keeps it retryable", async () => {
    const url = "https://jobs.ashbyhq.com/acme/1";
    const adapter: AtsAdapter = { provider: "ASHBY", canHandle: () => true,
      openApplicationForm: vi.fn().mockRejectedValue(
        new AshbyFormOpeningError("ASHBY_FORM_ENTRY_NOT_FOUND")),
      inspectIdentity: vi.fn(), collectObservation: vi.fn(), prepareFields: vi.fn() };
    const page = { goto: vi.fn(), url: () => url };
    const context = { route: vi.fn(), newPage: vi.fn().mockResolvedValue(page), close: vi.fn() };
    const browser = { newContext: vi.fn().mockResolvedValue(context), close: vi.fn() };
    const client = { getPreparation: vi.fn().mockResolvedValue({ capability: "INSPECTION",
      session: { id: 7, applicationId: 12, state: "INITIALIZED", normalizedFormUrl: url } }),
      getAutomation: vi.fn().mockResolvedValue({ state: "APPROVED_FOR_PREP" }),
      getLock: vi.fn().mockResolvedValue({ lockState: "NOT_SUBMITTED" }),
      markOpening: vi.fn(), markFailed: vi.fn(),
    } as unknown as CareerOsClient;

    await expect(runApplication(12, { client, adapters: [adapter],
      launchBrowser: async () => browser as never })).rejects.toThrow("inspection failed");
    expect(client.markFailed).toHaveBeenCalledWith(12, 7,
      "The Ashby application form could not be opened.", true,
      "ASHBY_FORM_ENTRY_NOT_FOUND");
    expect(adapter.inspectIdentity).not.toHaveBeenCalled();
    expect(context.close).toHaveBeenCalledOnce();
    expect(browser.close).toHaveBeenCalledOnce();
  });
});

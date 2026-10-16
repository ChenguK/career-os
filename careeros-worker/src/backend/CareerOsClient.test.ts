import { afterEach, describe, expect, it, vi } from "vitest";

import { CareerOsClient } from "./CareerOsClient.js";

describe("CareerOsClient", () => {
  it("sends the recovery worker protocol during acknowledgement",async()=>{const request=vi.fn().mockResolvedValue(new Response(JSON.stringify({}),{status:200,headers:{"Content-Type":"application/json"}}));await new CareerOsClient("http://local",request).acknowledgeRecoveryDispatch("dispatch","worker");expect(JSON.parse(request.mock.calls[0]![1]!.body as string)).toEqual({identity:"worker",workerProtocolVersion:"schema78-recovery-v2"});});
  it('diagnostic writes consume 204 and preserve only allowlisted backend reason',async()=>{
    const client=new CareerOsClient('http://local',vi.fn().mockResolvedValue(new Response(null,{status:204})));
    await expect(client.recordObservationProgress(1,2,{provider:'ASHBY',phase:'FORM_DISCOVERY',operation:'FORM_DISCOVERY',formDiscovered:false,collectionBegan:false,controlCount:null,normalizationBegan:false,persistenceBegan:false,persistenceCompleted:false,providerMutated:false,observedAt:new Date().toISOString()})).resolves.toBeUndefined();
    const rejected=new CareerOsClient('http://local',vi.fn().mockResolvedValue(new Response(JSON.stringify({message:'private details',observationFailureReason:'DATABASE_VALUE_TOO_LONG'}),{status:500})));
    await expect(rejected.getPreparation(1)).rejects.toMatchObject({status:500,observationFailureReason:'DATABASE_VALUE_TOO_LONG'});
  });
  afterEach(() => vi.restoreAllMocks());

  it("communicates only through scoped preparation APIs", async () => {
    const request = vi.fn().mockImplementation(async () => new Response(
      JSON.stringify({ capability: "INSPECTION", session: null }),
      { status: 200, headers: { "Content-Type": "application/json" } },
    ));
    const client = new CareerOsClient("http://127.0.0.1:8080/", request);

    await client.getPreparation(12);
    await client.resumeWithApproval(12,{sessionId:7,preparationApprovalId:4,planHash:"a".repeat(64)});
    await client.beginPreparationExecution(12,{applicationId:12,sessionId:7,preparationApprovalId:4,
      executionAuthorizationId:5,approvedFieldPlanId:6,approvalVersion:1,schemaVersion:"1",
      planHash:"a".repeat(64),snapshotId:3,snapshotFingerprint:"b".repeat(64),
      normalizedFormUrl:"https://jobs.ashbyhq.com/acme/job-1",authorizedAt:"2026-08-18T20:00:00Z",
      expiresAt:"2099-01-01T00:00:00Z",authorizationStatus:"CURRENT",expectedExecutableFieldCount:0,
      fields:[],intentionallyUnmappedOptionalIds:[],materials:[],uploadAuthorized:false,submissionMode:"PREPARE_ONLY"});
    await client.markOpening(12, 7);
    await client.markCollectingQuestions(12, 7);
    await client.recordObservations(12, 7, {
      normalizedFormUrl: "https://jobs.ashbyhq.com/acme/job-1",
      externalRequisitionId: "job-1", externalFormKey: "ashby:acme:job-1",
    }, [{ externalQuestionId: "yes-no-id", questionText: "Can you travel?",
      answerType: "BOOLEAN", required: false, pageKey: "application", displayOrder: 0,
      options: [
        { externalOptionId: "true", value: "Yes", label: "Yes", displayOrder: 0 },
        { externalOptionId: "false", value: "No", label: "No", displayOrder: 1 },
      ] }, { externalQuestionId: "availability", questionText: "Availability",
        answerType: "SINGLE_SELECT", required: false, pageKey: "application", displayOrder: 1,
        options: [
          { externalOptionId: "available-yes", value: "Yes", label: "Yes", displayOrder: 0 },
          { externalOptionId: "available-no", value: "No", label: "No", displayOrder: 1 },
        ] }], [{ externalFieldId: "_systemfield_resume", materialType: "RESUME",
      label: "Resume", required: true, acceptTypes: ".pdf", displayOrder: 0,
      pageKey: "application" }]);
    await client.markFailed(12, 7, "Inspection failed", true,
      "ASHBY_APPLICATION_ROOT_NOT_FOUND");
    await client.createFieldPlan(12, 7);
    await client.recordFieldResults(12, 7, [{ planItemId: 1,
      outcome: "SKIPPED", safeMessage: "Not present", preparedAt: null }]);
    await client.completeFieldPreparation(12,{applicationId:12,sessionId:7,preparationApprovalId:4,
      executionAuthorizationId:5,approvedFieldPlanId:6,approvalVersion:1,schemaVersion:"1",
      planHash:"a".repeat(64),snapshotId:3,snapshotFingerprint:"b".repeat(64),
      normalizedFormUrl:"https://jobs.ashbyhq.com/acme/job-1",authorizedAt:"2026-08-18T20:00:00Z",expiresAt:"2099-01-01T00:00:00Z",authorizationStatus:"CURRENT",
      expectedExecutableFieldCount:0,fields:[],intentionallyUnmappedOptionalIds:[],materials:[],
      uploadAuthorized:false,submissionMode:"PREPARE_ONLY"});
    await client.pause(12, 7, { currentPage: "application",
      currentQuestion: "email", checkpoint: "field:email", snapshotHash: null });
    await client.createReview(12, 7, [{ reference: "reviews/7/page-1.png",
      pageKey: "application", capturedAt: "2026-08-18T20:00:00Z" }]);

    expect(request.mock.calls.map(([url]) => url)).toEqual([
      "http://127.0.0.1:8080/api/applications/12/preparation",
      "http://127.0.0.1:8080/api/applications/12/preparation/resume",
      "http://127.0.0.1:8080/api/applications/12/preparation/execution-authorizations/5/begin",
      "http://127.0.0.1:8080/api/applications/12/preparation/sessions/7/opening",
      "http://127.0.0.1:8080/api/applications/12/preparation/sessions/7/collecting-questions",
      "http://127.0.0.1:8080/api/applications/12/preparation/sessions/7/observations",
      "http://127.0.0.1:8080/api/applications/12/preparation/sessions/7/failed",
      "http://127.0.0.1:8080/api/applications/12/preparation/sessions/7/field-plan",
      "http://127.0.0.1:8080/api/applications/12/preparation/sessions/7/field-results",
      "http://127.0.0.1:8080/api/applications/12/preparation/sessions/7/field-plan/6/completion",
      "http://127.0.0.1:8080/api/applications/12/preparation/sessions/7/pause",
      "http://127.0.0.1:8080/api/applications/12/preparation/sessions/7/review",
    ]);
    expect(request.mock.calls[5][1]).toEqual(expect.objectContaining({
      method: "POST", body: JSON.stringify({
        identity: { normalizedFormUrl: "https://jobs.ashbyhq.com/acme/job-1",
          externalRequisitionId: "job-1", externalFormKey: "ashby:acme:job-1" },
        questions: [{ externalQuestionId: "yes-no-id", questionText: "Can you travel?",
          answerType: "BOOLEAN", required: false, pageKey: "application", displayOrder: 0,
          options: [
            { externalOptionId: "true", value: "Yes", label: "Yes", displayOrder: 0 },
            { externalOptionId: "false", value: "No", label: "No", displayOrder: 1 },
          ] }, { externalQuestionId: "availability", questionText: "Availability",
            answerType: "SINGLE_SELECT", required: false, pageKey: "application", displayOrder: 1,
            options: [
              { externalOptionId: "available-yes", value: "Yes", label: "Yes", displayOrder: 0 },
              { externalOptionId: "available-no", value: "No", label: "No", displayOrder: 1 },
            ] }],
        materialRequirements: [{ externalFieldId: "_systemfield_resume",
          materialType: "RESUME", label: "Resume", required: true,
          acceptTypes: ".pdf", displayOrder: 0, pageKey: "application" }],
      }),
    }));
    expect(request.mock.calls[6][1]).toEqual(expect.objectContaining({
      body: JSON.stringify({ safeUserMessage: "Inspection failed", retryable: true,
        failureCode: "ASHBY_APPLICATION_ROOT_NOT_FOUND" }),
    }));
  });

  it("returns safe backend failures", async () => {
    const request = vi.fn().mockResolvedValue(new Response(
      JSON.stringify({ message: "Session is stale" }),
      { status: 409, headers: { "Content-Type": "application/json" } },
    ));
    await expect(new CareerOsClient("http://localhost", request)
      .getPreparation(1)).rejects.toThrow("Session is stale");
  });

  it("records provider-neutral preparation execution boundaries through worker-owned APIs",async()=>{
    const request=vi.fn().mockImplementation(async()=>new Response(JSON.stringify({attemptId:9}),
      {status:200,headers:{"Content-Type":"application/json"}}));
    const client=new CareerOsClient("http://localhost",request);
    const contract={applicationId:12,sessionId:7,preparationApprovalId:4,executionAuthorizationId:5,
      approvedFieldPlanId:6,approvalVersion:1,schemaVersion:"1",planHash:"a".repeat(64),snapshotId:3,
      snapshotFingerprint:"b".repeat(64),normalizedFormUrl:"https://example.test/form",
      authorizedAt:"2026-08-18T20:00:00Z",expiresAt:"2099-01-01T00:00:00Z",authorizationStatus:"CURRENT" as const,
      expectedExecutableFieldCount:0,fields:[],intentionallyUnmappedOptionalIds:[],materials:[],
      uploadAuthorized:false as const,submissionMode:"PREPARE_ONLY" as const};
    await client.startPreparationExecutionAttempt(12,contract);
    await client.markPreparationLocalExecutionStage(12,5,9,"ADAPTER_RESOLUTION");
    await client.markPreparationProviderStarted(12,5,9);
    await client.finishPreparationExecutionAttempt(12,5,9,"FAILED_AFTER_PROVIDER","BOUNDED_FAILURE");
    expect(request.mock.calls.map(([url])=>url)).toEqual([
      "http://localhost/api/applications/12/preparation/execution-authorizations/5/attempts",
      "http://localhost/api/applications/12/preparation/execution-authorizations/5/attempts/9/local-stages/ADAPTER_RESOLUTION",
      "http://localhost/api/applications/12/preparation/execution-authorizations/5/attempts/9/provider-start",
      "http://localhost/api/applications/12/preparation/execution-authorizations/5/attempts/9/terminal",
    ]);
    expect(request.mock.calls[3]?.[1]).toEqual(expect.objectContaining({body:JSON.stringify({
      status:"FAILED_AFTER_PROVIDER",safeFailureClassification:"BOUNDED_FAILURE",
      failedStage:null,sanitizedErrorCode:null})}));
  });

  it("retries only the idempotent provider-verification POST with the identical request",async()=>{
    const request=vi.fn().mockResolvedValueOnce(new Response("unavailable",{status:503}))
      .mockResolvedValueOnce(new Response(JSON.stringify({id:81}),{status:200,headers:{"Content-Type":"application/json"}}));
    const client=new CareerOsClient("http://localhost",request);
    const verification={verificationKey:"a".repeat(64),outcome:"PROVIDER_PROCESSING_TIMEOUT" as const,
      observedAt:"2026-08-24T20:00:00Z",evidence:{relevantRequestCount:1,pendingRequestCount:1,
        completedRequestCount:0,failedRequestCount:0,timedOut:true,observationDurationMs:100,
        widget:{candidateCount:1,attachmentPresent:false,removeControlPresent:false,
          replaceControlPresent:false,statusRolePresent:true,progressPresent:true,errorState:false,
          successState:false,additionalActionPresent:false}}};
    await expect(client.recordResumeUploadProviderVerification(9,7,verification)).resolves.toEqual({id:81});
    expect(request).toHaveBeenCalledTimes(2);expect(request.mock.calls[0]).toEqual(request.mock.calls[1]);
  });

  it("retries only the idempotent trigger-diagnostic POST with identical bounded evidence",async()=>{
    const request=vi.fn().mockResolvedValueOnce(new Response("unavailable",{status:503}))
      .mockResolvedValueOnce(new Response(JSON.stringify({id:91}),{status:200,headers:{"Content-Type":"application/json"}}));
    const client=new CareerOsClient("http://localhost",request);
    const diagnostic={diagnosticKey:"3".repeat(64),observedAt:"2026-08-24T20:00:00Z",
      controlTransition:"CONTROL_STABLE" as const,samples:[{sequence:1,phase:"BEFORE_FILE_INTERACTION" as const,
        exactCandidateCount:1,originalConnected:true,eventTargetIsOriginal:null,currentExactIsOriginal:true,
        replacementDetected:false,ambiguityDetected:false}],events:[{sequence:1,type:"BEFORE_FILE_INTERACTION",
        interactionPhase:"BEFORE_INPUT" as const}],mutationCandidates:[]};
    await expect(client.recordResumeUploadTriggerDiagnostic(9,7,diagnostic)).resolves.toEqual({id:91});
    expect(request).toHaveBeenCalledTimes(2);expect(request.mock.calls[0]).toEqual(request.mock.calls[1]);
  });
});

it('accepts an empty successful 200 response from existing void endpoints',async()=>{const request=vi.fn().mockResolvedValue(new Response(null,{status:200}));await expect(new CareerOsClient('http://local',request).markPreparationProviderStarted(1,2,3)).resolves.toBeUndefined();expect(request).toHaveBeenCalledOnce();});
it('still rejects malformed nonempty JSON instead of hiding an invalid contract',async()=>{const request=vi.fn().mockResolvedValue(new Response('{broken',{status:200}));await expect(new CareerOsClient('http://local',request).getSupervisedBrowserSession('fixture')).rejects.toThrow();});

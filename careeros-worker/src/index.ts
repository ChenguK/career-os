import {
  defaultDependencies,
  reinspectPublicForm,
  recoverJobContext,
  runApplication,
  runResumeUpload,
  runMaterialRetentionVerification,
  type ExecutionIdentity,
  type UploadExecutionIdentity,
  type WorkerDependencies,
} from "./worker.js";
import { pathToFileURL } from "node:url";
import {
  runApprovedAnswerContinuation,
  runApplicantLedCompletion,
  runContinuousSupervisedPreparation,
  type ContinuousExecutionIdentity,
} from "./continuousSessionWorker.js";
import { runProductionBatch } from "./ProductionBatchRunner.js";
import type { SubmissionExecutionContract } from "./domain.js";
import { runProviderFormInspection } from "./providerFormInspectionWorker.js";
import { safeFailureLine } from "./ObservationFailure.js";

const DEFAULT_WORKER_API_ORIGIN = "http://127.0.0.1:8080";

export async function startWorker(
  environment: NodeJS.ProcessEnv = process.env,
  dependencies?: WorkerDependencies,
): Promise<"idle" | "completed"> {
  if (environment.CAREEROS_JOB_INTAKE_SESSION_ID) {
    const allowed = new Set([
      "CAREEROS_JOB_INTAKE_SESSION_ID",
      "CAREEROS_INTAKE_WORKER_TOKEN",
      "CAREEROS_API_URL",
    ]);
    if (
      Object.entries(environment).some(
        ([key, value]) => key.startsWith("CAREEROS_") && !!value && !allowed.has(key),
      )
    ) {
      throw new Error("Job intake cannot include application authority");
    }
    const id = environment.CAREEROS_JOB_INTAKE_SESSION_ID,
      token = environment.CAREEROS_INTAKE_WORKER_TOKEN;
    if (!/^[a-f0-9-]{36}$/.test(id) || !token?.match(/^[a-f0-9]{64}$/)) {
      throw new Error("Intake worker identity is invalid");
    }
    const { runJobIntakeSession } = await import("./JobIntakeSessionWorker.js");
    await runJobIntakeSession(
      id,
      token,
      dependencies ??
        defaultDependencies(environment.CAREEROS_API_URL ?? DEFAULT_WORKER_API_ORIGIN),
    );
    return "completed";
  }
  if (environment.CAREEROS_PUBLIC_FORM_REINSPECTION_URL) {
    const allowed = new Set([
      "CAREEROS_PUBLIC_FORM_REINSPECTION_URL",
      "CAREEROS_AUTOMATIC_FORM_REINSPECTION",
    ]);
    if (
      Object.entries(environment).some(
        ([key, value]) => key.startsWith("CAREEROS_") && !!value && !allowed.has(key),
      )
    ) {
      throw new Error("Public form reinspection cannot include execution authority");
    }
    const result = await reinspectPublicForm(
      environment.CAREEROS_PUBLIC_FORM_REINSPECTION_URL,
      dependencies ?? defaultDependencies(DEFAULT_WORKER_API_ORIGIN),
      environment.CAREEROS_AUTOMATIC_FORM_REINSPECTION === "true",
    );
    console.log("CAREEROS_PUBLIC_FORM_OBSERVATION:" + JSON.stringify(result));
    return "completed";
  }
  if (environment.CAREEROS_JOB_CONTEXT_SESSION_ID) {
    const allowed = new Set([
      "CAREEROS_API_URL",
      "CAREEROS_APPLICATION_ID",
      "CAREEROS_JOB_CONTEXT_SESSION_ID",
    ]);
    if (
      Object.entries(environment).some(
        ([key, value]) => key.startsWith("CAREEROS_") && !!value && !allowed.has(key),
      )
    ) {
      throw new Error("Job-details reading cannot include execution authority");
    }
    const app = Number(environment.CAREEROS_APPLICATION_ID),
      session = Number(environment.CAREEROS_JOB_CONTEXT_SESSION_ID);
    if (!Number.isSafeInteger(app) || app <= 0 || !Number.isSafeInteger(session) || session <= 0) {
      throw new Error("Job-details session identity is invalid");
    }
    await recoverJobContext(
      app,
      session,
      dependencies ??
        defaultDependencies(environment.CAREEROS_API_URL ?? DEFAULT_WORKER_API_ORIGIN),
    );
    return "completed";
  }
  if (environment.CAREEROS_FIELDS_ONLY_SESSION_ID) {
    const allowed = new Set([
      "CAREEROS_API_URL",
      "CAREEROS_APPLICATION_ID",
      "CAREEROS_FIELDS_ONLY_SESSION_ID",
      "CAREEROS_SESSION_ID",
      "CAREEROS_PREPARATION_APPROVAL_ID",
      "CAREEROS_APPROVED_PLAN_HASH",
    ]);
    if (
      Object.entries(environment).some(
        ([key, value]) => key.startsWith("CAREEROS_") && !!value && !allowed.has(key),
      )
    ) {
      throw new Error(
        "Answer continuation cannot include upload, submission or inspection authority",
      );
    }
    const app = Number(environment.CAREEROS_APPLICATION_ID),
      session = environment.CAREEROS_FIELDS_ONLY_SESSION_ID,
      identity = readExecutionIdentity(environment);
    if (!Number.isSafeInteger(app) || app <= 0 || !identity || !/^[0-9a-f-]{36}$/.test(session)) {
      throw new Error("Answer continuation identity is invalid");
    }
    await runApprovedAnswerContinuation(
      app,
      session,
      identity,
      dependencies ??
        defaultDependencies(environment.CAREEROS_API_URL ?? DEFAULT_WORKER_API_ORIGIN),
    );
    return "completed";
  }
  if (environment.CAREEROS_APPLICANT_LED_SESSION_ID) {
    const allowed = new Set([
      "CAREEROS_API_URL",
      "CAREEROS_APPLICATION_ID",
      "CAREEROS_APPLICANT_LED_SESSION_ID",
    ]);
    if (
      Object.entries(environment).some(
        ([key, value]) => key.startsWith("CAREEROS_") && !!value && !allowed.has(key),
      )
    ) {
      throw new Error("Applicant-led entry cannot include automated or inspection authority");
    }
    const app = Number(environment.CAREEROS_APPLICATION_ID),
      session = environment.CAREEROS_APPLICANT_LED_SESSION_ID;
    if (!Number.isSafeInteger(app) || app <= 0 || !/^[0-9a-f-]{36}$/.test(session)) {
      throw new Error("Applicant-led identity is invalid");
    }
    await runApplicantLedCompletion(
      app,
      session,
      dependencies ??
        defaultDependencies(environment.CAREEROS_API_URL ?? DEFAULT_WORKER_API_ORIGIN),
    );
    return "completed";
  }
  if (environment.CAREEROS_FORM_INSPECTION_OPERATION_ID) {
    const allowed = new Set([
      "CAREEROS_API_URL",
      "CAREEROS_APPLICATION_ID",
      "CAREEROS_FORM_INSPECTION_OPERATION_ID",
      "CAREEROS_FORM_INSPECTION_CLAIM_TOKEN",
    ]);
    if (
      Object.entries(environment).some(
        ([key, value]) => key.startsWith("CAREEROS_") && !!value && !allowed.has(key),
      )
    ) {
      throw new Error("Read-only inspection cannot be combined with execution authority");
    }
    const app = Number(environment.CAREEROS_APPLICATION_ID),
      id = environment.CAREEROS_FORM_INSPECTION_OPERATION_ID,
      token = environment.CAREEROS_FORM_INSPECTION_CLAIM_TOKEN;
    if (
      !Number.isSafeInteger(app) ||
      app <= 0 ||
      !/^[0-9a-f-]{36}$/.test(id) ||
      !token?.match(/^[0-9a-f]{64}$/)
    ) {
      throw new Error("Read-only inspection identity is invalid");
    }
    const url = environment.CAREEROS_API_URL ?? DEFAULT_WORKER_API_ORIGIN;
    await runProviderFormInspection(app, id, token, dependencies ?? defaultDependencies(url), {
      retainForReview: true,
    });
    return "completed";
  }
  if (
    environment.CAREEROS_APPLICATION_EXECUTION_OPERATION_ID &&
    (!environment.CAREEROS_PROVIDER_UPLOAD_OPERATION_ID ||
      environment.CAREEROS_SUPERVISED_CONTINUATION !== "true" ||
      environment.CAREEROS_SUBMISSION_AUTHORIZATION_ID ||
      environment.CAREEROS_BATCH_ID ||
      environment.CAREEROS_OBSERVATION_SESSION_ID)
  ) {
    throw new Error("Full application authority cannot be combined with another execution mode");
  }
  if (
    environment.CAREEROS_PROVIDER_UPLOAD_OPERATION_ID &&
    (environment.CAREEROS_SUPERVISED_CONTINUATION !== "true" ||
      environment.CAREEROS_SUBMISSION_AUTHORIZATION_ID ||
      environment.CAREEROS_BATCH_ID ||
      environment.CAREEROS_OBSERVATION_SESSION_ID)
  ) {
    throw new Error("Scoped upload cannot be combined with another execution mode");
  }
  const rawBatchId = environment.CAREEROS_BATCH_ID;
  if (rawBatchId) {
    const batchId = Number(rawBatchId);
    if (!Number.isSafeInteger(batchId) || batchId <= 0) {
      throw new Error("CAREEROS_BATCH_ID must be a positive integer");
    }
    const baseUrl = environment.CAREEROS_API_URL ?? DEFAULT_WORKER_API_ORIGIN;
    await runProductionBatch(batchId, baseUrl, dependencies ?? defaultDependencies(baseUrl));
    return "completed";
  }
  const rawApplicationId = environment.CAREEROS_APPLICATION_ID;
  if (!rawApplicationId) {
    return "idle";
  }
  const applicationId = Number(rawApplicationId);
  if (!Number.isSafeInteger(applicationId) || applicationId <= 0) {
    throw new Error("CAREEROS_APPLICATION_ID must be a positive integer");
  }
  const baseUrl = environment.CAREEROS_API_URL ?? DEFAULT_WORKER_API_ORIGIN;
  if (environment.CAREEROS_OBSERVATION_SESSION_ID) {
    const expected = Number(environment.CAREEROS_OBSERVATION_SESSION_ID);
    const deps = dependencies ?? defaultDependencies(baseUrl);
    const current = await deps.client.getPreparation(applicationId);
    if (
      !Number.isSafeInteger(expected) ||
      current.session?.id !== expected ||
      current.session.state !== "INITIALIZED"
    ) {
      throw new Error("Observation-only session identity is inactive or mismatched");
    }
    await runApplication(applicationId, deps, undefined, expected);
    return "completed";
  }
  const rawSubmissionAuthorization = environment.CAREEROS_SUBMISSION_AUTHORIZATION_ID;
  if (rawSubmissionAuthorization) {
    const authorizationId = Number(rawSubmissionAuthorization);
    if (!Number.isSafeInteger(authorizationId) || authorizationId <= 0) {
      throw new Error("CAREEROS_SUBMISSION_AUTHORIZATION_ID must be a positive integer");
    }
    const workerDependencies = dependencies ?? defaultDependencies(baseUrl);
    const contract = (await workerDependencies.client.getSubmissionContract(
      applicationId,
      authorizationId,
    )) as SubmissionExecutionContract;
    await runContinuousSupervisedPreparation(
      applicationId,
      workerDependencies,
      {
        sessionId: contract.sessionId,
        snapshotId: contract.snapshotId,
        preparationApprovalId: contract.preparationApprovalId,
        executionAuthorizationId: contract.executionAuthorizationId,
        approvedFieldPlanId: contract.approvedFieldPlanId,
        materials: contract.materials,
        planHash: contract.planHash,
        optionalExternalIds: contract.optionalExternalIds,
      },
      contract,
    );
    return "completed";
  }
  if (environment.CAREEROS_SUPERVISED_CONTINUATION === "true") {
    const workerDependencies = dependencies ?? defaultDependencies(baseUrl);
    const execution = readExecutionIdentity(environment);
    if (!execution) {
      throw new Error("Supervised continuation execution identity is required");
    }
    const operationId = environment.CAREEROS_PROVIDER_UPLOAD_OPERATION_ID;
    const applicationExecutionId = environment.CAREEROS_APPLICATION_EXECUTION_OPERATION_ID;
    const savedExecution = applicationExecutionId
      ? await workerDependencies.client.applicationExecutionCurrent?.(applicationId)
      : undefined;
    const postUploadRecovery =
      environment.CAREEROS_POST_UPLOAD_RECOVERY === "true" ||
      (!!savedExecution &&
        savedExecution.id === applicationExecutionId &&
        savedExecution.state === "INDETERMINATE");
    if (
      applicationExecutionId &&
      (!operationId || !/^[0-9a-f-]{36}$/.test(applicationExecutionId))
    ) {
      throw new Error(
        "Full application execution must be linked to its delegated upload operation",
      );
    }
    if (operationId) {
      if (
        !/^[0-9a-f-]{36}$/.test(operationId) ||
        environment.CAREEROS_SUBMISSION_AUTHORIZATION_ID ||
        environment.CAREEROS_COMPLETED_REVIEW_CONTINUATION === "true"
      ) {
        throw new Error("Scoped upload dispatch identity is invalid");
      }
      const claimed = applicationExecutionId
        ? await workerDependencies.client.providerUploadOperation(
            applicationId,
            operationId,
            "claim",
            {
              executionAuthorizationId:
                readContinuousIdentity(environment).executionAuthorizationId,
              approvedFieldPlanId: readContinuousIdentity(environment).approvedFieldPlanId,
              claimProtocol: postUploadRecovery
                ? "APPLICATION_EXECUTION_RECOVERY_V1"
                : "APPLICATION_EXECUTION_CLAIM_V1",
              ...(postUploadRecovery ? { workerPid: process.pid } : {}),
            },
          )
        : await workerDependencies.client.providerUploadOperation(
            applicationId,
            operationId,
            "claim",
          );
      if (claimed.state !== "RUNNING") {
        throw new Error("Upload operation could not be claimed");
      }
    }
    try {
      if (applicationExecutionId) {
        await workerDependencies.client.applicationExecutionStage(
          applicationId,
          applicationExecutionId,
          "PREPARING",
        );
      }
      if (!postUploadRecovery && requiresPreparationExecution(environment)) {
        await runApplication(applicationId, workerDependencies, {
          ...execution,
          uploadOperationId: operationId,
          applicationExecutionId,
        });
      }
      await runContinuousSupervisedPreparation(
        applicationId,
        workerDependencies,
        {
          ...readContinuousIdentity(environment),
          uploadOperationId: operationId,
          applicationExecutionId,
          postUploadRecovery,
        },
        undefined,
        environment.CAREEROS_COMPLETED_REVIEW_CONTINUATION === "true",
      );
      return "completed";
    } catch (error) {
      if (applicationExecutionId) {
        await workerDependencies.client
          .applicationExecutionAction(applicationId, applicationExecutionId, "stopped", {
            materialChange: !!(
              error &&
              typeof error === "object" &&
              "terminalClassification" in error &&
              error.terminalClassification === "APPROVED_PLAN_STALE"
            ),
            safeMessage:
              error &&
              typeof error === "object" &&
              "safeScopeMessage" in error &&
              typeof error.safeScopeMessage === "string"
                ? error.safeScopeMessage
                : postUploadRecovery
                  ? "CareerOS could not restore this application safely. Your saved answers and documents are intact. Check the employer browser or ask for help before another attempt."
                  : null,
          })
          .catch(() => undefined);
      }
      if (operationId) {
        try {
          await workerDependencies.client.providerUploadOperation(
            applicationId,
            operationId,
            "failed",
          );
        } catch {
          /* Durable consumed file authorities still prohibit replay. */
        }
      }
      throw error;
    }
  }
  if (environment.CAREEROS_CONTINUOUS_SUPERVISED === "true") {
    await runContinuousSupervisedPreparation(
      applicationId,
      dependencies ?? defaultDependencies(baseUrl),
      readContinuousIdentity(environment),
    );
    return "completed";
  }
  const retentionResult = environment.CAREEROS_MATERIAL_RETENTION_RESULT_ID;
  if (retentionResult) {
    const resultId = Number(retentionResult);
    if (!Number.isSafeInteger(resultId) || resultId <= 0) {
      throw new Error("Material retention verification identity is invalid");
    }
    await runMaterialRetentionVerification(
      applicationId,
      dependencies ?? defaultDependencies(baseUrl),
      { resultId },
    );
    return "completed";
  }
  const uploadIdentity = readUploadIdentity(environment);
  if (uploadIdentity) {
    await runResumeUpload(
      applicationId,
      dependencies ?? defaultDependencies(baseUrl),
      uploadIdentity,
    );
    return "completed";
  }
  const executionIdentity = readExecutionIdentity(environment);
  await runApplication(
    applicationId,
    dependencies ?? defaultDependencies(baseUrl),
    executionIdentity,
  );
  return "completed";
}

export function requiresPreparationExecution(environment: NodeJS.ProcessEnv): boolean {
  return environment.CAREEROS_COMPLETED_REVIEW_CONTINUATION !== "true";
}

function readContinuousIdentity(e: NodeJS.ProcessEnv): ContinuousExecutionIdentity {
  const positive = (name: string) => {
    const value = Number(e[name]);
    if (!Number.isSafeInteger(value) || value <= 0) {
      throw new Error(`${name} must be a positive integer`);
    }
    return value;
  };
  const planHash = e.CAREEROS_APPROVED_PLAN_HASH;
  if (!planHash?.match(/^[0-9a-f]{64}$/)) {
    throw new Error("CAREEROS_APPROVED_PLAN_HASH is invalid");
  }
  const encoded = e.CAREEROS_MATERIAL_UPLOADS;
  const materials: ContinuousExecutionIdentity["materials"] = encoded
    ? encoded.split(";").map((entry) => {
        const [id, type, externalId] = entry.split("|");
        const materialId = Number(id);
        if (
          !Number.isSafeInteger(materialId) ||
          materialId <= 0 ||
          (type !== "RESUME" && type !== "COVER_LETTER") ||
          !externalId
        ) {
          throw new Error("CAREEROS_MATERIAL_UPLOADS is invalid");
        }
        return { materialId, materialType: type as "RESUME" | "COVER_LETTER", externalId };
      })
    : [
        {
          materialId: positive("CAREEROS_CAREER_MATERIAL_ID"),
          materialType: "RESUME",
          externalId: "_systemfield_resume",
        },
      ];
  if (
    materials.length === 0 ||
    new Set(materials.map((value) => value.externalId)).size !== materials.length
  ) {
    throw new Error("CAREEROS_MATERIAL_UPLOADS must contain unique targets");
  }
  const dispatchId = e.CAREEROS_RECOVERY_DISPATCH_ID,
    workerId = e.CAREEROS_RECOVERY_WORKER_ID,
    lifecycle = e.CAREEROS_RECOVERY_LIFECYCLE_ID;
  if ([dispatchId, workerId, lifecycle].some(Boolean) && !(dispatchId && workerId && lifecycle)) {
    throw new Error("Recovery dispatch identity is incomplete");
  }
  return {
    sessionId: positive("CAREEROS_SESSION_ID"),
    snapshotId: positive("CAREEROS_SNAPSHOT_ID"),
    preparationApprovalId: positive("CAREEROS_PREPARATION_APPROVAL_ID"),
    executionAuthorizationId: positive("CAREEROS_EXECUTION_AUTHORIZATION_ID"),
    approvedFieldPlanId: positive("CAREEROS_APPROVED_FIELD_PLAN_ID"),
    materials,
    planHash,
    optionalExternalIds: (e.CAREEROS_OPTIONAL_EXTERNAL_IDS ?? "")
      .split(",")
      .map((value) => value.trim())
      .filter(Boolean),
    recovery:
      dispatchId && workerId && lifecycle
        ? { dispatchId, workerId, supervisedBrowserSessionId: lifecycle }
        : undefined,
  };
}

function readUploadIdentity(environment: NodeJS.ProcessEnv): UploadExecutionIdentity | undefined {
  const rawAuthorization = environment.CAREEROS_MATERIAL_UPLOAD_AUTHORIZATION_ID;
  if (!rawAuthorization) {
    return undefined;
  }
  const rawSession = environment.CAREEROS_SESSION_ID;
  const sessionId = Number(rawSession),
    authorizationId = Number(rawAuthorization);
  if (
    !Number.isSafeInteger(sessionId) ||
    sessionId <= 0 ||
    !Number.isSafeInteger(authorizationId) ||
    authorizationId <= 0
  ) {
    throw new Error("Resume upload execution identity is incomplete or invalid");
  }
  return { sessionId, authorizationId };
}

function readExecutionIdentity(environment: NodeJS.ProcessEnv): ExecutionIdentity | undefined {
  const rawSession = environment.CAREEROS_SESSION_ID;
  const rawApproval = environment.CAREEROS_PREPARATION_APPROVAL_ID;
  const planHash = environment.CAREEROS_APPROVED_PLAN_HASH;
  if (!rawSession && !rawApproval && !planHash) {
    return undefined;
  }
  const sessionId = Number(rawSession),
    preparationApprovalId = Number(rawApproval);
  if (
    !Number.isSafeInteger(sessionId) ||
    sessionId <= 0 ||
    !Number.isSafeInteger(preparationApprovalId) ||
    preparationApprovalId <= 0 ||
    !planHash?.match(/^[0-9a-f]{64}$/)
  ) {
    throw new Error("Preparation execution identity is incomplete or invalid");
  }
  return { sessionId, preparationApprovalId, planHash };
}

export function isMainModule(moduleUrl: string, entryPath: string | undefined): boolean {
  return entryPath !== undefined && moduleUrl === pathToFileURL(entryPath).href;
}

if (isMainModule(import.meta.url, process.argv[1])) {
  startWorker()
    .then((status) => {
      console.log(`CareerOS worker ${status}`);
    })
    .catch((error: unknown) => {
      console.error(safeFailureLine(error));
      process.exitCode = 1;
    });
}

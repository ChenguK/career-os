import { defaultDependencies, runApplication, runResumeUpload, runMaterialRetentionVerification, type ExecutionIdentity, type UploadExecutionIdentity, type WorkerDependencies } from "./worker.js";
import { pathToFileURL } from "node:url";

export async function startWorker(
  environment: NodeJS.ProcessEnv = process.env,
  dependencies?: WorkerDependencies,
): Promise<"idle" | "completed"> {
  const rawApplicationId = environment.CAREEROS_APPLICATION_ID;
  if (!rawApplicationId) return "idle";
  const applicationId = Number(rawApplicationId);
  if (!Number.isSafeInteger(applicationId) || applicationId <= 0) {
    throw new Error("CAREEROS_APPLICATION_ID must be a positive integer");
  }
  const baseUrl = environment.CAREEROS_API_URL ?? "http://127.0.0.1:8080";
  const retentionResult=environment.CAREEROS_MATERIAL_RETENTION_RESULT_ID;
  if(retentionResult){const resultId=Number(retentionResult);if(!Number.isSafeInteger(resultId)||resultId<=0)
    throw new Error("Material retention verification identity is invalid");
    await runMaterialRetentionVerification(applicationId,dependencies??defaultDependencies(baseUrl),{resultId});return "completed";}
  const uploadIdentity=readUploadIdentity(environment);
  if(uploadIdentity){await runResumeUpload(applicationId,dependencies??defaultDependencies(baseUrl),uploadIdentity);return "completed";}
  const executionIdentity=readExecutionIdentity(environment);
  await runApplication(applicationId, dependencies ?? defaultDependencies(baseUrl), executionIdentity);
  return "completed";
}

function readUploadIdentity(environment:NodeJS.ProcessEnv):UploadExecutionIdentity|undefined{
  const rawAuthorization=environment.CAREEROS_MATERIAL_UPLOAD_AUTHORIZATION_ID;
  if(!rawAuthorization)return undefined;
  const rawSession=environment.CAREEROS_SESSION_ID;
  const sessionId=Number(rawSession),authorizationId=Number(rawAuthorization);
  if(!Number.isSafeInteger(sessionId)||sessionId<=0||!Number.isSafeInteger(authorizationId)||authorizationId<=0)
    throw new Error("Resume upload execution identity is incomplete or invalid");
  return {sessionId,authorizationId};
}

function readExecutionIdentity(environment:NodeJS.ProcessEnv):ExecutionIdentity|undefined {
  const rawSession=environment.CAREEROS_SESSION_ID;
  const rawApproval=environment.CAREEROS_PREPARATION_APPROVAL_ID;
  const planHash=environment.CAREEROS_APPROVED_PLAN_HASH;
  if(!rawSession&&!rawApproval&&!planHash)return undefined;
  const sessionId=Number(rawSession),preparationApprovalId=Number(rawApproval);
  if(!Number.isSafeInteger(sessionId)||sessionId<=0||!Number.isSafeInteger(preparationApprovalId)||
    preparationApprovalId<=0||!planHash?.match(/^[0-9a-f]{64}$/))
    throw new Error("Preparation execution identity is incomplete or invalid");
  return {sessionId,preparationApprovalId,planHash};
}

export function isMainModule(moduleUrl: string, entryPath: string | undefined): boolean {
  return entryPath !== undefined && moduleUrl === pathToFileURL(entryPath).href;
}

if (isMainModule(import.meta.url, process.argv[1])) {
  startWorker().then((status) => {
    console.log(`CareerOS worker ${status}`);
  }).catch((error: unknown) => {
    console.error(error instanceof Error ? error.message : "CareerOS worker failed");
    process.exitCode = 1;
  });
}

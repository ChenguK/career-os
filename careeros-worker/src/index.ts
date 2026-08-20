import { defaultDependencies, runApplication, type ExecutionIdentity, type WorkerDependencies } from "./worker.js";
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
  const executionIdentity=readExecutionIdentity(environment);
  await runApplication(applicationId, dependencies ?? defaultDependencies(baseUrl), executionIdentity);
  return "completed";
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

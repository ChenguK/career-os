import {chromium,type Page} from "playwright";
import {stdout} from "node:process";
import type {WorkerDependencies} from "./worker.js";
import {verificationRequest,triggerDiagnosticRequest} from "./worker.js";
import {AtsAdapterRegistry} from "./adapters/AtsAdapterRegistry.js";
import {runContinuousSupervisedApplicationSession} from "./ContinuousSupervisedApplicationSession.js";
import {evaluateMaterialSatisfaction} from "./MaterialSatisfactionPolicy.js";
import {createHash} from "node:crypto";
import type {SubmissionExecutionContract} from "./domain.js";

export interface ContinuousExecutionIdentity {sessionId:number;snapshotId:number;preparationApprovalId:number;
  executionAuthorizationId:number;approvedFieldPlanId:number;materials:readonly {materialId:number;materialType:"RESUME"|"COVER_LETTER";externalId:string}[];planHash:string;
  optionalExternalIds:readonly string[]}

export async function runContinuousSupervisedPreparation(applicationId:number,deps:WorkerDependencies,id:ContinuousExecutionIdentity,submission?:SubmissionExecutionContract){
  const supervised=await deps.client.createSupervisedBrowserSession(applicationId,id.sessionId);let providerPage:Page|undefined;let challengeQueued=false;
  const restoration=await deps.client.authorizeTextRestoration(applicationId,{sessionId:id.sessionId,
    preparationApprovalId:id.preparationApprovalId,approvedFieldPlanId:id.approvedFieldPlanId,acknowledged:true});
  const restorationContract=await deps.client.getTextRestorationContract(applicationId,id.sessionId,restoration.id);
  if(restorationContract.applicationId!==applicationId||restorationContract.sessionId!==id.sessionId||restorationContract.status!=="CURRENT"||
    !restorationContract.refillAuthorized||restorationContract.uploadAuthorized||restorationContract.contextualAnswerAuthorized||
    restorationContract.submissionAuthorized||restorationContract.items.length===0||restorationContract.items.length!==restorationContract.expectedFieldCount||
    restorationContract.items.some(item=>item.inputType!=="TEXT"||!item.externalId||!item.canonicalKey||item.approvedValue===null)||
    new Set(restorationContract.items.map(item=>item.externalId)).size!==restorationContract.items.length)
    throw new Error("Text restoration contract exceeds its authority");
  const adapters=deps.createAdapters?.()??deps.adapters??[];const registry=new AtsAdapterRegistry(adapters);
  const adapter=registry.resolve(new URL(restorationContract.normalizedFormUrl));const field=registry.capability(adapter,"fieldPreparation");
  const upload=registry.capability(adapter,"singleFileUpload");
  const uploadAuthorizationIds:number[]=[];
  return runContinuousSupervisedApplicationSession({normalizedFormUrl:restorationContract.normalizedFormUrl,adapters,
    launchHeadedBrowser:deps.launchBrowser??(()=>chromium.launch({headless:false})),
    requiredExternalIds:[...restorationContract.items.map(item=>item.externalId),...id.materials.map(item=>item.externalId)],optionalExternalIds:id.optionalExternalIds,
    executeTextRestoration:async(page:Page)=>{const begun=await deps.client.beginTextRestoration(applicationId,id.sessionId,restoration.id);
      if(begun.status!=="CONSUMED")throw new Error("Text restoration authorization was not consumed");
      const results=await field.prepareFields(page,begun.items.map((item,index)=>({id:index+1,externalId:item.externalId,
        canonicalKey:item.canonicalKey!,answerType:"TEXT",textValue:item.approvedValue,booleanValue:null,numberValue:null,
        source:"PREPARATION_APPROVAL",sourceRecordId:id.preparationApprovalId,sourceVerifiedAt:new Date().toISOString()})));
      await deps.client.recordTextRestorationResults(applicationId,id.sessionId,restoration.id,results.map((result,index)=>({
        externalId:begun.items[index]!.externalId,canonicalKey:begun.items[index]!.canonicalKey,
        outcome:result.outcome==="PREPARED"?"RESTORED":result.outcome==="SKIPPED"?"SKIPPED_AFTER_ABORT":"FAILED_SETTING",safeReason:result.safeMessage})));
      if(results.some(result=>result.outcome!=="PREPARED"))throw new Error("Authorized text restoration failed");},
    executeSingleFileUpload:async(page:Page)=>{const satisfactions=[];for(const material of id.materials){const authorization=await deps.client.authorizeResumeUpload(applicationId,{sessionId:id.sessionId,
      snapshotId:id.snapshotId,preparationApprovalId:id.preparationApprovalId,executionAuthorizationId:id.executionAuthorizationId,
      approvedFieldPlanId:id.approvedFieldPlanId,careerMaterialId:material.materialId,expectedPlanHash:id.planHash,acknowledged:true});
      uploadAuthorizationIds.push(authorization.authorizationId);const contract=await deps.client.getResumeUploadContract(applicationId,id.sessionId,authorization.authorizationId);
      if(contract.externalId!==material.externalId||contract.materialType!==material.materialType||contract.materialId!==material.materialId||contract.maximumUploadInteractions!==1||!contract.uploadAuthorized||contract.submissionAuthorized)
        throw new Error("Upload contract exceeds its authority");
      if(await upload.inspectFileControl(page,contract.externalId)!=="EMPTY")throw new Error("Approved resume control is not empty and unique");
      const bytes=await deps.client.getAuthorizedMaterial(applicationId,authorization.authorizationId,contract.byteCapability);
      if(bytes.byteLength!==contract.materialSize)throw new Error("Authorized material byte count does not match");
      await deps.client.beginResumeUploadInteraction(applicationId,id.sessionId,authorization.authorizationId);
      const attempt=await upload.prepareSingleFile(page,contract.externalId,{name:contract.materialFilename,mimeType:contract.materialMimeType,buffer:Buffer.from(bytes)});
      const persisted=await deps.client.recordResumeUploadResult(applicationId,authorization.authorizationId,attempt.result);
      await deps.client.recordResumeUploadProviderVerification(applicationId,persisted.resultId,verificationRequest(persisted.resultId,attempt.diagnostic));
      if(attempt.diagnostic.triggerBoundary)await deps.client.recordResumeUploadTriggerDiagnostic(applicationId,persisted.resultId,triggerDiagnosticRequest(persisted.resultId,attempt.diagnostic));
      const satisfaction=evaluateMaterialSatisfaction(true,attempt,contract.maximumUploadInteractions);
      if(satisfaction==="NOT_SATISFIED")throw new Error("Required material upload did not satisfy policy");
      satisfactions.push({externalId:contract.externalId,state:satisfaction});}return satisfactions;},
    onProviderPageReady:async page=>{providerPage=page;await deps.client.setSupervisedBrowserSessionState(supervised.sessionId,"ACTIVE");},
    waitForContinue:async()=>waitForCareerOsCommand(deps,supervised.sessionId,()=>providerPage),
    holdForFinalReview:!submission,onReadyForFinalization:submission?async page=>{
      const capability=registry.capability(adapter,"submission");const state=await capability.inspectSubmissionControl(page,submission.providerActionIdentity);
      if(state!=="READY"){await deps.client.recordSubmissionResult(submission,{status:"SUBMISSION_REFUSED_BEFORE_INTERACTION",interactionAttempted:false,safeMessage:`Submission control was ${state.toLowerCase()}`});throw new Error("Exact provider submission control was not ready");}
      await deps.client.beginSubmissionInteraction(submission);const attempt=await capability.finalizeOnce(page,submission.providerActionIdentity);
      const result=await deps.client.recordSubmissionResult(submission,{status:attempt.interactionAttempted?"SUBMISSION_INTERACTION_COMPLETED_PENDING_VERIFICATION":"SUBMISSION_REFUSED_BEFORE_INTERACTION",interactionAttempted:attempt.interactionAttempted,safeMessage:attempt.safeMessage});
      if(attempt.interactionAttempted)await deps.client.recordSubmissionVerification(applicationId,result.resultId,{verificationKey:createHash("sha256").update(`${submission.authorizationId}:${result.resultId}:${attempt.outcome}`).digest("hex"),outcome:attempt.outcome,providerSubmissionReferenceHash:attempt.providerSubmissionReferenceHash,confirmationStatePresent:attempt.confirmationStatePresent,observedAt:new Date().toISOString()});
    }:undefined,
    onState:state=>{stdout.write(`CareerOS supervised state: ${state}\n`);const mapped=state==="WAITING_FOR_HUMAN_CHALLENGE"||state==="READY_FOR_HUMAN_FINAL_REVIEW"?"WAITING_FOR_HUMAN":state==="FAILED"?"FAILED":state==="CANCELLED"?"CANCELLED":"ACTIVE";void deps.client.setSupervisedBrowserSessionState(supervised.sessionId,mapped);if(submission&&state==="WAITING_FOR_HUMAN_CHALLENGE"&&!challengeQueued){challengeQueued=true;void deps.client.queueHumanChallenge(applicationId,id.sessionId);}},waitTimeoutMs:15*60_000,
  }).then(async outcome=>{await deps.client.setSupervisedBrowserSessionState(supervised.sessionId,"ENDED");return{...outcome,supervisedBrowserSessionId:supervised.sessionId,textRestorationAuthorizationId:restoration.id,uploadAuthorizationIds};},async error=>{await deps.client.setSupervisedBrowserSessionState(supervised.sessionId,"FAILED").catch(()=>undefined);throw error;});
}

export async function waitForCareerOsCommand(deps:WorkerDependencies,sessionId:string,page:()=>Page|undefined):Promise<"CONTINUE"|"CANCEL">{
  for(;;){const session=await deps.client.getSupervisedBrowserSession(sessionId);if(session.command==="FOCUS"){const active=page();if(!active)throw new Error("Prepared provider page is unavailable");await active.bringToFront();await deps.client.acknowledgeSupervisedBrowserCommand(sessionId,session.commandVersion);}else if(session.command==="HAND_BACK"){await deps.client.setSupervisedBrowserSessionState(sessionId,"REVALIDATING");await deps.client.acknowledgeSupervisedBrowserCommand(sessionId,session.commandVersion);return"CONTINUE";}else if(session.command==="CANCEL"){await deps.client.acknowledgeSupervisedBrowserCommand(sessionId,session.commandVersion);return"CANCEL";}await new Promise(resolve=>setTimeout(resolve,500));}
}

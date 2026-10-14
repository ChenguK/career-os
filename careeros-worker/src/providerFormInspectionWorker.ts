import {chromium,type Browser,type BrowserContext,type Request} from "playwright";
import {AtsAdapterRegistry} from "./adapters/AtsAdapterRegistry.js";
import type {ReadOnlyObservationCapability} from "./adapters/AtsAdapter.js";
import type {FormIdentity,FormObservation,ObservedQuestionRecord} from "./domain.js";
import type {WorkerDependencies} from "./worker.js";
import {compareProviderForm,boundedFormFailure,formDiagnostic,FormCompatibilityError,type FormDiagnostic,type ExpectedDocument} from "./FormCompatibilityDiagnostics.js";

export interface ProviderFormInspectionContract {
 inspectionId:string;applicationId:number;providerUploadOperationId:string;preparationApprovalId:number;
 preparationSessionId:number;snapshotId:number;scopeHash:string;provider:string;identity:FormIdentity;
 questions:ObservedQuestionRecord[];documents:ExpectedDocument[];restoredExternalIds:string[];
 safetyContractVersion:"NON_APPLICATION_CHANGING_OBSERVATION_V1";maximumDurationMs:number;
 readOnly:true;restoreAuthorized:false;uploadAuthorized:false;draftPersistenceAuthorized:false;submissionAuthorized:false;
}
export interface ProviderFormInspectionResult {
 claimToken:string;observation:(FormObservation&{identity:FormIdentity})|null;diagnostics:FormDiagnostic[];
 submissionCapabilitySupported:boolean;applicationChangingActionAttempted:false;
}
export function validateInspectionContract(app:number,id:string,c:ProviderFormInspectionContract):void {
 if(c.applicationId!==app||c.inspectionId!==id||!/^[0-9a-f]{64}$/.test(c.scopeHash)||c.safetyContractVersion!=="NON_APPLICATION_CHANGING_OBSERVATION_V1"
  ||c.readOnly!==true||c.restoreAuthorized!==false||c.uploadAuthorized!==false||c.draftPersistenceAuthorized!==false||c.submissionAuthorized!==false
  ||c.maximumDurationMs<1000||c.maximumDurationMs>45000||new URL(c.identity.normalizedFormUrl).protocol!=="https:"||c.questions.length>200||c.documents.length>32)
  throw new Error("Form inspection contract exceeds read-only authority");
}
/** Blocks write verbs and application-action endpoints, including unsolicited page requests.
 * Public GET navigation can still create analytics/session state; it is not a zero-network-effects promise. */
export function readOnlyRequestAllowed(request:Pick<Request,"url"|"method"|"resourceType">):boolean {
 try{const url=new URL(request.url()),host=url.hostname.toLowerCase();
  if(url.protocol!=="https:"||url.username||url.password||url.port&&url.port!=="443"||host==="localhost"||host==="::1"||host==="[::1]"||/^(127\.|10\.|169\.254\.|192\.168\.|172\.(1[6-9]|2[0-9]|3[01])\.)/.test(host))return false;
  if(!["GET","HEAD"].includes(request.method()))return false;
  if(["document","xhr","fetch"].includes(request.resourceType())&&/(?:^|[/_-])(upload|submit|save|draft)(?:[/_-]|$)/i.test(url.pathname))return false;
  return true;
 }catch{return false;}
}

export async function installReadOnlyRequestGuard(context:BrowserContext,capability:ReadOnlyObservationCapability,url:string,onBlocked:(navigation:boolean,providerRequest:boolean)=>void,beforeContact?:()=>Promise<void>,mutationAuthorized:()=>boolean=()=>false):Promise<void> {
 let navigationCount=0;
 await context.route("**/*",async route=>{
  const request=route.request(),main=request.isNavigationRequest()&&request.frame()===request.frame().page().mainFrame();
  if(main&&(!capability.equivalentDestination(request.url(),url)||++navigationCount>2)){onBlocked(true,true);await route.abort("blockedbyclient");return;}
  if(!mutationAuthorized()&&!readOnlyRequestAllowed(request)){let provider=false;try{const requested=new URL(request.url()),authorized=new URL(url);provider=requested.hostname===authorized.hostname||capability.providerDataRequest(request.url());}catch{/* Unparseable requests are rejected. */}onBlocked(main,provider);await route.abort("blockedbyclient");return;}
  if(main&&beforeContact)await beforeContact();
  // Preserve earlier fixture/guard handlers instead of bypassing them with continue().
  await route.fallback();
 });
}
function boundedObservation(observation:FormObservation):void {
 const ids=[...observation.questions.map(q=>q.externalQuestionId),...observation.materialRequirements.map(m=>m.externalFieldId)];
 if(observation.questions.length>200||observation.materialRequirements.length>32||ids.length!==new Set(ids).size||JSON.stringify(observation).length>262144)
  throw new FormCompatibilityError(formDiagnostic("UNKNOWN_FORM_INCOMPATIBILITY"));
}
export async function runProviderFormInspection(app:number,inspectionId:string,claimToken:string,deps:WorkerDependencies):Promise<void> {
 const contract=await deps.client.claimProviderFormInspection(app,inspectionId,claimToken);validateInspectionContract(app,inspectionId,contract);
 const registry=new AtsAdapterRegistry(deps.createAdapters?.()??deps.adapters??[]);
 let navigationBlocked=false,providerRequestBlocked=false;
 let stopped=false;const deadline=Date.now()+contract.maximumDurationMs;const checkDeadline=()=>{if(stopped||Date.now()>deadline)throw new FormCompatibilityError(formDiagnostic("INSPECTION_TIMEOUT"));};
 let browser:Browser|undefined,context:BrowserContext|undefined,timer:ReturnType<typeof setTimeout>|undefined;
 let result:ProviderFormInspectionResult={claimToken,observation:null,diagnostics:[],submissionCapabilitySupported:false,applicationChangingActionAttempted:false};
 try{
  const adapter=registry.resolve(new URL(contract.identity.normalizedFormUrl));
  if(adapter.provider!==contract.provider)throw new FormCompatibilityError(formDiagnostic("FORM_DESTINATION_CHANGED"));
  const capability=registry.capability(adapter,"readOnlyObservation");
  if(capability.safetyContractVersion!==contract.safetyContractVersion)throw new Error("Inspection safety contract is unsupported");
  const inspect=async()=>{
   checkDeadline();browser=await (deps.launchBrowser??(()=>chromium.launch()))();if(stopped){await browser.close();checkDeadline();}checkDeadline();context=await browser.newContext({serviceWorkers:"block"});if(stopped){await context.close();checkDeadline();}checkDeadline();
   await installReadOnlyRequestGuard(context,capability,contract.identity.normalizedFormUrl,(navigation,provider)=>{navigationBlocked||=navigation;providerRequestBlocked||=provider;});
   const page=await context.newPage();checkDeadline();page.setDefaultNavigationTimeout(15000);
   const response=await page.goto(capability.navigationUrl(contract.identity.normalizedFormUrl),{waitUntil:"domcontentloaded"});
   if(navigationBlocked||!capability.equivalentDestination(page.url(),contract.identity.normalizedFormUrl))throw new FormCompatibilityError(formDiagnostic("FORM_DESTINATION_CHANGED"));
   if(response&&[401,403].includes(response.status()))throw new FormCompatibilityError(formDiagnostic("SESSION_EXPIRED"));
   if(response&&response.status()>=400)throw new FormCompatibilityError(formDiagnostic("PROVIDER_FORM_UNAVAILABLE"));
   const environment=await capability.inspectEnvironment(page);
   if(environment!=="AVAILABLE")throw new FormCompatibilityError(formDiagnostic(environment));
   await capability.awaitForm(page);checkDeadline();
   const identity=await capability.inspectIdentity(page);
   if(navigationBlocked||identity.externalRequisitionId!==contract.identity.externalRequisitionId||identity.externalFormKey!==contract.identity.externalFormKey||!capability.equivalentDestination(page.url(),contract.identity.normalizedFormUrl))throw new FormCompatibilityError(formDiagnostic("FORM_DESTINATION_CHANGED"));
   const observed=await capability.collectObservation(page);boundedObservation(observed);
   if(providerRequestBlocked)throw new FormCompatibilityError(formDiagnostic("PROVIDER_FORM_UNAVAILABLE"));
   const diagnostics=compareProviderForm(observed,contract.questions,contract.documents,contract.restoredExternalIds);
   const submissionCapabilitySupported=await capability.submissionControlAvailable(page);
   if(!submissionCapabilitySupported)diagnostics.push(formDiagnostic("SUBMISSION_CAPABILITY_UNAVAILABLE"));
   if(navigationBlocked||!capability.equivalentDestination(page.url(),contract.identity.normalizedFormUrl))throw new FormCompatibilityError(formDiagnostic("FORM_DESTINATION_CHANGED"));
   result={...result,observation:{...observed,identity:contract.identity},diagnostics:diagnostics.slice(0,64),submissionCapabilitySupported};
  };
  await Promise.race([inspect(),new Promise<never>((_,reject)=>{timer=setTimeout(()=>reject(new FormCompatibilityError(formDiagnostic("INSPECTION_TIMEOUT"))),contract.maximumDurationMs);})]);
 }catch(error){result={...result,observation:null,diagnostics:[navigationBlocked?formDiagnostic("FORM_DESTINATION_CHANGED"):providerRequestBlocked?formDiagnostic("PROVIDER_FORM_UNAVAILABLE"):boundedFormFailure(error)],submissionCapabilitySupported:false};}
 finally{stopped=true;if(timer)clearTimeout(timer);await context?.close().catch(()=>undefined);await browser?.close().catch(()=>undefined);}
 await deps.client.completeProviderFormInspection(app,inspectionId,result);
}

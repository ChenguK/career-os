import {expect,it,vi} from 'vitest';
import {runApplication} from './worker.js';
import {ObservationContractError,normalizeCustomObservation} from './ObservationContract.js';
import {ObservationRunFailure,safeFailureLine,type ObservationPhase} from './ObservationFailure.js';
import {BackendRequestError,type CareerOsClient} from './backend/CareerOsClient.js';
import type {AtsAdapter} from './adapters/AtsAdapter.js';
const url='https://fixture.example/application';
function fixture(phase?:ObservationPhase,reportingFails=false){
 const primary=phase==='SNAPSHOT_PERSISTENCE'?new BackendRequestError(500,'private SQL and applicant answer'):
  new ObservationContractError(phase==='FORM_DISCOVERY'?'APPLICATION_FORM_NOT_FOUND':'CUSTOM_REQUIREDNESS_UNRESOLVED');
 const adapter:AtsAdapter={provider:'CORPORATE_TOOLS',canHandle:()=>true,
  openApplicationForm:vi.fn(async()=>{if(phase==='FORM_DISCOVERY')throw primary;}),
  inspectIdentity:vi.fn(async()=>({normalizedFormUrl:url,externalFormKey:'fixture:form',externalRequisitionId:'fixture:req'})),
  collectObservation:vi.fn(async(_page,progress)=>{
   await progress?.('SCHEMA_CAPTURE');if(phase==='SCHEMA_CAPTURE')throw primary;
   await progress?.('CONTROL_COLLECTION',3);if(phase==='CONTROL_COLLECTION')throw primary;
   await progress?.('CONTROL_NORMALIZATION',3);if(phase==='CONTROL_NORMALIZATION')throw primary;
   await progress?.('CONTRACT_VALIDATION');if(phase==='CONTRACT_VALIDATION')throw primary;
   return {questions:[],materialRequirements:[]};}),prepareFields:vi.fn()};
 adapter.capabilities={customValidationObservation:{...adapter,customValidationContractVersion:'sanitized-v1'}};
 const secondary=new BackendRequestError(503,'private secondary diagnostic');
 const client={getPreparation:vi.fn(async()=>({session:{id:7,applicationId:12,state:'INITIALIZED',normalizedFormUrl:url}})),
  getAutomation:vi.fn(async()=>({state:'APPROVED_FOR_PREP'})),getLock:vi.fn(async()=>({lockState:'NOT_SUBMITTED'})),
  markOpening:vi.fn(),markCollectingQuestions:vi.fn(),recordObservationProgress:vi.fn(),
  recordObservationFailure:reportingFails?vi.fn().mockRejectedValue(secondary):vi.fn(),
  recordObservations:phase==='SNAPSHOT_PERSISTENCE'?vi.fn().mockRejectedValue(primary):vi.fn()};
 const page={goto:vi.fn(),url:()=>url};const context={route:vi.fn(),newPage:vi.fn(async()=>page),close:vi.fn(async()=>{})};
 const browser={newContext:vi.fn(async()=>context),close:vi.fn(async()=>{})};
 return {primary,secondary,client,adapter,context,browser,deps:{client:client as unknown as CareerOsClient,adapters:[adapter],launchBrowser:async()=>browser as never}};
}
it.each(['FORM_DISCOVERY','SCHEMA_CAPTURE','CONTROL_COLLECTION','CONTROL_NORMALIZATION','CONTRACT_VALIDATION','SNAPSHOT_PERSISTENCE'] as const)('retains primary failure at %s without a partial snapshot',async phase=>{
 const f=fixture(phase);let failure:unknown;try{await runApplication(12,f.deps);}catch(e){failure=e;}
 expect(failure).toBeInstanceOf(ObservationRunFailure);const error=failure as ObservationRunFailure;
 expect(error.original).toBe(f.primary);expect(error.cause).toBe(f.primary);expect(error.evidence.phase).toBe(phase);
 expect(f.client.recordObservationFailure).toHaveBeenCalledWith(12,7,error.evidence);
 expect(error.evidence.persistenceBegan).toBe(phase==='SNAPSHOT_PERSISTENCE');expect(error.evidence.providerMutated).toBe(false);
 if(phase!=='SNAPSHOT_PERSISTENCE')expect(f.client.recordObservations).not.toHaveBeenCalled();
 if(['CONTROL_COLLECTION','CONTROL_NORMALIZATION','CONTRACT_VALIDATION'].includes(phase))expect(error.evidence.controlCount).toBe(3);
 expect(f.context.close).toHaveBeenCalledOnce();expect(f.browser.close).toHaveBeenCalledOnce();
});
it('original error survives secondary reporting failure and safe process handoff',async()=>{
 const f=fixture('CONTROL_COLLECTION',true);let failure:unknown;try{await runApplication(12,f.deps);}catch(e){failure=e;}
 const error=failure as ObservationRunFailure;expect(error.original).toBe(f.primary);expect(error.reportingError).toBe(f.secondary);
 expect(error.evidence.reportingFailed).toBe(true);expect(error.evidence.reportingHttpStatus).toBe(503);const line=safeFailureLine(error);
 expect(line).toContain('CUSTOM_REQUIREDNESS_UNRESOLVED');expect(line).not.toContain('private');expect(line).not.toContain('stack');
});
it('non-Ashby persistence rejection uses provider-neutral category and retains HTTP status',async()=>{
 const f=fixture('SNAPSHOT_PERSISTENCE',true);let failure:unknown;try{await runApplication(12,f.deps);}catch(e){failure=e;}
 expect((failure as ObservationRunFailure).evidence).toMatchObject({category:'OBSERVATION_PERSISTENCE_FAILED',httpStatus:500,reportingFailed:true});
 expect(safeFailureLine(failure)).not.toContain('private SQL');
});
it('actual malformed normalization retains exact category',()=>{
 expect(()=>normalizeCustomObservation({version:'fixture',formExternalId:'fixture:form',finalizationIdentity:'fixture:submit',challengePresent:false,validationErrorCount:0,groups:[],
  controls:[{externalId:'field',label:'Sanitized',type:'TEXT',requiredness:'UNKNOWN',options:[]}]})).toThrow('CUSTOM_REQUIREDNESS_UNRESOLVED');
});
it('successful observation sends unchanged snapshot arguments and no failure evidence',async()=>{
 const f=fixture();await expect(runApplication(12,f.deps)).resolves.toBe('CORPORATE_TOOLS');
 expect(f.client.recordObservations).toHaveBeenCalledWith(12,7,{normalizedFormUrl:url,externalFormKey:'fixture:form',externalRequisitionId:'fixture:req'},[],[],undefined,undefined);
 expect(f.client.recordObservationFailure).not.toHaveBeenCalled();expect(f.adapter.prepareFields).not.toHaveBeenCalled();
});
it('cleanup errors do not replace primary diagnostic',async()=>{
 const f=fixture('CONTROL_COLLECTION');f.context.close.mockRejectedValue(new Error('private cleanup'));f.browser.close.mockRejectedValue(new Error('private cleanup'));
 await expect(runApplication(12,f.deps)).rejects.toMatchObject({original:f.primary,evidence:{category:'CUSTOM_REQUIREDNESS_UNRESOLVED'}});
});
it('pinned observation cannot execute a newer/different session',async()=>{
 const f=fixture();await expect(runApplication(12,f.deps,undefined,8)).rejects.toThrow('inactive or mismatched');expect(f.browser.newContext).not.toHaveBeenCalled();
});

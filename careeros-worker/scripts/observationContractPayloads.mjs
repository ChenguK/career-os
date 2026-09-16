// Offline bridge: capture JSON produced by the actual production client. No browser or network.
import {CareerOsClient} from '../dist/backend/CareerOsClient.js';
const payloads=[];
globalThis.fetch=async(_url,init)=>{payloads.push(JSON.parse(init.body));return new globalThis.Response(null,{status:204});};
const client=new CareerOsClient('http://offline.invalid');
const phases=['FORM_DISCOVERY','SCHEMA_CAPTURE','CONTROL_COLLECTION','CONTROL_NORMALIZATION','CONTRACT_VALIDATION','SNAPSHOT_PERSISTENCE'];
for(const [index,phase] of phases.entries()){
 await client.recordObservationProgress(1,1,{provider:'CORPORATE_TOOLS',phase,operation:phase,
  formDiscovered:index>0,collectionBegan:index>=2,controlCount:index<2?null:index===2?0:16,
  normalizationBegan:index>=3,persistenceBegan:index===5,persistenceCompleted:false,
  providerMutated:false,observedAt:new Date().toISOString()});
}
await client.recordObservationFailure(1,1,{...payloads[2],category:'OBSERVATION_INTERNAL_ERROR',
 exceptionType:'Error',httpStatus:null,reason:null,reportingFailed:false,reportingHttpStatus:null});
await client.recordObservationFailure(1,1,{...payloads[2],category:'OBSERVATION_INTERNAL_ERROR',
 exceptionType:'Error',httpStatus:null,reason:null,reportingFailed:true,reportingHttpStatus:503});
console.log(JSON.stringify(payloads));

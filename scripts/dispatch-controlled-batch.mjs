// Isolated integration test transport only; dispatch uses the installed provider registry.
import assert from 'node:assert/strict';
import {defaultDependencies} from '../careeros-worker/dist/worker.js';
import {runProductionBatch} from '../careeros-worker/dist/ProductionBatchRunner.js';
const [port,batch]=process.argv.slice(2);assert.match(port,/^\d+$/);assert.match(batch,/^\d+$/);
const api=`http://127.0.0.1:${port}`;
const saved=await (await fetch(`${api}/api/application-batches/${batch}`)).json();
for(const item of saved.items){const review=await (await fetch(`${api}/api/applications/${item.applicationId}/execution/review`)).json();assert.match(review.employer,/^Synthetic 190 /);}
await runProductionBatch(Number(batch),api,{...defaultDependencies(api),launchBrowser:()=>{throw new Error('Controlled pre-observed fixtures must not launch a provider during dispatch');}});
console.log('DISPATCHED');

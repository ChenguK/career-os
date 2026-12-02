import {chromium,type Browser} from 'playwright';
import type {WorkerDependencies} from './worker.js';

/** The single visibility boundary. Background inspection has no controller prerequisite. */
export async function launchEmployerBrowser(deps:WorkerDependencies,visible?:{applicationId:number;sessionId:string;pollMs?:number}):Promise<Browser>{
 if(visible){const {awaitSupervisedController}=await import('./continuousSessionWorker.js');await awaitSupervisedController(deps,visible.applicationId,visible.sessionId,true,visible.pollMs);}
 return deps.launchBrowser?deps.launchBrowser({headless:!visible}):chromium.launch({headless:!visible});
}

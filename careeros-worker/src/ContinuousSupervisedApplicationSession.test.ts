import {describe,it,expect,vi} from "vitest";
import {runContinuousSupervisedApplicationSession,type ContinuousSessionOptions} from "./ContinuousSupervisedApplicationSession.js";
import type {AtsAdapter,HumanChallengeState} from "./adapters/AtsAdapter.js";

function fixture(challenges:HumanChallengeState[]=["NO_HUMAN_CHALLENGE"],unsatisfied:string|null=null){
  const page={goto:vi.fn(),url:()=>"https://example.test/job",} as never;
  const context={route:vi.fn(),newPage:vi.fn().mockResolvedValue(page),close:vi.fn()};
  const browser={newContext:vi.fn().mockResolvedValue(context),close:vi.fn()};
  const inspect=vi.fn().mockImplementation(async()=>({controls:["name","email","resume"].map(externalId=>({externalId,required:true,satisfied:externalId!==unsatisfied,kind:externalId==="resume"?"MATERIAL":"FIELD"})),optionalUnansweredIds:["location","essay"],finalizationState:"DISABLED"}));
  const challenge=vi.fn().mockImplementation(async()=>challenges.shift()??"NO_HUMAN_CHALLENGE");
  const adapter:AtsAdapter={provider:"SYNTHETIC_SECOND_PROVIDER",canHandle:url=>url.hostname==="example.test",capabilities:{
    observation:{openApplicationForm:vi.fn(),inspectIdentity:vi.fn(),collectObservation:vi.fn()},
    requiredStateVerification:{inspectRequiredState:inspect},humanChallenge:{inspectHumanChallenge:challenge}}};
  const restore=vi.fn(),upload=vi.fn(),states:string[]=[];
  const options:ContinuousSessionOptions={normalizedFormUrl:"https://example.test/job",adapters:[adapter],launchHeadedBrowser:vi.fn().mockResolvedValue(browser as never),
    requiredExternalIds:["name","email","resume"],optionalExternalIds:["location","essay"],executeTextRestoration:restore,
    executeSingleFileUpload:upload,waitForContinue:vi.fn().mockResolvedValue("CONTINUE" as const),onState:(s:string)=>states.push(s)};
  return {options,browser,context,restore,upload,inspect,challenge,states};
}

describe("continuous supervised application session",()=>{
  it("uses one browser/context, separate ordered grants, leaves optional fields untouched, and never submits",async()=>{const f=fixture();const result=await runContinuousSupervisedApplicationSession(f.options);
    expect(result.state).toBe("READY_FOR_HUMAN_FINAL_REVIEW");expect(f.options.launchHeadedBrowser).toHaveBeenCalledOnce();expect(f.browser.newContext).toHaveBeenCalledOnce();expect(f.restore).toHaveBeenCalledOnce();expect(f.upload).toHaveBeenCalledOnce();expect(f.restore.mock.invocationCallOrder[0]).toBeLessThan(f.upload.mock.invocationCallOrder[0]);expect(result.required.optionalUnansweredIds).toEqual(["location","essay"]);expect(f.context.close).toHaveBeenCalledOnce();expect(f.browser.close).toHaveBeenCalledOnce();expect(JSON.stringify(f.options)).not.toContain("submit");});
  it("waits for explicit Continue, rechecks challenge and required state",async()=>{const f=fixture(["HUMAN_CHALLENGE_PRESENT","HUMAN_CHALLENGE_CLEARED"]);const result=await runContinuousSupervisedApplicationSession(f.options);expect(result.state).toBe("READY_FOR_HUMAN_FINAL_REVIEW");expect(f.options.waitForContinue).toHaveBeenCalledOnce();expect(f.challenge).toHaveBeenCalledTimes(2);expect(f.inspect).toHaveBeenCalledTimes(2);expect(f.states).toContain("WAITING_FOR_HUMAN_CHALLENGE");});
  it("remains waiting when Continue is chosen before challenge clears",async()=>{const f=fixture(["HUMAN_CHALLENGE_PRESENT","HUMAN_CHALLENGE_PRESENT","HUMAN_CHALLENGE_CLEARED"]);await runContinuousSupervisedApplicationSession(f.options);expect(f.options.waitForContinue).toHaveBeenCalledTimes(2);});
  it("fails closed when required text restoration or upload state is unsatisfied",async()=>{for(const id of ["name","email","resume"]){const f=fixture(["NO_HUMAN_CHALLENGE"],id);await expect(runContinuousSupervisedApplicationSession(f.options)).rejects.toThrow("not satisfied");expect(f.challenge).not.toHaveBeenCalled();}});
  it("fails if required state changes after CAPTCHA",async()=>{const f=fixture(["HUMAN_CHALLENGE_PRESENT","HUMAN_CHALLENGE_CLEARED"]);f.inspect.mockResolvedValueOnce({controls:["name","email","resume"].map(externalId=>({externalId,required:true,satisfied:true,kind:"FIELD"})),optionalUnansweredIds:[],finalizationState:"DISABLED"}).mockResolvedValueOnce({controls:[{externalId:"name",required:true,satisfied:false,kind:"FIELD"},{externalId:"email",required:true,satisfied:true,kind:"FIELD"},{externalId:"resume",required:true,satisfied:true,kind:"MATERIAL"}],optionalUnansweredIds:[],finalizationState:"DISABLED"});await expect(runContinuousSupervisedApplicationSession(f.options)).rejects.toThrow("changed");});
  it("supports cancellation and bounded timeout with cleanup",async()=>{const cancelled=fixture(["HUMAN_CHALLENGE_PRESENT"]);cancelled.options.waitForContinue=vi.fn().mockResolvedValue("CANCEL");await expect(runContinuousSupervisedApplicationSession(cancelled.options)).rejects.toThrow("cancelled");expect(cancelled.browser.close).toHaveBeenCalledOnce();const timed=fixture(["HUMAN_CHALLENGE_PRESENT"]);timed.options.waitTimeoutMs=1;timed.options.waitForContinue=vi.fn((_m:string,signal:AbortSignal)=>new Promise((_resolve,reject)=>signal.addEventListener("abort",()=>reject(new Error("aborted")))));await expect(runContinuousSupervisedApplicationSession(timed.options)).rejects.toThrow("timed out");expect(timed.browser.close).toHaveBeenCalledOnce();});
});
